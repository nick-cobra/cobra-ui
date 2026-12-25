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
import pwd
from pathlib import Path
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
# Git can show another commit or file in place of the real one. Here it must not.
GIT = {**os.environ, "GIT_NO_REPLACE_OBJECTS": "1", "GIT_GRAFT_FILE": os.devnull, "GIT_ATTR_NOSYSTEM": "1"}
# Answers to an upload with which Central documents that it created no deployment.
UPLOAD_REFUSED = (400, 401, 403, 413)

# The answers with which Central documents that it did not start a publication.
PUBLISH_REFUSED = (400, 401, 403, 404)
# A public file that is still missing after a day is missing for good.
DAY = 24 * 60 * 60
STATES = ("PENDING", "VALIDATING", "VALIDATED", "PUBLISHING", "PUBLISHED", "FAILED")
WORKING = ("PENDING", "VALIDATING", "PUBLISHING")

# States that Central does not know, because they are about a request and not about a deployment.
NOT_UPLOADED = "NOT_UPLOADED"
INTERRUPTED = "UPLOAD_INTERRUPTED"
LOST = "UPLOAD_LOST"
UNRESOLVED = "PUBLICATION_UNRESOLVED"
GONE = "GONE"
NEXT_STEP = {
    NOT_UPLOADED: "Nothing is uploaded. Next: upload.",
    INTERRUPTED: "An upload was interrupted before Central returned its deployment ID. Look in the Central Portal for "
                 "a deployment with this attempt's name. If it is there, run: resolve --found ID. "
                 "If it is not, run: resolve --not-found",
    LOST: "An upload was lost and may still appear, so there can be no new attempt. Next: upload, which sends the same "
          "bundle again. If the lost one appears, run: resolve --found ID. If Central does not accept this bundle and "
          "the lost one does not appear, use the next version.",
    "PENDING": "Central has not checked the bundle yet. Ask again later: status.",
    "VALIDATING": "Central is checking the bundle. Ask again later: status.",
    "VALIDATED": "Central accepted the bundle. Next: publish, or drop.",
    "FAILED": "Central refused the bundle. Next: drop. After that, a corrected bundle can be a new attempt.",
    "PUBLISHING": "Central is publishing the version. Ask again later: status.",
    UNRESOLVED: "Publication was requested, and Central does not show the deployment. It may still be published. "
                "Ask again: status. If this does not change, use the next version.",
    "PUBLISHED": "The version is published and final. Next: finish.",
    GONE: "Central has no such deployment. Next: prepare a new attempt.",
}
# With more than one deployment of the same bundle, the first of these that applies is the attempt's state.
ORDER = ("PUBLISHED", "PUBLISHING", UNRESOLVED, "PENDING", "VALIDATING", "FAILED", "VALIDATED")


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


OPENER = urllib.request.build_opener(NoRedirect)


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
            with OPENER.open(urllib.request.Request(url, body, headers, method=method), timeout=600) as answer:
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
        """Each deployment as soon as its page is read. What does not fit hides nothing: it is reported at the end."""
        page, unfit = 0, False
        while True:
            answer = self.json("GET", "deployments", {"deploymentName": prefix, "page": page, "size": 100})
            pages = answer.get("pageCount")
            if not isinstance(answer.get("deployments"), list) or type(pages) is not int or pages < 0:
                raise Unclear("Central's list of deployments has an unknown form")
            for item in answer["deployments"]:
                # Central returns the deployments whose name contains the prefix.
                if (not isinstance(item, dict) or not all(isinstance(item.get(key), str) and item[key]
                                                          for key in ("deploymentId", "deploymentName"))
                        or prefix not in item["deploymentName"] or item.get("deploymentState") not in STATES):
                    unfit = True
                elif is_attempt_name(item["deploymentName"], prefix):
                    yield item
            page += 1
            if page >= pages:
                break
        if unfit:
            raise Unclear("Central's list has a deployment without an ID, name or state that fits")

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


