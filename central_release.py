#!/usr/bin/env python3
"""Publish one version of Cobra UI to Maven Central. docs/releasing.md explains the steps and the states."""

import argparse
import base64
import contextlib
import fcntl
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

import central_files

API = "https://central.sonatype.com/api/v1/publisher"
PUBLIC = "https://repo1.maven.org/maven2"
FIRST_VERSION = (0, 3, 0)
# Answers to an upload with which Central documents that it created no deployment.
UPLOAD_REFUSED = (400, 401, 403, 413)

# The answers with which Central documents that it did not start a publication.
PUBLISH_REFUSED = (400, 401, 403, 404)
# A public file that is still missing after a day is missing for good.
DAY = 24 * 60 * 60
STATES = ("PENDING", "VALIDATING", "VALIDATED", "PUBLISHING", "PUBLISHED", "FAILED")
WORKING = ("PENDING", "VALIDATING", "PUBLISHING")

NOT_UPLOADED = "NOT_UPLOADED"
INTERRUPTED = "UPLOAD_INTERRUPTED"
GONE = "GONE"
NEXT_STEP = {
    NOT_UPLOADED: "Nothing is uploaded. Next: upload.",
    INTERRUPTED: "An upload was interrupted before Central returned its deployment ID. Look in the Central Portal for "
                 "a deployment with this attempt's name. If it is there, run: resolve --found ID. "
                 "If it is not, run: resolve --not-found",
    "PENDING": "Central has not checked the bundle yet. Ask again later: status.",
    "VALIDATING": "Central is checking the bundle. Ask again later: status.",
    "VALIDATED": "Central accepted the bundle. Next: publish, or drop.",
    "FAILED": "Central refused the bundle. Next: drop. After that, a corrected bundle can be a new attempt.",
    "PUBLISHING": "Central is publishing the version. Ask again later: status.",
    "PUBLISHED": "The version is published and final. Next: finish.",
    GONE: "Central has no such deployment. Next: prepare a new attempt.",
}

LOST = ("An upload of this version was lost and may still appear, so there can be no new attempt. If it appears, run: "
        "resolve --found ID. That drops it and allows a new attempt. If it does not appear, use the next version")


class Stop(Exception):
    """The command may not go on. The message says why, and what is allowed."""


class Refused(Exception):
    def __init__(self, status, message):
        super().__init__(f"Central answered {status}: {message}")
        self.status = status


class Unclear(Exception):
    """The request may or may not have reached Central."""


class NoRedirect(urllib.request.HTTPRedirectHandler):
    # A redirect would take the token to another address.
    def redirect_request(self, *_):
        return None


def read_token(path):
    path = Path(path)
    if not path.is_file():
        raise Stop(f"No publishing token: write its username and password on two lines in {path}, with mode 600")
    if path.stat().st_mode & 0o077:
        raise Stop(f"Other users can read {path}. Set its mode to 600")
    lines = path.read_text().split()
    if len(lines) != 2:
        raise Stop(f"{path} must hold the token's username and password on two lines")
    return ":".join(lines)


