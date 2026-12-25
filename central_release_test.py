"""Drive the publishing command against a fake Maven Central that counts what it receives."""
import email
import contextlib
import hashlib
import http.client
import http.server
import json
import os
from pathlib import Path
import re
import socket
import socketserver
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from unittest import mock
import urllib.parse
import zipfile

import central_files
import central_release
from central_release import Attempt, Central, Refused, Release, Stop, Unclear

VERSION = "0.3.0"
KEY, NEW_KEY = "A" * 40, "B" * 40
COMMIT = "c" * 40
TOKEN = "user:secret-password"
WRITES = ("upload", "publish", "drop")


def deployment_id(number):
    return f"00000000-0000-4000-8000-{number:012d}"


def bundle_in(body):
    """The file in a multipart body with one part."""
    return body.split(b"\r\n\r\n", 1)[1].rsplit(b"\r\n--", 1)[0]


def attempt_number(name):
    match = re.search(r"attempt-(\d+)-", name)
    return int(match.group(1)) if match else None


class FakeCentral(socketserver.ThreadingMixIn, socketserver.UnixStreamServer):
    """Listens on a file. The tests make thousands of connections, which could use up the computer's network ports."""

    daemon_threads = True
    request_queue_size = 128

    def __init__(self, path):
        super().__init__(str(path), Handler)
        self.deployments = {}
        self.names = set()
        self.requests = []
        self.public = {}
        self.published = False
        self.answers = {}
        self.first_state = "PENDING"
        self.refuse_attempts = ()
        self.after_publish = "PUBLISHED"
        self.drops_work = True
        self.problems = []
        self.delayed = []
        self.redirected = []

    def handle_error(self, *arguments):
        # The command does not read the rest of an answer that it refuses.
        if not isinstance(sys.exc_info()[1], BrokenPipeError):
            super().handle_error(*arguments)

    def writes(self):
        return [request for request in self.requests if request in WRITES]

    def add(self, name, content, state=None):
        number = len(self.names) + 1
        self.names.add(number)
        identifier = deployment_id(number)
        self.deployments[identifier] = {"name": name, "state": state or self.first_state, "content": content}
        return identifier

    def check(self):
        """At most one attempt of the version may be able to reach Maven Central."""
        live = {item["name"] for item in self.deployments.values() if item["state"] != "FAILED"}
        if len(live) > 1:
            self.problems.append(f"two publishable attempts: {live}")
        for item in self.deployments.values():
            if not item["name"].endswith("-" + hashlib.sha256(item["content"]).hexdigest()):
                self.problems.append(f"{item['name']} has other bytes than its recorded bundle")

    def check_upload(self, name, content):
        """Every received upload must be the one that the attempt's record announced."""
        record = json.loads((self.records / f"attempt-{attempt_number(name)}" / "record.json").read_text())
        if (name, hashlib.sha256(content).hexdigest(), True) != (
                record["name"], record["sha256"], record["uploadRequested"]):
            self.problems.append(f"{name}: the upload does not fit the attempt's record")

    def late_upload(self):
        """The delayed upload reaches Central after all."""
        ((_, query, body, _),) = self.delayed
        identifier = self.add(query["name"], bundle_in(body))
        self.check()
        return identifier

    def advance(self, item):
        if item["state"] == "PENDING":
            item["state"] = "VALIDATING"
        elif item["state"] == "VALIDATING":
            item["state"] = "FAILED" if attempt_number(item["name"]) in self.refuse_attempts else "VALIDATED"
        elif item["state"] == "PUBLISHING":
            item["state"] = self.after_publish
            if item["state"] == "PUBLISHED":
                self.publish_files(item["content"])

    def publish_files(self, content):
        self.published = True
        with tempfile.TemporaryFile() as file:
            file.write(content)
            with zipfile.ZipFile(file) as archive:
                self.public = {name: archive.read(name) for name in archive.namelist()}


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def answer(self, status, body=b"", headers=()):
        self.send_response(status)
        for header in headers:
            self.send_header(*header)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def json(self, data):
        self.answer(200, json.dumps(data).encode())

    def handle_request(self):
        fake = self.server
        url = urllib.parse.urlsplit(self.path)
        query = dict(urllib.parse.parse_qsl(url.query))
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        part = url.path.split("/")
        if part[1] == "maven2":
            if self.headers.get("Authorization"):
                fake.problems.append("the token was sent to the public repository")
            content = fake.public.get("/".join(part[2:]))
            return self.answer(404) if content is None else self.answer(200, content)
        if part[1] == "elsewhere":
            fake.redirected.append(self.headers.get("Authorization"))
            return self.json({})
        kind = {"POST deployment": "publish", "DELETE deployment": "drop"}.get(f"{self.command} {part[2]}", part[2])
        fake.requests.append(kind)
        verb = {"upload": "POST", "status": "POST", "publish": "POST", "drop": "DELETE",
                "deployments": "GET", "published": "GET"}.get(kind)
        if self.command != verb:
            fake.problems.append(f"{self.command} for {kind}")
            return self.answer(405)
        if self.headers.get("Authorization") != fake_authorization():
            return self.answer(401, b"Authentication required")
        if kind == "upload":
            fake.check_upload(query["name"], bundle_in(body))
        planned = fake.answers.pop(kind, None)
        if planned == "malformed":
            self.wfile.write(f"{TOKEN}\r\n\r\n".encode())
            return self.close()
        if planned == "delayed":
            fake.delayed.append((kind, query, body, part))
        if planned in ("lost before", "delayed"):
            return self.close()
        if isinstance(planned, int):
            headers = [("Location", "/elsewhere")] if 300 <= planned < 400 else []
            if planned == 201:
                return self.answer(201, b"OK")
            if planned == 200:
                return self.answer(200, deployment_id(7).encode())
            # An answer that repeats the request's own token, which the command must not show.
            return self.answer(planned, f"planned {TOKEN} {self.headers['Authorization']}".encode(), headers)
        reply = self.process(fake, kind, query, body, part)
        fake.check()
        return self.close() if planned == "lost after" else self.answer(*reply)

    def close(self):
        self.close_connection = True
        self.connection.close()
        self.rfile = self.wfile = open(os.devnull, "r+b")

    def process(self, fake, kind, query, body, part):
        if kind == "upload":
            message = email.message_from_bytes(
                b"Content-Type: " + self.headers["Content-Type"].encode() + b"\r\n\r\n" + body)
            (item,) = message.get_payload()
            if (query["publishingType"] != "USER_MANAGED"
                    or item.get_param("name", header="Content-Disposition") != "bundle"):
                fake.problems.append("wrong upload")
            return 201, fake.add(query["name"], item.get_payload(decode=True)).encode()
        if kind == "status":
            item = fake.deployments.get(query["id"])
            if not item:
                return 404, b"Deployment with provided id not found"
            answer = {"deploymentId": query["id"], "deploymentName": item["name"], "deploymentState": item["state"],
                      "purls": [], "errors": {"pkg": ["Sources must be provided"]} if item["state"] == "FAILED" else {}}
            fake.advance(item)
            return 200, json.dumps(answer).encode()
        if kind == "deployments":
            found = [{"deploymentId": identifier, "deploymentName": item["name"], "deploymentState": item["state"]}
                     for identifier, item in fake.deployments.items() if query["deploymentName"] in item["name"]]
            page = int(query["page"])
            # One entry on each page, so that the command has to read every page.
            return 200, json.dumps({"deployments": found[page:page + 1], "pageCount": len(found)}).encode()
        if kind == "published":
            return 200, json.dumps({"published": fake.published}).encode()
        item = fake.deployments.get(part[3])
        if not item:
            return 404, b"Deployment not found"
        if kind == "publish":
            if item["state"] != "VALIDATED":
                return 400, b"Bad request"
            item["state"] = "PUBLISHING"
        elif item["state"] not in ("VALIDATED", "FAILED"):
            return 400, b"Bad request"
        elif fake.drops_work:
            del fake.deployments[part[3]]
        return 204, b""

    do_GET = do_POST = do_DELETE = handle_request


def fake_authorization():
    return Central(TOKEN).authorization


class Crash(BaseException):
    """The command's process ends here."""


def connect(connection):
    """Takes the place of a network connection: the port in the address is the number of a fake server's file."""
    connection.sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    connection.sock.settimeout(60)
    connection.sock.connect(str(ReleaseTestCase.servers / str(connection.port)))


class ReleaseTestCase(unittest.TestCase):
    servers = None

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        # The path of such a file must be short.
        servers = tempfile.TemporaryDirectory(dir="/tmp")
        self.addCleanup(servers.cleanup)
        ReleaseTestCase.servers = Path(servers.name)
        self.port = 0
        network = mock.patch.object(http.client.HTTPConnection, "connect", connect)
        network.start()
        self.addCleanup(network.stop)
        self.start()

    def start(self):
        """A fresh fake Central and an empty record."""
        self.port += 1
        self.fake = FakeCentral(self.servers / str(self.port))
        thread = threading.Thread(target=self.fake.serve_forever, kwargs={"poll_interval": 0.01})
        thread.start()
        self.addCleanup(self.assertEqual, self.fake.problems, [])
        self.addCleanup(self.fake.server_close)
        self.addCleanup(self.fake.shutdown)
        self.state = Path(tempfile.mkdtemp(dir=self.root))
        self.fake.records = self.state / VERSION
        self.said = []
        self.answers = []
        self.builds = 0

    def tearDown(self):
        self.assertNotIn("secret", "\n".join(self.said))

    def release(self, token=TOKEN):
        address = f"http://127.0.0.1:{self.port}"
        central = Central(token, f"{address}/api", f"{address}/maven2")
        return Release(VERSION, self.state, central, lambda _: self.answers.pop(0), self.said.append)

    def build(self, workspace):
        """Every build makes other bytes, as a real signature does."""
        self.builds += 1
        with zipfile.ZipFile(workspace / "bundle.zip", "w") as archive:
            for module in central_files.modules():
                archive.writestr(f"{central_files.GROUP_PATH}/{module}/{VERSION}/{module}-{VERSION}.pom",
                                 f"{module} build {self.builds}")
        return central_files.bundle_files(workspace / "bundle.zip")

    def prepare(self, key=KEY):
        self.release().directory.mkdir(exist_ok=True)
        self.release().prepare(COMMIT, key, self.build)

    def uploaded(self, state):
        """An attempt whose deployment is in STATE."""
        self.prepare()
        self.fake.first_state = state
        self.release().upload()
        self.fake.requests.clear()

    def record(self, number=1):
        return json.loads((self.state / VERSION / f"attempt-{number}" / "record.json").read_text())

    def set_state(self, state):
        (item,) = self.fake.deployments.values()
        item["state"] = state

    def assert_stops(self, action, pattern):
        """The action stops and asks Central to change nothing."""
        self.fake.requests.clear()
        with self.assertRaisesRegex(Stop, pattern) as caught:
            action()
        self.assertNotIn("secret", str(caught.exception))
        self.assertEqual(self.fake.writes(), [])


