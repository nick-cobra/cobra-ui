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

You need Java 21 and the Android SDK with platform 37.1. The iOS app also needs an Apple Silicon Mac with Xcode 26 or later. You do not have to install Gradle: the wrapper in this repository downloads the right version.

The app uses the library source in the same clone. To copy its code into your own project you need Cobra UI 0.4.0 or later, because the iOS app uses [`CobraTabStacks`](../../README.md#a-new-app-with-native-ios-navigation-cobratabstacks).

### Android

Set `ANDROID_HOME` to your Android SDK, which on a Mac is usually `~/Library/Android/sdk`. Start an emulator or connect a device. Then run this from the root of the clone, and open **Cobra Tasks**:

```sh
./gradlew -p samples/reference :androidApp:installDebug
```

Run the tests with:

```sh
./gradlew -p samples/reference :shared:testAndroidHostTest :androidApp:testDebugUnitTest
```

### iOS

Open `samples/reference/ios/ReferenceApp.xcodeproj`, select the scheme **ReferenceApp** and an iPhone simulator, and press Run. Xcode builds the Kotlin code too, so the first Run takes some minutes. If it does not find Java or the Android SDK, see the [packaging sample](../packaging/README.md#ios), and put `local.properties` in the root of the clone and in `samples/reference`.

To keep a sign-in or save running for longer, add the launch argument `-ServiceDelayMilliseconds 5000` to the scheme. Add `-Appearance dark` or `-Appearance light` to keep one appearance.

Run the tests with an identifier from `xcrun simctl list devices`:

```sh
xcodebuild test -project samples/reference/ios/ReferenceApp.xcodeproj -scheme ReferenceApp \
  -destination 'id=<simulator identifier>' -parallel-testing-enabled NO
```

`python3 verify_packaging.py` in the root of the clone runs the Android tests and builds the Android app and the iOS framework from freshly published packages.

## Who does what

The app owns:

- the accounts, tasks, sign-in, saving and error messages
- each form's typed values, its progress and whether it may be left
- the screens, their titles and the tabs
- on Android, the history of open steps
- its theme and colours

Cobra UI owns:

- the native date picker and the native discard question
- on iOS, the tab bar, the pages of each tab, the Back button and swipe back. It asks the app before Back closes a page: a tap, holding Back, a swipe or VoiceOver's escape gesture
- on Android, running each move between steps and reporting the step that is really visible

The app keeps its state outside the screens. On Android the `Application` holds it, and on iOS the `App` does. An operation that was running completes once, also when its screen was rebuilt. The session keeps a changed form until it is saved or discarded, so nothing typed is lost with a screen. Each signed-in session has its own tasks and forms, so nothing of one account is left for the next.

The two platforms differ in one way. On Android an open form covers the tabs. On iOS the tabs stay visible, and the form waits in its tab while you look at the other one. Sign out is disabled while a save is running. Signing out drops a form that was not saved, without asking.

## Find the code

| Topic | Source |
| --- | --- |
| Sign-in | [`SignInScreen.kt`](shared/src/commonMain/kotlin/cobra/reference/SignInScreen.kt) and [`ReferenceState.kt`](shared/src/commonMain/kotlin/cobra/reference/ReferenceState.kt). The accounts are in [`ReferenceService.kt`](shared/src/commonMain/kotlin/cobra/reference/ReferenceService.kt). |
| Navigation | iOS: [`ReferencePages.kt`](shared/src/iosMain/kotlin/cobra/reference/ReferencePages.kt) makes the pages, and [`ReferenceRootView.swift`](ios/App/ReferenceRootView.swift) shows them. Android: [`Session.kt`](shared/src/commonMain/kotlin/cobra/reference/Session.kt) holds the history, and [`ReferenceApp.kt`](shared/src/androidMain/kotlin/cobra/reference/ReferenceApp.kt) shows it. |
| Forms | [`TaskForm.kt`](shared/src/commonMain/kotlin/cobra/reference/TaskForm.kt) holds the values, the progress and the rule for leaving. [`Session.kt`](shared/src/commonMain/kotlin/cobra/reference/Session.kt) keeps the unfinished forms. [`TaskScreens.kt`](shared/src/commonMain/kotlin/cobra/reference/TaskScreens.kt) shows them. |
| Keyboard handling | `FormColumn` in [`FormContent.kt`](shared/src/commonMain/kotlin/cobra/reference/FormContent.kt) |
| Accessibility | `SubmitButton` in [`FormContent.kt`](shared/src/commonMain/kotlin/cobra/reference/FormContent.kt) shows a hint, and an error in its place, in one element, so a screen reader announces the error and finds it again. [`ReferenceJourneyTest.kt`](androidApp/src/test/kotlin/cobra/reference/app/ReferenceJourneyTest.kt) and [`AccessibilityTests.swift`](ios/UITests/AccessibilityTests.swift) check labels and audit the screens. [`VoiceOverTests.swift`](ios/UITests/VoiceOverTests.swift) goes through the app with VoiceOver on, and needs Xcode 27 and an iOS 27 simulator. |