class Central:
    def __init__(self, token, api=API, public=PUBLIC):
        self.api = api
        self.public = public
        encoded = base64.b64encode(token.encode()).decode()
        self.authorization = f"Bearer {encoded}"
        self.secrets = (encoded, token, *token.split(":"))
        self.opener = urllib.request.build_opener(NoRedirect)

    def hide(self, text):
        """Central's answers are shown to the maintainer, so none of them may repeat the token."""
        with contextlib.suppress(ValueError):
            # JSON can write any character as an escape, which would hide the token from the search.
            text = json.dumps(self.hide_in(json.loads(text)), ensure_ascii=False)
        return self.hide_in(text)

    def hide_in(self, value):
        if isinstance(value, dict):
            return {self.hide_in(key): self.hide_in(item) for key, item in value.items()}
        if isinstance(value, list):
            return [self.hide_in(item) for item in value]
        if isinstance(value, str):
            for secret in filter(None, self.secrets):
                value = value.replace(secret, "[hidden]").replace(json.dumps(secret)[1:-1], "[hidden]")
        return value

    def request(self, *arguments, **options):
        try:
            return self.send(*arguments, **options)
        except (OSError, ValueError, http.client.HTTPException) as error:
            raise Unclear(self.hide(f"No complete answer from Central: {error}")) from None

    def send(self, method, path, query=None, body=None, content_type=None, expect=200):
        url = f"{self.api}/{path}" + (f"?{urllib.parse.urlencode(query)}" if query else "")
        headers = {"Authorization": self.authorization}
        if content_type:
            headers["Content-Type"] = content_type
        try:
            with self.opener.open(urllib.request.Request(url, body, headers, method=method), timeout=600) as answer:
                content = answer.read().decode()
                if answer.status != expect:
                    raise Unclear(f"Central answered {answer.status}, expected {expect}")
                return content
        except urllib.error.HTTPError as error:
            with error:
                message = self.hide(error.read().decode(errors="replace"))[:2000]
            if 400 <= error.code < 500:
                raise Refused(error.code, message) from None
            raise Unclear(f"Central answered {error.code}: {message}") from None

    def json(self, *arguments, **options):
        answer = self.request(*arguments, **options)
        try:
            data = json.loads(answer)
        except ValueError:
            data = None
        if not isinstance(data, dict):
            raise Unclear("Central's answer is not a JSON object")
        return data

    def upload(self, name, bundle):
        boundary = hashlib.sha256(name.encode()).hexdigest()
        body = b"".join((
            f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="bundle.zip"\r\n'
            "Content-Type: application/octet-stream\r\n\r\n".encode(),
            bundle, f"\r\n--{boundary}--\r\n".encode(),
        ))
        return self.request("POST", "upload", {"name": name, "publishingType": "USER_MANAGED"}, body,
                            f"multipart/form-data; boundary={boundary}", expect=201).strip()

    def status(self, deployment):
        """The deployment's description, or None when Central has no such deployment."""
        try:
            return self.json("POST", "status", {"id": deployment})
        except Refused as error:
            if error.status == 404:
                return None
            raise

    def deployments(self, prefix):
        found, page = [], 0
        while True:
            answer = self.json("GET", "deployments", {"deploymentName": prefix, "page": page, "size": 100})
            if not isinstance(answer.get("deployments"), list) or not isinstance(answer.get("pageCount"), int):
                raise Unclear("Central's list of deployments has an unknown form")
            for item in answer["deployments"]:
                # Central returns the deployments whose name contains the prefix.
                if (not isinstance(item, dict) or not item.get("deploymentId")
                        or prefix not in str(item.get("deploymentName"))):
                    raise Unclear("Central's list has a deployment without an ID or the name that was asked for")
                found.append(item)
            page += 1
            if page >= answer["pageCount"]:
                return found

    def is_published(self, module, version):
        answer = self.json("GET", "published", {"namespace": central_files.GROUP, "name": module, "version": version})
        if not isinstance(answer.get("published"), bool):
            raise Unclear("Central did not say whether the version is published")
        return answer["published"]

    def public_file(self, path):
        """The public bytes of PATH, read without the token, or None when it is not there."""
        try:
            with urllib.request.urlopen(f"{self.public}/{path}", timeout=120) as answer:
                return answer.read()
        except urllib.error.HTTPError as error:
            with error:
                if error.code == 404:
                    return None
            raise Unclear(f"{path}: the public repository answered {error.code}") from None
        except (OSError, http.client.HTTPException) as error:
            raise Unclear(f"{path}: {error}") from None


class Attempt:
    """One recorded bundle and what was asked of Central for it."""

    def __init__(self, directory):
        self.directory = directory
        self.record = json.loads((directory / "record.json").read_text())

    def save(self, **changes):
        record = {**self.record, **changes}
        write_record(self.directory, record)
        self.record = record

    @property
    def name(self):
        return self.record["name"]

    def bundle(self):
        """The recorded bytes. Anything else is never sent."""
        content = (self.directory / "bundle.zip").read_bytes()
        if hashlib.sha256(content).hexdigest() != self.record["sha256"]:
            raise Stop(f"{self.directory / 'bundle.zip'} is not the recorded bundle. Nothing was sent")
        return content


