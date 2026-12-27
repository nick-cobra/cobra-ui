# Cobra UI

A toolkit from CobraHQ for building Android and iOS apps with Compose Multiplatform. Add sheets, dialogs, pickers, menus, buttons and screen navigation to your app.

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

[Calf](https://github.com/MohamedRejeb/Calf) also supplies Compose platform UI and covers desktop and web, file picking, permissions and web views. Cobra UI focuses on Android and iOS presentation, alongside Navigation 3 and a separately installable Swift navigation host.

## Contributing

Run the [packaging and ABI checks](docs/releasing.md) on changes to the distribution or public API. Keep examples synthetic and cover the affected platform and the actual transition or dismissal outcome when proposing a behaviour change.

[Changelog](CHANGELOG.md) · [MIT licence](LICENSE)
