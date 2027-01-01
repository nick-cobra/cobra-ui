#!/usr/bin/env python3
"""Publish one version of Cobra UI to Maven Central. docs/releasing.md explains the steps and what can go wrong."""

import argparse
import base64
import contextlib
import fcntl
import hashlib
import http.client
import json
import os
from pathlib import Path
import pwd
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

import central_files

API = "https://central.sonatype.com/api/v1/publisher"
PUBLIC = "https://repo1.maven.org/maven2"
SOURCE = "https://github.com/nick-cobra/cobra-ui.git"
FIRST_VERSION = (0, 3, 0)
STATES = ("PENDING", "VALIDATING", "VALIDATED", "PUBLISHING", "PUBLISHED", "FAILED")
# None of the maintainer's own Git settings: they could take another repository or other files in place of SOURCE.
GIT = {name: value for name, value in os.environ.items() if not name.startswith("GIT_")}
GIT.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1", GIT_ATTR_NOSYSTEM="1")


class Stop(Exception):
    """The command may not go on. The message says why and what to do."""


class Unclear(Exception):
    """A request failed, or Central's answer does not fit it."""


class Unusable(Unclear):
    """Central answered, and the answer contradicts itself or is not one that Central documents."""


class Missing(Unusable):
    """Central answered 404."""


# The warning comes first, because a maintainer may follow a message sentence by sentence.
DROP_THERE = ("If it is PUBLISHING or PUBLISHED there, do not drop it, but run finish. "
              "Otherwise drop it if it is there")
# What can end a request, or the saving of its answer, half way.
INTERRUPTIONS = (Unclear, OSError, KeyboardInterrupt)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    # A redirect would take the token to another address, or a download to one without a verified connection.
    def redirect_request(self, *_):
        return None


class OneLength(urllib.request.BaseHandler):
    """Accepts only answers with one length, or in chunks. Python reads some part of any other one without a word."""
    def http_response(self, _, answer):
        lengths = [length.strip(" \t") for length in answer.headers.get_all("Content-Length", [])]
        # Python reads chunks only when the value is exactly this word.
        chunks = answer.headers.get_all("Transfer-Encoding", [])
        if answer.status == 204:
            clear = not chunks and lengths in ([], ["0"])
        else:
            clear = not lengths and [chunk.lower() for chunk in chunks] == ["chunked"] \
                or not chunks and len(lengths) == 1 and re.fullmatch("[0-9]{1,12}", lengths[0])
        if answer.headers.defects or not clear:
            raise Unusable(f"the length of an answer with status {answer.status} is not clear")
        return answer

    https_response = http_response


OPENER = urllib.request.build_opener(NoRedirect, OneLength)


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


def says_deployment_is_gone(content, deployment):
    """Central's own answer about this deployment, and not any other 404, such as a web page."""
    answer = strict_json(content) or {}
    # The real API puts its error in "error", and nothing beside it. The API description has it at the top.
    if list(answer) == ["error"] and isinstance(answer["error"], dict):
        answer = answer["error"]
    elif not {"httpStatus", "errorCode"} <= set(answer):
        return False
    expected = {"httpStatus": 404, "errorCode": 10404, "explanation": None, "data": None}
    message = answer.get("message")
    return isinstance(message, str) and all(
        name in expected and value == expected[name] for name, value in answer.items() if name != "message"
    ) and re.fullmatch(
        rf"deployment( with provided id)?( {deployment})? not found\.?", message, re.IGNORECASE) is not None


def strict_json(content):
    """The object in Central's answer, or None when it is no object or says something twice."""
    try:
        text = content if isinstance(content, str) else content.decode()
        data = json.loads(text, object_pairs_hook=unique, parse_constant=refuse)
    except (ValueError, RecursionError):
        data = None
    return data if isinstance(data, dict) else None


