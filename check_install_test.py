"""Check the comparison with the old releases and the projects that the install check writes."""
import contextlib
import hashlib
import json
import os
from pathlib import Path
import subprocess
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


class RemoteTagsGitSettingsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.clean_env = {
            name: value for name, value in os.environ.items() if not name.startswith("GIT_")
        }
        self.clean_env.update(
            GIT_CONFIG_GLOBAL=os.devnull,
            GIT_CONFIG_NOSYSTEM="1",
            GIT_ATTR_NOSYSTEM="1",
            GIT_AUTHOR_NAME="Test",
            GIT_AUTHOR_EMAIL="test@example.invalid",
            GIT_COMMITTER_NAME="Test",
            GIT_COMMITTER_EMAIL="test@example.invalid",
        )
        self.first_bare = self.root / "first.git"
        self.second_bare = self.root / "second.git"
        self.first_commit = self._make_tagged_bare_repo(self.first_bare, "first")
        self.second_commit = self._make_tagged_bare_repo(self.second_bare, "second")
        self.assertNotEqual(self.first_commit, self.second_commit)
        self.first_url = (self.root / "first").as_uri()
        self.second_url = self.second_bare.as_uri()
        self.files = {"io/a.pom": b"a"}
        self.manifest = {
            "version": "0.2.2",
            "sourceTag": "v0.2.2",
            "sourceCommit": self.second_commit,
            "mavenTag": "maven-v0.2.2",
            "mavenCommit": self.second_commit,
            "mavenRepository": "https://example.invalid/maven/",
            "artifactsSha256": {
                path: hashlib.sha256(content).hexdigest() for path, content in self.files.items()
            },
        }
        self.content = json.dumps(self.manifest).encode()
        self.sha256 = hashlib.sha256(self.content).hexdigest()

    def _git(self, cwd, *args, env=None):
        return subprocess.check_output(
            ["git", *args], cwd=cwd, env=env or self.clean_env, text=True
        ).strip()

    def _make_tagged_bare_repo(self, bare_path, label):
        self._git(self.root, "init", "--quiet", "--bare", str(bare_path))
        work = self.root / f"work-{label}"
        work.mkdir()
        self._git(work, "init", "--quiet", "-b", "main")
        (work / "file.txt").write_text(f"{label}\n")
        self._git(work, "add", "file.txt")
        self._git(work, "commit", "--quiet", "-m", label)
        commit = self._git(work, "rev-parse", "HEAD")
        self._git(work, "tag", "v0.2.2", commit)
        self._git(work, "tag", "maven-v0.2.2", commit)
        self._git(work, "push", "--quiet", str(bare_path), "refs/tags/v0.2.2", "refs/tags/maven-v0.2.2")
        return commit

    def _fetch(self, url):
        if url.endswith("/v0.2.2/release-manifest.json"):
            return self.content
        return self.files[url[len(self.manifest["mavenRepository"]):]]

    def _assert_ignores_rewrite(self, source, *, in_repo=False):
        recorded = []
        real_check_output = subprocess.check_output

        def spy(command, *args, **kwargs):
            if command[:2] == ["git", "ls-remote"]:
                recorded.append((kwargs.get("cwd"), kwargs.get("env")))
            return real_check_output(command, *args, **kwargs)

        with self.subTest(source=source), \
                mock.patch.object(check_install, "REPOSITORY", self.first_url), \
                mock.patch.object(subprocess, "check_output", side_effect=spy):
            tags = check_install.read_remote_tags()
            self.assertEqual(tags.get("v0.2.2"), self.first_commit)
            self.assertEqual(tags.get("maven-v0.2.2"), self.first_commit)
            self.assertTrue(recorded)
            caller = Path(os.getcwd()).resolve()
            for raw_cwd, raw_env in recorded:
                self.assertIsNotNone(raw_cwd)
                self.assertIsNotNone(raw_env)
                cwd_path = Path(raw_cwd).resolve()
                self.assertFalse(check_install._is_in_git_repo(cwd_path))
                self.assertEqual(raw_env.get("HOME"), str(cwd_path))
                self.assertEqual(raw_env.get("XDG_CONFIG_HOME"), str(cwd_path))
                if os.name == "nt":
                    self.assertEqual(raw_env.get("USERPROFILE"), str(cwd_path))
                if in_repo:
                    self.assertNotEqual(cwd_path, caller)
                    self.assertNotIn(caller, cwd_path.parents)
            mirror_tags = {"v0.2.2": self.second_commit, "maven-v0.2.2": self.second_commit}
            with mock.patch("builtins.print"):
                self.assertEqual(
                    check_install.check_release("0.2.2", self.sha256, self._fetch, mirror_tags),
                    self.manifest,
                )
            with self.assertRaisesRegex(ValueError, "tag v0.2.2 is"):
                check_install.check_release("0.2.2", self.sha256, self._fetch)

    def test_read_remote_tags_ignores_global_instead_of(self):
        fake_home = self.root / "home"
        fake_home.mkdir()
        (fake_home / ".gitconfig").write_text(
            f'[url "{self.second_url}"]\n\tinsteadOf = {self.first_url}.git\n'
        )
        env = {
            name: value for name, value in os.environ.items()
            if not name.startswith("GIT_") and name != "XDG_CONFIG_HOME"
        }
        env["HOME"] = str(fake_home)
        with mock.patch.dict("os.environ", env, clear=True):
            self._assert_ignores_rewrite("global")

    def test_read_remote_tags_ignores_cwd_repo_instead_of(self):
        cases = [("caller-repo", "cwd-repo")]
        if os.name != "nt":
            cases.append(("cobra:ui", "cwd-repo-colon-path"))
        for name, label in cases:
            workdir = self.root / name
            workdir.mkdir()
            self._git(workdir, "init", "--quiet")
            self._git(workdir, "config", f"url.{self.second_url}.insteadOf", f"{self.first_url}.git")
            original = os.getcwd()
            os.chdir(workdir)
            try:
                if name == "caller-repo":
                    with mock.patch.dict("os.environ", self.clean_env, clear=True):
                        self._assert_ignores_rewrite(label, in_repo=True)
                with mock.patch.object(tempfile, "tempdir", None), \
                        mock.patch.dict("os.environ", {**self.clean_env, "TMPDIR": "."}, clear=True):
                    self._assert_ignores_rewrite(f"{label}-relative-tmpdir", in_repo=True)
            finally:
                os.chdir(original)

    def test_read_remote_tags_ignores_env_instead_of(self):
        env = {
            **self.clean_env,
            "GIT_CONFIG_COUNT": "1",
            "GIT_CONFIG_KEY_0": f"url.{self.second_url}.insteadOf",
            "GIT_CONFIG_VALUE_0": f"{self.first_url}.git",
        }
        with mock.patch.dict("os.environ", env, clear=True):
            self._assert_ignores_rewrite("GIT_CONFIG_COUNT")

    def test_temp_base_rejects_bare_repo_without_config_and_fails_closed(self):
        bare_no_config = self.root / "bare-no-config"
        (bare_no_config / "objects").mkdir(parents=True)
        (bare_no_config / "refs").mkdir()
        (bare_no_config / "HEAD").write_text("ref: refs/heads/main\n")
        nested = bare_no_config / "nested"
        nested.mkdir()
        external_commondir = self.root / "linked-gitdir"
        external_commondir.mkdir()
        (external_commondir / "HEAD").write_text("ref: refs/heads/main\n")
        (external_commondir / "commondir").write_text(str(self.first_bare) + "\n")
        commondir_nested = external_commondir / "nested"
        commondir_nested.mkdir()
        outside_dir = tempfile.TemporaryDirectory(dir=check_install._temp_base_outside_repo())
        self.addCleanup(outside_dir.cleanup)
        outside = Path(outside_dir.name).resolve()
        self.assertEqual(
            check_install._temp_base_outside_repo([nested, outside]),
            str(outside),
        )
        self.assertEqual(
            check_install._temp_base_outside_repo([commondir_nested, outside]),
            str(outside),
        )
        with self.assertRaisesRegex(ValueError, "outside any Git repository"):
            check_install._temp_base_outside_repo([nested, commondir_nested])
        with mock.patch.object(tempfile, "tempdir", None), \
                mock.patch.dict("os.environ", {"TMPDIR": str(nested), "TEMP": str(outside), "TMP": ""}, clear=True), \
                mock.patch.object(os, "access", side_effect=lambda path, _mode: Path(path).resolve() == outside):
            self.assertEqual(check_install._temp_base_outside_repo(), str(outside))
        if os.name != "nt":
            loop = self.root / "loop"
            loop.symlink_to(loop)
            self.assertEqual(check_install._temp_base_outside_repo([loop, outside]), str(outside))
            with mock.patch.object(tempfile, "tempdir", None), \
                    mock.patch.dict(
                        "os.environ", {"TMPDIR": str(nested), "TEMP": str(loop), "TMP": str(outside)}, clear=True
                    ), \
                    mock.patch.object(os, "access", side_effect=lambda path, _mode: Path(path).resolve() == outside):
                self.assertEqual(check_install._temp_base_outside_repo(), str(outside))
        real_resolve = Path.resolve

        def fail_for_bad(path_self, *args, **kwargs):
            if path_self.name == "bad-candidate":
                raise RuntimeError("symlink loop")
            return real_resolve(path_self, *args, **kwargs)

        with mock.patch.object(Path, "resolve", fail_for_bad):
            self.assertEqual(
                check_install._temp_base_outside_repo([self.root / "bad-candidate", outside]),
                str(outside),
            )
        with mock.patch.object(tempfile, "gettempdir", side_effect=FileNotFoundError("no temp")), \
                mock.patch.object(os, "access", return_value=False), \
                self.assertRaisesRegex(ValueError, "outside any Git repository"):
            check_install._temp_base_outside_repo()


if __name__ == "__main__":
    unittest.main()
