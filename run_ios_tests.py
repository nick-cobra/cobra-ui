#!/usr/bin/env python3
"""Run the iOS simulator suites, and fail when any of them fails or runs no test."""

import argparse
from contextlib import contextmanager
import json
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import uuid

SOURCE = Path(__file__).resolve().parent
KOTLIN_MODULES = ("cobra-ui", "cobra-navigation")
KOTLIN_TASK = "linkDebugTestIosSimulatorArm64"
KOTLIN_TESTS = "build/bin/iosSimulatorArm64/debugTest"
SWIFT_SUITE = "CobraNavigation (Swift)"
SWIFT_RESULT = "ios-swift.xcresult"
TOOL_TIMEOUT_SECONDS = 30 * 60
# A request to stop is done within 60 seconds.
CLEANUP_SECONDS = 50
CLEANUP_COMMAND_SECONDS = 15
DELETE_ATTEMPTS = 3
STOP_SIGNALS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP)
# Most tests wait for animations, so two simulators take about half the time. A busy Mac can make such tests fail.
SIMULATORS = 2


def choose_simulator(listing):
    """The first available iPhone of the newest installed iOS."""
    candidates = []
    for runtime, devices in listing["devices"].items():
        match = re.search(r"\.iOS-([0-9-]+)$", runtime)
        if match:
            version = tuple(int(part) for part in match.group(1).split("-"))
            candidates += [(version, {**device, "runtime": runtime}) for device in devices
                           if device.get("isAvailable") and ".iPhone-" in device["deviceTypeIdentifier"]]
    if not candidates:
        raise ValueError("No available iPhone simulator")
    version, device = max(candidates, key=lambda candidate: candidate[0])
    return {**device, "version": ".".join(map(str, version))}


def read_output(*command, timeout=TOOL_TIMEOUT_SECONDS):
    return subprocess.run(command, check=True, stdout=subprocess.PIPE, text=True, timeout=timeout).stdout


def simctl(*arguments, **options):
    return read_output("xcrun", "simctl", *arguments, **options)


def delete_simulators(name):
    """Delete the simulators of this run, also when their creation was cut off. An error if that is impossible."""
    deadline = time.monotonic() + CLEANUP_SECONDS

    def clean(*arguments):
        return simctl(*arguments, timeout=max(1, min(CLEANUP_COMMAND_SECONDS, deadline - time.monotonic())))

    for attempt_number in range(1, DELETE_ATTEMPTS + 1):
        errors, own = [], []
        try:
            listing = json.loads(clean("list", "devices", "--json"))
            own = [device["udid"] for devices in listing["devices"].values() for device in devices if device["name"] == name]
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            errors.append(error)
        for udid in own:
            try:
                clean("delete", udid)
            except (OSError, subprocess.SubprocessError) as error:
                errors.append(error)
        if not errors:
            return
        print(f"Could not delete the simulators of this run, attempt {attempt_number}: {errors}", flush=True)
        if time.monotonic() > deadline:
            break
        time.sleep(1)
    raise RuntimeError(f"The simulators {name} may still be there. Check with: xcrun simctl list devices")


class StopRequests:
    """Ends the script at a request to stop. While they are held, requests are only remembered."""

    def __init__(self):
        self.received, self.held = [], False

    def __call__(self, number, _frame):
        self.received.append(number)
        if not self.held:
            self.obey()

    def obey(self):
        self.held = True
        if self.received:
            raise SystemExit(128 + self.received[0])

    @contextmanager
    def hold(self):
        self.held = True
        try:
            yield
        finally:
            self.held = False
            if self.received:
                self.obey()


@contextmanager
def booting_simulators(count):
    """New simulators of this run only, so that no other simulator on the computer is changed. They may still be booting."""
    model = choose_simulator(json.loads(simctl("list", "devices", "available", "--json")))
    print(f"The tests use {model['name']}, iOS {model['version']}", flush=True)
    name = f"cobra-ui-tests-{uuid.uuid4()}"
    stop = StopRequests()
    earlier_handlers = {number: signal.signal(number, stop) for number in STOP_SIGNALS}
    try:
        simulators = [simctl("create", name, model["deviceTypeIdentifier"], model["runtime"]).strip() for _ in range(count)]
        for udid in simulators:
            simctl("boot", udid)
        yield simulators, stop
    finally:
        try:
            stop.held = True  # A request to stop must not interrupt the deletion.
        finally:  # Also when a request arrives just before that.
            try:
                delete_simulators(name)
            finally:
                for number, handler in earlier_handlers.items():
                    signal.signal(number, handler)
    stop.obey()


