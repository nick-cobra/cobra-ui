"""Finite checks for the generated-artifact contract, independent of Gradle caches."""
import contextlib
import hashlib
import io
import json
from pathlib import Path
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
    def verify(self, *arguments, unnoticed=None, reason="Could not find io.github.nick-cobra:{}:0.2.2."):
        """Run the whole verifier with a stand-in for Gradle. `unnoticed` builds although a package is missing."""
        commands, homes = [], []
        self.homes = homes

        def gradle(command, stdout, **_):
            commands.append(command)
            if "--gradle-user-home" in command:
                home = Path(command[command.index("--gradle-user-home") + 1])
                homes.append((Path(stdout.name).stem, home.name, sorted(path.name for path in home.glob("*"))))
                (home / "caches").mkdir(parents=True, exist_ok=True)
            options = dict(option[2:].split("=") for option in command if option.startswith("-P"))
            repository = Path(options["packagingRepository"])
            if "cobraOrigins" in options:
                apple = ":shared:cobraOrigins" in command
                Path(options["cobraOrigins"]).write_text(
                    origins_of(repository, verify_packaging.APPLE if apple else verify_packaging.ANDROID))
            family = repository.name.partition("maven-without-")[2]
            stdout.write(reason.format(family))
            return mock.Mock(returncode=0 if not family or Path(stdout.name).stem == unnoticed else 1)

        with tempfile.TemporaryDirectory() as directory:
            arguments = ["verify_packaging.py", "--output", str(Path(directory) / "out"), *arguments]
            with mock.patch("sys.argv", arguments), mock.patch("shutil.which", return_value="gradle"), \
                    mock.patch("central_files.check_files"), \
                    mock.patch("verify_packaging.check_repository", return_value={}), \
                    mock.patch("subprocess.run", side_effect=gradle), contextlib.redirect_stdout(io.StringIO()):
                verify_packaging.main()
        return commands

    def test_no_gradle_build_may_reuse_outputs_from_the_build_cache(self):
        commands = self.verify("--check-contracts")
        self.assertEqual(len(commands), 7)
        for command in commands:
            self.assertIn("--no-build-cache", command)

    def test_no_build_without_a_package_can_remember_it(self):
        self.verify("--check-contracts")
        self.assertEqual(self.homes, [
            (f"{name}-without-{family}", f"gradle-home-without-{family}", [] if name == "android" else ["caches"])
            for family in ("cobra-ui", "cobra-navigation") for name in ("android", "apple")])

    def test_a_missing_package_has_to_stop_each_build(self):
        for name in ("android-without-cobra-ui", "android-without-cobra-navigation",
                     "apple-without-cobra-ui", "apple-without-cobra-navigation"):
            with self.subTest(name), self.assertRaisesRegex(ValueError, "did not stop"):
                self.verify("--check-contracts", unnoticed=name)
        with self.assertRaisesRegex(ValueError, "did not stop"):
            self.verify("--check-contracts", reason="Another problem")


if __name__ == "__main__":
    unittest.main()
