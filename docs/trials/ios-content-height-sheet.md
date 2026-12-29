# Trial: iOS sheets that fit their content

Issue [#181](https://github.com/nick-cobra/cobra-ui/issues/181). Tested on 29 December 2026.

**Recommendation: build.** Every case passed on every device in the table. At rest, the sheet was as high as its content, bars and safe area, with no measurable difference.

![iPhone with iOS 27: three rows, five rows, the largest text size, a field with the keyboard, the end of 40 rows, a sheet with Close, a short step and a long step](ios-content-height-sheet/iphone-27.png)

iPhone with iOS 27, from left to right: three rows (C1), five rows (C2), the largest text size (C3), a field with the keyboard (C4), the end of 40 rows (C5), a sheet with Close (C6), a short step and a long step (C7).

## Setup

| Device | System | Cases |
| --- | --- | --- |
| iPhone 18 Pro simulator | iOS 27.2 | C1–C7 |
| iPhone 16 Pro simulator | iOS 18.6 | C1–C7 |
| iPad Pro 13-inch (M4) simulator, full screen, upright | iPadOS 27.2 | C1, C2, C4, C5 |
| iPhone Duo simulator, open | iOS 27.2 | C1, C2, C4, C5 |

Xcode 27.3, Compose Multiplatform 1.13.0, Kotlin 2.4.20, debug build.

**Not tested:** iOS 16, 17 and 26, and a physical iPhone.

The trial code is in [trial.patch](ios-content-height-sheet/trial.patch). It is not applied. It changes the library's internal sheet code and adds a page and UI tests to the sample. It works like this:

- UIKit gets one custom detent (`customDetentWithIdentifier`, iOS 16 and later) in place of medium or large.
- A Compose layout measures the content with the most height that a sheet can have there, whatever height the sheet has now. The detent answers with that height and the bar above it. UIKit adds the safe area at the bottom, and the content stays above it, also when it scrolls.
- When the content needs another height, the sheet asks UIKit for the detent again, inside `animateChanges`.

### Run it again

The patch applies to commit `a42d6cb9`.

```bash
git checkout a42d6cb9
git apply trial.patch   # a copy of the file above
xcodebuild test -project samples/packaging/ios/PackagingApp.xcodeproj -scheme PackagingApp \
  -destination 'platform=iOS Simulator,name=<simulator>' \
  -only-testing:PackagingUITests/ContentHeightTrialUITests \
  -skip-testing:PackagingUITests/ContentHeightTrialUITests/testC3TextSize
```

**C3 runs on its own,** because the text size is changed from outside. Start it with the normal text size:

```bash
xcrun simctl ui <simulator> content_size large
xcodebuild test -project samples/packaging/ios/PackagingApp.xcodeproj -scheme PackagingApp \
  -destination 'platform=iOS Simulator,name=<simulator>' \
  -only-testing:PackagingUITests/ContentHeightTrialUITests/testC3TextSize
```

When it has measured the sheet, it prints `READY: change the text size now` and waits up to a minute. Then, in another terminal and on the same simulator:

```bash
xcrun simctl ui <simulator> content_size accessibility-extra-extra-extra-large
```

After the test, and before any other case, put the size back:

```bash
xcrun simctl ui <simulator> content_size large
```

On the open iPhone Duo and the iPad, run only the tests of C1, C2, C4 and C5.

**Read the heights.** Each test starts the app once, and each start writes a file of its own with a unique name, so no case replaces another. If the file cannot be made, the page says so and shows no buttons, and the test fails. A line in the file names the button that was tapped, such as `Open Rows`, so the case can be told from it:

```bash
ls "$(xcrun simctl get_app_container <simulator> cobra.sample data)"/Documents/heights-*.csv
```

**Record the opening.** Start this before the test and stop it with Control-C afterwards. The inner screen of an open Duo needs `--display=3`:

```bash
xcrun simctl io <simulator> recordVideo --codec h264 opening.mp4
```

## Results

| Case | iPhone, iOS 27 | iPhone, iOS 18.6 | iPad, iPadOS 27 | iPhone Duo, open, iOS 27 |
| --- | --- | --- | --- | --- |
| C1 Open with three rows | Passed | Passed | Passed | Passed |
| C2 Add and remove rows | Passed | Passed | Passed | Passed |
| C3 Largest text size while open | Passed | Passed | Not run: not in the ticket | Not run: not in the ticket |
| C4 Field above the keyboard | Passed | Passed | Passed | Passed |
| C5 Content higher than the screen | Passed | Passed | Passed | Passed |
| C6 Close, `dismissGuarded`, `holdDetent` | Passed | Passed | Not run: not in the ticket | Not run: not in the ticket |
| C7 Short step, long step and back | Passed | Passed | Not run: not in the ticket | Not run: not in the ticket |

No case failed.

### Measured heights

All numbers are points, read at rest. **Sheet** is the sum of the columns before it in every row, to the 0.01 points that the trial writes.

| Case | Device | Buttons | Rows | Grabber space | Bar | Safe area | Sheet |
| --- | --- | --- | --- | --- | --- | --- | --- |
| C1 three rows | Both iPhones, Duo | 48 | 147 | 20 | 0 | 34 | 249 |
| | iPad | 48 | 147 | 20 | 0 | 0 | 215 |
| C2 five rows | Both iPhones, Duo | 48 | 245 | 20 | 0 | 34 | 347 |
| | iPad | 48 | 245 | 20 | 0 | 0 | 313 |
| C2 two rows | Both iPhones, Duo | 48 | 98 | 20 | 0 | 34 | 200 |
| | iPad | 48 | 98 | 20 | 0 | 0 | 166 |
| C3 three rows, largest text | Both iPhones | 52 | 205 | 20 | 0 | 34 | 311 |
| C7 short step, before and after the long one | iPhone, iOS 27 | 48 | 98 | 0 | 70 | 34 | 250 |
| | iPhone, iOS 18.6 | 48 | 98 | 0 | 56 | 34 | 236 |
| C7 long step | iPhone, iOS 27 | 0 | 441 | 0 | 70 | 34 | 545 |
| | iPhone, iOS 18.6 | 0 | 441 | 0 | 56 | 34 | 531 |

The sheets of C1, C2 and C3 also have the buttons Add and Remove above the rows, and the short step has Next. They are part of the content.

In C5 the content does not fit, so the sheet is lower than the sum. It is compared with an ordinary `NativeSheet` with the large detent, opened on the same page. The numbers are the same for the rows in a `Column` and in a `LazyColumn`.

| C5 | iPhone, iOS 27 | iPhone, iOS 18.6 | iPad | iPhone Duo, open |
| --- | --- | --- | --- | --- |
| Rows, all 40 | 1,960 | 1,960 | 1,960 | 1,960 |
| Grabber space | 20 | 20 | 20 | 20 |
| Bar | 0 | 0 | 0 | 0 |
| Safe area | 34 | 34 | 0 | 34 |
| Sum: the height it would need | 2,014 | 2,014 | 1,980 | 2,014 |
| **Sheet** | **812** | **802** | **660** | **661** |
| Ordinary large sheet | 812 | 802 | 660 | 661 |
| Where the list ends, from the top of the sheet | 778 | 768 | 660 | 627 |

The list ends at the safe area: its last line is the sheet without the 34 points of the safe area on the iPhones and the Duo.

### How each number was read

- **Buttons** and **Rows:** the heights that Compose gave these two parts of the content.
- **Content**, which decides the height of the sheet: the height that the Compose layout got for all of it, the buttons and the rows together. It measures them with a limit that does not depend on the present height of the sheet, so it is not the area that the sheet gives to Compose. The trial writes it together with the grabber space.
- **Rows in C5:** the height of all rows without any limit. In the `Column` it is measured below the scroll, where Compose sets no limit. A `LazyColumn` never has all rows at once, so the trial adds up the heights of the 40 rows while the test scrolls.
- **Grabber space:** the 20 points that `NativeSheet` keeps free above its content today. Steps have none.
- **Bar:** the lower edge of the navigation bar with Close or Back.
- **Safe area:** the bottom safe area of the sheet's view.
- **Sheet:** the height of the `frame` of the UIKit view that is presented: the Compose controller's view, or the navigation controller's when there is a bar. On iOS 27 UIKit draws a sheet that is not large a little smaller, with space around it. It does this outside that view: the view's `frame` and `bounds` had the same height in every line of every case.

The trial reads all of them in every frame that the display shows, and writes a line when one changed.

## What each case showed

**C1.** The height of the sheet's view was final from the first frame, and the sheet moved up once. The frame log says so for every device, and a recording of each device shows no second change of height. One picture every 0.1 seconds, in this order: iPhone with iOS 27, iPhone with iOS 18.6, iPad, open iPhone Duo.

![Opening on iOS 27, nine pictures 0.1 seconds apart. The sheet moves up and then stays](ios-content-height-sheet/opening-27.png)

![Opening on iOS 18.6, nine pictures 0.1 seconds apart. The sheet moves up and then stays](ios-content-height-sheet/opening-18.png)

![Opening on iPad, eight pictures 0.1 seconds apart. The sheet moves up and then stays](ios-content-height-sheet/opening-ipad.png)

![Opening on an open iPhone Duo, eight pictures 0.1 seconds apart. The sheet moves up and then stays](ios-content-height-sheet/opening-duo.png)

**C2 and C3.** The sheet moves to its new height in one animation of about half a second.

**C4.** The whole field was above the keyboard, and UIKit moved the sheet up for it. While the keyboard is open, UIKit makes the sheet's view higher on the iPhones, because part of it is behind the keyboard. The height returns when the keyboard closes:

| Sheet | iPhones and Duo | iPad |
| --- | --- | --- |
| Before the keyboard | 290.33 | 256.5 |
| Keyboard closed, nothing typed | 290.33 | 256.5 |
| Keyboard opened again, a word typed, closed | 289 | 255 |

The last row differs because the content did: the Material field needs 1.33 points less (1.5 on iPad) with text in it. For the same reason the sheet with the empty field grew by that much in the first two or three frames of the opening, as part of the opening movement.

**C5.** Both kinds of list scrolled to row 40, and all of it was inside the list and above the safe area. The list clips a row that it does not wholly show. The test waits until nothing of row 40 is clipped.

A first version of the trial let the list use the safe area, so row 40 was partly behind the home indicator at the end. An ordinary large sheet leaves that area to the app. A sheet that fits its content has to keep it free, because UIKit adds it below the content.

**C6.** Close closed the sheet, with one call of `onDismissRequest`. With `dismissGuarded` and with `holdDetent`, Close was disabled and a swipe down did not close the sheet. Without them, both worked again. From left to right, on iOS 27 and then on iOS 18.6: the sheet as it opened; with `dismissGuarded`, after a swipe down; with `holdDetent`, after a swipe down. "Closed 0" behind the sheet counts the calls of `onDismissRequest`. On iOS 18.6 a disabled Close looks almost like an enabled one, so the test also reads that it is disabled, before and after the swipe.

![C6 on iOS 27 and iOS 18.6: the sheet as it opened, guarded after a swipe down, and held after a swipe down. In the last two of each, the sheet is still open](ios-content-height-sheet/close-rules.png)

**C7.** Going forward, the sheet grows together with the push. Going back, it shrinks only after UIKit has finished the pop, about half a second later. Until then the short step stands in the high sheet.

**iPad.** A sheet that is lower than the large one keeps the lower edge of the large one. So it is not in the middle of the screen. This is what UIKit does with a custom detent.

![iPad: three rows, five rows, a field with the keyboard, the end of 40 rows](ios-content-height-sheet/ipad-27.png)

![iPhone Duo, open: three rows, five rows, a field with the keyboard, the end of 40 rows](ios-content-height-sheet/duo-27.png)

![iPhone with iOS 18.6, the same cases as in the first picture](ios-content-height-sheet/iphone-18.png)

## Recommendation

**Build.** C1 to C7 passed on every device they were meant for.

### Proposed API

One new type, and one overload each for `NativeSheet` and `NativeStepSheet`:

```kotlin
/** The sheet is as high as its content, up to the height of a large sheet. It follows when the content changes. */
public class NativeSheetContentHeight(
    public val showsGrabber: Boolean = true,
)

NativeSheet(contentHeight = NativeSheetContentHeight(), onDismissRequest = close) { ... }
NativeStepSheet(contentHeight = NativeSheetContentHeight(), steps = steps, ...) { ... }
```

`contentHeight` is a required first parameter. It replaces `detent` or `presentation`, and the other parameters stay as they are. `NativeSheetDetent` and `NativeStepPresentation` get no new entry, so an app's `when` over all entries still compiles. The present functions keep their behaviour.

The trial did not change the grabber: it was always there. `showsGrabber` is proposed only to match #98.

### With dragging between medium and large (#98)

The two fit next to each other, and nothing here changes the approved design of [#98](https://github.com/nick-cobra/cobra-ui/issues/98). It adds overloads with `resizing`, this one adds overloads with `contentHeight`, and a call can have only one of them. A sheet with `resizing` has two heights to drag between. A sheet with `contentHeight` has one, so a drag can only close it, and `holdDetent` only has to refuse that, as with one detent today. A sheet that opens at its content and can be dragged to large is not proposed and was not tried.

### To settle when it is built

- **Going back in a step sheet:** try to shrink the sheet together with the pop (C7).
- **The safe area at the bottom:** the sheet keeps it free, so an app's content must not add it again. The guide should say so, because an ordinary iOS sheet leaves it to the app.
- **Content that fills the height it gets,** such as `fillMaxSize()`, asks for all of it, so the sheet should become as high as a large one. The guide should say so. It was not tried.
- **Not tried either:** `NativeSheetBackground.SystemMaterial`, turning the device, folding a Duo or resizing a window while the sheet is open, content that changes while the keyboard is open, and VoiceOver.
- **iOS 16, 17 and 26 and a physical iPhone** need a check before release.
