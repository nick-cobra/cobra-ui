"""Check the rules for a Maven Central bundle against generated files, without Gradle or a real signing key."""
import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest import mock
import zipfile

import central_files

VERSION = "0.3.0"
KEY = "A" * 40
POM = """<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>
  <groupId>io.github.nick-cobra</groupId><artifactId>{module}</artifactId><version>{version}</version>
  <name>{module}</name><description>A toolkit</description><url>https://example.invalid</url>
  <licenses><license><name>MIT</name><url>https://example.invalid/mit</url></license></licenses>
  <developers><developer><name>CobraHQ</name><url>https://example.invalid/dev</url></developer></developers>
  <scm><connection>scm:git:a</connection><developerConnection>scm:git:b</developerConnection><url>https://example.invalid/scm</url></scm>
</project>
"""


def write(path, content):
    path.write_bytes(content)
    for algorithm in ("md5", "sha1"):
        path.with_name(f"{path.name}.{algorithm}").write_text(hashlib.new(algorithm, content).hexdigest())


def write_repository(root, version=VERSION):
    for module in central_files.modules():
        directory = root / central_files.GROUP_PATH / module / version
        directory.mkdir(parents=True)
        write(directory / f"{module}-{version}.pom", POM.format(module=module, version=version).encode())
        write(directory / f"{module}-{version}.module", b"{}")
        library = "aar" if module.endswith("-android") else "klib" if "-ios" in module else "jar"
        write(directory / f"{module}-{version}.{library}", b"library")
        for kind, names in (("sources", ["App.kt"]), ("javadoc", central_files.DOCUMENTATION)):
            archive = root / "archive.jar"
            with zipfile.ZipFile(archive, "w") as file:
                for name in names:
                    file.writestr(name, kind)
            write(directory / f"{module}-{version}-{kind}.jar", archive.read_bytes())
            archive.unlink()
        (directory.parent / "maven-metadata.xml").write_text("<metadata/>")


def fake_sign(path, key):
    path.with_name(path.name + ".asc").write_text(f"{key} {central_files.digest(path)}")


def fake_verify(path, key):
    signature = path.with_name(path.name + ".asc")
    return signature.is_file() and signature.read_text() == f"{key} {central_files.digest(path)}"


class CentralFilesTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.repository = self.root / "maven"
        self.repository.mkdir()
        write_repository(self.repository)

    def file(self, name, module="cobra-ui"):
        return self.repository / central_files.GROUP_PATH / module / VERSION / f"{module}-{VERSION}{name}"

    def check(self):
        central_files.check_files(self.repository, VERSION)

    def bundle(self, signer=fake_sign):
        output = self.root / "output"
        output.mkdir()
        return central_files.create_bundle(self.repository, VERSION, KEY, output, signer=signer, verify=fake_verify)

    def test_complete_files_are_accepted(self):
        self.check()

    def test_each_missing_pom_element_is_refused(self):
        elements = {
            "<modelVersion>4.0.0</modelVersion>": "modelVersion",
            "<name>cobra-ui</name>": "name", "<description>A toolkit</description>": "description",
            "<url>https://example.invalid</url>": "url", "<name>MIT</name>": "licenses/license/name",
            "<url>https://example.invalid/mit</url>": "licenses/license/url",
            "<name>CobraHQ</name>": "developers/developer/name",
            "<url>https://example.invalid/dev</url>": "developers/developer/url",
            "<connection>scm:git:a</connection>": "scm/connection",
            "<developerConnection>scm:git:b</developerConnection>": "scm/developerConnection",
            "<url>https://example.invalid/scm</url>": "scm/url",
        }
        complete = self.file(".pom").read_text()
        for element, name in elements.items():
            with self.subTest(name):
                self.assertIn(element, complete)
                write(self.file(".pom"), complete.replace(element, "").encode())
                with self.assertRaisesRegex(ValueError, f"no {name}$"):
                    self.check()

    def test_pom_of_another_version_is_refused(self):
        write(self.file(".pom"), POM.format(module="cobra-ui", version="0.2.2").encode())
        with self.assertRaisesRegex(ValueError, "version is 0.2.2"):
            self.check()

    def test_missing_sources_or_documentation_is_refused_for_every_module(self):
        for module in central_files.modules():
            for kind in ("sources", "javadoc"):
                with self.subTest(module=module, kind=kind):
                    path = self.file(f"-{kind}.jar", module)
                    content = path.read_bytes()
                    path.unlink()
                    with self.assertRaisesRegex(ValueError, f"Missing {module}-{VERSION}-{kind}.jar"):
                        self.check()
                    path.write_bytes(content)

    def test_optional_checksums_are_checked_when_they_exist(self):
        path = next(self.repository.rglob("*.pom"))
        for algorithm in ("sha256", "sha512"):
            checksum = path.with_name(f"{path.name}.{algorithm}")
            checksum.write_text(central_files.digest(path, algorithm))
            central_files.check_files(self.repository, VERSION)
            checksum.write_text("0")
            with self.assertRaisesRegex(ValueError, f"the {algorithm} checksum is missing or wrong"):
                central_files.check_files(self.repository, VERSION)
            checksum.unlink()

    def test_version_comes_from_the_repository(self):
        self.assertEqual(central_files.only_version(self.repository), VERSION)
        (self.repository / central_files.GROUP_PATH / "cobra-navigation" / "0.1.0").mkdir()
        with self.assertRaisesRegex(ValueError, f"The repository has: 0.1.0, {VERSION}"):
            central_files.only_version(self.repository)

    def test_archives_without_the_real_content_are_refused(self):
        for kind, message in (("javadoc", "no LICENSE, components-and-navigation.md"), ("sources", "no .kt")):
            with self.subTest(kind):
                content = self.file(f"-{kind}.jar").read_bytes()
                with zipfile.ZipFile(self.file(f"-{kind}.jar"), "w") as archive:
                    archive.writestr("README.md", "only this")
                    archive.writestr("NOTLICENSE", "another file")
                    for empty in ("LICENSE", "components-and-navigation.md", "App.kt"):
                        archive.writestr(empty, "")
                with self.assertRaisesRegex(ValueError, message):
                    self.check()
                self.file(f"-{kind}.jar").write_bytes(content)

    def test_damaged_archive_is_refused(self):
        path = self.file("-sources.jar")
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("App.kt", "the source")
        write(path, path.read_bytes().replace(b"the source", b"the sauce!"))
        with self.assertRaisesRegex(ValueError, "App.kt is damaged"):
            self.check()

    def test_missing_library_or_gradle_metadata_is_refused(self):
        for module, ending in (("cobra-ui", ".jar"), ("cobra-ui-android", ".aar"), ("cobra-ui-iosarm64", ".klib"),
                               ("cobra-navigation", ".module")):
            with self.subTest(module + ending):
                content = self.file(ending, module).read_bytes()
                self.file(ending, module).unlink()
                with self.assertRaisesRegex(ValueError, f"Missing {module}-{VERSION}{ending}"):
                    self.check()
                self.file(ending, module).write_bytes(content)

    def test_wrong_or_missing_checksum_is_refused(self):
        self.file(".module.md5").write_text("0" * 32)
        with self.assertRaisesRegex(ValueError, "md5 checksum"):
            self.check()
        self.file(".module.md5").unlink()
        with self.assertRaisesRegex(ValueError, "md5 checksum"):
            self.check()

    def test_bundle_has_every_module_signed_and_no_repository_metadata(self):
        files = self.bundle()
        self.assertEqual({path.split("/")[3] for path in files}, set(central_files.modules()))
        self.assertFalse([path for path in files if "maven-metadata" in path])
        for path in files:
            if not path.endswith((".asc", ".md5", ".sha1")):
                self.assertIn(path + ".asc", files)
        self.assertEqual(files, central_files.bundle_files(self.root / "output/bundle.zip"))

    def test_bundle_with_an_unsigned_file_is_refused(self):
        with self.assertRaisesRegex(ValueError, "no valid signature"):
            self.bundle(signer=lambda path, key: None if path.suffix == ".module" else fake_sign(path, key))

    def test_bundle_signed_by_another_key_is_refused(self):
        with self.assertRaisesRegex(ValueError, "no valid signature"):
            self.bundle(signer=lambda path, key: fake_sign(path, "B" * 40))

    def test_only_the_primary_key_itself_counts_as_the_signer(self):
        key, other = "A" * 40, "B" * 40
        for signer, primary, status, expected in ((key, key, 0, True), (key, other, 0, False), (other, key, 0, False),
                                                  (other, other, 0, False), (key, key, 1, False)):
            line = f"[GNUPG:] VALIDSIG {signer} 2026-12-25 1798180785 0 4 0 1 10 00 {primary}\n"
            result = mock.Mock(returncode=status, stdout=f"[GNUPG:] NEWSIG\n{line}")
            with self.subTest(signer=signer, primary=primary, status=status), \
                    mock.patch("subprocess.run", return_value=result):
                self.assertEqual(central_files.signed_by(Path("file"), key), expected)


if __name__ == "__main__":
    unittest.main()
