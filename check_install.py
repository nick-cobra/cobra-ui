#!/usr/bin/env python3
"""Check that a new app can install Cobra UI, and that the versions released before Maven Central still install."""

import argparse
import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import zipfile

REPOSITORY = "https://github.com/nick-cobra/cobra-ui"
# The SHA-256 of each released manifest, so that a changed manifest is found as well.
OLD_RELEASES = {
    "0.2.0": "0f3d50ceb65f30fc64ab88f41dd1c0c3d3a6182870e144443221d30be216fbc7",
    "0.2.1": "72db0590a8a11ad816b460f331798e2eada066584fbc107daaad4c80060a6d94",
    "0.2.2": "6401bcef6c026c47148b485087ffbbb10bdfa47a3614934d2d0e7b050fd46408",
}

SETTINGS = """pluginManagement {{
    repositories {{
        google()
        mavenCentral()
    }}
}}

dependencyResolutionManagement {{
    repositories {{
{replacement}        google()
        mavenCentral()
    }}
}}

rootProject.name = "cobra-ui-new-app"
"""
# Only for a version that is not on Maven Central: this one group comes from another repository.
REPLACEMENT = """        exclusiveContent {{
            forRepository {{ maven {{ url = uri("{url}") }} }}
            filter {{ includeGroup("io.github.nick-cobra") }}
        }}
"""
BUILD = """plugins {{
    kotlin("multiplatform") version "2.4.20"
    kotlin("plugin.compose") version "2.4.20"
    id("org.jetbrains.compose") version "1.13.0"
    id("com.android.kotlin.multiplatform.library") version "9.2.1"
}}

kotlin {{
    jvmToolchain(21)
    android {{
        namespace = "newapp"
        compileSdk {{ version = release(37) {{ minorApiLevel = 1 }} }}
        minSdk = 26
    }}
    listOf(iosArm64(), iosSimulatorArm64()).forEach {{ it.binaries.framework {{ baseName = "NewApp" }} }}
    sourceSets.commonMain.dependencies {{
        implementation("io.github.nick-cobra:cobra-ui:{version}")
        implementation("io.github.nick-cobra:cobra-navigation:{version}")
    }}
}}
"""
SOURCE = """package newapp

import androidx.compose.runtime.Composable
import cobra.navigation.NavigationExitDisposition
import cobra.ui.CobraTheme

@Composable
fun App(content: @Composable () -> Unit) = CobraTheme { content() }

fun usesNavigation(value: NavigationExitDisposition): String = value.toString()
"""
TASKS = ("assemble", "linkDebugFrameworkIosArm64", "linkDebugFrameworkIosSimulatorArm64")
# What each target leaves behind. Gradle can skip the Apple tasks and still succeed.
RESULTS = {
    "Android": "outputs/aar/cobra-ui-new-app.aar",
    "iOS devices": "bin/iosArm64/debugFramework/NewApp.framework/NewApp",
    "the iOS simulator": "bin/iosSimulatorArm64/debugFramework/NewApp.framework/NewApp",
}


def write_project(directory, version, repository=None):
    source = directory / "src/commonMain/kotlin/App.kt"
    source.parent.mkdir(parents=True)
    source.write_text(SOURCE)
    replacement = REPLACEMENT.format(url=repository) if repository else ""
    (directory / "settings.gradle.kts").write_text(SETTINGS.format(replacement=replacement))
    (directory / "build.gradle.kts").write_text(BUILD.format(version=version))
    (directory / "gradle.properties").write_text("org.gradle.jvmargs=-Xmx4g\nandroid.useAndroidX=true\n")


def build_project(gradle, output, version, repository=None):
    """Compile a new project for Android, an iOS device and the simulator, starting with an empty Gradle cache."""
    project = output / "project"
    project.mkdir(parents=True)
    write_project(project, version, repository)
    command = [gradle, "-p", str(project), "--gradle-user-home", str(output / "gradle-home"),
               "--no-daemon", "--no-build-cache", "--console=plain", *TASKS]
    log = output / "build.log"
    print(f"Building a new project with {version} from {repository or 'Maven Central'}; log: {log}", flush=True)
    # Gradle would also read this shared cache of downloaded files.
    environment = {name: value for name, value in os.environ.items() if name != "GRADLE_RO_DEP_CACHE"}
    with log.open("w") as file:
        subprocess.run(command, stdout=file, stderr=subprocess.STDOUT, check=True, env=environment)
    missing = [target for target, path in RESULTS.items() if not (project / "build" / path).is_file()]
    if missing:
        raise ValueError(f"The build made nothing for {', '.join(missing)}. See {log}")
    print("The new project compiled for Android, iOS devices and the iOS simulator", flush=True)


def download(url, tries=5):
    """The public bytes at URL. No request carries a sign-in."""
    for attempt in range(1, tries + 1):
        try:
            with urllib.request.urlopen(url, timeout=120) as answer:
                return answer.read()
        except urllib.error.HTTPError as error:
            with error:
                if error.code == 404 or attempt == tries:
                    raise ValueError(f"{url}: {error.code}") from None
        except OSError as error:
            if attempt == tries:
                raise ValueError(f"{url}: {error}") from None
        time.sleep(2 ** attempt)


