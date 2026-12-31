#!/usr/bin/env python3
"""Build an isolated source copy and both coordinate-only samples, retaining the proof."""

import argparse
import errno
import hashlib
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile
import time
import urllib.parse

import central_files

GROUP = "io.github.nick-cobra"
FAMILIES = ("cobra-ui", "cobra-navigation")
# What each sample build really compiles against, and the modules that have to be there.
ANDROID = {"debugRuntimeClasspath": "android"}
APPLE = {"iosArm64CompileKlibraries": "iosarm64", "iosSimulatorArm64CompileKlibraries": "iossimulatorarm64"}
# Gives each sample project a task that writes down where its Cobra modules came from, in the same build.
ORIGINS = """
def configurationNames = [":androidApp": %s, ":shared": %s]
gradle.beforeProject { project ->
    def names = configurationNames[project.path]
    if (names == null) return
    project.tasks.register("cobraOrigins") {
        def configurations = names.collect { project.configurations.getByName(it) }
        def output = new File(project.property("cobraOrigins"))
        def repositories = (gradle.settings.dependencyResolutionManagement.repositories + project.repositories)
            .groupBy { it.name }.collectEntries { name, all -> [name, all.collect { it.url.toString() }.join(" ")] }
        doLast {
            output.text = configurations.collectMany { configuration ->
                def isModule = { it instanceof org.gradle.api.artifacts.component.ModuleComponentIdentifier }
                def components = configuration.incoming.resolutionResult.allComponents
                    .findAll { it.moduleVersion.group == "%s" }
                def files = configuration.incoming.artifactView { view ->
                    view.componentFilter { isModule(it) && it.group == "%s" }
                }.artifacts.artifacts
                components.collect { component -> [
                    configuration.name, component.moduleVersion.name, isModule(component.id) ? "module" : "project",
                    // Also for a module without files, such as the one that only points at the targets.
                    repositories[component.repositoryName] ?: "no known repository",
                    *files.findAll { it.id.componentIdentifier == component.id }.collect { it.file.canonicalPath }
                ].join("\\t") }
            }.join("\\n")
        }
    }
}
""" % (json.dumps(list(ANDROID)), json.dumps(list(APPLE)), GROUP, GROUP)


def check_origins(origins, configurations, repository):
    """Check that the sample's build took both libraries from the repository, as published modules."""
    repository = Path(repository).resolve()
    published = {hashlib.sha256(path.read_bytes()).hexdigest() for path in repository.rglob("*") if path.is_file()}
    found = {}
    for line in origins.splitlines():
        configuration, module, kind, origin, *files = line.split("\t")
        if kind != "module":
            raise ValueError(f"The sample used {module} from source in {configuration}")
        address = urllib.parse.urlsplit(origin)
        if address.scheme != "file" or Path(urllib.parse.unquote(address.path)).resolve() != repository:
            raise ValueError(f"The sample found {module} in another place in {configuration}: {origin}")
        for file in files:
            # Not the path: Gradle takes a file from its own cache when that has the same bytes.
            if hashlib.sha256(Path(file).read_bytes()).hexdigest() not in published:
                raise ValueError(f"The sample took other bytes of {module} in {configuration}: {file}")
        found[configuration, module] = files
    for configuration, target in configurations.items():
        for family in FAMILIES:
            if not found.get((configuration, f"{family}-{target}")):
                raise ValueError(f"The sample did not use {family}-{target} in {configuration}")


def check_repository(repository, version, android_only=False):
    """Check the actual root/target metadata and the bytes it advertises."""
    repository = Path(repository).resolve()
    suffixes = ("", "-android") if android_only else ("", "-android", "-iosarm64", "-iossimulatorarm64")
    modules = [family + suffix for family in FAMILIES for suffix in suffixes]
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
        family = next(family for family in FAMILIES if module == family or module.startswith(family + "-"))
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


def chmod_in_root_fd(root_fd, rel_path):
    """Open rel_path strictly under an already-pinned root_fd with O_NOFOLLOW/O_DIRECTORY and fchmod its descriptor."""
    flags = os.O_RDONLY | getattr(os, "O_DIRECTORY", 0) | getattr(os, "O_NOFOLLOW", 0)
    fd = root_fd
    owned = False
    try:
        for part in rel_path.parts:
            next_fd = os.open(part, flags, dir_fd=fd)
            if owned:
                os.close(fd)
            fd = next_fd
            owned = True
        st = os.fstat(fd)
        if stat.S_ISDIR(st.st_mode):
            os.fchmod(fd, st.st_mode | stat.S_IWUSR | stat.S_IXUSR)
    finally:
        if owned:
            os.close(fd)


