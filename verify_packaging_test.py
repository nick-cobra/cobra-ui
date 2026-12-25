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


class IsolatedBuildTest(unittest.TestCase):
    def verify(self, *options):
        """Run the verifier with Gradle replaced by a recorder. Return its commands, output and proof."""
        commands = []

        def gradle(command, **_):
            commands.append(command)
            for task in command:
                if task.startswith(":shared:assemble") and task.endswith("DebugXCFramework"):
                    name = task.removeprefix(":shared:assemble").removesuffix("DebugXCFramework")
                    consumer = Path(command[command.index("-p") + 1])
                    (consumer / f"shared/build/XCFrameworks/debug/{name}.xcframework").mkdir(parents=True)

        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        output = Path(directory.name).resolve() / "out"
        with mock.patch("sys.argv", ["verify_packaging.py", "--output", str(output), *options]), \
                mock.patch("shutil.which", return_value="gradle"), \
                mock.patch("subprocess.run", side_effect=gradle), contextlib.redirect_stdout(io.StringIO()):
            verify_packaging.main()
        return commands, output, json.loads((output / "proof.json").read_text())

    def tasks(self, commands, project):
        return [task for command in commands if command[command.index("-p") + 1].endswith(project)
                for task in command if task.startswith(":")]

    def test_no_gradle_build_may_reuse_outputs_from_the_build_cache(self):
        commands, _, _ = self.verify()
        self.assertEqual(len(commands), 5)
        for command in commands:
            self.assertIn("--no-build-cache", command)

    def test_the_packaging_sample_checks_still_run(self):
        commands, output, proof = self.verify()
        self.assertEqual(self.tasks(commands, "samples/packaging"), [
            ":shared:testAndroidHostTest", ":androidApp:assembleDebug",
            ":shared:assemblePackagingSampleDebugXCFramework"])
        packaging = output / "source/samples/packaging"
        self.assertEqual(proof["consumer"], str(packaging))
        self.assertTrue((packaging / "ios/Artifacts/PackagingSample.xcframework").is_dir())

    def test_the_reference_app_is_tested_and_built_from_the_published_packages(self):
        commands, output, proof = self.verify()
        self.assertEqual(self.tasks(commands, "samples/reference"), [
            ":shared:testAndroidHostTest", ":androidApp:testDebugUnitTest", ":androidApp:assembleDebug",
            ":shared:assembleReferenceSharedDebugXCFramework"])
        for command in commands:
            self.assertIn(f"-PpackagingRepository={output / 'maven'}", command)
        reference = output / "source/samples/reference"
        self.assertEqual(proof["reference"], str(reference))
        self.assertTrue((reference / "ios/Artifacts/ReferenceShared.xcframework").is_dir())

    def test_android_only_tests_and_builds_both_samples_without_apple_tasks(self):
        commands, _, _ = self.verify("--android-only")
        self.assertEqual(len(commands), 3)
        self.assertEqual(self.tasks(commands, "samples/packaging"), [
            ":shared:testAndroidHostTest", ":androidApp:assembleDebug"])
        self.assertEqual(self.tasks(commands, "samples/reference"), [
            ":shared:testAndroidHostTest", ":androidApp:testDebugUnitTest", ":androidApp:assembleDebug"])


if __name__ == "__main__":
    unittest.main()
