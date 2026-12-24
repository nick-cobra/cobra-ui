#!/usr/bin/env python3
"""Run the iOS simulator suites, and fail when any of them fails or runs no test."""

import argparse
from contextlib import contextmanager
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ElementTree

SOURCE = Path(__file__).resolve().parent
KOTLIN_MODULES = ("cobra-ui", "cobra-navigation")
KOTLIN_TASK = "iosSimulatorArm64Test"
SWIFT_SUITE = "CobraNavigation (Swift)"
TOOL_TIMEOUT_SECONDS = 30 * 60
# By default Gradle starts the tests without booting the simulator. Compose then finds no Metal device.
BOOTED_SIMULATOR = f"""allprojects {{
    tasks.matching {{ it.name == "{KOTLIN_TASK}" }}.configureEach {{ standalone.set(false) }}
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
                           if device.get("isAvailable") and device["name"].startswith("iPhone")]
    if not candidates:
        raise ValueError("No available iPhone simulator")
    version, device = max(candidates, key=lambda candidate: candidate[0])
    return {**device, "version": ".".join(map(str, version))}


def simctl(*arguments):
    return subprocess.run(["xcrun", "simctl", *arguments], check=True, stdout=subprocess.PIPE, text=True,
                          timeout=TOOL_TIMEOUT_SECONDS).stdout


@contextmanager
def booted_simulator():
    """A new simulator of this run only, so that no other simulator on the computer is changed."""
    model = choose_simulator(json.loads(simctl("list", "devices", "available", "--json")))
    print(f"The tests use {model['name']}, iOS {model['version']}", flush=True)
    udid = simctl("create", "cobra-ui-tests", model["deviceTypeIdentifier"], model["runtime"]).strip()
    try:
        simctl("bootstatus", udid, "-b")
        yield udid
    finally:
        for action in ("shutdown", "delete"):
            subprocess.run(["xcrun", "simctl", action, udid], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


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


def describe(test, message):
    return f"{test}: {message.splitlines()[0]}" if message else test


def kotlin_results(module):
    ran, failed = 0, []
    for path in sorted((SOURCE / module / "build/test-results" / KOTLIN_TASK).glob("*.xml")):
        suite = ElementTree.parse(path).getroot()
        ran += int(suite.get("tests", 0)) - int(suite.get("skipped", 0))
        failed += [describe(f"{case.get('classname')}.{case.get('name')}", problem.get("message"))
                   for case in suite.iter("testcase") for problem in [*case.findall("failure"), *case.findall("error")][:1]]
    return ran, failed


def run_kotlin(gradle, simulator, output):
    for module in KOTLIN_MODULES:
        earlier = SOURCE / module / "build/test-results" / KOTLIN_TASK
        if earlier.exists():
            shutil.rmtree(earlier)
    booted = output / "booted-simulator.init.gradle"
    booted.write_text(BOOTED_SIMULATOR)
    # One Gradle build for both modules. --continue lets the second suite run when the first one fails.
    tasks = [part for module in KOTLIN_MODULES
             for part in (f":{module}:{KOTLIN_TASK}", "--device", simulator, "--rerun")]
    finished = run_tool([gradle, "-p", str(SOURCE), "--no-build-cache", "--continue", "--console=plain",
                         "--init-script", str(booted), *tasks], output / "ios-kotlin.log")
    return finished, {module: kotlin_results(module) for module in KOTLIN_MODULES}


def run_swift(simulator, output):
    bundle = output / "ios-swift.xcresult"
    finished = run_tool(["xcodebuild", "test", "-scheme", "CobraNavigation",
                         "-destination", f"platform=iOS Simulator,id={simulator}",
                         "-derivedDataPath", str(output / "ios-swift"), "-resultBundlePath", str(bundle),
                         "-parallel-testing-enabled", "NO"], output / "ios-swift.log")
    try:
        summary = json.loads(subprocess.run(
            ["xcrun", "xcresulttool", "get", "test-results", "summary", "--path", str(bundle)],
            check=True, stdout=subprocess.PIPE, text=True).stdout)
    except (subprocess.CalledProcessError, json.JSONDecodeError):
        return finished, (0, [])
    failed = [describe(failure.get("testIdentifierString") or "unnamed test", failure.get("failureText"))
              for failure in summary.get("testFailures", [])]
    failed += ["unnamed test"] * (summary.get("failedTests", 0) - len(failed))
    return finished, (summary.get("totalTestCount", 0) - summary.get("skippedTests", 0), failed)


def main(arguments=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", default="gradle", help="Installed Gradle 9.7.0 executable")
    parser.add_argument("--output", type=Path, help="A new directory for logs and results")
    args = parser.parse_args(arguments)
    gradle = shutil.which(args.gradle)
    if gradle is None:
        parser.error("Install Gradle 9.7.0 or pass its executable with --gradle")
    output = args.output.resolve() if args.output else Path(tempfile.mkdtemp(prefix="cobra-ui-ios-"))
    if args.output:
        output.mkdir(parents=True, exist_ok=False)

    with booted_simulator() as simulator:
        kotlin_finished, results = run_kotlin(gradle, simulator, output)
        swift_finished, results[SWIFT_SUITE] = run_swift(simulator, output)

    passed = True
    for name, (ran, failed) in results.items():
        if ran <= 0:
            print(f"FAILED {name}: no test ran")
        elif failed:
            print(f"FAILED {name}: {len(failed)} of {ran} tests failed")
            print("\n".join(f"  {test}" for test in failed))
        else:
            print(f"{name}: {ran} tests ran, 0 failed")
        passed = passed and ran > 0 and not failed
    for tool, finished in (("Gradle", kotlin_finished), ("xcodebuild", swift_finished)):
        if not finished:
            print(f"{tool} did not finish successfully. See its log in {output}")
    return 0 if passed and kotlin_finished and swift_finished else 1


if __name__ == "__main__":
    sys.exit(main())