def remove_tree(path, retries=10, delay=0.5):
    """Remove a private tree, fixing only in-root directories via a pinned root descriptor and retrying transient races."""
    target_root = Path(path)
    dir_flags = os.O_RDONLY | getattr(os, "O_DIRECTORY", 0) | getattr(os, "O_NOFOLLOW", 0)

    def is_missing_error(exc):
        return isinstance(exc, FileNotFoundError) or (
            isinstance(exc, tuple) and len(exc) > 0 and issubclass(exc[0], FileNotFoundError)
        )

    if not target_root.exists() and not target_root.is_symlink():
        return
    try:
        root_fd = os.open(target_root, dir_flags)
    except FileNotFoundError:
        if not target_root.exists() and not target_root.is_symlink():
            return
        raise

    def make_writable(func, target, exc):
        if is_missing_error(exc):
            return
        target_path = Path(target)
        for candidate in (target_path.parent, target_path):
            try:
                rel = candidate.relative_to(target_root)
                chmod_in_root_fd(root_fd, rel)
            except (ValueError, OSError):
                continue
        try:
            func(target)
        except FileNotFoundError:
            return

    try:
        for attempt in range(retries):
            try:
                if not target_root.exists() and not target_root.is_symlink():
                    return
                if sys.version_info >= (3, 12):
                    shutil.rmtree(target_root, onexc=make_writable)
                else:
                    shutil.rmtree(target_root, onerror=make_writable)
                if not target_root.exists() and not target_root.is_symlink():
                    return
                last_error = OSError(errno.ENOTEMPTY, f"Directory still exists after removal: {target_root}", str(target_root))
            except OSError as exc:
                if not target_root.exists() and not target_root.is_symlink():
                    return
                if exc.errno not in (errno.ENOTEMPTY, errno.EBUSY, errno.ENOENT):
                    raise
                last_error = exc
            if attempt + 1 == retries:
                raise last_error
            time.sleep(delay)
    finally:
        os.close(root_fd)


def link_downloads(gradle_home, target):
    """Make a read-only dependency cache for Gradle out of links to every download except this library's packages."""
    downloads = gradle_home / "caches" / "modules-2"
    files = downloads / "files-2.1"
    if not files.is_dir():
        return None
    target.mkdir()
    for source in [*downloads.glob("metadata-*"), *files.iterdir()]:
        if source.is_dir() and source.name != GROUP:
            link = target / source.relative_to(downloads.parent)
            link.parent.mkdir(parents=True, exist_ok=True)
            link.symlink_to(source.resolve(), target_is_directory=True)
    return target