def run_tool(command, log):
    """Whether the tool finished successfully. Its output goes to the log."""
    print(f"Running {Path(command[0]).name}; log: {log}", flush=True)
    with log.open("w") as output:
        try:
            return subprocess.run(command, cwd=SOURCE, stdout=output, stderr=subprocess.STDOUT,
                                  timeout=TOOL_TIMEOUT_SECONDS).returncode == 0
        except subprocess.TimeoutExpired:
            print(f"Stopped after {TOOL_TIMEOUT_SECONDS // 60} minutes", flush=True)
    return False


def attempt(run, *arguments):
    """Whether the run was successful. A tool that cannot be prepared or started does not stop the next one."""
    try:
        return run(*arguments)
    except OSError as error:
        print(f"Could not start: {error}", flush=True)
        return False


def describe(test, message):
    return f"{test}: {message.splitlines()[0]}" if message else test


def build_kotlin(module, gradle, output):
    """Build the tests, and keep a copy of them, so that a later build cannot change what this run tests."""
    executable = shutil.which(gradle)
    if executable is None:
        raise FileNotFoundError(f"{gradle} cannot be started. Pass a Gradle 9.7.0 executable with --gradle")
    built = run_tool([str(Path(executable).absolute()), "-p", str(SOURCE), "--no-build-cache", "--console=plain",
                      f":{module}:{KOTLIN_TASK}"], output / f"ios-kotlin-{module}.log")
    if built:
        shutil.copytree(SOURCE / module / KOTLIN_TESTS, output / "ios-kotlin-built" / module)
    return built


def kotlin_job(module, output, log, argument):
    tests = output / "ios-kotlin-built" / module / "test.kexe"
    return log, lambda simulator: ["xcrun", "simctl", "spawn", simulator, str(tests), argument]


def list_job(module, output):
    return kotlin_job(module, output, output / f"ios-kotlin-{module}-tests.log", "--ktest_list_tests")


def kotlin_tests(log):
    """The names of the tests of each class, as the built tests list them."""
    classes, name = {}, None
    for line in log.read_text().splitlines():
        if line.startswith(" ") and name:
            classes[name].append(f"{name}.{line.strip()}")
        elif re.fullmatch(r"\S+\.", line):
            name = line[:-1]
            classes[name] = []
        else:
            raise ValueError(f"Not a list of tests: {line!r}")
    return classes


def kotlin_jobs(module, classes, output):
    """One job for each class. The largest come first, so that they do not run alone at the end."""
    logs = output / "ios-kotlin" / module
    logs.mkdir(parents=True)
    return [kotlin_job(module, output, logs / f"{name}.log", f"--ktest_gradle_filter={name}")
            for name in sorted(classes, key=lambda name: -len(classes[name]))]


def kotlin_results(module, classes, output):
    """How many tests ran, how many failed, and the failures. A listed test without a result has failed, but did not run."""
    ran, failures = 0, []
    for name, tests in classes.items():
        path = output / "ios-kotlin" / module / f"{name}.log"
        log = path.read_text(errors="replace") if path.is_file() else ""
        results = {test: (result, text) for test, text, result in re.findall(
            r"^\[ RUN      \] (.+)\n((?:.*\n)*?)\[(?:       (OK)|  FAILED ) \] \1 \(\d+ ms\)$", log, re.MULTILINE)}
        skipped = set(re.findall(r"^\[  SKIPPED \] (.+)$", log, re.MULTILINE))
        for test in tests:
            if test in results:
                ran += 1
                result, text = results[test]
                if not result:
                    error = re.search(r"^[\w.$]*(?:Error|Exception|Throwable)\b.*", text, re.MULTILINE)
                    failures.append(describe(test, error[0] if error else text))
            elif test not in skipped:
                failures.append(describe(test, "it did not run to its end"))
    return ran, len(failures), failures


def swift_job(output):
    return output / "ios-swift.log", lambda simulator: [
        "xcodebuild", "test", "-scheme", "CobraNavigation", "-destination", f"platform=iOS Simulator,id={simulator}",
        "-derivedDataPath", str(output / "ios-swift"), "-resultBundlePath", str(output / SWIFT_RESULT),
        "-parallel-testing-enabled", "NO"]


def restart_job(simulator, output):
    script = 'xcrun simctl shutdown "$0" && xcrun simctl bootstatus "$0" -b'
    return output / f"restart-{simulator}.log", lambda _: ["sh", "-c", script, simulator]


