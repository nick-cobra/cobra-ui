import contextlib
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

import run_ios_tests

KOTLIN = '<testsuite name="{name}" tests="{tests}" skipped="{skipped}" failures="{failures}" errors="0">{cases}</testsuite>'
SIMULATORS = {"devices": {
    "com.apple.CoreSimulator.SimRuntime.iOS-26-2": [{"name": "iPhone 17", "udid": "OLD", "deviceTypeIdentifier": "type.iPhone-17", "isAvailable": True}],
    "com.apple.CoreSimulator.SimRuntime.iOS-26-10": [
        {"name": "iPad Air", "udid": "PAD", "isAvailable": True},
        {"name": "iPhone 18", "udid": "BROKEN", "isAvailable": False},
        {"name": "iPhone 17", "udid": "NEW", "deviceTypeIdentifier": "type.iPhone-17", "isAvailable": True},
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
        self.swift = {"totalTestCount": 4, "skippedTests": 0, "failedTests": 0, "testFailures": []}
        self.exits = {"gradle": 0, "xcodebuild": 0}
        self.commands = []

    def tool(self, command, **options):
        self.commands.append(command)
        text = ""
        if command[0] == "gradle":
            for module, result in self.kotlin.items():
                if result and any(task.startswith(f":{module}:") for task in command):
                    self.write_kotlin(module, *result)
        elif "simctl" in command and "list" in command:
            text = json.dumps(SIMULATORS)
        elif "simctl" in command and "create" in command:
            text = "OWN\n"
        elif "bootstatus" in command and self.exits.get("boot"):
            raise subprocess.CalledProcessError(1, command)
        elif "xcresulttool" in command:
            if self.swift is None:
                raise subprocess.CalledProcessError(1, command)
            text = json.dumps(self.swift)
        code = self.exits.get(command[0], 0)
        if code is None:
            raise subprocess.TimeoutExpired(command, 1)
        return subprocess.CompletedProcess(command, code, stdout=text)

    def write_kotlin(self, module, tests, skipped, failures):
        results = self.source / module / "build/test-results/iosSimulatorArm64Test"
        results.mkdir(parents=True, exist_ok=True)
        cases = "".join(f'<testcase classname="{module}.Broken" name="case{i}"><failure message="No device&#10;at line 1"/></testcase>' for i in range(failures))
        (results / "TEST-a.xml").write_text(
            KOTLIN.format(name=module, tests=tests, skipped=skipped, failures=failures, cases=cases))

    def run_main(self):
        printed = io.StringIO()
        with mock.patch("run_ios_tests.SOURCE", self.source), mock.patch("shutil.which", return_value="gradle"), \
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
            "CobraNavigation (Swift)": lambda: self.swift.update(totalTestCount=4, skippedTests=4),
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
        self.write_kotlin("cobra-ui", 3, 0, 0)
        self.kotlin["cobra-ui"] = None
        results = self.source / "cobra-ui/build/test-results/iosSimulatorArm64Test"
        results.chmod(0o500)
        self.addCleanup(results.chmod, 0o700)
        with self.assertRaises(PermissionError):
            self.run_main()

    def test_a_failing_test_fails_its_suite_and_is_named(self):
        self.kotlin["cobra-navigation"] = (2, 0, 1)
        self.exits["gradle"] = 1
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-navigation: 1 of 2 tests failed", printed)
        self.assertIn("cobra-navigation.Broken.case0: No device\n", printed)
        self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_a_failing_swift_test_is_named(self):
        self.swift.update(failedTests=1, testFailures=[{"testIdentifierString": "Broken/testOne()", "failureText": "Timed out"}])
        self.exits["xcodebuild"] = 65
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED CobraNavigation (Swift): 1 of 4 tests failed", printed)
        self.assertIn("Broken/testOne(): Timed out", printed)

    def test_a_tool_that_fails_or_hangs_after_passing_tests_still_fails(self):
        for tool in ("gradle", "xcodebuild"):
            for exit_code in (1, None):
                with self.subTest(tool=tool, exit_code=exit_code):
                    self.setUp()
                    self.exits[tool] = exit_code
                    self.assertEqual(self.run_main()[0], 1)

    def test_kotlin_tests_are_never_taken_from_a_cache(self):
        self.run_main()
        gradle = next(command for command in self.commands if command[0] == "gradle")
        self.assertIn("--no-build-cache", gradle)
        self.assertIn("--continue", gradle)
        self.assertEqual(gradle.count("--rerun"), 2)

    def test_every_suite_uses_the_booted_simulator_of_this_run(self):
        self.run_main()
        used = [command for command in self.commands if command[0] in self.exits]
        self.assertEqual([" ".join(command).count("OWN") for command in used], [2, 1])
        booted = next(i for i, command in enumerate(self.commands) if "bootstatus" in command)
        self.assertLess(booted, self.commands.index(used[0]))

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
