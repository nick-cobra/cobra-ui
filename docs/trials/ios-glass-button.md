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

B met conditions 1, 2, 3 and 5 for both buttons, and no other configuration did. It met condition 4 in the first ten recordings, but not in 6 of 22 later ones. The maintainer accepted that limit on 22 December 2026, because the likely cause is in Compose's rendering and not in the button. The second round, with filled buttons, was not needed.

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
| 4. The button stays with its row, within 2 points, in every recorded frame | First recordings: 0.33 pt | First recordings: 0.33 pt. **Later recordings: up to 41.67 pt, accepted** | First recordings: 0.67 pt | First recordings: 0.33 pt |
| 5. One accessible button for each control, with its label | Pass | Pass | Pass | Pass |
| **Chosen** | No | **Yes** | No | No |

- **Condition 1:** without the overlay, both buttons show as an opaque rectangle, white in light and black in dark. With the overlay, the row colours show through the glass and change as the list moves.
- **Condition 4:** A, C and D were not recorded again, so their results cover only the first recordings.
- **Condition 3:** with `NonCooperative`, the list did not move and the count stayed at zero.

## How each condition was checked

- **Conditions 2, 3 and 5:** `PackagingGlassTrialTests`, run once for each configuration. The committed test covers B.
- **Condition 1:** screen recordings of the page in light and dark.
- **Condition 4:** measured in the same recordings, for one fling up and one fling back. A script found the row by its colour at the left edge of the screen and the button by the pixels inside the row that differ from the row colour. It compared the gaps above and below the button with the gaps at rest, in every recorded frame. The button was present in every frame.

One screen pixel is 0.33 points. In the first ten recordings, which include every configuration, the largest offset was 0.33 to 0.67 points.

The final page, with B, was then recorded 22 more times: 12 in light and 10 in dark. Three of the dark recordings had a drag but no real fling. The button was present in every measured frame. It was more than 2 points from its place in 5 light recordings and 1 dark one, for one or two frames each. The largest offset was 41.67 points. No recording was free of intervals over 20 ms while the row moved, so these results cover the recorded frames only.

An instrumented copy of the page showed two things:

- Compose itself drew 54 and 44 frames late in two runs. The recorder lost few frames.
- Compose 1.13.0 sometimes committed the button's new position while its surface still held a different frame of the list, usually for about 1 ms. If the system draws the screen at that moment, the button and its row come from different frames.

The second is the likely cause of the offset. It was not confirmed with another version of Compose. The Mac was also running other builds. Offsets over 2 points came from runs that ended at a load average of 32 to 191 on 18 cores. Two runs that ended below 20 stayed within 0.33 points, which is too few to show that a quiet Mac avoids the problem.

## What phase 2 should know

- **The button can leave its row for a frame or two while the list scrolls fast.** The likely cause is in Compose's rendering, so the button's own code is not expected to prevent it. The guide must say so.
- **Holding before dragging does not scroll.** In B, a drag that began after a 0.05 or 0.1 second hold scrolled the list. After a 0.3 or 0.6 second hold, the button kept the touch: the list did not move and the count did not change. Condition 3 was judged with a drag that moves at once.
- **An overlaid button draws above all Compose content on the page.** In the first layout, the button in the row covered the Compose **Close trial** button when it scrolled underneath. A Compose header or bar over the list would be covered in the same way.
- This was a simulator trial. It does not measure performance or touch on a physical iPhone.