def is_attempt_name(name, prefix):
    """Whether NAME is the whole name of an attempt: the prefix, its number and the SHA-256 of its bundle."""
    return re.fullmatch(re.escape(prefix) + "[1-9][0-9]*-[0-9a-f]{64}", name) is not None


class Attempt:
    """One recorded bundle and what was asked of Central for it."""

    def __init__(self, directory):
        self.directory = directory
        self.record = json.loads((directory / "record.json").read_text())
        # What Central last said about each live deployment: its state and the whole answer.
        self.seen = {}

    def save(self, **changes):
        record = {**self.record, **changes}
        write_record(self.directory, record)
        self.record = record

    def states(self):
        """The last description, in a form that can be compared with a later one."""
        return {identifier: state for identifier, (state, _) in self.seen.items()}

    def deployment(self, identifier):
        return next((item for item in self.record["deployments"] if item["id"] == identifier), None)

    def live(self):
        """The deployments that Central may still have."""
        return [item for item in self.record["deployments"] if not item["gone"]]

    def mark(self, identifier, **changes):
        deployments = [{**item, **changes} if item["id"] == identifier else item
                       for item in self.record["deployments"]]
        if deployments != self.record["deployments"]:
            self.save(deployments=deployments)

    def add(self, identifier, **changes):
        self.save(deployments=self.record["deployments"] + [
            {"id": identifier, "dropRequested": False, "gone": False}], **changes)

    @property
    def name(self):
        return self.record["name"]

    def bundle(self):
        """The recorded bytes. Anything else is never sent."""
        content = (self.directory / "bundle.zip").read_bytes()
        if hashlib.sha256(content).hexdigest() != self.record["sha256"]:
            raise Stop(f"{self.directory / 'bundle.zip'} is not the recorded bundle. Nothing was sent")
        return content


