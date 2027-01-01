"""Drive the publishing command against a fake Maven Central that records what it receives."""
import email
import fcntl
import hashlib
import http.client
import http.server
import io
import json
import os
from pathlib import Path
import socket
import socketserver
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from unittest import mock
import urllib.error
import urllib.parse
import zipfile

import central_files
import central_release
from central_release import Central, Release, Stop, Unclear

VERSION = "0.3.0"
KEY, NEW_KEY = "A" * 40, "B" * 40
COMMIT = "c" * 40
TOKEN = "user:secret-password"
# Written out, so that a wrong scheme or encoding in the command cannot agree with itself.
AUTHORIZATION = "Bearer dXNlcjpzZWNyZXQtcGFzc3dvcmQ="
# The tests replace it, because waiting for the disk thousands of times is slow.
SYNC_DESCRIPTOR = central_release.sync_descriptor


# The answer in Central's API description.
GONE = {"httpStatus": 404, "errorCode": 10404, "message": "Deployment with provided id not found",
        "explanation": None, "data": None}


def signed_in():
    central = Central(lambda: TOKEN)
    central.sign_in()
    return central


def deployment_id(number):
    return f"00000000-0000-4000-8000-{number:012d}"


class FakeCentral(socketserver.ThreadingMixIn, socketserver.UnixStreamServer):
    """Listens on a file, because the tests' many connections could use up the computer's network ports."""

    daemon_threads = True
    request_queue_size = 128

    def __init__(self, path):
        super().__init__(str(path), Handler)
        self.deployments = {}
        # The states that a new deployment goes through, one for each question.
        self.states = ["PENDING", "VALIDATING", "VALIDATED"]
        self.published = self.public = None
        # The modules that the command asked about.
        self.asked = []
        self.answers = {}
        self.uploads = []
        self.bundles = []
        self.publish_requests = []
        self.redirected = []
        self.error = None
        # Headers that are sent with every answer.
        self.extra = []
        self.line = TOKEN
        self.problems = []
        self.waiting = threading.Event()

    def handle_error(self, *arguments):
        # The command does not read the rest of an answer that it refuses.
        if not isinstance(sys.exc_info()[1], BrokenPipeError):
            super().handle_error(*arguments)

    def add(self, name, content):
        identifier = deployment_id(len(self.uploads))
        self.deployments[identifier] = {"name": name, "content": content, "states": list(self.states)}
        return identifier

    def publish(self, content):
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
        for header in (*headers, *self.server.extra):
            self.send_header(*header)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def close(self):
        self.close_connection = True
        self.connection.close()
        self.rfile = self.wfile = open(os.devnull, "r+b")

    def handle_request(self):
        fake = self.server
        url = urllib.parse.urlsplit(self.path)
        query = dict(urllib.parse.parse_qsl(url.query))
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        part = url.path.split("/")
        if part[1] == "maven2":
            if self.headers.get("Authorization"):
                fake.problems.append("the token was sent to the public repository")
            planned = fake.answers.get("public")
            if planned == "cut off":
                self.wfile.write(b"HTTP/1.1 404 Not Found\r\nContent-Length: 500\r\n\r\nNot")
                return self.close()
            content = (fake.public or {}).get("/".join(part[2:]))
            return self.answer(planned or (404 if content is None else 200), content or b"")
        if part[1] == "elsewhere":
            fake.redirected.append(self.headers.get("Authorization"))
            return self.answer(200, b"{}")
        kind = {"deployment": "publish"}.get(part[2], part[2])
        if self.command != ("GET" if kind == "published" else "POST"):
            fake.problems.append(f"{self.command} for {kind}")
        # Everything that arrives counts, also when its answer or the request itself is then lost.
        if kind == "upload":
            fake.uploads.append(query["name"])
            fake.bundles.append(body.split(b"\r\n\r\n", 1)[1].rsplit(b"\r\n--", 1)[0])
        if kind == "publish":
            fake.publish_requests.append(part[3])
        if self.headers.get("Authorization") != AUTHORIZATION:
            return self.answer(401, b"Authentication required")
        planned = fake.answers.get(kind)
        if planned == "denied":
            # Central refuses an account without rights to the namespace before there is a deployment.
            return self.answer(403, b"Forbidden")
        if planned == "stalled":
            # Central accepts the request, and the deployment stays as it is.
            return self.answer(204)
        if planned == "unfinished":
            self.wfile.write(b"HTTP/1.1 202 Accepted\r\nContent-Length: 500\r\n\r\n{")
            return fake.waiting.wait(30)
        if planned != "lost before":
            reply = getattr(self, kind)(fake, query, body, part)
        if planned in ("lost before", "lost after"):
            return self.close()
        if planned == "malformed":
            self.wfile.write(f"{fake.line}\r\n\r\n".encode())
            return self.close()
        if planned == "204 in chunks":
            self.wfile.write(b"HTTP/1.1 204 No Content\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n")
            return self.close()
        if planned == "cut off":
            self.wfile.write(b"HTTP/1.1 200 OK\r\nContent-Length: 500\r\n\r\n{")
            return self.close()
        if planned == "two lengths":
            return self.answer(*reply, headers=[("Content-Length", "0")])
        if planned == "204 with length":
            return self.answer(204, b"error")
        if planned == "redirect":
            return self.answer(302, headers=[("Location", "/elsewhere")])
        if isinstance(planned, int):
            # It repeats the request's own token, which the command must not show.
            return self.answer(planned, fake.error or f"planned {TOKEN} {self.headers['Authorization']}".encode())
        if planned is not None:
            text = planned if isinstance(planned, bytes) else json.dumps(planned).encode()
            reply = 201 if kind == "upload" else 200, text
        return self.answer(*reply)

    def upload(self, fake, query, body, _):
        head = b"Content-Type: " + self.headers["Content-Type"].encode() + b"\r\n\r\n"
        message = email.message_from_bytes(head + body)
        (item,) = message.get_payload()
        if (query["publishingType"] != "USER_MANAGED"
                or item.get_param("name", header="Content-Disposition") != "bundle"):
            fake.problems.append("wrong upload")
        content = fake.bundles[-1]
        if not query["name"].endswith("-" + hashlib.sha256(content).hexdigest()):
            fake.problems.append("the bundle has other bytes than its name says")
        return 201, fake.add(query["name"], content).encode()

    def status(self, fake, query, *_):
        item = fake.deployments.get(query["id"])
        if not item:
            return 404, json.dumps(GONE).encode()
        state = item["states"].pop(0) if len(item["states"]) > 1 else item["states"][0]
        return 200, json.dumps({
            "deploymentId": query["id"], "deploymentName": item["name"], "deploymentState": state,
            "purls": [f"pkg:maven/io.github.nick-cobra/cobra-ui@{VERSION}",
                      f"pkg:maven/io.github.nick-cobra/cobra-ui@{VERSION}?repository_url="
                      "https%3A%2F%2Frepo1.maven.org%2Fmaven2&type=aar",
                      f"pkg:maven/io.github.nick-cobra/cobra-ui-android@{VERSION}?type=aar"],
            "errors": {"pkg": ["Sources must be provided"]} if state == "FAILED" else {}}).encode()

    def published(self, fake, query, *_):
        if (query["namespace"], query["version"]) != ("io.github.nick-cobra", VERSION):
            fake.problems.append("asked about another namespace or version")
        fake.asked.append(query["name"])
        # True, or the name of the only module that is public.
        return 200, json.dumps({"published": fake.published in (True, query["name"])}).encode()

    def publish(self, fake, _, __, part):
        item = fake.deployments.get(part[3])
        if not item or item["states"] != ["VALIDATED"]:
            return 400, b"Bad request"
        item["states"] = ["PUBLISHED"]
        fake.publish(item["content"])
        return 204, b""

    do_GET = do_POST = do_DELETE = handle_request


