# Trial: describe an iOS shell from Kotlin

Phase 1 of #34, tracked in #37. Recorded on 22 December 2026 against version 0.2.2.

**Recommendation: continue, with a smaller scope for backgrounds.** Tabs, titles
and toolbar actions work as described on both iOS ranges. Backgrounds work too,
but an app cannot recolour the floating tab bar, and the bars need the page's
scroll position as well as its description.

Nothing here is a released API. The trial types live in `samples/packaging`.

## Run it

Build the sample with its [instructions](../../samples/packaging/README.md),
then launch it with `--shell-trial`. Add `--shell-trial-solid` for a solid
background instead of the gradient. Without either argument, the sample opens
Gallery and Tasks as before.

| Part | File |
| --- | --- |
| Description, updates and callbacks | `shared/src/iosMain/kotlin/cobra/sample/ShellTrial.kt` |
| The app's values and its Compose pages | `shared/src/iosMain/kotlin/cobra/sample/ShellTrialPages.kt` |
| Native bars | `ios/App/ShellTrial.swift` |
| Tests | `ios/Tests/PackagingConsumerTests/ShellTrialTests.swift`, `ios/UITests/ShellTrialUITests.swift` |

## Results

Observed with Xcode 27.3 on an iPhone 16 simulator with iOS 18.6 and an iPhone 18
Pro Max simulator with iOS 27.0, which made the committed captures. The final test
run used an iPhone 18 Pro simulator with iOS 27.0. No physical device was used.
iOS 16, 17 and 26 were not run, so statements about "iOS 16–25" and "iOS 26 and
later" rest on one version of each range.

| Question | iOS 18.6 | iOS 27.0 |
| --- | --- | --- |
| Title, badge, enabled and busy changes reach the native bars | Yes | Yes |
| The page's controller, typed text and scroll offset stay the same | Yes | Yes |
| An enabled action runs the current callback once | Yes | Yes |
| A disabled, busy or removed action runs nothing | Yes | Yes |

iOS and the Swift package prevented none of these cases.

## 1. Module

**Decision: put the Kotlin declarations in `cobra-navigation`, and the Swift
renderer in a new `CobraShell` target of the existing Swift package. Add no Kotlin
module.**

- `cobra-navigation` already holds the toolbar action type, and the trial reuses it.
  The description is plain values, so it adds no dependency.
- A library's Swift code cannot import the Kotlin types. Each app links one
  umbrella framework and chooses its name, which is `PackagingSample` here. The
  trial renderer can import it only because it is app code.
- `CobraShell` can instead declare Swift protocols with the same members. The app,
  which knows its framework, adds one short conformance for each Kotlin type. A
  separate Swift module with such protocols and three conformances for the trial's
  types passed the type checker. It was not run. Collections and numbers keep the
  types that Kotlin exports, such as `Int32` for a badge.
- `CobraNavigation` keeps no knowledge of Kotlin or `CobraShell`, so an app can use
  it alone. No second Kotlin framework appears, because `CobraShell` contains none.

A separate Kotlin module would add coordinates, a version and an export to every
app without separating any dependency. Drawing the bars in Kotlin/Native would
avoid the conformances, but would rebuild `CobraTabHost` and `CobraNavigationHost`.

## 2. Ownership

**Decision: Kotlin owns the description. The renderer owns the native controls and
one connection to it.**

- **Change:** the app replaces the immutable description on the main thread. An
  equal description is ignored. Otherwise the connection signals the renderer,
  which reads the latest description and sets values on the controls already in
  place. The signal carries no value, so a change made during another change cannot
  leave an older one on screen.
- **Selection:** a tab tap goes to Kotlin, which updates the description. The native
  tab bar then follows it like any other change.
- **Callback:** a native action keeps only its tab and action IDs. The connection
  finds the action when it fires, refuses it if it is missing, disabled or busy, and
  runs the callback described last. A replaced callback cannot run. A different action
  ID gets a new button.
- **Scroll:** the page reports its offset separately, because it changes on every
  frame of a scroll. Part 3 says why the bars need it.
- **Release:** the scene owns the renderer and must call `retire()` when it
  disconnects. That closes the connection in both directions for good, and drops the
  controllers. Kotlin holds the renderer only through that connection, and the
  renderer's closures hold it weakly. A test confirms that the hosting controller
  and the Compose page are released after `retire()`, and that the description still
  works. Connecting a second renderer closes the first; no test covers that.

