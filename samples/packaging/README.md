# Independent component and navigation gallery

This sample uses the two Cobra UI libraries and the `CobraNavigation` Swift package. Its Tasks and Gallery data are in memory, and the sample works without a backend.

Gallery demonstrates a confirmation, shared-content sheet, date, time, menu, native buttons, text styles, action groups and segmented controls.
On iOS 26 or later it also opens the [native glass button trial](../../docs/trials/ios-glass-button.md).
Tasks has two independent synthetic records. Open a task, edit its title, Save,
and return through its exact detail to the originating Tasks list. Changing tabs
retains an editor and its draft. Dirty Cancel/Back asks for Save, Discard or Keep
editing; an interrupted gesture leaves the same entry visible. The example's
Prevent exit control retains a successfully saved editor with No changes.

The task state owns committed titles and completion/removal. Drafts belong to
editor entries. Menu and confirmation callbacks use the same current records as
the list, including titles edited before returning to Gallery. On iOS the Tasks
list and Gallery each own the confirmation they present, because a hidden tab
stays composed and would otherwise present the other's request too. Removing the
second task retires its parked detail/editor history; the first task remains.
All mutations are in memory and reset when the sample process restarts.

On Android the caller retains the Tasks Nav3 back stack and renders it with
`NavDisplay`. The extracted adapter correlates accepted, committed, cancelled
and rejected operations. Returning to Tasks rebinds the retained entries under
a fresh mount without replaying feature commands. On iOS, one retained tab owner
and native navigation controller live with the sample scene; an outer view
container can remount them without rebuilding the stack or changing selection.
The Swift host does not link another Kotlin framework: `PackagingSample` is the
consumer's single static umbrella and exports both Kotlin modules.

## Run the sample

You need Java 21 and the Android SDK with platform 37.1. For iOS you also need an Apple Silicon Mac with
Xcode 26 or later. You do not have to install Gradle: the wrapper in this repository downloads the right version.

The sample uses the library source in the same clone, so a change to the library is in the sample after the next build.

### Android

Set `ANDROID_HOME` to your Android SDK, which on a Mac is usually `~/Library/Android/sdk`. Then run this from the root
of the clone:

```sh
./gradlew -p samples/packaging :androidApp:assembleDebug
```

The app is in `samples/packaging/androidApp/build/outputs/apk/debug/`. To install it on a running emulator or a
connected device, use `:androidApp:installDebug` instead.

