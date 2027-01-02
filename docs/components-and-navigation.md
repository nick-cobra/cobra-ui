# Components and navigation

This guide describes the `main` branch. The current release is 0.4.0. A mark with a later version, in the form
**From X.Y.Z**, means that the component or parameter comes with that version. Everything without a mark is in the current
release, but its behaviour can have changed since then. For the behaviour of the current release, read
[its own guide](https://github.com/nick-cobra/cobra-ui/blob/v0.4.0/docs/components-and-navigation.md).

## Sheets and presentation environment

`NativeSheet` remains composed for the lifetime of an open sheet. Its caller
owns visibility, content state and commands; `onDismissRequest` reports a user
dismissal, an exhausted presentation retry or, on iOS, that UIKit did not finish in
time ([iOS: when one below closes](#ios-when-one-below-closes)). `dismissGuarded` vetoes user
dismissal on the existing surface and can be changed while it is open. Medium
and Large select a UIKit detent, or Android partial/full expansion. Android
modifiers and semantics tags apply to its Material surface.
An iOS dismissal callback is accepted only for the presenter's currently owned
controller. Disposed, replaced, unrelated and repeated callbacks cannot notify
the caller or release ownership of a newer presentation.

On iOS, `dismissButtonTitle` adds the system Close to the sheet's bar. Each tap
on Close is a request and calls `onDismissRequest` once. Close is then disabled
for about two frames, and works again if the caller has kept the sheet. A caller
that needs longer before it closes the sheet sets `dismissGuarded` meanwhile,
because a second tap would otherwise be reported. Close is disabled for as long as
`dismissGuarded` or `holdDetent` is set. A swipe that dismisses the sheet is always reported, also after a Close
that the caller did not accept. The sheet has then gone, and the library does not
present it again.
The text of `dismissButtonTitle` can change while the sheet is open: only the name
of Close changes. A change to or from null presents a new sheet.

Pass `holdDetent = saving` to keep an open sheet at its current resting height
and prevent user dismissal during a write. Android ignores drag, Back and scrim
dismissal while held. A new or recreated sheet can still open at its configured
height. iOS uses its existing dismissal guard because there is only one detent.
Clearing the hold restores normal movement without remounting. If
`dismissGuarded` remains true, movement is allowed but dismissal stays blocked.
Callers still own their own buttons and whether the sheet stays composed.

On Android, a Back gesture that a guard refuses does not move the sheet. Back
still collapses an expanded Medium sheet to its partial height under a guard,
and that gesture keeps Material's animation. **Known limit:** if the guard is
raised after the finger has started the gesture, Back is refused but the sheet
can stay slightly smaller while the guard is on, and after that until a later
gesture is cancelled or the sheet opens again. Material offers no way to reset it.

### Height

An Android sheet is as high as its content. An iOS sheet always has the height of
its detent.

| | Android | iOS |
| --- | --- | --- |
| Short content | The sheet is as high as its content and the drag handle, for both detents | The sheet has the height of its detent, and the rest is empty |
| Content that fills the height | The sheet is as high as the screen allows | No difference |
| `Medium` | A sheet higher than half the screen opens at half and can be dragged to its full height | The system's medium detent, which cannot be dragged to large |
| `Large` | The sheet opens at its full height and has no half height | The system's large detent |

**Do not put `fillMaxSize` or `fillMaxHeight` on the content of a short sheet.** It
asks for all the height there is, so on Android two rows of text then take the
whole screen. Set only the width:

```kotlin
NativeSheet(onDismissRequest = onClose) {
    Column(Modifier.fillMaxWidth().padding(24.dp)) {
        Text("Signed in as alex@example.com")
        NativeButton("Sign out", onClick = onSignOut)
    }
}
```

A long list needs no height either. The sheet grows with the list until it is as
high as the screen allows, and then the list scrolls:

```kotlin
NativeSheet(onDismissRequest = onClose, detent = NativeSheetDetent.Large) {
    LazyColumn(Modifier.fillMaxWidth()) {
        items(countries) { country -> Text(country, Modifier.padding(16.dp)) }
    }
}
```

### Theme and environment

Sheets, step sheets and pickers use the `ViewModelStoreOwner`, `LifecycleOwner`
and theme around the call, and follow changes to them while they are open. That
is the nearest `CobraTheme`, and the colours, typography and shapes of your
`MaterialTheme`. On iOS the sheet applies your `CobraTheme` again with the same
arguments, so its colours fit the sheet and not the dimmed page behind it.

You need to pass an `environment` only for something else:

- composition locals of your app in a sheet on iOS, such as your own spacing or
  colours: `rememberNativePresentationEnvironment { body -> MyTheme { body() } }`.
  That theme function runs inside the sheet and can observe live settings itself.
- Material colours that you make from `CobraTheme.colors`. Without it, they are
  those of the page, with a grey accent while the page is dimmed.
- another theme in the sheet, or other owners. Construct
  `NativePresentationEnvironment` yourself for those.

Earlier versions always need one. On iOS, only these owners and the theme
cross into the new Compose controller. Focus, text input and window information
belong to the presented root. The library never copies the complete host
composition-local context. The open presentation reads updated environment and
content values; the theme function can observe live caller preferences itself.
On iOS, plain and step sheets use the presented content view’s left and right
safe area, including any additional insets set on its controller. UIKit accounts
for the part of the side rail that overlaps the view. A centred sheet clear of
the rail therefore gets no extra side padding. The same view follows changes
in size and safe area without rebuilding the form. Before attachment or with
empty bounds, the sheet uses Compose’s horizontal safe drawing insets. The
sheet consumes those insets so children do not apply them again.
The existing vertical grabber spacing is retained. The presented root consumes
its keyboard inset so a longer scrolling form can still reach its actions.

`IosPresentationHost` resolves from a supplied scene controller, including
nested presentations and temporarily dismissing hosts. It gives none while alerts or
sheets of this library in the same window wait for their turn or are being removed.
`SheetPresentationDriver`
and `presentWithRetry` bound frame retries; success on the last permitted frame
is still success, and coroutine cancellation reports no user dismissal. These
mechanisms serve both library sheets and alerts.
The callback contract is unchanged; no suspend presentation API, business-write
replay, navigation policy or process-death guarantee is introduced.

`NativeSheet` and `NativeStepSheet` default to `NativeSheetBackground.Opaque`, keeping the caller's Material container color and opaque Compose rendering. Pass `NativeSheetBackground.SystemMaterial` to clear the Compose `Surface`, `ComposeUIViewController(configure = { opaque = false })`, and hosting `UIViewController`/`UINavigationController` view backgrounds on iOS so native Liquid Glass shows through on iOS 26+ (with a `UIBlurEffectStyleSystemMaterial` backdrop on iOS 16–25). `NativeStepPresentation.FullScreen` always stays opaque. `LocalNativeSheetBackground` lets nested content adapt its own fills.

## Platform-adaptive theming

`CobraTheme` resolves platform semantic colors (`CobraTheme.colors`: `background`, `secondaryBackground`, `tertiaryBackground`, grouped background variants, `label`, `secondaryLabel`, `tertiaryLabel`, `placeholderLabel`, `separator`, `opaqueSeparator`, system fills, `accent`/`onAccent`, and `destructive`/`onDestructive`), [text styles](#typography) (`CobraTheme.typography`) and live traits (`CobraTheme.appearance`: `isDark`, `isHighContrast`, `reduceTransparency`, `isElevated`, and `fontScale`).

On iOS, dynamic `UIColor` values resolve against the hosting `UIViewController`'s live `traitCollection` (including `overrideUserInterfaceStyle`, modal elevation, and high contrast) and recompose automatically when traits or accessibility notifications change. On Android, colors map from Material 3 dynamic colors (API 31+), standard Material 3 light/dark schemes or the scheme the app supplies, with API 34+ contrast detection. Pass `applyMaterialTheme = false` to coexist with an existing custom `MaterialTheme`.

Pass an `accent` to use your app's own colour. `onAccent` is then black or white, whichever has more contrast with it. The platform's own accent keeps the platform's look, so text on the iOS system blue stays white.

Without an `accent`, the accent on iOS is the page's tint colour. It follows the tint when your app changes it. Behind an alert or a sheet it turns grey, together with the native buttons, and gets its colour back when that closes. An `accent` that you pass does neither.

### Use your app's own Material theme

By default, `CobraTheme.colors` on Android comes from the wallpaper or the standard Material schemes, even inside your own `MaterialTheme`. Call `CobraThemeFromMaterial` inside your `MaterialTheme` to take `CobraTheme.colors` from it in one step while keeping your colours, typography and shapes in place. Put both themes in one function. A sheet or picker without an `environment` takes the theme around its call:

```kotlin
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.CobraThemeFromMaterial
import cobra.ui.NativeSheet

private val AppLightColors = lightColorScheme(primary = Color(0xFF9A3F12), onPrimary = Color.White)
private val AppDarkColors = darkColorScheme(primary = Color(0xFFFFB68F), onPrimary = Color(0xFF552000))
private val AppTypography = Typography()
private val AppShapes = Shapes(medium = RoundedCornerShape(8.dp))

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) AppDarkColors else AppLightColors
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
        CobraThemeFromMaterial(content = content)
    }
}

@Composable
fun App() {
    AppTheme {
        var showFilters by remember { mutableStateOf(false) }
        Surface(Modifier.fillMaxSize(), color = CobraTheme.colors.background) {
            Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                Text("Your tasks", color = CobraTheme.colors.label)
                Button(onClick = { showFilters = true }) { Text("Filters") }
            }
        }
        if (showFilters) {
            NativeSheet(onDismissRequest = { showFilters = false }) {
                Text("Filters", Modifier.padding(24.dp), color = CobraTheme.colors.label)
            }
        }
    }
}
```

- **Android:** `CobraThemeFromMaterial` maps `CobraTheme.colors` from the surrounding `MaterialTheme.colorScheme` and keeps that `MaterialTheme`'s colours, typography and shapes intact. When `darkTheme` is `null` (the default), `CobraTheme.appearance.isDark` is `true` when the luminance of the scheme's `background` is below `0.5`; an explicit `darkTheme = true` or `false` always wins over the scheme.
- **iOS:** `CobraThemeFromMaterial` keeps the UIKit colours, follows the system when `darkTheme` is `null`, and leaves the surrounding `MaterialTheme` in place.
- **Accent:** without an `accent`, `accent` and `onAccent` on Android are the scheme's `primary` and `onPrimary`. With one, `accent` is that colour, `onAccent` is black or white, whichever has more contrast with it, and the other colours still come from the scheme.
- **Explicit scheme overload:** `CobraTheme(androidColorScheme = scheme, darkTheme = dark, applyMaterialTheme = false)` remains available when passing a scheme explicitly instead of reading the surrounding `MaterialTheme`. A call with `androidColorScheme` compiles for Android only when your app has its own Material 3 dependency, such as `org.jetbrains.compose.material3:material3:1.13.0`. With `applyMaterialTheme = true`, `CobraTheme` replaces the surrounding `MaterialTheme` with one built from `CobraTheme.colors`, resetting roles such as `secondary` and `primaryContainer` to Material defaults.

Android components take their colours, typography and shapes from a `MaterialTheme`. Which one depends on the component:

| Component | Where its theme comes from on Android |
| --- | --- |
| `NativeSheet` | The theme in place around the call, or `themedRoot` if you pass an `environment`, for the sheet surface and its content. |
| `NativeStepSheet` | The theme in place around the call, or `themedRoot` if you pass an `environment`, for the sheet surface and every step. |
| `NativeAlertDialog` | The theme in place around the call. |
| `NativeDatePickerSheet`, `NativeTimePickerSheet` | The theme in place around the call. They accept an environment, but Android does not use its `themedRoot`. |
| `NativeDatePickerContent`, `NativeTimePickerContent` | The theme in place around the call. Inside a sheet or step, that is the sheet's theme. |
| `NativeMenuAnchor`, `NativeOverflowMenu` | The theme in place around the call. |
| `NativeButton`, `NativeIconButton`, `NativeSegmentedControl` | The theme in place around the call. |

An alert, picker, menu, button or segmented control called inside a sheet's content uses the sheet's theme. Call the others inside `AppTheme`. If `themedRoot` applies no theme, an Android sheet keeps the one around its call, but an iOS sheet has its own Compose root and gets none, so always apply your theme there.

### Typography

`CobraTheme.typography` has ten text styles for shared screens (`title1`, `title3`, `callout` and `caption2` are **From 0.5.0**):

```kotlin
CobraTheme {
    Text("Your tasks", style = CobraTheme.typography.largeTitle, color = CobraTheme.colors.label)
    Text("Due on Friday", style = CobraTheme.typography.secondary, color = CobraTheme.colors.secondaryLabel)
}
```

| Style | iOS text style | Android Material style |
| --- | --- | --- |
| `largeTitle` | Large Title | `headlineLarge` |
| `title1` **From 0.5.0** | Title 1 | `headlineMedium` |
| `title` | Title 2 | `titleLarge` |
| `title3` **From 0.5.0** | Title 3 | `titleLarge` |
| `headline` | Headline | `titleMedium` |
| `body` | Body | `bodyLarge` |
| `callout` **From 0.5.0** | Callout | `bodyLarge` |
| `secondary` | Subheadline | `bodyMedium` |
| `caption` | Footnote | `bodySmall` |
| `caption2` **From 0.5.0** | Caption 2 | `labelSmall` |

- **Roles:** use `largeTitle` for a screen title and `headline` for a section title.
- **iOS:** each style resolves the UIKit size, line height, weight, CoreText `trak` tracking, and SF Pro optical size (`opsz`). They change while the app is open when the person changes the text size or turns Bold Text on. Resolved styles are cached safely per trait and font-scale key. Roles with `opsz <= 17 pt` keep `FontFamily.Default` (preserving UIKit's native `.SF*` fallback cascade); display-sized roles (`opsz > 17 pt`) attach `.AppleSystemUIFont` with explicit `opsz` via `SystemFont` when CoreText honours `opsz` on system-font clones (iOS 27+), and otherwise load the system `SFUI.ttf` / `SFUIItalic.ttf` font bytes via `kCTFontURLAttribute` (falling back to in-memory CoreText SFNT table serialisation when URL reads fail, without caching failed reads) with Apple's per-slot `wght` coordinates (for earlier iOS versions such as iOS 26.5 where CoreText ignores `opsz` on `.AppleSystemUIFont` clones). Note:
  - Across both display-sized (`opsz > 17 pt`) paths, Skia's fallback resolver selects standard Apple fallback typefaces (such as `Geeza Pro` instead of `.SF Arabic` for Arabic) rather than UIKit's `.SF*` system cascade. Verified scripts: Emoji, CJK, Arabic, Thai, and Hebrew.
  - Calling `.copy(fontFamily = AppFont)` keeps SF Pro's `letterSpacing`; reset or supply your own `letterSpacing` when switching font families.
  - Calling `.copy(fontSize = ...)` keeps the original role's `opsz` and `letterSpacing`.
- **Android:** the styles are those of the `MaterialTheme` around the `CobraTheme` call, unchanged. To keep your app's own fonts, set them in your `MaterialTheme` and call `CobraTheme` inside it, as `AppTheme` does above. This works for both values of `applyMaterialTheme`.
- **Do not add a font scale of your own.** The styles already follow the system text size on both platforms. If you multiply their sizes by `CobraTheme.appearance.fontScale`, or by a scale you read from the system, the text grows twice.
- **Colour:** the iOS styles set none, so pass one from `CobraTheme.colors`, or put the text in a `Surface` that sets it. On Android, a colour in your own style is kept unless you pass another.
- **Material components:** they keep the typography of the `MaterialTheme` around them. `CobraTheme` does not change it, on either platform.

Outside a `CobraTheme`, the styles have the iOS sizes at the default text size (with native `trak` tracking and SF Pro optical sizing at the default text size on iOS, and unchanged untyped defaults on Android).

### Spacing

`CobraTheme.spacing` exposes three platform-adaptive spacing values (`Dp`) for shared screens:

```kotlin
CobraTheme {
    val spacing = CobraTheme.spacing
    Column(
        Modifier.padding(horizontal = spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(spacing.sectionVertical),
    ) {
        Column {
            Text("Account", style = CobraTheme.typography.headline, color = CobraTheme.colors.label)
            Text(
                "Profile",
                Modifier.padding(horizontal = spacing.listItemHorizontal),
                style = CobraTheme.typography.body,
                color = CobraTheme.colors.label,
            )
        }
        Column {
            Text("Notifications", style = CobraTheme.typography.headline, color = CobraTheme.colors.label)
            Text(
                "Reminders",
                Modifier.padding(horizontal = spacing.listItemHorizontal),
                style = CobraTheme.typography.body,
                color = CobraTheme.colors.label,
            )
        }
    }
}
```

| Value | Meaning | iOS | Android |
| --- | --- | --- | --- |
| `screenHorizontal` | From the edge of the page to its content | The leading `systemMinimumLayoutMargins` of the view controller that holds the Compose content | 16 dp in a window narrower than 600 dp, otherwise 24 dp |
| `sectionVertical` | Between two sections | The space UIKit leaves between two sections, without header or footer, of an inset grouped collection view list | 24 dp |
| `listItemHorizontal` | From the edge of a row to its content | The leading margin of `UIListContentConfiguration.cell()` | 16 dp, as Material's list item |

- **Window size and text size:** the values follow the window while the app is open, without recreating the screen content. Text size does not change them.
- **Android choices:** 600 dp is Material's breakpoint between a compact and a medium window; 24 dp between sections is the library's own choice because Material does not define a section gap.
- **Sheets:** the content of a `NativeSheet` gets the spacing values for the window or view controller that shows the sheet.
- **Defaults:** outside a `CobraTheme`, the values are 16 dp (`screenHorizontal`), 24 dp (`sectionVertical`) and 16 dp (`listItemHorizontal`).

## Step sheets

`NativeStepSheet` presents a flow of steps in one native surface. The caller owns
the stack: `steps` lists it root first and is never empty. The library mirrors
that list, keeps no stack of its own and never removes a step by itself. Steps are
compared by equality, so give each depth a value that stays equal while it is the
same step. `stepTitle` supplies an optional plain bar title and
`dismissButtonTitle` names the leading system Close on the root step; null leaves
it out. `NativePresentationEnvironment` works as for `NativeSheet`.
`presentation` is `Sheet(detent)` or `FullScreen`.

On iOS the page that opened a flow stays in the window under it, also under
`FullScreen`. It is covered, but while the app is in the foreground it stays
active: UIKit does not tell it that it disappears, and opening the flow does not
lower its lifecycle. The steps use the lifecycle owner that you pass. A theme that
follows the system changes with it between light and dark, in the steps too; one
that you set to light or dark stays.

| Callback or flag | Meaning |
| --- | --- |
| `onBackRequested` | A system Back tap, VoiceOver's escape gesture or a committed edge swipe on a pushed step. Remove that step if it is still on top, or do something else first. |
| `popGestureEnabled` | Set false while the caller must intercept Back, such as for an open overlay. The edge swipe cannot begin. |
| `onDismissRequest` | A user dismissal of the whole flow, or one that [could not return](#ios-when-one-below-closes). Answer `Accepted` if you will end the presentation, or `Refused`. The answer has no effect when the flow could not return. |
| `confirmBeforeDismiss` | Unsaved changes: a swipe-down keeps the sheet and calls `onDismissAttempt` every time. |
| `dismissGuarded` | A write in flight: every user exit is refused without a callback. It wins over `confirmBeforeDismiss`. |
| `dismissGuard` | A live `() -> Boolean` check consulted at swipe, close, and Back admission so a guard raised after the last composed frame still vetoes dismissal (#12). Android also calls it during composition, so keep it fast and free of side effects. |
| `presented` | Set false to dismiss with animation while the call stays composed. |
| `onDismissed` | Runs once after a presentation has left the screen, or when UIKit [did not finish in time](#ios-when-one-below-closes). |

On iOS each step is its own Compose root on a `UINavigationController`. A pushed
step has no left item, so UIKit shows its system Back; the library sets no back
image, title or tint. Back does not pop: the caller removes the step. Holding
Back does what a tap does. It opens no list of earlier steps, because every row
of that list would go back one step at most. VoiceOver's escape gesture (a
two-finger scrub) also does what a tap does, and it does not move a guarded step.
A committed edge swipe has already popped when it is reported, so a caller that
keeps the step sees it restored without animation. Changing entries below the top
reconciles without a pop callback.

If the caller changes its steps during an edge swipe, a completed swipe calls
`onBackRequested` only if the list still has the same length and the same last
step. Otherwise the caller has already answered, and its list is shown. The library
knows a new list only once the caller has recomposed with it. A step removed in the
frame in which the swipe ends can still be asked for, so remove a step by its value,
or check that it is still on top.

The root Close disables itself and calls `onDismissRequest` once. `Refused`
enables it again at once, with no limit on refusals; a caller that asks for
confirmation answers `Refused`, and must tolerate a repeated request if its
confirmation does not cover the bar. `Accepted` keeps it disabled until the
presentation ends. A swipe-down with neither flag set dismisses the sheet, then
calls `onDismissRequest`, ignoring the answer, and `onDismissed`. A full-screen
flow has no interactive dismissal.

`onDismissed` is never called for a presentation that was retired: one that left
composition, whose host was replaced, or which changed between `Sheet` and
`FullScreen`. Asking to present again during a dismissal starts a new presentation
after the old one has completed. If the host never accepts a presentation, the
flow ends with `onDismissRequest` and `onDismissed`; withdrawing the request
before anything was shown calls `onDismissed` alone. Leaving composition
dismisses the whole flow without a callback.

Compose a `NativeAlertDialog` for a confirmation inside the step it concerns on
iOS, so that UIKit presents it from the step. `nativeStepSheetHostsSteps` says
which platform behaviour applies, and `LocalNativeStepSheetChrome` is true inside
a step whose platform draws the bar.

Android renders only the top step in one Material `ModalBottomSheet` and draws no
bar: the step content supplies Back and Close, and intercepts the system Back for
pushed steps. State that must survive a push or pop belongs to the caller. While
`dismissGuarded`, Back, scrim and swipe do not dismiss the sheet, and a Back gesture
that is refused does not move it. As with `NativeSheet`, Back still collapses an
expanded Medium sheet to its partial height, with Material's animation. The same
holds while `dismissGuard` answers true, and Back asks it again when it arrives. Let
`dismissGuard` read Compose state: the known limit of `NativeSheet` above also
applies when its answer becomes true through a value that Compose cannot observe and
nothing recomposes.

Without a guard, Back, scrim and swipe hide the sheet, then call
`onDismissRequest` once and `onDismissed`; the answer cannot restore the sheet. A
caller that keeps editing after such a hide sets `presented` to false and then
true. `confirmBeforeDismiss` has no effect on Android, and `FullScreen` shows an
expanded sheet.

## Plain confirmation alerts

`NativeAlertDialog` accepts a title, optional message, a confirm action and up to
two optional text actions. `NativeDialogAction` carries caller-supplied text,
role (`Default`, `Cancel` or `Destructive`), enabled state and callback. Callers
own visibility, permissions and commands. An action invokes its current callback
once on iOS; the caller removes the composable after accepting a result.
Callback-only recomposition retains the UIKit controller. Changed visual content
replaces it, and removed/replaced controllers cannot dispatch obsolete actions.
A failed bounded presentation attempt reports the current `onDismissRequest`.
What happens to it when an alert or sheet below it closes is in
[iOS: when one below closes](#ios-when-one-below-closes).

Android retains Material 3's alert and action order/colour roles. The container
and action modifiers apply only there; optional `android*Button` slots preserve
caller-owned filled/outlined/custom actions verbatim. If a slot is supplied, that
slot owns its callback and enabled state. A message that does not fit scrolls on
Android, while the title and the actions stay in place. A changed message starts at
its top again. **Known limit:** a long
title or three stacked actions, in a very low window at a large text size, can
leave less than one line for the message. iOS uses only the semantic metadata to
create a real `UIAlertController(.alert)` and at most three `UIAlertAction`s.
Supply at most one Cancel role, as required by UIKit. A non-destructive confirm
is preferred; destructive and cancel roles remain native. Outside taps do not
dismiss the iOS alert. Arbitrary Compose content belongs in a different dialog.

On an Android foldable that is half open, this alert, the date picker and the time
picker are in the middle of the screen and can cross the fold. Material places these
windows, and the library does not move them. The same is true
[beside a list and its detail](#a-list-beside-its-detail-on-android).

### iOS: when one below closes

Closing an iOS alert or sheet, or changing it so that it is replaced, also removes
every alert and sheet over it. Normally one that is still wanted is presented again
and no callback runs. A sheet returns with its content, its remembered state and its
steps, but without keyboard focus. An alert or sheet inside a closed sheet does not
return.

Several return one after another, in the order they had, and one that changes
meanwhile keeps its place. Each waits until the one before it has arrived. What opens
meanwhile goes over them, also over a full-screen step sheet that covers its screen.
A sheet that gains or loses its Close or changes its background, or a step sheet that
changes between `Sheet` and `FullScreen`, is a new one and loses what its content
remembered.

UIKit has a limit for each step, about 20 seconds or a little longer: to finish what
it is already doing with them, then to remove them, and then for each to open. If it
does not remove them in time, none returns, and each reports `onDismissRequest`. So
does one that cannot return because the one before it does not finish opening in time,
or because UIKit goes on refusing it. The exception is a step sheet whose Close was
answered with `Accepted`: it does not ask again, unless it has changed meanwhile.
`onDismissed` runs for each of these step sheets, and at the limit also for one closed
with `presented = false`, although UIKit may still show it.

## Date and time pickers

`NativeDatePickerSheet` and `NativeTimePickerSheet` use the same explicit
`NativePresentationEnvironment` as sheets. iOS applies it to the separate sheet
root; Android retains the caller's ambient Material theme and owners. Supply
`NativePickerLabels` with
your confirm, cancel and Done strings; the library contains no product resources.
The caller owns visibility and the committed value. Opening changes no caller
value; `onPicked` reports a confirmed pending choice and `onDismissRequest`
reports cancellation. Remove the presentation after either outcome.

Android retains its Material calendar and time-input dialogs. The date dialog
shows its `title` in place of Material's own small heading, above the chosen
date. Its calendar scrolls when the window is too short for it, as on a phone in
landscape, and the actions stay on screen. Both dialogs can
[cross the fold](#plain-confirmation-alerts) of a half-open foldable. The actions
have the `primary` colour of the `MaterialTheme` around the call, which is the
accent under `CobraTheme`.
`yearRange` is the Material calendar's navigation range. The optional
`androidUses24HourClock` preserves a consumer's live override; otherwise
`rememberNativeUses24HourClock()` observes the OS preference on lifecycle resume.
Changing that cycle dismisses an open Android time dialog without committing.
Saveable pending selection remains compatible with caller-owned state holders.

iOS uses an inline `UIDatePicker` calendar or wheels inside a native sheet,
with a contextual title and trailing Done action. Ordinary presentation uses a
medium detent; accessibility text expands the calendar using the existing
large detent and height. Where the medium detent has no room for every
week of a month, as on an unfolded iPhone Duo and on an iPad, the date sheet is as
high as its calendar needs. It decides again when the window changes. This counts on
a clear action of one line and a title of one line, or of two at the default text
size. Appearance, native
clock convention and Dynamic Type come from the current window/device. The stable target/session bridge reads
current callbacks, ignores the enumerated duplicate terminal actions and retires
the pending choice on dismissal. The calendar keeps the person's own week start,
calendar system and locale. It shows days in a fixed time zone at the device's
offset when the picker is created, so today is the local day and a day the device's
time zone once skipped is still shown and returned. Date conversion uses Gregorian
components at noon in that zone, and time uses wall-clock components on a reference day. Neither is an
organisation-timezone or instant conversion.

Date selection accepts a nullable initial value, inclusive bounds, a predicate
and an optional paired `clearActionLabel`/`onClear`; one without the other is
ignored. Blank initial values stay
uncommittable until selection. `finiteNativeDateBounds(earliest, latest)` retains
one-sided limits using the supported ISO floor/ceiling. Limits in the wrong
order, such as a start after a deadline, allow no day, so tell the person why.
Android greys every day out. On iOS a day can still be tapped, and Done stays
disabled. An initial day then opens with no day chosen. A candidate
outside the bounds moves to the nearest one. A candidate the predicate refuses
is not replaced: nothing can be confirmed until it is allowed or an allowed day
is selected. An initial day the predicate refuses opens with no day chosen. The
iOS calendar then still highlights a day (today, or the nearest limit), as it
does with no initial value, and Done stays disabled.

When no day is chosen at opening, the Android calendar opens on the month of the
initial day, or of today without one. If the bounds exclude that day, it opens on
the month of the nearest limit. No day is selected for the person.

The same rules apply while the picker is open and the bounds or predicate
change. A selection they still allow is kept. A selection that moves to another
month brings that month into view. Bounds that get into the wrong order leave the
selected day where it is, and it cannot be confirmed until they are in order again.
An initial day refused at opening is not chosen later, when the bounds or
predicate come to allow it: the person selects it.

The days on offer follow changed bounds at once on both platforms. A single day
that the predicate refuses is greyed out on Android. UIKit cannot grey out a
single day, so on iOS that day can still be tapped: it is selected, and Done is
disabled while the predicate refuses it.

An open picker learns of a change when it receives other bounds, when it
receives another predicate, or when Compose snapshot state that the predicate
reads changes. If the predicate reads something else, such as a plain variable
or a clock, the display can stay as it was. Confirm and Done always ask the
predicate again and return nothing for a day it now refuses.

A picker that leaves composition and returns starts from `initial`. On Android,
a host that wraps it in a `SaveableStateProvider` restores the pending choice
instead. Either day then follows the same rules.

UIKit uses explicit bounds rather than Android's year navigation
range. Business restrictions and clear semantics stay with the consumer.

Both time pickers return whole minutes. Seconds and smaller parts of `initial`
are dropped, not rounded.

`NativeDatePickerContent` and `NativeTimePickerContent` put the same control,
confirm action and, for a date, optional clear action into the current
composition, for a host that already owns a presentation such as a step. They
present nothing and have no cancel action: the host dismisses or removes them.
Confirm or clear runs at most once while the content stays composed, and leaving
composition reports nothing. On Android a clock-cycle change rebuilds the time
input instead of dismissing it. The clear and confirm actions are side by side when
both fit with their labels on one line, and otherwise the clear action is above the
other. The date content has no `title` parameter, so on Android it keeps Material's
"Select date" heading.

### What shows behind the pickers on iOS

On iOS the calendar and the wheels are UIKit views beneath Compose's drawing, and they have no ground of their own.
Behind them you see what lies under the Compose content. In an opaque `NativeSheet` or `NativeStepSheet` that is a
view with the colour of the sheet, also when the theme changes and when the phone is turned or folded. The same
holds for a `UIKitView` of your own in a sheet or step.

The library does not know the colour in two other places:

- **A page of your own.** There you see the system background, white in light and black in dark. If the page has
  another colour, set it as the `backgroundColor` of the `view` of the page's `UIViewController`.
- **A ground that you draw inside a sheet or step**, such as a card. There you see the colour of the sheet, not
  that of the card. Place a picker directly on the sheet.

### A start and an end date

Cobra UI has no date-range picker. To choose a start and an end date, keep both values in your app and show two
`NativeDatePickerSheet` calls:

- Two `NativeDatePickerSheet` calls, one for the start and one for the end. The app owns both dates.
- The end picker passes `bounds = finiteNativeDateBounds(start, null)`, so a day before the start cannot be confirmed.
  The same day is allowed.
- When a new start is after the chosen end, the app clears the end, and the person chooses it again.
- The end can be chosen only after the start.

```kotlin
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import cobra.ui.*
import kotlinx.datetime.LocalDate

@Composable
fun DateRangePicker() {
    var start by remember { mutableStateOf<LocalDate?>(null) }
    var end by remember { mutableStateOf<LocalDate?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    val labels = remember { NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done") }

    Column {
        NativeButton(start?.let { "Start: $it" } ?: "Choose start date", onClick = { open = "start" })
        NativeButton(end?.let { "End: $it" } ?: "Choose end date", onClick = { open = "end" }, enabled = start != null)
    }
    if (open == "start") {
        NativeDatePickerSheet(
            title = "Start date",
            initial = start,
            labels = labels,
            onPicked = { picked ->
                start = picked
                end = end?.takeIf { it >= picked }
                open = null
            },
            onDismissRequest = { open = null },
        )
    }
    if (open == "end" && start != null) {
        NativeDatePickerSheet(
            title = "End date",
            initial = end ?: start,
            labels = labels,
            bounds = finiteNativeDateBounds(start, null),
            onPicked = { picked -> end = picked; open = null },
            onDismissRequest = { open = null },
        )
    }
}
```

## Anchored and overflow menus

`NativeMenuItem` carries caller-supplied labels, stable unique IDs, current callbacks,
selected/disabled/destructive roles, optional subtitles and section dividers. An ID
defaults to the label, so items with equal labels need their own IDs if their order can change.
Permission filtering and localised copy stay with the consumer. `NativeMenuAnchor`
accepts a caller-provided trigger; `NativeOverflowMenu` supplies the platform's
button container and accepts an icon slot. Both require a caller-supplied
`selectedIndicator`; Android renders it beside the selected item, while UIKit
uses its system selected state. The library bundles no application icons or tokens.
An item can show [an icon](#icons) that the app chooses.
Keep the Android overflow icon's accessible label in its supplied slot.

Android retains the Material dropdown and a passive anchor: caller content must
own its tap and set `expanded`. iOS overlays one primary-menu `UIButton` conforming
to the Compose content box; it cannot contribute width that displaces siblings.
By default Compose content retains accessibility ownership; opt into
`nativeAccessibilityEnabled` only when the caller hides duplicate content semantics
and wants the labelled UIKit button to own it.
The Tasks sample opts into that native owner and clears its Compose button's
semantics only on iOS. Android keeps the Compose button's clickable semantics.

`NativeMenuAnchor` with an empty list shows its content without a menu, for example a
status row for a person with no permitted action. `NativeOverflowMenu` shows nothing.
An app that uses `nativeAccessibilityEnabled` and clears its content's semantics must
clear them only while the menu has items; otherwise a screen reader finds nothing there.
On Android a tap still reaches the content with no items. Do not set `expanded` to true
then, and set it to false when the list becomes empty; otherwise the menu opens by itself
when items arrive.

The iOS menu opens when the user taps its native anchor. Setting `expanded=false` can dismiss it. UIKit chooses its display direction and preserves the supplied item and section order.

The UIKit host resolves an action against the current enabled item ID, its place among
equal IDs and its menu generation at dispatch time. Callback-only replacement retains the
menu and invokes the latest callback. Changed visual metadata, item order or `menuKey`
rejects old actions at once and rebuilds the generation; removed/disabled actions are
rejected too, and disposing the host retires its actions. If one anchor can show different
rows with the same items, give each row its own `menuKey`; otherwise an action of the old
row's menu runs the new row's callback. Menu callbacks report a choice; application command,
permission, retry and durable-state ownership stay with the caller.

## Buttons

`NativeButton` is a text button that the platform draws: a `UIButton` on iOS and a Material 3 button on Android.

```kotlin
NativeButton(
    label = "Save changes",
    onClick = { save() },
    style = NativeButtonStyle.Prominent,
    enabled = changed,
    busy = saving,
    busyLabel = "Saving",
)
```

| | Standard | Prominent | Plain |
| --- | --- | --- | --- |
| iOS 26 or later | `UIButton.Configuration.glass()` | `UIButton.Configuration.prominentGlass()` | `UIButton.Configuration.plain()` |
| iOS 16–25 | `UIButton.Configuration.gray()` | `UIButton.Configuration.filled()` | `UIButton.Configuration.plain()` |
| Android | Material `FilledTonalButton` | Material `Button` | Material `TextButton` |

**From 0.6.0:** `Plain` has no background. It is for a quiet action beside other content, such as "Skip" or "See all":

```kotlin
NativeButton("See all", onClick = { showAll() }, style = NativeButtonStyle.Plain)
```

- **Colours:** a normal prominent button on iOS uses `CobraTheme.colors.accent`, with `onAccent` for its label. A normal plain button has the `accent` as the colour of its label, and the scheme's `primary` on Android. Android uses the `MaterialTheme` around the call. The theme that `CobraTheme` applies by default has no `secondaryContainer` or `errorContainer` of its own, so a standard button inside it gets the Material defaults. To give it your app's colours, keep your own `MaterialTheme` and pass `applyMaterialTheme = false`.
- **Destructive:** set `role = NativeButtonRole.Destructive`. iOS uses the system red and tells UIKit the role. Android uses `error` and `onError` for a prominent button, `errorContainer` and `onErrorContainer` for a standard one, and `error` for the label of a plain one.
- **Light and dark on iOS:** the button follows the view controller it is in, as the other native controls do. Passing `darkTheme` to `CobraTheme` changes only a normal prominent or plain button, whose accent colour is then the light or dark one. If you pass your own `accent`, it changes nothing.

Your app owns the action and the `enabled` and `busy` values. The button starts no work and never sets itself busy. If a second tap must not repeat the work, guard against it in your action, because a tap can arrive before your new `busy` value does.

- **Disabled:** ignores taps and shows the platform's disabled look.
- **Busy:** ignores taps, keeps the button's size and colours, and shows a progress indicator in place of the label. A button that is both disabled and busy shows as busy.
- **Screen readers:** hear one button with its label, also while the label is hidden. A disabled or busy button is reported as unavailable. `busyLabel` is the state read while the button is busy. The library has no text of its own, so without a `busyLabel` a busy button has no spoken state.

An action that UIKit or Android delivers after the button has been removed calls nothing.

### Icons

Menu items and buttons can show an icon. Your app chooses it for each platform: the name of an [SF Symbol](https://developer.apple.com/sf-symbols/) for iOS and an `ImageVector` for Android.

```kotlin
val Share = NativeIcon(symbol = "square.and.arrow.up", image = Icons.Default.Share)

NativeButton("Share", onClick = { share() }, icon = Share)

NativeIconButton(Share, contentDescription = "Share", onClick = { share() })

NativeMenuItem("Share", onClick = { share() }, icon = Share)
```

`Icons.Default` comes from Compose's `material-icons-core`. The library has no icons of its own, so any `ImageVector` will do.

- **`NativeButton`** draws the icon before its label.
- **`NativeIconButton`** is round and has only the icon. A screen reader reads its `contentDescription`. A blank one throws an `IllegalArgumentException`.
- **Menu items:** Android draws the icon before the label. On iOS the system decides: before the label from iOS 26, and after it on earlier versions.
- **Looks:** an icon has the colour of the label, also when it is destructive or disabled, and grows with the system text size. While a button is busy, the progress indicator takes the place of the icon and the label.
- **Screen readers** read the label once and not the icon.
- **A symbol that iOS does not know** is left out, so a button or menu item shows only its label. A `NativeIconButton` then shows its `contentDescription` as text. Each symbol has a first iOS version: check it in Apple's SF Symbols app if your app supports earlier ones.

### Size

The button is as wide as its label unless the `modifier` sets a width. A label that does not fit wraps, and the button grows taller. It is at least 44 points high on iOS and 48 dp on Android, and a `NativeIconButton` is at least as wide. A `modifier` that sets a smaller height wins, and can cut off the label.

A button of one line has fully round ends on Android and on iOS 26 or later. A taller button keeps corners of that size, so that they do not cut into a long label.

A word that is wider than the button breaks across lines. At the largest text sizes that can happen in a narrow button, so give the button more width there if you can.

A parent can ask for the size before it places the button, so `Modifier.height(IntrinsicSize.Min)` and `Modifier.width(IntrinsicSize.Max)` work. The largest width is that of the label on one line. The height for a width is the height the button has at that width. On iOS, the smallest width is also that of the label on one line. On Android it is that of the longest word.

On iOS the label follows the system text size, not the `fontScale` in `LocalDensity`.

### Limits on iOS

On iOS the button is a UIKit view placed over the Compose content. The [glass button trial](trials/ios-glass-button.md) chose this because the glass can only show the content behind it from there. It is used on every iOS version, and for a plain button too: beneath the Compose content, that one has a white or black rectangle behind it.

- **It draws above all Compose content in its scroll area.** A Compose floating button over that area is covered by it, and so is a Compose bar that a list runs under, such as a `Scaffold` bar when its padding is the list's `contentPadding`. The end of the scroll area cuts the button off, as it does Compose content. So let the list end at the bar: give the padding of the `Scaffold` to the list's `modifier`. Then the bar is never covered, and takes the taps there. A bar outside the Compose view, as in `CobraNavigation`, is not covered either. Only the faint shadow at an edge of a button that is still visible can fall on the bar, on iOS 26. This also holds for `NativeSegmentedControl` and `NativeSwitch`. Up to 0.4.0, none of them was cut off.
- **A drag must start at once to scroll.** In the trial, a drag from the button that began after a hold of up to 0.1 seconds scrolled the list. After a hold of 0.3 seconds or more, the button kept the touch: the list did not move, and the button was not tapped.
- **In a fast-scrolling list, the button can be out of place for a frame or two.** This happened in 6 of 22 simulator recordings on a busy Mac, by up to 42 points, and in none of 12 later ones on a less busy one. The button never disappeared. The likely cause is how Compose 1.13.0 hands its image to the system, so the button cannot prevent it. A button that stays in place is not affected by its own movement.
- **Tested on simulators.** Performance, touch and fast scrolling have not been checked on a physical iPhone.

## Switches

`NativeSwitch` is an on/off switch that the platform draws: a `UISwitch` on iOS and a Material 3 switch on Android.

```kotlin
NativeSwitch(
    checked = wifi,
    onCheckedChange = { wifi = it },
    contentDescription = "Wi-Fi",
)
```

Each state, with a fixed value:

```kotlin
NativeSwitch(checked = true, onCheckedChange = {}, contentDescription = "On")
NativeSwitch(checked = false, onCheckedChange = {}, contentDescription = "Off")
NativeSwitch(checked = true, onCheckedChange = {}, enabled = false, contentDescription = "On and disabled")
NativeSwitch(checked = false, onCheckedChange = {}, enabled = false, contentDescription = "Off and disabled")
```

Your app owns the value. The switch reports the value the person asks for, once. If your app does not take it, the switch goes back to `checked`. A new `checked` from your app is not reported.

- **Colours:** on iOS a switch that is on has the `accent` that your app passes to the nearest `CobraTheme`. Without one it has Apple's green, and not the tint of the page, as every `UISwitch`. On Android the switch has the colours of the `MaterialTheme` around the call. Light and dark follow the view controller on iOS, as for the other native controls.
- **Disabled:** `enabled = false` shows the platform's disabled look and ignores touches.
- **Screen readers** hear one switch with its `contentDescription` and its value. A switch with a callback needs one: a missing or blank one throws an `IllegalArgumentException`.
- **Size:** the switch has the platform's own size, and with a callback takes at least 44 points of height on iOS and 48 dp on Android. A larger `modifier` gives it more room and leaves it in the centre.

A change that UIKit or Android delivers after the switch has been removed calls nothing.

### A row with a switch

In a list of settings, make the whole row the control. Pass `null` as `onCheckedChange`, so that the switch only shows the value:

```kotlin
Row(
    Modifier.fillMaxWidth()
        .toggleable(wifi, role = Role.Switch) { wifi = it }
        .heightIn(min = 56.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Wi-Fi", Modifier.weight(1f))
    NativeSwitch(checked = wifi, onCheckedChange = null)
}
```

A tap anywhere in the row changes the value, and a screen reader hears one switch with the text of the row. If the row is disabled, pass the same `enabled` to `toggleable` and to the switch.

On iOS the switch is a UIKit view over the Compose content, so [the limits of the buttons](#limits-on-ios) apply to it too.

## Sections and list items

`CobraSection` and `CobraListItem` draw shared list and settings screens in Compose to match each platform: an inset grouped list on iOS, and Material 3 `ListItem` rows on Android.

```kotlin
CobraSection(
    header = "Account",
    footer = "Changes apply to all your devices the next time they connect.",
) {
    CobraListItem(
        title = "Profile",
        subtitle = "Name, email and photo",
        icon = profileIcon,
        trailing = CobraListItemTrailing.Disclosure,
        onClick = openProfile,
    )
    CobraListItem(
        title = "Language",
        trailing = CobraListItemTrailing.Value("English", disclosure = true),
        onClick = openLanguage,
    )
    CobraListItem(
        title = "Notifications",
        trailing = CobraListItemTrailing.Switch(notificationsOn, onChange = setNotifications),
    )
    CobraListItem(
        title = "Sign out",
        role = NativeButtonRole.Destructive,
        onClick = signOut,
    )
}
```

- **Trailing parts (`CobraListItemTrailing`):** `None`, `Disclosure` (a chevron on iOS, nothing on Android), `Checkmark` (also marks the row as selected for screen readers), `Value(text, disclosure = false)` and `Switch(checked, onChange)`.
- **iOS:** draws an inset grouped card using `CobraTheme.colors`, `CobraTheme.typography` and `CobraTheme.spacing`. Place sections on `CobraTheme.colors.groupedBackground` separated by `CobraTheme.spacing.sectionVertical`. Leading icons use `CobraTheme.colors.accent` (or `destructive` / `tertiaryLabel` when destructive or disabled), matching UIKit list rows. Each direct child of `CobraSection` is one row; hairline separators sit only between rows and start at each row's title, with none above the first row or below the last, including as rows come and go.
- **Android:** draws Material 3 `ListItem` rows using the surrounding `MaterialTheme`, with Material 3 leading-icon colours, no separators and no disclosure chevrons.
- **Interaction:** a tap on a row with `onClick` runs the current callback once; a tap anywhere on a switch row reports the new value once. Passing `onClick` together with `CobraListItemTrailing.Switch` throws `IllegalArgumentException`. A row with neither `onClick` nor `Switch` does not react to touch, and `enabled = false` ignores taps.
- **States and roles:** pressed, `selected`, `enabled = false`, and `role = NativeButtonRole.Destructive` each use the platform's colours.
- **Large text:** when a row has `CobraListItemTrailing.Value` and the title and value do not fit on one line, the value moves below the title so text wraps without truncation or ellipsis.
- **Accessibility:** each row is exposed as one merged platform accessibility element carrying its title, subtitle, value, role and state, and each section `header` is exposed as a heading. A switch row is a single switch element whose embedded `NativeSwitch` is display-only so vertical drags starting on the switch scroll the page without changing it.

## Action groups

`NativeActionGroup` puts two or more actions side by side with equal sizes, or stacks them when they do not fit. One action can [fill the row](#a-main-action-that-fills-the-row) beside smaller ones.

```kotlin
NativeActionGroup {
    NativeButton("Report", onClick = { report() })
    NativeButton("Complete job", onClick = { complete() }, style = NativeButtonStyle.Prominent)
}
```

Each direct child is one action. Your app can use its own Android buttons and other composables. An action must meet two conditions:

- It answers Compose's intrinsic size queries. The group asks for its size before it measures it.
- It keeps to the size it is given. An action with `Modifier.requiredWidth` does not, so it can be wider or narrower than its place.

Buttons, text, `Row`, `Column` and `Box` meet both, unless a modifier such as `requiredWidth` sets another size. `BoxWithConstraints`, lazy lists and other content built on `SubcomposeLayout` do not answer the queries, and fail with Compose's own error.

- **Side by side:** every action gets the same width, and the largest height that one of them asks for. For buttons and text, that is the height of the tallest. Together with the spaces between them, they fill the group.
- **Stacked:** each action is as wide as the group and has its own height, in the declared order. An action that takes less than the largest height it asks for leaves the rest free at the end of the group. Buttons and text do not.
- **The decision:** the actions are side by side when an equal share of the width is enough for the widest of them. For a button, that is its label on one line. The group decides again when its width, a label or the text size changes. It never compares a font scale.
- **State:** both arrangements keep the same actions, so nothing they remember is lost. On iOS the `UIButton`s stay the same objects.
- **Order:** in a right-to-left layout, side by side actions run from right to left. Screen readers follow the declared order in both arrangements, if each action is itself the button or the text, or is a container that is set up as shown below. On Android, the Tab key follows the declared order too. On iOS, the group adds nothing of its own to keyboard focus, and promises nothing about it.

An action that is a container, such as `Box`, `Row` or `Column`, needs `isTraversalGroup`, even with one button inside. Without it, screen readers read what is inside by its place on the screen, not in the order of the actions:

```kotlin
Column(Modifier.semantics { isTraversalGroup = true }) {
    Text("Not finished")
    NativeButton("Complete job", onClick = { complete() })
}
```

The group fills the width it is offered. With no limit on the width, as in a horizontal scroll area, the actions are side by side, each as wide as the widest. One action fills the group. No action takes no space. `spacing` sets the space between the actions in both arrangements, and is `12.dp` unless you change it.

A height that you set on the group, for example with `Modifier.height`, applies to side by side actions and to a single action. Stacked actions keep their own heights, so they can end before the group does or go past it. Leave the height free if the group can stack.

A parent can ask for the size before it places the group. `Modifier.width(IntrinsicSize.Max)` gives the width that fits the actions side by side. `Modifier.height(IntrinsicSize.Min)` gives the height the group has at that width.

The group has one row or one column. It does not choose a primary action, move actions into a menu or stay at the bottom of the screen.

### A main action that fills the row

**From 0.6.0.** Put `Modifier.fillRemainingWidth()` on the main action, to have it beside a smaller one such as "Back":

```kotlin
NativeActionGroup {
    NativeButton("Back", onClick = { back() })
    NativeButton(
        "Continue to payment",
        onClick = { pay() },
        Modifier.fillRemainingWidth(),
        style = NativeButtonStyle.Prominent,
    )
}
```

- **Side by side:** each other action has the width it asks for, which for a button is its label on one line. The main action takes the rest. The heights are equal, as in every group.
- **The decision:** the actions are side by side while every one has the width it asks for. So a long main label can stay in the row where equal widths would stack.
- **Stacked,** or as the only action, it looks as it does without the modifier. Adding or removing the modifier keeps the same actions.
- **With no limit on the width,** every action has the width it asks for. If you set a smallest width that leaves more, the main action takes that too.
- **One action at most.** A second one throws `IllegalArgumentException`. The modifier exists only inside the group and belongs on the action itself, not on something inside it.

If your app passes the actions in a variable of type `@Composable () -> Unit`, write `NativeActionGroup { actions() }` from 0.6.0.

## Segmented controls

`NativeSegmentedControl` is a choice of one from two to five options that the platform draws: a `UISegmentedControl` on iOS and Material 3 single-choice segmented buttons on Android.

```kotlin
NativeSegmentedControl(
    segments = listOf(
        NativeSegment(id = "system", label = "System"),
        NativeSegment(id = "light", label = "Light"),
        NativeSegment(id = "dark", label = "Dark"),
    ),
    selectedId = appearance,
    onSelected = { appearance = it },
)
```

Your app owns the selection:

- **A tap on another segment** calls `onSelected` once with its ID. A tap on the selected segment calls nothing.
- **The control shows `selectedId`.** If your app does not pass the new ID, the iOS control moves its selection back. If your app must first save the choice, pass the new ID at once and the old one again if the save fails.
- **`null` selects nothing. From 0.6.0.** See [No selection yet](#no-selection-yet).
- **IDs stay, labels change.** You can change labels and add, remove or reorder segments. The selection stays on its ID.
- **Invalid input throws `IllegalArgumentException`:** fewer than two or more than five segments, a repeated ID, or a `selectedId` that is not `null` and that no segment has. When you remove the selected segment, pass another `selectedId` or `null` in the same update.

`enabled = false` applies to the whole control. It shows the platform's disabled look and ignores taps. A tap that UIKit or Android delivers after the control has been removed calls nothing.

A screen reader hears each segment once, with its label and whether it is selected. The segments of a disabled control are reported as unavailable. UIKit leaves that out for the selected one.

- **Colours:** iOS uses the system's own, and follows the view controller the control is in. It does not use `CobraTheme`. Android uses the `MaterialTheme` around the call: `secondaryContainer` for the selected segment and `surface` for the others. The theme that `CobraTheme` applies by default has no `secondaryContainer`, so pass `applyMaterialTheme = false` to keep your own.
- **Android shows no check mark.** The selected segment has its own fill. The mark would take the room of about three letters from every label.

### No selection yet

**From 0.6.0.** For a question that the person has not answered, pass `null` as `selectedId`:

```kotlin
var answer by remember { mutableStateOf<String?>(null) }

NativeSegmentedControl(
    segments = listOf(NativeSegment(id = "yes", label = "Yes"), NativeSegment(id = "no", label = "No")),
    selectedId = answer,
    onSelected = { answer = it },
)
```

No segment is highlighted, and a screen reader hears none as selected. The first tap calls `onSelected` once, as any other. If your app does not pass the new ID, nothing stays selected. A tap never removes a selection. To go back to no selection, pass `null` again, for example from a button of your own.

### Find a segment in a UI test

**From 0.6.0.** A label changes with the language. Give each segment a `testTag` instead, and find it by that:

```kotlin
NativeSegment(id = "yes", label = "Yes", testTag = "answer-yes")
```

- **Android:** it is the test tag of the segment's button, for `onNodeWithTag`.
- **iOS:** it is the `accessibilityIdentifier` of the segment, for XCUITest: `app.segmentedControls.buttons["answer-yes"]`.

The tag can change, and stays on its segment when labels, the number of segments or their order change. Screen readers do not read it. Without a tag, a segment has none.

### Size and long labels

Every segment has the same width. The control is as wide as its labels need unless the `modifier` sets a width, and at least 44 points high on iOS and 48 dp on Android. A parent can ask for its size before it places the control, as with `NativeButton`.

- **iOS:** labels follow the system text size, which UIKit's own do not. If they do not all fit on one line, every label gets the largest size that fits with 6 points free at each side, but never less than UIKit's standard 13 points. UIKit alone would leave 4, and large letters would touch the round ends of the selected segment. A label that is too long even at that size is cut off with an ellipsis. Its accessibility label is still the full label, and VoiceOver reads all of it.
- **Long press on iOS:** at the largest accessibility text size, a long press shows the full label of the pressed segment in UIKit's large content viewer. It selects nothing, and works on a disabled control too. Without this, UIKit would show a list of all the labels, in which a tap selects.
- **Android:** labels wrap and the whole control grows taller. A word that is wider than its segment is hyphenated where Android can. Otherwise it breaks at any letter without a hyphen. In a very narrow segment, that can happen in a language that Android knows too.

Keep labels to one short word, and use fewer segments or the full width in a narrow window.

On iOS the control is a UIKit view over the Compose content, so the [limits of `NativeButton` on iOS](#limits-on-ios) apply to it too.

## Navigation contract

The caller issues opaque context, physical mount, entry and operation identities.
Keep the context stable during same-context loading; issue a different context
when retiring it, a new mount for each physical host lifetime, a new entry for
each opening and a new operation ID for each request. Repeated destination keys
do not identify the same entry. An optional tab key identifies a host within its
context. These values carry no account credentials or product permission.

`NavigationRequest` describes one approved push, pop or replacement. A pushed
entry names its source as parent; a replacement retains the actual parent; a
pop names the exact returning parent. The caller supplies those entry IDs from
the owning platform host. `Accepted` reports admission, while `Committed`
reports the actual visible entry after completion. `Cancelled` and `Rejected`
are terminal refusals for that request and report no successful transition.
`Cancelled` does not say that the stack change of the request was undone.
`committedEntry` returns a recipient only for an exact request identity and
expected committed entry, including its host. This is correlation, not a live
ownership check, event-ordering engine or deduplication mechanism. The actual
host must validate ownership, track pending operations and report native
completion; a cancelled interactive pop must not emit `Committed`.

Toolbar values belong to an exact entry. Labels are supplied/localised by the
caller; action IDs are opaque. A renderer must refuse disabled or busy actions.
`AllowOuterPop` permits an outer exit; `Consumed` retains the entry while its
existing owner handles or refuses the exit. These declarations do not install
toolbar callbacks, exit handlers or native receivers.

Keep destination resolution stable throughout an execution, including inside outcome callbacks. Give each navigation occurrence a key whose equality distinguishes that occurrence. Schedule a replacement host after the current callback returns.

Both modules' compiler-generated `api/` snapshots contain Android
and both iOS ABIs. On an Apple Silicon Mac, use
`./gradlew :cobra-ui:checkKotlinAbi :cobra-navigation:checkKotlinAbi` to check
them. After intentionally reviewing an API change, run the affected module's
`updateKotlinAbi` separately, then run `checkKotlinAbi` in a new invocation.
Updating and checking the same snapshot in one Gradle invocation is not supported.
Unsupported targets cannot be inferred from old snapshots. The existing Apple
extraction lane retains navigation ABI proof; the independent consumer also
checks the UI snapshots explicitly. The Android-only lane continues to work
without Apple SDKs.

## Android Navigation 3 host

`AndroidNav3NavigationHost` executes on the exact caller-owned `NavBackStack`
rendered by a single-pane `NavDisplay`. Its opaque entry resolver and key factory
are supplied by the caller. Request admission emits `Accepted`; only the actual
resumed receiving entry emits `Committed`. During animation there is no visible
settled entry. A cancelled native gesture leaves the key and draft intact and
publishes no completed pop. The caller continues to own exit policy and writes.

`visibleEntries` exposes the settled receiving address as a read-only `StateFlow`.
It becomes null before an `Accepted` callback and publishes the receiving address
before `Committed` is delivered. Hidden, transitioning and retired hosts expose no
settled address. Consumers can await this renderer-owned signal after their own
account, source and exit-policy admission.

Construct the host on the main thread with a live containing owner. Retire the
concrete instance when its composition root is disposed. A successor can adopt the same physical stack;
retired callbacks cannot modify or acknowledge that successor. Issue a fresh
mount identity for the successor. The adapter binds descriptors to concrete keys;
an external replacement cannot inherit authority by copying an entry ID. An
intentionally replaced external stack needs a new host admission. Entry IDs identify
lifetimes: a removed entry ID must not be reused within the host's lifetime.

Build entries on each composition with `host.entries { key -> Content(key) }`,
pass them to `rememberDecoratedNavEntries(entries = ..., entryDecorators = ...)`,
then to `NavDisplay(entries = ..., onBack = ...)`. Retain the caller's
`rememberSaveableStateHolderNavEntryDecorator` and
`rememberViewModelStoreNavEntryDecorator`; the adapter does not replace their
state or disposal owners. This explicit entries overload also refreshes content
and lifecycle binding when a successor adopts a retained stack. Nav3's
`backStack`/`entryProvider` overload caches the provider by keys and is unsuitable
for that handover. `onBack` calls `host.onBack()` only after caller policy permits
the completed exit; guarded/dirty/inner exits remain consumer responsibilities.

A user can press Back while a page is still opening or closing, so `onBack` can be
called at that time too. That Back replaces the pending operation and does not wait
for its transition. The pending operation ends as `Cancelled`. In the same call, a pop
with its own operation ID is `Accepted`. It is `Committed` when the parent has settled.
The entry of a push that ends in this way counts as used. The stack change of a pop or
replacement that ends in this way stays: the page that it removed does not come back.
Read the stack, or wait for the next `Committed`, to know which page is open.

If your outcome callback changes the stack or retires the host when it receives this
`Cancelled`, the Back stops there. It also stops when the callback calls `host.onBack()`
and that call starts a pop of its own. For a page that has not been drawn yet, that call is
`Rejected` and the first Back goes on. `execute()` is always `Rejected` inside this
callback, because no page has settled, and the Back goes on.

If another page can open above a guarded page, run the exit policy of the guarded page in
the `onBack` that you give to `NavDisplay`, before you call `host.onBack()`. Use the last
key of the stack to find the page that the Back would remove, because `visibleEntry` is
null during a transition. A Back handler inside the guarded page is not enough in this
case. While the other page covers it, the guarded page is not composed and has no handler.
If two Backs arrive before Compose draws again, the second one removes the guarded page
before its handler can ask.

For a page that is always on top, a Back handler inside the page is enough from the moment
that the page is composed. The task editor of the sample does this, because no page opens
above it. A Back that arrives earlier removes the page before its handler exists. The user
has not seen the page then and cannot have changed anything in it. If that Back must be
refused too, run the exit policy in `onBack`, as above.

A Back does nothing when no parent is left, such as during a pop to the root. The
pending operation then continues. During a transition, a Back also does nothing when the
stack or its entries are not the ones that the host expects. If you change the stack
yourself during a transition, do not wait for `Committed`: the host ends the pending
operation as `Cancelled` when it sees the change, with or without a Back.

Only `onBack` replaces a pending operation. `execute()` still answers `Rejected` until
the pending operation has ended, also for a pop. A Back button that calls `execute()`
therefore does nothing while a page is opening, and the app sees the outcome.

For a push or replacement, if `resolve` no longer returns the admitted entry for the new
key when `onOutcome(Accepted)` returns, the operation ends as `Cancelled` before the stack
changes, and its entry ID is not consumed.

`ComposeNav3NavigationHost` is shared by Android and iOS Compose fallback hosts.
Its Compose source set pins `org.jetbrains.androidx.navigation3:navigation3-ui:1.2.0`;
Android resolves `androidx.navigation3:navigation3-runtime:1.2.0` as its platform runtime.
The Swift physical host keeps owning its UIKit stack.

The independent Android consumer's normal `PackagingActivity` opens Gallery.
Tasks uses the extracted Nav3 adapter and per-entry ViewModel ownership. Its
caller parks the Tasks stack when opening Gallery and retires the outgoing mount
so old editor actions cannot affect the successor. On return, the caller
revalidates the retained task against local data and resets a removed task's
stack to its root. Back from the Tasks root returns to Gallery.
The sample is synthetic and makes no backend request. Its host tests cover exact
Save/Cancel return, blank titles, dirty confirmation, refused/consumed exits and
cancelled/completed predictive Back. Library host tests also cover replacement,
stale/duplicate requests, successor adoption, entry disposal and fresh re-entry.

## Native host execution

The Swift package exposes equivalent opaque `CobraNavigation*` values without
requiring a Kotlin framework. `CobraNavigationHost` takes a native controller
at its single root, a destination factory and an outcome callback. It executes
approved operations on that controller and observes `willShow`/`didShow` for
native interactive completion/cancellation. It forwards optional native
transition-delegate behaviour to the previous delegate and restores that delegate
on retirement when it still owns the controller. Per-controller metadata and one
pending request provide correlation; UIKit owns the only stack. Call `retire()`
when the containing host/context is removed. Do not reuse its mount identity for
a new physical host.

The Swift host also accepts `replaceAboveRoot(entry)` for an already-approved
history replacement. The entry names the retained root as its parent. One
native `setViewControllers` transition replaces the managed history with that
root and the new entry; it keeps the same host identity and delegate. A wrong
parent, duplicate live ID or foreign controller rejects the operation. Its
outcome describes the replacement, rather than inventing successful pops for
the discarded entries. The caller retires its application route authority and
maps confirmed outcomes to its feature policy.

`retireReturningToRoot()` additionally returns to the exact original root when
the live host still owns the whole current native stack. It revokes ownership
before callbacks, cancels pending work and emits no committed feature result.
An unmanaged controller or replacement owner prevents removal; an obsolete host
cannot reset a newer mount. The ordinary `retire()` keeps its existing behaviour
and does not remove controllers.

For retained SwiftUI hosts, `CobraNavigationStack` uses the caller's native
path binding and destination content. `CobraControllerHost` retains supplied
controller content, assigns a mount lifetime and reads the current dismantle
callback. `CobraEntryLifetime`/`CobraStackLifetime` retain entry metadata
needed by the caller's teardown; they do not execute navigation.

`CobraSystemBackBridge` receives an opaque entry, current exit callback,
one-shot permit and a registry owned by that host. Reconfiguration within the
same host uses current callbacks; replacing the registry permanently retires its
old handlers before binding the new scope. Give the new registry to the bridge of
every page that had the old one. Until the bridge of a page below the top one has it,
the Back button on that page does nothing, whether or not the top page has a bridge.
A Back swipe is not guarded there in that time. A guarded page on top gets such a Back
button from the new registry too, and keeps it until its own bridge has that registry.
It goes without only if it is the page that the old registry last guarded in this stack
and its own bridge performs the replacement: that bridge installs the next guard at once.
A page that is in another stack by then gives Back to UIKit, unless something else guards
it there. Retiring a registry without a
replacement gives Back to UIKit again on every page that the registry guarded, also on
pages below the top one. A handler that something else installed later stays.
`CobraChildSystemBackBridge`
preflights an enclosing child without interpreting the child's command.
Dismantling permanently retires its native bridge controller and queued work.
It removes only its own installed Back action, preserving a newer handler.
A replacement handler also retires the old bridge before any delayed SwiftUI update can reclaim Back.

Both bridges cover these ways back: a tap on Back, holding Back, a swipe, and
VoiceOver's escape gesture (a two-finger scrub). Each of them asks the bridge.
UIKit answers the escape gesture by going back without running the Back action, so the
bridge gives the navigation bar an answer that runs it, also while `hidesBackButton`
is set. That includes the gesture made inside the screen, which UIKit passes to the bar
when nothing there answers it. An open search closes first, as without a bridge. Screens
without a bridge keep UIKit's answer, and so do the root of a stack and a screen whose
bridge was removed or retired.

The first page of a stack has nothing to go back to. A bridge on it shows no Back button and asks
nobody, until another page comes below it.

A screen with either bridge has no history menu, and neither has any screen above it in
the same stack. UIKit's list of earlier screens, which opens when Back is held, leaves
without asking the bridge, and from a screen above it also removes the guarded screen.
Holding Back and lifting the finger therefore does what a tap does. On the guarded screen
the bridge asks once. On a screen above it, Back goes back one screen, and that screen
needs no bridge of its own for this. This also holds while leaving is allowed, so Back
behaves the same before and after the first change. The button keeps its look, title and
label, and a `backBarButtonItem` of the app is not touched. The menu is there on screens
below the guarded one and in a stack without a bridge. It is back after the bridge
is removed or retired, except on a screen that still has a live bridge on it or below it
in the same stack. SwiftUI can put off an update of a page that another one covers. A
bridge that its page drops at that time stays live until SwiftUI updates the page, at the
latest when the page shows again. The menu is turned off as each touch starts, so an
input that opens it without a touch is not covered.

From iOS 26, a Back swipe can start anywhere on the page. On a page with either
bridge, a drag that scrolls a horizontal `UIScrollView` back towards its start belongs to
the row, if it starts more than 24 points from the leading edge: the row scrolls and the
bridge does not ask. A swipe that starts within those 24 points still asks, and so does a
swipe over a row that is already at its start. On the simulators tested (iOS 26.5 and 27.0)
UIKit's own edge area is narrower than that, and over a scrolled row a finger that moves
at once does not start its edge swipe. The row can therefore still scroll after the
bridge has allowed the exit, as it does without a bridge. The bridge cannot recognise a
horizontal list drawn by Compose, because it is not a `UIScrollView`. A drag that scrolls
such a list back still asks.

For this, the drags of the content in the page wait for UIKit's edge swipe from iOS 26. UIKit
has no way to take that back, so it stays for as long as the page does, also after its bridge
is removed. A drag at the very edge can then go Back instead of moving the content.

`CobraDeferredExitResponse` releases or cancels the exact entry/token pair
after gesture settlement. Supply release/cancel callbacks and, when necessary,
a content-gesture integration predicate; the package contains no application
notification names or recogniser-class guesses.

The bounded Tasks consumer owns local task data, per-editor drafts and exit
policy. Save normalises its exact task/draft together, even when a caller guard
retains the editor. Blank titles disable both Save entry points. A child consumes
Back before its native leaf, and a dirty exit presents the extracted platform
confirmation after settlement. Real UIKit interactive tests require an active
`UIWindowScene` and therefore live in the hosted consumer test target; hostless
Swift-package tests cover nonanimated mechanics and callback/identity lifetimes.

### Search on iOS

Cobra UI has no shared search control. On iOS, attach a native `UISearchController`
to the `navigationItem` of a page controller that your app makes in Swift around a
Compose controller, as `PackagingScene.swift` does for its pages:

```swift
final class SearchablePageController: UIViewController, UISearchResultsUpdating, UISearchBarDelegate {
    private let content: UIViewController
    private let onQueryChange: (String) -> Void
    private let search = UISearchController(searchResultsController: nil)

    init(title: String, content: UIViewController, onQueryChange: @escaping (String) -> Void) {
        self.content = content
        self.onQueryChange = onQueryChange
        super.init(nibName: nil, bundle: nil)
        self.title = title
        search.obscuresBackgroundDuringPresentation = false
        search.searchResultsUpdater = self
        search.searchBar.delegate = self
        navigationItem.searchController = search
        navigationItem.hidesSearchBarWhenScrolling = false
        definesPresentationContext = true
    }

    required init?(coder: NSCoder) { return nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        addChild(content)
        content.view.frame = view.bounds
        content.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(content.view)
        content.didMove(toParent: self)
    }

    func updateSearchResults(for searchController: UISearchController) {
        onQueryChange(searchController.searchBar.text ?? "")
    }

    func searchBarCancelButtonClicked(_ searchBar: UISearchBar) {
        onQueryChange("")
    }
}

let root = SearchablePageController(title: "Tasks", content: taskListController) { [tasks] in tasks.searchQuery = $0 }
```

- **Ownership:** Swift owns the `UISearchController` and its search field, the app's shared Kotlin state owns the query (`tasks.searchQuery`) and filters the items, and Compose draws the filtered results.
- **Limit:** a page created inside `CobraTabStacks` does not expose its `navigationItem` to the app, so this pattern applies only to pages your app builds directly in Swift (for example with `CobraNavigationHost` and `CobraTabHost`), not to `CobraTabStacks` pages.
- **Android:** use Material's search bar (`SearchBar`) in Compose.

### A list beside its detail

Available on Android and iOS. `CobraListDetailHost` shows a list beside the detail of its
selected item on an iPad, an open iPhone Duo, an Android tablet and an open Android foldable. Where there is room for
only one part, it shows the list or the detail. There is one host in the Swift package and one
[in Kotlin for Android](#a-list-beside-its-detail-on-android).

#### A list beside its detail on iOS

It needs iOS 16.

```swift
let recipes = CobraListDetailHost(
    identity: CobraNavigationHostIdentity(context: "recipes", mount: UUID().uuidString),
    list: makeRecipeList(),
    listEntry: CobraNavigationEntry(id: "recipes", destination: "Recipes", parentID: nil),
    emptyDetail: makeChooseARecipePage(),
    makeController: { entry in makeRecipePage(entry) },
    mayLeaveDetail: { visible, answer in askAboutUnsavedChanges(visible, then: answer) },
    onSelectionChange: { entry in markInList(entry?.destination) }
)
window.rootViewController = recipes.splitViewController
```

Call `recipes.select("Bean soup")` when someone taps an item. The text becomes the `destination` of the
entry that `makeController` gets. Open and close pages above the detail with `recipes.navigation`,
a `CobraNavigationHost`: `push` and `pop` work as in any other stack. Do not push or pop on the
navigation controllers yourself, and keep the host as the delegate of `splitViewController`.

Call `recipes.retire()` when you remove the split view from your app. The host does not notice the removal
itself. Without `retire()`, an open question of `mayLeaveDetail` still counts if you show the same split view
again. A tab that is not in front and a page below a full-screen one are not removed, so do not retire them.

UIKit decides whether there is room for both parts, also when someone rotates an iPad, resizes a window
or folds an iPhone Duo. The pages move, and are not made again, so text, scroll position and the pages above the
detail stay. An open detail stays in front when the window becomes narrow. The keyboard may close.

- The host holds the selection. In a wide window with nothing selected, it shows `emptyDetail`.
- Back goes from the detail to the list only while one part is shown, and it clears the selection.
  In a wide window the list cannot be hidden, and the detail has no Back button. Pages above the detail go back one by one in both layouts.
  A page stays when the layout changes before its Back swipe ends, or within a few milliseconds after it. UIKit
  reports both in the same way. Nothing is lost, and the person can swipe again.
- `mayLeaveDetail` is asked when another item is selected. Call the closure once, now or later. With `false`
  the old item stays open and selected. Until the answer, and while a page is made, opens or closes, `select` does nothing. An answer that comes after the detail
  has closed does nothing. Folding the device does not end the question.
- Back does not call `mayLeaveDetail`. Guard it with a Back bridge on the page, as in any other stack.

On a half-open iPhone Duo, UIKit puts the fold between the two parts. The safe area keeps the content of
the detail away from it, so let your page respect the safe area.

UIKit gives the list's column a colour of its own in dark mode. Give your list a background that also
covers the area under the bars.

#### A list beside its detail on Android

The Kotlin host works on a Navigation 3 stack that your app owns. The first entry is the list, the second is the
detail, and later ones are pages above the detail.

```kotlin
data class RecipeKey(val entry: NavigationEntry) : NavKey
val root = NavigationEntry(NavigationEntryId("recipes"), NavigationDestinationKey("Recipes"), parentId = null)

@Composable
fun Recipes() {
    val stack = rememberSaveable(saver = recipeStackSaver) { NavBackStack(RecipeKey(root)) }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val recipes = remember(stack) {
        CobraListDetailHost(
            identity = NavigationHostId(NavigationContextId("recipes"), NavigationMountId(UUID.randomUUID().toString())),
            backStack = stack, owner = owner, scope = scope,
            resolve = { it.entry }, key = ::RecipeKey,
            mayLeaveDetail = { visible, answer -> askAboutUnsavedChanges(visible, answer) },
        )
    }
    DisposableEffect(recipes) { onDispose { recipes.retire() } }

    CobraListDetail(recipes, emptyDetail = { ChooseARecipe() }) { key ->
        when (key.entry.parentId) {
            null -> RecipeList(marked = recipes.selection?.destination, onTap = recipes::select)
            root.id -> RecipePage(key.entry, showsBack = !recipes.showsListAndDetail)
            else -> PageAboveTheRecipe(key.entry)
        }
    }
}
```

`select`, `selection`, `mayLeaveDetail`, `onSelectionChange` and `retire` do the same as on iOS, and the question
of `mayLeaveDetail` follows the same rules. These points are different:

- **Room for both parts:** a window of 840 dp or wider, which is Material's rule. Many foldables are narrower than
  that when they are held upright. Give `CobraListDetail` the full width of the window.
- **Back:** in a wide window, Back on the detail goes to whatever is outside the host. Pages above the detail go back
  one by one in both layouts. Draw your own Back button on the detail while the host's `showsListAndDetail`
  is false.
- **Folding, rotating and resizing:** the pages are drawn again in the new layout. State in `rememberSaveable` stays,
  also the scroll position of `rememberLazyListState`. State in `remember` does not. The keyboard may close.
- **A new activity:** Android can start your activity again, for example after it was in the background. Save the
  stack, as below, and give the new host a new mount. Then the same pages are open again.
- **Pages above the detail:** open and close them with `recipes.navigation`, an `AndroidNav3NavigationHost`.
- **`onSelectionChange`:** runs after the stack has the new detail, while its page is still opening (after `Accepted`
  and before `Committed`).
- **`mayLeaveDetail`:** call its answer function on the main thread.
- **The fold:** side by side, the list and the detail stay clear of a vertical fold that separates the screen. In a
  window narrower than 840 dp the one page fills the window, so it crosses such a fold. A dialog is a window of its own
  in the middle of the screen, so it can cross the fold too.

A saver for the stack above:

```kotlin
val recipeStackSaver = listSaver<NavBackStack<RecipeKey>, String>(
    save = { stack ->
        stack.flatMap { listOf(it.entry.id.value, it.entry.destination.value, it.entry.parentId?.value.orEmpty()) }
    },
    restore = { saved ->
        NavBackStack(*saved.chunked(3).map { (id, destination, parent) ->
            RecipeKey(NavigationEntry(NavigationEntryId(id), NavigationDestinationKey(destination),
                parent.ifEmpty { null }?.let(::NavigationEntryId)))
        }.toTypedArray())
    },
)
```

`CobraListDetail` keeps the saved state of each page. If you pass your own `entryDecorators`, for example for view
models, include `rememberSaveableStateHolderNavEntryDecorator()`.

## Native tabs and container canvas

`CobraTabHost` receives a bound selection, `CobraTabDescriptor` values and
a content factory. Each descriptor supplies a stable caller ID, title, system
symbol and integer badge. SwiftUI owns the native tabs; the package does not
choose an available tab or interpret a persona, permission or authentication
state. Keep descriptor IDs stable across label, badge and appearance updates.
Caller content can use `CobraControllerHost` to retain its physical
controller until the tab or containing shell is actually removed. Temporary
invisibility does not end that lifetime.

`CobraTabBarAppearance` builds and synchronously installs the legacy native
material using a caller-resolved tint in all three item layouts. Install it
before the first legacy tab render; `CobraTabBarRenderingMode.resolve`
distinguishes that path from the system's iOS 26+ floating glass. The package
does not read application preferences or recreate content to change a colour.

### Tabs with page stacks in one Swift file

`CobraTabStacks` shows native tabs with a native page stack in each. The app gives it the tabs and a
function that makes the page of a destination. It makes the hosts, the identities and the Back bridges itself. The
[README](../README.md#a-new-app-with-native-ios-navigation-cobratabstacks) has the steps for a new app, and the sample
has them in `ShortSetup.swift` and `IosApp.kt`.

- **Destinations** are strings that you choose, such as `recipes` or `edit/42`. The `id` of a tab is the destination of
  its first page.
- **`stack.open(destination)`** opens a page above the page that got this `stack`. **`stack.close()`** closes that page
  without asking, for "Discard" and after "Save". Both do nothing while the page is not the visible one of its tab, and
  while a page moves, so a second fast tap opens nothing. Call them on the main thread. The first page of a tab does not
  close. A page also closes while another tab is shown, for example when a slow save ends.
- **`mayClose`** is called before Back closes a page: a tap on Back, holding it, a swipe, or VoiceOver's escape gesture.
  When it returns `false`, the page stays and **`askToClose`** is called once, so that the app shows its question. After
  a swipe that is when the finger has lifted. A swipe that the person takes back asks nothing. Do not ask in `mayClose`
  itself: it also runs for a swipe that is not finished. The first page of a tab has no Back, so nothing asks there.
- **Tabs:** the pages of a tab stay open while another tab is shown. Changing the tab does not ask. Give all tabs at the
  start, and keep their ids. Their titles, symbols and badges can change.
- **Keyboard and bars:** a page fills the screen behind the bars, and nothing makes room for the keyboard. In Compose,
  use `safeDrawingPadding()` or the window insets.

`CobraPage` in Kotlin has the same four values as the Swift `CobraStackPage`, so that the Swift file only passes them on.
A page written in SwiftUI or UIKit can be a `CobraStackPage` without Kotlin.

#### Page title and trailing toolbar buttons

A shared Kotlin page can describe its navigation bar title and trailing buttons with `CobraToolbar` and
`CobraToolbarAction`, and pass `CobraPage(toolbar = toolbar, controller = controller)` to Swift:

```kotlin
var note by mutableStateOf("")
var saving by mutableStateOf(false)
lateinit var toolbar: CobraToolbar

fun syncToolbar() {
    toolbar.actions = listOf(
        CobraToolbarAction(
            id = "save",
            label = "Save",
            enabled = note.isNotBlank() && !saving,
            busy = saving,
            busyLabel = "Saving",
            onClick = {
                saving = true
                syncToolbar()
            },
        ),
    )
}

toolbar = CobraToolbar(title = "Apple cake")
syncToolbar() // Starts disabled while note is empty.

CobraPage(
    toolbar = toolbar,
    controller = createCobraUIContentController {
        OutlinedTextField(
            value = note,
            onValueChange = {
                note = it
                syncToolbar() // Rebuilds actions so Save enables when text is entered.
            },
            label = { Text("Your note") },
            enabled = !saving,
        )
    },
)
```

Update `toolbar.title` and `toolbar.actions` on the main thread as the page's state changes (for example disabled while a
note is empty, enabled after editing, and `busy = true` with `busyLabel = "Saving"` while saving). Keeping an action's
`id` keeps its mounted bar button without replacing the page's content controller. An action with a known SF Symbol in
`systemImage` shows the symbol; any other shows `label`. While `busy` is `true`, the button shows a native spinner with
`label` and `busyLabel` for VoiceOver and ignores taps. A blank `label` or duplicate `id` throws `IllegalArgumentException`.

In the app's Swift file, add a one-line conformance for each Kotlin type and pass `page.toolbar` to `CobraStackPage`:

```swift
extension CobraToolbarAction: @retroactive CobraStackToolbarAction {}
extension CobraToolbar: @retroactive CobraStackToolbar {}

CobraStackPage(toolbar: page.toolbar, controller: page.controller, mayClose: page.mayClose, askToClose: page.askToClose)
```

What stays in Swift: Swift still draws the bar buttons and owns the navigation bar, the tabs, bar backgrounds, and the
page stacks. Tabs, bar backgrounds, search bars, leading or menu bar buttons, and moves between pages are not described
from `CobraToolbar`. The sample demonstrates the Save button's disabled, enabled, and busy states in `IosApp.kt` and
`ShortSetup.swift` (launched with `--toolbar`).

What `CobraTabStacks` does not do:

- Holding Back never opens UIKit's list of earlier pages, on any page.
- Leading bar buttons, bar menus, and prominent or destructive bar button styles are not part of `CobraToolbar`.
- Open pages do not return after iOS ended the app.
- An item in a list beside its detail, as on an iPad, needs
  [`CobraListDetailHost`](#a-list-beside-its-detail-on-ios).

For these, use `CobraTabHost` and `CobraNavigationHost` directly, as `PackagingScene.swift` in the sample does.

## Integration notes

- Date selection leaves rejected or out-of-bounds candidates uncommittable (Done/Confirm disabled) without searching open-ended ranges or throwing when bounds are absent. Updating `bounds` or `selectable` keeps a valid in-progress selection intact.
- iOS sheet and step-sheet presenters track UIKit presentation acceptance across frames and retry when UIKit declines during an overlapping transition.
- Treat iOS menu expansion callbacks as touch feedback. An outside tap can dismiss an open menu without a corresponding callback.
- Apply iOS navigation results from the committed outcome. The visible-entry lookup reflects UIKit's top controller, which can change during an interactive transition.
- Keep the iOS system Back bridge mounted for the full lifetime of its active navigation item. The child edge-swipe veto on iOS 16–25 targets left-to-right layouts. Test your own guarded exits before using it for right-to-left navigation.
- Both `ComposeNav3NavigationHost` and Swift `CobraNavigationHost` reject replayed request identities and reused entry IDs for the lifetime of the host.
