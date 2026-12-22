# Reference app

A small task app for Android and iOS. A person signs in, opens a task, edits it, saves it and signs out. Use it to see how the app and Cobra UI share the work across a whole journey. For single components, see [Gallery and Tasks](../packaging).

The accounts and tasks are made up and live in memory. Nothing is sent over a network or kept after the app closes, and this is not an example of secure sign-in.

## Try it

| Email | Password | Tasks |
| --- | --- | --- |
| `alex@example.com` | `garden-42` | Water the garden, Book the community hall, Return library books |
| `sam@example.com` | `harbour-17` | Repair the bicycle, Plan the harbour walk |

- Use any other password to see the sign-in error.
- Save a task with the title `Fail to save` to see a save fail. Change the title and save again to see it work.
- Sign-in and each save take 1.5 seconds, so you can press Back or leave the app while one is running.

## Run it

You need Gradle 9.7.0, Java 21 and the Android API 37.1 SDK. The iOS app also needs an Apple Silicon Mac with Xcode 26 or later.

The app uses Cobra UI from a local Maven repository. Run these commands from the root of this repository, and choose any folder outside it for `COBRA_MAVEN`.

```sh
export COBRA_MAVEN=/tmp/cobra-ui-maven
gradle publishAllPublicationsToPackagingRepository -PpackagingRepository="$COBRA_MAVEN"
cd samples/reference
```

### Android

Start an emulator or connect a device, then install the app and open **Cobra Tasks**.

```sh
gradle :androidApp:installDebug -PpackagingRepository="$COBRA_MAVEN"
```

Run the tests with:

```sh
gradle :shared:testAndroidHostTest :androidApp:testDebugUnitTest -PpackagingRepository="$COBRA_MAVEN"
```

### iOS

Build the shared framework and copy it to where the Xcode project looks for it.

```sh
gradle :shared:assembleReferenceSharedDebugXCFramework -PpackagingRepository="$COBRA_MAVEN"
mkdir -p ios/Artifacts
rm -rf ios/Artifacts/ReferenceShared.xcframework
cp -R shared/build/XCFrameworks/debug/ReferenceShared.xcframework ios/Artifacts/
open ios/ReferenceApp.xcodeproj
```

Choose the **ReferenceApp** scheme and a simulator, then run. Repeat this step after a change to the shared Kotlin code. To keep a sign-in or save running for longer, add the launch argument `-ServiceDelayMilliseconds 5000` to the scheme. Add `-Appearance dark` or `-Appearance light` to keep one appearance.

Run the tests with an identifier from `xcrun simctl list devices`:

```sh
xcodebuild test -project ios/ReferenceApp.xcodeproj -scheme ReferenceApp \
  -destination 'id=<simulator identifier>' -parallel-testing-enabled NO
```

`python3 verify_packaging.py` in the repository root runs the Android tests and builds the Android app and the iOS framework from freshly published packages.

## Who does what

The app owns:

- the accounts, tasks, sign-in, saving and error messages
- each form's typed values, its progress and whether it may be left
- the screens, their titles and the tabs
- the history of open steps, and dropping it when the person signs out
- its theme and colours
- on iOS, the Back item of the task detail and the navigation bar. Until [#59](https://github.com/nick-cobra/cobra-ui/issues/59) and [#60](https://github.com/nick-cobra/cobra-ui/issues/60) are fixed, holding Back and VoiceOver's escape gesture would leave a form without asking. [`TaskNavigator.swift`](ios/App/TaskNavigator.swift) makes both do what a tap does.

Cobra UI owns:

- the native date picker and the native discard question
- the iOS tab bar, navigation stack, Back button and swipe back
- running each move between steps, and reporting the step that is really visible, including when a swipe back is cancelled

The app keeps its state outside the screens. On Android the `Application` holds it, and on iOS the window scene does. A screen that is rebuilt finds the same step, values and progress, and an operation that was running completes once. Each signed-in session has its own tasks and history, so nothing of one account is left for the next.

## Find the code

| Topic | Source |
| --- | --- |
| Sign-in | [`SignInScreen.kt`](shared/src/commonMain/kotlin/cobra/reference/SignInScreen.kt) and [`ReferenceState.kt`](shared/src/commonMain/kotlin/cobra/reference/ReferenceState.kt). The accounts are in [`ReferenceService.kt`](shared/src/commonMain/kotlin/cobra/reference/ReferenceService.kt). |
| Navigation | [`Session.kt`](shared/src/commonMain/kotlin/cobra/reference/Session.kt) holds the history. [`ReferenceApp.kt`](shared/src/androidMain/kotlin/cobra/reference/ReferenceApp.kt) shows it on Android. [`TaskNavigator.swift`](ios/App/TaskNavigator.swift) and [`ReferenceRootView.swift`](ios/App/ReferenceRootView.swift) show it on iOS. |
| Forms | [`TaskForm.kt`](shared/src/commonMain/kotlin/cobra/reference/TaskForm.kt) holds the values, the progress and the rule for leaving. [`TaskScreens.kt`](shared/src/commonMain/kotlin/cobra/reference/TaskScreens.kt) shows them. |
| Keyboard handling | `FormColumn` in [`FormContent.kt`](shared/src/commonMain/kotlin/cobra/reference/FormContent.kt) |
| Accessibility | `SubmitButton` in [`FormContent.kt`](shared/src/commonMain/kotlin/cobra/reference/FormContent.kt) shows a hint, and an error in its place, in one element, so a screen reader announces the error and finds it again. [`ReferenceJourneyTest.kt`](androidApp/src/test/kotlin/cobra/reference/app/ReferenceJourneyTest.kt) and [`AccessibilityTests.swift`](ios/UITests/AccessibilityTests.swift) check labels and audit the screens. [`VoiceOverTests.swift`](ios/UITests/VoiceOverTests.swift) goes through the app with VoiceOver on, and needs Xcode 27 and an iOS 27 simulator. |