To see the [list beside its detail](../../docs/components-and-navigation.md#a-list-beside-its-detail-on-android), use a
tablet or a foldable and start the installed app with:

```sh
adb shell am start -n cobra.sample/cobra.sample.app.PackagingActivity --ez list-detail true
```

### iOS

Open `samples/packaging/ios/PackagingApp.xcodeproj`, select the scheme `PackagingApp` and an iPhone simulator, and press
Run. Xcode builds the Kotlin code too, so the first Run takes some minutes.

Xcode does not read the settings of your shell. The build therefore looks for Java 21 where macOS or Homebrew installs
it, and for the Android SDK in `~/Library/Android/sdk`. If your SDK is in another place, put the line
`sdk.dir=/path/to/sdk` in a file `local.properties` in the root of the clone, and in `samples/packaging`.

The scheme `ShortSetup` runs a second, small app: `ShortSetup.swift` is all its Swift, and its pages are in `IosApp.kt`. The
[README](../../README.md#a-new-app-with-native-ios-navigation-cobratabstacks) of the library explains both files.

A generic device build needs no signing:

```sh
xcodebuild -project samples/packaging/ios/PackagingApp.xcodeproj -scheme PackagingApp \
  -destination 'generic/platform=iOS' build CODE_SIGNING_ALLOWED=NO
```

## Build against a public release

The sample on `main` can use parts of the library that are not released yet. To build it against a release, check out
the tag of that release. For the current release that is `v0.3.0`:

```sh
git checkout v0.3.0
```

Then follow `samples/packaging/README.md` at that tag. The sample there uses the library source of that release. To use
the packages from Maven Central instead, see the next section and give `https://repo1.maven.org/maven2/` as the repository.

## Build from published packages

`verify_packaging.py --check-contracts` in the root of the clone publishes the libraries into a separate Maven
repository and builds a copy of the sample from it. It checks that both libraries really came from that repository.

To do the same by hand, give the build a repository that has the libraries. It then never uses the library source, and
fails when a package is missing:

```sh
./gradlew -p samples/packaging -PpackagingRepository="$COBRA_UI_MAVEN_URL" :androidApp:assembleDebug
xcodebuild -project samples/packaging/ios/PackagingApp.xcodeproj -scheme PackagingApp \
  -destination 'generic/platform=iOS Simulator' build PACKAGING_REPOSITORY="$COBRA_UI_MAVEN_URL"
```

## Versions

The standalone build pins Kotlin 2.4.20, Compose 1.13.0, Material 3
1.13.0, Navigation 3 1.2.0 and AGP 9.2.1. Its declared build minima are
Android API 26 and iOS 16. The Android build uses compile SDK 37.1. Native verification
records the actual device, OS, Xcode/Swift toolchain, source digests and results.
These build minima do not substitute for that runtime evidence.

## Narrow window

Launch the iOS sample with `--narrow-window` to show it in a window that is 320
points wide. The window keeps the size that it has at launch. `PackagingActionGroupTests` uses it to check that the actions of the
Gallery's action group are stacked there.

## Kotlin shell trial

Launch the iOS sample with `--shell-trial` to open two tabs whose labels, badge,
title, toolbar action and background are described in Kotlin. Add
`--shell-trial-solid` for a solid background. These types are a trial and stay in
the sample. The [trial record](../../docs/trials/kotlin-ios-shell.md) has the
results and decisions.

## Native text field trial

Launch the iOS sample with `--text-field-trial` to open a form that shows the same
four fields as Compose's own fields or as embedded UIKit fields. These types are a
trial and stay in the sample. The [trial record](../../docs/trials/ios-text-field.md)
has the conditions and results.

## Renderer and modifier boundaries

- Android uses the extracted Material Compose presentations and a Material
  navigation bar. The iOS tab/Back chrome, plain alerts, sheets, calendars,
  wheels and menus are native platform surfaces.
- Lists, editor fields, arbitrary sheet content and the caller's theme remain
  Compose content. The library does not translate arbitrary Compose controls
  into UIKit controls.
- Android alert/button modifier slots and semantics tags belong to the Android
  renderer. They cannot style or measure a UIKit alert action. Shared sheet
  content reads its presented root's safe area and keyboard insets.
- Opening a picker does not write the committed value. Confirm/Done commits;
  cancellation, Back or a dismissed sheet leaves it unchanged. Date bounds and
  selectable-day policy are caller inputs. Android clock-format changes re-key
  the existing time dialog; iOS wheels follow the device setting.
- Appearance belongs to the caller/window. Gallery supplies Light, Dark and
  System; its open presentations and retained editor use that current choice.
  The sample's iOS theme observes UIKit content-size changes and supplies its
  body-text scale to Compose. Presented content inherits that font scale while
  keeping its own physical window density. Text reflow and keyboard avoidance
  preserve the same actions and draft.
- On Android, "Material scheme" in the Adaptive theme section switches between
  the platform colours and a custom Material scheme passed to `CobraTheme`. The
  section and its step sheet use the same theme root. iOS keeps its UIKit
  colours, so it does not show the control.

## Compatibility and lifetime proof

Run both modules' `checkKotlinAbi` tasks against their committed compiler dumps.
The full isolated `--check-contracts` build also verifies root/platform module
coordinates, versions and advertised payload SHA-256 values. Android-only output
contains four modules and does not claim Apple artifact coverage. Swift API
comparison uses the compiled source package and `swift-api-digester`; a matching
source package never supplies a second Kotlin runtime.

Hosted native checks exercise actual window-mounted controllers, not a model
stack. The bounded round-trip measurement uses two warm-up cycles and six
recorded cycles, checks the retained root and weak destination references, and
records its polling resolution. Compare the same harness, device and OS with the
baseline before interpreting a timing change.

Kotlin/Native can retain unreachable Objective-C interop wrappers until its next
collection. The sample's hosted lifetime probe explicitly collects that runtime
within a bounded collection/poll loop before an ARC weak-reference assertion.
The sheet check records collection counts, verifies no growth across eight
open/close cycles, ends the caller lifecycle/composition, and requires every
presentation and its caller controller to be released. It is test instrumentation,
never a Gallery action or a production memory-management policy.