def are_packages_of(name, purls):
    """Whether every package that Central found in this deployment is ours and has the version in its name."""
    version = name[len("cobra-ui-"):name.index("-attempt-")]
    modules = "|".join(central_files.modules())
    qualifier = r"[a-z][a-z0-9._-]*=([\w.~:/-]|%[0-9a-fA-F]{2})+"
    package = (rf"pkg:maven/{re.escape(central_files.GROUP)}/({modules})@{re.escape(version)}"
               rf"(\?{qualifier}(&{qualifier})*)?")
    repeated = r"[?&]([^=]+)=.*&\1="
    return purls is None or isinstance(purls, list) and all(
        isinstance(purl, str) and re.fullmatch(package, purl) and not re.search(repeated, purl) for purl in purls)


def is_reasons(errors):
    """Central gives its reasons as lists of texts, by component."""
    return errors is None or isinstance(errors, dict) and all(
        isinstance(texts, list) and all(isinstance(text, str) for text in texts) for texts in errors.values())


def is_json(text):
    try:
        json.loads(text)
    except (ValueError, RecursionError):
        return False
    return True


def unique(pairs):
    """An object of a JSON answer. Python would take the last of two equal keys."""
    if len(dict(pairs)) != len(pairs):
        raise ValueError("a key is there twice")
    return dict(pairs)


def refuse(constant):
    raise ValueError(f"{constant} is not JSON")


class Central:
    def __init__(self, read_token, api=API, public=PUBLIC):
        self.api = api
        self.public = public
        self.read_token = read_token
        self.authorization = None
        self.secrets = ()

    def sign_in(self):
        """Read the token before the first request that needs it, so that a missing one hides no other advice."""
        if not self.authorization:
            token = self.read_token()
            encoded = base64.b64encode(token.encode()).decode()
            self.secrets = (encoded, token, *token.split(":"))
            self.authorization = f"Bearer {encoded}"

    def hide(self, text):
        """Central's answers are shown to the maintainer, so none of them may repeat the token."""
        try:
            # JSON can write any character as an escape, which would hide the token from the search.
            text = json.dumps(self.hide_in(json.loads(text)), ensure_ascii=False)
        except ValueError:
            pass
        except RecursionError:
            return "an answer that cannot be shown"
        text = self.hide_in(text)
        # Control characters could change what the terminal shows.
        return "".join(character if character.isprintable() or character == "\n" else "?" for character in text)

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
            kind = Unclear if isinstance(error, (OSError, http.client.IncompleteRead)) else Unusable
            cause = getattr(error, "reason", None)
            # Only the type, because the text can repeat a part of the answer.
            name = type(cause if isinstance(cause, Exception) else error).__name__
            raise kind(f"No complete answer from Central: {name}") from None

    def send(self, method, path, query=None, body=None, content_type=None, expect=200):
        url = f"{self.api}/{path}" + (f"?{urllib.parse.urlencode(query)}" if query else "")
        self.sign_in()
        headers = {"Authorization": self.authorization}
        if content_type:
            headers["Content-Type"] = content_type
        try:
            with OPENER.open(urllib.request.Request(url, body, headers, method=method), timeout=600) as answer:
                if answer.status != expect:
                    raise Unusable(f"Central answered {answer.status}, expected {expect}")
                return answer.read().decode()
        except urllib.error.HTTPError as error:
            with error:
                content = error.read()
            message = content.decode(errors="replace")
            if "\\" in message and not is_json(message):
                # An escaped token in it could not be found.
                message = "an answer that cannot be shown"
            message = self.hide(message)[:2000]
            problem = (Missing if error.code == 404 else Unclear)(f"Central answered {error.code}: {message}")
            # As it arrived, so it is never shown.
            problem.content = content
            raise problem from None

    def json(self, *arguments, **options):
        data = strict_json(self.request(*arguments, **options))
        if data is None:
            raise Unusable("Central's answer is not a JSON object")
        if {"error", "httpStatus", "errorCode"} & set(data):
            raise Unusable("Central's answer is a success and an error")
        return data

    @staticmethod
    def upload_form(name, bundle):
        """The upload's body and its type, ready before the record says that the upload was started."""
        boundary = hashlib.sha256(name.encode()).hexdigest()
        body = b"".join((
            f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="bundle.zip"\r\n'
            "Content-Type: application/octet-stream\r\n\r\n".encode(),
            bundle, f"\r\n--{boundary}--\r\n".encode(),
        ))
        return body, f"multipart/form-data; boundary={boundary}"

    def upload(self, name, form):
        return self.request("POST", "upload", {"name": name, "publishingType": "USER_MANAGED"}, *form, expect=201)

    def status(self, deployment, name):
        """The deployment's description, or None when Central has no such deployment."""
        try:
            return self.described(deployment, name)
        except Unusable as error:
            if isinstance(error, Missing) and says_deployment_is_gone(error.content, deployment):
                return None
            raise Unclear(f"{error}. This does not show the state of the deployment. If it does not change, look in "
                          f"the Central Portal for {name}, and follow docs/releasing.md for the state there") from None

    def described(self, deployment, name):
        answer = self.json("POST", "status", {"id": deployment})
        if (str(answer.get("deploymentId")).lower(), answer.get("deploymentName")) != (deployment, name) \
                or answer.get("deploymentState") not in STATES \
                or not is_reasons(answer.get("errors")) or not are_packages_of(name, answer.get("purls")):
            raise Unusable(f"Central's answer does not describe deployment {deployment}")
        if answer["deploymentState"] != "FAILED" and answer.get("errors"):
            raise Unusable(f"Central says that deployment {deployment} is {answer['deploymentState']}, and also that "
                           "it has errors")
        return answer

    def is_published(self, module, version):
        question = {"namespace": central_files.GROUP, "name": module, "version": version}
        answer = self.json("GET", "published", question)
        # It must not name another module, if it names one.
        if not isinstance(answer.get("published"), bool) or {**question, **answer} != {**answer, **question} \
                or answer.get("errors") not in (None, {}):
            raise Unclear("Central did not say whether the version is published")
        return answer["published"]

    def public_file(self, path):
        """The public bytes of PATH, read without the token, or None when it is not there."""
        try:
            try:
                answer = OPENER.open(f"{self.public}/{path}", timeout=120)
            except urllib.error.HTTPError as error:
                answer = error
            with answer:
                if answer.status not in (200, 404):
                    raise Unclear(f"the public repository answered {answer.status}")
                # An answer that is cut off says nothing, also when it is a 404.
                content = answer.read()
                return content if answer.status == 200 else None
        except (Unclear, OSError, ValueError, http.client.HTTPException) as error:
            raise Unclear(f"{path}: {error}") from None