def write_record(directory, record):
    """Replace the record so that a crash of the computer leaves either the old or the new one."""
    temporary = directory / "record.json.new"
    with temporary.open("w") as file:
        json.dump(record, file, indent=2)
        file.write("\n")
        file.flush()
        os.fsync(file.fileno())
    os.replace(temporary, directory / "record.json")
    sync(directory)


def sync(path):
    descriptor = os.open(path, os.O_RDONLY)
    try:
        os.fsync(descriptor)
    finally:
        os.close(descriptor)


class Release:
    def __init__(self, version, state, central, confirm=input, say=print):
        if not re.fullmatch(r"\d+\.\d+\.\d+", version):
            raise Stop("Use a released version, such as 0.3.0")
        if tuple(map(int, version.split("."))) < FIRST_VERSION:
            raise Stop("0.3.0 is the first version on Maven Central")
        self.version = version
        self.directory = Path(state) / version
        self.central = central
        self.confirm = confirm
        self.say = say

    @contextlib.contextmanager
    def lock(self):
        self.directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        # Any of these may be new, up to ~/.cobra-ui in the home directory.
        for parent in list(self.directory.parents)[:3]:
            sync(parent)
        with (self.directory / "lock").open("w") as file:
            try:
                fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                raise Stop("Another command is working on this version") from None
            yield

    @property
    def prefix(self):
        return f"cobra-ui-{self.version}-attempt-"

    def attempts(self):
        paths = self.directory.glob("attempt-*/record.json")
        return sorted((Attempt(path.parent) for path in paths), key=lambda attempt: attempt.record["attempt"])

    def current(self):
        attempts = self.attempts()
        if not attempts:
            raise Stop("There is no attempt yet. Next: prepare")
        if attempts[-1].record["retired"]:
            raise Stop("The last attempt is retired. Next: prepare a new attempt")
        return attempts[-1]

    def describe(self, attempt):
        """The attempt's state, and Central's description of its deployment."""
        deployment = attempt.record["deployment"]
        if deployment is None:
            return (INTERRUPTED if attempt.record["uploadRequested"] else NOT_UPLOADED), None
        state, answer = self.look_up(deployment, attempt)
        self.remember(attempt, state)
        return state, answer

    @staticmethod
    def remember(attempt, state, **changes):
        """Save what stays true whatever Central answers later, together with CHANGES."""
        if state == "PUBLISHING":
            # Also when it was started in the Central Portal.
            changes.update(publishRequested=True, dropRequested=False)
        elif state == "PUBLISHED" and attempt.record["publishedSeen"] is None:
            changes["publishedSeen"] = time.time()
        if any(attempt.record[key] != value for key, value in changes.items()):
            attempt.save(**changes)

    @staticmethod
    def next_step(attempt, state):
        record = attempt.record
        if record["publishRequested"] and state == "VALIDATED":
            return ("Publication was requested, and Central has not started it. Ask again: status. "
                    "If this does not change, publish repeats the request for the same deployment")
        if record["publishRequested"] and state == GONE and not record["dropRequested"]:
            return ("Publication was requested, and Central does not show the deployment. It may still be published. "
                    "Ask again: status. If this does not change, use the next version")
        if record["dropRequested"] and state in ("VALIDATED", "FAILED"):
            return "A drop was requested and Central has not confirmed it. Next: drop"
        if record["lostUploads"] and state == GONE:
            return LOST
        return NEXT_STEP[state]

    def look_up(self, deployment, attempt):
        answer = self.central.status(deployment)
        if answer is None:
            return GONE, None
        if (answer.get("deploymentId") != deployment or answer.get("deploymentName") != attempt.name
                or answer.get("deploymentState") not in STATES):
            raise Unclear(f"Central's description of deployment {deployment} does not fit this attempt")
        return answer["deploymentState"], answer

    def stop_unless_replaceable(self, attempt, state):
        """Go on only when nothing of this attempt can reach Maven Central any more."""
        record = attempt.record
        if (state not in (NOT_UPLOADED, GONE)
                or state == GONE and record["publishRequested"] and not record["dropRequested"]):
            raise Stop(f"Attempt {record['attempt']} is not retired ({state}). {self.next_step(attempt, state)}")

    @staticmethod
    def stop_if_lost(attempt):
        """An attempt is retired only when each upload that was sent for it is accounted for."""
        if attempt.record["lostUploads"]:
            raise Stop(LOST)

    def is_published(self):
        """Whether the version was ever seen on Maven Central. The first sign is saved at once."""
        attempts = self.attempts()
        if any(attempt.record["publishedSeen"] is not None for attempt in attempts):
            return True
        if not any(self.central.is_published(module, self.version) for module in central_files.modules()):
            return False
        if attempts:
            self.remember(attempts[-1], "PUBLISHED")
        return True

    def stop_if_published(self):
        if self.is_published():
            raise Stop(f"{self.version} is already on Maven Central. Next: finish")

    def stop_at_other_deployments(self, allowed=None):
        """Central's own list also shows an upload whose ID was never recorded."""
        for item in self.central.deployments(self.prefix):
            if item.get("deploymentId") != allowed:
                raise Stop(self.central.hide(
                    f"Central has another deployment of this version: {item.get('deploymentName')}, "
                    f"ID {item.get('deploymentId')}, {item.get('deploymentState')}. "
                    "If an upload of this attempt was interrupted or lost, run: resolve --found ID. "
                    "Otherwise drop it in the Central Portal"))

    def make_room_for_key(self, attempt, state):
        """A new signing key replaces the attempt: wait for Central's check, then drop the deployment."""
        while state in ("PENDING", "VALIDATING"):
            self.say(f"{state}: waiting, because the earlier attempt has another key")
            time.sleep(15)
            state, _ = self.describe(attempt)
        if state in ("PUBLISHING", "PUBLISHED"):
            raise Stop(f"{state}: the earlier attempt keeps its key. Use the new key from the next version")
        if state in ("VALIDATED", "FAILED"):
            self.say("The earlier attempt has another key and must be dropped first")
            self.drop(attempt)
            return GONE
        return state

    def prepare(self, commit, key, build):
        self.stop_if_published()
        attempts = self.attempts()
        waiting = [attempt for attempt in attempts if not attempt.record["retired"]]
        for attempt in waiting:
            state, _ = self.describe(attempt)
            if key != attempt.record["key"]:
                state = self.make_room_for_key(attempt, state)
            self.stop_unless_replaceable(attempt, state)
        for attempt in attempts:
            self.stop_if_lost(attempt)
        self.stop_at_other_deployments()
        for attempt in waiting:
            attempt.save(retired=True)
        number = len(attempts) + 1
        # Until the rename below, an interrupted build is no attempt.
        workspace = self.directory / "preparing"
        shutil.rmtree(workspace, ignore_errors=True)
        workspace.mkdir()
        files = build(workspace)
        # The build takes many minutes.
        self.stop_if_published()
        self.stop_at_other_deployments()
        sha256 = central_files.digest(workspace / "bundle.zip")
        write_record(workspace, {
            "version": self.version, "attempt": number, "name": f"{self.prefix}{number}-{sha256}",
            "commit": commit, "key": key, "sha256": sha256, "files": files,
            "uploadRequested": False, "lostUploads": 0, "deployment": None, "lateCopy": None,
            "publishRequested": False, "dropRequested": False, "publishedSeen": None,
            "retired": False, "finished": False,
        })
        sync(workspace / "bundle.zip")
        os.rename(workspace, self.directory / f"attempt-{number}")
        sync(self.directory)
        self.say(f"Attempt {number} of {self.version} is recorded, and nothing is uploaded.\n"
                 f"Commit {commit}\nBundle SHA-256 {sha256}\nNext: upload")

    def upload(self):
        self.stop_if_published()
        attempt = self.current()
        state, _ = self.describe(attempt)
        if state != NOT_UPLOADED:
            raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
        bundle = attempt.bundle()
        self.stop_at_other_deployments()
        attempt.save(uploadRequested=True)
        try:
            deployment = self.central.upload(attempt.name, bundle)
        except Refused as error:
            if error.status not in UPLOAD_REFUSED:
                raise
            attempt.save(uploadRequested=False)
            raise Stop(f"Central refused the upload and made no deployment. {error}") from None
        if not re.fullmatch(r"[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", deployment):
            raise Unclear("Central's answer to the upload is not a deployment ID")
        attempt.save(deployment=deployment)
        self.say(f"Uploaded as deployment {deployment}. It is only checked, not published. Next: status")

    def resolve(self, found=None):
        self.stop_if_published()
        attempts = self.attempts()
        if found and attempts and attempts[-1].record["lostUploads"] and (
                attempts[-1].record["deployment"] or attempts[-1].record["retired"]):
            self.drop_late_copy(attempts[-1], found)
            return
        attempt = self.current()
        state, _ = self.describe(attempt)
        # A lost upload can also appear after "not found".
        late = found and state == NOT_UPLOADED and attempt.record["lostUploads"]
        if state != INTERRUPTED and not late:
            raise Stop(f"No upload was interrupted ({state}). {self.next_step(attempt, state)}")
        if found:
            state, _ = self.look_up(found, attempt)
            if state == GONE:
                raise Stop(f"Central has no deployment {found}")
            # The ID accounts for one upload. Any other lost one may still appear.
            self.remember(attempt, state, uploadRequested=True, deployment=found,
                          lostUploads=attempt.record["lostUploads"] - (1 if late else 0))
        else:
            self.stop_at_other_deployments()
            attempt.save(uploadRequested=False, lostUploads=attempt.record["lostUploads"] + 1)
        self.status()

    def drop_late_copy(self, attempt, found):
        """A lost upload that appears after the same bundle was sent again is dropped, whatever became of the other."""
        if found == attempt.record["deployment"]:
            raise Stop("This is the attempt's recorded deployment, not the lost one. Next: status")
        state, answer = self.look_up(found, attempt)
        if state == GONE and found != attempt.record["lateCopy"]:
            raise Stop(f"Central has no deployment {found}")
        self.remember(attempt, state)
        if state not in ("VALIDATED", "FAILED", GONE):
            raise Stop(f"{state}: nothing was sent. {NEXT_STEP[state]}")
        if state != GONE:
            self.show_errors(state, answer)
            if self.confirm("Type 'late copy' to drop it: ").strip() != "late copy":
                raise Stop("Not confirmed. Nothing was sent")
            self.stop_if_published()
            # Saved first: once it is gone, Central no longer tells whose deployment it was.
            attempt.save(lateCopy=found)
            self.central.request("DELETE", f"deployment/{found}", expect=204)
            state, _ = self.look_up(found, attempt)
            if state != GONE:
                raise Stop(f"Central has not confirmed the drop yet ({state}). Run the same command again")
        attempt.save(lateCopy=None, lostUploads=attempt.record["lostUploads"] - 1)
        self.say("Central confirmed that the late copy is gone. Next: "
                 + ("prepare a new attempt" if attempt.record["retired"] else "status"))

    def status(self):
        attempts = self.attempts()
        state = answer = None
        if attempts and not attempts[-1].record["retired"]:
            state, answer = self.describe(attempts[-1])
        # While Central works on the deployment, its state says enough.
        busy = state in WORKING and attempts[-1].record["publishedSeen"] is None
        if not busy and self.is_published():
            self.say(f"{self.version}: PUBLISHED\n{NEXT_STEP['PUBLISHED']}")
            return "PUBLISHED"
        attempt = self.current()
        self.say(f"Attempt {attempt.record['attempt']} of {self.version}: {state}\nName {attempt.name}")
        self.show_errors(state, answer)
        self.say(self.next_step(attempt, state))
        return state

    def show_errors(self, state, answer):
        if state == "FAILED":
            self.say(json.dumps(self.central.hide_in(answer.get("errors")), indent=2))

    def wait(self, seconds=15):
        unchanged = 0
        while True:
            state = self.status()
            if state == "VALIDATED" and self.current().record["publishRequested"] and unchanged < 20:
                # Central needs a moment to start a publication. One that never arrived does not start at all.
                unchanged += 1
            elif state not in WORKING:
                return
            time.sleep(seconds)

    def stop_unless_publishable(self):
        self.stop_if_published()
        attempt = self.current()
        state, _ = self.describe(attempt)
        if state != "VALIDATED":
            raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
        if attempt.record["dropRequested"]:
            raise Stop("A drop of this attempt was requested. Next: drop")
        self.stop_at_other_deployments(allowed=attempt.record["deployment"])
        return attempt

    def publish(self):
        attempt = self.stop_unless_publishable()
        self.say(f"Commit {attempt.record['commit']}\nBundle SHA-256 {attempt.record['sha256']}\n"
                 "A published version can never be changed or removed.")
        if self.confirm(f"Type {self.version} to publish it: ").strip() != self.version:
            raise Stop("Not confirmed. Nothing was sent")
        # The maintainer may have taken a long time to answer.
        attempt = self.stop_unless_publishable()
        first = not attempt.record["publishRequested"]
        attempt.save(publishRequested=True)
        try:
            self.central.request("POST", f"deployment/{attempt.record['deployment']}", expect=204)
        except Refused as error:
            # The refusal of a repeated request says nothing about the first one.
            if not first or error.status not in PUBLISH_REFUSED:
                raise
            attempt.save(publishRequested=False)
            raise Stop(f"Central refused to publish. {error}") from None
        self.say("Central is publishing the version. Next: status, and finish once it is PUBLISHED")

    def drop(self, attempt=None):
        attempt = attempt or self.current()
        self.stop_if_published()
        state, answer = self.describe(attempt)
        if state == "VALIDATED" and attempt.record["publishRequested"]:
            raise Stop("Publication of this deployment was requested and may still start. Nothing was sent. Next: status")
        if state in ("VALIDATED", "FAILED"):
            self.show_errors(state, answer)
            if attempt.record["lostUploads"]:
                self.say(LOST)
            number = f"attempt {attempt.record['attempt']}"
            if self.confirm(f"Type '{number}' to drop it: ").strip() != number:
                raise Stop("Not confirmed. Nothing was sent")
            self.stop_if_published()
            if self.describe(attempt)[0] != state:
                raise Stop("The deployment changed in the meantime. Nothing was sent. Next: status")
            attempt.save(dropRequested=True)
            self.central.request("DELETE", f"deployment/{attempt.record['deployment']}", expect=204)
            state, _ = self.describe(attempt)
            if state != GONE:
                raise Stop(f"Central has not confirmed the drop yet ({state}). Run drop again")
        elif state != GONE:
            raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
        elif attempt.record["publishRequested"] and not attempt.record["dropRequested"]:
            self.stop_unless_replaceable(attempt, state)
        self.stop_if_published()
        attempt.save(retired=True)
        self.say("Central confirmed that the deployment is gone. The attempt is retired.\n"
                 + (LOST if attempt.record["lostUploads"] else "Next: prepare a new attempt"))

    def finish(self):
        attempts = self.attempts()
        if not attempts:
            raise Stop("There is no recorded bundle to compare with")
        attempt = attempts[-1]
        if not self.is_published():
            state, _ = self.describe(attempt)
            if state != "PUBLISHED":
                raise Stop(f"{self.version} is not published. {self.next_step(attempt, state)}")
        attempt = self.attempts()[-1]
        self.remember(attempt, "PUBLISHED")
        missing, different = [], []
        for path, sha256 in attempt.record["files"].items():
            content = self.central.public_file(path)
            if content is None:
                missing.append(path)
            elif hashlib.sha256(content).hexdigest() != sha256:
                different.append(path)
        if different:
            raise Stop("These public files are not the recorded ones. Do not repair this version, use a new one:\n"
                       + "\n".join(different))
        if missing and time.time() - attempt.record["publishedSeen"] > DAY:
            raise Stop("These files are still missing a day after publication. The version is incomplete and cannot be "
                       "repaired, use a new one:\n" + "\n".join(missing))
        if missing:
            raise Stop("These files are not public yet. Run finish again later:\n" + "\n".join(missing))
        attempt.save(finished=True)
        self.say(f"All {len(attempt.record['files'])} public files of {self.version} match the recorded bundle")


