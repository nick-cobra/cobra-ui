"""Finite checks for the generated-artifact contract, independent of Gradle caches."""
import contextlib
import errno
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import stat
import tempfile
import unittest
from unittest import mock

import verify_packaging


class PublishedContractTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.repository = Path(self.directory.name)
        self.version = "0.1.0"
        self.modules = {}
        for family in ("cobra-ui", "cobra-navigation"):
            for suffix in ("", "-android", "-iosarm64", "-iossimulatorarm64"):
                module = family + suffix
                directory = self.repository / "io/github/nick-cobra" / module / self.version
                directory.mkdir(parents=True)
                payload = directory / "payload.bin"
                payload.write_bytes(module.encode())
                metadata = {"component": {"group": "io.github.nick-cobra", "module": module, "version": self.version},
                            "variants": [{"name": "api", "files": [{"url": "payload.bin", "sha256": hashlib.sha256(payload.read_bytes()).hexdigest()}]}]}
                path = directory / f"{module}-{self.version}.module"
                path.write_text(json.dumps(metadata))
                self.modules[module] = path
        for family in ("cobra-ui", "cobra-navigation"):
            for suffix in ("-android", "-iosarm64", "-iossimulatorarm64"):
                module = family + suffix
                self.alter(module, lambda data, family=family: data["component"].update(
                    module=family, url=f"../../{family}/{self.version}/{family}-{self.version}.module"))
                self.alter(family, lambda data, module=module: data["variants"].append({
                    "name": module, "available-at": {"group": "io.github.nick-cobra", "module": module,
                    "version": self.version, "url": f"../../{module}/{self.version}/{module}-{self.version}.module"}}))

    def check(self):
        return verify_packaging.check_repository(self.repository, self.version, android_only=False)

    def alter(self, module, change):
        path = self.modules[module]
        data = json.loads(path.read_text())
        change(data)
        path.write_text(json.dumps(data))

    def test_complete_generated_root_and_platform_set_is_accepted(self):
        self.assertEqual(len(self.check()["modules"]), 8)

    def test_android_only_does_not_claim_unbuilt_apple_targets(self):
        for module, path in self.modules.items():
            if "-ios" in module:
                path.unlink()
        report = verify_packaging.check_repository(self.repository, self.version, android_only=True)
        self.assertEqual(len(report["modules"]), 4)
        self.assertTrue(report["androidOnly"])

    def test_mixed_platform_version_is_refused(self):
        self.alter("cobra-ui-iosarm64", lambda data: data["component"].update(version="0.0.1"))
        with self.assertRaisesRegex(ValueError, "coordinate"):
            self.check()

    def test_missing_platform_is_not_ios_proof(self):
        self.modules["cobra-navigation-iossimulatorarm64"].unlink()
        with self.assertRaisesRegex(ValueError, "Missing"):
            self.check()

    def test_corrupt_published_bytes_are_refused(self):
        (self.modules["cobra-ui-android"].parent / "payload.bin").write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "digest"):
            self.check()

    def test_cobra_dependency_is_refused(self):
        self.alter("cobra-navigation", lambda data: data["variants"][0].update(
            dependencies=[{"group": "app.cobrahq", "module": "shared", "version": {"requires": "1"}}]))
        with self.assertRaisesRegex(ValueError, "Cobra"):
            self.check()

    def test_available_target_cannot_redirect_to_a_different_version(self):
        self.alter("cobra-ui", lambda data: data["variants"].append({"name": "android",
            "available-at": {"url": "../other.module", "group": "io.github.nick-cobra", "module": "cobra-ui-android", "version": "0.0.1"}}))
        with self.assertRaisesRegex(ValueError, "coordinate"):
            self.check()

    def test_root_cannot_redirect_to_the_other_components_platform_artifact(self):
        self.alter("cobra-ui", lambda data: data["variants"].append({"name": "wrong-family",
            "available-at": {"url": "../../cobra-navigation-android/0.1.0/cobra-navigation-android-0.1.0.module",
            "group": "io.github.nick-cobra", "module": "cobra-navigation-android", "version": self.version}}))
        with self.assertRaisesRegex(ValueError, "coordinate"):
            self.check()

    def test_root_missing_all_platform_redirects_is_refused(self):
        for family in ("cobra-ui", "cobra-navigation"):
            self.alter(family, lambda data: data.update(
                variants=[v for v in data["variants"] if "available-at" not in v]))
        with self.assertRaisesRegex(ValueError, "Missing target redirects"):
            self.check()

    def test_root_missing_one_platform_redirect_is_refused(self):
        self.alter("cobra-ui", lambda data: data.update(
            variants=[v for v in data["variants"]
                      if v.get("available-at", {}).get("module") != "cobra-ui-iosarm64"]))
        with self.assertRaisesRegex(ValueError, "cobra-ui-iosarm64"):
            self.check()

    def test_artifact_reference_cannot_escape_repository(self):
        self.alter("cobra-ui", lambda data: data["variants"][0]["files"][0].update(url="../../../../../../outside.bin"))
        with self.assertRaisesRegex(ValueError, "outside"):
            self.check()