# Runs the command in a new process, with the fake server, another account and a maintainer who types the version.
COMMAND = f"""
import pwd, sys, types
from pathlib import Path
import http.client
import central_release, central_release_test
servers, port, account, *arguments = sys.argv[1:]
central_release_test.ReleaseTestCase.servers = Path(servers)
http.client.HTTPConnection.connect = central_release_test.connect
address = "http://127.0.0.1:" + port
central_release.Central.__init__.__defaults__ = address + "/api", address + "/maven2"
pwd.getpwuid = lambda _: types.SimpleNamespace(pw_dir=account)
central_release.ask = lambda _: "{VERSION}"
sys.argv = ["central_release.py", *arguments]
central_release.main()
"""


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
        for patch in (mock.patch.object(http.client.HTTPConnection, "connect", connect), mock.patch("time.sleep"),
                      mock.patch.object(central_release, "sync_descriptor")):
            patch.start()
            self.addCleanup(patch.stop)
        self.start()

    def start(self):
        """A fresh fake Central and an empty record."""
        self.port += 1
        self.fake = FakeCentral(self.servers / str(self.port))
        threading.Thread(target=self.fake.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True).start()
        self.addCleanup(self.check_requests, self.fake)
        self.addCleanup(self.fake.server_close)
        self.addCleanup(self.fake.shutdown)
        self.state = Path(tempfile.mkdtemp(dir=self.root))
        self.said, self.answers, self.builds = [], [], 0

    def check_requests(self, fake):
        """Holds after every test: no bundle is sent twice, and publication is requested at most once."""
        self.assertEqual(fake.problems, [])
        self.assertEqual(len(fake.bundles), len(set(fake.bundles)))
        self.assertLessEqual(len(fake.publish_requests), 1)

    def release(self, token=TOKEN):
        address = f"http://127.0.0.1:{self.port}"
        central = Central(lambda: token, f"{address}/api", f"{address}/maven2")
        release = Release(VERSION, self.state, central, lambda _: self.answers.pop(0), self.said.append)
        release.directory.mkdir(exist_ok=True)
        return release

    def build(self, workspace):
        """Every build makes other bytes, as a real signature does."""
        self.builds += 1
        with zipfile.ZipFile(workspace / "bundle.zip", "w") as archive:
            for module in central_files.modules():
                # ZipInfo has a fixed time, so only the build's number changes the bytes.
                name = f"{central_files.GROUP_PATH}/{module}/{VERSION}/{module}-{VERSION}.pom"
                archive.writestr(zipfile.ZipInfo(name), f"{module} build {self.builds}")
        return COMMIT

    def prepare(self, key=KEY):
        self.release().prepare(key, self.build)

    def upload(self):
        self.release().upload()

    def publish(self):
        self.answers = [VERSION]
        self.release().publish()

    def finish(self):
        self.release().finish()

    def record(self, number=1):
        return json.loads((self.state / VERSION / f"attempt-{number}" / "record.json").read_text())

    def assert_stops(self, action, pattern, kind=Stop):
        """The action stops and asks Central to change nothing."""
        before = list(self.fake.uploads), list(self.fake.publish_requests)
        with self.assertRaisesRegex(kind, pattern):
            action()
        self.assertEqual((self.fake.uploads, self.fake.publish_requests), before)


class NormalPathTest(ReleaseTestCase):
    def test_a_version_is_prepared_checked_published_and_compared(self):
        self.prepare()
        record = self.record()
        self.assertEqual((record["commit"], record["key"], record["version"]), (COMMIT, KEY, VERSION))
        self.assertEqual(record["name"], f"cobra-ui-{VERSION}-attempt-1-{record['sha256']}")
        self.assertEqual(self.fake.uploads, [])
        self.upload()
        self.assertEqual(self.fake.uploads, [record["name"]])
        self.assertEqual(self.record()["deployment"], deployment_id(1))
        self.assertEqual([line.split(": ")[-1] for line in self.said[-4:]],
                         ["PENDING", "VALIDATING", "VALIDATED", "publish"])
        self.assertIsNone(self.fake.published)
        self.publish()
        self.assertIn("Next: finish", self.said[-1])
        self.finish()
        self.assertIn(f"All {len(record['files'])} public files", self.said[-1])

    def test_the_case_of_an_id_means_nothing(self):
        self.prepare()
        identifier = "ABCDEF00-0000-4000-8000-000000000001"
        self.fake.answers["upload"] = identifier.encode()
        self.fake.answers["status"] = {"deploymentId": identifier, "deploymentName": self.record()["name"],
                                       "deploymentState": "VALIDATED", "errors": None}
        self.upload()
        self.assertEqual((self.record()["deployment"], self.said[-1]), (identifier.lower(), "Next: publish"))

    def test_a_second_upload_only_asks(self):
        self.prepare()
        self.upload()
        self.said.clear()
        self.upload()
        self.assertEqual(self.said[-1], "Next: publish")
        self.assertEqual(len(self.fake.uploads), 1)

    def test_a_bundle_that_was_never_sent_can_be_prepared_again(self):
        self.prepare()
        self.prepare(NEW_KEY)
        self.assertEqual(self.record(2)["key"], NEW_KEY)
        self.upload()
        self.assertEqual(self.fake.uploads, [self.record(2)["name"]])


