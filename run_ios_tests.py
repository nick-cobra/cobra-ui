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
import xml.etree.ElementTree as ElementTree

SOURCE = Path(__file__).resolve().parent
KOTLIN_MODULES = ("cobra-ui", "cobra-navigation")
KOTLIN_TASK = "iosSimulatorArm64Test"
SWIFT_SUITE = "CobraNavigation (Swift)"
SWIFT_RESULT = "ios-swift.xcresult"
TOOL_TIMEOUT_SECONDS = 30 * 60
PREBUILD_TIMEOUT_SECONDS = 20 * 60
CLEANUP_TIMEOUT_SECONDS = 2 * 60
DELETE_ATTEMPTS = 3
STOP_SIGNALS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP)
# By default Gradle starts the tests without booting the simulator. Compose then finds no Metal device.
# The results go to this run's own directory, so that no other run's results are counted.
GRADLE_SETUP = f"""allprojects {{
    afterEvaluate {{
        tasks.matching {{ it.name == "{KOTLIN_TASK}" }}.configureEach {{
            standalone.set(false)
            def results = new File(gradle.startParameter.projectProperties["iosTestResults"], project.name)
            binaryResultsDirectory.set(new File(results, "binary"))
            reports.junitXml.outputLocation.set(new File(results, "xml"))
            reports.html.outputLocation.set(new File(results, "html"))
        }}
    }}
}}
"""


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
    """Delete the simulator of this run, also when its creation was cut off. An error if that is impossible."""
    for attempt_number in range(1, DELETE_ATTEMPTS + 1):
        try:
            listing = json.loads(simctl("list", "devices", "--json", timeout=CLEANUP_TIMEOUT_SECONDS))
            for device in [device for devices in listing["devices"].values() for device in devices]:
                if device["name"] == name:
                    simctl("delete", device["udid"], timeout=CLEANUP_TIMEOUT_SECONDS)
            return
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            print(f"Could not delete the simulator of this run, attempt {attempt_number}: {error}", flush=True)
            time.sleep(1)
    raise RuntimeError(f"The simulator {name} may still be there. Check with: xcrun simctl list devices")


@contextmanager
def booted_simulator(on_booting=None):
    """A new simulator of this run only, so that no other simulator on the computer is changed."""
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
        udid = simctl("create", name, model["deviceTypeIdentifier"], model["runtime"]).strip()
        simctl("boot", udid)
        if on_booting is not None:
            on_booting()
            print("Pre-build finished", flush=True)
        simctl("bootstatus", udid, "-b")
        print("Simulator booted", flush=True)
        yield udid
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


def run_tool(command, log, timeout=TOOL_TIMEOUT_SECONDS):
    """Whether the tool finished successfully. Its output goes to the log."""
    print(f"Running {Path(command[0]).name}; log: {log}", flush=True)
    with log.open("w") as output:
        try:
            return subprocess.run(command, cwd=SOURCE, stdout=output, stderr=subprocess.STDOUT,
                                  timeout=timeout).returncode == 0
        except subprocess.TimeoutExpired:
            print(f"Stopped after {timeout // 60} minutes", flush=True)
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


def kotlin_results(module, output):
    """How many tests ran, how many failed, and the failures. Each test has its own element in the files."""
    ran, failures = 0, []
    for path in sorted((output / "ios-kotlin" / module / "xml").glob("*.xml")):
        for case in ElementTree.parse(path).getroot().iter("testcase"):
            ran += case.find("skipped") is None
            problems = case.findall("failure") + case.findall("error")
            if problems:
                failures.append(describe(f"{case.get('classname')}.{case.get('name')}", problems[0].get("message")))
    return ran, len(failures), failures


def run_kotlin_prebuild(gradle, output):
    executable = shutil.which(gradle)
    if executable is None:
        raise FileNotFoundError(f"{gradle} cannot be started. Pass a Gradle 9.7.0 executable with --gradle")
    tasks = [f":{module}:linkDebugTestIosSimulatorArm64" for module in KOTLIN_MODULES]
    return run_tool([str(Path(executable).absolute()), "-p", str(SOURCE), "--no-build-cache", "--console=plain",
                     *tasks], output / "ios-kotlin-prebuild.log", timeout=PREBUILD_TIMEOUT_SECONDS)


def run_kotlin(module, gradle, simulator, output):
    executable = shutil.which(gradle)
    if executable is None:
        raise FileNotFoundError(f"{gradle} cannot be started. Pass a Gradle 9.7.0 executable with --gradle")
    setup = output / "ios-kotlin.init.gradle"
    setup.write_text(GRADLE_SETUP)
    log_path = output / f"ios-kotlin-{module}.log"
    ok = run_tool([str(Path(executable).absolute()), "-p", str(SOURCE), "--no-build-cache", "--console=plain",
                   "--init-script", str(setup), f"-PiosTestResults={output / 'ios-kotlin'}",
                   f":{module}:{KOTLIN_TASK}", "--device", simulator, "--rerun"], log_path)
    if log_path.is_file():
        prefix = f"> Task :{module}:linkDebugTestIosSimulatorArm64"
        for line in log_path.read_text(errors="replace").splitlines():
            if line.startswith(prefix):
                print(line, flush=True)
    return ok


def run_swift(simulator, output):
    return run_tool(["xcodebuild", "test", "-scheme", "CobraNavigation",
                     "-destination", f"platform=iOS Simulator,id={simulator}",
                     "-derivedDataPath", str(output / "ios-swift"), "-resultBundlePath", str(output / SWIFT_RESULT),
                     "-parallel-testing-enabled", "NO"], output / "ios-swift.log")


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
    args = parser.parse_args(arguments)
    output = args.output.resolve() if args.output else Path(tempfile.mkdtemp(prefix="cobra-ui-ios-"))
    if args.output:
        output.mkdir(parents=True, exist_ok=False)

    with booted_simulator(on_booting=lambda: attempt(run_kotlin_prebuild, args.gradle, output)) as simulator:
        finished = {module: attempt(run_kotlin, module, args.gradle, simulator, output) for module in KOTLIN_MODULES}
        finished[SWIFT_SUITE] = attempt(run_swift, simulator, output)
        # Read only after all of them, so that a broken result of one suite does not stop another suite.
        passed = [report(module, lambda: kotlin_results(module, output)) for module in KOTLIN_MODULES]
        passed.append(report(SWIFT_SUITE, lambda: swift_results(output)))
        for suite, successful in finished.items():
            if not successful:
                print(f"The run of {suite} did not finish successfully. See its log in {output}", flush=True)
    return 0 if all(passed) and all(finished.values()) else 1


if __name__ == "__main__":
    sys.exit(main())