def explain(answer):
    """The state in Central's answer, with the reasons when Central refused the bundle."""
    if not answer:
        return "not there"
    if answer["deploymentState"] != "FAILED":
        return answer["deploymentState"]
    errors = answer.get("errors")
    reasons = json.dumps(errors, indent=2) if errors else "Central gave no reason. Look in the Central Portal"
    return f"FAILED\n{reasons}"


def write_record(directory, record):
    """Replace the record so that a crash of the computer leaves either the old or the new one."""
    temporary = directory / "record.json.new"
    with temporary.open("w") as file:
        json.dump(record, file, indent=2)
        file.write("\n")
        file.flush()
        sync_descriptor(file.fileno())
    os.replace(temporary, directory / "record.json")
    for path in (directory, directory.parent):
        sync(path)


def sync_descriptor(descriptor):
    """Wait until the disk itself has the data. On a Mac, fsync leaves it in the drive's cache."""
    if hasattr(fcntl, "F_FULLFSYNC"):
        fcntl.fcntl(descriptor, fcntl.F_FULLFSYNC)
    else:
        os.fsync(descriptor)


def sync(path):
    descriptor = os.open(path, os.O_RDONLY)
    try:
        sync_descriptor(descriptor)
    finally:
        os.close(descriptor)


class Release:
    """The steps for one version. Each prepared bundle is one numbered attempt with its own record."""

    def __init__(self, version, state, central, confirm=input, say=print):
        if not re.fullmatch(r"\d+\.\d+\.\d+", version) or tuple(map(int, version.split("."))) < FIRST_VERSION:
            raise Stop("Use a released version. 0.3.0 is the first one on Maven Central")
        self.version = version
        self.directory = Path(state) / version
        self.central = central
        self.confirm = confirm
        self.say = say

    @contextlib.contextmanager
    def lock(self):
        self.directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        # Any of these may be new, up to the account's own directory.
        for parent in list(self.directory.parents)[:3]:
            sync(parent)
        with (self.directory / "lock").open("w") as file:
            try:
                fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                raise Stop("Another command is working on this version") from None
            yield

    def records(self):
        """The record of every attempt, oldest first."""
        records = [json.loads(path.read_text()) for path in self.directory.glob("attempt-*/record.json")]
        return sorted(records, key=lambda record: record["attempt"])

    def current(self):
        records = self.records()
        if not records:
            raise Stop("Nothing is prepared. Next: prepare")
        return records[-1]

    def unblocked(self):
        """The current record, unless it shows an interruption. Its advice does not need an answer from Central."""
        record = self.current()
        self.stop_if_requested(record)
        if record["uploadStarted"] and not record["deployment"]:
            raise Stop(self.interrupted_upload(record))
        return record

    def path(self, record):
        return self.directory / f"attempt-{record['attempt']}"

    def save(self, record, **changes):
        record.update(changes)
        write_record(self.path(record), record)

    def stop_if_public(self):
        if any(self.central.is_published(module, self.version) for module in central_files.modules()):
            raise Stop(f"{self.version} is already on Maven Central. "
                       + ("Next: finish" if self.records() else "This account has no record of it. Use a new version"))

    def stop_if_requested(self, record):
        if record["publishRequested"]:
            raise Stop(self.requested(record))

    def requested(self, record):
        """The only advice after a publish request, whether or not it arrived."""
        return ("Publication was requested, and the request is never sent again. Look in the Central Portal for "
                f"{record['name']}. VALIDATED: publish it there, or drop it there and use a new version. FAILED: "
                "drop it there and use a new version. PUBLISHING, PUBLISHED or not "
                "there: run finish, and use a new version if files are still missing after a day")

    def next_step(self, answer):
        """What the maintainer does about a deployment that is not VALIDATED."""
        if not answer:
            return ("Central does not know this deployment. Look in the Central Portal for every deployment of this "
                    f"version. {DROP_THERE}. Then the next step is prepare")
        if answer["deploymentState"] == "FAILED":
            return "Central refused the bundle. Drop it in the Central Portal. Next: prepare a corrected bundle"
        if answer["deploymentState"] in ("PUBLISHING", "PUBLISHED"):
            return "Central is publishing it. Next: finish"
        return "Central is still checking it. Next: upload, which now only waits"

    def interrupted_upload(self, record):
        return ("The upload was started, and no deployment ID was saved. The bundle is never sent again. "
                f"Look in the Central Portal for {record['name']}. {DROP_THERE}. "
                "Then the next step is prepare")

    def stop_if_there(self, records):
        """Refuse while the version is public, or Central still has an earlier deployment."""
        self.stop_if_public()
        for record in records:
            answer = record["deployment"] and self.central.status(record["deployment"], record["name"])
            if answer and answer["deploymentState"] in ("PUBLISHING", "PUBLISHED"):
                raise Stop(f"Central is publishing {record['name']}. Next: finish")
            if answer:
                raise Stop(f"Central still has {record['name']}: {explain(answer)}\n"
                           "Drop it in the Central Portal. Next: prepare. If Central still has it after that, use a "
                           "new version")

    def prepare(self, key, build):
        records = self.records()
        for record in records:
            self.stop_if_requested(record)
        self.stop_if_there(records)
        if any(record["uploadStarted"] for record in records):
            self.say(f"An earlier upload of {self.version} was started. Look in the Central Portal for every "
                     f"deployment of {self.version}. {DROP_THERE}")
            if self.confirm("Type 'none' when the Central Portal shows none: ").strip() != "none":
                raise Stop("Not confirmed. Nothing was prepared")
            # The maintainer may have taken a long time to answer.
            self.stop_if_there(records)
        number = len(records) + 1
        # Until the rename below, an interrupted build is no attempt.
        workspace = self.directory / "preparing"
        shutil.rmtree(workspace, ignore_errors=True)
        workspace.mkdir()
        commit = build(workspace)
        sha256 = central_files.digest(workspace / "bundle.zip")
        files = central_files.bundle_files(workspace / "bundle.zip")
        if any(record["uploadStarted"] and record["sha256"] == sha256 for record in records):
            raise Stop("This is the same bundle as an earlier one, and a bundle is never sent twice")
        sync(workspace / "bundle.zip")
        write_record(workspace, {
            "version": self.version, "attempt": number, "name": f"cobra-ui-{self.version}-attempt-{number}-{sha256}",
            "commit": commit, "key": key, "sha256": sha256, "files": files,
            "uploadStarted": False, "deployment": None, "publishRequested": False,
        })
        os.rename(workspace, self.directory / f"attempt-{number}")
        sync(self.directory)
        self.say(f"Attempt {number} of {self.version} is recorded, and nothing is uploaded.\n"
                 f"Commit {commit}\nBundle SHA-256 {sha256}\nNext: upload")

    def upload(self):
        """Send the bundle, once. Then wait until Central has checked it."""
        record = self.unblocked()
        self.stop_if_public()
        if not record["uploadStarted"]:
            bundle = (self.path(record) / "bundle.zip").read_bytes()
            if hashlib.sha256(bundle).hexdigest() != record["sha256"]:
                raise Stop("The file bundle.zip is not the recorded bundle. Nothing was sent. Next: prepare")
            form = self.central.upload_form(record["name"], bundle)
            try:
                self.save(record, uploadStarted=True)
                answer = self.central.upload(record["name"], form)
                if not re.fullmatch(r"[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}(\r?\n)?", answer):
                    raise Unclear("Central's answer to the upload is not a deployment ID")
                # The case of a UUID's letters means nothing.
                deployment = answer.strip().lower()
                self.say(f"Uploaded as deployment {deployment}. Central checks it and publishes nothing")
                self.save(record, deployment=deployment)
            except INTERRUPTIONS as error:
                # The saved record decides, because it is what the next command reads.
                record = self.current()
                if record["deployment"]:
                    advice = "The deployment ID is saved. Next: upload, which now only waits"
                elif record["uploadStarted"]:
                    advice = self.interrupted_upload(record)
                else:
                    advice = "Nothing was sent. Next: upload"
                raise Stop(f"{str(error) or 'Stopped'}\n{advice}") from None
        while True:
            answer = self.central.status(record["deployment"], record["name"])
            self.say(f"{record['name']}: {explain(answer)}")
            state = answer and answer["deploymentState"]
            if state not in ("PENDING", "VALIDATING"):
                break
            time.sleep(15)
        if state != "VALIDATED":
            raise Stop(self.next_step(answer))
        self.say("Next: publish")

    def publishable(self):
        record = self.unblocked()
        self.stop_if_public()
        if not record["uploadStarted"]:
            raise Stop("Central has not checked this bundle. Next: upload")
        answer = self.central.status(record["deployment"], record["name"])
        if not answer or answer["deploymentState"] != "VALIDATED":
            raise Stop(f"Nothing was sent. The deployment is {explain(answer)}\n{self.next_step(answer)}")
        return record

    def publish(self):
        """Ask Central to publish the bundle, once."""
        record = self.publishable()
        self.say(f"Commit {record['commit']}\nBundle SHA-256 {record['sha256']}\n"
                 "A published version can never be changed or removed.")
        if self.confirm(f"Type {self.version} to publish it: ").strip() != self.version:
            raise Stop("Not confirmed. Nothing was sent")
        # The maintainer may have taken a long time to answer.
        record = self.publishable()
        try:
            self.save(record, publishRequested=True)
            self.central.request("POST", f"deployment/{record['deployment']}", expect=204)
        except INTERRUPTIONS as error:
            record = self.current()
            advice = self.requested(record) if record["publishRequested"] else "Nothing was sent. Next: publish"
            raise Stop(f"{str(error) or 'Stopped'}\n{advice}") from None
        self.say("Central accepted the request to publish the version. Next: finish. New files can take a while to "
                 "appear. If files are still missing after an hour, do what finish says about the Central Portal")

    def finish(self):
        """Compare the public files with the recorded ones."""
        if not self.records():
            raise Stop(f"This account has no record of {self.version}. Run finish on the Mac and account that "
                       "prepared it")
        # A bundle that was never sent cannot be public, but the current one still decides the advice.
        records = [record for record in self.records() if record["uploadStarted"] or record == self.current()]
        # After a publish request only that bundle counts.
        records = [record for record in records if record["publishRequested"]] or records
        for record in records:
            bundle = self.path(record) / "bundle.zip"
            if not record["files"] or central_files.digest(bundle) != record["sha256"] \
                    or central_files.bundle_files(bundle) != record["files"]:
                raise Stop(f"The record in {bundle.parent} does not fit its bundle.zip, so nothing can be compared. "
                           "Restore this directory from a backup. Next: finish")
        public = {}

        def differs(path, sha256):
            if path not in public:
                try:
                    content = self.central.public_file(path)
                    public[path] = None if content is None else hashlib.sha256(content).hexdigest()
                except Unclear as error:
                    public[path] = error
            return isinstance(public[path], str) and public[path] != sha256

        # An earlier bundle can have been published in the Central Portal.
        fitting = [record for record in reversed(records)
                   if not any([differs(path, sha256) for path, sha256 in record["files"].items()])]
        if not fitting:
            record = self.current()
            raise Stop("These public files are not the recorded ones. Do not repair this version, use a new one:\n"
                       + "\n".join(path for path, sha256 in record["files"].items() if differs(path, sha256)))
        # Two bundles can share files, so the one that is completely public comes first, and then the newest.
        record = next((record for record in fitting if all(isinstance(public[path], str) for path in record["files"])),
                      fitting[0])
        missing = [path for path in record["files"] if public[path] is None]
        unreadable = [str(public[path]) for path in record["files"] if isinstance(public[path], Unclear)]
        if missing or unreadable:
            raise Stop(self.unfinished(record, missing, unreadable))
        self.say(f"All {len(record['files'])} public files of {self.version} match the recorded bundle of attempt "
                 f"{record['attempt']}")

    def unfinished(self, record, missing, unreadable):
        """What the maintainer does while not every file is public."""
        listed = ""
        if missing:
            listed += "These files are not public:\n" + "\n".join(missing) + "\n"
        if unreadable:
            listed += "These files could not be read, which does not mean that they are missing:\n"
            listed += "\n".join(unreadable) + "\n"
        interrupted = record["uploadStarted"] and not record["deployment"]
        if not missing and not interrupted:
            return f"{listed}Run finish again later. If this does not change, look whether {PUBLIC} opens in a browser"
        if record["publishRequested"]:
            advice = self.requested(record) + "."
        elif interrupted:
            advice = self.interrupted_upload(record) + "."
            if not missing:
                return listed + advice
        else:
            advice = ("This command has not requested publication. If the version was not published in the Central "
                      "Portal either, the next step is upload. It sends a new bundle, or shows the state of one "
                      "that was sent, and then names the next step.")
        return (f"{listed}{advice} If upload or the Central Portal says that Central is publishing it, do nothing else "
                "and run finish again later. If a published version still misses files after a day, use a new version")


