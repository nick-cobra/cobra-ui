#!/usr/bin/env python3
"""Check the files that Maven Central requires, sign them and pack them as one bundle."""

import argparse
import contextlib
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ElementTree
import zipfile

GROUP = "io.github.nick-cobra"
GROUP_PATH = "io/github/nick-cobra"
FAMILIES = ("cobra-ui", "cobra-navigation")
TARGETS = ("", "-android", "-iosarm64", "-iossimulatorarm64")
DOCUMENTATION = ("README.md", "LICENSE", "components-and-navigation.md")
CHECKSUMS = ("md5", "sha1", "sha256", "sha512")
MAXIMUM_BUNDLE = 1024 ** 3
POM = "{http://maven.apache.org/POM/4.0.0}"


def modules(android_only=False):
    return [family + target for family in FAMILIES for target in (TARGETS[:2] if android_only else TARGETS)]


def is_checksum(path):
    return path.suffix[1:] in CHECKSUMS


def digest(path, algorithm="sha256"):
    return hashlib.new(algorithm, Path(path).read_bytes()).hexdigest()


def check_pom(path, module, version):
    """Refuse a POM without the elements in Central's published requirements."""
    pom = ElementTree.parse(path).getroot()

    def text(*names):
        return (pom.findtext("/".join(POM + name for name in names)) or "").strip()

    for name, expected in (("groupId", GROUP), ("artifactId", module), ("version", version)):
        if text(name) != expected:
            raise ValueError(f"{module}: the POM's {name} is {text(name) or 'missing'}, expected {expected}")
    required = (
        ("modelVersion",), ("name",), ("description",), ("url",),
        ("licenses", "license", "name"), ("licenses", "license", "url"),
        ("developers", "developer", "name"), ("developers", "developer", "url"),
        ("scm", "connection"), ("scm", "developerConnection"), ("scm", "url"),
    )
    missing = ["/".join(names) for names in required if not text(*names)]
    if missing:
        raise ValueError(f"{module}: the POM has no {', '.join(missing)}")


def check_archive(path, wanted):
    """Refuse an archive without each WANTED file: an exact name, or any file with an ending such as .kt. Empty files do not count."""
    if not path.is_file():
        raise ValueError(f"Missing {path.name}")
    with zipfile.ZipFile(path) as archive:
        damaged = archive.testzip()
        if damaged:
            raise ValueError(f"{path.name}: {damaged} is damaged")
        names = [item.filename for item in archive.infolist() if item.file_size]
    missing = [item for item in wanted
               if item not in names and not (item.startswith(".") and any(name.endswith(item) for name in names))]
    if missing:
        raise ValueError(f"{path.name} has no {', '.join(missing)}")


def signed_by(path, key):
    """Whether PATH.asc is a signature of PATH that KEY itself made, and not one of its subkeys."""
    result = subprocess.run(
        ["gpg", "--batch", "--status-fd", "1", "--verify", f"{path}.asc", str(path)],
        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
    )
    # The key that signed is the first field, and the primary key that it belongs to is the last one.
    valid = [line.split() for line in result.stdout.splitlines() if line.startswith("[GNUPG:] VALIDSIG ")]
    return result.returncode == 0 and [(fields[2], fields[-1]) for fields in valid] == [(key, key)]


def check_files(repository, version, android_only=False, key=None, verify=signed_by):
    """Check each module's metadata, sources, documentation and checksums, and with KEY its signatures."""
    if version.endswith("-SNAPSHOT"):
        raise ValueError("Maven Central refuses a snapshot version")
    group = Path(repository) / GROUP_PATH
    for module in modules(android_only):
        directory = group / module / version
        prefix = f"{module}-{version}"
        library = ".aar" if module.endswith("-android") else ".klib" if "-ios" in module else ".jar"
        for ending in (".pom", ".module", library):
            if not (directory / f"{prefix}{ending}").is_file():
                raise ValueError(f"Missing {prefix}{ending}")
        check_pom(directory / f"{prefix}.pom", module, version)
        check_archive(directory / f"{prefix}-sources.jar", (".kt",))
        check_archive(directory / f"{prefix}-javadoc.jar", DOCUMENTATION)
        for path in sorted(directory.iterdir()):
            if is_checksum(path) or path.suffix == ".asc":
                continue
            for algorithm in ("md5", "sha1", "sha256", "sha512"):
                checksum = path.with_name(f"{path.name}.{algorithm}")
                # Central needs the first two.
                if not checksum.is_file() and algorithm in ("sha256", "sha512"):
                    continue
                if not checksum.is_file() or checksum.read_text().strip() != digest(path, algorithm):
                    raise ValueError(f"{path.name}: the {algorithm} checksum is missing or wrong")
            if key and not verify(path, key):
                raise ValueError(f"{path.name}: no valid signature by {key}")


