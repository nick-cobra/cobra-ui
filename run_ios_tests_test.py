import contextlib
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

import run_ios_tests

SIMULATORS = {"devices": {
    "com.apple.CoreSimulator.SimRuntime.iOS-26-2": [{"name": "iPhone 17", "udid": "OLD", "deviceTypeIdentifier": "com.apple.CoreSimulator.SimDeviceType.iPhone-17", "isAvailable": True}],
    "com.apple.CoreSimulator.SimRuntime.iOS-26-10": [
        {"name": "iPad Air", "udid": "PAD", "isAvailable": True, "deviceTypeIdentifier": "com.apple.CoreSimulator.SimDeviceType.iPad-Air"},
        {"name": "iPhone 18", "udid": "BROKEN", "isAvailable": False, "deviceTypeIdentifier": "com.apple.CoreSimulator.SimDeviceType.iPhone-18"},
        {"name": "My phone", "udid": "NEW", "deviceTypeIdentifier": "com.apple.CoreSimulator.SimDeviceType.iPhone-17", "isAvailable": True},
    ],
    "com.apple.CoreSimulator.SimRuntime.watchOS-26-10": [{"name": "Watch", "udid": "WATCH", "isAvailable": True}],
}}


class SimulatorTest(unittest.TestCase):
    def test_the_newest_available_iphone_is_chosen(self):
        chosen = run_ios_tests.choose_simulator(SIMULATORS)
        self.assertEqual((chosen["udid"], chosen["runtime"]), ("NEW", "com.apple.CoreSimulator.SimRuntime.iOS-26-10"))

    def test_no_iphone_is_an_error(self):
        with self.assertRaisesRegex(ValueError, "No available iPhone"):
            run_ios_tests.choose_simulator({"devices": {}})