class RefusalTest(ReleaseTestCase):
    """Each reason to refuse in the ticket's first table."""

    def test_nothing_is_sent_for_a_version_that_is_public(self):
        self.prepare()
        self.fake.states = ["VALIDATED"]
        # One public module is enough.
        self.fake.published = central_files.modules()[-1]
        for action in (self.prepare, self.upload, self.publish):
            self.assert_stops(action, "already on Maven Central. Next: finish")
        self.fake.published = None
        self.upload()
        self.fake.published = True
        self.assert_stops(self.publish, "already on Maven Central")
        self.assertEqual(self.builds, 1)

    def test_each_module_is_asked_about(self):
        # Written out, so that a module that the command forgets is missed here.
        modules = [f"cobra-{family}{target}" for family in ("ui", "navigation")
                   for target in ("", "-android", "-iosarm64", "-iossimulatorarm64")]
        self.prepare()
        self.assertEqual(sorted(self.fake.asked), sorted(modules))
        for module in modules:
            self.fake.published = module
            with self.subTest(module):
                for action in (self.prepare, self.upload):
                    self.assert_stops(action, "already on Maven Central")

    def test_prepare_looks_again_after_the_maintainer_answers(self):
        def public(_):
            self.fake.published = True

        def back(deployment):
            self.fake.deployments[deployment_id(1)] = deployment

        for event, message in ((public, "already on Maven Central"), (back, "Central still has")):
            with self.subTest(event.__name__):
                self.start()
                self.prepare()
                self.upload()
                deployment, release = self.fake.deployments.pop(deployment_id(1)), self.release()
                release.confirm = lambda _: event(deployment) or "none"
                self.assert_stops(lambda: release.prepare(KEY, self.build), message)
                self.assertEqual(self.builds, 1)

    def test_a_public_version_without_a_record_needs_a_new_version(self):
        self.fake.published = True
        self.assert_stops(self.prepare, "no record of it. Use a new version")

    def test_nothing_happens_before_prepare(self):
        for action in (self.upload, self.publish):
            self.assert_stops(action, "Next: prepare")
        self.assert_stops(self.finish, f"no record of {VERSION}. Run finish on the Mac and account that prepared it")

    def test_prepare_refuses_while_central_has_the_earlier_deployment(self):
        for state in ("PENDING", "VALIDATING", "VALIDATED", "FAILED", "PUBLISHING"):
            with self.subTest(state):
                self.start()
                self.prepare()
                self.fake.states = ["VALIDATED"]
                self.upload()
                self.fake.deployments[deployment_id(1)]["states"] = [state]
                self.answers = ["none"]
                expected = f"(?s)Central still has {self.record()['name']}: {state}.*Drop it.*use a new version"
                if state == "PUBLISHING":
                    expected = "Central is publishing .* Next: finish"
                self.assert_stops(self.prepare, expected)
                self.assertEqual(self.builds, 1)

    def test_prepare_asks_about_every_earlier_deployment(self):
        self.prepare()
        self.upload()
        dropped = self.fake.deployments.pop(deployment_id(1))
        self.answers = ["none"]
        self.prepare()
        self.fake.deployments[deployment_id(1)] = dropped
        self.assert_stops(self.prepare, "Central still has")

    def test_an_error_does_not_mean_that_the_deployment_is_gone(self):
        self.prepare()
        self.upload()
        for error in (401, 403, 429, 500, "lost after"):
            self.fake.answers["status"] = error
            self.answers = ["none"]
            with self.subTest(error):
                self.assert_stops(self.prepare, "Central", Unclear)
                self.assert_stops(self.upload, "Central", Unclear)
        self.assertEqual(self.builds, 1)

    def test_prepare_refuses_after_a_publish_request(self):
        self.prepare()
        self.upload()
        self.fake.answers["publish"] = "lost before"
        with self.assertRaisesRegex(Stop, "(?s)No complete answer.*VALIDATED: publish it there"):
            self.publish()
        self.fake.deployments.clear()
        self.answers = ["none"]
        self.assert_stops(self.prepare, "Publication was requested")

    def test_prepare_needs_a_confirmation_after_an_upload(self):
        self.prepare()
        self.upload()
        self.fake.deployments.clear()
        self.answers = ["no"]
        self.assert_stops(self.prepare, "Not confirmed. Nothing was prepared")
        self.answers = ["none"]
        self.prepare()
        self.assertEqual(self.record(2)["attempt"], 2)

    def test_publish_needs_an_accepted_bundle(self):
        self.prepare()
        self.assert_stops(self.publish, "has not checked this bundle. Next: upload")
        self.upload()
        for state, step in (("PENDING", "Next: upload"), ("VALIDATING", "Next: upload"), ("PUBLISHED", "Next: finish"),
                            ("FAILED", "Drop it in the Central Portal. Next: prepare"), ("PUBLISHING", "Next: finish")):
            self.fake.deployments[deployment_id(1)]["states"] = [state]
            self.assert_stops(self.publish, f"(?s)Nothing was sent. The deployment is {state}.*{step}")
        self.fake.deployments.clear()
        self.assert_stops(self.publish, "The deployment is not there\nCentral does not know .*next step is prepare")

    def test_publish_needs_the_version_typed(self):
        self.prepare()
        self.upload()
        self.answers = ["yes"]
        self.assert_stops(self.release().publish, "Not confirmed")
        self.assertFalse(self.record()["publishRequested"])

    def test_everything_is_checked_again_after_the_maintainer_answers(self):
        def public():
            self.fake.published = True

        def refused():
            self.fake.deployments[deployment_id(1)]["states"] = ["FAILED"]

        for event in (public, refused):
            with self.subTest(event.__name__):
                self.start()
                self.prepare()
                self.upload()
                release = self.release()
                release.confirm = lambda _: event() or VERSION
                self.assert_stops(release.publish, "")

    def test_publication_is_requested_once(self):
        self.prepare()
        self.upload()
        self.publish()
        self.fake.published = None
        for action in (self.publish, self.upload):
            self.assert_stops(action, "Publication was requested, and the request is never sent again")

    def test_finish_needs_every_public_file_as_recorded(self):
        self.prepare()
        for step in (lambda: None, self.upload):
            step()
            self.assert_stops(self.finish, "is upload. .*names the next step. .*do nothing else and run finish")
        self.publish()
        path, content = sorted(self.fake.public.items())[0]
        del self.fake.public[path]
        self.assert_stops(self.finish, f"(?s)not public:\n{path}\n.*FAILED: drop it there.*after a day, use a new")
        self.fake.public[path] = content + b"changed"
        self.assert_stops(self.finish, f"use a new one:\n{path}")
        self.fake.public[path] = content
        self.finish()
        # A failed download does not hide a file that differs.
        (first, *_, last), download = self.record()["files"], Central.public_file

        for found, message in ((b"other", f"use a new one:\n{first}"),
                               (None, f"(?s)not public:\n{first}\nThese .* not be read.*\nno answer\n.*after a day")):
            def broken(central, name):
                if name == last:
                    raise Unclear("no answer")
                return found if name == first else download(central, name)

            with mock.patch.object(Central, "public_file", broken):
                self.assert_stops(self.finish, message)
        with mock.patch.object(central_release.OPENER, "open", side_effect=ValueError("bad redirect")):
            self.assert_stops(self.finish, "bad redirect")
        with self.assertRaises(Stop) as caught, mock.patch.object(Central, "public_file", side_effect=Unclear("no")):
            self.finish()
        self.assertIn("does not mean that they are missing", str(caught.exception))
        self.assertNotIn("new version", str(caught.exception))
        self.fake.answers["public"] = "cut off"
        self.assert_stops(self.finish, "not be read, which does not mean that they are missing")
        del self.fake.answers["public"]
        self.fake.public[path] = b""
        self.assert_stops(self.finish, f"use a new one:\n{path}")
        self.fake.public[path] = content
        # A part of a file is not a different file.
        for status, message in ((204, "is not clear"), (206, "answered 206"), (500, "answered 500")):
            self.fake.answers["public"] = status
            self.assert_stops(self.finish, message)
        self.fake.answers["public"], self.fake.extra = 302, [("Location", "/elsewhere")]
        self.assert_stops(self.finish, "answered 302")
        self.assertEqual(self.fake.redirected, [])

    def test_finish_does_not_trust_a_damaged_record(self):
        self.prepare()
        self.upload()
        self.publish()
        directory = self.state / VERSION / "attempt-1"
        record, bundle = self.record(), (directory / "bundle.zip").read_bytes()
        some = dict(list(record["files"].items())[1:])
        empty = b"PK\5\6" + bytes(18)
        wrong = {**record["files"], next(iter(some)): "0" * 64}
        for files, content, sha256 in (
                (wrong, bundle, record["sha256"]), ({}, bundle, record["sha256"]), (some, bundle, record["sha256"]),
                (record["files"], bundle + b"more", record["sha256"]), ({}, empty, hashlib.sha256(empty).hexdigest())):
            (directory / "record.json").write_text(json.dumps({**record, "files": files, "sha256": sha256}))
            (directory / "bundle.zip").write_bytes(content)
            self.assert_stops(self.finish, "does not fit its bundle.zip")

    def test_finish_compares_with_the_bundle_that_is_public(self):
        self.prepare()
        self.upload()
        earlier = self.fake.deployments.pop(deployment_id(1))
        self.answers = ["none"]
        self.prepare()
        # The earlier deployment is there again, and the maintainer published it in the portal.
        self.fake.deployments[deployment_id(1)] = {**earlier, "states": ["PUBLISHED"]}
        self.assert_stops(self.prepare, "Central is publishing .*attempt-1.* Next: finish")
        self.fake.publish(earlier["content"])
        self.finish()
        self.assertIn("the recorded bundle of attempt 1", self.said[-1])

    def test_finish_prefers_the_bundle_that_is_completely_public(self):
        self.prepare()
        self.upload()
        earlier = self.fake.deployments.pop(deployment_id(1))["content"]

        def build(workspace):
            # The same files, and one more.
            (workspace / "bundle.zip").write_bytes(earlier)
            with zipfile.ZipFile(workspace / "bundle.zip", "a") as archive:
                archive.writestr("another", "file")
            return COMMIT

        self.answers = ["none"]
        self.release().prepare(KEY, build)
        self.assert_stops(self.finish, "(?s)not public:.*another\n")
        self.fake.publish(earlier)
        self.finish()
        self.assertIn("the recorded bundle of attempt 1", self.said[-1])
        # Not after publication of the newer one was requested.
        release = self.release()
        release.save(release.current(), publishRequested=True)
        self.assert_stops(self.finish, "(?s)not public:.*another\n")


