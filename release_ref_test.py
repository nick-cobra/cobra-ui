"""Exercise release resumption through actual Git repositories."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("release_ref.py")
ARTIFACT_REF = "refs/tags/maven-v0.1.0"
SOURCE_REF = "refs/tags/v0.1.0"


class ReleaseReferenceTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.workspace = root / "workspace"
        self.remote = root / "remote.git"
        self.workspace.mkdir()
        self.git("init", "--quiet")
        self.git("init", "--bare", "--quiet", str(self.remote))
        self.git("config", "user.name", "Release Test")
        self.git("config", "user.email", "test@example.invalid")
        self.git("commit", "--quiet", "--allow-empty", "-m", "source")
        self.source = self.git("rev-parse", "HEAD").strip()
        self.git("commit", "--quiet", "--allow-empty", "-m", "artifacts")
        self.artifacts = self.git("rev-parse", "HEAD").strip()
        self.git("push", "--quiet", str(self.remote), f"{self.artifacts}:{ARTIFACT_REF}")

    def git(self, *arguments):
        return subprocess.check_output(["git", *arguments], cwd=self.workspace, text=True)

    def publish(self, ref, commit):
        return subprocess.run(
            [sys.executable, str(SCRIPT), str(self.remote), ref, commit],
            cwd=self.workspace,
            capture_output=True,
            text=True,
        )

    def remote_refs(self):
        return self.git("ls-remote", "--refs", str(self.remote))

    def test_resume_after_artifacts_without_republishing(self):
        existing = self.publish(ARTIFACT_REF, self.artifacts)
        self.assertEqual(existing.returncode, 0, existing.stderr)
        self.assertIn("already published", existing.stdout)
        self.assertNotIn(SOURCE_REF, self.remote_refs())

        published = self.publish(SOURCE_REF, self.source)
        self.assertEqual(published.returncode, 0, published.stderr)
        self.assertIn("published", published.stdout)
        self.assertIn(f"{self.source}\t{SOURCE_REF}", self.remote_refs())

        repeated = self.publish(SOURCE_REF, self.source)
        self.assertEqual(repeated.returncode, 0, repeated.stderr)
        self.assertIn("already published", repeated.stdout)

    def test_refuses_an_existing_tag_pointing_to_different_bytes(self):
        before = self.remote_refs()
        conflict = self.publish(ARTIFACT_REF, self.source)
        self.assertNotEqual(conflict.returncode, 0)
        self.assertIn("conflicting remote ref", conflict.stderr)
        self.assertEqual(before, self.remote_refs())


if __name__ == "__main__":
    unittest.main()
