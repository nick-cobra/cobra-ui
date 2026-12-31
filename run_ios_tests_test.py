import contextlib
import io
import itertools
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
        # What the built tests of each module list, and how each of them ends.
        self.kotlin = {"cobra-ui": {"ui.Small": {"a": "OK"}, "ui.Large": {"b": "OK", "c": "OK"}},
                       "cobra-navigation": {"nav.Only": {"d": "OK", "e": "OK"}}}
        self.swift = {"passedTests": 4, "expectedFailures": 0, "failedTests": 0, "testFailures": []}
        self.exits = {"gradle": 0, "list": 0, "spawn": 0, "xcodebuild": 0, "sh": 0}
        self.gradle = "/tools/gradle"
        self.commands, self.timeouts, self.finished, self.everything = [], [], [], []
        self.stop_during, self.deletions_that_fail, self.simulators = None, 0, {}
        self.processes, self.most_at_once, self.exit_when_killed = [], 0, -9
        self.listing, self.job_exits = {}, {}  # Of one module, and of one test class.
        self.deletion_error = subprocess.CalledProcessError(1, ["simctl"])

    def tool(self, command, **options):
        self.commands.append(command)
        self.everything.append(command)
        self.timeouts.append(options.get("timeout"))
        tool = Path(command[0]).name
        text = ""
        if self.exits.get(tool) == "missing":
            raise FileNotFoundError(command[0])
        if tool == "gradle":
            tests = self.source / command[-1].split(":")[1] / run_ios_tests.KOTLIN_TESTS
            tests.mkdir(parents=True)
            (tests / "test.kexe").write_text("tests")
        elif "simctl" in command and "list" in command:
            own = [{"name": name, "udid": udid} for udid, name in self.simulators.items()]
            text = json.dumps(SIMULATORS if "available" in command else {"devices": {"iOS": [
                {"name": "cobra-ui-tests", "udid": "OTHER"}, *own]}})
        elif "simctl" in command and "create" in command:
            text = f"OWN{len(self.simulators) + 1}\n"
            self.simulators[text.strip()] = command[command.index("create") + 1]
            if self.exits.get("create"):
                raise subprocess.TimeoutExpired(command, 1)
        elif "simctl" in command and "delete" in command:
            if self.deletions_that_fail:
                self.deletions_that_fail -= 1
                raise self.deletion_error
            del self.simulators[command[-1]]
        elif "bootstatus" in command and self.exits.get("boot"):
            raise subprocess.CalledProcessError(1, command)
        elif "xcresulttool" in command:
            if self.swift == "unreadable":
                raise subprocess.CalledProcessError(1, command)
            text = json.dumps(self.swift)
        if self.stop_during and self.stop_during in command:
            os.kill(os.getpid(), signal.SIGTERM)
        self.finished.append(command)
        code = self.exits.get(tool, 0)
        if code is None:
            raise subprocess.TimeoutExpired(command, 1)
        return subprocess.CompletedProcess(command, code, stdout=text)

    def start(self, command, stdout, **_):
        """A job: it ends after some polls, unless its exit code is None."""
        self.everything.append(command)
        tool = "list" if command[-1] == "--ktest_list_tests" else "spawn" if "spawn" in command else command[0]
        exit_code = self.exits[tool]
        if exit_code == "missing":
            raise FileNotFoundError(command[0])
        if tool in ("list", "spawn"):
            tests = Path(command[4])
            self.assertEqual(tests.read_text(), "tests")
            module = tests.parent.name
            self.assertEqual(tests, self.output.resolve() / "ios-kotlin-built" / module / "test.kexe")
        if tool == "list":
            stdout.write(self.listing.get(module) or "".join(
                f"{name}.\n" + "".join(f"  {test}\n" for test in tests) for name, tests in self.kotlin[module].items()))
        elif tool == "spawn":
            name = command[5].split("=")[1]
            if name in self.job_exits:
                exit_code = self.job_exits[name]
            stdout.write("".join({
                "OK": f"[ RUN      ] {name}.{test}\n[       OK ] {name}.{test} (7 ms)\n",
                "FAILED": f"[ RUN      ] {name}.{test}\nA message\nkotlin.AssertionError: No device\n    at line 1\n[  FAILED  ] {name}.{test} (7 ms)\n",
                "SKIPPED": f"[  SKIPPED ] {name}.{test}\n",
                "CRASHED": f"[ RUN      ] {name}.{test}\n",
                "CUT OFF": f"[ RUN      ] {name}.{test}\nIt says [       OK ] {name}.{test} (7 ms)\n[       OK ] {name}.{test} (",
            }[result] for test, result in self.kotlin[module][name].items()))
        elif tool == "xcodebuild" and self.swift is not None:
            Path(command[command.index("-resultBundlePath") + 1]).mkdir()
        process = mock.Mock(args=command, returncode=None, polls=1 + len(self.processes) % 3)
        process.simulator = next(udid for udid in self.simulators if any(udid in part for part in command))
        self.assertNotIn(process.simulator, [other.simulator for other in self.processes if other.returncode is None])
        self.most_at_once = max(self.most_at_once, 1 + sum(other.returncode is None for other in self.processes))

        def poll():
            if self.stop_during == "job" and self.most_at_once == 2 and "spawn" in command:
                os.kill(os.getpid(), signal.SIGTERM)
            process.polls -= 1
            if process.returncode is None and process.polls < 0:
                process.returncode = exit_code
            return process.returncode

        process.poll.side_effect = poll
        process.kill.side_effect = lambda: setattr(process, "returncode", self.exit_when_killed)
        self.processes.append(process)
        if self.stop_during == "launch" and tool == "xcodebuild":
            os.kill(os.getpid(), signal.SIGTERM)
        return process

    def run_main(self, *arguments):
        printed = io.StringIO()
        with mock.patch("run_ios_tests.SOURCE", self.source), mock.patch("shutil.which", return_value=self.gradle), \
                mock.patch("subprocess.run", side_effect=self.tool), mock.patch("subprocess.Popen", side_effect=self.start), \
                mock.patch("time.sleep"), contextlib.redirect_stdout(printed):
            code = run_ios_tests.main(["--output", str(self.output), *arguments])
        return code, printed.getvalue()

    def test_three_passing_suites_pass_and_report_their_counts(self):
        code, printed = self.run_main()
        self.assertEqual(code, 0, printed)
        for line in ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed",
                     "CobraNavigation (Swift): 4 tests ran, 0 failed"):
            self.assertIn(line, printed)

    def test_a_suite_that_ran_nothing_fails_alone(self):
        cases = {
            "cobra-ui": lambda: self.kotlin.update({"cobra-ui": {}}),
            "cobra-navigation": lambda: self.kotlin["cobra-navigation"]["nav.Only"].update(d="SKIPPED", e="SKIPPED"),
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

    def test_a_missing_swift_result_counts_as_no_tests(self):
        self.swift = None
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED CobraNavigation (Swift): no test ran", printed)

    def test_a_skipped_test_is_not_counted(self):
        self.kotlin["cobra-ui"]["ui.Large"]["b"] = "SKIPPED"
        code, printed = self.run_main()
        self.assertEqual(code, 0, printed)
        self.assertIn("cobra-ui: 2 tests ran, 0 failed", printed)

    def test_a_listed_test_without_a_result_fails_even_when_every_job_ends_well(self):
        for result in ("CRASHED", "CUT OFF"):
            with self.subTest(result):
                self.setUp()
                self.kotlin["cobra-ui"]["ui.Large"]["c"] = result
                code, printed = self.run_main()
                self.assertEqual(code, 1)
                self.assertIn("FAILED cobra-ui: 2 tests ran, 1 failed or did not finish", printed)
                self.assertIn("ui.Large.c: it did not run to its end", printed)

    def test_tests_from_an_earlier_build_do_not_run_when_the_build_fails(self):
        self.exits["gradle"] = 1
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-ui: no test ran", printed)
        self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)
        self.assertFalse([process for process in self.processes if "spawn" in process.args])

    def test_two_simulators_share_the_jobs_and_each_test_class_runs_once(self):
        for arguments, count in (([], 2), (["--simulators", "1"], 1), (["--simulators", "3"], 3)):
            with self.subTest(count):
                self.setUp()
                self.assertEqual(self.run_main(*arguments)[0], 0)
                self.assertEqual(self.most_at_once, count)
                self.assertEqual({process.simulator for process in self.processes}, {f"OWN{i + 1}" for i in range(count)})
                # The two lists, the Swift suite, and each class by its exact name.
                self.assertEqual([process.args[-1] for process in self.processes], [
                    "--ktest_list_tests", "--ktest_list_tests", "NO",
                    *(f"--ktest_gradle_filter={name}" for name in ("ui.Large", "ui.Small", "nav.Only"))])

    def test_fewer_than_one_simulator_is_refused(self):
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            self.run_main("--simulators", "0")
        self.assertEqual(self.commands, [])

    def test_a_suite_that_cannot_be_prepared_does_not_stop_the_other_one(self):
        for blocked, lines in {
            "ios-kotlin/cobra-ui/ui.Large.log": ("FAILED cobra-ui: 1 tests ran, 2 failed or did not finish", "cobra-navigation: 2 tests ran, 0 failed", "CobraNavigation (Swift): 4 tests ran, 0 failed"),
            "ios-kotlin-cobra-ui.log": ("cobra-navigation: 2 tests ran, 0 failed", "FAILED cobra-ui: no test ran", "CobraNavigation (Swift): 4 tests ran, 0 failed"),
            "ios-swift.log": ("cobra-ui: 3 tests ran, 0 failed", "FAILED CobraNavigation (Swift): no test ran"),
        }.items():
            with self.subTest(blocked):
                self.setUp()
                open_file = Path.open

                def refuse(path, *arguments, **options):
                    if path == self.output.resolve() / blocked:
                        raise PermissionError(blocked)
                    return open_file(path, *arguments, **options)

                with mock.patch("pathlib.Path.open", refuse):
                    code, printed = self.run_main()
                self.assertEqual(code, 1)
                for line in lines:
                    self.assertIn(line, printed)

    def test_a_simulator_that_is_left_behind_fails_the_run(self):
        for error in (subprocess.CalledProcessError(1, ["simctl"]), OSError("xcrun")):
            with self.subTest(error):
                self.setUp()
                self.deletion_error, self.deletions_that_fail = error, 4
                self.assertEqual(self.run_main()[0], 0)
                self.assertEqual(self.simulators, {})
                self.setUp()
                self.deletion_error, self.deletions_that_fail = error, 6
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
        self.assertEqual(self.simulators, {})

    def test_a_simulator_that_cannot_be_deleted_does_not_keep_the_other_one(self):
        run = self.tool

        def refuse(command, **options):
            if command[-1] == "OWN1" and "delete" in command:
                raise subprocess.TimeoutExpired(command, 1)
            return run(command, **options)

        with mock.patch.object(self, "tool", refuse), self.assertRaisesRegex(RuntimeError, "may still be there"):
            self.run_main()
        self.assertEqual(list(self.simulators), ["OWN1"])

    def test_the_cleanup_ends_within_a_minute_of_a_request_to_stop(self):
        now, run = [0], self.tool

        def hang(command, **options):
            if now[0] or "delete" in command:
                now[0] += options["timeout"]
                raise subprocess.TimeoutExpired(command, options["timeout"])
            return run(command, **options)

        with mock.patch.object(self, "tool", hang), mock.patch("time.monotonic", side_effect=lambda: now[0]), \
                self.assertRaisesRegex(RuntimeError, "may still be there"):
            self.run_main()
        self.assertLess(now[0], 60)

    def test_a_simulator_whose_creation_was_cut_off_is_deleted(self):
        self.exits["create"] = True
        with self.assertRaises(subprocess.TimeoutExpired):
            self.run_main()
        self.assertEqual(self.simulators, {})

    def test_a_request_to_stop_still_deletes_the_simulator(self):
        for moment in ("create", "boot", "bootstatus", "launch", "job", "delete"):
            with self.subTest(moment):
                self.setUp()
                self.stop_during = moment
                earlier = signal.getsignal(signal.SIGTERM), signal.pthread_sigmask(signal.SIG_BLOCK, [])
                with self.assertRaises(SystemExit) as stopped:
                    self.run_main()
                self.assertEqual(stopped.exception.code, 143)
                self.assertFalse([process for process in self.processes if process.returncode is None])
                self.assertEqual(self.simulators, {})
                self.assertEqual((signal.getsignal(signal.SIGTERM), signal.pthread_sigmask(signal.SIG_BLOCK, [])), earlier)

    def test_a_request_to_stop_does_not_wait_until_the_simulator_is_created(self):
        self.stop_during = "create"
        with self.assertRaises(SystemExit):
            self.run_main()
        self.assertFalse([command for command in self.finished if "create" in command])
        self.assertEqual(self.simulators, {})

    def test_a_kotlin_result_that_cannot_be_read_fails_its_suite_alone(self):
        read = Path.read_text

        def refuse(path, *arguments, **options):
            if path.name == "nav.Only.log":
                raise PermissionError(path.name)
            return read(path, *arguments, **options)

        with mock.patch("pathlib.Path.read_text", refuse):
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
        self.kotlin["cobra-navigation"]["nav.Only"]["d"] = "FAILED"
        self.exits["spawn"] = 1
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-navigation: 2 tests ran, 1 failed or did not finish", printed)
        self.assertIn("nav.Only.d: kotlin.AssertionError: No device\n", printed)
        self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)
        log = self.output.resolve() / "ios-kotlin/cobra-navigation/nav.Only.log"
        self.assertIn(f"Did not finish successfully: {log}", printed)
        self.assertEqual(sum("nav.Only" in " ".join(process.args) for process in self.processes), 1)

    def test_a_failing_swift_test_is_named(self):
        self.swift.update(passedTests=3, failedTests=1, testFailures=[
            {"testIdentifierString": "Broken/testOne()", "failureText": text} for text in ("Timed out", "Then failed")])
        self.exits["xcodebuild"] = 65
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED CobraNavigation (Swift): 4 tests ran, 1 failed or did not finish", printed)
        self.assertIn("Broken/testOne(): Timed out", printed)

    def test_a_tool_that_cannot_start_fails_only_its_own_suites(self):
        kotlin = ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed")
        swift = "CobraNavigation (Swift): 4 tests ran, 0 failed"
        for tool, lines in {
            "gradle": ("FAILED cobra-ui: no test ran", "FAILED cobra-navigation: no test ran", swift),
            "spawn": ("FAILED cobra-ui: 0 tests ran, 3 failed or did not finish", "FAILED cobra-navigation: 0 tests ran, 2 failed or did not finish", swift),
            "xcodebuild": (*kotlin, "FAILED CobraNavigation (Swift): no test ran"),
        }.items():
            with self.subTest(tool):
                self.setUp()
                self.exits[tool] = "missing"
                code, printed = self.run_main()
                self.assertEqual(code, 1)
                for line in lines:
                    self.assertIn(line, printed)

    def test_each_kotlin_suite_has_its_own_build(self):
        self.run_main()
        tasks = [command[-1] for command in self.commands if command[0] == self.gradle]
        self.assertEqual(tasks, [":cobra-ui:linkDebugTestIosSimulatorArm64", ":cobra-navigation:linkDebugTestIosSimulatorArm64"])

    def test_a_job_that_fails_or_hangs_still_fails(self):
        for tool in ("spawn", "xcodebuild"):
            for exit_code in (1, None):
                with self.subTest(tool=tool, exit_code=exit_code):
                    self.setUp()
                    self.exits[tool] = exit_code
                    with mock.patch("time.monotonic", side_effect=itertools.count(step=100)):
                        code, printed = self.run_main()
                    self.assertEqual(code, 1)
                    self.assertEqual("Stopped after 30 minutes" in printed, exit_code is None)
                    self.assertIn("cobra-ui: 3 tests ran, 0 failed", printed)
                    self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_a_simulator_restarts_after_a_job_that_was_cut_off_and_before_its_next_job(self):
        for kind, exits in {"list": None, "spawn": None, "killed": -9}.items():
            with self.subTest(kind):
                self.setUp()
                self.exits["spawn" if kind == "killed" else kind] = exits
                with mock.patch("time.monotonic", side_effect=itertools.count(step=100)):
                    self.assertEqual(self.run_main()[0], 1)
                for udid in self.used():
                    jobs = [process.args for process in self.processes if process.simulator == udid]
                    cut_off = [i for i, job in enumerate(jobs) if "spawn" in job and (kind == "list") == (job[-1] == "--ktest_list_tests")]
                    self.assertTrue(cut_off)
                    for i in cut_off:
                        self.assertEqual((jobs[i + 1][0], jobs[i + 1][-1]), ("sh", udid))
                        self.assertIn("shutdown", jobs[i + 1][2])

    def used(self):
        return {process.simulator for process in self.processes}

    def test_the_other_simulator_goes_on_when_one_cannot_restart(self):
        for problem in (1, None, "missing"):
            with self.subTest(problem):
                self.setUp()
                self.job_exits["ui.Large"], self.exits["sh"] = -9, problem
                with mock.patch("time.monotonic", side_effect=itertools.count(step=100)):
                    code, printed = self.run_main()
                self.assertEqual(code, 1)
                for line in ("cobra-ui: 3 tests ran, 0 failed", "cobra-navigation: 2 tests ran, 0 failed",
                             "CobraNavigation (Swift): 4 tests ran, 0 failed", "Did not finish successfully: "):
                    self.assertIn(line, printed)

    def test_a_job_that_nobody_can_run_fails(self):
        self.job_exits["ui.Large"], self.exits["sh"] = -9, 1
        code, printed = self.run_main("--simulators", "1")
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-navigation: 0 tests ran, 2 failed or did not finish", printed)
        self.assertRegex(printed, "Did not finish successfully: .*nav.Only.log")

    def test_a_job_that_ends_well_after_its_limit_still_fails(self):
        self.exits["spawn"], self.exit_when_killed = None, 0
        with mock.patch("time.monotonic", side_effect=itertools.count(step=100)):
            code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("cobra-ui: 3 tests ran, 0 failed", printed)
        self.assertIn("Did not finish successfully: ", printed)

    def test_a_build_that_hangs_fails(self):
        self.exits["gradle"] = None
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("Stopped after 30 minutes", printed)

    def test_a_module_whose_tests_cannot_be_listed_fails_alone(self):
        self.listing["cobra-ui"] = "  a test without a class\n"
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("FAILED cobra-ui: no test ran", printed)
        self.assertIn("cobra-navigation: 2 tests ran, 0 failed", printed)

    def test_a_missing_gradle_does_not_stop_the_swift_suite(self):
        self.gradle = None
        code, printed = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("Pass a Gradle 9.7.0 executable", printed)
        self.assertIn("FAILED cobra-ui: no test ran", printed)
        self.assertIn("CobraNavigation (Swift): 4 tests ran, 0 failed", printed)

    def test_kotlin_tests_are_never_taken_from_a_cache(self):
        self.run_main()
        for gradle in [command for command in self.commands if command[0] == self.gradle]:
            self.assertIn("--no-build-cache", gradle)

    def test_every_job_starts_after_every_simulator_is_ready(self):
        ready = []
        with mock.patch("run_ios_tests.run_jobs", side_effect=lambda *_: ready.append(list(self.commands)) or []):
            self.run_main()
        self.assertEqual([command[-1] for command in ready[0] if "bootstatus" in command], ["OWN1", "OWN2"])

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
                self.assertEqual(deleted, ["OWN1", "OWN2"])


if __name__ == "__main__":
    unittest.main()