class ProblemTest(ReleaseTestCase):
    """Each row of the ticket's second table."""

    def test_an_account_without_rights_is_refused_once(self):
        self.prepare()
        self.fake.answers["upload"] = "denied"
        with self.assertRaisesRegex(Stop, "Central answered 403"):
            self.upload()
        self.assertEqual((len(self.fake.uploads), self.fake.deployments), (1, {}))
        self.assert_stops(self.upload, "Look in the Central Portal")

    def test_central_can_accept_the_request_and_not_publish(self):
        self.prepare()
        self.upload()
        self.fake.answers["publish"] = "stalled"
        self.publish()
        self.assertRegex(self.said[-1], "accepted the request .*after an hour, do what finish says")
        self.assertEqual(self.fake.deployments[deployment_id(1)]["states"], ["VALIDATED"])
        self.assert_stops(self.finish, "(?s)not public.*VALIDATED: publish it there")
        self.assert_stops(self.publish, "never sent again.*VALIDATED: publish it there")
        self.fake.publish(self.fake.deployments[deployment_id(1)]["content"])
        self.finish()

    def test_a_form_that_cannot_be_made_is_no_upload(self):
        self.prepare()
        with mock.patch.object(Central, "upload_form", side_effect=MemoryError), self.assertRaises(MemoryError):
            self.upload()
        self.assertFalse(self.record()["uploadStarted"])
        self.upload()

    def test_an_interrupted_upload_is_never_repeated(self):
        for interruption in ("lost before", "lost after", "malformed", 201, 401, 403, 500, b"OK",
                             f"\u00a0{deployment_id(1)}\u2003".encode(), f" {deployment_id(1)}".encode()):
            with self.subTest(interruption):
                self.start()
                self.prepare()
                self.fake.answers["upload"] = interruption
                look = (f"Look in the Central Portal for {self.record()['name']}. "
                        "If it is .* run finish. Otherwise drop it")
                with self.assertRaisesRegex(Stop, look):
                    self.upload()
                sent = len(self.fake.uploads)
                # The advice does not need Central.
                self.fake.answers = {"published": 503, "public": 503}
                self.assert_stops(self.upload, look)
                for action in (self.publish, self.finish):
                    self.assert_stops(action, look)
                self.assertEqual(len(self.fake.uploads), sent)
                self.fake.answers.clear()
                # It can have been published in the portal, and not every file is there yet.
                self.assert_stops(self.finish, f"(?s)not public.*{look}.*still misses files after a day, use a new")
                # The maintainer drops what the portal shows.
                self.fake.deployments.clear()
                self.answers = ["none"]
                self.prepare()
                self.upload()
                self.publish()
                self.finish()

    def test_a_stopped_command_says_at_once_what_to_do(self):
        """Ctrl-C during a request, and a full disk before and after each record is replaced."""
        self.prepare()
        with mock.patch.object(Central, "upload", side_effect=KeyboardInterrupt):
            with self.assertRaisesRegex(Stop, "Stopped\nThe upload was started(?s:.*)the next step is prepare"):
                self.upload()
        write = central_release.write_record
        for field, replaced, advice in (
                ("uploadStarted", False, "Nothing was sent. Next: upload"),
                ("uploadStarted", True, "The upload was started.* the next step is prepare"),
                ("deployment", False, "The upload was started.* the next step is prepare"),
                ("deployment", True, "ID is saved. Next: upload"),
                ("publishRequested", False, "Nothing was sent. Next: publish"),
                ("publishRequested", True, "VALIDATED: publish it there")):
            def full_disk(directory, record):
                if record[field]:
                    if replaced:
                        write(directory, record)
                    raise OSError("No space left on device")
                write(directory, record)

            with self.subTest(field, replaced=replaced), \
                    mock.patch.object(central_release, "write_record", full_disk):
                self.start()
                self.prepare()
                with self.assertRaisesRegex(Stop, f"No space left on device\n.*{advice}"):
                    self.upload()
                    self.publish()
                if field == "deployment":
                    self.assertIn(deployment_id(1), self.said[-1])
        self.start()
        self.prepare()
        self.upload()
        request = Central.request

        def stopped(central, method, path, *arguments, **options):
            if path.startswith("deployment/"):
                raise KeyboardInterrupt
            return request(central, method, path, *arguments, **options)

        with mock.patch.object(Central, "request", stopped):
            with self.assertRaisesRegex(Stop, "Stopped\n.*VALIDATED: publish it there"):
                self.publish()

    def test_a_refused_bundle_shows_its_errors_and_can_be_corrected(self):
        self.prepare()
        self.fake.states = ["VALIDATING", "FAILED"]
        with self.assertRaisesRegex(Stop, "Drop it in the Central Portal. Next: prepare"):
            self.upload()
        self.assertIn("Sources must be provided", self.said[-1])
        for action in (self.prepare, self.publish):
            self.assert_stops(action, "Sources must be provided")
        self.fake.answers["status"] = {"deploymentId": deployment_id(1), "deploymentName": self.record()["name"],
                                       "deploymentState": "FAILED"}
        self.assert_stops(self.upload, "Next: prepare")
        self.assertIn("gave no reason. Look in the Central Portal", self.said[-1])
        self.fake.answers.clear()
        self.fake.deployments.clear()
        self.answers = ["none"]
        self.prepare()
        self.fake.states = ["VALIDATED"]
        self.upload()
        self.assertEqual(self.said[-1], "Next: publish")

    def test_a_dropped_deployment_makes_room_for_a_new_key(self):
        self.prepare()
        self.upload()
        self.fake.deployments.clear()
        self.assert_stops(self.upload, "every deployment of .* run finish. Otherwise drop it .*next step is prepare")
        self.answers = ["none"]
        self.prepare(NEW_KEY)
        self.upload()
        self.assertEqual(self.record(2)["key"], NEW_KEY)

    def test_an_interrupted_publish_request_is_never_repeated(self):
        for interruption in ("lost before", "lost after", "204 in chunks", "204 with length", "two lengths",
                             400, 500):
            with self.subTest(interruption):
                self.start()
                self.prepare()
                self.upload()
                self.fake.answers["publish"] = interruption
                with self.assertRaisesRegex(Stop, "VALIDATED: publish it there"):
                    self.publish()
                self.fake.answers = {"published": 503}
                for action in (self.publish, self.upload, self.prepare):
                    self.assert_stops(action, "was requested.*VALIDATED: .*FAILED: .*PUBLISHED or not there: ")
                self.fake.answers.clear()
                # The maintainer publishes it in the portal, unless the request arrived after all.
                self.fake.publish(self.fake.deployments[deployment_id(1)]["content"])
                self.finish()

    def test_a_deployment_that_was_published_in_the_portal_leads_to_finish(self):
        self.prepare()
        self.fake.states = ["PUBLISHED"]
        with self.assertRaisesRegex(Stop, "Central is publishing it. Next: finish"):
            self.upload()
        self.assert_stops(self.prepare, "Central is publishing .* Next: finish")


