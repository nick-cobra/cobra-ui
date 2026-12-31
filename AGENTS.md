# AGENTS.md

`cobra-ui` is a CobraHQ open-source library. It is developed under CobraHQ's
library standard, with the same quality gates as CobraHQ itself. This file
tells humans and agents how a change reaches `main`, the
default branch.

## Gates on `main`

- Changes reach `main` only through a pull request. Force pushes and branch
  deletion are refused; GitHub's ruleset grants pull-request bypass only to the repository-admin
  role, and by policy only the repository owner may use it to force-merge a pull request in an
  emergency (agents never use it).
- Merge needs these required checks to pass on the pull request's exact head
  commit:
  - CI (`verify (macos-latest)`, `verify-ios-tests (macos-latest)`), from GitHub Actions on CobraHQ's own Macs. The
    `(macos-latest)` in the names is historical;
  - `cobra-review`, from CobraHQ's private review service, which reviews the
    pull request against its governing issue's acceptance criteria.
- Pull requests merge by squash only, via CobraHQ's live-contract merge guard
  (`pnpm oss:merge <pr> --repo nick-cobra/cobra-ui` from a clean CobraHQ control checkout).
- Pull requests from outside CobraHQ are not accepted. The repository's pull
  request setting is "Collaborators only", and it must stay so while CI runs on
  CobraHQ's own Macs. Anyone may open an issue.
- This library renders UI, so every pull request touching UI (any path not exempt under
  `nonUiPaths` for `nick-cobra/cobra-ui` in CobraHQ's `scripts/oss/libraries.json`) also needs the owner's
  approval of its current head (recorded after a clean `cobra-review` round), and a change to rendered UI attaches rendered
  evidence of each affected state to the pull request before review. Record approval from a
  clean CobraHQ control checkout with
  `pnpm oss:approve <pr> --repo nick-cobra/cobra-ui --run <run> --tool <tool> --model <model>`.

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
package registry automatically. Never run `central_release.py upload` or `publish` without the owner's
explicit yes for that version.