def reviewed_commit(source):
    """HEAD, when the tree is clean and the commit is on the public main branch."""
    def git(*arguments):
        return subprocess.check_output(["git", "-C", str(source), *arguments], text=True).strip()

    if git("status", "--porcelain"):
        raise Stop("The source tree has changes. Use a clean checkout of the release commit")
    git("fetch", "--quiet", "https://github.com/nick-cobra/cobra-ui.git", "main")
    commit = git("rev-parse", "HEAD")
    if subprocess.run(["git", "-C", str(source), "merge-base", "--is-ancestor", commit, "FETCH_HEAD"]).returncode:
        raise Stop(f"{commit} is not on main. Only a reviewed commit can be published")
    return commit


def build_bundle(source, commit, version, key, gradle, workspace):
    """Build COMMIT, not the working directory, and pack it."""
    exported = workspace / "source"
    exported.mkdir()
    archive = subprocess.run(["git", "-C", str(source), "archive", commit], stdout=subprocess.PIPE, check=True)
    subprocess.run(["tar", "-x", "-C", str(exported)], input=archive.stdout, check=True)
    verified = workspace / "verified"
    subprocess.run([sys.executable, str(exported / "verify_packaging.py"), "--check-contracts", "--version", version,
                    "--gradle", gradle, "--output", str(verified)], check=True)
    files = central_files.create_bundle(verified / "maven", version, key, workspace)
    for directory in (exported, verified, workspace / "repository"):
        shutil.rmtree(directory)
    return files


