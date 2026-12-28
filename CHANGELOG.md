# Changelog

## Unreleased

- Build the sample from a fresh clone with `./gradlew -p samples/packaging :androidApp:assembleDebug` for Android, and with Run in Xcode for iOS. It uses the library source in the same clone, no longer needs an installed Gradle, and no file has to be copied by hand (#92).
- Publish Cobra UI and Cobra Navigation to Maven Central from 0.3.0, so that an app needs only the dependency lines. Versions 0.2.0 to 0.2.2 stay available at the address in their release manifests (#94).
- Choose black or white text for an accent that the app passes to `CobraTheme`, whichever has more contrast. Accents of medium brightness, such as orange `#FF9500`, change from white to black text. The platform's own colours do not change (#52).
- Keep the content of `NativeMenuAnchor` on screen when its list of items is empty. The content disappeared together with the menu. An app that relied on this must now hide the content itself (#70).
- Run the right action on iOS when menu items have equal labels, and none from an old menu once the items or the `menuKey` have changed. A disabled item no longer runs the action of a later item with the same label (#70).
- Draw disabled menu items on Android in Material's disabled colour, also a destructive label and the second line (#70).
- Follow the page's tint colour in a `CobraTheme` without an `accent` on iOS. A new window tint had no effect until the theme, the text size or the contrast changed; now it shows at once. The accent is grey, together with the native buttons, exactly while the page is dimmed, as it is behind an alert or a sheet. An `accent` that the app passes does not change (#69).
- Ask the guard when Back is held on an iOS screen with `CobraSystemBackBridge` or `CobraChildSystemBackBridge`, as a tap does. UIKit's list of earlier screens no longer opens there, because choosing a screen left without asking. It no longer opens on a pushed step of `NativeStepSheet` either, where every row went back one step at most. Screens above such a screen open no list either, because a row there removed the guarded screen without asking: holding Back goes back one screen. Screens below it, and stacks without a bridge, keep the list (#59, #81).
- Take the Back action away when `CobraSystemBackBridge` is removed. Back did nothing afterwards (#59).
- Keep the content of an iOS `NativeSheet` or `NativeStepSheet` in place when a text field taller than the space above the keyboard gets the focus. The content moved up under the sheet's bar and left an empty strip above the keyboard (#64).
- Keep the steps of a full-screen `NativeStepSheet` active on iOS. Their lifecycle went down to `CREATED` as soon as the flow had opened, so `collectAsStateWithLifecycle` delivered nothing new. They also follow a change between light and dark now when the theme comes from the page that opened the flow. That page now stays active under the flow, as it does under a sheet, and no longer gets `viewWillDisappear` or `viewDidDisappear` (#90).
- Give a tab with a badge its number as the accessibility value on iOS 26, where the system gives none. iOS 27 keeps the system's own words (#63).
- Make `environment` optional in `NativeSheet`, `NativeStepSheet`, `NativeDatePickerSheet` and `NativeTimePickerSheet`. Without it they use the owners and the theme around the call, and follow changes to them. Compile a library that calls these on iOS again: Kotlin/Native does not find the earlier form (#96).
- Give the iOS date and time pickers the colour of the sheet or step around them. In dark mode they were in a black rectangle. This also holds for an app's own `UIKitView` in an opaque `NativeSheet` or `NativeStepSheet` (#139).
- Show Cobra UI in the README with pictures from the sample app and explain why to choose it (#105).
- Rewrite the README for clear native UIKit/SwiftUI and Material 3 positioning, 0.2.2-first install steps, a Swift `CobraNavigation` Quick Start snippet, and `CobraListDetailHost` feature table coverage, removing the Calf comparison table (#168).
- Take a Back swipe over a vertical list that is still bouncing sideways, on an iOS page with `CobraSystemBackBridge` or `CobraChildSystemBackBridge`. The swipe did nothing (#128).
- Show a list beside its detail on an iPad and an open iPhone Duo with the new Swift `CobraListDetailHost`. The open pages, their text and their scroll position stay when the device folds or the window changes size (#103).
- Leave the first page of a stack alone with `CobraSystemBackBridge` and `CobraChildSystemBackBridge`. UIKit could draw a Back button there with no page to go back to, and a swipe asked the guard (#103).
- Keep Close of an iOS `NativeSheet` disabled for two frames after each tap, also when the sheet replaced another one just before. The wait of the earlier sheet could end it too soon, so that a second tap was reported as well. After any other tap, Close works again one frame earlier than before (#124).
- Give the bar with Close the colour of its sheet in an opaque iOS `NativeSheet`. With a Material theme it was white above a coloured sheet in light mode, and with `CobraTheme` it was darker than the sheet in dark mode (#163).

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
