"""Check the comparison with the old releases and the projects that the install check writes."""
import contextlib
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest import mock

import check_install


class OldReleaseTest(unittest.TestCase):
    def setUp(self):
        self.files = {"io/a.pom": b"a", "io/b.jar": b"b"}
        self.manifest = {
            "version": "0.2.2", "sourceTag": "v0.2.2", "sourceCommit": "1" * 40,
            "mavenTag": "maven-v0.2.2", "mavenCommit": "2" * 40, "mavenRepository": "https://example.invalid/maven/",
            "artifactsSha256": {path: hashlib.sha256(content).hexdigest() for path, content in self.files.items()},
        }
        self.tags = {"v0.2.2": "1" * 40, "maven-v0.2.2": "2" * 40}
        self.content = json.dumps(self.manifest).encode()
        self.sha256 = hashlib.sha256(self.content).hexdigest()

    def fetch(self, url):
        if url.endswith("/v0.2.2/release-manifest.json"):
            return self.content
        path = url[len(self.manifest["mavenRepository"]):]
        if path not in self.files:
            raise ValueError(f"{url}: 404")
        return self.files[path]

    def check(self):
        return check_install.check_release("0.2.2", self.sha256, self.fetch, self.tags)

    def test_unchanged_release_is_accepted(self):
        self.assertEqual(self.check(), self.manifest)

    def test_changed_file_is_found(self):
        self.files["io/b.jar"] = b"other"
        with self.assertRaisesRegex(ValueError, "io/b.jar"):
            self.check()

    def test_missing_file_is_found(self):
        del self.files["io/a.pom"]
        with self.assertRaisesRegex(ValueError, "404"):
            self.check()

    def test_changed_manifest_is_found(self):
        self.content += b"\n"
        with self.assertRaisesRegex(ValueError, "manifest of 0.2.2 has changed"):
            self.check()

    def test_moved_or_removed_tag_is_found(self):
        for tag in tuple(self.tags):
            for commit in ("3" * 40, None):
                with self.subTest(tag=tag, commit=commit):
                    tags = {**self.tags, tag: commit}
                    with self.assertRaisesRegex(ValueError, f"tag {tag} is"):
                        check_install.check_release("0.2.2", self.sha256, self.fetch, tags)


class NewProjectTest(unittest.TestCase):
    def settings(self, repository):
        with tempfile.TemporaryDirectory() as directory:
            check_install.write_project(Path(directory), "0.3.0", repository)
            self.assertIn('cobra-ui:0.3.0"', (Path(directory) / "build.gradle.kts").read_text())
            return (Path(directory) / "settings.gradle.kts").read_text()

    def test_without_a_repository_the_project_uses_only_google_and_maven_central(self):
        settings = self.settings(None)
        self.assertNotIn("maven {", settings)
        self.assertNotIn("exclusiveContent", settings)
        self.assertEqual(settings.count("mavenCentral()"), 2)

    def test_a_bundle_replaces_central_for_this_group_only(self):
        settings = self.settings("file:///bundle")
        self.assertIn('uri("file:///bundle")', settings)
        self.assertIn('includeGroup("io.github.nick-cobra")', settings)

    def test_a_target_that_was_skipped_is_found(self):
        for skipped in (None, *check_install.RESULTS):
            with self.subTest(skipped), tempfile.TemporaryDirectory() as directory:
                def build(command, env, **_):
                    self.assertNotIn("GRADLE_RO_DEP_CACHE", env)
                    self.assertIn("PATH", env)
                    for target, path in check_install.RESULTS.items():
                        if target != skipped:
                            result = Path(directory) / "project/build" / path
                            result.parent.mkdir(parents=True, exist_ok=True)
                            result.touch()

                expected = self.assertRaisesRegex(ValueError, skipped) if skipped else contextlib.nullcontext()
                with mock.patch.dict("os.environ", GRADLE_RO_DEP_CACHE="/shared"), \
                        mock.patch("subprocess.run", build), mock.patch("builtins.print"), expected:
                    check_install.build_project("gradle", Path(directory), "0.3.0")


if __name__ == "__main__":
    unittest.main()
