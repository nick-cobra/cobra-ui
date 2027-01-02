# Changelog

## Unreleased

### New

- Add `CobraSection`, `CobraListItem` and `CobraListItemTrailing` (`None`, `Disclosure`, `Checkmark`, `Value`, `Switch`) for shared list and settings screens drawn in Compose. On iOS sections draw inset grouped cards with `CobraTheme.colors`, `CobraTheme.typography`, `CobraTheme.spacing`, native SF Symbol icons/chevrons/checkmarks, and title-aligned separators only between live rows; on Android rows use Material 3 `ListItem` with the surrounding `MaterialTheme`, no separators and no disclosure chevrons. Values move below titles when both do not fit on one line, switch rows toggle as one accessible element with vertical drags scrolling past the switch, and passing `onClick` with `Switch` throws `IllegalArgumentException` (#185).
- Allow that no option of a `NativeSegmentedControl` is selected, for a question without an answer yet: `selectedId` can be `null`. The first tap is reported once, a tap never removes a selection, and the app can go back to `null`. An ID that no segment has is still refused. Calls with an ID do not change, and compiled apps keep working: iOS keeps the earlier entry as a hidden overload (#222).
- Give each option of a `NativeSegmentedControl` a tag for UI tests: `NativeSegment` takes an optional `testTag`. It is the Compose test tag on Android and the `accessibilityIdentifier` on iOS, so a test does not depend on the label. Screen readers do not read it. Compiled apps keep working (#223).
- Add `NativeButtonStyle.Plain`, a `NativeButton` or `NativeIconButton` without a background, for a quiet action such as "Skip" or "See all". It is UIKit's plain button on iOS and looks like Material's `TextButton` on Android. Compiled apps still link and run. A `when` over every `NativeButtonStyle` without an `else` needs a branch for it: source code does not compile without one, and code that was compiled earlier can throw `NoWhenBranchMatchedException` when it gets `Plain`, for example from `NativeButtonStyle.entries` (#220).
- Let the main action of a `NativeActionGroup` fill the row beside a smaller one, such as "Continue" beside "Back", with `Modifier.fillRemainingWidth()` in the new `NativeActionGroupScope`. The actions stay side by side while every label fits on one line, and stack as before otherwise. Groups without it do not change, and compiled apps keep working. Source code that passes a stored `@Composable () -> Unit` as the content needs `{ content() }`. Directly in the content, the scope of a `Row`, `Column` or `Box` around the group is no longer available (#227).

### iOS

- Give UIKit's list of earlier screens back when a screen with `CobraChildSystemBackBridge` has left the stack and the app shows another screen that compares equal to it. The list stayed off there, although nothing was guarded (#133).
- Give Back to UIKit again in rare cases when the `CobraSystemBackGateRegistry` of a `CobraSystemBackBridge` is retired or replaced. Retiring now also reaches a guarded page that outlived its navigation controller, and pages or navigation controllers that compare equal to another one. A replacement now leaves a page that is in another stack to UIKit, or to the guard of that stack. These pages could keep a Back button that did nothing. A page on top now also stays guarded when the bridge of a lower page starts the replacement (#131).
- Let VoiceOver read each native control when a person moves forward through a page that scrolls. It passed over `NativeButton`, `NativeIconButton`, `NativeSegmentedControl` and `NativeSwitch` where they were still outside the visible part of the page (#268).
- Recognise a guarded screen's Back action across two copies of `CobraNavigation` in one app, both when VoiceOver performs the escape gesture and when `removeAction(from:)` clears a page's action. Guarded actions and KVO bar observations are now tracked with process-shared Objective-C selector keys instead of module-static storage, while unguarded Back actions keep UIKit's answer (#121).

## 0.5.0

### New

- Add four text styles to `CobraTypography`: `title1` (Title 1 / `headlineMedium`), `title3` (Title 3 / `titleLarge`), `callout` (Callout / `bodyLarge`) and `caption2` (Caption 2 / `labelSmall`). On iOS they resolve UIKit size, line height, weight, native CoreText `trak` tracking and SF Pro optical sizing (`opsz`) and follow Dynamic Type and Bold Text; on Android they read the surrounding `MaterialTheme.typography` unchanged. New constructor parameters default to `title`, `title`, `body` and `caption`, and Android retains synthetic 6-argument `CobraTypography` constructor and `copy` overloads for apps compiled against `0.4.0` (#218).

### iOS

- Cut `NativeButton`, `NativeIconButton`, `NativeSegmentedControl` and `NativeSwitch` off where their Compose scroll area ends. They were drawn over a fixed Compose header or bar next to the scroll area. A bar that lies over the scroll area is still covered. A control that is wholly visible looks as before (#221).
- Keep the colour of the sheet behind the date and time pickers when an iPhone is turned, or an iPhone Duo is folded or unfolded, while they are open. They were in a white rectangle in light mode and in a black one in dark mode. This also holds for an app's own `UIKitView` in an opaque `NativeSheet` or `NativeStepSheet` (#239).
- Show every week of the month in the date picker on an unfolded iPhone Duo and on an iPad. The last week was cut off. Where half height is too low for the calendar and a clear action, the sheet is now as high as they need. Elsewhere its height does not change (#240).

## 0.4.0

### New

- Add `CobraThemeFromMaterial` so an app with its own Material 3 theme can derive `CobraTheme.colors` from the surrounding `MaterialTheme.colorScheme` in one call while leaving its colours, typography and shapes in place (#182).
- Add `CobraTheme.spacing`, three platform-adaptive spacing tokens (`screenHorizontal`, `sectionVertical`, `listItemHorizontal`) that follow window size without recreating screen content (#183).
- Add `NativeSwitch`, an on/off switch that the platform draws: a `UISwitch` on iOS and a Material 3 switch on Android. The app owns the value. On iOS a switch that is on has the accent that the app passes to `CobraTheme`, or else Apple's green. Without a callback it is display only, for a row that is one control with its text (#99).
- Add `NativeSegmentedControl`, a choice of one from two to five options that the platform draws: a `UISegmentedControl` on iOS and Material 3 segmented buttons on Android. The app owns the selection. On iOS the labels follow the text size as far as they fit, and a long press at a large text size shows the full label (#44).
- Add icons to menu items and buttons. `NativeMenuItem` and `NativeButton` take an `icon`, and the new `NativeIconButton` shows only an icon and requires a spoken label. A `NativeIcon` holds the name of an SF Symbol for iOS and an image for Android; the app chooses both. Code without an icon does not change, and Android retains synthetic binary-compatibility overloads for `NativeButton` and `NativeMenuItem` (#97).
- Start an iOS app with native tabs, page stacks and a Back that can ask first from one short Swift file, with the new Swift `CobraTabStacks` and `CobraStackPage` and the Kotlin `CobraPage`. A new page then needs only Kotlin. The present navigation API does not change (#149).
- Let a shared Kotlin `CobraPage` describe its iOS navigation bar title and trailing toolbar buttons with `CobraToolbar` and `CobraToolbarAction` (and Swift `CobraStackToolbar` / `CobraStackToolbarAction`) (#184).
- Show a list beside its detail on an Android tablet and an open foldable with the new Kotlin `CobraListDetailHost` and `CobraListDetail`. When the app saves its stack, the open pages, their saved state and their scroll position stay across folds, rotations and new activities. `cobra-navigation` now depends on Material's `adaptive-navigation3` on Android (#159).
- Add `NavigationOperation.ReplaceAboveRoot`, which replaces every page above the first one with a new page. A `when` over `NavigationOperation` without an `else` needs a branch for it (#159).

### iOS

- Match UIKit's native tracking (CoreText AAT `trak` table) and SF Pro optical sizing (`opsz`) in `CobraTheme.typography` on iOS, with thread-safe LRU caching and a platform-specific fallback outside `CobraTheme` so Android typography stays unchanged. Roles with `opsz <= 17 pt` keep `FontFamily.Default` and UIKit's native `.SF*` fallback cascade; display-sized roles (`opsz > 17 pt`) use `SystemFont(".AppleSystemUIFont")` with explicit `opsz` when CoreText honours `opsz` on system-font clones (iOS 27+), and load the system `SFUI.ttf` / `SFUIItalic.ttf` font bytes (via `kCTFontURLAttribute`, falling back to in-memory CoreText SFNT table serialisation without caching failed reads) with per-slot `wght` coordinates on earlier iOS versions such as iOS 26.5. Across both `opsz > 17 pt` paths, Skia uses standard Apple fallback typefaces such as `Geeza Pro` instead of `.SF Arabic` for Arabic (verified with Emoji, CJK, Arabic, Thai, and Hebrew) (#211).

### Android and iOS

- Cancel a push or replacement in `AndroidNav3NavigationHost` and `ComposeNav3NavigationHost` before changing the stack if the new key no longer resolves to its admitted entry when `onOutcome(Accepted)` returns. The operation ends as `Cancelled` instead of mutating the stack and failing on `resolve`, and its entry ID is not consumed. Also fix snapshot observer teardown reentrancy in `ComposeNav3NavigationHost` and the list-detail layout flag (#174).

### Sample, documentation and tests

- Add a reference app, `samples/reference`: a small complete Kotlin Multiplatform app for Android and iOS with sign-in, a task list, an edit form with unsaved changes and a failed save, and sign-out. It shows which parts belong to the app and which to the library. No library code changes (#36).
- Name `0.3.0` as the current release in `README.md`, the component guide and the packaging sample README (#176).
- Explain how sheet heights are decided on Android and iOS in the component guide (#180).
- Document how an app adds native iOS search in the component guide (#102).
- Record two iOS trials in `docs/trials`: comparing two ways to build an iOS text field (#45), and sheets that fit their content (#181).
- Harden tests across the suite: waiting sheet test past retry window (#126), last retry across transition for returning sheets (#144), sheet accent chip and shortening checks (#138), sideways-scroll limit and page-change wait tests (#161), and rejecting non-text leftover badge values in `ShellTrialUITests` (#135).

## 0.3.0

### New

- Add `NativeButton`, a text button that the platform draws: a `UIButton` on iOS, with glass from iOS 26, and a Material 3 button on Android. It has standard and prominent styles, a destructive role, and disabled and busy states. On iOS it draws above the Compose content of its page, and in a fast-scrolling list it can be out of place for a frame or two; the guide lists these limits (#39).
- Add `CobraTheme.typography`, six text styles for shared screens: large title, title, headline, body, secondary and caption. On iOS they have the size, line height and weight of the system's text styles and follow the text size and Bold Text. On Android they are the styles of the app's `MaterialTheme`. The typography of Material components does not change (#42).
- Add `NativeActionGroup`, which puts actions side by side with equal sizes when they fit, and otherwise stacks them in the declared order. It decides again when its width, a label or the text size changes, and keeps the same actions and their state (#43).
- Show a list beside its detail on an iPad and an open iPhone Duo with the new Swift `CobraListDetailHost`. The open pages, their text and their scroll position stay when the device folds or the window changes size, also when that happens right after a page opens (#103, #166).
- Add a `CobraTheme` overload that takes the app's own Material 3 colour scheme as `androidColorScheme`, so that `CobraTheme.colors` follows it on Android. Before, the colours came from the wallpaper or the standard palettes, also inside the app's own `MaterialTheme`. iOS keeps its system colours. To call it on Android, the app needs its own Material 3 dependency (#33).
- Make `environment` optional in `NativeSheet`, `NativeStepSheet`, `NativeDatePickerSheet` and `NativeTimePickerSheet`. Without it they use the owners and the theme around the call, and follow changes to them. Compile a library that calls these on iOS again: Kotlin/Native does not find the earlier form (#96).
- Publish Cobra UI and Cobra Navigation to Maven Central from 0.3.0, so that an app needs only the dependency lines. An app that comes from 0.2.2 must remove the `exclusiveContent` block for `io.github.nick-cobra`, or Gradle does not find the new version. Versions 0.2.0 to 0.2.2 stay available at the address in their release manifests (#94).

### Android and iOS

- Choose black or white text for an accent that the app passes to `CobraTheme`, whichever has more contrast. Accents of medium brightness, such as orange `#FF9500`, change from white to black text. The platform's own colours do not change. With `applyMaterialTheme = true`, the default, this also changes the labels of Material components on that accent (#52).
- Keep the content of `NativeMenuAnchor` on screen when its list of items is empty. The content disappeared together with the menu. An app that relied on this must now hide the content itself (#70).
- Go back at once when the user presses Back while a page is still opening or closing in `AndroidNav3NavigationHost` or `ComposeNav3NavigationHost`. That Back was lost, so two quick presses went back only one level. The operation that was running now ends as `Cancelled`, and the page that it removed does not come back. Back still leaves that operation alone when there is nothing to go back to, as during a pop to the first page, while the app is paused, or when the stack is not the one that the host expects, as when the app has just changed it. If another page can open above a guarded page, ask the guard in the `onBack` that you give to `NavDisplay`, because two quick presses can remove a covered page before a handler inside it can ask (#74).
- Open the date picker when its limits are in the wrong order, such as a start after a deadline. The app crashed. Such limits now allow no day: Confirm or Done stays disabled. An initial day is dropped, and a day selected before the limits changed stays where it is. The picker shows no message, so tell the person why (#72).
- Put the clear and confirm actions of `NativeDatePickerContent` below each other when they do not fit side by side. A long clear label left Confirm or Done without room (#71).

### iOS

- Close the right alert or sheet when another one is over it. UIKit removed only the upper one, and the one that the app had closed stayed on screen. An upper alert or sheet that is still wanted now leaves for a moment and is presented again, and no callback runs. A sheet comes back with its content, its remembered state and its steps, but without keyboard focus. One that belongs to a closed sheet does not return. One that UIKit refuses at first is tried again, after any other transition that starts meanwhile. If UIKit does not finish removing them, or refuses to show one again, the app hears that it has closed. A `NativeSheet` that the app closes while it is still sliding in now leaves once it has arrived, not at once. If UIKit does not finish showing it, the library asks UIKit to dismiss it anyway after 1,200 frames, about 20 seconds at 60 frames a second (#51, #58, #118).
- Keep an alert that UIKit has taken but is slow to show. A second alert could open over it, or the app was told that it had been dismissed. Removing or changing an alert while it is still appearing now takes effect once it has appeared, and a sheet, step sheet or alert behind it waits until it has gone (#25).
- Keep an alert or sheet that opens just after a step sheet was closed while still sliding in. It left the screen with that step sheet; now it waits until the step sheet has gone (#68).
- End a step flow that UIKit never showed. When an app closed or restyled one, it could wait for ever: it never closed, or its replacement never appeared (#27).
- Recognise a step sheet, or a sheet with a close button, as soon as UIKit has taken it. The check in 0.2.1 and 0.2.2 (#24) never matched these, so they were recognised only once they had finished appearing. `IosPresentationHost.containsPresentedController` had the same fault and now finds controllers that UIKit created, such as alerts and navigation controllers (#25, #27).
- `IosPresentationHost.topMostPresentableController` gives no controller while alerts or sheets of this library in the same window wait for their turn or are being removed. For a screen that a full-screen controller covers, it now gives the uppermost one, so an alert or sheet can open from there. Before, it was refused and reported as closed (#58).
- Let Close work again on a `NativeSheet` that the app keeps open after a tap on it, for example to ask "Discard changes?". Close stayed disabled for as long as the sheet was open, and a later swipe down closed the sheet without telling the app. Close is now disabled for two frames after each tap and then works again, and every swipe that closes the sheet is reported. An app that needs longer before it closes the sheet sets `dismissGuarded` meanwhile, or a second tap is reported too (#67, #124).
- Rename Close on an open `NativeSheet` in place. A new `dismissButtonTitle` replaced the sheet, and what was typed in it was lost. A change to or from null still presents a new sheet. A new title no longer brings back a sheet that the user swiped away while the app kept the call (#67).
- Give the bar with Close the colour of its sheet in an opaque iOS `NativeSheet`. With a Material theme it was white above a coloured sheet in light mode, and with `CobraTheme` it was darker than the sheet in dark mode (#163).
- Give the iOS date and time pickers the colour of the sheet or step around them. In dark mode they were in a black rectangle. This also holds for an app's own `UIKitView` in an opaque `NativeSheet` or `NativeStepSheet` (#139).
- Keep the content of an iOS `NativeSheet` or `NativeStepSheet` in place when a text field taller than the space above the keyboard gets the focus. The content moved up under the sheet's bar and left an empty strip above the keyboard (#64).
- Keep the steps of a full-screen `NativeStepSheet` active on iOS. Their lifecycle went down to `CREATED` as soon as the flow had opened, so `collectAsStateWithLifecycle` delivered nothing new. They also follow a change between light and dark now when the theme comes from the page that opened the flow. That page now stays active under the flow, as it does under a sheet, and no longer gets `viewWillDisappear` or `viewDidDisappear` (#90).
- Go back one step, not two, when the app removes a step of a `NativeStepSheet` during a Back swipe on it. `onBackRequested` now runs only if that step is still on top. A change in the last frame of the swipe can still come too late, so remove the step by its value (#68).
- Ask the guard when Back is held on an iOS screen with `CobraSystemBackBridge` or `CobraChildSystemBackBridge`, as a tap does. UIKit's list of earlier screens no longer opens there, because choosing a screen left without asking. It no longer opens on a pushed step of `NativeStepSheet` either, where every row went back one step at most. Screens above such a screen open no list either, because a row there removed the guarded screen without asking: holding Back goes back one screen. Screens below it, and stacks without a bridge, keep the list (#59, #81).
- Ask the guard when VoiceOver's escape gesture (a two-finger scrub) is used on a screen with `CobraSystemBackBridge` or `CobraChildSystemBackBridge`, as a tap on Back does. UIKit went back without asking, and what was typed was lost. On a pushed step of `NativeStepSheet` the gesture now also does what a tap does; before, the step left the screen for a moment even when it was guarded or the app kept it. An open search still closes first (#60).
- Ask the guard once for one Back swipe from the edge on a page with `CobraChildSystemBackBridge` on iOS 26 or later. It was asked twice, so a swipe that closed an open panel could also leave the page. With either Back bridge, a drag that only scrolls a horizontal `UIScrollView` back towards its start no longer asks, if it starts more than 24 points from the leading edge. A list drawn by Compose still asks. A vertical `UIScrollView` does not take the Back swipe, also while it bounces sideways. With `CobraChildSystemBackBridge`, drags in the page's content now wait for UIKit's edge swipe, as with the other bridge, also after the bridge is removed (#75, #128).
- Take the Back action away when `CobraSystemBackBridge` is removed. Back did nothing afterwards (#59).
- Give Back to UIKit again on every page when a `CobraSystemBackGateRegistry` is retired. On pages below the top one, the Back button stayed visible and did nothing. When you replace a registry, give the new one to the bridge of every page: until then Back does nothing on a page below the top one (#76).
- Leave the first page of a stack alone with `CobraSystemBackBridge` and `CobraChildSystemBackBridge`. UIKit could draw a Back button there with no page to go back to, and a swipe asked the guard (#103).
- Give a tab with a badge its number as the accessibility value on iOS 26, where the system gives none. iOS 27 keeps the system's own words (#63).
- Follow the page's tint colour in a `CobraTheme` without an `accent` on iOS. A new window tint had no effect until the theme, the text size or the contrast changed; now it shows at once. The accent is grey, together with the native buttons, exactly while the page is dimmed, as it is behind an alert or a sheet. An `accent` that the app passes does not change (#69).
- Run the right action on iOS when menu items have equal labels, and none from an old menu once the items or the `menuKey` have changed. A disabled item no longer runs the action of a later item with the same label (#70).
- Move the limits of an open date picker to later dates without a crash. UIKit ended the app when the new first day was after the old last day (#72).
- Return whole minutes from the time picker, as on Android. Seconds and smaller parts of `initial` came back although the wheels do not show them; now they are dropped (#72).

### Android

- Show the `title` of `NativeDatePickerSheet` in the date dialog, in place of Material's "Select date". It was not shown before. `NativeDatePickerContent` has no `title` and keeps Material's heading (#71).
- Scroll the calendar of the date dialog when the window is too short for it, as on a phone in landscape. Most weeks were cut off and could not be reached. The actions stay on screen (#71).
- Draw the actions of the date and time pickers in the `primary` colour of the `MaterialTheme` around the call. They had `onPrimaryContainer`, which could not be read in a high contrast scheme (#71).
- Open the date picker on the month of the nearest limit when no day is chosen and the limits exclude the initial day, or today without one. It opened on a month in which every day was disabled (#71).
- Show the clear action of the date dialog only when both `clearActionLabel` and `onClear` are given, and Cancel otherwise. With `onClear` alone, the button named Cancel cleared the date; with a label alone, a clear button only closed the dialog (#71).
- Check a date typed in the date picker against the current limits and `selectable`. Before, it was checked against those in place when text entry was opened (#31).
- Stop refreshing the date picker for days that it no longer shows (#31).
- Ask `selectable` about the days of each drawn month again whenever the date picker recomposes that month, for example when a day is chosen, so that no old answer is kept. Keep the function fast (#31).
- Keep a `NativeSheet` or `NativeStepSheet` at its full size when a guard refuses a Back gesture. The sheet stayed narrower afterwards. Back still collapses an expanded Medium sheet to its partial height. The sheet can still stay slightly smaller if the guard is raised after the gesture has started, or if `dismissGuard` changes without Compose state (#73).
- Let Back close a `NativeStepSheet` for good when its `dismissGuard` refused at the last composition and allows it when Back arrives. A guard raised again, a touch or another Back during the closing animation no longer stops it. `dismissGuard` now also runs during composition, so keep it fast and free of side effects (#73).
- Scroll a long message of `NativeAlertDialog`, while the title and the actions stay in place. Its last lines were cut off (#73).
- Cobra UI now depends on `androidx.activity:activity-compose` 1.13.0, for Back on these sheets (#73).
- Draw disabled menu items on Android in Material's disabled colour, also a destructive label and the second line (#70).

### Sample, documentation and tests

- Build the sample from a fresh clone with `./gradlew -p samples/packaging :androidApp:assembleDebug` for Android, and with Run in Xcode for iOS. It uses the library source in the same clone, no longer needs an installed Gradle, and no file has to be copied by hand (#92).
- Add two trials to the sample, with their results in `docs/trials`: native glass buttons over Compose content (#38), and an iOS app shell described from Kotlin (#37). Neither adds public API.
- Give the sample's Tasks list and Gallery one confirmation each on iOS, so that a hidden tab no longer opens a second alert for the same request (#50). Show the whole text of its Adaptive theme card at the largest text size (#65).
- Show Cobra UI in the README with pictures from the sample app and explain why to choose it (#105).
- Rewrite the README with a list of the packages, links from each component to the guide, and a Swift example of native tabs (#168).
- Mark in the README and the component guide what comes with a later version than the current release (#91).
- Run the iOS simulator tests in CI (#93), in parallel with the packaging checks. A new push to a pull request stops its older run, and the Kotlin/Native files are cached (#142).
- Use the Java 21 of the CI machine (#112), get Robolectric's Android files through Gradle (#109), and reuse one Gradle home and daemon within each group of packaging checks (#155).
- Describe the iOS test check and the current merge rules in `AGENTS.md` (#152).
- Make iOS tests reliable: the date picker tests read the visible month in any calendar (#32) and wait until Done can be pressed (#57). In the sample, two tests wait until closed screens are released and until Close has changed into Back (#50), and the full-screen flow test tries a push again when a busy Mac takes too few screenshots (#140).

## 0.2.2

- Follow limits and rules that change while the Android date picker is open. Since 0.2.0 a selected day that the new limits excluded stayed selected instead of moving to the nearest limit, and the calendar kept the old days available (#29).
- Update the Android calendar when Compose state that `selectable` reads changes, as well as when another function is passed (#29).
- Keep a selection that `selectable` refuses in the iOS date picker, so that it can be confirmed once it is allowed again. Android already kept it (#29).
- Ask `selectable` again when Done is pressed in the iOS date picker. A day that the same rule had started to refuse could still be returned (#29).

## 0.2.1

- Show the iOS date picker in the person's own calendar, week start and local day again, while still returning days that a time zone skipped. 0.2.0 showed a UTC Gregorian calendar with no locale (#23).
- Keep an iOS sheet that UIKit has taken but is slow to show. 0.2.0 could present a second copy over it, or report it as dismissed (#24).

## 0.2.0

- Use the presented view's safe area for iOS sheet content (#18, #19).
- Add `NativeSheetBackground.SystemMaterial` and `LocalNativeSheetBackground` on both `NativeSheet` overloads and `NativeStepSheet`: clears Compose, `ComposeUIViewController`, and navigation controller backing on iOS so native Liquid Glass sheet material shows through on iOS 26+ (with a `UIBlurEffectStyleSystemMaterial` backdrop on iOS 16–25). `Opaque` remains the default, and `NativeStepPresentation.FullScreen` always stays opaque.
- Add `CobraTheme`, `CobraColors`, and `CobraAppearance` for optional platform-adaptive semantic theming with live light/dark, elevated modal level, increased contrast, and reduce-transparency updates. Supports custom accents and `applyMaterialTheme = false` alongside existing `MaterialTheme`s.
- Add live `dismissGuard: () -> Boolean` on `NativeStepSheet`, consulted at swipe and close admission so guards raised after the last composed frame still veto dismissal (#12).
- Track UIKit presentation acceptance in `IosSheetPresenter` and `IosStepSheetPresenter` (matching `IosAlertPresenter`) so declined presentations retry and exhaust cleanly instead of reporting success without appearing.
- Leave rejected date-picker candidates uncommittable without day-by-day searching or throwing when bounds are absent; revalidate Android Confirm against current bounds and `selectable`; preserve valid in-progress choices when bounds/predicate update on both platforms; use UTC Gregorian calendar conversion on iOS date-only pickers so skipped civil days cannot shift.
- Fix Android `NativeMenuAnchor` dropdown placement by removing the redundant inner `Box`, default `NativeOverflowMenu` to native VoiceOver button ownership on iOS (clearing duplicate icon semantics), and remove both touch `UIAction` handles on `dispose()` to break the menu host retain cycle.
- Fix iOS 12-hour clock detection for locales using flexible day period `B` (e.g. `zh_TW`, `hi_IN`).
- Enforce host-lifetime request replay and entry-ID reuse rejection in Swift `CobraNavigationHost` to match `ComposeNav3NavigationHost`, and align `ComposeNav3NavigationHost.visibleEntry` with `visibleEntries.value` inside `Accepted`.
- Require each root module in `verify_packaging.py` to declare `available-at` redirects for all expected target modules.
- Update `samples/packaging` Gallery with transparent sheet toggles and an interactive `CobraTheme` + Liquid Glass step-sheet showcase.

## 0.1.6

- Add a `NativeSheet` overload with `holdDetent` to keep the current height and prevent user dismissal during an operation (#14).

## 0.1.5

- Measure `CobraNavigationChrome`'s bar-strip background across the bottom safe area as well as the horizontal edges. The page below the native bar reaches the window's bottom edge, so a caller that mirrors the app screen gradient's radius fraction now receives the same height the page measures; it previously got a height short by the bottom inset, which drew a faint step along the shared edge (nick-cobra/cobra#8280).

## 0.1.4

- Add `NativeStepSheet`: a caller-owned step stack in one native surface, with system Back on iOS, a re-arming root Close, swipe-down confirmation, a dismissal guard, one completion per presentation and a full-screen style (#2).
- Add `NativeDatePickerContent` and `NativeTimePickerContent`, the picker controls without a presentation of their own.

## 0.1.3

- Build Cobra UI, Cobra Navigation and the packaging sample against Compose Multiplatform and Material 3 1.13.0 with Android compile SDK 37.1. The Android and iOS deployment minima are unchanged.

## 0.1.2

- Restore `CobraTabContent` in `Canvas.swift` to `0.1.0` behaviour (ignoring `.container` safe area only, preserving SwiftUI keyboard shrinking for consumers whose Compose screens do not apply `imePadding()`).
- Apply `.ignoresSafeArea(.keyboard)` strictly on the packaging sample tab content in `samples/packaging/ios/App/PackagingScene.swift`, whose `TaskNavigationContent` owns its own `imePadding()`, preventing double keyboard avoidance on compact and iPhone Duo displays (#1).

## 0.1.1 (superseded by 0.1.2)

- Ignore `.keyboard` safe area in `CobraTabContent` so SwiftUI tab hosts do not shrink Compose forms before Compose applies `imePadding()`, preventing double keyboard avoidance on compact and iPhone Duo displays (fixes #1).

## 0.1.0

- Material Compose and UIKit sheets, confirmation alerts, date and time pickers, and menus.
- Kotlin navigation contracts and Navigation 3 adapters for Android and Compose-hosted iOS screens.
- Swift source package for native iOS tabs, toolbars, screen stacks and guarded Back.
- Standalone Kotlin and Swift sample with Gallery controls and a Tasks editor.
