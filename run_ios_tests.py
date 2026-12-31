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
KOTLIN_TESTS = "build/bin/iosSimulatorArm64/debugTest/test.kexe"
SWIFT_SUITE = "CobraNavigation (Swift)"
SWIFT_RESULT = "ios-swift.xcresult"
TOOL_TIMEOUT_SECONDS = 30 * 60
CLEANUP_TIMEOUT_SECONDS = 2 * 60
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


def delete_simulator(name):
    """Delete the simulators of this run, also when their creation was cut off. An error if that is impossible."""
    for attempt_number in range(1, DELETE_ATTEMPTS + 1):
        try:
            listing = json.loads(simctl("list", "devices", "--json", timeout=CLEANUP_TIMEOUT_SECONDS))
            for device in [device for devices in listing["devices"].values() for device in devices]:
                if device["name"] == name:
                    simctl("delete", device["udid"], timeout=CLEANUP_TIMEOUT_SECONDS)
            return
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            print(f"Could not delete the simulators of this run, attempt {attempt_number}: {error}", flush=True)
            time.sleep(1)
    raise RuntimeError(f"The simulator {name} may still be there. Check with: xcrun simctl list devices")


@contextmanager
def booting_simulators(count):
    """New simulators of this run only, so that no other simulator on the computer is changed. They may still be booting."""
    model = choose_simulator(json.loads(simctl("list", "devices", "available", "--json")))
    print(f"The tests use {model['name']}, iOS {model['version']}", flush=True)
    name = f"cobra-ui-tests-{uuid.uuid4()}"
    requests = []

    def hold_back():
        for number in STOP_SIGNALS:
            signal.signal(number, lambda number, _frame: requests.append(number))

    def stop(number, _frame):
        requests.append(number)
        hold_back()
        raise SystemExit(128 + number)

    earlier_handlers = {number: signal.signal(number, stop) for number in STOP_SIGNALS}
    try:
        simulators = [simctl("create", name, model["deviceTypeIdentifier"], model["runtime"]).strip() for _ in range(count)]
        for udid in simulators:
            simctl("boot", udid)
        yield simulators
    finally:
        try:
            hold_back()  # A request to stop must not interrupt the deletion.
        finally:  # Also when a request arrives just before that.
            try:
                delete_simulator(name)
            finally:
                for number, handler in earlier_handlers.items():
                    signal.signal(number, handler)
    if requests:
        raise SystemExit(128 + requests[0])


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
    executable = shutil.which(gradle)
    if executable is None:
        raise FileNotFoundError(f"{gradle} cannot be started. Pass a Gradle 9.7.0 executable with --gradle")
    return run_tool([str(Path(executable).absolute()), "-p", str(SOURCE), "--no-build-cache", "--console=plain",
                     f":{module}:{KOTLIN_TASK}"], output / f"ios-kotlin-{module}.log")


def kotlin_command(module, simulator, *arguments):
    return ["xcrun", "simctl", "spawn", simulator, str(SOURCE / module / KOTLIN_TESTS), *arguments]


def kotlin_tests(module, simulator):
    """The names of the tests of each class, as the built tests list them."""
    classes = {}
    try:
        for line in read_output(*kotlin_command(module, simulator, "--ktest_list_tests")).splitlines():
            if line.startswith(" "):
                classes[name].append(f"{name}.{line.strip()}")
            elif line.endswith("."):
                name = line[:-1]
                classes[name] = []
    except (OSError, subprocess.SubprocessError) as error:
        print(f"Could not list the tests of {module}: {error}", flush=True)
        return {}
    return classes


def kotlin_jobs(module, classes, output):
    """One job for each class. The largest come first, so that they do not run alone at the end."""
    logs = output / "ios-kotlin" / module
    logs.mkdir(parents=True)
    return [(logs / f"{name}.log", lambda simulator, name=name: kotlin_command(module, simulator, f"--ktest_gradle_filter={name}.*"))
            for name in sorted(classes, key=lambda name: -len(classes[name]))]


