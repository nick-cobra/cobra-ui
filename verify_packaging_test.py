"""Finite checks for the generated-artifact contract, independent of Gradle caches."""
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import tempfile
import threading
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
        reason="Could not find io.github.nick-cobra:{}:0.2.2.",
        caller_gradle_home=None,
    ):
        """Run the whole verifier with a stand-in for Gradle. `unnoticed` builds although a package is missing."""
        commands, homes, projects = [], [], []
        self.homes, self.projects = homes, projects
        lock = threading.Lock()
        unnoticed_set = {unnoticed} if isinstance(unnoticed, str) else set(unnoticed or ())

        def gradle(command, stdout, **_):
            log_stem = Path(stdout.name).stem
            project_dir = Path(command[command.index("-p") + 1])
            home_record = None
            if "--gradle-user-home" in command:
                home = Path(command[command.index("--gradle-user-home") + 1])
                entries = sorted(
                    str(path.relative_to(home))
                    for path in home.rglob("*")
                    if path.is_file()
                )
                top_level = sorted(path.name for path in home.glob("*"))
                home_record = (log_stem, home.name, top_level, entries, project_dir, command)
                (home / "caches").mkdir(parents=True, exist_ok=True)
            with lock:
                commands.append(command)
                if home_record is not None:
                    homes.append(home_record)
                    projects.append(project_dir)
            options = dict(option[2:].split("=") for option in command if option.startswith("-P"))
            repository = Path(options["packagingRepository"])
            if "cobraOrigins" in options:
                apple = ":shared:cobraOrigins" in command
                Path(options["cobraOrigins"]).write_text(
                    origins_of(repository, verify_packaging.APPLE if apple else verify_packaging.ANDROID))
            family = repository.name.partition("maven-without-")[2]
            stdout.write(reason.format(family))
            return mock.Mock(returncode=0 if not family or log_stem in unnoticed_set else 1)

        with tempfile.TemporaryDirectory() as directory:
            out_dir = Path(directory) / "out"
            self.last_output = out_dir
            arguments = ["verify_packaging.py", "--output", str(out_dir), *arguments]
            env_patch = (
                mock.patch.dict(os.environ, {"GRADLE_USER_HOME": str(caller_gradle_home)}, clear=False)
                if caller_gradle_home is not None
                else contextlib.nullcontext()
            )
            with env_patch, mock.patch("sys.argv", arguments), mock.patch("shutil.which", return_value="gradle"), \
                    mock.patch("central_files.check_files"), \
                    mock.patch("verify_packaging.check_repository", return_value={}), \
                    mock.patch("subprocess.run", side_effect=gradle), contextlib.redirect_stdout(io.StringIO()):
                try:
                    verify_packaging.main()
                finally:
                    self.remaining_homes = sorted(p.name for p in out_dir.glob("gradle-home-*")) if out_dir.exists() else []
                    samples_dir = out_dir / "source" / "samples"
                    self.remaining_copies = (
                        sorted(p.name for p in samples_dir.glob("packaging-*")) if samples_dir.exists() else []
                    )
        return commands

    def test_no_gradle_build_may_reuse_outputs_from_the_build_cache(self):
        commands = self.verify("--check-contracts")
        self.assertEqual(len(commands), 7)
        for command in commands:
            self.assertIn("--no-build-cache", command)
        publish = commands[0]
        self.assertIn("publishAllPublicationsToPackagingRepository", publish)
        self.assertIn("--parallel", publish)
        self.assertIn("--max-workers=2", publish)

    def test_negative_builds_seed_wrapper_dists_without_caches_and_use_sibling_copies(self):
        with tempfile.TemporaryDirectory() as fake_home_dir:
            fake_home = Path(fake_home_dir)
            wrapper_zip = fake_home / "wrapper/dists/gradle-9.7.0-bin/hash/gradle-9.7.0-bin.zip"
            wrapper_zip.parent.mkdir(parents=True)
            wrapper_zip.write_text("zip-bytes")
            cached_cobra = fake_home / "caches/modules-2/files-2.1/io.github.nick-cobra/cobra-ui/0.2.2/cobra-ui.klib"
            cached_cobra.parent.mkdir(parents=True)
            cached_cobra.write_text("cached-cobra")

            self.verify("--check-contracts", caller_gradle_home=fake_home)
            expected_logs = {
                f"{name}-without-{family}"
                for family in ("cobra-ui", "cobra-navigation")
                for name in ("android", "apple")
            }
            self.assertEqual({record[0] for record in self.homes}, expected_logs)
            self.assertEqual({record[1] for record in self.homes}, {f"gradle-home-{log}" for log in expected_logs})
            for log_stem, _, top_level, entries, project_dir, command in self.homes:
                self.assertEqual(top_level, ["wrapper"])
                self.assertEqual(entries, ["wrapper/dists/gradle-9.7.0-bin/hash/gradle-9.7.0-bin.zip"])
                self.assertFalse(any("io.github.nick-cobra" in entry or entry.startswith("caches") for entry in entries))
                self.assertEqual(project_dir.name, f"packaging-{log_stem}")
                self.assertEqual(project_dir.parent.name, "samples")
                self.assertIn("--no-daemon", command)
                self.assertIn("--no-build-cache", command)
                self.assertIn("-Dorg.gradle.jvmargs=-Xmx2g", command)
            self.assertEqual(len(set(self.projects)), 4)
            self.assertEqual(self.remaining_homes, [])
            self.assertEqual(self.remaining_copies, [])

    def test_a_missing_package_has_to_stop_each_build(self):
        for name in ("android-without-cobra-ui", "android-without-cobra-navigation",
                     "apple-without-cobra-ui", "apple-without-cobra-navigation"):
            with self.subTest(name), self.assertRaisesRegex(ValueError, "did not stop"):
                self.verify("--check-contracts", unnoticed=name)
            self.assertEqual(self.remaining_homes, [f"gradle-home-{name}"])
            self.assertEqual(self.remaining_copies, [f"packaging-{name}"])
        with self.assertRaisesRegex(ValueError, "did not stop") as error:
            self.verify(
                "--check-contracts",
                unnoticed=("android-without-cobra-ui", "apple-without-cobra-navigation"),
            )
        self.assertIn("android", str(error.exception))
        self.assertIn("apple", str(error.exception))
        self.assertEqual(
            self.remaining_homes,
            ["gradle-home-android-without-cobra-ui", "gradle-home-apple-without-cobra-navigation"],
        )
        self.assertEqual(
            self.remaining_copies,
            ["packaging-android-without-cobra-ui", "packaging-apple-without-cobra-navigation"],
        )
        with self.assertRaisesRegex(ValueError, "did not stop"):
            self.verify("--check-contracts", reason="Another problem")


if __name__ == "__main__":
    unittest.main()