def export_reviewed(source, directory):
    """Write the files of SOURCE's commit to DIRECTORY and return its ID. It must be on the public main branch."""
    def git(path, *arguments, **options):
        command = ["git", "-C", str(path), "-c", f"core.attributesFile={os.devnull}", *arguments]
        return subprocess.run(command, env=GIT, check=True, stdout=subprocess.PIPE, **options).stdout

    if git(source, "status", "--porcelain"):
        raise Stop("The source tree has changes. Use a clean checkout of the release commit")
    commit = git(source, "rev-parse", "HEAD", text=True).strip()
    # A new repository, because settings of the checkout could change what its commits seem to hold.
    with tempfile.TemporaryDirectory() as repository:
        git(repository, "init", "--quiet", "--bare", "--template=")
        git(repository, "fetch", "--quiet", SOURCE, "refs/heads/main:refs/heads/main")
        # Only what main itself once was, and no commit from inside a merged branch.
        if commit not in git(repository, "rev-list", "--first-parent", "refs/heads/main", text=True).split():
            raise Stop(f"{commit} was never the state of main. Only a reviewed commit can be published")
        archive = git(repository, "archive", commit)
    directory.mkdir()
    subprocess.run(["tar", "-x", "-C", str(directory)], input=archive, check=True)
    return commit


