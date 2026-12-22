# Trial: native glass buttons over scrolling Compose content

Issue [#38](https://github.com/nick-cobra/cobra-ui/issues/38), phase 1 of [#35](https://github.com/nick-cobra/cobra-ui/issues/35). Tested on 22 December 2026.

**Overall result: glass, with one accepted limit.** In a fast-scrolling list, the button can be out of place for a frame or two.

**Chosen configuration: B**, with the `UIButton.Configuration.glass()` style:

```kotlin
UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(), // default delay
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)
```

B met conditions 1, 2, 3 and 5 for both buttons, and no other configuration did. It met condition 4 with an accepted limit. In all 12 recordings of the final page, the button was in place in every recorded frame. In 6 of 22 earlier recordings, made with a debug build on a busier Mac, it was not. The maintainer accepted that limit on 22 December 2026, because the likely cause is in Compose's rendering and not in the button. The second round, with filled buttons, was not needed.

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
| 4. The button stays with its row, within 2 points, in every recorded frame | 0.67 pt in the recorded frames, which have gaps | **Pass, with the accepted limit:** 0.67 pt in the 12 final recordings, up to 41.67 pt in 6 of 22 earlier ones | 0.67 pt in the recorded frames, which have gaps | 0.67 pt in the recorded frames, which have gaps |
| 5. One accessible button for each control, with its label | Pass | Pass | Pass | Pass |
| **Chosen** | No | **Yes** | No | No |

- **Condition 1:** without the overlay, both buttons show as an opaque rectangle, white in light and black in dark. With the overlay, the row colours show through the glass and change as the list moves.
- **Condition 4:** the number is the largest offset in the final recordings: 12 of B, and 2 each of A, C and D. One screen pixel is 0.33 points. [Gaps in the recordings](#measuring-condition-4) are described below.
- **Condition 3:** with `NonCooperative`, the list did not move and the count stayed at zero.

## How each condition was checked

- **Conditions 2, 3 and 5:** `PackagingGlassTrialTests`, run once for each configuration. The committed test covers B. It lists every button on the page, so an extra or unlabelled one fails it.
- **Condition 1:** screen recordings of the page in light and dark.
- **Condition 4:** measured in every frame of the same recordings, for one fling up and one fling back.

### Measuring condition 4

**Finding the button.** A script compares a strip of the screen that crosses the button with the row colour at the left edge, at every height. They differ only where the button is. The first and last differing pixels are the button's top and bottom, wherever it is: in its row, across a boundary or in another row. The row's own position does not limit the search.

**Finding the row.** The positions of the coloured rows at the left edge give the place of row 6 in the same frame. The colours repeat every 384 points, so an offset of up to 192 points can be measured. A frame counts as "missing" when at least 16 points of the button's place are on the screen and no button is found at any height. The check found the button missing when it was painted out of four frames on purpose.

**Final recordings.** The page was recorded 12 times with B, 6 in light and 6 in dark, and twice each with A, C and D. The framework was a release build. The load average was between 8 and 24 on 18 cores when each recording started.

| | B, 12 recordings | A, C and D, 6 recordings |
| --- | --- | --- |
| Frames measured | 3,353 | 1,708 |
| Recordings with an offset over 2 points | 0 | 0 |
| Largest offset | 0.67 pt | 0.67 pt |
| Frames without the button | 0 | 0 |
| Flings without a long step (see below) | 20 of 24 | 6 of 12 |

**Gaps in the recordings.** The simulator's recorder writes a frame when the screen changes, up to 60 times a second. If it misses a picture, the row moves about twice as far as usual in one step. A script lists every such step: over 2 points, and more than 1.4 times the median of the nearest moving frames. A long step can also mean that the app itself skipped a frame. The recording cannot tell the two apart, so a fling with a long step proves nothing about the pictures between its frames.

For B, 20 of the 24 flings have no long step: 11 of 12 in light and 9 of 12 in dark. The other four are the first of `B-dark-1`, `B-dark-3` and `B-dark-4`, and the second of `B-light-6`. In five flings, all in light, every frame with over 2 points of movement also came within 20 ms. Every other fling has at least one such frame that came later. The button could have moved on its own during that time, and the recording would not show it. Steps of up to 2 points, at the slow end of a fling, are not checked.

So the final recordings show the button in place in every frame that was recorded. Without the accepted limit, they would not prove condition 4 in dark, because no dark fling is free of gaps. B passes condition 4 with that limit. The recordings of A, C and D have gaps too: neither fling in light for A, or in dark for D, is without a long step. Their results cover the recorded frames only. They do not change the choice, because A, C and D fail other conditions.

Seven recordings of a debug build were made first. More of their flings had gaps, so the page was recorded again with a release build. In those seven, too, the button was never more than 0.67 points out of place.

### Earlier recordings

The first ten recordings, which include every configuration, had a largest offset of 0.33 to 0.67 points. An earlier layout of the page was then recorded 22 more times with B and a debug build, on a Mac that was also running other builds. The script of that time looked for the button inside its row only. The button was present in every measured frame, and more than 2 points from its place in 6 recordings, for one or two frames each. The largest offset was 41.67 points.

An instrumented copy of the page showed two things:

- Compose itself drew 54 and 44 frames late in two runs. The recorder lost few frames.
- Compose 1.13.0 sometimes committed the button's new position while its surface still held a different frame of the list, usually for about 1 ms. If the system draws the screen at that moment, the button and its row come from different frames.

The second is the likely cause of the offset. It was not confirmed with another version of Compose. All offsets over 2 points came from runs that ended at a load average of 32 to 191. The final recordings, made at a lower load, had none, and neither did 7 recordings of a debug build at a load of 4 to 8. This suggests that a busy Mac brings the offset out. It does not show that the offset cannot happen on a device.

## What phase 2 should know

- **The button can leave its row for a frame or two while the list scrolls fast.** This was seen only on a heavily loaded Mac. The likely cause is in Compose's rendering, so the button's own code is not expected to prevent it. The guide must say so.
- **Holding before dragging does not scroll.** In B, a drag that began after a 0.05 or 0.1 second hold scrolled the list. After a 0.3 or 0.6 second hold, the button kept the touch: the list did not move and the count did not change. Condition 3 was judged with a drag that moves at once.
- **An overlaid button draws above all Compose content on the page.** In the first layout, the button in the row covered the Compose **Close trial** button when it scrolled underneath. A Compose header or bar over the list would be covered in the same way.
- This was a simulator trial. It does not measure performance or touch on a physical iPhone.