def sign(path, key):
    # "!" stops GnuPG from choosing a signing subkey, which Central cannot verify.
    subprocess.run(["gpg", "--batch", "--yes", "--armor", "--local-user", f"{key}!", "--detach-sign", str(path)],
                   check=True)


def create_bundle(repository, version, key, output, android_only=False, signer=sign, verify=signed_by):
    """Sign a copy of the repository's modules, pack it as OUTPUT/bundle.zip and return each file's SHA-256."""
    output = Path(output)
    signed = output / "repository"
    for module in modules(android_only):
        source = Path(repository) / GROUP_PATH / module / version
        if not source.is_dir():
            raise ValueError(f"Missing published module: {module}")
        # Central writes its own maven-metadata.xml, which lies one level above these directories.
        shutil.copytree(source, signed / GROUP_PATH / module / version)
    for path in sorted(signed.rglob("*")):
        if path.is_file() and not is_checksum(path):
            signer(path, key)
    check_files(signed, version, android_only, key, verify)
    bundle = output / "bundle.zip"
    with zipfile.ZipFile(bundle, "w", zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(signed.rglob("*")):
            if path.is_file():
                archive.write(path, path.relative_to(signed).as_posix())
    if bundle.stat().st_size > MAXIMUM_BUNDLE:
        raise ValueError("The bundle is larger than the 1 GB that Central accepts")
    return bundle_files(bundle)


def bundle_files(bundle):
    with zipfile.ZipFile(bundle) as archive:
        return {name: hashlib.sha256(archive.read(name)).hexdigest() for name in sorted(archive.namelist())}


@contextlib.contextmanager
def gnupg_home(directory):
    previous = os.environ.get("GNUPGHOME")
    os.environ["GNUPGHOME"] = directory
    try:
        yield
    finally:
        if previous is None:
            del os.environ["GNUPGHOME"]
        else:
            os.environ["GNUPGHOME"] = previous


def only_version(repository):
    versions = sorted({path.name for path in (Path(repository) / GROUP_PATH).glob("*/*") if path.is_dir()})
    if len(versions) != 1:
        raise ValueError(f"Pass --version. The repository has: {', '.join(versions) or 'none'}")
    return versions[0]


def main():
    parser = argparse.ArgumentParser(
        description="Build and check a bundle with a throwaway signing key. It is a rehearsal and is never uploaded.")
    parser.add_argument("--repository", type=Path, required=True, help="The maven directory of a verify_packaging.py run")
    parser.add_argument("--version", help="The version in that repository, by default the only one there")
    parser.add_argument("--android-only", action="store_true", help="The repository has no iOS modules")
    parser.add_argument("--output", type=Path, required=True, help="A new directory for bundle.zip and its repository")
    args = parser.parse_args()
    version = args.version or only_version(args.repository)
    args.output.mkdir(parents=True, exist_ok=False)
    # A short path: the agent's socket lies in this directory, and macOS limits the length of a socket's path.
    with tempfile.TemporaryDirectory(prefix="cobra-", dir="/tmp") as home, gnupg_home(home):
        subprocess.run(["gpg", "--batch", "--quiet", "--passphrase", "", "--quick-gen-key",
                        "Cobra UI rehearsal", "rsa3072", "sign", "1d"], check=True)
        listing = subprocess.check_output(["gpg", "--batch", "--with-colons", "--list-secret-keys"], text=True)
        key = next(line.split(":")[9] for line in listing.splitlines() if line.startswith("fpr:"))
        try:
            files = create_bundle(args.repository, version, key, args.output, args.android_only)
        finally:
            subprocess.run(["gpgconf", "--kill", "gpg-agent"], check=False)
    print(f"The rehearsal bundle has {len(files)} files and meets Central's requirements: {args.output / 'bundle.zip'}")


if __name__ == "__main__":
    main()