def write_record(directory, record, name="record.json"):
    """Replace the record so that a crash of the computer leaves either the old or the new one."""
    temporary = directory / f"{name}.new"
    with temporary.open("w") as file:
        json.dump(record, file, indent=2)
        file.write("\n")
        file.flush()
        os.fsync(file.fileno())
    os.replace(temporary, directory / name)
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
        # What Central last said: its list, and the state and description of each deployment it still has.
        self.list = {}
        self.found = {}
        # An answer from Central can hold anything, so nothing is shown without this.
        self.say = lambda text: say(central.hide_in(text))
        self.confirm = lambda question: confirm(central.hide_in(question))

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

    def ask(self):
        """Ask Central everything about the version once. Every command decides by these answers alone."""
        self.list, self.found, error = {}, {}, None
        if self.published_since() is not None:
            return
        # The list can lag, so every deployment that was ever recorded is asked about too.
        names = {item["id"]: attempt.name for attempt in self.attempts() for item in attempt.record["deployments"]}
        try:
            self.read_list(names)
        except (Refused, Unclear) as problem:
            # What was listed until then still counts.
            error = problem
        for identifier in sorted({*self.list, *names, *self.publishing()}):
            try:
                state, answer = self.look_up(identifier, names.get(identifier))
            except (Refused, Unclear) as problem:
                error = problem
                continue
            if state != GONE:
                self.found[identifier] = (state, answer)
        for module in central_files.modules():
            try:
                if self.central.is_published(module, self.version):
                    self.save_publication()
                    break
            except (Refused, Unclear) as problem:
                error = problem
        # That the version is public counts, whatever else was not answered.
        if error and self.published_since() is None:
            raise error

    def describe(self, attempt):
        """Ask Central, and return the attempt's state."""
        self.ask()
        attempt.seen = {}
        if self.published_since() is not None:
            return "PUBLISHED"
        record = attempt.record
        for item in record["deployments"]:
            attempt.mark(item["id"], gone=item["id"] not in self.found)
            if item["id"] in self.found:
                attempt.seen[item["id"]] = self.found[item["id"]]
        states = [state for state, _ in attempt.seen.values()]
        if record["uploadRequested"] and not {"PUBLISHING", UNRESOLVED}.intersection(states):
            # Resolved first, because there may be one more deployment.
            return INTERRUPTED
        for state in ORDER:
            if state in states:
                return state
        if record["lostUploads"]:
            return LOST
        return GONE if record["deployments"] else NOT_UPLOADED

    def look(self, attempt=None, also_public=False):
        """The attempt and its state, for a command that is only allowed while the version is not public."""
        try:
            attempt = attempt or self.current()
        except Stop:
            # Without an attempt too, finish is the next step for a version that is public.
            self.ask()
            self.stop_if_published()
            raise
        state = self.describe(attempt)
        if not also_public:
            self.stop_if_published()
        return attempt, state

    def look_up(self, identifier, name=None):
        """What Central says about one deployment. Its list and its description can differ for a moment."""
        listed = self.list.get(identifier)
        answer = self.central.status(identifier)
        if answer is None:
            if listed:
                raise Unclear(f"Central lists deployment {identifier}, but does not describe it. Ask again later")
            return UNRESOLVED if identifier in self.publishing() else GONE, None
        its_name = str(answer.get("deploymentName"))
        fits = its_name == name if name else is_attempt_name(its_name, self.prefix)
        if (answer.get("deploymentId") != identifier or not fits
                or answer.get("deploymentState") not in STATES):
            raise Unclear(f"Central's description of deployment {identifier} does not fit this attempt")
        # The one that allows less counts.
        state = min((item["deploymentState"] for item in (answer, listed) if item), key=ORDER.index)
        if state == "FAILED" and not (answer["deploymentState"] == state and answer.get("errors")):
            raise Unclear(f"Central says that deployment {identifier} is FAILED, but does not show its errors yet. "
                          "Ask again later")
        self.note(identifier, state)
        return state, answer

    def note(self, identifier, state):
        """Save at once what a state says about publication, whoever started it and whichever copy it is."""
        if state == "PUBLISHED":
            self.save_publication()
        elif state == "PUBLISHING":
            self.save_publishing(identifier, True)
        elif state == "FAILED":
            # Whatever was requested before has ended without a publication.
            self.save_publishing(identifier, False)

    def next_step(self, attempt, state):
        items = [attempt.deployment(identifier) for identifier in attempt.seen]
        asked = [item["id"] for item in items if item["id"] in self.publishing()]
        if state in ("VALIDATED", "FAILED") and asked:
            return ("Publication was requested, and Central has not started it. Ask again: status. "
                    f"If this does not change, publish deployment {asked[0]} in the Central Portal")
        if state in ("VALIDATED", "FAILED") and any(item["dropRequested"] for item in items):
            return ("A drop was requested and Central has not confirmed it. Ask again: status. "
                    "If this does not change, drop this deployment in the Central Portal")
        if state in ("VALIDATED", "FAILED") and len(items) > 1:
            return "Central has more than one deployment of this bundle. Next: drop, until one is left"
        if state == "FAILED" and attempt.record["lostUploads"]:
            return f"Central refused the bundle. Next: drop. {NEXT_STEP[LOST]}"
        return NEXT_STEP[state]

    def published_since(self):
        """When the version was first seen on Maven Central, or None. This is about the version, not an attempt."""
        path = self.directory / "published.json"
        return json.loads(path.read_text())["seen"] if path.exists() else None

    def publishing(self):
        """The IDs of the deployments that may become public: asked for or seen, and not failed since."""
        path = self.directory / "publishing.json"
        return json.loads(path.read_text()) if path.exists() else []

    def save_publishing(self, identifier, possible):
        before = self.publishing()
        after = [item for item in before if item != identifier] + [identifier] * possible
        if set(after) != set(before):
            write_record(self.directory, after, "publishing.json")

    def save_publication(self):
        if self.published_since() is None:
            write_record(self.directory, {"seen": time.time()}, "published.json")

    def stop_if_published(self):
        if self.published_since() is not None:
            raise Stop(f"{self.version} is already on Maven Central. Next: finish")

    def read_list(self, names):
        """Read Central's own list. It also shows an upload whose ID was never recorded."""
        renamed = None
        for item in self.central.deployments(self.prefix):
            identifier = item["deploymentId"]
            if item["deploymentName"] != names.get(identifier, item["deploymentName"]):
                # Reported at the end, because the entries after it count too.
                renamed = identifier
                continue
            if item["deploymentState"] != "FAILED":
                self.note(identifier, item["deploymentState"])
            # The pages can change while they are read. Of two entries, the one that allows less counts.
            self.list[identifier] = min(self.list.get(identifier, item), item,
                                        key=lambda entry: ORDER.index(entry["deploymentState"]))
        if renamed:
            raise Unclear(f"Central's list has another name for deployment {renamed}")

    def stop_at_other_deployments(self, attempt=None):
        """Stop when Central has a deployment of the version that is not one of ATTEMPT's."""
        # One that may still be published comes first.
        others = [(identifier not in self.publishing(), ORDER.index(state), state, identifier)
                  for identifier, (state, _) in self.found.items()
                  if not (attempt and attempt.deployment(identifier))]
        for settled, _, state, identifier in sorted(others):
            if not settled:
                raise Stop(f"Deployment {identifier} of this version is {state} and may still be published. "
                           "Nothing was sent. Ask again: status. If this does not change, look at it in the "
                           "Central Portal, or use the next version")
            raise Stop(f"Central has another deployment of this version: ID {identifier}, {state}. "
                       "If an upload of this attempt was interrupted or lost, run: resolve --found ID. "
                       "Otherwise drop it in the Central Portal")

    def make_room_for_key(self, attempt, state):
        """A new signing key replaces the attempt: wait for Central's check, then drop what it has."""
        while True:
            if state in ("PENDING", "VALIDATING"):
                self.say(f"{state}: waiting, because the earlier attempt has another key")
                time.sleep(15)
            elif state in ("VALIDATED", "FAILED"):
                self.say("The earlier attempt has another key and must be dropped first")
                self.drop(attempt)
            elif state in ("PUBLISHING", "PUBLISHED"):
                raise Stop(f"{state}: the earlier attempt keeps its key. Use the new key from the next version")
            else:
                return state
            state = self.describe(attempt)

    def prepare(self, commit, key, build):
        attempts = self.attempts()
        earlier = attempts[-1] if attempts and not attempts[-1].record["retired"] else None
        if not earlier:
            self.ask()
            self.stop_if_published()
        else:
            _, state = self.look(earlier)
            if key != earlier.record["key"]:
                state = self.make_room_for_key(earlier, state)
            self.stop_at_other_deployments(earlier)
            if state not in (NOT_UPLOADED, GONE):
                raise Stop(f"Attempt {earlier.record['attempt']} is not retired ({state}). "
                           f"{self.next_step(earlier, state)}")
        self.stop_at_other_deployments()
        if earlier:
            earlier.save(retired=True)
        number = len(attempts) + 1
        # Until the rename below, an interrupted build is no attempt.
        workspace = self.directory / "preparing"
        shutil.rmtree(workspace, ignore_errors=True)
        workspace.mkdir()
        files = build(workspace)
        # The build takes many minutes.
        self.ask()
        self.stop_if_published()
        self.stop_at_other_deployments()
        sha256 = central_files.digest(workspace / "bundle.zip")
        write_record(workspace, {
            "version": self.version, "attempt": number, "name": f"{self.prefix}{number}-{sha256}",
            "commit": commit, "key": key, "sha256": sha256, "files": files,
            "uploadRequested": False, "lostUploads": 0, "deployments": [],
            "retired": False, "finished": False,
        })
        sync(workspace / "bundle.zip")
        os.rename(workspace, self.directory / f"attempt-{number}")
        sync(self.directory)
        self.say(f"Attempt {number} of {self.version} is recorded, and nothing is uploaded.\n"
                 f"Commit {commit}\nBundle SHA-256 {sha256}\nNext: upload")

    def upload(self):
        attempt, state = self.look()
        self.stop_at_other_deployments(attempt)
        if state not in (NOT_UPLOADED, LOST):
            raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
        bundle = attempt.bundle()
        # An interrupted prepare may not have saved the attempt's directory itself.
        sync(self.directory)
        attempt.save(uploadRequested=True)
        try:
            identifier = self.central.upload(attempt.name, bundle)
        except Refused as error:
            if error.status not in UPLOAD_REFUSED:
                raise
            attempt.save(uploadRequested=False)
            raise Stop(f"Central refused the upload and made no deployment. {error}") from None
        if not re.fullmatch(r"[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", identifier):
            raise Unclear("Central's answer to the upload is not a deployment ID")
        attempt.add(identifier, uploadRequested=False)
        self.say(f"Uploaded as deployment {identifier}. It is only checked, not published. Next: status")

    def resolve(self, found=None):
        # The ID of an upload is saved even when the version is public by now.
        attempt, _ = self.look(also_public=found is not None)
        interrupted, lost = attempt.record["uploadRequested"], attempt.record["lostUploads"]
        if not interrupted and not (found and lost):
            raise Stop("No upload was interrupted. Next: status")
        if found:
            if attempt.deployment(found):
                raise Stop(f"Deployment {found} is already recorded. Next: status")
            _, answer = self.look_up(found, attempt.name)
            if not answer:
                raise Stop(f"Central has no deployment {found}")
            # The ID accounts for one upload. Any other lost one may still appear.
            attempt.add(found, uploadRequested=False, lostUploads=lost if interrupted else lost - 1)
        else:
            self.stop_at_other_deployments(attempt)
            attempt.save(uploadRequested=False, lostUploads=lost + 1)
        self.status()

    def status(self):
        attempts = self.attempts()
        attempt = attempts[-1] if attempts and not attempts[-1].record["retired"] else None
        state = self.describe(attempt) if attempt else self.ask()
        if self.published_since() is not None:
            self.say(f"{self.version}: PUBLISHED\n{NEXT_STEP['PUBLISHED']}")
            return "PUBLISHED"
        if attempt:
            self.say(f"Attempt {attempt.record['attempt']} of {self.version}: {state}\nName {attempt.name}")
            self.show_deployments(attempt)
        self.stop_at_other_deployments(attempt)
        attempt = attempt or self.current()
        self.say(self.next_step(attempt, state))
        return state

    def show_deployments(self, attempt):
        for identifier, (state, answer) in attempt.seen.items():
            self.say(f"Deployment {identifier}: {state}")
            if state == "FAILED":
                self.say(json.dumps(answer.get("errors"), indent=2))

    def wait(self, seconds=15):
        """Show the status until nothing that Central is doing, or was asked to do, is outstanding."""
        unchanged = 0
        while True:
            state = problem = None
            try:
                state = self.status()
            except (Stop, Unclear) as error:
                problem = error
            asked = self.publishing() or any(
                item["dropRequested"] for attempt in self.attempts() for item in attempt.live())
            if state == "PUBLISHED":
                return
            if problem and not asked:
                raise problem
            if problem:
                self.say(str(problem))
            if not asked and state not in WORKING:
                return
            if any(state in WORKING for state, _ in self.found.values()) and not isinstance(problem, Unclear):
                unchanged = 0
            else:
                # Central needs a moment to start what it was asked. A request that never arrived does not start.
                unchanged += 1
                if unchanged > 20 and problem:
                    raise problem
                if unchanged > 20:
                    return
            time.sleep(seconds)

    def publishable(self):
        """The attempt and its only deployment, when nothing speaks against publishing it."""
        attempt, state = self.look()
        self.stop_at_other_deployments(attempt)
        items = attempt.live()
        # A request is never repeated, because the first one may still be on its way.
        if state != "VALIDATED" or len(attempt.seen) > 1 or items[0]["dropRequested"] or self.publishing():
            raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
        return attempt, items[0]

    def publish(self):
        attempt, _ = self.publishable()
        self.say(f"Commit {attempt.record['commit']}\nBundle SHA-256 {attempt.record['sha256']}\n"
                 "A published version can never be changed or removed.")
        if self.confirm(f"Type {self.version} to publish it: ").strip() != self.version:
            raise Stop("Not confirmed. Nothing was sent")
        # The maintainer may have taken a long time to answer.
        attempt, item = self.publishable()
        self.save_publishing(item["id"], True)
        try:
            self.central.request("POST", f"deployment/{item['id']}", expect=204)
        except Refused as error:
            if error.status not in PUBLISH_REFUSED:
                raise
            self.save_publishing(item["id"], False)
            raise Stop(f"Central refused to publish. {error}") from None
        self.say("Central is publishing the version. Next: status, and finish once it is PUBLISHED")

    def drop(self, attempt=None):
        """Drop one deployment. The attempt is retired once nothing of it can appear any more."""
        attempt, state = self.look(attempt)
        self.show_deployments(attempt)
        self.stop_at_other_deployments(attempt)
        if state in ("VALIDATED", "FAILED"):
            # Nothing is dropped beside a possible publication.
            if self.publishing() or any(item["dropRequested"] for item in attempt.live()):
                raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
            # A refused copy first, then the newest.
            identifier = max(reversed(attempt.seen), key=lambda item: attempt.seen[item][0] == "FAILED")
            before = attempt.states()
            if attempt.record["lostUploads"]:
                self.say(NEXT_STEP[LOST])
            number = f"attempt {attempt.record['attempt']}"
            if self.confirm(f"Type '{number}' to drop deployment {identifier}: ").strip() != number:
                raise Stop("Not confirmed. Nothing was sent")
            self.look(attempt)
            self.stop_at_other_deployments(attempt)
            if attempt.states() != before:
                raise Stop("Central's answer changed in the meantime. Nothing was sent. Next: status")
            attempt.mark(identifier, dropRequested=True)
            try:
                self.central.request("DELETE", f"deployment/{identifier}", expect=204)
            except Refused as error:
                if error.status not in PUBLISH_REFUSED:
                    raise
                attempt.mark(identifier, dropRequested=False)
                raise Stop(f"Central refused to drop. {error}") from None
            _, state = self.look(attempt)
            if identifier in self.found:
                raise Stop(f"Central has not confirmed the drop yet. {self.next_step(attempt, state)}")
        elif state != GONE:
            raise Stop(f"{state}: nothing was sent. {self.next_step(attempt, state)}")
        if state == GONE:
            self.stop_at_other_deployments()
            attempt.save(retired=True)
        self.say("Central confirmed that the deployment is gone.\n"
                 + ("The attempt is retired. Next: prepare a new attempt" if state == GONE
                    else self.next_step(attempt, state)))

    def finish(self):
        attempts = self.attempts()
        if not attempts:
            raise Stop("There is no recorded bundle to compare with")
        if self.published_since() is None:
            state = self.describe(attempts[-1])
            if state != "PUBLISHED":
                self.stop_at_other_deployments(attempts[-1])
                raise Stop(f"{self.version} is not published. {self.next_step(attempts[-1], state)}")
        public = {}
        for path in sorted({path for attempt in attempts for path in attempt.record["files"]}):
            content = self.central.public_file(path)
            public[path] = None if content is None else hashlib.sha256(content).hexdigest()
        # Usually the newest. Central could also have published an earlier bundle late.
        differences = [[path for path, sha256 in attempt.record["files"].items() if public[path] not in (None, sha256)]
                       for attempt in attempts]
        absences = [[path for path in attempt.record["files"] if public[path] is None] for attempt in attempts]
        different, missing, attempt = min(zip(reversed(differences), reversed(absences), reversed(attempts)),
                                          key=lambda found: (len(found[0]), len(found[1])))
        if different:
            raise Stop("These public files are not the recorded ones. Do not repair this version, use a new one:\n"
                       + "\n".join(different))
        if missing and time.time() - self.published_since() > DAY:
            raise Stop("These files are still missing a day after publication. The version is incomplete and cannot be "
                       "repaired, use a new one:\n" + "\n".join(missing))
        if missing:
            raise Stop("These files are not public yet. Run finish again later:\n" + "\n".join(missing))
        attempt.save(finished=True)
        self.say(f"All {len(attempt.record['files'])} public files of {self.version} match the recorded bundle")