class StateTableTest(ReleaseTestCase):
    """One test for each row of the table in docs/releasing.md."""

    def test_nothing_uploaded(self):
        self.prepare()
        record = self.record()
        self.assertEqual((record["commit"], record["key"], record["deployments"]), (COMMIT, KEY, []))
        self.assertEqual(record["name"], f"cobra-ui-{VERSION}-attempt-1-{record['sha256']}")
        self.assertEqual(len(record["files"]), len(central_files.modules()))
        self.assertEqual(self.fake.writes(), [])
        self.release().upload()
        self.assertEqual(self.fake.writes(), ["upload"])
        self.assertEqual(self.record()["deployments"][0]["id"], deployment_id(1))

    def test_interrupted_upload_that_reached_central(self):
        self.prepare()
        self.fake.answers["upload"] = "lost after"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.assert_stops(self.release().upload, "resolve --found ID")
        self.assert_stops(self.prepare, "resolve --found ID")
        # Central's list shows it, so the answer "not found" is refused.
        self.assert_stops(self.release().resolve, "ID " + deployment_id(1))
        self.assertEqual((self.record()["uploadRequested"], self.record()["lostUploads"]), (True, 0))
        self.release().resolve(found=deployment_id(1))
        self.assertEqual(self.record()["deployments"][0]["id"], deployment_id(1))
        self.assertEqual(self.fake.writes(), [])

    def test_interrupted_upload_that_did_not_reach_central(self):
        self.prepare()
        sha256 = self.record()["sha256"]
        self.fake.answers["upload"] = "lost before"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.assert_stops(self.release().upload, "Look in the Central Portal")
        self.release().resolve()
        self.release().upload()
        (item,) = self.fake.deployments.values()
        self.assertEqual(hashlib.sha256(item["content"]).hexdigest(), sha256)

    def test_pending_or_validating(self):
        for state in ("PENDING", "VALIDATING"):
            with self.subTest(state):
                self.start()
                self.uploaded(state)
                for action in ("upload", "publish", "drop"):
                    self.set_state(state)
                    self.assert_stops(getattr(self.release(), action), f"{state}: nothing was sent")

    def test_waiting_asks_again_until_central_has_checked_the_bundle(self):
        self.uploaded("PENDING")
        with mock.patch("time.sleep", side_effect=[None] * 50) as sleep:
            self.release().wait()
        self.assertEqual([request for request in self.fake.requests if request == "status"], ["status"] * 3)
        self.assertEqual(sleep.call_count, 2)
        self.assertIn("VALIDATED", self.said[-2])

    def test_validated_is_published_after_the_maintainer_confirms(self):
        self.uploaded("VALIDATED")
        self.answers = ["yes"]
        self.assert_stops(self.release().publish, "Not confirmed")
        self.answers = [VERSION]
        self.release().publish()
        self.assertEqual(self.fake.writes(), ["publish"])

    def test_validated_can_be_dropped_after_the_maintainer_confirms(self):
        self.uploaded("VALIDATED")
        self.answers = ["yes"]
        self.assert_stops(self.release().drop, "Not confirmed")
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assertEqual(self.fake.writes(), ["drop"])
        self.assertTrue(self.record()["retired"])

    def test_failed_shows_the_errors_and_is_replaced_only_after_a_confirmed_drop(self):
        for action in ("status", "drop"):
            self.start()
            self.uploaded("FAILED")
            self.answers = ["no"]
            try:
                getattr(self.release(), action)()
            except Stop:
                pass
            self.assertIn("Sources must be provided", "\n".join(self.said))
        self.assert_stops(self.release().publish, "FAILED: nothing was sent")
        self.assert_stops(self.prepare, "not retired")
        self.answers = ["attempt 1"]
        self.release().drop()
        self.prepare()
        self.assertEqual(self.record(2)["attempt"], 2)
        self.assertNotEqual(self.record(1)["sha256"], self.record(2)["sha256"])

    def test_drop_that_central_has_not_confirmed(self):
        self.uploaded("VALIDATED")
        self.fake.drops_work = False
        self.answers = ["attempt 1", "attempt 1"]
        with self.assertRaisesRegex(Stop, "not confirmed the drop"):
            self.release().drop()
        self.assertFalse(self.record()["retired"])
        self.assert_stops(self.prepare, "not retired")
        self.assert_stops(self.release().publish, "drop was requested")
        self.release().status()
        self.assertIn("drop this deployment in the Central Portal", self.said[-1])
        # Central may still carry it out, so nothing is sent again.
        self.fake.drops_work = True
        self.assert_stops(self.release().drop, "drop was requested")
        self.fake.deployments.clear()
        self.release().drop()
        self.assertTrue(self.record()["retired"])

    def test_publishing_or_interrupted_publish(self):
        for interruption in ("lost before", "lost after"):
            with self.subTest(interruption):
                self.start()
                self.uploaded("VALIDATED")
                self.answers = [VERSION]
                self.fake.answers["publish"] = interruption
                with self.assertRaises(Unclear):
                    self.release().publish()
                self.assert_stops(self.release().upload, "nothing was sent|already on Maven Central")
                self.assert_stops(self.prepare, "not retired|already on Maven Central")
                if interruption == "lost before":
                    self.release().status()
                    self.assertIn("Publication was requested", self.said[-1])
                    self.assert_stops(self.release().drop, "Publication was requested")
                    self.assert_stops(self.release().publish, r"publish deployment \S+ in the Central Portal")
        self.start()
        self.uploaded("PUBLISHING")
        self.fake.after_publish = "PUBLISHING"
        for action in ("upload", "publish", "drop"):
            self.assert_stops(getattr(self.release(), action), "PUBLISHING: nothing was sent")

    def test_published_files_are_compared_with_the_recorded_ones(self):
        self.uploaded("PUBLISHING")
        self.release().status()
        for action in ("upload", "publish", "drop"):
            self.assert_stops(getattr(self.release(), action), "already on Maven Central. Next: finish")
        self.assert_stops(self.prepare, "already on Maven Central")
        path, content = next(iter(self.fake.public.items()))
        del self.fake.public[path]
        self.assert_stops(self.release().finish, "not public yet")
        with mock.patch("time.time", return_value=time.time() + 2 * central_release.DAY):
            self.assert_stops(self.release().finish, "still missing a day after")
        self.fake.public[path] = b"other"
        self.assert_stops(self.release().finish, "use a new one")
        self.assertFalse(self.record()["finished"])
        self.fake.public[path] = content
        self.release().finish()
        self.assertTrue(self.record()["finished"])

    def test_nothing_is_built_for_a_version_that_is_already_public(self):
        self.fake.published = True
        self.release().directory.mkdir()
        self.assert_stops(self.prepare, "already on Maven Central")
        self.assertEqual(self.builds, 0)

    def test_version_that_is_already_on_central(self):
        self.prepare()
        self.fake.published = True
        self.assert_stops(self.release().upload, "already on Maven Central")
        self.assert_stops(self.prepare, "already on Maven Central")
        self.fake.public = {path: b"other" for path in self.record()["files"]}
        self.assert_stops(self.release().finish, "use a new one")

    def test_finish_before_publication(self):
        self.uploaded("VALIDATED")
        self.assert_stops(self.release().finish, "is not published")


class ChangedIdentityTest(ReleaseTestCase):
    def test_new_key_waits_for_the_check_and_drops_the_earlier_attempt(self):
        for state in ("PENDING", "VALIDATING", "VALIDATED", "FAILED"):
            with self.subTest(state), mock.patch("time.sleep", side_effect=[None] * 50) as sleep:
                self.start()
                self.uploaded(state)
                self.answers = ["no"]
                self.assert_stops(lambda: self.prepare(NEW_KEY), "Not confirmed")
                self.assertEqual(sleep.called, state in ("PENDING", "VALIDATING"))
                self.answers = ["attempt 1"]
                self.prepare(NEW_KEY)
                self.assertEqual(self.fake.writes(), ["drop"])
                self.assertEqual((self.record(1)["retired"], self.record(2)["key"]), (True, NEW_KEY))

    def test_new_key_waits_for_the_next_version_once_publication_began(self):
        for state in ("PUBLISHING", "PUBLISHED"):
            with self.subTest(state):
                self.start()
                self.uploaded(state)
                self.fake.after_publish = state
                self.assert_stops(lambda: self.prepare(NEW_KEY), "from the next version" if state == "PUBLISHING"
                                  else "already on Maven Central")
                self.assertEqual(len(self.release().attempts()), 1)

    def test_new_key_after_a_drop_that_central_has_not_confirmed(self):
        self.uploaded("VALIDATED")
        self.fake.drops_work = False
        self.answers = ["attempt 1"]
        with self.assertRaisesRegex(Stop, "not confirmed the drop"):
            self.prepare(NEW_KEY)
        self.assertEqual(len(self.release().attempts()), 1)

    def test_new_key_after_an_interrupted_upload_waits(self):
        self.prepare()
        self.fake.answers["upload"] = "lost after"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.assert_stops(lambda: self.prepare(NEW_KEY), "resolve --found ID")

    def test_new_key_before_an_upload_or_after_a_confirmed_drop(self):
        self.prepare()
        self.prepare(NEW_KEY)
        self.assertTrue(self.record(1)["retired"])
        self.fake.first_state = "VALIDATED"
        self.release().upload()
        self.answers = ["attempt 2"]
        self.release().drop()
        self.prepare(KEY)
        self.assertEqual([attempt.record["key"] for attempt in self.release().attempts()], [KEY, NEW_KEY, KEY])

    def test_new_token_continues_the_same_attempt(self):
        self.uploaded("VALIDATED")
        with mock.patch(f"{__name__}.TOKEN", "other:secret-token"):
            self.answers = [VERSION]
            self.release("other:secret-token").publish()
        self.assertEqual(self.fake.writes(), ["publish"])
        self.assertEqual(len(self.release().attempts()), 1)

    def test_account_without_rights_is_refused_and_leaves_no_interrupted_upload(self):
        for status in central_release.UPLOAD_REFUSED:
            with self.subTest(status):
                self.start()
                self.prepare()
                self.fake.answers["upload"] = status
                with self.assertRaisesRegex(Stop, f"made no deployment. Central answered {status}"):
                    self.release().upload()
                self.release().upload()
                self.assertEqual(len(self.fake.deployments), 1)