def check_release(version, manifest_sha256, fetch=download, remote_refs=None):
    """Compare one old release's manifest, tags and every Maven file with what was released."""
    content = fetch(f"{REPOSITORY}/releases/download/v{version}/release-manifest.json")
    if hashlib.sha256(content).hexdigest() != manifest_sha256:
        raise ValueError(f"The release manifest of {version} has changed")
    manifest = json.loads(content)
    refs = remote_refs if remote_refs is not None else read_remote_tags()
    for tag, commit in ((manifest["sourceTag"], manifest["sourceCommit"]),
                        (manifest["mavenTag"], manifest["mavenCommit"])):
        if refs.get(tag) != commit:
            raise ValueError(f"The tag {tag} is {refs.get(tag) or 'missing'}, expected {commit}")

    def differs(item):
        path, sha256 = item
        return None if hashlib.sha256(fetch(manifest["mavenRepository"] + path)).hexdigest() == sha256 else path

    files = manifest["artifactsSha256"]
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        different = [path for path in pool.map(differs, files.items()) if path]
    if different:
        raise ValueError(f"Changed files in {version}: {', '.join(different)}")
    print(f"{version}: the manifest, both tags and all {len(files)} Maven files are unchanged", flush=True)
    return manifest


def _is_in_git_repo(path):
    return any(
        (parent / ".git").exists()
        or (
            (parent / "HEAD").is_file()
            and (
                (parent / "commondir").is_file()
                or (
                    (parent / "objects").is_dir()
                    and ((parent / "refs").is_dir() or (parent / "reftable").is_dir())
                )
            )
        )
        for parent in (path, *path.parents)
    )


def _temp_base_outside_repo(candidates=None):
    if candidates is None:
        raw_candidates = []
        try:
            raw_candidates.append(tempfile.gettempdir())
        except FileNotFoundError:
            pass
        for name in ("TMPDIR", "TEMP", "TMP"):
            value = os.environ.get(name)
            if value:
                raw_candidates.append(value)
        raw_candidates.extend(
            (r"c:\temp", r"c:\tmp", r"\temp", r"\tmp") if os.name == "nt" else ("/tmp", "/var/tmp", "/usr/tmp")
        )
        candidates = raw_candidates
    seen = set()
    for raw in candidates:
        try:
            candidate = Path(raw).resolve()
            usable = (
                candidate not in seen
                and candidate.is_dir()
                and os.access(candidate, os.W_OK | os.X_OK)
            )
        except (OSError, RuntimeError, ValueError):
            continue
        if not usable:
            continue
        seen.add(candidate)
        if not _is_in_git_repo(candidate):
            return str(candidate)
    raise ValueError("Cannot find a temporary directory outside any Git repository")


def read_remote_tags():
    env = {name: value for name, value in os.environ.items() if not name.startswith("GIT_")}
    with tempfile.TemporaryDirectory(dir=_temp_base_outside_repo()) as empty:
        empty_path = Path(empty).resolve()
        env.update(
            HOME=str(empty_path),
            XDG_CONFIG_HOME=str(empty_path),
            GIT_CONFIG_GLOBAL=os.devnull,
            GIT_CONFIG_NOSYSTEM="1",
            GIT_ATTR_NOSYSTEM="1",
            GIT_DIR=str(empty_path),
        )
        if os.name == "nt":
            env["USERPROFILE"] = str(empty_path)
        listing = subprocess.check_output(
            ["git", "ls-remote", "--refs", "--tags", f"{REPOSITORY}.git"],
            cwd=str(empty_path),
            env=env,
            text=True,
        )
    return {ref[len("refs/tags/"):]: commit for commit, ref in (line.split("\t") for line in listing.splitlines())}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", default=str(Path(__file__).resolve().with_name("gradlew")),
                        help="Another Gradle 9.7.0 executable, in place of this repository's own")
    parser.add_argument("--output", type=Path, required=True, help="A new directory for the project, its Gradle cache and the log")
    commands = parser.add_subparsers(dest="command", required=True)
    new = commands.add_parser("new-app", help="Install one version in a new project")
    new.add_argument("--version", required=True)
    new.add_argument("--bundle", type=Path, help="Before publication: a bundle.zip, in place of Maven Central")
    commands.add_parser("old-releases", help="Check every file of 0.2.0, 0.2.1 and 0.2.2, and install 0.2.2")
    args = parser.parse_args()
    gradle = shutil.which(args.gradle)
    if gradle is None:
        parser.error(f"{args.gradle} cannot be started. Pass a Gradle 9.7.0 executable with --gradle")
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    try:
        if args.command == "new-app":
            repository = None
            if args.bundle:
                with zipfile.ZipFile(args.bundle) as archive:
                    archive.extractall(output / "bundle")
                repository = (output / "bundle").as_uri()
            build_project(gradle, output, args.version, repository)
        else:
            refs = read_remote_tags()
            manifests = [check_release(version, sha256, remote_refs=refs) for version, sha256 in OLD_RELEASES.items()]
            build_project(gradle, output, manifests[-1]["version"], manifests[-1]["mavenRepository"])
    except ValueError as error:
        sys.exit(str(error))
    except subprocess.CalledProcessError as error:
        sys.exit(f"{error.cmd[0]} failed with code {error.returncode}. See the log in {output}")


if __name__ == "__main__":
    main()
