# Trial: native glass buttons over scrolling Compose content

Issue [#38](https://github.com/nick-cobra/cobra-ui/issues/38), phase 1 of [#35](https://github.com/nick-cobra/cobra-ui/issues/35). Tested on 22 December 2026.

**Overall result: glass, with one accepted limit.** On a busy Mac, the button in a fast-scrolling list can be out of place for a frame or two.

**Chosen configuration: B**, with the `UIButton.Configuration.glass()` style:

```kotlin
UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(), // default delay
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)
```

B met all five conditions for both buttons, and no other configuration did. In 24 final recordings, the button was never more than 0.67 points from its place. In 6 of 22 earlier recordings, made with a debug build on a busier Mac, it was, for one or two frames each. The maintainer accepted that limit on 22 December 2026, because the likely cause is in Compose's rendering and not in the button. The second round, with filled buttons, was not needed.

## Setup

- iPhone 18 Pro simulator, iOS 27.0, Xcode 27.3, Compose Multiplatform 1.13.0, Kotlin 2.4.20.
- A full-screen Compose list of 40 rows, each 96 points high, in four strong colours. Two `UIButton`s, each 48 points high, are placed over it. **Fixed** stays still in the start half of the page, below **Close trial**. **In a row** is in the end half of row 6. The halves keep the three controls apart at every width, because an overlaid button that crosses another one covers it.
- Every row label has a contrast of at least 4.5:1 with its row: black on yellow, white on the other colours.
- The tests also ran on iPhone 17 Pro and iPhone SE (3rd generation) simulators with iOS 26.5, and an iOS 18.6 simulator for the missing entry.
- To open the page, choose **Show glass button trial** in the packaging sample's Gallery on iOS 26 or later.

## Results

All four configurations set `isNativeAccessibilityEnabled = true` and use the glass style.

| Condition | A: beneath, cooperative | B: overlay, cooperative | C: beneath, non-cooperative | D: overlay, non-cooperative |
| --- | --- | --- | --- | --- |
| 1. Glass shows the rows moving, light and dark | **Fail** | Pass | **Fail** | Pass |
| 2. One tap adds one, both buttons | Pass | Pass | Pass | Pass |
| 3. A drag from the button in the row scrolls and does not tap | Pass | Pass | **Fail** | **Fail** |
| 4. The button stays with its row, within 2 points, in every frame of a fling | Pass: 0.67 pt | Pass: 0.67 pt. **On a busy Mac, 6 of 22 earlier recordings: up to 42.00 pt, accepted** | Pass: 0.33 pt | Pass: 0.67 pt |
| 5. One accessible button for each control, with its label | Pass | Pass | Pass | Pass |
| **Chosen** | No | **Yes** | No | No |

- **Condition 1:** without the overlay, both buttons show as an opaque rectangle, white in light and black in dark. With the overlay, the row colours show through the glass and change as the list moves.
- **Condition 4:** the number is the largest offset in the final recordings, 12 of B and 4 each of A, C and D. One screen pixel is 0.33 points.
- **Condition 3:** with `NonCooperative`, the list did not move and the count stayed at zero.

## How each condition was checked

- **Conditions 2, 3 and 5:** `PackagingGlassTrialTests`, run once for each configuration. The committed test covers B. It lists every button on the page, so an extra or unlabelled one fails it.
- **Condition 1:** screen recordings of the page in light and dark.
- **Condition 4:** measured in every frame of the same recordings, for one fling up and one fling back.

### Measuring condition 4

**Every picture is recorded.** The simulator's recorder writes a frame only when the screen changes, so a pause in a recording can be a still screen or a missed picture. For the final recordings, a copy of the page showed a number in black and white blocks at the bottom edge. Compose raised the number with every frame it drew, so the screen changed all the time. Nothing else on the page was different. A fling is **continuous** when each frame follows the one before within 20 ms and no number is skipped. The screen shows 60 pictures a second, so no picture can be missing from it.

**Finding the button.** A script compares a strip of the screen that crosses the button with the row colour at the left edge, at every height. They differ only where the button is. The first and last differing pixels are the button's top and bottom, wherever it is: in its row, across a boundary or in another row.

**Finding the row.** The coloured rows at the left edge give the position of the rows in the same frame. Row 6 is recognised by its label. While **Close trial** covers the label, the script follows the row from the frame before. The offset is the distance between the button and its place in row 6, whatever its size. A frame counts as "missing" when at least 3 points of the button's place are on the screen and no button is found at any height. In the final recordings, the whole of its place was on the screen in every frame. When the button was painted out of four frames on purpose, the script reported those four.

**Final recordings.** The framework was a release build. The load average was between 8 and 103 on 18 cores when each recording started, and below 24 for all but the first.

| | B, 12 recordings | A, C and D, 12 recordings |
| --- | --- | --- |
| Frames measured | 4,383 | 4,230 |
| Recordings with an offset over 2 points | 0 | 0 |
| Largest offset | 0.67 pt | 0.67 pt |
| Frames without the button | 0 | 0 |
| Continuous flings in light | 7 of 12 | 9 of 12 |
| Continuous flings in dark | 4 of 12 | 7 of 12 |

The continuous flings are the proof for condition 4. Each configuration has at least one in light and one in dark. The other flings have gaps, so they show only the frames that were recorded.

The page was also recorded 18 times without the number, and 7 times with a debug build. In those 25 recordings, too, the largest offset was 0.67 points and the button was in every frame.

### Earlier recordings

The first ten recordings, which include every configuration, had a largest offset of 0.33 to 0.67 points. They were measured with an earlier script that looked for the button inside its row only.

An earlier layout of the page was then recorded 22 more times with B and a debug build, on a Mac that was also running other builds. The final script measured them again. The button was in every recorded frame, and more than 2 points from its place in 6 recordings, for one or two frames each. The largest offset was in one frame of one recording. The earlier script measured 41.67 points there, and the final script measures 42.00 in the same frame. The accepted limit first said 41.67. The maintainer accepted 42.00 on 23 December 2026. The two scripts place the button's soft edge about a pixel apart, and one pixel is 0.33 points, so both numbers describe the same result. In another recording, the earlier script gave 19.00 points and the final one gives 22.67, because the earlier one could not see the part of the button outside its row. These recordings have gaps.

An instrumented copy of the page was recorded three times. One of those recordings had an offset of 15 points in two frames. The copy showed two things:

- Compose itself drew 54 and 44 frames late in two runs. The recorder lost few frames.
- Compose 1.13.0 sometimes committed the button's new position while its surface still held a different frame of the list, usually for about 1 ms. If the system draws the screen at that moment, the button and its row come from different frames.

The second is the likely cause of the offset. It was not confirmed with another version of Compose. All offsets over 2 points came from runs that ended at a load average of 32 to 191. The final recordings had none. This suggests that a busy Mac brings the offset out. It does not show that the offset cannot happen on a device.

## What phase 2 should know

- **The button can leave its row for a frame or two while the list scrolls fast.** This was seen only on a busy Mac. The likely cause is in Compose's rendering, so the button's own code is not expected to prevent it. The guide must say so.
- **Holding before dragging does not scroll.** In B, a drag that began after a 0.05 or 0.1 second hold scrolled the list. After a 0.3 or 0.6 second hold, the button kept the touch: the list did not move and the count did not change. Condition 3 was judged with a drag that moves at once.
- **An overlaid button draws above all Compose content on the page.** In the first layout, the button in the row covered the Compose **Close trial** button when it scrolled underneath. A Compose header or bar over the list would be covered in the same way. Since #221 the library cuts its controls off at the end of their scroll area, so a header or bar beside the list covers them. The buttons of this trial do not have that.
- This was a simulator trial. It does not measure performance or touch on a physical iPhone.
