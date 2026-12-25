# AGENTS.md

`cobra-ui` is a CobraHQ open-source library. It is developed under CobraHQ's
library standard, with the same quality gates as CobraHQ itself. This file
tells humans and agents how a change reaches `main`, the
default branch.

## Gates on `main`

- Changes reach `main` only through a pull request. Force pushes and branch
  deletion are refused, and nobody can bypass the rules.
- Merge needs these required checks to pass on the pull request's exact head
  commit, with the branch up to date with `main`:
  - CI (`verify (ubuntu-latest)`, `verify (macos-latest)`), from GitHub Actions on GitHub-hosted runners;
  - `cobra-review`, from CobraHQ's private review service, which reviews the
    pull request against its governing issue's acceptance criteria.
- Pull requests merge by squash only, via CobraHQ's live-contract merge guard
  (`node scripts/oss/merge-library-pr.mjs <pr> --repo OWNER/NAME` from the CobraHQ control repository).
- Outside-contributor and fork pull requests currently stay `pending` under
  `cobra-review` ("outside contributions are not reviewed yet") until fork
  review is added.
- This library renders UI, so every pull request also needs the owner's
  approval of its current head, and a change to rendered UI attaches rendered
  evidence of each affected state to the pull request.

## Tickets and claims

- Every change starts from an issue in this repository. The issue holds the
  acceptance criteria the change must satisfy.
- An issue is ready for work only when readiness triage has labelled it
  `issue-triaged` and `ready-to-pickup`. `needs-input` or `blocked` means it is
  not ready.
- Before a collaborator starts work, the issue is claimed: the
  `in-development` label and a claim comment mark one implementer at a time.
  Do not start on an issue someone else has claimed.
- The pull request closes the issue with `Closes #N` and records who or what
  authored it (either CobraHQ's agent attribution envelope, or `Author: human`
  for a human collaborator pull request).

## Development

Run the tests with `python3 -m unittest verify_packaging_test release_ref_test` before pushing. CI runs the same command.
After a change to the publishing tools, also run `python3 -m unittest central_files_test central_release_test check_install_test`.

## Releases

Releases are tagged and recorded in `CHANGELOG.md`. Nothing is published to a
package registry automatically. Never run `central_release.py upload`, `publish` or `drop` without the owner's
explicit yes for that version.