`NavigationToolbarAction` has no text for the busy state, so VoiceOver would have
nothing to say. The trial adds `busyValue` beside it. The later phases need a new
type for this, because adding a property to a released data class changes its
constructor and `copy`.

## 3. Backgrounds

**Decision: the page draws its own background over its whole view, and the system
draws the bars on top. Support a solid colour and a vertical gradient. Do not offer
a colour for the bars.**

The page must ignore every safe area, inside `CobraTabContent`. When the trial ignored
only the keyboard's, the page ended above the tab bar while typing and left a blank
strip, which iOS 27.0 shows through its keyboard. A test now covers this.

There is one drawing, so nothing has to match in Swift, and the
`CobraNavigationChrome` strip is not needed. The solid colour and the gradient
behave the same way.

### The bars need a native scroll view

Compose does not scroll with a `UIScrollView`, and UIKit draws the navigation bar's
material only for one. Without it the bar stays clear, and rows scroll through the
title. This is the page at the top and scrolled on iOS 27.0:

![Rows run through the title when the page has no scroll view](kotlin-ios-shell/ios27-no-scroll-view.png)

| Attempt | iOS 18.6 | iOS 27.0 |
| --- | --- | --- |
| Set `UINavigationBarAppearance` with the default background | Material always shown | No material |
| Lay an empty scroll view over the page and repeat the offset | Material when scrolled | No material |
| Hold the page inside a scroll view and repeat the offset | Material when scrolled | Material when scrolled |

The trial uses the last one. The scroll view does not take touches or move the
page. A test checks that its offset follows the page and that the page still fills
the window.

### Captures

Each image shows light at the top, light scrolled, dark at the top and dark
scrolled. A **seam** here is any visible step in the background at a bar's edge.
The size is the largest change in one colour channel, out of 255, across that edge
in the right margin. A step of 1 is the gradient itself.

![iOS 18.6 gradient](kotlin-ios-shell/ios18-gradient.png)

![iOS 18.6 gradient with Reduce Transparency](kotlin-ios-shell/ios18-gradient-reduce-transparency.png)

![iOS 27.0 gradient](kotlin-ios-shell/ios27-gradient.png)

![iOS 27.0 gradient with Reduce Transparency](kotlin-ios-shell/ios27-gradient-reduce-transparency.png)

| iOS | Appearance | Reduce Transparency | Position | Navigation bar seam | Tab bar seam |
| --- | --- | --- | --- | --- | --- |
| 18.6 | Light | Off | Top | No (1) | Yes (136) |
| 18.6 | Light | Off | Scrolled | Yes (133) | Yes (136) |
| 18.6 | Dark | Off | Top | No (1) | Yes (44) |
| 18.6 | Dark | Off | Scrolled | Yes (43) | Yes (44) |
| 18.6 | Light | On | Top | No (1) | Yes (140) |
| 18.6 | Light | On | Scrolled | Yes (137) | Yes (140) |
| 18.6 | Dark | On | Top | No (1) | Yes (73) |
| 18.6 | Dark | On | Scrolled | Yes (72) | Yes (73) |
| 27.0 | Light | Off | Top | No (1) | No (1) |
| 27.0 | Light | Off | Scrolled | Yes (50) | No (1) |
| 27.0 | Dark | Off | Top | No (1) | No (1) |
| 27.0 | Dark | Off | Scrolled | Yes (44) | No (1) |
| 27.0 | Light | On | Top | Yes (98) | Yes (106) |
| 27.0 | Light | On | Scrolled | Yes (98) | Yes (106) |
| 27.0 | Dark | On | Top | Yes (95) | Yes (98) |
| 27.0 | Dark | On | Scrolled | Yes (95) | Yes (98) |

Every seam is the edge of the system's own material. Wherever the system draws
none, the background has no step. On iOS 18.6 the tab bar shows material even at the
top, because `CobraTabContent` asks for it. On iOS 27.0 with Reduce Transparency,
the system fills both bar areas with white or black, including behind the floating
tab bar, even at the top.

Phase 4's goal of "no visible seam" can therefore apply only where the system draws
no material. Its criterion should say so.