def reviewed_commit(source):
    """HEAD, when the tree is clean and the commit is on the public main branch."""
    def git(*arguments):
        return subprocess.check_output(["git", "-C", str(source), *arguments], text=True, env=GIT).strip()

    if git("status", "--porcelain"):
        raise Stop("The source tree has changes. Use a clean checkout of the release commit")
    # By its ID, because another git command could replace FETCH_HEAD in the meantime.
    main_commit = git("ls-remote", SOURCE, "refs/heads/main").split()[0]
    git("fetch", "--quiet", SOURCE, main_commit)
    commit = git("rev-parse", "HEAD")
    if subprocess.run(["git", "-C", str(source), "merge-base", "--is-ancestor", commit, main_commit],
                      env=GIT).returncode:
        raise Stop(f"{commit} is not on main. Only a reviewed commit can be published")
    return commit


def export(commit, directory):
    """The files of the public COMMIT. A new repository has none of the settings that could change them."""
    directory.mkdir()
    with tempfile.TemporaryDirectory() as repository:
        def git(*arguments, **options):
            return subprocess.run(["git", "-C", repository, "-c", f"core.attributesFile={os.devnull}", *arguments],
                                  env=GIT, check=True, **options)

        git("init", "--quiet", "--bare", "--template=")
        git("fetch", "--quiet", "--depth=1", SOURCE, commit)
        archive = git("archive", commit, stdout=subprocess.PIPE)
    subprocess.run(["tar", "-x", "-C", str(directory)], input=archive.stdout, check=True)