class GuardTest(ReleaseTestCase):
    def test_unclear_answer_counts_as_an_interrupted_upload(self):
        for status, error in ((200, Unclear), (201, Unclear), (500, Unclear), (302, Unclear), (409, Refused)):
            with self.subTest(status):
                self.start()
                self.prepare()
                self.fake.answers["upload"] = status
                with self.assertRaises(error):
                    self.release().upload()
                self.assert_stops(self.release().upload, "Look in the Central Portal")
                self.assertEqual(self.fake.redirected, [])

    def test_changed_bundle_is_never_sent(self):
        self.prepare()
        with (self.state / VERSION / "attempt-1/bundle.zip").open("ab") as file:
            file.write(b"x")
        self.assert_stops(self.release().upload, "not the recorded bundle")

    def test_lost_upload_can_only_be_followed_by_the_same_bundle(self):
        self.prepare()
        name = self.record()["name"]
        content = (self.state / VERSION / "attempt-1/bundle.zip").read_bytes()
        self.fake.answers["upload"] = "lost before"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.release().resolve()
        for key in (KEY, NEW_KEY):
            self.assert_stops(lambda: self.prepare(key), "may still appear")
        self.fake.add(name, content, "VALIDATED")
        self.assert_stops(self.release().upload, "another deployment of this version")

    def test_late_deployment_of_a_dropped_attempt_blocks_the_next_one(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        self.answers = ["attempt 1"]
        self.release().drop()
        self.fake.add(item["name"], item["content"], "VALIDATED")
        self.assert_stops(self.prepare, "another deployment of this version")
        self.assertEqual(self.builds, 1)

    def test_lost_upload_that_appears_late_is_recorded(self):
        self.prepare()
        self.fake.answers["upload"] = "delayed"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.release().resolve()
        late = self.fake.late_upload()
        self.assert_stops(self.release().upload, "another deployment of this version")
        self.release().resolve(found=late)
        self.assertEqual(self.record()["deployments"][0]["id"], late)

    def test_no_new_attempt_after_a_lost_upload_although_the_retry_was_dropped(self):
        self.prepare()
        self.fake.answers["upload"] = "delayed"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.release().resolve()
        self.fake.first_state = "VALIDATED"
        self.release().upload()
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assertIn("use the next version", self.said[-1])
        for key in (KEY, NEW_KEY):
            self.assert_stops(lambda: self.prepare(key), "use the next version")
        self.fake.late_upload()

    def lose_two_uploads(self):
        """The first upload is delayed, and the answer to the second one is lost."""
        self.prepare()
        for planned in ("delayed", "lost after"):
            self.fake.answers["upload"] = planned
            with self.assertRaises(Unclear):
                self.release().upload()
            if planned == "delayed":
                self.release().resolve()
        self.release().resolve(found=next(iter(self.fake.deployments)))

    def test_found_retry_does_not_account_for_the_first_lost_upload(self):
        self.fake.first_state = "VALIDATED"
        self.lose_two_uploads()
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assertIn("use the next version", self.said[-1])
        self.assert_stops(self.prepare, "use the next version")
        self.fake.late_upload()

    def test_lost_upload_blocks_a_new_attempt_also_when_central_refused_the_retry(self):
        # Central's check can depend on a key server, so the same bytes may pass later.
        self.fake.first_state = "FAILED"
        self.lose_two_uploads()
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assert_stops(self.prepare, "no new attempt")
        self.fake.first_state = "VALIDATED"
        self.fake.late_upload()

    def lose_and_find_two(self):
        """Two deployments of one bundle: the retry, and the first upload that appears late."""
        self.fake.first_state = "VALIDATED"
        self.lose_two_uploads()
        late = self.fake.late_upload()
        self.assert_stops(self.release().publish, "resolve --found ID")
        self.release().resolve(found=late)
        self.assertEqual(self.record()["lostUploads"], 0)
        return deployment_id(1), late

    def test_two_deployments_of_one_bundle_are_dropped_until_one_is_left(self):
        retry, late = self.lose_and_find_two()
        self.assertIn("until one is left", self.said[-1])
        self.assert_stops(self.release().publish, "until one is left")
        self.assert_stops(self.prepare, "not retired")
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assertEqual(list(self.fake.deployments), [retry])
        self.assertFalse(self.record()["retired"])
        self.answers = [VERSION]
        self.release().publish()

    def test_refused_copy_is_dropped_before_an_accepted_one(self):
        for refused in (0, 1):
            with self.subTest(refused):
                self.start()
                identifiers = list(self.lose_and_find_two())
                self.fake.deployments[identifiers[refused]]["state"] = "FAILED"
                self.answers = ["attempt 1"]
                self.release().drop()
                self.assertEqual(list(self.fake.deployments), [identifiers[1 - refused]])
                self.assertIn("Next: publish, or drop", self.said[-1])

    def test_attempt_is_retired_once_every_deployment_is_dropped(self):
        self.lose_and_find_two()
        for retired in (False, True):
            self.answers = ["attempt 1"]
            self.release().drop()
            self.assertEqual(self.record()["retired"], retired)
        self.prepare()

    def test_unconfirmed_drop_does_not_hide_another_deployment(self):
        self.lose_and_find_two()
        self.fake.drops_work = False
        self.answers = ["attempt 1"]
        with self.assertRaisesRegex(Stop, "not confirmed the drop"):
            self.release().drop()
        self.assert_stops(self.release().publish, "drop was requested")
        # Central carries the first drop out later. Status finds that, and the other one stays.
        dropped = [item for item in self.record()["deployments"] if item["dropRequested"]][0]["id"]
        del self.fake.deployments[dropped]
        self.release().status()
        self.assertEqual([item["gone"] for item in self.record()["deployments"]],
                         [item["id"] == dropped for item in self.record()["deployments"]])
        self.assertIn("Next: publish, or drop", self.said[-1])

    def test_publication_of_one_deployment_is_not_attributed_to_the_other(self):
        retry, late = self.lose_and_find_two()
        self.fake.after_publish = "FAILED"
        self.fake.deployments[late]["state"] = "PUBLISHING"
        self.release().status()
        for confirmed in (late, retry):
            self.answers = ["attempt 1"]
            self.release().drop()
            self.assertNotIn(confirmed, self.fake.deployments)
        self.assertTrue(self.record()["retired"])

    def test_lost_upload_keeps_the_attempt_and_its_name_in_the_status(self):
        self.fake.first_state = "FAILED"
        self.lose_two_uploads()
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assertFalse(self.record()["retired"])
        self.assertEqual(self.release().status(), central_release.LOST)
        self.assertIn(self.record()["name"], self.said[-2])
        self.assertIn("resolve --found ID", self.said[-1])
        self.release().upload()
        self.assertEqual(len(self.record()["deployments"]), 2)

    def test_new_key_drops_every_deployment_and_waits_for_a_lost_one(self):
        self.fake.first_state = "VALIDATED"
        self.lose_two_uploads()
        self.answers = ["attempt 1"]
        with self.assertRaisesRegex(Stop, "no new attempt"):
            self.prepare(NEW_KEY)
        self.release().resolve(found=self.fake.late_upload())
        self.answers = ["attempt 1"]
        self.prepare(NEW_KEY)
        self.assertEqual((self.record()["retired"], self.record(2)["key"]), (True, NEW_KEY))
        self.assertEqual(self.fake.deployments, {})

    def test_recorded_or_unknown_deployment_cannot_be_found(self):
        self.fake.first_state = "VALIDATED"
        self.lose_two_uploads()
        self.assert_stops(lambda: self.release().resolve(found=deployment_id(1)), "already recorded")
        self.assert_stops(lambda: self.release().resolve(found=deployment_id(8)), "has no deployment")
        self.assertEqual(self.record()["lostUploads"], 1)

    def test_found_deployment_and_its_publication_are_saved_together(self):
        for state in ("PUBLISHING", "PUBLISHED"):
            with self.subTest(state):
                self.start()
                self.prepare()
                self.fake.first_state = "VALIDATED"
                self.fake.answers["upload"] = "lost after"
                with self.assertRaises(Unclear):
                    self.release().upload()
                self.set_state(state)
                self.fake.after_publish = state
                write, writes = central_release.write_record, []

                def crash_after_first(*arguments):
                    write(*arguments)
                    writes.append(arguments)
                    raise Crash

                with mock.patch.object(central_release, "write_record", crash_after_first), \
                        self.assertRaises(Crash):
                    self.release().resolve(found=deployment_id(1))
                self.assertEqual(len(writes), 1)
                self.fake.deployments.clear()
                self.fake.published = False
                self.assert_stops(self.prepare, "may still be published" if state == "PUBLISHING"
                                  else "already on Maven Central")
                if state == "PUBLISHING":
                    self.assert_stops(self.release().resolve, "may still be published")

    def test_unrecorded_copy_keeps_a_dropped_attempt_from_being_retired(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        self.fake.add(item["name"], item["content"])
        self.answers = ["attempt 1"]
        with self.assertRaisesRegex(Stop, "another deployment of this version"):
            self.release().drop()
        self.assertFalse(self.record()["retired"])
        self.fake.deployments.clear()
        self.release().drop()
        self.assertTrue(self.record()["retired"])

    def test_publication_that_failed_is_over(self):
        self.uploaded("PUBLISHING")
        self.fake.after_publish = "FAILED"
        for state in ("PUBLISHING", "FAILED"):
            self.assertEqual(self.release().status(), state)
        # The maintainer drops it in the Central Portal.
        self.fake.deployments.clear()
        self.prepare()

    def test_error_about_the_deployment_does_not_hide_the_publication(self):
        for published in (True, False):
            with self.subTest(published):
                self.start()
                self.uploaded("VALIDATED")
                self.fake.published = published
                self.fake.answers["status"] = 500
                if published:
                    self.release().status()
                    self.assertIn("Next: finish", self.said[-1])
                else:
                    with self.assertRaises(Unclear):
                        self.release().status()

    def test_publication_is_remembered_without_an_attempt(self):
        self.release().directory.mkdir()
        self.fake.published = True
        self.release().status()
        self.fake.published = False
        self.assert_stops(self.prepare, "already on Maven Central")

    def test_possible_publication_is_named_before_any_other_deployment(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        others = [self.fake.add(item["name"], item["content"], "VALIDATED") for _ in range(3)]
        self.release().save_publishing(others[1], True)
        self.fake.deployments[others[1]]["state"] = "PUBLISHING"
        self.fake.after_publish = "PUBLISHING"
        self.assert_stops(self.release().status, f"Deployment {others[1]} of this version is PUBLISHING")

    def test_nothing_is_sent_beside_a_possible_publication(self):
        for state in ("VALIDATED", "FAILED"):
            with self.subTest(state):
                self.start()
                first, second = self.lose_and_find_two()
                self.fake.deployments[first]["state"] = state
                self.release().save_publishing(second, True)
                for action in ("drop", "publish", "upload"):
                    self.assert_stops(getattr(self.release(), action), "Publication was requested")

                def sleep(_):
                    self.fake.published = True

                with mock.patch("time.sleep", sleep):
                    self.release().wait()
                self.assertIn("Next: finish", self.said[-1])

    def test_possible_publication_is_named_before_a_deployment_in_an_earlier_state(self):
        for state in ("PENDING", "VALIDATING", "FAILED"):
            with self.subTest(state):
                self.start()
                self.uploaded("VALIDATED")
                (item,) = self.fake.deployments.values()
                self.fake.add(item["name"], item["content"], state)
                asked = self.fake.add(item["name"], item["content"], "VALIDATED")
                self.release().save_publishing(asked, True)
                self.assert_stops(self.release().status, f"Deployment {asked} of this version is VALIDATED")

    def test_waiting_follows_a_drop_that_is_not_confirmed(self):
        for state in ("VALIDATED", "FAILED"):
            with self.subTest(state):
                self.start()
                self.uploaded(state)
                self.fake.drops_work = False
                self.answers = ["attempt 1"]
                with self.assertRaisesRegex(Stop, "not confirmed the drop"):
                    self.release().drop()
                with mock.patch("time.sleep", lambda _: self.fake.deployments.clear()):
                    self.release().wait()
                self.assertIn("Next: prepare", self.said[-1])

    def test_waiting_goes_on_as_long_as_central_is_publishing(self):
        self.uploaded("PUBLISHING")
        self.fake.after_publish = "PUBLISHING"
        polls = []

        def sleep(_):
            polls.append(None)
            if len(polls) == 40:
                self.fake.after_publish = "PUBLISHED"

        with mock.patch("time.sleep", sleep):
            self.release().wait()
        self.assertEqual(len(polls), 40)
        self.assertIn("Next: finish", self.said[-1])

    def test_upload_is_not_lost_when_the_version_is_public(self):
        self.prepare()
        self.fake.answers["upload"] = "lost before"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.fake.published = True
        self.assert_stops(self.release().resolve, "Next: finish")
        self.assertEqual((self.record()["uploadRequested"], self.record()["lostUploads"]), (True, 0))

    def test_waiting_ends_with_the_reason_to_stop(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        self.fake.add(item["name"], item["content"], "VALIDATED")
        self.assert_stops(self.release().wait, "another deployment of this version")

    def test_waiting_survives_an_unclear_answer_about_a_request(self):
        for answers, end, waits in ((3, contextlib.nullcontext(), 4), (100, self.assertRaises(Unclear), 20)):
            with self.subTest(answers):
                self.start()
                self.uploaded("VALIDATED")
                self.fake.drops_work = False
                self.answers = ["attempt 1"]
                with self.assertRaisesRegex(Stop, "not confirmed the drop"):
                    self.release().drop()
                status, polls = Central.status, []

                def lagging(central, identifier):
                    """The list still shows the deployment, and its description is gone."""
                    if len(polls) < answers:
                        return None
                    self.fake.deployments.clear()
                    return status(central, identifier)

                with mock.patch.object(Central, "status", lagging), mock.patch("time.sleep", polls.append), end:
                    self.release().wait()
                self.assertEqual((len(polls), self.record()["deployments"][0]["gone"]), (waits, waits == 4))

    def test_unclear_answer_ends_waiting_for_a_check(self):
        self.uploaded("PENDING")
        with mock.patch.object(Central, "status", side_effect=Unclear("no answer")), \
                mock.patch("time.sleep") as sleep, self.assertRaises(Unclear):
            self.release().wait()
        self.assertEqual(sleep.call_count, 0)

    def test_other_deployment_is_named_before_the_next_step(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        other = self.fake.add(item["name"], item["content"], "VALIDATED")
        self.release().save_publishing(other, True)
        for action in (self.release().upload, self.release().publish, self.release().drop, self.prepare):
            self.assert_stops(action, f"Deployment {other} of this version is VALIDATED and may still be published")

    def test_entry_that_does_not_fit_hides_no_publication(self):
        self.uploaded("VALIDATED")
        name = self.record()["name"]
        published = {"deploymentId": deployment_id(5), "deploymentName": name, "deploymentState": "PUBLISHED"}
        renamed = {"deploymentId": deployment_id(1), "deploymentName": name[:-64] + "0" * 64,
                   "deploymentState": "VALIDATED"}
        request = Central.json
        for unfit in ("text", {"deploymentName": name}, renamed):
            (self.fake.records / "published.json").unlink(missing_ok=True)
            answer = {"deployments": [unfit, published], "pageCount": 1}
            with self.subTest(unfit), mock.patch.object(
                    Central, "json", lambda central, method, path, *rest: answer
                    if path == "deployments" else request(central, method, path, *rest)):
                self.assertEqual(self.release().status(), "PUBLISHED")

    def test_only_the_whole_name_of_an_attempt_counts(self):
        self.uploaded("VALIDATED")
        prefix, sha256 = self.release().prefix, "0" * 64
        for name in (prefix, f"{prefix}1", f"{prefix}1-abc", f"{prefix}x-{sha256}", f"{prefix}0-{sha256}",
                     f"{prefix}1-{sha256}0", f"{prefix}1-{sha256}\n"):
            item = {"deploymentId": deployment_id(5), "deploymentName": name, "deploymentState": "PUBLISHED"}
            with self.subTest(name), mock.patch.object(Central, "json", return_value={
                    "deployments": [item], "pageCount": 1}):
                self.assertEqual(list(self.release().central.deployments(prefix)), [])
        with mock.patch.object(Central, "status", return_value=item), self.assertRaisesRegex(Unclear, "does not fit"):
            self.release().look_up(deployment_id(5))
        self.assertIsNone(self.release().published_since())

    def test_waiting_for_a_drop_ends(self):
        self.uploaded("VALIDATED")
        self.fake.drops_work = False
        self.answers = ["attempt 1"]
        with self.assertRaisesRegex(Stop, "not confirmed the drop"):
            self.release().drop()
        with mock.patch("time.sleep", side_effect=[None] * 50) as sleep:
            self.release().wait()
        self.assertEqual(sleep.call_count, 20)

    def test_listed_deployment_counts_when_a_later_page_fails(self):
        self.prepare()
        item = {"deploymentId": deployment_id(5), "deploymentName": self.record()["name"],
                "deploymentState": "VALIDATED"}

        def pages(*_):
            yield item
            raise Unclear("no answer")

        with mock.patch.object(Central, "deployments", pages), \
                mock.patch.object(Central, "status", return_value={**item, "deploymentState": "PUBLISHED"}):
            self.assertEqual(self.release().status(), "PUBLISHED")

    def test_every_module_is_looked_up(self):
        self.prepare()
        first, second = central_files.modules()[:2]

        def is_published(_, module, version):
            if module == first:
                raise Unclear("no answer")
            return module == second

        with mock.patch.object(Central, "is_published", is_published):
            self.assertEqual(self.release().status(), "PUBLISHED")

    def test_list_entry_with_another_name_does_not_count(self):
        self.uploaded("VALIDATED")
        item = {"deploymentId": deployment_id(1), "deploymentName": self.record()["name"][:-64] + "0" * 64,
                "deploymentState": "PUBLISHED"}
        with mock.patch.object(Central, "deployments", return_value=[item]), \
                self.assertRaisesRegex(Unclear, "another name"):
            self.release().status()
        self.assertIsNone(self.release().published_since())

    def test_public_version_without_an_attempt_leads_to_finish(self):
        self.uploaded("VALIDATED")
        self.answers = ["attempt 1"]
        self.release().drop()
        self.fake.published = True
        for action in ("upload", "publish", "drop", "resolve"):
            self.assert_stops(getattr(self.release(), action), "Next: finish")

    def test_unconfirmed_drop_blocks_the_next_one(self):
        self.lose_and_find_two()
        self.fake.drops_work = False
        self.answers = ["attempt 1"]
        with self.assertRaisesRegex(Stop, "not confirmed the drop"):
            self.release().drop()
        self.assert_stops(self.release().drop, "drop was requested")

    def test_refused_drop_can_be_asked_for_again(self):
        self.uploaded("VALIDATED")
        self.fake.answers["drop"] = 403
        self.answers = ["attempt 1", "attempt 1"]
        with self.assertRaisesRegex(Stop, "Central refused to drop"):
            self.release().drop()
        self.release().drop()
        self.assertTrue(self.record()["retired"])

    def test_drop_that_failed_for_another_reason_is_not_repeated(self):
        for answer in (429, 500, "lost before"):
            with self.subTest(answer):
                self.start()
                self.uploaded("VALIDATED")
                self.fake.answers["drop"] = answer
                self.answers = ["attempt 1"]
                with self.assertRaises((Refused, Unclear)):
                    self.release().drop()
                self.assert_stops(self.release().drop, "drop was requested")

    def test_attempt_is_on_the_disk_before_its_upload(self):
        self.prepare()
        synced, upload = [], Central.upload
        with mock.patch.object(central_release, "sync", synced.append), \
                mock.patch.object(Central, "upload", lambda *arguments: synced.append("upload") or upload(*arguments)):
            self.release().upload()
        self.assertIn(self.state / VERSION, synced[:synced.index("upload")])

    def test_earlier_deployment_must_answer_with_its_own_name(self):
        self.uploaded("VALIDATED")
        self.fake.deployments.clear()
        self.prepare()
        self.release().save_publishing(deployment_id(1), True)
        answer = {"deploymentId": deployment_id(1), "deploymentName": self.record(2)["name"],
                  "deploymentState": "FAILED", "errors": {"pkg": ["refused"]}}
        with mock.patch.object(Central, "status", return_value=answer), self.assertRaisesRegex(Unclear, "does not fit"):
            self.release().upload()
        self.assertEqual(self.release().publishing(), [deployment_id(1)])

    def test_waiting_follows_a_requested_publication_of_another_deployment(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        other = self.fake.add(item["name"], item["content"], "VALIDATED")
        self.release().save_publishing(other, True)
        self.assert_stops(self.release().status, "may still be published")

        def sleep(_):
            self.fake.published = True

        with mock.patch("time.sleep", sleep):
            self.release().wait()
        self.assertIn("Next: finish", self.said[-1])

    def test_publication_in_one_answer_counts_when_others_fail(self):
        self.lose_and_find_two()
        published = deployment_id(2)

        def status(_, identifier):
            if identifier != published:
                raise Unclear("no answer")
            return {"deploymentId": published, "deploymentName": self.record()["name"], "deploymentState": "PUBLISHED"}

        for failing in ("deployments", "is_published"):
            with self.subTest(failing):
                (self.fake.records / "published.json").unlink(missing_ok=True)
                with mock.patch.object(Central, "status", status), \
                        mock.patch.object(Central, failing, side_effect=Unclear("no answer")):
                    self.assertEqual(self.release().status(), "PUBLISHED")
                    self.assert_stops(self.release().finish, "not public yet")

    def test_finish_does_not_need_an_answer_about_the_deployment(self):
        self.uploaded("VALIDATED")
        self.fake.publish_files((self.state / VERSION / "attempt-1/bundle.zip").read_bytes())
        self.fake.answers["status"] = 500
        self.release().finish()
        self.assertTrue(self.record()["finished"])

    def test_waiting_goes_on_while_a_requested_publication_has_no_deployment(self):
        self.uploaded("VALIDATED")
        self.fake.answers["publish"] = "lost before"
        self.answers = [VERSION]
        with self.assertRaises(Unclear):
            self.release().publish()
        self.fake.deployments.clear()
        with mock.patch("time.sleep", side_effect=[None] * 50) as sleep:
            self.release().wait()
        self.assertEqual(sleep.call_count, 20)

    def test_saved_publication_needs_no_answer_about_the_deployment(self):
        self.uploaded("PUBLISHED")
        self.release().status()
        self.fake.requests.clear()
        self.release().status()
        self.assertEqual(self.fake.requests, [])
        self.assertIn("Next: finish", self.said[-1])

    def test_command_hides_the_token_in_all_it_prints(self):
        identifier = "abcdef00-0000-4000-8000-000000000001"
        central = Central("abcdef00:4711")
        answer = {"deploymentId": identifier, "deploymentState": "FAILED", "errors": {"abcdef00": [4711, "4711"]}}
        self.prepare()
        release = Release(VERSION, self.state, central, lambda question: self.said.append(question) or "",
                          self.said.append)
        with mock.patch.object(central, "is_published", return_value=False), \
                mock.patch.object(central, "deployments", return_value=[]), \
                mock.patch.object(central, "upload", return_value=identifier), \
                mock.patch.object(central, "status", return_value={**answer, "deploymentName": self.record()["name"]}):
            release.upload()
            release.status()
            with self.assertRaisesRegex(Stop, "Not confirmed"):
                release.drop()
        self.assertIn("to drop deployment [hidden]", self.said[-1])
        self.assertEqual(self.record()["deployments"][0]["id"], identifier)
        home = self.root / "home"
        (home / ".cobra-ui").mkdir(parents=True)
        token = home / ".cobra-ui" / "central-token"
        token.write_text("abcdef00\n4711\n")
        token.chmod(0o600)
        account = mock.Mock(pw_dir=str(home))
        with mock.patch("pwd.getpwuid", return_value=account), mock.patch.dict(os.environ, HOME="/elsewhere"), \
                mock.patch("sys.argv", ["central_release.py", "--version", VERSION, "status"]), \
                mock.patch.object(Release, "status", side_effect=Stop(f"ID {identifier} 4711")):
            with self.assertRaises(SystemExit) as caught:
                central_release.main()
        for shown in ("\n".join(self.said), str(caught.exception)):
            self.assertIn("[hidden]", shown)
            self.assertNotIn("abcdef00", shown)
            self.assertNotIn("4711", shown)

    def test_everything_is_checked_again_after_the_maintainer_answers(self):
        def becomes_public():
            self.fake.published = True

        def second_deployment():
            self.fake.add(self.record()["name"], (self.state / VERSION / "attempt-1/bundle.zip").read_bytes())

        def changes():
            self.fake.after_publish = "PUBLISHING"
            next(iter(self.fake.deployments.values()))["state"] = "PUBLISHING"

        for action, answer, events in (("publish", VERSION, (becomes_public, second_deployment, changes)),
                                       ("drop", "attempt 1", (becomes_public, second_deployment, changes))):
            for event in events:
                with self.subTest(action=action, event=event.__name__):
                    self.start()
                    self.uploaded("VALIDATED")
                    release = self.release()

                    def confirm(_):
                        event()
                        return answer

                    release.confirm = confirm
                    self.assert_stops(getattr(release, action), "")

    def test_attempt_is_not_recorded_when_the_version_appears_during_the_build(self):
        def published():
            self.fake.published = True

        def deployed():
            content = b"made elsewhere"
            self.fake.add(f"{self.release().prefix}1-{hashlib.sha256(content).hexdigest()}", content)

        for event, message in ((published, "already on Maven Central"), (deployed, "another deployment")):
            with self.subTest(event.__name__):
                self.start()

                def build(workspace):
                    files = self.build(workspace)
                    event()
                    return files

                self.release().directory.mkdir()
                self.assert_stops(lambda: self.release().prepare(COMMIT, KEY, build), message)
                self.assertEqual(self.release().attempts(), [])

    def test_status_of_a_public_version_names_finish(self):
        for uploaded in (True, False):
            with self.subTest(uploaded):
                self.start()
                self.uploaded("VALIDATED") if uploaded else self.prepare()
                self.fake.deployments.clear()
                self.fake.published = True
                self.release().status()
                self.fake.published = False
                self.release().status()
                for said in self.said[-2:]:
                    self.assertIn("Next: finish", said)

    def test_status_of_a_public_version_names_finish_while_central_works_on_a_copy(self):
        for state in central_release.WORKING:
            with self.subTest(state):
                self.start()
                self.uploaded(state)
                self.fake.published = True
                self.release().wait()
                self.assertIn("Next: finish", self.said[-1])

    def test_newer_state_in_the_list_stops_the_publication(self):
        for recorded in (True, False):
            for state in ("PUBLISHING", "PUBLISHED") if recorded else ("VALIDATED", "PUBLISHED"):
                with self.subTest(recorded=recorded, state=state):
                    self.start()
                    self.uploaded("VALIDATED")
                    identifier = deployment_id(1 if recorded else 2)
                    listed = [{"deploymentId": identifier, "deploymentName": self.record()["name"],
                               "deploymentState": state}]
                    self.answers = [VERSION]
                    if not recorded:
                        self.fake.add(self.record()["name"], next(iter(self.fake.deployments.values()))["content"])
                    with mock.patch.object(Central, "deployments", return_value=listed):
                        self.assert_stops(self.release().publish, "Next: finish" if state == "PUBLISHED" else
                                          f"{state}: nothing was sent" if recorded else
                                          "another deployment")
                    self.assertEqual(self.release().published_since() is not None, state == "PUBLISHED")
                    self.assertEqual(bool(self.release().publishing()),
                                     state == "PUBLISHING")

    def test_deployment_that_is_listed_but_not_described_is_not_gone(self):
        self.uploaded("VALIDATED")
        for action in (self.release().status, self.prepare, self.release().drop):
            with mock.patch.object(Central, "status", return_value=None), self.assertRaisesRegex(Unclear, "lists"):
                action()
        self.assertFalse(self.record()["deployments"][0]["gone"])
        self.assertEqual(self.release().status(), "VALIDATED")

    def test_deployment_that_appears_again_is_not_gone_any_more(self):
        self.uploaded("VALIDATED")
        gone = dict(self.fake.deployments)
        self.fake.deployments.clear()
        self.assertEqual(self.release().status(), central_release.GONE)
        self.assertTrue(self.record()["deployments"][0]["gone"])
        self.fake.deployments.update(gone)
        self.assertEqual(self.release().status(), "VALIDATED")
        self.assert_stops(self.prepare, "not retired")
        with mock.patch.object(Central, "deployments", return_value=[]):
            self.assertEqual(self.release().status(), "VALIDATED")

    def test_deployment_that_is_described_again_before_the_list_shows_it(self):
        self.uploaded("VALIDATED")
        known = dict(self.fake.deployments)
        self.fake.deployments.clear()
        self.assertEqual(self.release().status(), central_release.GONE)
        self.fake.deployments.update(known)
        with mock.patch.object(Central, "deployments", return_value=[]):
            self.assert_stops(self.prepare, "not retired")
            self.assert_stops(self.release().upload, "VALIDATED: nothing was sent")
        self.assertFalse(self.record()["deployments"][0]["gone"])

    def listed(self, state, identifier=1):
        return mock.patch.object(Central, "deployments", return_value=[
            {"deploymentId": deployment_id(identifier), "deploymentName": self.record()["name"],
             "deploymentState": state}])

    def test_publication_that_only_the_list_shows_is_saved(self):
        for failure in ({"return_value": None}, {"side_effect": Unclear("no answer")}):
            with self.subTest(failure):
                self.start()
                self.uploaded("VALIDATED")
                with self.listed("PUBLISHING"), mock.patch.object(Central, "status", **failure):
                    with self.assertRaises(Unclear):
                        self.release().status()
                self.fake.deployments.clear()
                self.assertEqual(self.release().status(), central_release.UNRESOLVED)
                self.assert_stops(self.prepare, "may still be published")

    def test_found_deployment_takes_the_state_from_the_list(self):
        self.prepare()
        self.fake.first_state = "VALIDATED"
        self.fake.answers["upload"] = "delayed"
        with self.assertRaises(Unclear):
            self.release().upload()
        late = self.fake.late_upload()
        with self.listed("PUBLISHING"):
            self.release().resolve(found=late)
        self.assertEqual(self.release().publishing(), [late])
        self.fake.deployments.clear()
        self.assert_stops(self.prepare, "may still be published")

    def test_drop_stops_at_an_unrecorded_copy(self):
        self.uploaded("FAILED")
        (item,) = self.fake.deployments.values()
        self.fake.add(item["name"], item["content"])
        self.assert_stops(self.release().drop, "another deployment")
        self.assertEqual(len(self.fake.deployments), 2)

    def test_copy_that_appears_during_the_drop_keeps_the_attempt(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        self.answers = ["attempt 1"]
        request = Central.request

        def late_copy(central, method, *arguments, **options):
            if method == "DELETE":
                self.fake.add(item["name"], item["content"])
            return request(central, method, *arguments, **options)

        with mock.patch.object(Central, "request", late_copy), \
                self.assertRaisesRegex(Stop, "another deployment of this version"):
            self.release().drop()
        self.assertFalse(self.record()["retired"])

    def test_retired_deployment_that_comes_back_blocks_the_next_attempt(self):
        self.uploaded("VALIDATED")
        known = dict(self.fake.deployments)
        self.answers = ["attempt 1"]
        self.release().drop()
        self.assertTrue(self.record()["retired"])
        self.fake.deployments.update(known)
        with mock.patch.object(Central, "deployments", return_value=[]):
            self.assert_stops(self.prepare, "Central has another deployment")
        self.fake.deployments.clear()
        self.prepare()
        self.fake.deployments.update(known)
        with mock.patch.object(Central, "deployments", return_value=[]):
            self.assert_stops(self.release().upload, "Central has another deployment")
        self.assertNotIn("upload", self.fake.requests[-3:])

    def test_publication_seen_for_an_unknown_deployment_blocks_until_it_fails(self):
        self.prepare()
        self.fake.answers["upload"] = "delayed"
        with self.assertRaises(Unclear):
            self.release().upload()
        with self.listed("PUBLISHING", 5), self.assertRaises(Unclear):
            self.release().status()
        for action in (self.release().resolve, self.release().status):
            self.assert_stops(action, "may still be published")
        failed = {"deploymentId": deployment_id(5), "deploymentName": self.record()["name"],
                  "deploymentState": "FAILED", "errors": {"pkg": ["refused"]}}
        for answer in ({**failed, "deploymentId": deployment_id(6)}, {**failed, "deploymentName": "other"},
                       {**failed, "errors": {}}):
            with mock.patch.object(Central, "status", return_value=answer), self.assertRaises(Unclear):
                self.release().status()
            self.assertEqual(self.release().publishing(), [deployment_id(5)])
        with mock.patch.object(Central, "status", return_value=failed):
            self.assert_stops(self.release().status, "Central has another deployment")
        self.release().resolve()
        self.assertIn("Next: upload", self.said[-1])

    def test_interrupted_upload_is_resolved_before_an_older_copy_is_used(self):
        self.uploaded("VALIDATED")
        known = dict(self.fake.deployments)
        self.fake.deployments.clear()
        self.release().status()
        attempt = self.release().current()
        attempt.save(uploadRequested=True)
        self.fake.deployments.update(known)
        self.assertEqual(self.release().status(), central_release.INTERRUPTED)
        for action in (self.release().publish, self.release().drop):
            self.assert_stops(action, "UPLOAD_INTERRUPTED: nothing was sent")

    def test_waiting_follows_an_unrecorded_publication(self):
        self.uploaded("VALIDATED")
        self.fake.after_publish = "PUBLISHING"
        (item,) = self.fake.deployments.values()
        other = self.fake.add(item["name"], item["content"], "PUBLISHING")

        def sleep(_):
            self.fake.published = True

        with mock.patch("time.sleep", sleep):
            self.release().wait()
        self.assertIn(f"Deployment {other} of this version is PUBLISHING", "\n".join(self.said))
        self.assertIn("Next: finish", self.said[-1])

    def test_publication_of_another_name_does_not_count(self):
        self.prepare()
        listed = {"deployments": [{"deploymentId": deployment_id(5), "deploymentState": "PUBLISHED",
                                   "deploymentName": "canary-" + self.record()["name"]}], "pageCount": 1}
        with mock.patch.object(Central, "json", return_value=listed):
            release = self.release()
            release.read_list({})
            self.assertEqual(release.list, {})
        self.assertIsNone(self.release().published_since())

    def test_finish_accepts_an_earlier_bundle_that_was_published_late(self):
        self.prepare()
        earlier = self.record()
        self.release().current().save(retired=True)
        self.prepare()
        self.fake.published = True
        contents = {path: b"earlier " + path.encode() for path in earlier["files"]}
        attempts = self.release().attempts()
        attempts[0].save(files={path: hashlib.sha256(content).hexdigest() for path, content in contents.items()})
        self.fake.public = contents
        self.release().finish()
        self.assertEqual([attempt.record["finished"] for attempt in self.release().attempts()], [True, False])

    def test_waiting_goes_on_for_a_while_when_that_publication_vanishes(self):
        self.uploaded("VALIDATED")
        self.release().save_publishing(deployment_id(5), True)
        with mock.patch("time.sleep", side_effect=[None] * 50) as sleep:
            self.assert_stops(self.release().wait, "may still be published")
        self.assertEqual(sleep.call_count, 20)

    def test_found_deployment_must_have_exactly_the_name_of_the_attempt(self):
        self.prepare()
        self.fake.answers["upload"] = "delayed"
        with self.assertRaises(Unclear):
            self.release().upload()
        late = self.fake.late_upload()
        self.fake.deployments[late]["name"] += "-other"
        with self.assertRaisesRegex(Unclear, "does not fit"):
            self.release().resolve(found=late)
        self.assertTrue(self.record()["uploadRequested"])
        self.fake.problems.clear()

    def test_finish_prefers_the_complete_bundle(self):
        self.prepare()
        self.release().current().save(retired=True)
        self.prepare()
        self.fake.published = True
        attempts = self.release().attempts()
        contents = {path: path.encode() for path in attempts[0].record["files"]}
        files = {path: hashlib.sha256(content).hexdigest() for path, content in contents.items()}
        attempts[0].save(files=files)
        attempts[1].save(files={**files, "one/more": "0"})
        self.fake.public = contents
        self.release().finish()
        self.assertEqual([attempt.record["finished"] for attempt in self.release().attempts()], [True, False])

    def test_finish_asks_about_the_deployments_of_earlier_attempts(self):
        self.uploaded("VALIDATED")
        self.fake.deployments.clear()
        self.prepare()
        earlier = self.release().attempts()[0]
        answer = {"deploymentId": deployment_id(1), "deploymentName": earlier.name, "deploymentState": "PUBLISHED"}
        with mock.patch.object(Central, "status", return_value=answer):
            self.assert_stops(self.release().finish, "not public yet")

    def test_publication_during_a_drop_leads_to_finish(self):
        self.uploaded("VALIDATED")
        self.answers = ["attempt 1"]
        request = Central.request

        def published(central, method, *arguments, **options):
            if method == "DELETE":
                self.fake.published = True
                return ""
            return request(central, method, *arguments, **options)

        with mock.patch.object(Central, "request", published):
            self.assert_stops(self.release().drop, "Next: finish")

    def test_failure_that_only_the_list_shows_waits_for_the_errors(self):
        self.uploaded("VALIDATED")
        for action in (self.release().status, self.release().drop):
            with self.listed("FAILED"), self.assertRaisesRegex(Unclear, "does not show its errors yet"):
                action()

    def test_failure_that_only_the_list_shows_does_not_end_a_publication(self):
        self.uploaded("PUBLISHING")
        self.fake.after_publish = "PUBLISHING"
        self.release().status()
        with self.listed("FAILED"), mock.patch.object(Central, "status", side_effect=Unclear("no answer")):
            with self.assertRaises(Unclear):
                self.release().describe(self.release().current())
        self.assertEqual(self.release().publishing(), [deployment_id(1)])

    def test_publication_on_an_early_page_counts_whatever_follows(self):
        self.uploaded("VALIDATED")
        entry = {"deploymentId": deployment_id(5), "deploymentName": self.record()["name"]}
        published, stale = ({**entry, "deploymentState": state} for state in ("PUBLISHED", "VALIDATED"))
        for later in ({"deployments": [stale], "pageCount": 2}, Unclear("no answer")):
            with self.subTest(later):
                (self.fake.records / "published.json").unlink(missing_ok=True)
                pages = [{"deployments": [published], "pageCount": 2}, later]
                with mock.patch.object(Central, "json", side_effect=pages):
                    with contextlib.suppress(Unclear):
                        self.release().read_list({})
                self.assertIsNotNone(self.release().published_since())
        pages = [{"deployments": [{**entry, "deploymentState": "PUBLISHING"}], "pageCount": 2}, Unclear("no answer")]
        with mock.patch.object(Central, "json", side_effect=pages), self.assertRaises(Unclear):
            self.release().read_list({})
        self.assertEqual(self.release().publishing(), [deployment_id(5)])

    def test_repeated_entry_keeps_the_state_that_allows_less(self):
        self.uploaded("VALIDATED")
        entry = {"deploymentId": deployment_id(5), "deploymentName": self.record()["name"]}
        for states in (("PUBLISHING", "VALIDATED"), ("VALIDATED", "PUBLISHING")):
            with mock.patch.object(Central, "deployments",
                                   return_value=[{**entry, "deploymentState": state} for state in states]):
                release = self.release()
                release.read_list({})
                self.assertEqual(release.list[deployment_id(5)]["deploymentState"], "PUBLISHING")

    def test_publication_counts_before_the_list_shows_it(self):
        for recorded in (True, False):
            with self.subTest(recorded):
                self.start()
                self.fake.first_state = "PUBLISHED"
                with mock.patch.object(Central, "deployments", return_value=[]):
                    if recorded:
                        self.prepare()
                        self.release().upload()
                        self.release().status()
                    else:
                        self.prepare()
                        self.fake.answers["upload"] = "delayed"
                        with self.assertRaises(Unclear):
                            self.release().upload()
                        late = self.fake.late_upload()
                        with mock.patch.object(Attempt, "add", side_effect=KeyboardInterrupt):
                            with self.assertRaises(KeyboardInterrupt):
                                self.release().resolve(found=late)
                    self.assertIsNotNone(self.release().published_since())

    def test_publication_in_the_list_counts_before_the_files_are_public(self):
        for recorded in (True, False):
            with self.subTest(recorded):
                self.start()
                self.uploaded("VALIDATED")
                listed = [{"deploymentId": deployment_id(1 if recorded else 5),
                           "deploymentName": self.record()["name"], "deploymentState": "PUBLISHED"}]
                with mock.patch.object(Central, "deployments", return_value=listed):
                    self.assert_stops(self.release().finish, "not public yet")
                self.release().status()
                self.assertIn("Next: finish", self.said[-1])

    def test_status_names_a_late_copy_beside_the_recorded_deployment(self):
        self.fake.first_state = "VALIDATED"
        self.lose_two_uploads()
        late = self.fake.late_upload()
        self.assert_stops(self.release().status, f"ID {late}.*resolve --found ID")

    def test_status_names_a_lost_upload_that_has_appeared(self):
        self.prepare()
        self.fake.answers["upload"] = "delayed"
        with self.assertRaises(Unclear):
            self.release().upload()
        self.release().resolve()
        self.assertIn("Next: upload", self.said[-1])
        late = self.fake.late_upload()
        self.assert_stops(self.release().status, f"ID {late}.*resolve --found ID")

    def test_status_does_not_name_prepare_while_something_blocks_it(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        self.fake.deployments.clear()
        self.fake.add(item["name"], item["content"])
        self.assert_stops(self.release().status, "another deployment of this version")
        self.start()
        self.fake.first_state = "FAILED"
        self.lose_two_uploads()
        self.release().status()
        self.assertIn("there can be no new attempt", self.said[-1])
        self.assertNotIn("corrected bundle", self.said[-1])

    def test_first_sign_of_publication_is_saved_before_the_next_question(self):
        self.prepare()
        answers = iter((True,))
        with mock.patch.object(Central, "is_published", lambda *_: next(answers)):
            self.release().status()
        self.assertIsNotNone(self.release().published_since())

    def test_token_that_occurs_in_an_answer_does_not_change_it(self):
        for token in ("0000:attempt", "deployment:VALIDATED"):
            with self.subTest(token):
                self.start()
                with mock.patch.dict(globals(), TOKEN=token):
                    release = self.release(token)
                    release.directory.mkdir()
                    release.prepare(COMMIT, KEY, self.build)
                    self.fake.first_state = "VALIDATED"
                    release.upload()
                    release.status()
                    self.answers = [VERSION]
                    release.publish()
                self.assertEqual(self.record()["deployments"][0]["id"], deployment_id(1))

    def test_new_directories_reach_the_disk(self):
        with mock.patch.object(central_release, "sync", wraps=central_release.sync) as sync:
            release = Release(VERSION, self.state / ".cobra-ui" / "central", None, None, None)
            with release.lock():
                pass
        synced = {call.args[0] for call in sync.call_args_list}
        self.assertLessEqual({self.state, self.state / ".cobra-ui", self.state / ".cobra-ui/central"}, synced)

    def test_publication_started_in_the_portal_is_remembered(self):
        self.uploaded("PUBLISHING")
        self.fake.after_publish = "PUBLISHING"
        self.release().status()
        self.fake.deployments.clear()
        for action in (self.prepare, lambda: self.prepare(NEW_KEY), self.release().drop):
            self.assert_stops(action, "may still be published")

    def test_every_sign_of_publication_is_remembered(self):
        def lookup():
            self.uploaded("VALIDATED")
            self.fake.published = True
            self.assert_stops(self.release().publish, "already on Maven Central")

        def found():
            self.fake.first_state = "VALIDATED"
            self.prepare()
            self.fake.answers["upload"] = "lost after"
            with self.assertRaises(Unclear):
                self.release().upload()
            self.set_state("PUBLISHED")
            self.release().resolve(found=deployment_id(1))
            self.assertEqual([item["id"] for item in self.record()["deployments"]], [deployment_id(1)])
            self.assertFalse(self.record()["uploadRequested"])

        for sign in (lookup, found):
            with self.subTest(sign.__name__):
                self.start()
                sign()
                self.fake.published = False
                self.fake.publish_files((self.state / VERSION / "attempt-1/bundle.zip").read_bytes())
                self.fake.published = False
                self.fake.deployments.clear()
                self.assert_stops(self.prepare, "already on Maven Central")
                self.release().finish()
                self.assertTrue(self.record()["finished"])

    def test_publication_that_was_seen_once_is_final(self):
        self.uploaded("PUBLISHED")
        self.release().status()
        self.fake.deployments.clear()
        for action in (self.prepare, self.release().drop):
            self.assert_stops(action, "already on Maven Central. Next: finish")

    def test_nothing_is_dropped_once_the_version_is_public(self):
        self.uploaded("VALIDATED")
        self.fake.published = True
        self.answers = ["attempt 1"]
        self.assert_stops(self.release().drop, "already on Maven Central")

    def test_malformed_list_entry_is_not_ignored(self):
        self.prepare()
        name = self.record()["name"]
        request = Central.json
        for pages in (True, -1, "1", None):
            with self.subTest(pages=pages), mock.patch.object(
                    Central, "json", lambda central, method, path, *rest: {"deployments": [], "pageCount": pages}
                    if path == "deployments" else request(central, method, path, *rest)):
                with self.assertRaisesRegex(Unclear, "unknown form"):
                    self.release().upload()
        for entry in ({"deploymentId": deployment_id(5), "deploymentName": [name]}, {"deploymentName": name},
                      {"deploymentId": "", "deploymentName": name}, "text",
                      {"deploymentId": deployment_id(5), "deploymentName": name},
                      {"deploymentId": deployment_id(5)}, {"deploymentId": deployment_id(5), "deploymentName": ""}):
            answer = {"deployments": [entry], "pageCount": 1}
            with self.subTest(entry), mock.patch.object(
                    Central, "json", lambda central, method, path, *rest: answer
                    if path == "deployments" else request(central, method, path, *rest)):
                with self.assertRaisesRegex(Unclear, "without an ID, name or state"):
                    self.release().upload()
        self.assertEqual(self.fake.writes(), [])

    def test_malformed_http_answer_is_unclear_and_hides_the_token(self):
        self.prepare()
        self.fake.answers["upload"] = "malformed"
        with self.assertRaises(Unclear) as caught:
            self.release().upload()
        self.assertNotIn("secret", str(caught.exception))
        self.assertIn("[hidden]", str(caught.exception))
        self.assert_stops(self.release().upload, "Look in the Central Portal")

    def test_publish_request_is_never_repeated(self):
        self.uploaded("VALIDATED")
        self.fake.answers["publish"] = "lost before"
        self.answers = [VERSION]
        with self.assertRaises(Unclear):
            self.release().publish()
        for _ in range(2):
            self.assert_stops(self.release().publish, "Publication was requested")
            self.assert_stops(self.release().drop, "Publication was requested")

    def test_stale_state_after_a_publication_started_allows_no_request(self):
        self.uploaded("VALIDATED")
        with self.listed("PUBLISHING"):
            self.release().status()
        self.assert_stops(self.release().publish, "Publication was requested")

    def test_publication_of_an_unrecorded_copy_counts_before_the_list_shows_it(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        for state in ("VALIDATED", "PUBLISHED"):
            self.fake.add(item["name"], item["content"], state)
        listed = [{"deploymentId": identifier, "deploymentName": item["name"], "deploymentState": "VALIDATED"}
                  for identifier in self.fake.deployments]
        with mock.patch.object(Central, "deployments", return_value=listed):
            self.assert_stops(self.release().finish, "not public yet")

    def test_known_publication_counts_when_another_question_fails(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        others = [self.fake.add(item["name"], item["content"], "PUBLISHED") for _ in range(2)]
        status = Central.status
        for failing in others:
            def one_fails(central, identifier, failing=failing):
                if identifier == failing:
                    raise Unclear("no answer")
                return status(central, identifier)

            (self.fake.records / "published.json").unlink(missing_ok=True)
            listed = [{"deploymentId": identifier, "deploymentName": item["name"], "deploymentState": "VALIDATED"}
                      for identifier in self.fake.deployments]
            with mock.patch.object(Central, "deployments", return_value=listed), \
                    mock.patch.object(Central, "status", one_fails):
                self.assert_stops(self.release().finish, "not public yet")

    def test_finish_names_the_publication_that_blocks(self):
        self.uploaded("VALIDATED")
        self.release().save_publishing(deployment_id(5), True)
        self.assert_stops(self.release().finish, "may still be published")

    def test_errors_are_shown_when_another_deployment_blocks(self):
        for action in ("status", "drop"):
            with self.subTest(action):
                self.start()
                self.uploaded("FAILED")
                (item,) = self.fake.deployments.values()
                self.fake.add(item["name"], item["content"], "VALIDATED")
                self.assert_stops(getattr(self.release(), action), "another deployment")
                self.assertIn("Sources must be provided", "\n".join(self.said))

    def test_requested_publication_without_a_deployment_blocks_a_new_attempt(self):
        self.uploaded("VALIDATED")
        self.fake.answers["publish"] = "lost before"
        self.answers = [VERSION]
        with self.assertRaises(Unclear):
            self.release().publish()
        self.fake.deployments.clear()
        self.release().status()
        self.assertIn("may still be published", self.said[-1])
        self.assert_stops(self.prepare, "may still be published")
        self.assert_stops(self.release().drop, "may still be published")
        self.assertFalse(self.record()["retired"])

    def test_waiting_goes_on_until_a_requested_publication_has_ended(self):
        self.uploaded("VALIDATED")
        self.fake.answers["publish"] = "lost before"
        self.answers = [VERSION]
        with self.assertRaises(Unclear):
            self.release().publish()
        calls = []

        def sleep(_):
            calls.append(1)
            if len(calls) == 3:
                self.set_state("PUBLISHING")

        with mock.patch("time.sleep", sleep):
            self.release().wait()
        self.assertTrue(self.fake.published)

    def test_waiting_ends_when_a_requested_publication_never_starts(self):
        self.uploaded("VALIDATED")
        self.fake.answers["publish"] = "lost before"
        self.answers = [VERSION]
        with self.assertRaises(Unclear):
            self.release().publish()
        with mock.patch("time.sleep", side_effect=[None] * 50) as sleep:
            self.release().wait()
        self.assertEqual(sleep.call_count, 20)

    def test_unknown_state_or_wrong_id_is_not_trusted(self):
        for field, value in (("deploymentState", "GONE"), ("deploymentState", "NOT_UPLOADED"),
                             ("deploymentId", deployment_id(5))):
            with self.subTest(value):
                self.start()
                self.uploaded("VALIDATED")
                item = {"deploymentId": deployment_id(1), "deploymentName": self.record()["name"],
                        "deploymentState": "VALIDATED", field: value}
                with mock.patch.object(Central, "status", return_value=item):
                    for action in (self.prepare, self.release().drop, self.release().publish):
                        with self.assertRaisesRegex(Unclear, "does not fit"):
                            action()
                self.assertEqual(self.fake.writes(), [])

    def test_escaped_token_in_an_answer_is_hidden(self):
        escaped = "".join(f"\\u{ord(character):04x}" for character in "secret-password")
        shown = Central(TOKEN).hide('{"errors": ["' + escaped + '"]}')
        self.assertEqual(shown, '{"errors": ["[hidden]"]}')
        password = 'quote"back\\slash'
        central = Central("user:" + password)
        for text in (json.dumps({"errors": [password]}), password, "not JSON: " + json.dumps(password)):
            shown = central.hide(text)
            self.assertIn("[hidden]", shown)
            for part in ("quote", "slash"):
                self.assertNotIn(part, shown)

    def test_refused_publication_can_be_dropped(self):
        self.uploaded("VALIDATED")
        self.fake.answers["publish"] = 403
        self.answers = [VERSION, "attempt 1"]
        with self.assertRaisesRegex(Stop, "refused to publish"):
            self.release().publish()
        self.release().drop()
        self.assertTrue(self.record()["retired"])

    def test_answers_never_show_the_token(self):
        self.prepare()
        for status in (401, 500):
            self.fake.answers["deployments"] = status
            with self.assertRaises((Refused, Unclear)) as caught:
                self.release().upload()
            self.assertIn("[hidden]", str(caught.exception))
            for secret in ("secret", fake_authorization().split()[1]):
                self.assertNotIn(secret, str(caught.exception))

    def test_recorded_deployment_with_another_name_is_never_changed(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        item["name"] = f"other-{hashlib.sha256(item['content']).hexdigest()}"
        for action in ("publish", "drop"):
            with self.assertRaisesRegex(Unclear, "does not fit this attempt"):
                getattr(self.release(), action)()
        self.assertEqual(self.fake.writes(), [])

    def test_deployment_dropped_in_the_portal_makes_room_for_the_next_attempt(self):
        self.uploaded("VALIDATED")
        self.fake.deployments.clear()
        self.assert_stops(self.release().upload, "GONE: nothing was sent")
        self.prepare()
        self.assertTrue(self.record(1)["retired"])

    def test_second_deployment_of_the_attempt_blocks_publishing(self):
        self.uploaded("VALIDATED")
        (item,) = self.fake.deployments.values()
        self.fake.add(item["name"], item["content"], "VALIDATED")
        self.assert_stops(self.release().publish, "ID " + deployment_id(2))

    def test_deployment_of_another_attempt_cannot_be_recorded(self):
        self.prepare()
        self.fake.answers["upload"] = "lost before"
        with self.assertRaises(Unclear):
            self.release().upload()
        name = f"other-{hashlib.sha256(b'').hexdigest()}"
        self.fake.deployments[deployment_id(9)] = {"name": name, "state": "VALIDATED", "content": b""}
        with self.assertRaisesRegex(Unclear, "does not fit this attempt"):
            self.release().resolve(found=deployment_id(9))
        self.assert_stops(lambda: self.release().resolve(found=deployment_id(8)), "has no deployment")
        self.assertEqual(self.record()["deployments"], [])
        self.fake.deployments.clear()

    def test_only_a_clean_commit_on_the_public_main_branch_is_accepted(self):
        def git(directory, *arguments):
            return subprocess.check_output(
                ["git", "-C", str(directory), "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                 "-c", "commit.gpgsign=false", *arguments], text=True, stderr=subprocess.DEVNULL).strip()

        public, checkout = self.root / "public", self.root / "checkout"
        public.mkdir()
        git(public, "init", "--quiet", "--initial-branch=main")
        git(public, "commit", "--quiet", "--allow-empty", "-m", "first")
        git(self.root, "clone", "--quiet", str(public), str(checkout))
        first = git(checkout, "rev-parse", "HEAD")
        git(public, "commit", "--quiet", "--allow-empty", "-m", "second")
        with mock.patch.object(central_release, "SOURCE", str(public)):
            self.assertEqual(central_release.reviewed_commit(checkout), first)
            git(checkout, "commit", "--quiet", "--allow-empty", "-m", "not reviewed")
            local = git(checkout, "rev-parse", "HEAD")
            check_output = subprocess.check_output

            def other_fetch(command, **options):
                """Another git command that replaces FETCH_HEAD right after each fetch."""
                result = check_output(command, **options)
                if "fetch" in command:
                    (checkout / ".git" / "FETCH_HEAD").write_text(f"{local}\t\tbranch 'other' of elsewhere\n")
                return result

            with mock.patch.object(subprocess, "check_output", other_fetch):
                with self.assertRaisesRegex(Stop, "is not on main"):
                    central_release.reviewed_commit(checkout)
            (checkout / "file").write_text("change")
            with self.assertRaisesRegex(Stop, "has changes"):
                central_release.reviewed_commit(checkout)

    def test_git_cannot_show_other_files_for_the_reviewed_commit(self):
        def git(directory, *arguments):
            return subprocess.check_output(
                ["git", "-C", str(directory), "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                 "-c", "commit.gpgsign=false", *arguments], text=True, stderr=subprocess.DEVNULL).strip()

        def commit(directory, content):
            (directory / "file").write_text(content)
            git(directory, "add", "file")
            git(directory, "commit", "--quiet", "-m", content)
            return git(directory, "rev-parse", "HEAD")

        public, checkout, other = (self.root / name for name in ("public", "checkout", "other"))
        public.mkdir()
        git(public, "init", "--quiet", "--initial-branch=main")
        reviewed = commit(public, "reviewed")
        git(public, "config", "uploadpack.allowAnySHA1InWant", "true")
        git(self.root, "clone", "--quiet", str(public), str(checkout))
        # A setting of the account that leaves a file out of every archive.
        (self.root / "attributes").write_text("file export-ignore\n")
        (self.root / "gitconfig").write_text(f"[core]\n\tattributesFile = {self.root / 'attributes'}\n")
        with mock.patch.object(central_release, "SOURCE", str(public)), \
                mock.patch.dict(central_release.GIT, GIT_CONFIG_GLOBAL=str(self.root / "gitconfig")):
            central_release.export(reviewed, other)
            self.assertEqual((other / "file").read_text(), "reviewed")
            local = commit(checkout, "not reviewed")
            for replacement in ("replace", "graft"):
                with self.subTest(replacement):
                    if replacement == "replace":
                        # The public commit now seems to be a child of the one that nobody reviewed.
                        git(checkout, "replace", "--graft", reviewed, local)
                    else:
                        git(checkout, "replace", "-d", reviewed)
                        (checkout / ".git/info/grafts").write_text(f"{reviewed} {local}\n")
                    with self.assertRaisesRegex(Stop, "is not on main"):
                        central_release.reviewed_commit(checkout)

    def test_two_commands_cannot_work_on_one_version(self):
        with self.release().lock():
            with self.assertRaisesRegex(Stop, "Another command"):
                with self.release().lock():
                    pass

    def test_versions_that_do_not_belong_on_central(self):
        for version in ("0.2.2", "0.3.0-SNAPSHOT", "0.3"):
            with self.subTest(version), self.assertRaises(Stop):
                Release(version, self.state, None)

    def test_token_file_must_be_private_and_is_never_shown(self):
        path = self.root / "token"
        with self.assertRaisesRegex(Stop, "No publishing token"):
            central_release.read_token(path)
        path.write_text("user\nsecret-password\n")
        path.chmod(0o644)
        with self.assertRaisesRegex(Stop, "Other users can read") as caught:
            central_release.read_token(path)
        self.assertNotIn("secret", str(caught.exception))
        path.chmod(0o600)
        self.assertEqual(central_release.read_token(path), TOKEN)


class InterruptionTest(ReleaseTestCase):
    """End the command before and after every record it writes and every change it asks of Central."""

    def advance(self):
        """What the maintainer does next, following only the table. False when the release is finished."""
        release = self.release()
        attempts = release.attempts()
        if not attempts or attempts[-1].record["retired"]:
            self.prepare()
            return True
        attempt = attempts[-1]
        if attempt.record["finished"]:
            return False
        state = release.describe(attempt)
        if state == central_release.INTERRUPTED:
            found = [identifier for identifier, item in self.fake.deployments.items() if item["name"] == attempt.name]
            release.resolve(found=found[0] if found else None)
        elif state == central_release.LOST and attempt.record["deployments"]:
            # Central refused the bundle that was sent again, and the lost one never appears.
            with self.assertRaisesRegex(Stop, "use the next version"):
                self.prepare()
            return False
        elif state in (central_release.NOT_UPLOADED, central_release.LOST):
            release.upload()
        elif state == "VALIDATED" and release.publishing():
            # Nothing repeats a request, so the maintainer publishes it in the Central Portal.
            with self.assertRaisesRegex(Stop, r"publish deployment \S+ in the Central Portal"):
                release.publish()
            self.fake.deployments[release.publishing()[0]]["state"] = "PUBLISHING"
        elif state == "VALIDATED":
            self.answers = [VERSION]
            release.publish()
        elif any(item["dropRequested"] for item in attempt.live()):
            # Nothing repeats a request, so the maintainer drops it in the Central Portal.
            self.fake.deployments.clear()
        elif state in ("FAILED", central_release.GONE):
            self.answers = [f"attempt {attempt.record['attempt']}"]
            release.drop()
        elif state == "PUBLISHED":
            release.finish()
        return True

    def run_release(self, interrupt, refuse, first_upload):
        """A release that is interrupted once, at step INTERRUPT."""
        self.start()
        self.fake.refuse_attempts = refuse
        if first_upload:
            self.fake.answers["upload"] = first_upload
        step = 0
        write, request = central_release.write_record, Central.request

        def count():
            nonlocal step
            step += 1
            return step == interrupt

        def interrupted_write(*arguments):
            if count():
                raise Crash
            write(*arguments)
            if count():
                raise Crash

        def interrupted_request(central, method, path, *arguments, **options):
            changes = path == "upload" or path.startswith("deployment/")
            if changes and count():
                raise Crash
            answer = request(central, method, path, *arguments, **options)
            if changes and count():
                raise Crash
            return answer

        crashed = False
        with mock.patch.object(central_release, "write_record", interrupted_write), \
                mock.patch.object(Central, "request", interrupted_request):
            for _ in range(60):
                try:
                    if not self.advance():
                        break
                except Crash:
                    crashed = True
                except Unclear:
                    self.assertTrue(first_upload)
            else:
                self.fail(f"the release did not finish after an interruption at step {interrupt}")
        self.assertEqual(self.fake.problems, [])
        attempts = self.release().attempts()
        finished = [attempt for attempt in attempts if attempt.record["finished"]]
        if finished:
            (attempt,) = finished
            self.assertEqual(
                central_files.bundle_files(attempt.directory / "bundle.zip"),
                {path: hashlib.sha256(content).hexdigest() for path, content in self.fake.public.items()})
        else:
            # Central refused a bundle whose first upload was lost. The version ends without a publication.
            self.assertTrue(refuse and attempts[-1].record["lostUploads"])
            self.assertEqual((self.fake.deployments, self.fake.published), ({}, False))
        return crashed

    def interrupt_every_step(self, steps, refuse=(), first_upload=None):
        interrupt = 1
        while self.run_release(interrupt, refuse, first_upload):
            interrupt += 1
        self.assertGreaterEqual(interrupt, steps)

    def test_simple_release(self):
        self.interrupt_every_step(14)

    def test_release_whose_first_bundle_is_refused(self):
        self.interrupt_every_step(25, refuse=(1,))

    def test_upload_that_was_lost_before_it_reached_central(self):
        self.interrupt_every_step(18, first_upload="lost before")

    def test_upload_whose_answer_was_lost(self):
        self.interrupt_every_step(14, first_upload="lost after")


if __name__ == "__main__":
    unittest.main()