def build_bundle(source, version, key, gradle, workspace):
    """Build the reviewed commit, not the working directory, and pack it."""
    if not re.fullmatch(r"[0-9A-F]{40}", key):
        raise Stop("Pass the key's full fingerprint: 40 characters, without spaces")
    listing = subprocess.run(["gpg", "--batch", "--with-colons", "--list-secret-keys", key], stdout=subprocess.PIPE,
                             stderr=subprocess.DEVNULL, text=True)
    if listing.returncode:
        raise Stop(f"GnuPG has no private key {key}")
    # GnuPG also finds a key by its subkey. The primary key comes first.
    if [line.split(":")[9] for line in listing.stdout.splitlines() if line.startswith("fpr:")][:1] != [key]:
        raise Stop(f"{key} is a subkey, and Central cannot verify it. Pass the primary key's fingerprint")
    exported, verified = workspace / "source", workspace / "verified"
    commit = export_reviewed(source, exported)
    subprocess.run([sys.executable, str(exported / "verify_packaging.py"), "--check-contracts", "--version", version,
                    "--gradle", gradle, "--output", str(verified)], check=True)
    central_files.create_bundle(verified / "maven", version, key, workspace)
    for directory in (exported, verified, workspace / "repository"):
        shutil.rmtree(directory)
    return commit


