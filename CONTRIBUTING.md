# Contributing to cobra-ui

Thank you for helping. This library accepts outside contributions under the
same review gates as changes from its maintainers.

## Before you start

- Find an issue labelled `ready-to-pickup`, or open an issue describing the
  change and wait for a maintainer to triage it. A pull request must close an
  issue in this repository that has been triaged as ready.
- Comment on the issue to say you are working on it.

## Your pull request

- Reference the issue with `Closes #N` and explain how the change meets each
  acceptance criterion.
- If you add a public component or parameter, mark it with the version that will bring it, as
  [the release guide](docs/releasing.md#mark-what-the-current-release-does-not-have) describes.
- Run `python3 -m unittest verify_packaging_test release_ref_test` locally. CI runs the same command on GitHub-hosted
  runners. It has read-only access and no secrets.
- `python3 run_ios_tests.py` runs the iOS simulator tests, which CI also runs on every pull request. It needs a Mac
  with Apple silicon and Xcode with an iOS simulator. After a change to that script, run
  `python3 -m unittest run_ios_tests_test`.

## Review and merge

- Collaborator pull requests from branches in this repository are reviewed by
  CobraHQ's private review service against the governing issue's acceptance
  criteria; `cobra-review` must pass on the latest commit.
- Outside-contributor and fork pull requests are not automatically reviewed yet;
  `cobra-review` stays `pending` ("outside contributions are not reviewed yet")
  until fork review is enabled in a future update.
- Pull requests merge by squash.

## Licence

By contributing, you agree that your contribution is licensed under the
[MIT licence](LICENSE).
