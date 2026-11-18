"""Publish a missing release reference and verify its remote identity."""

import argparse
import re
import subprocess


def remote_commit(remote, ref):
    result = subprocess.check_output(
        ["git", "ls-remote", "--refs", "--", remote, ref], text=True
    )
    matches = [line.split("\t", 1)[0] for line in result.splitlines()
               if line.endswith(f"\t{ref}")]
    return matches[0] if matches else None


def require_match(ref, actual, expected):
    if actual != expected:
        raise SystemExit(f"conflicting remote ref {ref}: expected {expected}, found {actual}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("remote")
    parser.add_argument("ref")
    parser.add_argument("commit")
    args = parser.parse_args()
    if not re.fullmatch(r"refs/(?:heads/main|tags/(?:maven-)?v\d+\.\d+\.\d+)", args.ref):
        parser.error("use main, a source release tag, or a Maven release tag")
    if not re.fullmatch(r"[0-9a-f]{40}", args.commit):
        parser.error("use the full expected commit SHA")
    if subprocess.check_output(
        ["git", "cat-file", "-t", args.commit], text=True
    ).strip() != "commit":
        parser.error("the expected object must be a local Git commit")

    actual = remote_commit(args.remote, args.ref)
    if actual:
        require_match(args.ref, actual, args.commit)
        print(f"already published {args.ref} {actual}")
        return

    # The empty lease requires the remote ref to remain absent until creation.
    subprocess.run(
        [
            "git", "push", f"--force-with-lease={args.ref}:", "--", args.remote,
            f"{args.commit}:{args.ref}",
        ],
        check=False,
    )
    actual = remote_commit(args.remote, args.ref)
    if actual is None:
        raise SystemExit(f"remote ref {args.ref} is still missing after push; retry to reconcile")
    require_match(args.ref, actual, args.commit)
    print(f"published {args.ref} {actual}")


if __name__ == "__main__":
    main()