def origins_of(repository, configurations):
    """What the sample's build writes down when everything comes from the repository."""
    lines = []
    for configuration, target in configurations.items():
        for module in (f"cobra-ui-{target}", f"cobra-navigation-{target}"):
            file = Path(repository) / f"{module}.klib"
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(module)
            lines.append(f"{configuration}\t{module}\tmodule\t{Path(repository).as_uri()}/\t{file}")
    return "\n".join(lines)


class OriginsTest(unittest.TestCase):
    def check(self, origins):
        verify_packaging.check_origins(origins, verify_packaging.APPLE, self.repository)

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name).resolve()
        self.repository = self.directory / "maven"
        self.origins = origins_of(self.repository, verify_packaging.APPLE)

    def test_packages_from_the_repository_pass(self):
        self.check(f"{self.origins}\niosArm64CompileKlibraries\tcobra-ui\tmodule\t{self.repository.as_uri()}/")

    def test_the_library_source_is_refused(self):
        self.assertEqual(self.origins.count("\tmodule"), 4)
        with self.assertRaisesRegex(ValueError, "cobra-navigation-iossimulatorarm64 from source"):
            self.check(self.origins[::-1].replace("\tmodule"[::-1], "\tproject"[::-1], 1)[::-1])

    def test_only_a_file_with_the_published_bytes_is_accepted(self):
        cached = self.directory / "cache.klib"
        origins = self.origins.replace(f"\t{self.repository}/cobra-ui-iosarm64.klib", f"\t{cached}")
        self.assertNotEqual(origins, self.origins)
        cached.write_text("cobra-ui-iosarm64")
        self.check(origins)
        cached.write_text("another build")
        with self.assertRaisesRegex(ValueError, "other bytes of cobra-ui-iosarm64 .*cache.klib"):
            self.check(origins)

    def test_another_repository_is_refused(self):
        here = self.repository.as_uri()
        for origin in (f"{here}-old/", f"{here}/ {here}-old/", "https://repo.maven.apache.org/maven2/",
                       f"https://example.org{self.repository}/", "no known repository"):
            with self.subTest(origin), self.assertRaisesRegex(ValueError, "found cobra-ui in another place"):
                self.check(f"{self.origins}\niosArm64CompileKlibraries\tcobra-ui\tmodule\t{origin}")

    def test_every_module_needs_a_file_in_every_configuration(self):
        lines = self.origins.splitlines()
        self.assertEqual(len(lines), 4)
        for index, line in enumerate(lines):
            for rest in ([], [line.rsplit("\t", 1)[0]]):
                with self.subTest(line, rest=rest), self.assertRaisesRegex(ValueError, "did not use"):
                    self.check("\n".join(lines[:index] + rest + lines[index + 1:]))