The solid colour, in light and dark, then light and dark with Reduce Transparency:

![iOS 18.6 solid colour](kotlin-ios-shell/ios18-solid.png)

![iOS 27.0 solid colour](kotlin-ios-shell/ios27-solid.png)

All 16 solid captures have the same verdict at both bars as the gradient capture in the
matching row of the table. Where there is no seam, the step is 0.

### The tab bar

| Request | iOS 18.6 | iOS 27.0, floating |
| --- | --- | --- |
| Labels, symbols, badges and selection | Works | Works |
| Selected colour, with SwiftUI `tint` | Works | Works |
| Selected colour, set on the `UITabBar` | Lost after a scroll | Lost after a scroll |
| Background colour, with SwiftUI `toolbarBackground` | Works | Ignored |
| Background colour, with `UITabBarAppearance` on the `UITabBar` | Ignored | Ignored |
| Shrink on scroll, with `tabBarMinimizeBehavior` | Not available | No effect here |

SwiftUI owns the tab bar inside `CobraTabHost`, so changes made straight to the
`UITabBar` do not last. The bar did not shrink on scroll, probably because no touch
scrolls the native scroll view. Leave that behaviour out of phase 3. Hiding the tab
bar, its position and its glass were not tested.

## 4. API sketch

Proposed names for phases 2 to 4. They are not final, and none exists yet.

```kotlin
// cobra-navigation, commonMain

/** Phase 2 */
data class ShellAction(
    val id: NavigationActionId,
    val label: String,
    val enabled: Boolean = true,
    val busy: Boolean = false,
    val busyLabel: String? = null,
    val onInvoke: () -> Unit,
)

data class ShellScreen(
    val title: String,
    val subtitle: String? = null,
    val backLabel: String? = null,
    val actions: List<ShellAction> = emptyList(),
    val navigationBarVisible: Boolean = true,
    val background: ShellBackground? = null, // Phase 4
)

/** Phase 3 */
data class ShellTab(
    val key: NavigationTabKey,
    val label: String,
    val systemImage: String,
    val badge: Int = 0,
    val screen: ShellScreen,
)

data class ShellDescription(
    val tabs: List<ShellTab>,
    val selectedTab: NavigationTabKey,
    val tabBarVisible: Boolean = true,
)

/** Phase 4 */
data class ShellColour(val light: Long, val dark: Long)

sealed interface ShellBackground {
    data class Solid(val colour: ShellColour) : ShellBackground
    data class VerticalGradient(val top: ShellColour, val bottom: ShellColour) : ShellBackground
}

/** Main thread only. */
class Shell(initial: ShellDescription) {
    val description: ShellDescription
    fun update(change: (ShellDescription) -> ShellDescription)
    fun scrolled(tab: NavigationTabKey, offset: Double, range: Double) // Phase 4
    fun connect(onChange: () -> Unit, onScroll: (NavigationTabKey, Double, Double) -> Unit): ShellConnection
}

/** One renderer's access. After close, it neither delivers a change nor runs a callback. */
class ShellConnection {
    val description: ShellDescription?
    fun select(tab: NavigationTabKey)
    fun invoke(tab: NavigationTabKey, action: NavigationActionId)
    fun close()
}
```

Swift sees a Kotlin property called `description` as `description_`, because `NSObject`
already uses that name. Phase 2 should choose another name for it.

Each tab in this sketch has one screen, as in the trial. Phase 2 must decide how a
pushed screen is described, using `NavigationEntryAddress` so that a value belongs to
one exact entry.

## 5. Recommendation

**Continue, with a smaller scope.**

- **Phase 2, titles, actions and Back:** continue. The trial had no second screen, so
  subtitles, Back and a cancelled swipe are still unproven.
- **Phase 3, tabs:** continue. Leave out shrinking on scroll and changes to the
  floating bar's background. The trial kept the same tabs throughout, so adding,
  removing and hiding tabs still need proof.
- **Phase 4, backgrounds:** continue with a solid colour and a vertical gradient drawn
  by the page. Include the scroll view and the scroll report, or titles become
  unreadable. Reword the seam criterion as in part 3.

Risks to test in phase 4, none of which the trial covered: a tap on the status bar to
return to the top, scrolling with the keyboard open, landscape, Increase Contrast,
iPad, and pages with more than one scrolling area.