def ask(question):
    """The maintainer's answer. A pipe or a file cannot confirm anything."""
    if not sys.stdin.isatty():
        raise Stop("This step needs an answer from you. Run it in a terminal")
    try:
        return input(question)
    except EOFError:
        raise Stop("Not confirmed. Nothing was sent") from None


def main():
    # The account's own directory, because HOME can differ between two shells and would allow two records.
    home = Path(pwd.getpwuid(os.getuid()).pw_dir) / ".cobra-ui"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--token", type=Path, default=home / "central-token",
                        help="A file with the token's username and password on two lines, readable only by you")
    commands = parser.add_subparsers(dest="command", required=True)
    prepare = commands.add_parser("prepare", help="Build, sign and record a bundle. Uploads nothing")
    prepare.add_argument("--key", required=True, help="The full fingerprint of the signing key, in GnuPG's keyring")
    prepare.add_argument("--gradle", default=str(Path(__file__).resolve().with_name("gradlew")),
                         help="Another Gradle 9.7.0 executable, in place of this repository's own")
    commands.add_parser("upload", help="Send the recorded bundle to be checked, and wait. Publishes nothing")
    commands.add_parser("publish", help="Publish the checked bundle, after you confirm. This is final")
    commands.add_parser("finish", help="Compare the public files with the recorded bundle")
    args = parser.parse_args()
    central = Central(lambda: read_token(args.token))
    hide = central.hide
    try:
        release = Release(args.version, home / "central", central, ask,
                          say=lambda text: print(hide(text), flush=True))
        with release.lock():
            if args.command == "prepare":
                release.prepare(args.key, lambda workspace: build_bundle(
                    Path(__file__).resolve().parent, args.version, args.key, args.gradle, workspace))
            else:
                getattr(release, args.command)()
    except Unclear as error:
        sys.exit(hide(f"{error}\nRun the same command again. It never repeats an upload or a publish request"))
    except (Stop, ValueError) as error:
        sys.exit(hide(str(error)))
    except subprocess.CalledProcessError as error:
        sys.exit(f"{error.cmd[0]} failed with code {error.returncode}. Nothing was recorded")
    except FileNotFoundError as error:
        sys.exit(f"Not found: {error.filename}")
    except (KeyboardInterrupt, OSError) as error:
        reason = str(error) or "Stopped"
        sys.exit(f"{reason}. Run the same command again. It never repeats an upload or a publish request")


if __name__ == "__main__":
    main()