def run_jobs(jobs, simulators, stop, output):
    """Give each simulator the next job as soon as it is free. The logs of the jobs that did not finish successfully.

    The tests are processes of the simulator, and can go on without the tool that started them. So a simulator restarts
    after a job that was cut off. One that cannot restart is taken out of the list."""
    waiting, running, unsuccessful = list(jobs), {}, []

    def start(simulator, job, restarts=False):
        log, command = job
        try:
            with stop.hold(), log.open("w") as text:
                process = subprocess.Popen(command(simulator), cwd=SOURCE, stdout=text, stderr=subprocess.STDOUT)
                running[simulator] = log, process, time.monotonic() + TOOL_TIMEOUT_SECONDS, restarts
        except OSError as error:
            print(f"Could not start: {error}", flush=True)
            unsuccessful.append(log)
            if restarts:
                simulators.remove(simulator)

    try:
        while running or (waiting and simulators):
            for simulator in list(simulators):
                if waiting and simulator not in running:
                    start(simulator, waiting.pop(0))
            time.sleep(0.1)
            for simulator, (log, process, deadline, restarts) in list(running.items()):
                late = process.poll() is None and time.monotonic() > deadline
                if late:
                    print(f"Stopped after {TOOL_TIMEOUT_SECONDS // 60} minutes: {log}", flush=True)
                    process.kill()
                    process.wait()
                if process.poll() is None:
                    continue
                del running[simulator]
                if late or process.returncode != 0:
                    unsuccessful.append(log)
                    if restarts:
                        simulators.remove(simulator)
                    elif late or process.returncode < 0:
                        start(simulator, restart_job(simulator, output), restarts=True)
    finally:
        for _, process, _, _ in running.values():
            process.kill()
    return unsuccessful + [log for log, _ in waiting]


def swift_results(output):
    if not (output / SWIFT_RESULT).exists():
        return 0, 0, []
    summary = json.loads(read_output(
        "xcrun", "xcresulttool", "get", "test-results", "summary", "--path", str(output / SWIFT_RESULT)))
    failures = [describe(failure.get("testIdentifierString") or "unnamed test", failure.get("failureText"))
                for failure in summary["testFailures"]]
    ran = summary["passedTests"] + summary["failedTests"] + summary["expectedFailures"]
    return ran, summary["failedTests"], failures


def report(name, read_results):
    """Print the result of one suite. Whether it ran tests and all of them passed."""
    try:
        ran, failed, failures = read_results()
    except Exception as error:  # Whatever is wrong with the files, this suite fails and the others are reported.
        print(f"FAILED {name}: its results cannot be read: {error!r}")
        return False
    if failed:
        print("\n  ".join([f"FAILED {name}: {ran} tests ran, {failed} failed or did not finish", *failures]))
    elif ran <= 0:
        print(f"FAILED {name}: no test ran")
    else:
        print(f"{name}: {ran} tests ran, 0 failed")
    return ran > 0 and not failed


def main(arguments=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", default=str(Path(__file__).resolve().with_name("gradlew")),
                        help="Another Gradle 9.7.0 executable, in place of this repository's own")
    parser.add_argument("--output", type=Path, help="A new directory for logs and results")
    parser.add_argument("--simulators", type=int, default=SIMULATORS, help="How many simulators share the tests")
    args = parser.parse_args(arguments)
    if args.simulators < 1:
        parser.error("--simulators must be at least 1")
    output = args.output.resolve() if args.output else Path(tempfile.mkdtemp(prefix="cobra-ui-ios-"))
    if args.output:
        output.mkdir(parents=True, exist_ok=False)

    with booting_simulators(args.simulators) as (simulators, stop):
        built = [module for module in KOTLIN_MODULES if attempt(build_kotlin, module, args.gradle, output)]
        for simulator in simulators:
            simctl("bootstatus", simulator)
        lists = {module: list_job(module, output) for module in built}
        unsuccessful = run_jobs(lists.values(), simulators, stop, output)
        classes = {module: {} for module in KOTLIN_MODULES}
        for module, (log, _) in lists.items():
            try:
                if log not in unsuccessful:
                    classes[module] = kotlin_tests(log)
            except (OSError, ValueError) as error:
                print(f"Could not list the tests of {module}: {error}", flush=True)
        jobs = [swift_job(output), *(job for module in KOTLIN_MODULES for job in kotlin_jobs(module, classes[module], output))]
        print(f"Running {len(jobs)} jobs on {len(simulators)} simulator(s); logs: {output}", flush=True)
        unsuccessful += run_jobs(jobs, simulators, stop, output)
        # Read only after all of them, so that a broken result of one suite does not stop another suite.
        passed = [report(module, lambda: kotlin_results(module, classes[module], output)) for module in KOTLIN_MODULES]
        passed.append(report(SWIFT_SUITE, lambda: swift_results(output)))
        for log in unsuccessful:
            print(f"Did not finish successfully: {log}", flush=True)
    return 0 if all(passed) and not unsuccessful else 1


if __name__ == "__main__":
    sys.exit(main())
