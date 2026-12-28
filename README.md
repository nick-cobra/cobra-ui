# Cobra UI

[![Release](https://img.shields.io/github/v/release/nick-cobra/cobra-ui)](https://github.com/nick-cobra/cobra-ui/releases/latest)
[![CI](https://github.com/nick-cobra/cobra-ui/actions/workflows/ci.yml/badge.svg)](https://github.com/nick-cobra/cobra-ui/actions/workflows/ci.yml)
![Platforms](https://img.shields.io/badge/platforms-Android%2026%2B%20%7C%20iOS%2016%2B-blue)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)

**Native iOS (UIKit/SwiftUI) and Android (Material 3) UI components and navigation for Compose Multiplatform.**

Write your screens once in Kotlin while sheets, pickers, alerts, menus, navigation, and (**From 0.3.0**) native buttons run on real platform controls — UIKit and SwiftUI (including iOS 26+ Liquid Glass) on iOS, and Material 3 on Android.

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

*The same screens from the [sample app](samples/packaging), shared in Kotlin and rendered natively on each platform.*

## Why Cobra UI

- **Real platform controls, not skin-deep mimics** — Sheets, alerts, pickers, menus, and (**From 0.3.0**) buttons delegate to UIKit on iOS (with iOS 26+ Liquid Glass) and Material 3 on Android.
- **Swift-first iOS navigation** — `CobraNavigation` is a native Swift package built on SwiftUI `TabView` and `UINavigationController`, so iOS teams can read, debug, and mix Swift and Compose screens incrementally.
- **Guarded transitions and draft safety** — Intercept Back buttons, Back history long-presses, interactive swipe-back gestures, and sheet dismissals before losing unsaved work.
- **Modular by design** — Adopt UI components, Kotlin navigation contracts, and the Swift iOS navigation host independently.

## Packages

| Package | Distribution | Namespace / Import | Purpose |
| --- | --- | --- | --- |
| `cobra-ui` | Kotlin Multiplatform | `cobra.ui` | Native sheets, step sheets, alerts, date/time pickers, menus, theming, and (**From 0.3.0**) buttons, typography, and action groups |
| `cobra-navigation` | Kotlin Multiplatform | `cobra.navigation` | Shared navigation contracts, Android Navigation 3 host adapter, and (**From 0.4.0**) list-detail for Android |
| `CobraNavigation` | Swift Package Manager | `import CobraNavigation` | SwiftUI tabs, UIKit navigation stacks, guarded Back, and (**From 0.3.0**) split list-detail for iOS |

## Components & Navigation

| Feature | Android | iOS |
| --- | --- | --- |
| [Sheets & step sheets](docs/components-and-navigation.md#step-sheets) | Material 3 Compose bottom sheet and multi-step flow | UIKit sheet hosting caller-supplied Compose content |
| [Confirmation alerts](docs/components-and-navigation.md#plain-confirmation-alerts) | Material 3 Compose alert | UIKit `UIAlertController` with text actions |
| [Date & time pickers](docs/components-and-navigation.md#date-and-time-pickers) | Material calendar and time inputs | UIKit calendar and time wheels |
| [Anchored & overflow menus](docs/components-and-navigation.md#anchored-and-overflow-menus) | Compose Material menu | UIKit `UIMenu` attached to a native anchor |
| [Buttons](docs/components-and-navigation.md#buttons) (**From 0.3.0**) | Material 3 button | `UIButton` (Liquid Glass on iOS 26+, filled/tinted earlier) |
| [Typography](docs/components-and-navigation.md#typography) (**From 0.3.0**) | Text styles from the app's `MaterialTheme` | UIKit Dynamic Type styles following text size and Bold Text |
| [Action groups](docs/components-and-navigation.md#action-groups) (**From 0.3.0**) | Actions side by side, or stacked when space is tight | Shared adaptive layout |
| [Navigation](docs/components-and-navigation.md#navigation-contract) | Adapter for the app's Navigation 3 stack | Swift package for SwiftUI tabs, UIKit stacks, toolbars, and guarded Back (plus a Kotlin Navigation 3 adapter for Compose-hosted screens) |
| [List and detail](docs/components-and-navigation.md#a-list-beside-its-detail) | (**From 0.4.0**) [`CobraListDetailHost`](docs/components-and-navigation.md#a-list-beside-its-detail-on-android) on tablets and open foldables | (**From 0.3.0**) [`CobraListDetailHost`](docs/components-and-navigation.md#a-list-beside-its-detail-on-ios) on iPad and open iPhone Duo |

This page describes `main`; features marked **From X.Y.Z** are not in the current release, 0.2.2.

## Installation

Requires Android API 26+, iOS 16+, and Xcode 26+ (Swift 5 language mode). Built and tested with Kotlin 2.4.20, Compose Multiplatform 1.13.0, Navigation 3 1.2.0, Gradle 9.7.0, Java 21, and Xcode 27.3.

### Kotlin (`commonMain`)

#### Current release (`0.2.2`)

Version `0.2.2` is hosted in the repository specified by the [v0.2.2 release manifest](https://github.com/nick-cobra/cobra-ui/releases/tag/v0.2.2). Set its `mavenRepository` value as `cobraUiMavenRepository` in your Gradle properties, register it in `settings.gradle.kts` inside `dependencyResolutionManagement.repositories`, and keep `google()` and `mavenCentral()` for Android and Compose dependencies:

```kotlin
exclusiveContent {
    forRepository {
        maven { url = uri(providers.gradleProperty("cobraUiMavenRepository").get()) }
    }
    filter { includeGroup("io.github.nick-cobra") }
}
```

Then add either or both dependencies to `commonMain.dependencies`:

```kotlin
implementation("io.github.nick-cobra:cobra-ui:0.2.2")
implementation("io.github.nick-cobra:cobra-navigation:0.2.2")
```

#### **From 0.3.0** (Maven Central)

These steps work once `0.3.0` is published. From that version, the packages are on Maven Central — `google()` and `mavenCentral()` are all you need. If you come from `0.2.2`, remove its `exclusiveContent` block from `settings.gradle.kts`: with it, Gradle looks for Cobra UI only in the old repository and does not find `0.3.0`.

```kotlin
implementation("io.github.nick-cobra:cobra-ui:0.3.0")
implementation("io.github.nick-cobra:cobra-navigation:0.3.0")
```

### Swift (`CobraNavigation`)

Add `https://github.com/nick-cobra/cobra-ui` in Xcode using the **Exact Version** rule (or via `Package.swift`), link the `CobraNavigation` product to your iOS target, and `import CobraNavigation`. Use the version that matches your Kotlin packages.

**Current release (`0.2.2`):**

```swift
.package(url: "https://github.com/nick-cobra/cobra-ui", exact: "0.2.2")
```

**From 0.3.0**, once that version is published:

```swift
.package(url: "https://github.com/nick-cobra/cobra-ui", exact: "0.3.0")
```

`CobraNavigation` accepts caller-supplied `UIViewController` instances and works both with Compose Multiplatform roots and in standalone Swift apps.

## Quick Start

### Native UI (`cobra.ui`)

**From 0.3.0:** omitting `environment` uses the surrounding presentation environment by default. For `0.2.2`, pass `environment` explicitly as shown in the [v0.2.2 README](https://github.com/nick-cobra/cobra-ui/blob/v0.2.2/README.md#quick-start).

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

Pass `background = NativeSheetBackground.SystemMaterial` to `NativeSheet` or `NativeStepSheet` to let iOS 26+ Liquid Glass show through transparent Compose content (`NativeSheetBackground.Opaque` is the default).

### Native iOS Tabs (`CobraNavigation`)

Mount retained `UIViewController` roots (Swift or Compose) inside a native SwiftUI tab shell:

```swift
CobraTabHost(selection: $selection, tabs: [
    CobraTabDescriptor(id: "gallery", title: "Gallery", systemImage: "square.grid.2x2"),
    CobraTabDescriptor(id: "tasks", title: "Tasks", systemImage: "checklist"),
]) { tab in
    CobraTabContent(
        CobraControllerHost(factory: {
            tab == "gallery" ? galleryController : tasksController
        }),
        barVisible: true
    )
}
```

For UIKit page stacks, toolbars, and guarded Back transitions, see [`CobraNavigationHost` and `CobraSystemBackBridge`](docs/components-and-navigation.md#native-host-execution).

## Sample App & Documentation

- **[Sample App (`samples/packaging`)](samples/packaging)** — End-to-end Android and iOS Gallery and Tasks app demonstrating sheets, step flows, pickers, alerts, menus, theming, native tabs, and guarded Back gestures.
- **[Components & Navigation Guide](docs/components-and-navigation.md)** — Full reference covering state ownership, lifecycle, platform behaviour, and integration details.
- **[Verification & Releasing](docs/releasing.md)** — Local packaging, ABI snapshot checks, iOS test runner, and release workflow.

## Contributing

Contributions are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) and run the [packaging and ABI verification checks](docs/releasing.md) before proposing changes to the public API or distribution.

---

Cobra UI is built by CobraHQ. [Changelog](CHANGELOG.md) · [MIT Licence](LICENSE)