class InterruptionTest(ReleaseTestCase):
    def test_the_command_can_end_before_and_after_each_change(self):
        """A crash around every saved record and every request that changes something, and then what the guide says."""
        interrupt = 1
        while self.run_release(interrupt):
            interrupt += 1
        # Two for each of: the new record, "upload started", upload, the ID, "publication requested", publish.
        self.assertEqual(interrupt - 1, 12)

    def run_release(self, interrupt):
        self.start()
        steps = 0
        write, request = central_release.write_record, Central.request

        def step():
            nonlocal steps
            steps += 1
            if steps == interrupt:
                raise Crash

        def crash_at_write(*arguments):
            step()
            write(*arguments)
            step()

        def crash_at_request(central, method, path, *arguments, **options):
            changes = path == "upload" or path.startswith("deployment/")
            if changes:
                step()
            answer = request(central, method, path, *arguments, **options)
            if changes:
                step()
            return answer

        crashed = False
        with mock.patch.object(central_release, "write_record", crash_at_write), \
                mock.patch.object(Central, "request", crash_at_request):
            for action in (self.prepare, self.upload, self.publish):
                try:
                    action()
                except Crash:
                    crashed = True
                    self.recover(action)
        self.finish()
        return crashed

    def recover(self, action):
        """What docs/releasing.md tells the maintainer to do: run the same command again, and follow its answer."""
        try:
            return action()
        except Stop as stop:
            answer = str(stop)
        if action == self.upload:
            self.assertIn("Look in the Central Portal", answer)
            self.fake.deployments.clear()
            self.answers = ["none"]
            self.prepare()
            self.upload()
        else:
            self.assertEqual(action, self.publish)
            self.assertIn("run finish", answer)
            if not self.fake.published:
                self.assertIn("VALIDATED: publish it there", answer)
                deployment = self.release().current()["deployment"]
                self.fake.publish(self.fake.deployments[deployment]["content"])


