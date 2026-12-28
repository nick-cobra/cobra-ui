# Cobra UI

**Native sheets, pickers and navigation for Compose Multiplatform that can [ask before your user loses unsaved work](docs/components-and-navigation.md#step-sheets).**

<p align="center">
  <b>iPhone</b><br>
  <img src="docs/images/ios-sheet-form.png" width="30%" alt="iPhone: a sheet with a Back button, the title Items and a form in which Sunscreen is typed">
  <img src="docs/images/ios-unsaved-changes.png" width="30%" alt="iPhone: the system alert Discard draft? over the same form, with the buttons Keep editing and Discard">
  <img src="docs/images/ios-date-picker.png" width="30%" alt="iPhone: a sheet at the bottom of the screen with the system calendar, 14 July 2026 selected">
</p>
<p align="center">
  <b>Android</b><br>
  <img src="docs/images/android-sheet-form.png" width="30%" alt="Android: a Material bottom sheet with the title Items and a form in which Sunscreen is typed">
  <img src="docs/images/android-unsaved-changes.png" width="30%" alt="Android: the Material dialog Discard draft? over the same form, with the buttons Keep editing and Discard">
  <img src="docs/images/android-date-picker.png" width="30%" alt="Android: the Material date picker with 14 July 2026 selected">
</p>

These are the same screens of the [sample app](samples/packaging), written once in Kotlin.

## Why Cobra UI

- **It fits into an existing Swift app.** On iOS, SwiftUI runs the tabs and UIKit runs the page stack. You can keep your Swift screens and add Compose screens one at a time.
- **iOS developers can work with it.** The iOS navigation is Swift code that they can read, debug and extend.
- **You take only what you need.** The components and the navigation are separate packages.

## What you get

| Feature | Android | iOS |
| --- | --- | --- |
| Bottom sheets | Material 3 Compose sheet | UIKit sheet hosting caller-supplied Compose content |
| Confirmation alerts | Material 3 Compose alert | UIKit alert with text actions |
| Date and time pickers | Material calendar and time inputs | UIKit calendar and time wheels |
| Anchored and overflow menus | Compose Material menu | UIKit menu attached to a native button |
| Buttons (**From 0.3.0**) | Material 3 button | `UIButton`: glass on iOS 26 or later, filled or grey before |
| Typography (**From 0.3.0**) | Text styles of the app's `MaterialTheme` | UIKit text styles that follow the text size and Bold Text |
| Action groups (**From 0.3.0**) | Actions side by side, or stacked when they do not fit | The same shared layout |
| Navigation | Adapter for the app's Navigation 3 stack | Swift package for SwiftUI tabs, UIKit stacks, toolbars and guarded Back. Kotlin also supplies a Navigation 3 adapter for Compose-hosted screens. |

This page describes the `main` branch. The current release is 0.2.2. A mark with a later version, in the form **From X.Y.Z**, means that the feature comes with that version. Everything without a mark is in the current release.

The app supplies routes, views, labels, theme, data and rules for leaving a screen. The navigation host executes approved operations and reports the entry that actually became visible. A cancelled gesture keeps the active entry. Your app owns the draft and decides when to save it.

## Install

These instructions apply to 0.2.2 once published. For the latest available version, open the [latest release](https://github.com/nick-cobra/cobra-ui/releases/latest) and follow the README at its source tag.

Cobra UI 0.2.2 supports Android API 26+ and iOS 16+. The sample uses Kotlin 2.4.20, Compose Multiplatform 1.13.0, Navigation 3 1.2.0, Gradle 9.7.0 and Java 21. The Swift package requires Xcode 26 or later and uses Swift 5 language mode. We verified the sample with Xcode 27.3.

### Kotlin

**From 0.3.0:** add either or both dependencies to your shared module's `commonMain.dependencies`. The packages are on Maven Central, so the usual `google()` and `mavenCentral()` repositories are enough.

```kotlin
implementation("io.github.nick-cobra:cobra-ui:0.3.0")
implementation("io.github.nick-cobra:cobra-navigation:0.3.0")
```

**0.2.2, the current release,** is not on Maven Central. Get the `mavenRepository` value from the [v0.2.2 release manifest](https://github.com/nick-cobra/cobra-ui/releases/tag/v0.2.2). Set it as `cobraUiMavenRepository` in your Gradle properties. Add the following inside the existing `dependencyResolutionManagement.repositories` block in `settings.gradle.kts`.

```kotlin
exclusiveContent {
    forRepository {
        maven { url = uri(providers.gradleProperty("cobraUiMavenRepository").get()) }
    }
    filter { includeGroup("io.github.nick-cobra") }
}
```

Add either or both dependencies to your shared module's `commonMain.dependencies`.

```kotlin
implementation("io.github.nick-cobra:cobra-ui:0.2.2")
implementation("io.github.nick-cobra:cobra-navigation:0.2.2")
```

UI APIs are under `cobra.ui`. Navigation APIs are under `cobra.navigation`. Keep your usual Google and Maven Central repositories for Android and Compose dependencies.

### Swift

In Xcode, add `https://github.com/nick-cobra/cobra-ui` as a package with the **Exact Version** rule set to `0.2.2`, add the `CobraNavigation` product to your target, and `import CobraNavigation`. The package accepts caller-supplied view controllers and also works on its own in a Swift app.

## Quick start

This needs 0.3.0. For 0.2.2, follow [its own README](https://github.com/nick-cobra/cobra-ui/blob/v0.2.2/README.md#quick-start).

```kotlin
CobraTheme {
    var showPicker by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf<LocalDate?>(null) }

    Button(onClick = { showPicker = true }) {
        Text(date?.toString() ?: "Pick a date")
    }

    if (showPicker) {
        NativeDatePickerSheet(
            title = "Due date",
            initial = date,
            labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done"),
            onPicked = { date = it; showPicker = false },
            onDismissRequest = { showPicker = false },
        )
    }
}
```

Pass `background = NativeSheetBackground.SystemMaterial` to `NativeSheet` or `NativeStepSheet` to let iOS 26+ Liquid Glass show through transparent Compose content (keeping `NativeSheetBackground.Opaque` as the default).

Navigation (`cobra-navigation` and `CobraNavigation`) is independently adoptable and emits `Accepted` on transition start and `Committed` only for the entry that actually becomes visible—so a cancelled interactive swipe-back leaves an editor's active entry and unsaved draft untouched.

## Learn with the sample

[Gallery and Tasks](samples/packaging) demonstrate native alerts and menus, a Compose form inside a sheet, picker confirm and cancel, an editor returning to its exact parent, and guarded and cancelled Back gestures.

The [component and navigation reference](docs/components-and-navigation.md) covers state ownership, lifecycle, quirks and platform limits. Ordinary Compose fields and lists still render as Compose. For example, a UIKit confirmation accepts text action metadata, and an iOS menu opens when the user taps its native anchor.

## Cobra UI or Calf?

[Calf](https://github.com/MohamedRejeb/Calf/tree/v1.0.0) is another library for native-looking Compose Multiplatform apps. This table compares Calf 1.0.0 with the `main` branch of Cobra UI after 0.2.2. We read Calf's documentation and source on 28 December 2026.

| | Cobra UI | Calf 1.0.0 |
| --- | --- | --- |
| Platforms | Android and iOS | [Android, iOS, desktop and web](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/README.md?plain=1#L5) |
| Components | Sheets, step sheets, alerts, date and time pickers, menus, buttons and action groups | [More](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/README.md?plain=1#L26): also switches, sliders, toolbars, top bars and tab bars. It also has [file and image pickers, camera, web views and permissions](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/README.md?plain=1#L29). |
| Native iOS navigation | A [Swift package](docs/components-and-navigation.md#native-host-execution) with SwiftUI tabs and UIKit page stacks, which your iOS app adds | [Apple's navigation controllers](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/docs/navigation.md?plain=1#L26), [set up from Kotlin](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/calf-navigation/src/iosMain/kotlin/com.mohamedrejeb.calf/navigation/internal/IosNavColumn.kt#L56) without Swift, and marked [experimental](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/docs/navigation.md?plain=1#L3-L4) |
| Foldables, such as the iPhone Duo | A [list beside its detail](docs/components-and-navigation.md#a-list-beside-its-detail) on iPad and iPhone Duo, with the Swift package. Not on Android [yet](https://github.com/nick-cobra/cobra-ui/issues/159). | [Side-by-side layouts and the position of the fold, also on Android](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/docs/iphone-duo.md?plain=1#L12-L22) |
| Unsaved changes on an iOS page | Back, holding Back and the Back swipe [ask your app](docs/components-and-navigation.md#native-host-execution) | The Back swipe can be [turned off for a page, but the Back button still works](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/docs/navigation.md?plain=1#L314). [`onBack` is not used on iOS](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/docs/navigation.md?plain=1#L434). |
| Unsaved changes in an iOS sheet | Your app can [keep it open and ask](docs/components-and-navigation.md#step-sheets) | Your app can [keep it open](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/docs/ui/adaptive-bottom-sheet.md?plain=1#L85-L86), and ask at that moment, because iOS [calls the same check when someone swipes](https://github.com/MohamedRejeb/Calf/blob/v1.0.0/calf-ui/src/iosMain/kotlin/com/mohamedrejeb/calf/ui/sheet/BottomSheetManager.kt#L216-L217) |

**Choose Calf** if you need desktop or web, more components, files, camera, web views or permissions, layouts for Android foldables, or native iOS navigation without Swift. **Choose Cobra UI** if you need truly native iOS navigation, built in Swift with SwiftUI tabs and UIKit stacks.

## Contributing

Run the [packaging and ABI checks](docs/releasing.md) on changes to the distribution or public API. Keep examples synthetic and cover the affected platform and the actual transition or dismissal outcome when proposing a behaviour change.

Cobra UI is made by CobraHQ. [Changelog](CHANGELOG.md) · [MIT licence](LICENSE)
