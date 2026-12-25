#!/usr/bin/env python3
"""Build an isolated source copy and both coordinate-only samples, retaining the proof."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile


def check_repository(repository, version, android_only=False):
    """Check the actual root/target metadata and the bytes it advertises."""
    repository = Path(repository).resolve()
    suffixes = ("", "-android") if android_only else ("", "-android", "-iosarm64", "-iossimulatorarm64")
    families = ("cobra-ui", "cobra-navigation")
    modules = [family + suffix for family in families for suffix in suffixes]
    metadata_paths = {
        module: repository / "io/github/nick-cobra" / module / version / f"{module}-{version}.module"
        for module in modules
    }
    digests = {}
    for module, path in metadata_paths.items():
        if not path.is_file():
            raise ValueError(f"Missing published module: {module}")
        data = json.loads(path.read_text())
        component = data.get("component", {})
        family = next(family for family in families if module == family or module.startswith(family + "-"))
        component_module = family if component.get("url") else module
        if any(component.get(key) != value for key, value in (
            ("group", "io.github.nick-cobra"), ("module", component_module), ("version", version)
        )):
            raise ValueError(f"Published coordinate does not match {module}:{version}")
        if component.get("url") and (path.parent / component["url"]).resolve() != metadata_paths[family].resolve():
            raise ValueError(f"Published component coordinate points to unexpected metadata: {module}")
        payloads = 0
        is_root = module == family
        required_targets = {family + suffix for suffix in suffixes if suffix}
        seen_targets = set()
        for variant in data.get("variants", []):
            for dependency in variant.get("dependencies", []):
                group = dependency.get("group", "")
                if group == "app.cobrahq" or group.startswith("app.cobrahq."):
                    raise ValueError(f"Cobra dependency in published module: {module}")
                if group == "io.github.nick-cobra" and dependency.get("version", {}).get("requires") != version:
                    raise ValueError(f"Dependency coordinate does not match {version}")
            target = variant.get("available-at")
            if target:
                target_module = target.get("module")
                family_targets = {family + suffix for suffix in ("-android", "-iosarm64", "-iossimulatorarm64")}
                if (target.get("group") != "io.github.nick-cobra" or target.get("version") != version
                        or target_module not in family_targets):
                    raise ValueError(f"Target coordinate does not match {module}:{version}")
                expected_target = repository / "io/github/nick-cobra" / target_module / version / f"{target_module}-{version}.module"
                if (path.parent / target["url"]).resolve() != expected_target.resolve():
                    raise ValueError(f"Target coordinate resolves to unexpected metadata: {module}")
                if is_root:
                    seen_targets.add(target_module)
            for artifact in variant.get("files", []):
                payload = (path.parent / artifact["url"]).resolve()
                if not payload.is_relative_to(repository):
                    raise ValueError(f"Published artifact points outside repository: {module}")
                if not payload.is_file():
                    raise ValueError(f"Missing published payload: {module}")
                digest = hashlib.sha256(payload.read_bytes()).hexdigest()
                if artifact.get("sha256") != digest:
                    raise ValueError(f"Published payload digest mismatch: {module}")
                digests[str(payload.relative_to(repository))] = digest
                payloads += 1
        if is_root:
            missing_targets = sorted(required_targets - seen_targets)
            if missing_targets:
                raise ValueError(f"Missing target redirects in {module}: {', '.join(missing_targets)}")
        if not payloads:
            raise ValueError(f"Missing published payload variants: {module}")
    return {"version": version, "androidOnly": android_only, "modules": modules, "payloads": digests}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", default="gradle", help="Installed Gradle 9.7.0 executable")
    parser.add_argument("--output", type=Path, help="A new directory for source, Maven artifacts and logs")
    parser.add_argument("--android-only", action="store_true", help="Skip Apple compilation on non-macOS hosts")
    parser.add_argument("--coverage", action="store_true", help="Produce module-owned Android XML/HTML coverage")
    parser.add_argument("--version", default="0.2.2", help="Expected coordinates in this development publication")
    parser.add_argument("--check-contracts", action="store_true", help="Check compiler ABI snapshots and published metadata/payloads")
    parser.add_argument("--failure-fixture", action="store_true", help="Add an intentionally failing test only to the isolated copy")
    args = parser.parse_args()
    gradle = shutil.which(args.gradle)
    if gradle is None:
        parser.error("Install Gradle 9.7.0 or pass its executable with --gradle")
    source = Path(__file__).resolve().parent
    output = args.output.resolve() if args.output else Path(tempfile.mkdtemp(prefix="cobra-ui-"))
    if output.is_relative_to(source):
        raise ValueError("Verification output must be outside the source tree")
    if args.output:
        output.mkdir(parents=True, exist_ok=False)
    isolated = output / "source"
    shutil.copytree(
        source,
        isolated,
        ignore=shutil.ignore_patterns("build", ".git", ".gradle", ".kotlin", ".build", ".swiftpm", "Artifacts", "local.properties", "__pycache__"),
    )
    source_digests = {
        str(path.relative_to(isolated)): hashlib.sha256(path.read_bytes()).hexdigest()
        for path in sorted(isolated.rglob("*")) if path.is_file()
    }
    if args.failure_fixture:
        fixture = isolated / "cobra-navigation/src/commonTest/kotlin/cobra/navigation/ExtractionFailureFixtureTest.kt"
        fixture.write_text('''package cobra.navigation
import kotlin.test.Test
import kotlin.test.fail
class ExtractionFailureFixtureTest {
    @Test fun failsTheActualLane() { fail("cobra-ui-isolated-failure-fixture") }
}
''')
    repository = output / "maven"
    repository.mkdir()
    repository_option = f"-PpackagingRepository={repository}"

    def run(name, directory, *tasks):
        # The repository enables the build cache; outputs cached from another checkout carry its source paths.
        command = [gradle, "-p", str(directory), repository_option, "--no-build-cache", "--console=plain", *tasks]
        print(f"Running {name}; log: {output / (name + '.log')}", flush=True)
        with (output / f"{name}.log").open("w") as log:
            subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, check=True)

    publications = ["publishAllPublicationsToPackagingRepository"]
    if args.android_only:
        publications = [
            f":{module}:publish{publication}PublicationToPackagingRepository"
            for module in ("cobra-ui", "cobra-navigation")
            for publication in ("KotlinMultiplatform", "Android")
        ]
    tests = [f":{module}:testAndroidHostTest" for module in ("cobra-ui", "cobra-navigation")]
    if args.check_contracts and not args.android_only:
        tests += [f":{module}:checkKotlinAbi" for module in ("cobra-ui", "cobra-navigation")]
    if args.coverage:
        tests += [
            f":{module}:kover{format}ReportAndroid"
            for module in ("cobra-ui", "cobra-navigation") for format in ("Xml", "Html")
        ]
    run("publish", isolated, *publications, *tests)
    consumer = isolated / "samples" / "packaging"
    reference = isolated / "samples" / "reference"
    run("android-consumer", consumer, ":shared:testAndroidHostTest", ":androidApp:assembleDebug")
    run("android-reference", reference,
        ":shared:testAndroidHostTest", ":androidApp:testDebugUnitTest", ":androidApp:assembleDebug")
    if not args.android_only:
        for name, sample, framework in (("apple-consumer", consumer, "PackagingSample"),
                                        ("apple-reference", reference, "ReferenceShared")):
            run(name, sample, f":shared:assemble{framework}DebugXCFramework")
            artifacts = sample / "ios" / "Artifacts"
            artifacts.mkdir()
            shutil.copytree(
                sample / "shared" / "build" / "XCFrameworks" / "debug" / f"{framework}.xcframework",
                artifacts / f"{framework}.xcframework",
            )
    manifest = {
        "source": str(isolated),
        "consumer": str(consumer),
        "reference": str(reference),
        "repository": str(repository),
        "androidOnly": args.android_only,
        "sources": source_digests,
        "artifacts": {
            str(path.relative_to(repository)): hashlib.sha256(path.read_bytes()).hexdigest()
            for path in sorted(repository.rglob("*")) if path.is_file()
        },
        **({"contracts": check_repository(repository, args.version, args.android_only)}
           if args.check_contracts else {}),
    }
    (output / "proof.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(f"Packaging verification passed: {output}", flush=True)
    if not args.android_only:
        print(f"Run the Swift package tests from {consumer / 'ios'} on an explicitly selected simulator.")


if __name__ == "__main__":
    main()
