import contextlib
import io
import json
import os
from pathlib import Path
import signal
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
        self.exits = {"gradle": 0, "prebuild": 0, "xcodebuild": 0}
        self.gradle = "/tools/gradle"
        self.commands, self.timeouts, self.finished = [], [], []
        self.stop_during, self.deletions_that_fail, self.simulator = None, 0, None
        self.deletion_error = subprocess.CalledProcessError(1, ["simctl"])

    def tool(self, command, **options):
        self.commands.append(command)
        self.timeouts.append(options.get("timeout"))
        tool = Path(command[0]).name
        text = ""
        if self.exits.get(tool) == "missing":
            raise FileNotFoundError(command[0])
        if tool == "gradle":
            is_prebuild = any("linkDebugTestIosSimulatorArm64" in part for part in command)
            if not is_prebuild:
                for module, result in self.kotlin.items():
                    if result and any(task == f":{module}:{run_ios_tests.KOTLIN_TASK}" for task in command):
                        self.write_kotlin(module, *result)
                        if "stdout" in options and options["stdout"] is not None:
                            options["stdout"].write(f"> Task :{module}:linkDebugTestIosSimulatorArm64 UP-TO-DATE\n")
        elif command[0] == "xcodebuild" and self.swift is not None:
            Path(command[command.index("-resultBundlePath") + 1]).mkdir()
        elif "simctl" in command and "list" in command:
            own = [{"name": self.simulator, "udid": "OWN"}] if self.simulator else []
            text = json.dumps(SIMULATORS if "available" in command else {"devices": {"iOS": [
                {"name": "cobra-ui-tests", "udid": "OTHER"}, *own]}})
        elif "simctl" in command and "create" in command:
            text = "OWN\n"
            self.simulator = command[command.index("create") + 1]
            if self.exits.get("create"):
                raise subprocess.TimeoutExpired(command, 1)
        elif "simctl" in command and "delete" in command:
            if self.deletions_that_fail:
                self.deletions_that_fail -= 1
                raise self.deletion_error
            self.simulator = None
        elif "simctl" in command and "boot" in command and self.exits.get("simctl_boot"):
            raise subprocess.CalledProcessError(1, command)
        elif "bootstatus" in command and self.exits.get("boot"):
            raise subprocess.CalledProcessError(1, command)
        elif "xcresulttool" in command:
            if self.swift == "unreadable":
                raise subprocess.CalledProcessError(1, command)
            text = json.dumps(self.swift)
        if self.stop_during and self.stop_during in command:
            os.kill(os.getpid(), signal.SIGTERM)
        self.finished.append(command)
        exit_key = "prebuild" if (tool == "gradle" and any("linkDebugTestIosSimulatorArm64" in part for part in command)) else tool
        code = self.exits.get(exit_key, 0)
        if code is None:
            raise subprocess.TimeoutExpired(command, 1)
        return subprocess.CompletedProcess(command, code, stdout=text)

    def write_kotlin(self, module, tests, skipped, failures):
        results = self.output / "ios-kotlin" / module / "xml"
        results.mkdir(parents=True)
        outcomes = ['<failure message="No device&#10;at line 1"/>'] * failures + ["<skipped/>"] * skipped
        outcomes += [""] * (tests - len(outcomes))
        cases = "".join(f'<testcase classname="{module}.Broken" name="case{i}">{outcome}</testcase>'
                        for i, outcome in enumerate(outcomes))
        (results / "TEST-a.xml").write_text(f"<testsuite>{cases}</testsuite>")

    def run_main(self):
        printed = io.StringIO()
        with mock.patch("run_ios_tests.SOURCE", self.source), mock.patch("shutil.which", return_value=self.gradle), \
                mock.patch("subprocess.run", side_effect=self.tool), mock.patch("time.sleep"), contextlib.redirect_stdout(printed):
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

    def test_the_kotlin_results_of_other_runs_do_not_count(self):
        shared = self.source / "cobra-ui/build/test-results/iosSimulatorArm64Test"
        shared.mkdir(parents=True)
        (shared / "TEST-a.xml").write_text('<testsuite><testcase classname="Other" name="run"/></testsuite>')
        self.kotlin["cobra-ui"] = None
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-ui: no test ran", printed)
        gradle = next(
            command for command in self.commands
            if command[0] == self.gradle and f":cobra-ui:{run_ios_tests.KOTLIN_TASK}" in command
        )
        self.assertIn(f"-PiosTestResults={self.output.resolve() / 'ios-kotlin'}", gradle)

    def test_a_suite_that_cannot_be_prepared_does_not_stop_the_other_one(self):
        for blocked, lines in {
            "ios-kotlin.init.gradle": ("FAILED cobra-ui: no test ran", "CobraNavigation (Swift): 4 tests ran, 0 failed"),
            "ios-kotlin-cobra-ui.log": ("cobra-navigation: 2 tests ran, 0 failed", "FAILED cobra-ui: no test ran", "CobraNavigation (Swift): 4 tests ran, 0 failed"),
            "ios-swift.log": ("cobra-ui: 3 tests ran, 0 failed", "FAILED CobraNavigation (Swift): no test ran"),
        }.items():
            with self.subTest(blocked):
                self.setUp()
                create = run_ios_tests.booted_simulator

                @contextlib.contextmanager
                def block_a_file(on_booting=None):
                    with create(on_booting=on_booting) as udid:
                        (self.output / blocked).mkdir()
                        yield udid

                with mock.patch("run_ios_tests.booted_simulator", block_a_file):
                    code, printed = self.run_main()
                self.assertEqual(code, 1)
                for line in lines:
                    self.assertIn(line, printed)

    def test_a_simulator_that_is_left_behind_fails_the_run(self):
        for error in (subprocess.CalledProcessError(1, ["simctl"]), OSError("xcrun")):
            with self.subTest(error):
                self.setUp()
                self.deletion_error, self.deletions_that_fail = error, 2
                self.assertEqual(self.run_main()[0], 0)
                self.assertIsNone(self.simulator)
                self.setUp()
                self.deletion_error, self.deletions_that_fail = error, 3
                with self.assertRaisesRegex(RuntimeError, "may still be there"):
                    self.run_main()

    def test_a_request_to_stop_as_the_cleanup_begins_still_deletes_the_simulator(self):
        real, calls = signal.signal, []

        def interrupted(number, handler):
            calls.append(number)
            if len(calls) == len(run_ios_tests.STOP_SIGNALS) + 1:
                os.kill(os.getpid(), signal.SIGTERM)
            return real(number, handler)

        with mock.patch("signal.signal", interrupted), self.assertRaises(SystemExit):
            self.run_main()
        self.assertIsNone(self.simulator)

    def test_a_simulator_whose_creation_was_cut_off_is_deleted(self):
        self.exits["create"] = True
        with self.assertRaises(subprocess.TimeoutExpired):
            self.run_main()
        self.assertIsNone(self.simulator)

    def test_a_request_to_stop_still_deletes_the_simulator(self):
        for moment in ("create", "boot", ":cobra-ui:linkDebugTestIosSimulatorArm64", "bootstatus", "test", "delete"):
            with self.subTest(moment):
                self.setUp()
                self.stop_during = moment
                earlier = signal.getsignal(signal.SIGTERM), signal.pthread_sigmask(signal.SIG_BLOCK, [])
                with self.assertRaises(SystemExit) as stopped:
                    self.run_main()
                self.assertEqual(stopped.exception.code, 143)
                self.assertIsNone(self.simulator)
                self.assertEqual((signal.getsignal(signal.SIGTERM), signal.pthread_sigmask(signal.SIG_BLOCK, [])), earlier)

    def test_a_request_to_stop_does_not_wait_until_the_simulator_is_created(self):
        self.stop_during = "create"
        with self.assertRaises(SystemExit):
            self.run_main()
        self.assertFalse([command for command in self.finished if "create" in command])
        self.assertIsNone(self.simulator)

    def test_a_kotlin_result_that_cannot_be_read_fails_its_suite_alone(self):
        for problem in ("cut off", "not a file"):
            with self.subTest(problem):
                self.setUp()

                def write_unreadable(module, *result):
                    type(self).write_kotlin(self, module, *result)
                    if module == "cobra-navigation":
                        path = self.output / "ios-kotlin" / module / "xml/TEST-b.xml"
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

    def test_a_tool_that_cannot_start_fails_only_its_own_suites(self):
        kotlin = ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed")
        swift = "CobraNavigation (Swift): 4 tests ran, 0 failed"
        for tool, lines in {
            "gradle": ("FAILED cobra-ui: no test ran", "FAILED cobra-navigation: no test ran", swift),
            "xcodebuild": (*kotlin, "FAILED CobraNavigation (Swift): no test ran"),
        }.items():
            with self.subTest(tool):
                self.setUp()
                self.exits[tool] = "missing"
                code, printed = self.run_main()
                self.assertEqual(code, 1)
                for line in lines:
                    self.assertIn(line, printed)

    def test_each_kotlin_suite_has_its_own_gradle_run(self):
        self.run_main()
        gradle_commands = [command for command in self.commands if command[0] == self.gradle]
        prebuild = [command for command in gradle_commands if any("linkDebugTestIosSimulatorArm64" in part for part in command)]
        self.assertEqual(len(prebuild), 1)
        self.assertIn(":cobra-ui:linkDebugTestIosSimulatorArm64", prebuild[0])
        self.assertIn(":cobra-navigation:linkDebugTestIosSimulatorArm64", prebuild[0])
        self.assertIn("--no-build-cache", prebuild[0])
        self.assertNotIn("--parallel", prebuild[0])
        tasks = [[part for part in command if part.endswith("Test")] for command in gradle_commands if any(part.endswith("Test") for part in command)]
        self.assertEqual(tasks, [[":cobra-ui:iosSimulatorArm64Test"], [":cobra-navigation:iosSimulatorArm64Test"]])

    def test_a_tool_that_fails_or_hangs_still_fails(self):
        for tool in ("gradle", "xcodebuild"):
            for exit_code in (1, None):
                with self.subTest(tool=tool, exit_code=exit_code):
                    self.setUp()
                    self.exits[tool] = exit_code
                    code, printed = self.run_main()
                    self.assertEqual(code, 1)
                    self.assertIn("cobra-ui: 3 tests ran, 0 failed", printed)
                    self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_a_missing_gradle_does_not_stop_the_swift_suite(self):
        self.gradle = None
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("Pass a Gradle 9.7.0 executable", printed)
        self.assertIn("FAILED cobra-ui: no test ran", printed)
        self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_kotlin_tests_are_never_taken_from_a_cache(self):
        self.run_main()
        gradle_commands = [command for command in self.commands if command[0] == self.gradle]
        self.assertTrue(gradle_commands)
        for gradle in gradle_commands:
            self.assertIn("--no-build-cache", gradle)
            if any(part.endswith(f":{run_ios_tests.KOTLIN_TASK}") for part in gradle):
                self.assertIn("--rerun", gradle)

    def test_every_suite_uses_the_booted_simulator_of_this_run(self):
        self.run_main()
        boot_cmd = next(i for i, command in enumerate(self.commands) if "simctl" in command and "boot" in command)
        prebuild_idx = next(
            i for i, command in enumerate(self.commands)
            if command[0] == self.gradle and ":cobra-ui:linkDebugTestIosSimulatorArm64" in command
        )
        booted = next(i for i, command in enumerate(self.commands) if "bootstatus" in command)
        self.assertIn("OWN", self.commands[boot_cmd])
        self.assertNotIn("OWN", self.commands[prebuild_idx])
        self.assertLess(boot_cmd, prebuild_idx)
        self.assertLess(prebuild_idx, booted)
        used = [
            command for command in self.commands
            if (command[0] == self.gradle and any(part.endswith(f":{run_ios_tests.KOTLIN_TASK}") for part in command))
            or command[0] == "xcodebuild"
        ]
        self.assertEqual([" ".join(command).count("OWN") for command in used], [1, 1, 1])
        self.assertLess(booted, self.commands.index(used[0]))

    def test_no_command_can_wait_forever(self):
        self.run_main()
        self.assertTrue(self.commands)
        self.assertEqual([command for command, limit in zip(self.commands, self.timeouts) if not limit], [])
        prebuild_idx = next(
            i for i, command in enumerate(self.commands)
            if command[0] == self.gradle and ":cobra-ui:linkDebugTestIosSimulatorArm64" in command
        )
        self.assertEqual(self.timeouts[prebuild_idx], run_ios_tests.PREBUILD_TIMEOUT_SECONDS)

    def test_prebuild_log_blocked_still_runs_all_suites_and_exits_zero(self):
        create = run_ios_tests.booted_simulator

        @contextlib.contextmanager
        def block_prebuild_log(on_booting=None):
            def wrapped():
                (self.output / "ios-kotlin-prebuild.log").mkdir()
                if on_booting is not None:
                    on_booting()

            with create(on_booting=wrapped) as udid:
                yield udid

        with mock.patch("run_ios_tests.booted_simulator", block_prebuild_log):
            code, printed = self.run_main()
        self.assertEqual(code, 0, printed)
        for line in ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed",
                     "CobraNavigation (Swift): 4 tests ran, 0 failed"):
            self.assertIn(line, printed)

    def test_prebuild_failure_or_timeout_still_runs_all_suites_and_exits_zero(self):
        for prebuild_exit, expected_msg in ((1, None), (None, "Stopped after 20 minutes")):
            with self.subTest(prebuild_exit=prebuild_exit):
                self.setUp()
                self.exits["prebuild"] = prebuild_exit
                code, printed = self.run_main()
                self.assertEqual(code, 0, printed)
                if expected_msg:
                    self.assertIn(expected_msg, printed)
                for line in ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed",
                             "CobraNavigation (Swift): 4 tests ran, 0 failed"):
                    self.assertIn(line, printed)

    def test_simctl_boot_failure_still_deletes_the_created_simulator(self):
        self.exits["simctl_boot"] = True
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_main()
        self.assertIsNone(self.simulator)
        deleted = [command[-1] for command in self.commands if "delete" in command]
        self.assertEqual(deleted, ["OWN"])

    def test_up_to_date_link_tasks_are_echoed_to_stdout(self):
        code, printed = self.run_main()
        self.assertEqual(code, 0, printed)
        self.assertIn("Pre-build finished", printed)
        self.assertIn("Simulator booted", printed)
        self.assertIn("> Task :cobra-ui:linkDebugTestIosSimulatorArm64 UP-TO-DATE", printed)
        self.assertIn("> Task :cobra-navigation:linkDebugTestIosSimulatorArm64 UP-TO-DATE", printed)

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
