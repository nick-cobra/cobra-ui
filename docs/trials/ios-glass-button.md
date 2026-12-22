# Trial: native glass buttons over scrolling Compose content

Issue [#38](https://github.com/nick-cobra/cobra-ui/issues/38), phase 1 of [#35](https://github.com/nick-cobra/cobra-ui/issues/35). Tested on 22 December 2026.

**Overall result: glass.**

**Chosen configuration: B**, with the `UIButton.Configuration.glass()` style:

```kotlin
UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(), // default delay
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)
```

B is the only configuration that met all five conditions for both buttons. The second round, with filled buttons, was not needed.

## Setup

- iPhone 18 Pro simulator, iOS 27.0, Xcode 27.3, Compose Multiplatform 1.13.0, Kotlin 2.4.20.
- A full-screen Compose list of 40 rows, each 96 points high, in four strong colours. One 200 × 48 point `UIButton` stays fixed over the list. The other is in row 6.
- To open the page, choose **Show glass button trial** in the packaging sample's Gallery on iOS 26 or later.

## Results

All four configurations set `isNativeAccessibilityEnabled = true` and use the glass style.

| Condition | A: beneath, cooperative | B: overlay, cooperative | C: beneath, non-cooperative | D: overlay, non-cooperative |
| --- | --- | --- | --- | --- |
| 1. Glass shows the rows moving, light and dark | **Fail** | Pass | **Fail** | Pass |
| 2. One tap adds one, both buttons | Pass | Pass | Pass | Pass |
| 3. A drag from the button in the row scrolls and does not tap | Pass | Pass | **Fail** | **Fail** |
| 4. The button stays with its row, within 2 points, in every recorded frame | Pass, 0.33 pt | Pass, 0.33 pt | Pass, 0.67 pt | Pass, 0.33 pt |
| 5. One accessible button for each control, with its label | Pass | Pass | Pass | Pass |
| **All five** | No | **Yes, chosen** | No | No |

- **Condition 1:** without the overlay, both buttons show as an opaque rectangle, white in light and black in dark. With the overlay, the row colours show through the glass and change as the list moves.
- **Condition 3:** with `NonCooperative`, the list did not move and the count stayed at zero.

## How each condition was checked

- **Conditions 2, 3 and 5:** `PackagingGlassTrialTests`, run once for each configuration. The committed test covers B.
- **Condition 1:** screen recordings of the page in light and dark.
- **Condition 4:** measured in the same recordings, for one fling up and one fling back. A script found the row by its colour at the left edge of the screen and the button by the pixels inside the row that differ from the row colour. It compared the gaps above and below the button with the gaps at rest, in every recorded frame. The button was present in every frame.

One screen pixel is 0.33 points. The list moved up to 26 to 31 points between frames, so a button that lagged by a single frame would be far outside the limit. The usual interval between frames was 16.7 ms, or 60 frames per second. In each recording, 9% to 20% of the intervals in which the row moved were longer than 20 ms. The longest in which it moved more than 1 point was 67 ms. There was no frame to measure in those gaps, so this result covers the recorded frames only. The first frame after each gap was within the same offset, so the button had not fallen behind. Their cause was not established; the Mac was also running other builds.

The recordings of the final page gave the same largest offset, 0.33 points, in light and in dark.

## What phase 2 should know

- **Holding before dragging does not scroll.** In B, a drag that began after a 0.05 or 0.1 second hold scrolled the list. After a 0.3 or 0.6 second hold, the button kept the touch: the list did not move and the count did not change. Condition 3 was judged with a drag that moves at once.
- **An overlaid button draws above all Compose content on the page.** In the first layout, the button in the row covered the Compose **Close trial** button when it scrolled underneath. A Compose header or bar over the list would be covered in the same way.
- This was a simulator trial. It does not measure performance or touch on a physical iPhone.