def decode_output(value):
    if value is None:
        return ""
    if isinstance(value, bytes):
        return value.decode("utf-8", errors="replace")
    return str(value)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", default=str(Path(__file__).resolve().with_name("gradlew")),
                        help="Another Gradle 9.7.0 executable, in place of this repository's own")
    parser.add_argument("--output", type=Path, help="A new directory for source, Maven artifacts and logs")
    parser.add_argument("--android-only", action="store_true", help="Skip Apple compilation on non-macOS hosts")
    parser.add_argument("--coverage", action="store_true", help="Produce module-owned Android XML/HTML coverage")
    parser.add_argument("--version", default="0.4.0", help="Expected coordinates in this development publication")
    parser.add_argument("--check-contracts", action="store_true", help="Check compiler ABI snapshots, published metadata/payloads and the files that Maven Central requires")
    parser.add_argument("--failure-fixture", action="store_true", help="Add an intentionally failing test only to the isolated copy")
    args = parser.parse_args()
    gradle = shutil.which(args.gradle)
    if gradle is None:
        parser.error(f"{args.gradle} cannot be started. Pass a Gradle 9.7.0 executable with --gradle")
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

    # Gradle would also read this shared cache of downloaded files.
    environment = {name: value for name, value in os.environ.items() if name != "GRADLE_RO_DEP_CACHE"}

    def run(name, directory, *tasks, repository=repository, check=True, environment=environment):
        # The repository enables the build cache; outputs cached from another checkout carry its source paths.
        command = [gradle, "-p", str(directory), f"-PpackagingRepository={repository}", "--no-build-cache", "--console=plain", *tasks]
        print(f"Running {name}; log: {output / (name + '.log')}", flush=True)
        with (output / f"{name}.log").open("w") as log:
            return subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, check=check, env=environment)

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
    script = output / "origins.init.gradle"
    script.write_text(ORIGINS)
    builds = [("android", ANDROID, ":androidApp", ":androidApp:assembleDebug")]
    if not args.android_only:
        builds.append(("apple", APPLE, ":shared", ":shared:assemblePackagingSampleDebugXCFramework"))
    for name, configurations, project, task in builds:
        origins = output / f"{name}-origins.txt"
        run(f"{name}-consumer", consumer, "--init-script", str(script), f"-PcobraOrigins={origins}",
            *([":shared:testAndroidHostTest"] if name == "android" else []), task, f"{project}:cobraOrigins")
        check_origins(origins.read_text(), configurations, repository)
    reference = isolated / "samples" / "reference"
    reference_tasks = {
        "android": [":shared:testAndroidHostTest", ":androidApp:testDebugUnitTest", ":androidApp:assembleDebug"],
        "apple": [":shared:assembleReferenceSharedDebugXCFramework"],
    }
    for name, configurations, project, _ in builds:
        origins = output / f"{name}-reference-origins.txt"
        run(f"{name}-reference", reference, "--init-script", str(script), f"-PcobraOrigins={origins}",
            *reference_tasks[name], f"{project}:cobraOrigins")
        check_origins(origins.read_text(), configurations, repository)
    if args.check_contracts:
        # The library source is beside the sample, so a missing package must stop the build and not be replaced.
        caller_gradle_home = Path(os.environ["GRADLE_USER_HOME"]) if os.environ.get("GRADLE_USER_HOME") else Path.home() / ".gradle"
        wrapper_dists = caller_gradle_home / "wrapper" / "dists"
        use_daemon = len(builds) > 1
        shared_downloads = link_downloads(caller_gradle_home, output / "gradle-downloads")
        isolated_environment = {**environment, **({"GRADLE_RO_DEP_CACHE": str(shared_downloads)} if shared_downloads else {})}
        for family in FAMILIES:
            incomplete = output / f"maven-without-{family}"
            shutil.copytree(repository, incomplete, ignore=shutil.ignore_patterns(family, f"{family}-*"))
            # One fresh Gradle user home per missing family (seeding only wrapper/dists, never caches) so nothing
            # remembers earlier packages, while android and apple checks for the same incomplete repo reuse its daemon.
            home = output / f"gradle-home-without-{family}"
            home.mkdir(parents=True, exist_ok=False)
            if wrapper_dists.is_dir():
                shutil.copytree(wrapper_dists, home / "wrapper" / "dists")
            check_error = None
            stop_error = None
            try:
                for name, _, _, task in builds:
                    log = f"{name}-without-{family}"
                    daemon_args = () if use_daemon else ("--no-daemon",)
                    failed = run(log, consumer, "--gradle-user-home", str(home), *daemon_args, task,
                                 repository=incomplete, check=False, environment=isolated_environment).returncode
                    if not failed or f"Could not find {GROUP}:{family}:" not in (output / f"{log}.log").read_text():
                        raise ValueError(f"The sample's {name} build did not stop because {family} was missing")
            except BaseException as exc:
                check_error = exc
                raise
            finally:
                if use_daemon:
                    try:
                        stop_result = subprocess.run(
                            [gradle, "-p", str(consumer), "--gradle-user-home", str(home), "--stop"],
                            capture_output=True,
                            check=False,
                            env=environment,
                        )
                    except OSError as exc:
                        stop_error = RuntimeError(f"Failed to stop Gradle daemon for {home}: {exc}")
                    else:
                        if stop_result.returncode != 0:
                            detail = (decode_output(stop_result.stderr) or decode_output(stop_result.stdout)).strip()
                            suffix = f": {detail}" if detail else ""
                            stop_error = RuntimeError(
                                f"Failed to stop Gradle daemon for {home} (exit {stop_result.returncode}){suffix}"
                            )
                if stop_error is not None:
                    if check_error is None:
                        raise stop_error
                    if hasattr(check_error, "add_note"):
                        check_error.add_note(str(stop_error))
                    else:
                        check_error.args = (*check_error.args, str(stop_error))
                    try:
                        print(stop_error, file=sys.stderr, flush=True)
                    except OSError:
                        pass
            remove_tree(home)
        central_files.check_files(repository, args.version, args.android_only)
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
        print(f"To build the iOS sample in {consumer / 'ios'} from these packages, give xcodebuild "
              f"PACKAGING_REPOSITORY={repository}")


if __name__ == "__main__":
    main()