def build_bundle(commit, version, key, gradle, workspace):
    """Build COMMIT, not the working directory, and pack it."""
    exported = workspace / "source"
    export(commit, exported)
    verified = workspace / "verified"
    subprocess.run([sys.executable, str(exported / "verify_packaging.py"), "--check-contracts", "--version", version,
                    "--gradle", gradle, "--output", str(verified)], check=True)
    files = central_files.create_bundle(verified / "maven", version, key, workspace)
    for directory in (exported, verified, workspace / "repository"):
        shutil.rmtree(directory)
    return files


def main():
    # The account's own directory, because HOME can differ between two shells and would allow two records.
    home = Path(pwd.getpwuid(os.getuid()).pw_dir) / ".cobra-ui"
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
    hide = str
    try:
        central = Central(read_token(args.token))
        hide = central.hide
        release = Release(args.version, home / "central", central)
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
                    commit, args.version, args.key, args.gradle, workspace))
            elif args.command == "status" and args.wait:
                release.wait()
            elif args.command == "resolve":
                release.resolve(args.found)
            else:
                getattr(release, args.command)()
    except (Refused, Unclear) as error:
        sys.exit(hide(f"{error}\nNext: status"))
    except (Stop, ValueError) as error:
        sys.exit(hide(str(error)))
    except subprocess.CalledProcessError as error:
        sys.exit(f"{error.cmd[0]} failed with code {error.returncode}. No new attempt was recorded")
    except FileNotFoundError as error:
        sys.exit(f"Not found: {error.filename}")


if __name__ == "__main__":
    main()