class RunTest(unittest.TestCase):
    """Runs main() with the external tools replaced, so that only their result files and exit codes decide."""

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.source = Path(directory.name) / "source"
        self.output = Path(directory.name) / "out"
        self.source.mkdir()
        self.kotlin = {"cobra-ui": (3, 0, 0), "cobra-navigation": (2, 0, 0)}
        self.swift = {"passedTests": 4, "expectedFailures": 0, "failedTests": 0, "testFailures": []}
        self.exits = {"gradle": 0, "xcodebuild": 0}
        self.gradle = "/tools/gradle"
        self.commands, self.timeouts = [], []

    def tool(self, command, **options):
        self.commands.append(command)
        self.timeouts.append(options.get("timeout"))
        tool = Path(command[0]).name
        text = ""
        if tool == "gradle":
            for module, result in self.kotlin.items():
                if result and any(task.startswith(f":{module}:") for task in command):
                    self.write_kotlin(module, *result)
        elif command[0] == "xcodebuild" and self.swift is not None:
            Path(command[command.index("-resultBundlePath") + 1]).mkdir()
        elif "simctl" in command and "list" in command:
            text = json.dumps(SIMULATORS)
        elif "simctl" in command and "create" in command:
            text = "OWN\n"
        elif "bootstatus" in command and self.exits.get("boot"):
            raise subprocess.CalledProcessError(1, command)
        elif "xcresulttool" in command:
            if self.swift == "unreadable":
                raise subprocess.CalledProcessError(1, command)
            text = json.dumps(self.swift)
        code = self.exits.get(tool, 0)
        if code == "missing":
            raise FileNotFoundError(command[0])
        if code is None:
            raise subprocess.TimeoutExpired(command, 1)
        return subprocess.CompletedProcess(command, code, stdout=text)

    def write_kotlin(self, module, tests, skipped, failures):
        results = self.source / module / "build/test-results/iosSimulatorArm64Test"
        results.mkdir(parents=True, exist_ok=True)
        outcomes = ['<failure message="No device&#10;at line 1"/>'] * failures + ["<skipped/>"] * skipped
        outcomes += [""] * (tests - len(outcomes))
        cases = "".join(f'<testcase classname="{module}.Broken" name="case{i}">{outcome}</testcase>'
                        for i, outcome in enumerate(outcomes))
        (results / "TEST-a.xml").write_text(f"<testsuite>{cases}</testsuite>")

    def run_main(self):
        printed = io.StringIO()
        with mock.patch("run_ios_tests.SOURCE", self.source), mock.patch("shutil.which", return_value=self.gradle), \
                mock.patch("subprocess.run", side_effect=self.tool), contextlib.redirect_stdout(printed):
            code = run_ios_tests.main(["--output", str(self.output)])
        return code, printed.getvalue()

    def test_three_passing_suites_pass_and_report_their_counts(self):
        code, printed = self.run_main()
        self.assertEqual(code, 0, printed)
        for line in ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed",
                     "CobraNavigation (Swift): 4 tests ran, 0 failed"):
            self.assertIn(line, printed)

    def test_a_suite_that_ran_nothing_fails_alone(self):
        cases = {
            "cobra-ui": lambda: self.kotlin.update({"cobra-ui": (0, 0, 0)}),
            "cobra-navigation": lambda: self.kotlin.update({"cobra-navigation": (2, 2, 0)}),
            "CobraNavigation (Swift)": lambda: self.swift.update(passedTests=0, skippedTests=4),
        }
        for name, empty in cases.items():
            with self.subTest(name):
                self.setUp()
                empty()
                code, printed = self.run_main()
                self.assertEqual(code, 1)
                self.assertEqual(printed.count("FAILED"), 1, printed)
                self.assertIn(f"FAILED {name}: no test ran", printed)

    def test_a_missing_result_counts_as_no_tests(self):
        for name, remove in {
            "cobra-ui": lambda: self.kotlin.update({"cobra-ui": None}),
            "CobraNavigation (Swift)": lambda: setattr(self, "swift", None),
        }.items():
            with self.subTest(name):
                self.setUp()
                remove()
                code, printed = self.run_main()
                self.assertEqual(code, 1)
                self.assertIn(f"FAILED {name}: no test ran", printed)

    def test_results_of_an_earlier_run_do_not_count(self):
        self.write_kotlin("cobra-ui", 3, 0, 0)
        self.kotlin["cobra-ui"] = None
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-ui: no test ran", printed)

    def test_earlier_results_that_cannot_be_removed_stop_the_run(self):
        results = self.source / "cobra-ui/build/test-results/iosSimulatorArm64Test"
        results.parent.mkdir(parents=True)
        results.write_text("not a directory")
        with self.assertRaises(NotADirectoryError):
            self.run_main()

    def test_a_kotlin_result_that_cannot_be_read_fails_its_suite_alone(self):
        for problem in ("cut off", "not a file"):
            with self.subTest(problem):
                self.setUp()

                def write_unreadable(module, *result):
                    type(self).write_kotlin(self, module, *result)
                    if module == "cobra-navigation":
                        path = self.source / module / "build/test-results/iosSimulatorArm64Test/TEST-b.xml"
                        path.write_text("<testsuite><testcase") if problem == "cut off" else path.mkdir()

                with mock.patch.object(self, "write_kotlin", write_unreadable):
                    code, printed = self.run_main()
                self.assertEqual(code, 1)
                self.assertIn("FAILED cobra-navigation: its results cannot be read", printed)
                self.assertIn("cobra-ui: 3 tests ran, 0 failed", printed)
                self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_a_swift_result_that_cannot_be_read_fails_its_suite_alone(self):
        for summary in ("unreadable", {}, {**self.swift, "testFailures": None}, {**self.swift, "passedTests": "4"}):
            with self.subTest(summary):
                self.setUp()
                self.swift = summary
                code, printed = self.run_main()
                self.assertEqual(code, 1)
                self.assertIn("FAILED CobraNavigation (Swift): its results cannot be read", printed)
                self.assertIn("cobra-ui: 3 tests ran, 0 failed", printed)

    def test_a_failing_test_fails_its_suite_and_is_named(self):
        self.kotlin["cobra-navigation"] = (2, 0, 1)
        self.exits["gradle"] = 1
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-navigation: 1 of 2 tests failed", printed)
        self.assertIn("cobra-navigation.Broken.case0: No device\n", printed)
        self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_a_failing_swift_test_is_named(self):
        self.swift.update(passedTests=3, failedTests=1, testFailures=[
            {"testIdentifierString": "Broken/testOne()", "failureText": text} for text in ("Timed out", "Then failed")])
        self.exits["xcodebuild"] = 65
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED CobraNavigation (Swift): 1 of 4 tests failed", printed)
        self.assertIn("Broken/testOne(): Timed out", printed)

    def test_a_tool_that_fails_hangs_or_cannot_start_still_fails(self):
        for tool in ("gradle", "xcodebuild"):
            for exit_code in (1, None, "missing"):
                with self.subTest(tool=tool, exit_code=exit_code):
                    self.setUp()
                    self.exits[tool] = exit_code
                    code, printed = self.run_main()
                    self.assertEqual(code, 1)
                    self.assertIn("cobra-ui: 3 tests ran, 0 failed", printed)
                    self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_kotlin_tests_are_never_taken_from_a_cache(self):
        self.run_main()
        gradle = next(command for command in self.commands if command[0] == self.gradle)
        self.assertIn("--no-build-cache", gradle)
        self.assertIn("--continue", gradle)
        self.assertEqual(gradle.count("--rerun"), 2)

    def test_every_suite_uses_the_booted_simulator_of_this_run(self):
        self.run_main()
        used = [command for command in self.commands if Path(command[0]).name in self.exits]
        self.assertEqual([" ".join(command).count("OWN") for command in used], [2, 1])
        booted = next(i for i, command in enumerate(self.commands) if "bootstatus" in command)
        self.assertLess(booted, self.commands.index(used[0]))

    def test_no_command_can_wait_forever(self):
        self.run_main()
        self.assertTrue(self.commands)
        self.assertEqual([command for command, limit in zip(self.commands, self.timeouts) if not limit], [])

    def test_a_gradle_path_relative_to_the_caller_is_made_absolute(self):
        self.gradle = "tools/gradle"
        self.exits["gradle"] = 0
        self.run_main()
        self.assertIn(str(Path("tools/gradle").absolute()), [command[0] for command in self.commands])

    def test_the_results_are_shown_before_the_simulator_is_deleted(self):
        shown = []
        with mock.patch("run_ios_tests.report", side_effect=lambda *_: shown.append(self.commands[-1]) or True):
            self.run_main()
        self.assertEqual(len(shown), 3)
        self.assertFalse([command for command in shown if "shutdown" in command or "delete" in command])

    def test_only_the_simulator_of_this_run_is_deleted(self):
        for boot_fails in (False, True):
            with self.subTest(boot_fails=boot_fails):
                self.setUp()
                self.exits["boot"] = boot_fails
                if boot_fails:
                    with self.assertRaises(subprocess.CalledProcessError):
                        self.run_main()
                else:
                    self.run_main()
                deleted = [command[-1] for command in self.commands if "delete" in command]
                self.assertEqual(deleted, ["OWN"])


if __name__ == "__main__":
    unittest.main()
