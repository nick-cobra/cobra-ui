# Trial: slow stacked presentations on iOS 27

Issue [#148](https://github.com/nick-cobra/cobra-ui/issues/148). Tested on 2 January 2027.

**Result: `UIKit alone does it`.**

Plain UIKit, with no Cobra UI and no Compose, reproduced the slow/hung `UIAlertController` opening past the 5-second threshold: with the host app's window left visible behind the test window it stayed stuck with `isBeingPresented == true` in 5 of 5 runs; with the host window hidden it stayed stuck with `isBeingPresented == true` on opening #60 in the preliminary run (> 25.00 s) and timed out after 30.00 s on opening #108 in the final 120-opening paired run (state logging on timeout was added in the subsequent commit).

## Setup

- iPhone 18 Pro simulator, iOS 27.2 (`24B8117`), Xcode 27.3, on the same Mac back-to-back in a single `xcodebuild test` run.
- `PackagingConsumerTests` target:
  - **UIKit only** (`PlainStackedPresentationTests`): imports only `UIKit` and `XCTest` (no Cobra UI and no Compose). Repeats an alert over an alert, then an alert over a page sheet, in turn. 30 cycles = **120 openings**.
  - **Library** (`StackedDismissalTests`): repeats `testClosingTheLowerAlertPresentsTheUpperOneAgainOnce`, `testClosingBelowAnAlertKeepsTheSheetOverIt` and `testClosingBelowAnAlertAndAFullScreenFlowKeepsBothInTheirOrder`, in turn. 7 cycles = **126 openings** (63 alerts, 49 sheets, 14 full-screen flows).
- An **opening** is one presented controller, from the `present(_:animated:completion:)` call until `isBeingPresented` is `false`. An opening is **slow** when that takes more than 5 seconds.
- During each test mount, the host app's background `UIWindow` is hidden (`isHidden = true`) and restored on teardown, so both runs complete 100+ openings without hitting the two-window hang recorded below.
- In `PlainStackedPresentationTests`, each opening has a 30-second cap so a stuck transition is recorded as slow/timed out, its window is replaced, and the remaining openings still run.

## Final paired results (host window hidden)

| Run | Openings | Slow (> 5 s) | Timed out (> 30 s) | Longest opening | Longest completed opening |
| --- | ---: | ---: | ---: | ---: | ---: |
| UIKit only (`PlainStackedPresentationTests`) | 120 | 1 | 1 | 30.00 s (opening #108, `alert`) | 2.80 s |
| Library (`StackedDismissalTests`) | 126 (112 alert/sheet, 14 full-screen) | 0 | 0 | 0.72 s | 0.72 s |

## Earlier diagnostic observations on the same simulator

- **Preliminary run with host window hidden**: `PlainStackedPresentationTests` hung on opening #60 (`alert`, `isBeingPresented == true`, `hasPresenter == true` after 25.00 s). `StackedDismissalTests` completed all 126 openings with 0 slow openings and a longest opening of 0.85 s.
- **Post-review harness verification run (UIKit only, host window hidden, `e634339`)**: `PlainStackedPresentationTests` completed 120 openings with 0 slow openings, 0 timeouts, 0 dismissal timeouts and a longest opening of 0.54 s, confirming the hidden-window hang is intermittent.
- **Host window left visible behind the test's fresh `UIWindow`** (the previous `StackedDismissalTests.mount()` pattern): in 5 of 5 consecutive runs, animated `UIAlertController` presentations on the fresh window stayed stuck with `isBeingPresented == true`, `transitionCoordinator != nil` and no completion callback (10 s–45 s+).
  - In controlled back-to-back checks (`E1` fresh window with host window hidden; `E2` reusing the scene key window), all 24 of 24 openings completed in 0.42 s–0.58 s.
  - Ninety seconds later, running without hiding the host window immediately hung again on opening #2 in both `PlainStackedPresentationTests` (> 25 s) and `StackedDismissalTests` (> 45 s, `longest pause 0.026 s`).
- These two runs exercise different presentation sequences, so the results prove observed UIKit reproduction rather than the internal UIKit root cause or a frequency comparison against the earlier iOS 27.0 table in #148.

## Action taken (AC3)

- Changed the default opening wait in `StackedDismissalTests.settles` and `StackedDismissalTests.eventually` from 8 seconds to **20 seconds** (and `testASheetKeepsItsTextWhileUIKitIsSlowToDetachIt` from `8 + 3 * late` to `20 + 3 * late`), each commented with `#148`.
- Updated `StackedDismissalTests.mount` and `PlainStackedPresentationTests` to temporarily hide existing visible scene windows during each test and restore them on teardown, preventing the repeatable two-window hang on iOS 27.2.
- Added `testASheetThatNeverArrivesStillFailsAfterThe20SecondWait`, which suppresses `present(_:animated:completion:)` via `PresentationRequests.shared.blockPresentations` and verifies with strict `XCTExpectFailure` that `settles(["Sheet"])` still fails after waiting at least 20 seconds.
- No library code or sample app screens were changed.