def kotlin_results(module, classes, output):
    """How many tests ran, how many failed, and the failures. A listed test without a result has failed."""
    ran, failures = 0, []
    for name, tests in classes.items():
        path = output / "ios-kotlin" / module / f"{name}.log"
        log = path.read_text(errors="replace") if path.is_file() else ""
        for test in tests:
            if f"[  SKIPPED ] {test}\n" in log:
                continue
            ran += 1
            if f"[  FAILED  ] {test} (" in log:
                failures.append(describe(test, log.split(f"[ RUN      ] {test}\n")[-1]))
            elif f"[       OK ] {test} (" not in log:
                failures.append(describe(test, "it did not run to its end"))
    return ran, len(failures), failures


def swift_job(output):
    return output / "ios-swift.log", lambda simulator: [
        "xcodebuild", "test", "-scheme", "CobraNavigation", "-destination", f"platform=iOS Simulator,id={simulator}",
        "-derivedDataPath", str(output / "ios-swift"), "-resultBundlePath", str(output / SWIFT_RESULT),
        "-parallel-testing-enabled", "NO"]


def run_jobs(jobs, simulators):
    """Give each simulator the next job as soon as it is free. The logs of the jobs that did not finish successfully."""
    waiting, running, unsuccessful = list(jobs), {}, []
    try:
        while waiting or running:
            for simulator in simulators:
                if waiting and simulator not in running:
                    log, command = waiting.pop(0)
                    try:
                        with log.open("w") as output:
                            process = subprocess.Popen(command(simulator), cwd=SOURCE, stdout=output, stderr=subprocess.STDOUT)
                        running[simulator] = log, process, time.monotonic() + TOOL_TIMEOUT_SECONDS
                    except OSError as error:
                        print(f"Could not start: {error}", flush=True)
                        unsuccessful.append(log)
            time.sleep(0.1)
            for simulator, (log, process, deadline) in list(running.items()):
                if process.poll() is None and time.monotonic() > deadline:
                    print(f"Stopped after {TOOL_TIMEOUT_SECONDS // 60} minutes: {log}", flush=True)
                    process.kill()
                    process.wait()
                    # The tests are processes of the simulator, and go on without the tool that started them.
                    simctl("shutdown", simulator)
                    simctl("bootstatus", simulator, "-b")
                if process.poll() is not None:
                    if process.returncode != 0:
                        unsuccessful.append(log)
                    del running[simulator]
    finally:
        for _, process, _ in running.values():
            process.kill()
            process.wait()
    return unsuccessful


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
    if ran <= 0:
        print(f"FAILED {name}: no test ran")
    elif failed:
        print("\n  ".join([f"FAILED {name}: {failed} of {ran} tests failed", *failures]))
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

    with booting_simulators(args.simulators) as simulators:
        built = {module: attempt(build_kotlin, module, args.gradle, output) for module in KOTLIN_MODULES}
        for simulator in simulators:
            simctl("bootstatus", simulator)
        classes = {module: kotlin_tests(module, simulators[0]) if built[module] else {} for module in KOTLIN_MODULES}
        jobs = [swift_job(output), *(job for module in KOTLIN_MODULES for job in kotlin_jobs(module, classes[module], output))]
        print(f"Running {len(jobs)} jobs on {len(simulators)} simulator(s); logs: {output}", flush=True)
        unsuccessful = run_jobs(jobs, simulators)
        # Read only after all of them, so that a broken result of one suite does not stop another suite.
        passed = [report(module, lambda: kotlin_results(module, classes[module], output)) for module in KOTLIN_MODULES]
        passed.append(report(SWIFT_SUITE, lambda: swift_results(output)))
        for log in unsuccessful:
            # CI shows these logs. See the workflow.
            print(f"Did not finish successfully: {log}", flush=True)
        (output / "unsuccessful.txt").write_text("".join(f"{log}\n" for log in unsuccessful))
    return 0 if all(passed) and all(built.values()) and not unsuccessful else 1


if __name__ == "__main__":
    sys.exit(main())
