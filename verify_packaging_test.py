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
    def test_no_gradle_build_may_reuse_outputs_from_the_build_cache(self):
        commands = []

        def gradle(command, **_):
            commands.append(command)
            if ":shared:assemblePackagingSampleDebugXCFramework" in command:
                consumer = Path(command[command.index("-p") + 1])
                (consumer / "shared/build/XCFrameworks/debug/PackagingSample.xcframework").mkdir(parents=True)

        with tempfile.TemporaryDirectory() as directory:
            arguments = ["verify_packaging.py", "--output", str(Path(directory) / "out")]
            with mock.patch("sys.argv", arguments), mock.patch("shutil.which", return_value="gradle"), \
                    mock.patch("subprocess.run", side_effect=gradle), contextlib.redirect_stdout(io.StringIO()):
                verify_packaging.main()
        self.assertEqual(len(commands), 3)
        for command in commands:
            self.assertIn("--no-build-cache", command)


if __name__ == "__main__":
    unittest.main()