class IsolatedBuildTest(unittest.TestCase):
    def verify(
        self,
        *arguments,
        unnoticed=None,
        reason="Could not find io.github.nick-cobra:{}:0.4.0.",
        bad_reason_for=None,
        caller_gradle_home=None,
        stop_returncode=0,
        stop_stderr=None,
        stop_exception=None,
        precreate_home=None,
    ):
        """Run the whole verifier with a stand-in for Gradle. `unnoticed` builds although a package is missing."""
        commands, stops, homes, events = [], [], [], []
        self.homes, self.stops, self.events = homes, stops, events
        self.shared_downloads = {}
        self.stderr = ""
        unnoticed_set = {unnoticed} if isinstance(unnoticed, str) else set(unnoticed or ())
        bad_reason_set = {bad_reason_for} if isinstance(bad_reason_for, str) else set(bad_reason_for or ())

        with tempfile.TemporaryDirectory() as directory:
            out_dir = (Path(directory) / "out").resolve()
            self.last_output = out_dir

            def gradle(command, stdout=None, env=None, **_):
                shared = (env or {}).get("GRADLE_RO_DEP_CACHE")
                self.shared_downloads["stop" if "--stop" in command else Path(stdout.name).stem] = shared and (
                    shared, Path(shared).is_dir() and {
                        str(path.relative_to(shared)): os.readlink(path) if path.is_symlink() else "directory" if path.is_dir()
                        else "file" for path in Path(shared).rglob("*")})
                if "--stop" in command:
                    home = Path(command[command.index("--gradle-user-home") + 1])
                    stops.append(command)
                    events.append(("stop", home, command))
                    if stop_exception is not None:
                        raise stop_exception
                    stderr_value = (
                        stop_stderr
                        if stop_stderr is not None
                        else (b"stop failed" if stop_returncode else b"")
                    )
                    return mock.Mock(returncode=stop_returncode, stdout=b"", stderr=stderr_value)
                log_stem = Path(stdout.name).stem
                if precreate_home and log_stem == "apple-consumer":
                    (out_dir / precreate_home).mkdir(parents=True, exist_ok=True)
                home_record = None
                if "--gradle-user-home" in command:
                    home = Path(command[command.index("--gradle-user-home") + 1])
                    entries = sorted(
                        str(path.relative_to(home))
                        for path in home.rglob("*")
                        if path.is_file()
                    )
                    top_level = sorted(path.name for path in home.glob("*"))
                    home_record = (log_stem, home, top_level, entries, command)
                    events.append(("build", log_stem, home, command))
                    (home / "caches").mkdir(parents=True, exist_ok=True)
                commands.append(command)
                if home_record is not None:
                    homes.append(home_record)
                options = dict(option[2:].split("=") for option in command if option.startswith("-P"))
                repository = Path(options["packagingRepository"])
                if "cobraOrigins" in options:
                    apple = ":shared:cobraOrigins" in command
                    Path(options["cobraOrigins"]).write_text(
                        origins_of(repository, verify_packaging.APPLE if apple else verify_packaging.ANDROID))
                family = repository.name.partition("maven-without-")[2]
                if log_stem in bad_reason_set:
                    stdout.write("Another problem")
                else:
                    stdout.write(reason.format(family))
                return mock.Mock(returncode=0 if not family or log_stem in unnoticed_set else 1)

            arguments = ["verify_packaging.py", "--output", str(out_dir), *arguments]
            effective_gradle_home = caller_gradle_home if caller_gradle_home is not None else Path(directory) / "empty-gradle-home"
            env_patch = mock.patch.dict(os.environ, {"GRADLE_USER_HOME": str(effective_gradle_home)}, clear=False)
            stderr_buffer = io.StringIO()
            with env_patch, mock.patch("sys.argv", arguments), mock.patch("shutil.which", return_value="gradle"), \
                    mock.patch("central_files.check_files"), \
                    mock.patch("verify_packaging.check_repository", return_value={}), \
                    mock.patch("subprocess.run", side_effect=gradle), \
                    contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(stderr_buffer):
                try:
                    verify_packaging.main()
                finally:
                    self.stderr = stderr_buffer.getvalue()
                    self.remaining_homes = sorted(p.name for p in out_dir.glob("gradle-home-*")) if out_dir.exists() else []
                    self.shared_directory_exists = (out_dir / "gradle-downloads").exists()
                    self.home_exists = {
                        family: (out_dir / f"gradle-home-without-{family}").exists()
                        for family in verify_packaging.FAMILIES
                    }
        return commands

    def test_no_gradle_build_may_reuse_outputs_from_the_build_cache(self):
        commands = self.verify("--check-contracts")
        self.assertEqual(len(commands), 9)
        for command in commands:
            self.assertIn("--no-build-cache", command)

    def tasks(self, commands, sample):
        return [task for command in commands if command[command.index("-p") + 1].endswith(sample)
                for task in command if task.startswith(":")]

    def test_the_reference_app_is_tested_and_built_from_the_published_packages(self):
        android = [":shared:testAndroidHostTest", ":androidApp:testDebugUnitTest", ":androidApp:assembleDebug",
                   ":androidApp:cobraOrigins"]
        apple = [":shared:assembleReferenceSharedDebugXCFramework", ":shared:cobraOrigins"]
        commands = self.verify()
        self.assertEqual(self.tasks(commands, "samples/reference"), android + apple)
        for command in commands:
            self.assertIn(f"-PpackagingRepository={self.last_output / 'maven'}", command)
        self.assertEqual(self.tasks(self.verify("--android-only"), "samples/reference"), android)

    def test_the_packaging_sample_checks_still_run(self):
        android = [":shared:testAndroidHostTest", ":androidApp:assembleDebug", ":androidApp:cobraOrigins"]
        apple = [":shared:assemblePackagingSampleDebugXCFramework", ":shared:cobraOrigins"]
        self.assertEqual(self.tasks(self.verify(), "samples/packaging"), android + apple)
        self.assertEqual(self.tasks(self.verify("--android-only"), "samples/packaging"), android)

    def test_a_reference_app_that_uses_the_library_source_is_refused(self):
        checked = []

        def check(origins, configurations, repository):
            checked.append(configurations)
            if len(checked) == 3:
                raise ValueError("from source")

        with mock.patch("verify_packaging.check_origins", side_effect=check), \
                self.assertRaisesRegex(ValueError, "from source"):
            self.verify()
        self.assertEqual(checked, [verify_packaging.ANDROID, verify_packaging.APPLE, verify_packaging.ANDROID])

    def test_negative_builds_use_one_isolated_home_per_family_with_wrapper_dists_only(self):
        with tempfile.TemporaryDirectory() as fake_home_dir:
            fake_home = Path(fake_home_dir)
            wrapper_zip = fake_home / "wrapper/dists/gradle-9.7.0-bin/hash/gradle-9.7.0-bin.zip"
            wrapper_zip.parent.mkdir(parents=True)
            wrapper_zip.write_text("zip-bytes")
            # Make the seeded wrapper directory and file read-only to prove private-copy cleanup handles read-only modes.
            wrapper_zip.chmod(0o444)
            wrapper_zip.parent.chmod(0o555)
            cached_cobra = fake_home / "caches/modules-2/files-2.1/io.github.nick-cobra/cobra-ui/0.4.0/cobra-ui.klib"
            cached_cobra.parent.mkdir(parents=True)
            cached_cobra.write_text("cached-cobra")

            try:
                self.verify("--check-contracts", caller_gradle_home=fake_home)
                ui_home = self.last_output / "gradle-home-without-cobra-ui"
                nav_home = self.last_output / "gradle-home-without-cobra-navigation"
                self.assertEqual(
                    [(event[0], event[1], event[2]) if event[0] == "build" else (event[0], None, event[1]) for event in self.events],
                    [
                        ("build", "android-without-cobra-ui", ui_home),
                        ("build", "apple-without-cobra-ui", ui_home),
                        ("stop", None, ui_home),
                        ("build", "android-without-cobra-navigation", nav_home),
                        ("build", "apple-without-cobra-navigation", nav_home),
                        ("stop", None, nav_home),
                    ],
                )
                # Every macOS negative build omits --no-daemon and keeps --no-build-cache.
                for _, _, _, _, command in self.homes:
                    self.assertNotIn("--no-daemon", command)
                    self.assertIn("--no-build-cache", command)
                # First build of each family sees only wrapper/dists (zero caches or io.github.nick-cobra files).
                for idx in (0, 2):
                    _, _, top_level, entries, _ = self.homes[idx]
                    self.assertEqual(top_level, ["wrapper"])
                    self.assertEqual(entries, ["wrapper/dists/gradle-9.7.0-bin/hash/gradle-9.7.0-bin.zip"])
                    self.assertFalse(any("io.github.nick-cobra" in entry or entry.startswith("caches") for entry in entries))
                # Both per-family --stop commands are issued after their builds and both homes are removed.
                self.assertEqual(len(self.stops), 2)
                self.assertEqual(self.remaining_homes, [])
                self.assertEqual(self.home_exists, {"cobra-ui": False, "cobra-navigation": False})

                # Single-build --android-only uses distinct per-family homes, --no-daemon, no --stop, and removes both homes.
                self.verify("--check-contracts", "--android-only", caller_gradle_home=fake_home)
                android_ui_home = self.last_output / "gradle-home-without-cobra-ui"
                android_nav_home = self.last_output / "gradle-home-without-cobra-navigation"
                self.assertEqual(
                    [(log_stem, home) for log_stem, home, *_ in self.homes],
                    [
                        ("android-without-cobra-ui", android_ui_home),
                        ("android-without-cobra-navigation", android_nav_home),
                    ],
                )
                for _, _, top_level, entries, command in self.homes:
                    self.assertEqual(top_level, ["wrapper"])
                    self.assertEqual(entries, ["wrapper/dists/gradle-9.7.0-bin/hash/gradle-9.7.0-bin.zip"])
                    self.assertIn("--no-daemon", command)
                self.assertEqual(self.stops, [])
                self.assertEqual(self.remaining_homes, [])
                self.assertEqual(self.home_exists, {"cobra-ui": False, "cobra-navigation": False})
            finally:
                wrapper_zip.parent.chmod(0o755)
                wrapper_zip.chmod(0o644)

    def test_only_the_missing_package_builds_reuse_downloads_and_never_this_librarys_packages(self):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory).resolve()
            modules = home / "caches/modules-2"
            for name in ("files-2.1/io.github.nick-cobra/cobra-ui/0.4.0/hash/cobra-ui.klib",
                         "files-2.1/androidx.core/core/1.0/hash/core.aar",
                         "metadata-2.107/descriptors/module.bin", "modules-2.lock"):
                (modules / name).parent.mkdir(parents=True, exist_ok=True)
                (modules / name).write_text(name)
            before = {path: path.stat().st_mtime_ns for path in home.rglob("*")}
            links = {"modules-2": "directory", "modules-2/files-2.1": "directory",
                     **{f"modules-2/{name}": str(modules / name) for name in ("files-2.1/androidx.core", "metadata-2.107")}}

            for arguments in ([], ["--android-only"]):
                with self.subTest(arguments), mock.patch.dict(os.environ, GRADLE_RO_DEP_CACHE="/shared"):
                    self.verify("--check-contracts", *arguments, caller_gradle_home=home)
                negative = {name for name in self.shared_downloads if "-without-" in name}
                self.assertEqual(len(negative), 2 if arguments else 4)
                for name, shared in self.shared_downloads.items():
                    self.assertEqual(
                        shared, (str(self.last_output / "gradle-downloads"), links) if name in negative else None, name)
            self.assertEqual({path: path.stat().st_mtime_ns for path in home.rglob("*")}, before)

            # With this library's packages alone the directory is there, and empty.
            for name in ("files-2.1/androidx.core", "metadata-2.107"):
                shutil.rmtree(modules / name)
            self.verify("--check-contracts", caller_gradle_home=home)
            self.assertEqual(self.shared_downloads["android-without-cobra-ui"],
                             (str(self.last_output / "gradle-downloads"), {}))

        # Without earlier downloads there is nothing to share, and no directory.
        with mock.patch.dict(os.environ, GRADLE_RO_DEP_CACHE="/shared"):
            self.verify("--check-contracts")
        self.assertEqual(set(self.shared_downloads.values()), {None})
        self.assertFalse(self.shared_directory_exists)

    def test_preexisting_family_home_is_refused(self):
        with self.assertRaises(FileExistsError):
            self.verify("--check-contracts", precreate_home="gradle-home-without-cobra-ui")
        self.assertEqual(self.homes, [])

    def test_daemon_shutdown_and_cleanup_failures_are_surfaced_without_masking_check_error(self):
        with self.assertRaisesRegex(RuntimeError, "Failed to stop Gradle daemon"):
            self.verify("--check-contracts", stop_returncode=1, stop_stderr=b"bad bytes \xff\xfe")
        self.assertEqual(self.remaining_homes, ["gradle-home-without-cobra-ui"])

        with self.assertRaisesRegex(ValueError, "did not stop") as err:
            self.verify(
                "--check-contracts",
                unnoticed="android-without-cobra-ui",
                stop_returncode=1,
                stop_stderr=b"daemon stop failed \xff",
            )
        self.assertIn("Failed to stop Gradle daemon", self.stderr)
        attached = "\n".join(getattr(err.exception, "__notes__", ()) or [str(arg) for arg in err.exception.args])
        self.assertIn("Failed to stop Gradle daemon", attached)
        self.assertEqual(self.remaining_homes, ["gradle-home-without-cobra-ui"])

        # Even if writing the shutdown diagnostic to stderr fails with OSError, the original ValueError is preserved.
        class FailingStderr:
            def write(self, _text):
                raise OSError("broken stderr pipe")

            def flush(self):
                raise OSError("broken stderr pipe")

        with mock.patch("sys.stderr", FailingStderr()):
            with self.assertRaisesRegex(ValueError, "did not stop") as err:
                with tempfile.TemporaryDirectory() as directory:
                    out_dir = (Path(directory) / "out").resolve()
                    def gradle_fail(command, stdout=None, **_):
                        if "--stop" in command:
                            return mock.Mock(returncode=1, stdout=b"", stderr=b"stop failed")
                        if stdout is not None:
                            stdout.write("Could not find io.github.nick-cobra:cobra-ui:0.4.0.")
                        if ":androidApp:cobraOrigins" in command or ":shared:cobraOrigins" in command:
                            options = dict(option[2:].split("=") for option in command if option.startswith("-P"))
                            apple = ":shared:cobraOrigins" in command
                            Path(options["cobraOrigins"]).write_text(
                                origins_of(Path(options["packagingRepository"]),
                                           verify_packaging.APPLE if apple else verify_packaging.ANDROID))
                        return mock.Mock(returncode=0)
                    with mock.patch.dict(os.environ, {"GRADLE_USER_HOME": str(Path(directory) / "empty")}, clear=False), \
                            mock.patch("sys.argv", ["verify_packaging.py", "--output", str(out_dir), "--check-contracts"]), \
                            mock.patch("shutil.which", return_value="gradle"), \
                            mock.patch("central_files.check_files"), \
                            mock.patch("verify_packaging.check_repository", return_value={}), \
                            mock.patch("subprocess.run", side_effect=gradle_fail), \
                            contextlib.redirect_stdout(io.StringIO()):
                        verify_packaging.main()
        attached = "\n".join(getattr(err.exception, "__notes__", ()) or [str(arg) for arg in err.exception.args])
        self.assertIn("Failed to stop Gradle daemon", attached)

        with self.assertRaisesRegex(ValueError, "did not stop"):
            self.verify(
                "--check-contracts",
                unnoticed="android-without-cobra-ui",
                stop_exception=OSError("stop launch failed"),
            )
        self.assertIn("stop launch failed", self.stderr)
        self.assertEqual(self.remaining_homes, ["gradle-home-without-cobra-ui"])

        with mock.patch("verify_packaging.remove_tree", side_effect=OSError("permission denied")), \
                self.assertRaisesRegex(OSError, "permission denied"):
            self.verify("--check-contracts")
        self.assertEqual(self.remaining_homes, ["gradle-home-without-cobra-ui"])

    def test_remove_tree_handles_symlinks_without_modifying_external_targets_and_requires_absence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            external = root / "outside-readonly.txt"
            external.write_text("keep-readonly")
            external.chmod(0o444)
            external_dir = root / "outside-readonly-dir"
            external_dir.mkdir()
            external_dir.chmod(0o555)
            home = root / "home"
            ro_dir = home / "ro-dir"
            ro_dir.mkdir(parents=True)
            link = ro_dir / "link-to-outside"
            os.symlink(external, link)
            dir_link = ro_dir / "dir-link-to-outside"
            os.symlink(external_dir, dir_link)
            ro_dir.chmod(0o555)
            try:
                real_open = os.open
                real_unlink = os.unlink
                real_chmod_in_root_fd = verify_packaging.chmod_in_root_fd
                repair_opens = []
                in_repair = False
                injected_permission_error = False

                def tracking_open(path_arg, *args, **kwargs):
                    if in_repair:
                        repair_opens.append((path_arg, kwargs.get("dir_fd")))
                    return real_open(path_arg, *args, **kwargs)

                def fail_once_unlink(path_arg, *args, **kwargs):
                    nonlocal injected_permission_error
                    if not injected_permission_error and os.path.basename(os.fspath(path_arg)) == "link-to-outside":
                        injected_permission_error = True
                        raise PermissionError(errno.EACCES, "Permission denied", os.fspath(path_arg))
                    return real_unlink(path_arg, *args, **kwargs)

                def tracking_chmod_in_root_fd(root_fd, rel_path):
                    nonlocal in_repair
                    in_repair = True
                    try:
                        return real_chmod_in_root_fd(root_fd, rel_path)
                    finally:
                        in_repair = False

                with mock.patch("os.chmod", side_effect=AssertionError("os.chmod must not be called")), \
                        mock.patch("os.unlink", side_effect=fail_once_unlink), \
                        mock.patch("verify_packaging.os.open", side_effect=tracking_open), \
                        mock.patch("verify_packaging.chmod_in_root_fd", side_effect=tracking_chmod_in_root_fd):
                    verify_packaging.remove_tree(home)
                # Every permission repair opens descendants solely via dir_fd relative to the pinned root_fd.
                self.assertTrue(injected_permission_error)
                self.assertTrue(repair_opens)
                self.assertTrue(all(dir_fd is not None for _, dir_fd in repair_opens))
                self.assertFalse(home.exists())
                self.assertTrue(external.exists())
                self.assertEqual(stat.S_IMODE(external.stat().st_mode), 0o444)
                self.assertTrue(external_dir.exists())
                self.assertEqual(stat.S_IMODE(external_dir.stat().st_mode), 0o555)
            finally:
                external.chmod(0o644)
                external_dir.chmod(0o755)

            # A transient FileNotFoundError during traversal must NOT return early while target still exists.
            target = root / "home-enoent"
            target.mkdir()
            calls = 0
            real_rmtree = verify_packaging.shutil.rmtree

            def enoent_then_remove(path, **kwargs):
                nonlocal calls
                calls += 1
                if calls == 1:
                    raise FileNotFoundError(errno.ENOENT, "child vanished", str(Path(path) / "gone"))
                real_rmtree(path, **kwargs)

            with mock.patch("verify_packaging.shutil.rmtree", side_effect=enoent_then_remove), \
                    mock.patch("verify_packaging.time.sleep") as sleep:
                verify_packaging.remove_tree(target, retries=3, delay=0.1)
            self.assertEqual(calls, 2)
            self.assertFalse(target.exists())
            sleep.assert_called_once_with(0.1)

            stuck = root / "home-still-there"
            stuck.mkdir()
            with mock.patch(
                "verify_packaging.shutil.rmtree",
                side_effect=FileNotFoundError(errno.ENOENT, "child vanished", str(stuck / "gone")),
            ), mock.patch("verify_packaging.time.sleep") as sleep:
                with self.assertRaises(FileNotFoundError):
                    verify_packaging.remove_tree(stuck, retries=3, delay=0.1)
            self.assertTrue(stuck.exists())
            self.assertEqual(sleep.call_count, 2)

            # ENOTEMPTY retry and exhaustion.
            enotempty_target = root / "home-enotempty"
            enotempty_target.mkdir()
            calls = 0

            def flaky_rmtree(path, **kwargs):
                nonlocal calls
                calls += 1
                if calls == 1:
                    raise OSError(errno.ENOTEMPTY, "Directory not empty", str(path))
                real_rmtree(path, **kwargs)

            with mock.patch("verify_packaging.shutil.rmtree", side_effect=flaky_rmtree), \
                    mock.patch("verify_packaging.time.sleep") as sleep:
                verify_packaging.remove_tree(enotempty_target, retries=3, delay=0.1)
            self.assertEqual(calls, 2)
            self.assertFalse(enotempty_target.exists())
            sleep.assert_called_once_with(0.1)

            persistent = root / "stuck"
            persistent.mkdir()
            with mock.patch(
                "verify_packaging.shutil.rmtree",
                side_effect=OSError(errno.ENOTEMPTY, "Directory not empty", str(persistent)),
            ), mock.patch("verify_packaging.time.sleep") as sleep:
                with self.assertRaises(OSError) as err:
                    verify_packaging.remove_tree(persistent, retries=3, delay=0.1)
            self.assertEqual(err.exception.errno, errno.ENOTEMPTY)
            self.assertEqual(sleep.call_count, 2)

    def test_a_missing_package_has_to_stop_each_build(self):
        for name, family in (
            ("android-without-cobra-ui", "cobra-ui"),
            ("apple-without-cobra-ui", "cobra-ui"),
            ("android-without-cobra-navigation", "cobra-navigation"),
            ("apple-without-cobra-navigation", "cobra-navigation"),
        ):
            with self.subTest(("exit-0", name)), self.assertRaisesRegex(ValueError, "did not stop"):
                self.verify("--check-contracts", unnoticed=name)
            self.assertEqual(self.remaining_homes, [f"gradle-home-without-{family}"])
            self.assertIn(
                self.last_output / f"gradle-home-without-{family}",
                [Path(cmd[cmd.index("--gradle-user-home") + 1]) for cmd in self.stops],
            )
            with self.subTest(("missing-diagnostic", name)), self.assertRaisesRegex(ValueError, "did not stop"):
                self.verify("--check-contracts", bad_reason_for=name)
            self.assertEqual(self.remaining_homes, [f"gradle-home-without-{family}"])
            self.assertIn(
                self.last_output / f"gradle-home-without-{family}",
                [Path(cmd[cmd.index("--gradle-user-home") + 1]) for cmd in self.stops],
            )


if __name__ == "__main__":
    unittest.main()