def main():
    home = Path.home() / ".cobra-ui"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--token", type=Path, default=home / "central-token",
                        help="A file with the token's username and password on two lines, readable only by you")
    commands = parser.add_subparsers(dest="command", required=True)
    prepare = commands.add_parser("prepare", help="Build, sign and record a new attempt. Uploads nothing")
    prepare.add_argument("--key", required=True, help="The full fingerprint of the signing key, in GnuPG's keyring")
    prepare.add_argument("--gradle", default="gradle", help="Gradle 9.7.0")
    commands.add_parser("upload", help="Send the recorded bundle to be checked. Publishes nothing")
    status = commands.add_parser("status", help="Ask Central for the state and show the next step")
    status.add_argument("--wait", action="store_true", help="Ask again until Central has finished")
    resolve = commands.add_parser("resolve", help="Record what the Central Portal shows after an interrupted upload")
    answer = resolve.add_mutually_exclusive_group(required=True)
    answer.add_argument("--found", metavar="ID", help="The deployment with this attempt's name")
    answer.add_argument("--not-found", action="store_true", help="The portal has no deployment with that name")
    commands.add_parser("publish", help="Publish the checked bundle, after you confirm. This is final")
    commands.add_parser("drop", help="Drop a checked or refused bundle, after you confirm")
    commands.add_parser("finish", help="Compare the public files with the recorded bundle")
    args = parser.parse_args()
    try:
        release = Release(args.version, home / "central", Central(read_token(args.token)))
        with release.lock():
            if args.command == "prepare":
                if not re.fullmatch(r"[0-9A-F]{40}", args.key):
                    raise Stop("Pass the key's full fingerprint: 40 characters, without spaces")
                if subprocess.run(["gpg", "--batch", "--list-secret-keys", args.key], stdout=subprocess.DEVNULL,
                                  stderr=subprocess.DEVNULL).returncode:
                    raise Stop(f"GnuPG has no private key {args.key}")
                source = Path(__file__).resolve().parent
                commit = reviewed_commit(source)
                release.prepare(commit, args.key, lambda workspace: build_bundle(
                    source, commit, args.version, args.key, args.gradle, workspace))
            elif args.command == "status" and args.wait:
                release.wait()
            elif args.command == "resolve":
                release.resolve(args.found)
            else:
                getattr(release, args.command)()
    except (Refused, Unclear) as error:
        sys.exit(f"{error}\nNext: status")
    except (Stop, ValueError) as error:
        sys.exit(str(error))
    except subprocess.CalledProcessError as error:
        sys.exit(f"{error.cmd[0]} failed with code {error.returncode}. No new attempt was recorded")
    except FileNotFoundError as error:
        sys.exit(f"Not found: {error.filename}")


if __name__ == "__main__":
    main()