class GuardTest(ReleaseTestCase):
    def test_what_is_about_to_be_asked_is_saved_first(self):
        self.prepare()
        for step, field, method in ((self.upload, "uploadStarted", "upload"),
                                    (self.publish, "publishRequested", "request")):
            original, seen = getattr(Central, method), []

            def spy(central, *arguments, **options):
                if method == "upload" or arguments[1].startswith("deployment/"):
                    seen.append(self.record()[field])
                return original(central, *arguments, **options)

            with self.subTest(field), mock.patch.object(Central, method, spy):
                step()
                self.assertEqual(seen, [True])

    def test_other_bytes_than_the_recorded_ones_are_never_sent(self):
        self.prepare()
        (self.state / VERSION / "attempt-1/bundle.zip").write_bytes(b"other")
        self.assert_stops(self.upload, "not the recorded bundle")
        self.assertFalse(self.record()["uploadStarted"])

    def test_the_same_bytes_are_never_sent_as_another_attempt(self):
        self.prepare()
        self.upload()
        self.fake.deployments.clear()
        # The next build makes the same bytes again.
        self.answers, self.builds = ["none"], 0
        self.assert_stops(self.prepare, "same bundle as an earlier one")
        self.assertEqual(len(self.release().records()), 1)

    def test_an_interrupted_build_is_no_attempt(self):
        def fail(workspace):
            (workspace / "bundle.zip").touch()
            raise Crash

        with self.assertRaises(Crash):
            self.release().prepare(KEY, fail)
        self.assertEqual(self.release().records(), [])
        self.prepare()
        self.assertEqual(self.record()["attempt"], 1)

    def test_the_tenth_attempt_comes_after_the_ninth(self):
        for _ in range(10):
            self.prepare()
        self.assertEqual(self.release().current()["attempt"], 10)

    def test_an_answer_that_does_not_fit_stops_the_command(self):
        self.prepare()
        self.upload()
        right = {"deploymentId": deployment_id(1), "deploymentName": self.record()["name"],
                 "deploymentState": "VALIDATED"}
        for wrong in ({**right, "deploymentId": deployment_id(2)}, {**right, "deploymentName": "other"},
                      {**right, "deploymentState": "NEW"}, {}, [], b"text", {**right, "other": float("nan")},
                      {**right, "purls": 42}, {**right, "purls": [42]},
                      {**right, "purls": ["pkg:maven/io.github.nick-cobra/cobra-ui@0.2.2"]},
                      {**right, "purls": [f"pkg:maven/com.example/cobra-ui@{VERSION}"]},
                      {**right, "purls": [f"pkg:maven/io.github.nick-cobra/other@{VERSION}"]},
                      *({**right, "purls": [f"pkg:maven/io.github.nick-cobra/cobra-ui@{VERSION}{end}"]}
                        for end in ("?a=%ZZ", "?a=1&b=2&a=3", "?a=1?b=2", "&a=1", "?", "?type",
                                    "?type=", "?type=aar&", "#", "-rc1")),
                      {**right, "errors": "none"}, {**right, "errors": {"pkg": 42}},
                      {**right, "deploymentState": "FAILED", "errors": {"pkg": 42}},
                      {**right, "deploymentState": "FAILED", "errors": {"pkg": ["a reason", 42]}},
                      json.dumps(right).replace("{", '{"deploymentState": "FAILED", ', 1).encode()):
            self.fake.answers["status"] = wrong
            for action in (self.upload, self.publish):
                with self.subTest(wrong, action=action.__name__):
                    self.assert_stops(action,
                                      f"does not describe.*for {right['deploymentName']}, and|not a JSON object",
                                      Unclear)
        for state in ("PUBLISHING", "PUBLISHED", "VALIDATED", "PENDING", "VALIDATING"):
            self.fake.answers["status"] = {**right, "deploymentState": state, "errors": {"pkg": ["a reason"]}}
            for action in (self.upload, self.publish):
                with self.subTest(state, action=action.__name__):
                    self.assert_stops(action, "also that it has errors.*follow docs/releasing.md", Unclear)
        for wrong in ({"published": "no"}, {"published": False, "version": "0.2.2"},
                      {"published": False, "namespace": "com.example"}, {"published": False, "name": "other"}):
            self.fake.answers = {"published": wrong}
            with self.subTest(wrong):
                self.assert_stops(self.publish, "did not say whether", Unclear)

    def test_qualifier_names_in_package_addresses(self):
        self.prepare()
        self.upload()
        right = {"deploymentId": deployment_id(1), "deploymentName": self.record()["name"],
                 "deploymentState": "VALIDATED"}
        for end in ("?type=aar", "?classifier=sources&type=jar", "?repository_url=repo1.maven.org"):
            self.fake.answers["status"] = {
                **right, "purls": [f"pkg:maven/io.github.nick-cobra/cobra-ui@{VERSION}{end}"]}
            with self.subTest(accepted=end):
                self.upload()
        refused = ("?type=aar&type=jar", "?Type=aar", "?type=aar&tYpe=jar", "?týpe=aar", "?tYpe=aar")
        for action in (self.upload, self.publish):
            for end in refused:
                self.fake.answers["status"] = {
                    **right, "purls": [f"pkg:maven/io.github.nick-cobra/cobra-ui@{VERSION}{end}"]}
                with self.subTest(refused=end, action=action.__name__):
                    self.assert_stops(action, f"does not describe.*for {right['deploymentName']}, and", Unclear)

    def test_only_centrals_own_answer_means_that_a_deployment_is_gone(self):
        self.fake.states = ["FAILED"]
        self.prepare()
        with self.assertRaisesRegex(Stop, "Central refused the bundle"):
            self.upload()
        records = self.release().records()
        self.fake.answers["status"] = 500
        self.fake.error = json.dumps(GONE).encode()
        self.assert_stops(self.prepare, "Central answered 500", Unclear)
        self.fake.answers["status"] = 404
        for text in (b"<html>Deployment not found</html>", b"Deployment not found", b'"Deployment not found"', b"",
                     b'{"error": {"message": "Not found"}}', b'{"error": {"message": "Namespace not found"}}',
                     b'{"error": {"message": "Deployment not found or not allowed"}}', b'{"error": {"message": 42}}',
                     b'{"error": "text"}',
                     json.dumps({"error": {"message": f"Deployment {deployment_id(2)} not found"}}).encode(),
                     b'{"error": {"message": "Try again", "message": "Deployment not found"}}',
                     b'{"message": "Try again", "error": {"message": "Deployment not found"}}',
                     json.dumps(GONE).encode().replace(b"Deployment", b"\xffDeployment"),
                     json.dumps(GONE).encode().replace(b"provided", b"provided\xff"),
                     b'{"message": "Deployment not found"}',
                     b'{"message": "Deployment not found", "httpStatus": 404}',
                     *(json.dumps(answer).encode() for answer in (
                         {**GONE, "httpStatus": 403}, {**GONE, "errorCode": 10403},
                         {**GONE, "deploymentState": "FAILED"},
                         {**GONE, "data": {"deploymentState": "PUBLISHED"}}, {"error": {**GONE, "httpStatus": 403}},
                         {"httpStatus": 403, "error": {"message": "Deployment not found"}}))):
            self.fake.error = text
            for action in (self.prepare, self.upload):
                with self.subTest(text, action=action.__name__):
                    self.assert_stops(action, "(?s)Central answered 404.*follow docs/releasing.md", Unclear)
        self.assertEqual(self.release().records(), records)
        for text in (b'{"error": {"message": "Deployment not found"}}', json.dumps(GONE).encode(),
                     json.dumps({**GONE, "message": f"Deployment {deployment_id(1)} not found"}).encode()):
            self.fake.error = text
            with self.subTest(text):
                self.assert_stops(self.upload, "Central does not know this deployment")

    def test_an_answer_has_one_length_or_chunks(self):
        length, chunks = "Content-Length: ", "Transfer-Encoding: "
        for status, lines, accepted in (
                (200, [length + "5"], True), (200, [chunks + "chunked"], True), (200, [chunks + "Chunked"], True),
                (200, [length + "5 \t"], True), (200, [chunks + "chunked "], False), (204, [length + "0 "], True),
                (204, [], True), (204, [length + "0"], True),
                (200, [], False), (200, [length + "5", length + "5"], False),
                (200, [length + "5", length + "9"], False),
                (200, [length + "5, 9"], False), (200, [length + "-1"], False), (200, [length + "+5"], False),
                (200, [length + "five"], False), (200, [length], False), (200, [length + "9" * 30], False),
                (200, [length + "5", chunks + "chunked"], False),
                (200, [chunks + "chunked", chunks + "chunked"], False),
                (200, [chunks + "gzip"], False), (200, [chunks + "gzip, chunked"], False),
                (200, [length + "5", "no header", length + "9"], False), (404, [length + "5", length + "9"], False),
                (204, [length + "5"], False), (204, [chunks + "chunked"], False)):
            answer = mock.Mock(status=status)
            answer.headers = http.client.parse_headers(io.BytesIO("".join(f"{line}\r\n" for line in lines).encode()
                                                                  + b"\r\n"))
            with self.subTest(status=status, lines=lines):
                if accepted:
                    self.assertIs(central_release.OneLength().http_response(None, answer), answer)
                else:
                    with self.assertRaisesRegex(Unclear, "is not clear"):
                        central_release.OneLength().http_response(None, answer)

    def test_a_success_that_is_also_an_error_is_refused(self):
        self.prepare()
        for field in ({"error": {"message": "Try again"}}, {"httpStatus": 500}, {"errorCode": 10500}):
            self.fake.answers = {"published": {"published": False, **field}}
            with self.subTest(field):
                self.assert_stops(self.upload, "a success and an error", Unclear)
        for errors in ({"common": ["Try again"]}, 0, False, "", []):
            self.fake.answers = {"published": {"published": False, "errors": errors}}
            with self.subTest(errors):
                self.assert_stops(self.upload, "did not say whether", Unclear)
        self.fake.answers.clear()
        self.upload()
        self.fake.answers["status"] = {"deploymentId": deployment_id(1), "deploymentName": self.record()["name"],
                                       "deploymentState": "VALIDATED", "httpStatus": 500}
        advice = "does not show the state .*follow docs/releasing.md for the state there"
        self.assert_stops(self.publish, f"a success and an error.*{advice}", Unclear)
        for unusable, message in ((b"[]", "not a JSON object"), ("two lengths", "is not clear"),
                                  (b"\xff", "No complete answer"), (202, "answered 202, expected 200")):
            self.fake.answers["status"] = unusable
            with self.subTest(unusable):
                self.assert_stops(self.publish, f"{message}.*{advice}", Unclear)
        # An outage says nothing about the deployment.
        for outage in (503, "lost before", "cut off"):
            self.fake.answers["status"] = outage
            with self.subTest(outage), self.assertRaises(Unclear) as caught:
                self.publish()
            self.assertNotIn("docs/releasing.md", str(caught.exception))
        # The rest of an answer that is refused is not waited for.
        self.fake.answers["status"] = "unfinished"
        self.addCleanup(self.fake.waiting.set)
        started = time.monotonic()
        self.assert_stops(self.publish, "answered 202, expected 200", Unclear)
        self.assertLess(time.monotonic() - started, 20)

    def test_the_text_of_a_failed_request_is_not_shown(self):
        escaped = '{"a": "\\u0073ecret-password"}'
        for error in (OSError(escaped), urllib.error.URLError(ConnectionRefusedError(escaped)), ValueError(escaped)):
            with self.subTest(error), mock.patch.object(central_release.OPENER, "open", side_effect=error):
                with self.assertRaises(Unclear) as caught:
                    signed_in().status(deployment_id(1), "name")
                self.assertNotIn("password", str(caught.exception))
        self.assertIsInstance(caught.exception, Unclear)
        with mock.patch.object(central_release.OPENER, "open", side_effect=urllib.error.URLError(TimeoutError())):
            with self.assertRaisesRegex(Unclear, "TimeoutError"):
                signed_in().status(deployment_id(1), "name")

    def test_fresh_processes_read_what_was_really_saved(self):
        """The whole command with the real disk, once for each process, as a maintainer runs it."""
        account = self.root / "account"
        (account / ".cobra-ui").mkdir(parents=True)
        (account / ".cobra-ui/central").symlink_to(self.state)
        token = account / ".cobra-ui/central-token"
        token.write_text("user\nsecret-password\n")
        token.chmod(0o600)

        def run(command):
            process = subprocess.run([sys.executable, "-c", COMMAND, str(self.servers), str(self.port), str(account),
                                      "--version", VERSION, command], cwd=Path(__file__).parent, text=True,
                                     stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            return process.returncode, process.stdout

        with mock.patch.object(central_release, "sync_descriptor", SYNC_DESCRIPTOR):
            self.prepare()
        self.fake.states = ["VALIDATED"]
        self.fake.answers["upload"] = "lost after"
        for _ in range(2):
            code, said = run("upload")
            self.assertEqual((code, len(self.fake.uploads)), (1, 1))
            self.assertIn("The upload was started", said)
        self.fake.answers.clear()
        self.fake.deployments.clear()
        self.answers = ["none"]
        self.prepare()
        self.assertEqual(run("upload")[0], 0)
        self.fake.answers["publish"] = "lost after"
        for _ in range(2):
            code, said = run("publish")
            self.assertEqual((code, len(self.fake.publish_requests)), (1, 1))
            self.assertIn("Publication was requested", said)
        code, said = run("finish")
        self.assertEqual(code, 0, said)
        self.assertIn("public files of", said)

    def test_no_answer_with_two_lengths_is_used(self):
        self.prepare()
        self.upload()
        gone = {deployment_id(1): self.fake.deployments.pop(deployment_id(1))}
        for extra in (("Content-Length", "0"), ("Content-Length", "5"), ("Transfer-Encoding", "chunked")):
            self.fake.extra = [extra]
            with self.subTest(extra):
                for request in (lambda: self.release().central.status(deployment_id(1), self.record()["name"]),
                                lambda: self.release().central.json("GET", "published", {
                                    "namespace": central_files.GROUP, "name": "cobra-ui", "version": VERSION}),
                                lambda: self.release().central.public_file("missing")):
                    with self.assertRaisesRegex(Unclear, "is not clear"):
                        request()
                self.assert_stops(self.prepare, "is not clear", Unclear)
                self.assert_stops(self.finish, "is not clear")
        self.fake.extra = []
        self.fake.deployments.update(gone)
        self.upload()

    def test_redirects_are_not_followed_and_the_token_is_never_shown(self):
        self.prepare()
        for planned in ("redirect", "malformed", 403, 500):
            self.fake.answers["published"] = planned
            with self.subTest(planned), self.assertRaises(Unclear) as caught:
                self.upload()
            for secret in ("secret", signed_in().authorization.split()[1]):
                self.assertNotIn(secret, str(caught.exception))
        self.assertEqual(self.fake.redirected, [])
        escaped = json.dumps({"a": ["secret-password"]}).replace("s", "\\u0073")
        self.assertEqual(json.loads(signed_in().hide(escaped)), {"a": ["[hidden]"]})
        self.assertEqual(signed_in().hide("one\n\x1b[2Jtwo\r"), "one\n?[2Jtwo?")
        # Deeper than Python reads.
        self.fake.error = b"[" * 100_000
        for planned in (500, b"[" * 100_000):
            self.fake.answers["published"] = planned
            with self.assertRaises(Unclear):
                self.upload()
        self.assertEqual(signed_in().hide("[" * 100_000), "an answer that cannot be shown")
        # The same in a broken first line.
        self.fake.line = escaped
        self.fake.answers["published"] = "malformed"
        with self.assertRaisesRegex(Unclear, "BadStatusLine$"):
            self.upload()
        # The same in an answer that is no valid JSON.
        self.fake.error = escaped[:-1].encode()
        self.fake.answers["published"] = 500
        with self.assertRaisesRegex(Unclear, "500: an answer that cannot be shown"):
            self.upload()

    def test_a_refused_token_changes_nothing(self):
        self.prepare()
        self.assert_stops(self.release("other:token").upload, "401", Unclear)
        self.assertFalse(self.record()["uploadStarted"])
        self.upload()

    def test_the_record_is_on_the_disk_before_the_upload(self):
        self.prepare()
        synced, upload = [], Central.upload
        with mock.patch.object(central_release, "sync", synced.append), \
                mock.patch.object(Central, "upload", lambda *arguments: synced.append("upload") or upload(*arguments)):
            self.upload()
        before = synced[:synced.index("upload")]
        self.assertLessEqual({self.state / VERSION / "attempt-1", self.state / VERSION}, set(before))

    @unittest.skipUnless(hasattr(fcntl, "F_FULLFSYNC"), "only on a Mac")
    def test_the_record_leaves_the_drives_cache(self):
        with mock.patch("fcntl.fcntl") as synced, \
                mock.patch.object(central_release, "sync_descriptor", SYNC_DESCRIPTOR):
            self.prepare()
        # The bundle, the record, both directories, and the directory after the rename.
        self.assertEqual([call[0][1] for call in synced.call_args_list], [fcntl.F_FULLFSYNC] * 5)

    def test_two_commands_cannot_work_on_one_version(self):
        with self.release().lock(), self.assertRaisesRegex(Stop, "Another command"):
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

    def test_the_command_uses_the_accounts_own_directory_and_hides_the_token(self):
        home = self.root / "home"
        (home / ".cobra-ui").mkdir(parents=True)
        token = home / ".cobra-ui" / "central-token"
        token.write_text("user\nsecret-password\n")
        token.chmod(0o600)

        def upload(release):
            release.central.sign_in()
            release.say(f"an answer with {TOKEN}")
            self.assertEqual(release.directory, home / ".cobra-ui/central" / VERSION)
            raise Stop(f"an error with {TOKEN}")

        with mock.patch("pwd.getpwuid", return_value=mock.Mock(pw_dir=str(home))), \
                mock.patch.dict(os.environ, HOME="/elsewhere"), mock.patch.object(Release, "upload", upload), \
                mock.patch("sys.argv", ["central_release.py", "--version", VERSION, "upload"]), \
                mock.patch("builtins.print") as said, self.assertRaises(SystemExit) as caught:
            central_release.main()
        for text in (said.call_args[0][0], str(caught.exception)):
            self.assertIn("[hidden]", text)
            self.assertNotIn("secret", text)


    def test_only_a_terminal_can_confirm(self):
        with mock.patch("sys.stdin", io.StringIO(VERSION)), self.assertRaisesRegex(Stop, "Run it in a terminal"):
            central_release.ask("")
        terminal = mock.Mock(isatty=lambda: True)
        with mock.patch("sys.stdin", terminal), mock.patch("builtins.input", side_effect=(VERSION, EOFError)):
            self.assertEqual(central_release.ask(""), VERSION)
            # Ctrl-D.
            with self.assertRaisesRegex(Stop, "Not confirmed. Nothing was sent"):
                central_release.ask("")

    def run_main(self, *arguments):
        """The whole command, on an account whose record is the one of this test."""
        account = self.root / f"account-{self.port}"
        (account / ".cobra-ui").mkdir(parents=True, exist_ok=True)
        if not (account / ".cobra-ui/central").exists():
            (account / ".cobra-ui/central").symlink_to(self.state)
        with mock.patch("pwd.getpwuid", return_value=mock.Mock(pw_dir=str(account))), mock.patch("builtins.print"), \
                mock.patch("sys.argv", ["central_release.py", "--version", VERSION, *arguments]):
            central_release.main()

    def test_a_missing_token_or_key_does_not_hide_the_advice(self):
        prepare = "prepare", "--key", "no key"
        self.prepare()
        for command in (("upload",), prepare):
            with self.assertRaisesRegex(SystemExit, "No publishing token"):
                self.run_main(*command)
        self.fake.answers["upload"] = "lost before"
        with self.assertRaises(Stop):
            self.upload()
        for command in ("upload", "publish", "finish"):
            with self.assertRaisesRegex(SystemExit, "Look in the Central Portal"):
                self.run_main(command)
        self.start()
        self.prepare()
        self.upload()
        self.fake.answers["publish"] = "lost before"
        with self.assertRaises(Stop):
            self.publish()
        for command in (("upload",), ("publish",), prepare):
            with self.assertRaisesRegex(SystemExit, "Publication was requested(?s:.*)publish it there"):
                self.run_main(*command)

    def test_the_command_asks_the_terminal(self):
        used = []
        with mock.patch.object(Release, "finish", lambda release: used.append(release.confirm)):
            self.run_main("finish")
        self.assertEqual(used, [central_release.ask])

    def test_a_key_must_be_complete_and_present(self):
        with self.assertRaisesRegex(Stop, "full fingerprint"):
            central_release.build_bundle(self.root, VERSION, "ABCD", "gradle", self.root)
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=2)):
            with self.assertRaisesRegex(Stop, f"no private key {KEY}"):
                central_release.build_bundle(self.root, VERSION, KEY, "gradle", self.root)
        listing = f"sec:u:\nfpr:::::::::{'B' * 40}:\nssb:u:\nfpr:::::::::{KEY}:\n"
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout=listing)):
            with self.assertRaisesRegex(Stop, "is a subkey"):
                central_release.build_bundle(self.root, VERSION, KEY, "gradle", self.root)
        listing = f"sec:u:\nfpr:::::::::{KEY}:\nssb:u:\nfpr:::::::::{'B' * 40}:\n"
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout=listing)), \
                mock.patch.object(central_release, "export_reviewed", side_effect=Stop("the key is fine")):
            with self.assertRaisesRegex(Stop, "the key is fine"):
                central_release.build_bundle(self.root, VERSION, KEY, "gradle", self.root)


class ReviewedCommitTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.public, self.checkout = self.root / "public", self.root / "checkout"
        self.public.mkdir()
        self.git(self.public, "init", "--quiet", "--initial-branch=main")
        self.reviewed = self.commit(self.public, "reviewed")
        self.git(self.root, "clone", "--quiet", str(self.public), str(self.checkout))
        self.commit(self.public, "later")
        source = mock.patch.object(central_release, "SOURCE", str(self.public))
        source.start()
        self.addCleanup(source.stop)
        self.exports = 0

    def git(self, directory, *arguments):
        return subprocess.check_output(
            ["git", "-C", str(directory), "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
             "-c", "commit.gpgsign=false", *arguments], text=True, stderr=subprocess.DEVNULL).strip()

    def commit(self, directory, content):
        (directory / "file").write_text(content)
        self.git(directory, "add", "file")
        self.git(directory, "commit", "--quiet", "-m", content)
        return self.git(directory, "rev-parse", "HEAD")

    def export(self):
        self.exports += 1
        directory = self.root / f"export-{self.exports}"
        return central_release.export_reviewed(self.checkout, directory), (directory / "file").read_text()

    def test_the_commit_of_the_checkout_is_exported(self):
        self.assertEqual(self.export(), (self.reviewed, "reviewed"))

    def test_the_recorded_bundle_is_built_from_the_reviewed_commit(self):
        """The real way from the checkout to the record. Only GnuPG, the Gradle build and Central are stand-ins."""
        (self.public / "verify_packaging.py").write_text(
            "import pathlib, sys\n"
            "maven = pathlib.Path(sys.argv[sys.argv.index('--output') + 1]) / 'maven'\n"
            "maven.mkdir(parents=True)\n"
            "(maven / 'built').write_text(pathlib.Path(__file__).with_name('file').read_text())\n")
        self.git(self.public, "add", "verify_packaging.py")
        reviewed = self.commit(self.public, "to be published")
        self.git(self.checkout, "pull", "--quiet")
        self.commit(self.public, "later again")
        tools = self.root / "tools"
        tools.mkdir()
        (tools / "gpg").write_text(f"#!/bin/sh\necho 'fpr:::::::::{KEY}:'\n")
        (tools / "gpg").chmod(0o755)

        def pack(repository, version, key, workspace):
            self.assertEqual((version, key), (VERSION, KEY))
            (workspace / "repository").mkdir()
            with zipfile.ZipFile(workspace / "bundle.zip", "w") as archive:
                archive.write(repository / "built", "built")

        state = self.root / "state"
        central = mock.Mock(is_published=lambda *_: False)
        release = Release(VERSION, state, central, say=lambda _: None)
        release.directory.mkdir(parents=True)
        with mock.patch.dict(os.environ, PATH=f"{tools}:{os.environ['PATH']}"), \
                mock.patch.object(central_files, "create_bundle", pack):
            release.prepare(KEY, lambda workspace: central_release.build_bundle(
                self.checkout, VERSION, KEY, "gradle", workspace))
        record, bundle = release.current(), state / VERSION / "attempt-1/bundle.zip"
        self.assertEqual((record["commit"], record["sha256"]), (reviewed, central_files.digest(bundle)))
        self.assertEqual(record["files"], {"built": hashlib.sha256(b"to be published").hexdigest()})
        self.assertEqual(sorted(path.name for path in bundle.parent.iterdir()), ["bundle.zip", "record.json"])

    def test_changes_and_unreviewed_commits_are_refused(self):
        self.commit(self.checkout, "not reviewed")
        with self.assertRaisesRegex(Stop, "was never the state of main"):
            self.export()
        (self.checkout / "other").touch()
        with self.assertRaisesRegex(Stop, "has changes"):
            self.export()

    def test_a_commit_inside_a_merged_branch_is_refused(self):
        self.git(self.public, "checkout", "--quiet", "-b", "branch")
        inside = self.commit(self.public, "half done")
        self.commit(self.public, "done")
        self.git(self.public, "checkout", "--quiet", "main")
        self.git(self.public, "merge", "--quiet", "--no-ff", "-m", "merge", "branch")
        merged = self.git(self.public, "rev-parse", "HEAD")
        self.git(self.checkout, "fetch", "--quiet", "origin")
        self.git(self.checkout, "checkout", "--quiet", inside)
        with self.assertRaisesRegex(Stop, "was never the state of main"):
            self.export()
        self.git(self.checkout, "checkout", "--quiet", merged)
        self.assertEqual(self.export(), (merged, "done"))

    def test_git_settings_cannot_replace_the_commit_or_its_files(self):
        fork = self.root / "fork"
        self.git(self.root, "clone", "--quiet", str(self.public), str(fork))
        local = self.commit(fork, "not reviewed")
        self.git(self.checkout, "fetch", "--quiet", str(fork))
        attributes = self.root / "git" / "attributes"
        attributes.parent.mkdir()
        attributes.write_text("file export-ignore\n")
        settings = self.root / "gitconfig"
        settings.write_text(f'[url "{fork}"]\n\tinsteadOf = {self.public}\n')
        environment = {**os.environ, "GIT_CONFIG_GLOBAL": str(settings), "XDG_CONFIG_HOME": str(self.root)}
        environment.update((name, value) for name, value in central_release.GIT.items() if name.startswith("GIT_"))
        with mock.patch.object(central_release, "GIT", environment):
            self.git(self.checkout, "replace", self.reviewed, local)
            (self.checkout / ".git/info/attributes").write_text("file export-ignore\n")
            # Git now shows the files of the other commit, so the checkout seems to have changes.
            with self.assertRaisesRegex(Stop, "has changes"):
                self.export()
            self.git(self.checkout, "replace", "-d", self.reviewed)
            self.assertEqual(self.export(), (self.reviewed, "reviewed"))
            self.git(self.checkout, "checkout", "--quiet", local)
            with self.assertRaisesRegex(Stop, "was never the state of main"):
                self.export()

    def test_the_maintainers_git_variables_are_not_passed_on(self):
        code = "import central_release; print(sorted(n for n in central_release.GIT if n.startswith('GIT_')))"
        names = subprocess.check_output([sys.executable, "-c", code], text=True, cwd=Path(__file__).parent,
                                        env={**os.environ, "GIT_DIR": "/elsewhere", "GIT_CONFIG_COUNT": "1"})
        self.assertEqual(names.strip(), "['GIT_ATTR_NOSYSTEM', 'GIT_CONFIG_GLOBAL', 'GIT_CONFIG_NOSYSTEM']")


if __name__ == "__main__":
    unittest.main()
