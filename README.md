# Cobra UI

[![Release](https://img.shields.io/github/v/release/nick-cobra/cobra-ui)](https://github.com/nick-cobra/cobra-ui/releases/latest)
[![CI](https://github.com/nick-cobra/cobra-ui/actions/workflows/ci.yml/badge.svg)](https://github.com/nick-cobra/cobra-ui/actions/workflows/ci.yml)
![Platforms](https://img.shields.io/badge/platforms-Android%2026%2B%20%7C%20iOS%2016%2B-blue)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)

**Native iOS (UIKit/SwiftUI) and Android (Material 3) UI components and navigation for Compose Multiplatform.**

Write your screens once in Kotlin while sheets, pickers, alerts, menus, navigation, and native buttons run on real platform controls — UIKit and SwiftUI (including iOS 26+ Liquid Glass) on iOS, and Material 3 on Android.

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

- **Real platform controls, not skin-deep mimics** — Sheets, alerts, pickers, menus, and buttons delegate to UIKit on iOS (with iOS 26+ Liquid Glass) and Material 3 on Android.
- **Swift-first iOS navigation** — `CobraNavigation` is a native Swift package built on SwiftUI `TabView` and `UINavigationController`, so iOS teams can read, debug, and mix Swift and Compose screens incrementally.
- **Guarded transitions and draft safety** — Intercept Back buttons, Back history long-presses, interactive swipe-back gestures, and sheet dismissals before losing unsaved work.
- **Modular by design** — Adopt UI components, Kotlin navigation contracts, and the Swift iOS navigation host independently.

## Packages

| Package | Distribution | Namespace / Import | Purpose |
| --- | --- | --- | --- |
| `cobra-ui` | Kotlin Multiplatform | `cobra.ui` | Native sheets, step sheets, alerts, date/time pickers, menus, theming, buttons, segmented controls, typography, and action groups |
| `cobra-navigation` | Kotlin Multiplatform | `cobra.navigation` | Shared navigation contracts, Android Navigation 3 host adapter, and list-detail for Android |
| `CobraNavigation` | Swift Package Manager | `import CobraNavigation` | SwiftUI tabs, UIKit navigation stacks, guarded Back, and split list-detail for iOS |

## Components & Navigation

| Feature | Android | iOS |
| --- | --- | --- |
| [Sheets & step sheets](docs/components-and-navigation.md#step-sheets) | Material 3 Compose bottom sheet and multi-step flow | UIKit sheet hosting caller-supplied Compose content |
| [Confirmation alerts](docs/components-and-navigation.md#plain-confirmation-alerts) | Material 3 Compose alert | UIKit `UIAlertController` with text actions |
| [Date & time pickers](docs/components-and-navigation.md#date-and-time-pickers) | Material calendar and time inputs | UIKit calendar and time wheels |
| [Anchored & overflow menus](docs/components-and-navigation.md#anchored-and-overflow-menus) | Compose Material menu | UIKit `UIMenu` attached to a native anchor |
| [Buttons](docs/components-and-navigation.md#buttons) | Material 3 button, also with an icon | `UIButton` (Liquid Glass on iOS 26+, filled/tinted earlier), also with an SF Symbol |
| [Switches](docs/components-and-navigation.md#switches) | Material 3 switch | `UISwitch`, green or in the app's accent |
| [Segmented controls](docs/components-and-navigation.md#segmented-controls) | Material 3 single-choice segmented buttons | `UISegmentedControl` with labels that follow the text size |
| [Typography](docs/components-and-navigation.md#typography) | Text styles from the app's `MaterialTheme` (plus `title1`, `title3`, `callout`, `caption2` **From 0.5.0**) | UIKit Dynamic Type styles following text size and Bold Text (plus `title1`, `title3`, `callout`, `caption2` **From 0.5.0**) |
| [Action groups](docs/components-and-navigation.md#action-groups) | Actions side by side, or stacked when space is tight | Shared adaptive layout |
| [Navigation](docs/components-and-navigation.md#navigation-contract) | Adapter for the app's Navigation 3 stack | Swift package for SwiftUI tabs, UIKit stacks, toolbars, and guarded Back (plus a Kotlin Navigation 3 adapter for Compose-hosted screens) |
| [Tabs with page stacks](docs/components-and-navigation.md#tabs-with-page-stacks-in-one-swift-file) | Not included: use Navigation 3 | `CobraTabStacks`: native tabs, stacks, and guarded Back from one short Swift file |
| [List and detail](docs/components-and-navigation.md#a-list-beside-its-detail) | [`CobraListDetailHost`](docs/components-and-navigation.md#a-list-beside-its-detail-on-android) on tablets and open foldables | [`CobraListDetailHost`](docs/components-and-navigation.md#a-list-beside-its-detail-on-ios) on iPad and open iPhone Duo |

This page describes `main`; features marked **From X.Y.Z** are not in the current release, 0.4.0.

## Installation

Requires Android API 26+, iOS 16+, and Xcode 26+ (Swift 5 language mode). Built and tested with Kotlin 2.4.20, Compose Multiplatform 1.13.0, Navigation 3 1.2.0, Gradle 9.7.0, Java 21, and Xcode 27.3.

### Kotlin (`commonMain`)

The packages are on Maven Central, so `google()` and `mavenCentral()` are all you need. Add either or both dependencies to `commonMain.dependencies`:

**Current release (`0.4.0`):**

```kotlin
implementation("io.github.nick-cobra:cobra-ui:0.4.0")
implementation("io.github.nick-cobra:cobra-navigation:0.4.0")
```

**From 0.5.0**, once that version is published:

```kotlin
implementation("io.github.nick-cobra:cobra-ui:0.5.0")
implementation("io.github.nick-cobra:cobra-navigation:0.5.0")
```

If you come from `0.2.2` or earlier, remove the `exclusiveContent` block for `io.github.nick-cobra` from `settings.gradle.kts`. With it, Gradle looks for Cobra UI only in the old repository and does not find `0.4.0`. The older versions stay available at the address in their [release manifests](https://github.com/nick-cobra/cobra-ui/releases).

### Swift (`CobraNavigation`)

Add `https://github.com/nick-cobra/cobra-ui` in Xcode using the **Exact Version** rule (or via `Package.swift`), link the `CobraNavigation` product to your iOS target, and `import CobraNavigation`. Use the version that matches your Kotlin packages.

**Current release (`0.4.0`):**

```swift
.package(url: "https://github.com/nick-cobra/cobra-ui", exact: "0.4.0")
```

**From 0.5.0**, once that version is published:

```swift
.package(url: "https://github.com/nick-cobra/cobra-ui", exact: "0.5.0")
```

`CobraNavigation` accepts caller-supplied `UIViewController` instances and works both with Compose Multiplatform roots and in standalone Swift apps.

## Quick Start

### Native UI (`cobra.ui`)

Omitting `environment` uses the surrounding presentation environment by default.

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

### A new app with native iOS navigation (`CobraTabStacks`)

One Swift file gives an iOS app native tabs, a native page stack in each tab, and a Back that can ask first. After that you work in Kotlin.

1. Create a Compose Multiplatform project with Android and iOS and shared UI, for example at [kmp.jetbrains.com](https://kmp.jetbrains.com).
2. Add both Cobra UI packages to `commonMain.dependencies` in the shared module, as in [Installation](#installation), with version `0.4.0` or later. Set the Android minimum SDK to 26 or higher; a new project can have 24 (`android-minSdk` in `gradle/libs.versions.toml`).
3. Open the iOS project in Xcode. Choose **File > Add Package Dependencies**, enter `https://github.com/nick-cobra/cobra-ui`, choose **Exact Version** with the version of your Kotlin packages, and add `CobraNavigation` to the app.
4. In the shared module, add `src/iosMain/kotlin/IosApp.kt`. It makes a page for each destination. Replace the screens with your own later:

   ```kotlin
   import androidx.compose.foundation.layout.*
   import androidx.compose.material3.*
   import androidx.compose.runtime.*
   import androidx.compose.ui.Modifier
   import androidx.compose.ui.unit.dp
   import cobra.navigation.CobraPage
   import cobra.ui.*

   class IosApp {
       fun page(destination: String, open: (String) -> Unit, close: () -> Unit): CobraPage = when (destination) {
           "recipes" -> CobraPage("Recipes", screen { Button({ open("edit/Soup") }) { Text("Soup") } })
           "settings" -> CobraPage("Settings", screen { Text("Your settings") })
           else -> editPage(destination.removePrefix("edit/"), close)
       }

       private fun editPage(recipe: String, close: () -> Unit): CobraPage {
           var note by mutableStateOf("")
           var asks by mutableStateOf(false)
           return CobraPage(
               title = recipe,
               controller = screen {
                   TextField(note, { note = it }, label = { Text("Your note") })
                   Button(close) { Text("Save") }
                   if (asks) NativeAlertDialog(
                       title = "Discard your note?",
                       text = null,
                       confirm = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive) { asks = false; close() },
                       dismiss = NativeDialogAction("Keep editing", NativeDialogActionStyle.Cancel) { asks = false },
                       onDismissRequest = { asks = false },
                   )
               },
               mayClose = { note.isEmpty() },
               askToClose = { asks = true },
           )
       }

       private fun screen(content: @Composable ColumnScope.() -> Unit) = createCobraUIContentController {
           MaterialTheme { Surface { Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), content = content) } }
       }
   }
   ```

5. Replace the content of the Swift file that has `@main` (`iOSApp.swift` in a new project) with this:

   ```swift
   import CobraNavigation
   import Shared
   import SwiftUI

   @main
   struct MyApp: App {
       private let app = IosApp()

       var body: some Scene {
           WindowGroup {
               CobraTabStacks(tabs: [
                   CobraTabDescriptor(id: "recipes", title: "Recipes", systemImage: "book"),
                   CobraTabDescriptor(id: "settings", title: "Settings", systemImage: "gearshape"),
               ]) { destination, stack in
                   let page = app.page(destination: destination, open: stack.open, close: stack.close)
                   return CobraStackPage(
                       title: page.title, controller: page.controller,
                       mayClose: page.mayClose, askToClose: page.askToClose
                   )
               }
           }
       }
   }
   ```

6. Change three things in it: `Shared` to the name of your Kotlin framework (`baseName` in the shared module's `build.gradle.kts`), `MyApp` if you like, and the tabs. The `id` of a tab is the destination of its first page.
7. Press **Run**.

To add a page, add a line to `page(…)` in Kotlin and call `open` with its destination. The Swift file stays as it is. The [guide](docs/components-and-navigation.md#tabs-with-page-stacks-in-one-swift-file) has the rules and limits.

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

For full control of UIKit page stacks, toolbars, and guarded Back transitions, see [`CobraNavigationHost` and `CobraSystemBackBridge`](docs/components-and-navigation.md#native-host-execution).

## Sample App & Documentation

- **[Reference app (`samples/reference`)](samples/reference)** — A small complete app for Android and iOS: sign in, open a task, edit it, save it and sign out. It shows form errors, a failed save, unsaved changes, the keyboard and screen readers, and which parts belong to the app and which to the library.
- **[Sample App (`samples/packaging`)](samples/packaging)** — End-to-end Android and iOS Gallery and Tasks app demonstrating sheets, step flows, pickers, alerts, menus, theming, native tabs, and guarded Back gestures.
- **[Components & Navigation Guide](docs/components-and-navigation.md)** — Full reference covering state ownership, lifecycle, platform behaviour, and integration details.
- **[Verification & Releasing](docs/releasing.md)** — Local packaging, ABI snapshot checks, iOS test runner, and release workflow.

## Contributing

This repository does not accept pull requests from outside CobraHQ. Bug reports and ideas are welcome: please [open an issue](https://github.com/nick-cobra/cobra-ui/issues). The code is under the [MIT licence](LICENSE), so you can fork it and change your own copy. [CONTRIBUTING.md](CONTRIBUTING.md) describes how CobraHQ's own changes are made.

---

Cobra UI is built by CobraHQ. [Changelog](CHANGELOG.md) · [MIT Licence](LICENSE)
