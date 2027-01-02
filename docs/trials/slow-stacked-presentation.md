# Trial: slow stacked presentations on iOS 27

Issue [#148](https://github.com/nick-cobra/cobra-ui/issues/148). Tested on 2 January 2027.

**Result: `UIKit alone does it`.**

Plain UIKit, with no Cobra UI and no Compose, reproduced stalled `UIAlertController` openings past the 5-second slow threshold with observed `isBeingPresented == true` state:
- **Host window left visible behind the test's fresh `UIWindow`** (the previous `StackedDismissalTests.mount()` pattern): 5 of 5 consecutive runs stayed stuck with `isBeingPresented == true` and `transitionCoordinator != nil` (10 s–45 s+) and no completion callback.
- **Host window hidden during each test mount**: pure UIKit stayed stuck with logged `isBeingPresented == true, hasPresenter == true` on opening #60 (> 25.00 s) in the preliminary hidden-window run. In subsequent hidden-window runs, opening #108 timed out at 30.00 s on `de9b4af` (before state logging on timeout was added in `e634339`), while later runs completed cleanly — confirming the hidden-window stall is intermittent.

Across all hidden-window library runs (`336` qualifying alert/sheet openings and `42` separate full-screen flow openings), **0** library openings were slow (> 5 s).

## Setup

- iPhone 18 Pro simulator, iOS 27.2 (`24B8117`), Xcode 27.3, on the same Mac back-to-back in a single `xcodebuild test` run.
- `PackagingConsumerTests` target:
  - **UIKit only** (`PlainStackedPresentationTests`): imports only `UIKit` and `XCTest` (no Cobra UI and no Compose). Repeats an alert over an alert, then an alert over a page sheet, in turn. 30 cycles = **120 attempts**.
  - **Library** (`StackedDismissalTests`): repeats `testClosingTheLowerAlertPresentsTheUpperOneAgainOnce`, `testClosingBelowAnAlertKeepsTheSheetOverIt` and `testClosingBelowAnAlertAndAFullScreenFlowKeepsBothInTheirOrder`, in turn. 7 cycles = **112 qualifying alert/sheet openings** (63 alerts, 49 sheets) plus **14 full-screen flows** reported separately.
- Both 100+-opening measurement tests are gated behind `COBRA_RUN_STACKED_MEASUREMENT=1` (`TEST_RUNNER_COBRA_RUN_STACKED_MEASUREMENT=1` with `xcodebuild`) so ordinary test runs stay fast and do not flake on the UIKit stall.
- An **opening** is one presented controller, from the `present(_:animated:completion:)` call until `isBeingPresented` is `false`. An opening is **slow** when that takes more than 5 seconds.
- During each test mount, existing visible scene windows are hidden (`isHidden = true`), and the original key window is restored on teardown after unhiding them.
- Each opening has a 30-second cap anchored to its `present` call timestamp. Unfinished transitions are classified separately (`stalledInTransition`, `unattached`, `interrupted`, `refused`, `immediatelyDetached`) and never conflated with completed durations.

## Final paired run (with full outcome/state logging, host window hidden)

| Run | Qualifying openings | Slow (> 5 s) | Stalled / timed out (> 30 s) | Longest completed opening | Separate non-qualifying / other |
| --- | ---: | ---: | ---: | ---: | --- |
| UIKit only (`PlainStackedPresentationTests`) | 120 verified (120 completed) | 0 | 0 | 0.59 s | 0 unattached, 0 skipped upper, 0 dismiss timeouts |
| Library (`StackedDismissalTests`) | 112 verified (63 alerts, 49 sheets; 112 completed) | 0 | 0 | 0.64 s | 14 full-screen flows (max completed 0.59 s); 0 refused / detached / interrupted / aborted steps |

## Earlier paired and diagnostic runs on the same simulator

- **Earlier paired run (`de9b4af`, host window hidden)**:
  - UIKit only (`PlainStackedPresentationTests`): 120 attempts, 1 timed out at 30.00 s (opening #108, `alert`, censored at the 30.00 s timeout — state logging on timeout was added afterward in `e634339`), longest completed opening **2.80 s**.
  - Library (`StackedDismissalTests`): **112 qualifying alert/sheet openings** (63 alerts, 49 sheets), 0 slow (> 5 s), longest completed opening **0.72 s**; separate **14 full-screen flows** (0 slow; combined max across all 126 was also 0.72 s).
- **Preliminary run with host window hidden**: `PlainStackedPresentationTests` hung on opening #60 (`alert`, logged `isBeingPresented == true, hasPresenter == true` after 25.00 s). `StackedDismissalTests` completed all 126 openings (112 alert/sheet, 14 full-screen) with 0 slow openings and a combined maximum of 0.85 s.
- **Post-review UIKit-only verification run (`e634339`, host window hidden)**: `PlainStackedPresentationTests` completed 120 openings with 0 slow openings, 0 timeouts, 0 dismissal timeouts and a longest completed opening of 0.54 s.
- **Host window left visible behind the test's fresh `UIWindow`** (previous `StackedDismissalTests.mount()` pattern): in 5 of 5 consecutive runs, animated `UIAlertController` presentations on the fresh window stayed stuck with `isBeingPresented == true`, `transitionCoordinator != nil` and no completion callback (10 s–45 s+).
  - In controlled back-to-back checks (`E1` fresh window with host window hidden; `E2` reusing the scene key window), all 24 of 24 openings completed in 0.42 s–0.58 s.
  - Ninety seconds later, running without hiding the host window immediately hung again on opening #2 in both `PlainStackedPresentationTests` (> 25 s) and `StackedDismissalTests` (> 45 s, `longest pause 0.026 s`).
- The two paired runs exercise different presentation sequences, so the results prove observed UIKit reproduction rather than the internal UIKit root cause or a frequency comparison against the earlier iOS 27.0 table in #148.

## Action taken (AC3)

- Changed the default opening wait in `StackedDismissalTests.settles` and `StackedDismissalTests.eventually` from 8 seconds to **20 seconds** (and `testASheetKeepsItsTextWhileUIKitIsSlowToDetachIt` from `8 + 3 * late` to `20 + 3 * late`), each commented with `#148` distinguishing the ~9 s completed openings originally reported on iOS 27.0 from the stalled openings reproduced in plain UIKit on iOS 27.2.
- Updated `StackedDismissalTests.eventually` to record `XCTFail` immediately when the opening deadline expires (before any optional 20-second late-arrival observation).
- Updated `StackedDismissalTests.mount` and `PlainStackedPresentationTests` to temporarily hide existing visible scene windows during each test, and restore their visibility plus the original key window on teardown.
- Added `testASheetThatNeverArrivesStillFailsAfterThe20SecondWait`, which suppresses `present(_:animated:completion:)` via `PresentationRequests.shared.blockPresentations`, disables the extra late-arrival follow-up, and verifies with strict `XCTExpectFailure` (matching `"limit 20.00s"`, `"On screen: []"` and `"request Sheet"`) plus an explicit elapsed assertion (`>= 20 s`) that `settles(["Sheet"])` fails at the 20-second opening deadline (so regressing to 8 seconds fails the test).
- No library code or sample app screens were changed.
