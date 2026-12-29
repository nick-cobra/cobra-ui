# Trial: native text fields in a scrolling Compose form

Issue [#45](https://github.com/nick-cobra/cobra-ui/issues/45). Tested on 22, 23 and 29 December 2026.

**Overall result: A for ordinary text, and B for a password in its own function.** A keeps more of what an app expects from a Compose field. It cannot hold a password yet, because Compose puts the password itself in the accessibility value, and VoiceOver says it aloud. VoiceOver also skips some of A's fields. That must be solved or explained before release, or B is the better choice for every field.

Nothing here is a released API. The trial types live in `samples/packaging`.

## The two forms

| | A: Compose's fields | B: embedded UIKit fields |
| --- | --- | --- |
| Name, email | `BasicTextField` | `UITextField` in `UIKitView` |
| Password | `BasicSecureTextField` | `UITextField` with `secureTextEntry` |
| Notes, three lines or more | `BasicTextField` | `UITextView` that does not scroll by itself |
| Native input | `PlatformImeOptions { usingNativeTextInput(true) }` | UIKit's own |

Both forms use the same `TextFieldState` for each field, the same label, frame and error, and a 17-point font that follows the text size. Autocorrection and automatic capitals are off, so that a test finds the text it typed.

B uses configuration B of [the glass button trial](ios-glass-button.md) ([#38](https://github.com/nick-cobra/cobra-ui/issues/38)):

```kotlin
UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(), // default delay
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)
```

`safeAreaInsetsPolicy` keeps its default. The other configurations of #38 were not tried with a text field.

The page sets `onFocusBehavior = OnFocusBehavior.DoNothing`, because the form already ends at the keyboard. With Compose's default, which `createCobraUIContentController` uses, form A's whole page also moved up behind the status bar and left a gap of about 80 points above the keyboard.

## Run it

Build the sample with its [instructions](../../samples/packaging/README.md), then launch it with `--text-field-trial`. It opens form A. **Show form B** changes to B, and the text stays. Without the argument, the sample opens Gallery and Tasks as before.

| Part | File |
| --- | --- |
| The app's text, the page and form A | `shared/src/iosMain/kotlin/cobra/sample/TextFieldTrial.kt` |
| Form B | `shared/src/iosMain/kotlin/cobra/sample/TextFieldTrialEmbedded.kt` |
| Hosted tests | `ios/Tests/PackagingConsumerTests/TextFieldTrialTests.swift` |
| UI tests | `ios/UITests/TextFieldTrialUITests.swift` |

## Setup

- On 29 December, with the library as it is after 0.3.0: all the trial's tests passed in one run on an iPhone 18 Pro simulator with iOS 27.2, and all but the VoiceOver tests on an iPhone 17 Pro simulator with iOS 26.5. Control of VoiceOver needs iOS 27, so its tests skip on 26.5. The captures below, except the last, are from the run on 27.2.
- On 22 and 23 December: an iPhone 18 Pro simulator with iOS 27.0, for the recorded checks and the counts of rounds below, and for the last capture.
- VoiceOver was on in the simulator for its own tests. Xcode 27 can turn it on there, move it and read what it says, with `XCUIDevice.shared.voiceOverService`.
- The VoiceOver tests do not pass every time. On a very busy Mac, some runs of them, or of checks made from them, failed because the page did not appear in time after the launch, the keyboard did not open, VoiceOver said nothing, the control of VoiceOver gave an error, or a double tap on a key did not type its letter. A capture test, which does not use VoiceOver, also failed once, because the field that it had tapped did not get the keyboard. The causes are unknown. One failed run of the trial's UI tests therefore does not show by itself that the behaviour changed.
- A new simulator can stay light when a test first asks for dark, and the capture tests then fail. This is the simulator and not the page: iOS's own Settings app stayed light too. Run `xcrun simctl ui <UDID> appearance dark` once and restart the simulator before the tests.
- Xcode 27.3, Compose Multiplatform 1.13.0, Kotlin 2.4.20.

## Results

Where a condition has more than one part, each part has a row. A failed condition keeps its test, which states the behaviour seen and fails if that changes.

| Condition | A | B | Evidence |
| --- | --- | --- | --- |
| 1. A change from Kotlin keeps the text and the cursor on the screen, and a refused change is undone | Pass | Pass | Hosted: `testAChangeFromKotlinKeepsTheCursor…`, `testARefusedChangeIsUndone…`. UI, with the system keyboard: `testARefusedDigitDoesNotStay…` |
| 1. The app's `TextFieldState` has the cursor that is on the screen | Pass | **Fail:** the state keeps the cursor at the start | The same hosted tests |
| 1. A change from Kotlin survives a character typed at once after it | Pass | **Fail:** the typed character brings the old text back | Hosted: `testACharacterTypedRightAfterAChangeFromKotlin…` |
| 2. Typing Japanese with an unfinished word loses nothing | Pass | Pass | Hosted: `testAnUnfinishedWordIsKept…`. Recorded check with the Japanese keyboard |
| 2. A change from Kotlin during an unfinished word | **Fail:** the change stays, but the word ends and can no longer be converted | **Fail:** the word goes on, but the change is lost | Hosted: `testAChangeFromKotlinDuringAnUnfinishedWord…`. Recorded check with the Japanese keyboard |
| 3. Next moves from name to email to password, and Done closes the keyboard there | Pass | Pass | UI: `testNextAndDone…` |
| 3. Next goes on to the notes, the last field | **Fail:** Done on the password ends the order, and a person taps the notes | **Fail:** the same | The same test, which finds the notes empty after Done |
| 4. The line with the cursor is above the keyboard when the field gets the focus and after typing, also in notes taller than the form | Pass | Pass, with the trial's own code | UI: `testTheFocusedFieldStaysAboveTheKeyboard…` |
| 4. The line with the cursor stays above the keyboard while a person scrolls the form | **Fail:** a drag can move it behind the keyboard, and the next typed character brings it back | **Fail:** the same, and the trial's own code brings it back | The same test |
| 4. The whole field is above the keyboard when it gets the focus and fits | **Fail:** the keyboard covers what is below the cursor's line | Pass, with the trial's own code | The same test |
| 5. Double tap selects a word, and Copy and Paste work | Pass | Pass | UI: `testDoubleTapCopyAndPaste…` |
| 6. A drag at once, from a field, scrolls the form | Pass | Pass | UI: `testADragFromAFieldScrollsTheForm…` |
| 6. A drag after the finger has rested for 0.6 seconds (recorded, not judged) | The form does not scroll, and the field does not take the hold | The form does not scroll. The field gets the cursor and the keyboard | UI: `testAHeldDragFromAField…` |
| 7. The password is hidden on screen | Pass | Pass | A: the captures show dots. B: hosted `testThePasswordIsDrawnAsDotsInFormB`, and the Simulator picture below |
| 7. The password is not in the accessibility value | **Fail:** the value is the password | Pass: the value is dots | UI: `testThePasswordIsHidden…` |
| 7. AutoFill's content types are set | Pass | Pass | Hosted: `testTheFieldsTellAutoFillWhatTheyHold…` |
| 7. Filling a saved password | Not testable | Not testable | The simulator has no saved password, and the sample has no associated domain |
| 8. A field in view is one accessibility element with its label, value and error | Pass | Pass | UI: `testEachFieldIsOneElement…`, with the tree attached |
| 8. With VoiceOver off, a field scrolled out of view is still an accessibility element | Pass | **Fail:** it has no element until it scrolls into view | The same test |
| 8. VoiceOver says each field's label, value and error | Pass | Pass | UI: `testVoiceOverReadsEachField…` |
| 8. VoiceOver says that the password field is secure, and keeps the password to itself | **Fail:** it says "Password secret Text field", so it says the password aloud | Pass: it says dots and "Secure text field" | The same test |
| 8. VoiceOver does not say a character typed into the password | Pass | Pass | UI: `testVoiceOverSpeaksTypedCharacters…` |
| 8. Moving VoiceOver forward reaches fields below the screen and scrolls them into view | Pass for name, email and password. **Partly for the notes:** they are reached, but only 158 of their 212 points show | Pass | UI: `testVoiceOverReachesFieldsOutOfView…`, at the largest text size |
| 8. Moving VoiceOver forward reaches the notes behind the keyboard | **Fail:** it skips them, for a later row or the keyboard | **Fail** from the password while it is edited. Pass when the name is edited | UI: `testVoiceOverBehindTheKeyboard…` |
| 8. Moving VoiceOver back from the password reaches the email field, with the keyboard open and the name edited | **Fail** in 4 of 4 rounds: it skips the email and the name | Pass in 5 of 5 rounds | Recorded check, no test |
| 9. At the largest text size the field grows and its text is readable | Pass: 44 to 85 points | Pass: 44 to 85 points | UI: `testTheFieldsGrowAtTheLargestTextSize…`, and the captures |
| 10. A parent can ask for `IntrinsicSize` | Pass | Pass, with the trial's own sizes | Hosted: `testAParentCanAskForTheSizes…`. The form's rows also use `height(IntrinsicSize.Min)` |
| 11. Scrolling a field off screen and back keeps its text | Pass | Pass | UI: `testTextIsKeptOffScreen…` |

More about these results:

- **Condition 1, a change that B lost at first:** the first version of B gave the app's text to UIKit in the `update` block of `UIKitView`. That lost an ordinary change, with nothing typed after it, in 13 of 40 runs of `testAChangeFromKotlinKeepsTheCursorInFormB`. The logs show why. Compose composed the form with the new text but did not run the block. It ran the block at its next drawing, and new text in a UIKit field gives Compose nothing to draw. In another 40 runs the field still showed the old text after two seconds in 15, and a forced drawing brought the new text in all 15. B now gives UIKit the text in a `SideEffect`, right after the composition. The same test then passed 60 times out of 60. **A public field must not rely on the `update` block for the app's text.**
- **Condition 1, the cursor in Kotlin:** the trial's B passes the text to the app, but not the cursor. The cursor on the screen is right, and an app that reads `state.selection`, for example to insert something at the cursor, gets the wrong place. This comes from the way the trial connects the field. A public field on B would have to pass the cursor in both directions, which the trial did not try.
- **Condition 1, a character typed at once:** B gives the app's text to UIKit in the next composition. Only a character that arrives before that shows the failure, so the hosted test types it in the same turn. This comes from the way the trial connects the field, not from UIKit: in a scratch copy that passed the change to the field at once, the field kept both the change and the character.
- **Condition 2, recorded check:** the simulator had the Japanese (Romaji) keyboard, and a UI test tapped its keys. Both forms showed にほん, kept it while the page drew an error, and finished it as 日本語. When **Capitalise the name** changed "sam" before the unfinished word, A showed "Sam にほn", and the next keys started a new word. B kept "sam", and choosing 日本語 finished the word. The committed test makes an input method's calls, because a simulator does not have this keyboard at first. The recorded check ran on the first version of B. The hosted tests passed on the final one.
- **Condition 3:** Return starts a new line in the notes, so the order is name, email, password, and Done is on the password. No key of the keyboard goes from the password to the notes: a person taps them. This is the way the trial sets the keys, the same in both forms, and not a limit found in either kind of field. Next on the password was not tried.
- **Condition 4, scrolling by hand:** the form follows the finger, so a person can move the field that they edit behind the keyboard. The form does not hold the field in view. Other iOS forms scroll in this way too, so this is not counted against either form in the answers below.
- **Condition 4:** in a scratch copy whose form did not end at the keyboard, this test failed for both forms. After typing, the test checks that the cursor's line is between the top of the form and the keyboard. For the long notes, the picture below shows the line too.
- **Condition 6:** in both kinds of drag the fields held text and were not focused. A hold without a drag gave the same result as the held drag. In B a hold puts the cursor in the field and usually opens the edit menu, as in other iOS apps. In A nothing happens: a person has to tap the field first. Both iOS versions behave in this way.
- **Condition 7:** the value was also the password with `usingNativeTextInput` off, so it does not come from the native input. The accessibility tree also shows this field as an ordinary text view, not as a secure field. The email field has the content type `username`, because AutoFill pairs a saved password with that type.
- **Condition 8, what VoiceOver says:** with "sam" in the email field and an error on the page, both forms say "Email. Enter an email address sam Text field". The password field is the one difference in the kind of element. The tests did not check whether VoiceOver says an error by itself at the moment it appears.
- **Condition 8, typing:** with the software keyboard, VoiceOver says the key under the finger, such as "r Romeo", in the name and password fields. The email and the notes were not typed into with VoiceOver on. In the name field it then says the typed "r". In the password field of both forms it said only the key in every recorded round. The test looks for the single letter there, so it would not notice longer speech or a letter that it did not hear. In A it says the whole password when it moves to the field later.
- **Condition 8, fields out of view:** the missing elements of B do not stop VoiceOver. Once VoiceOver is on, B's fields are in the tree out of view too.
- **Condition 8, behind the keyboard:** the notes were behind the keyboard. In A, and in B while the empty password was edited, the next element after the password was usually "Example row 6". The page had scrolled until most of the notes and rows 1 to 5 were in view above the keyboard, and VoiceOver still skipped them. In A it sometimes went from the empty password into the keyboard instead: to the **Passwords** button that iOS shows above the keys, or to the "q" key. In B it went to that button when the password had text. The next moves went to the next keys, but no round followed VoiceOver to the end of the keyboard after it went there by itself. In one round of B a test put VoiceOver on the **Passwords** button. From there it said each key, stayed on the last one and did not come to the notes. The cause of all this is unknown. The test accepts both ways, and fails if VoiceOver goes from the edited password to the notes. In B while the name was edited, the form scrolled when VoiceOver came to the password, and the notes were next.
- **Condition 8, moving back:** with the keyboard open and the name edited, VoiceOver in A went from the password to **Capitalise the name** or to the page title, and so skipped the email and the name. This happened in all 4 rounds that came back to the password. In B it went to the email field in all 5 such rounds. At the largest text size without the keyboard, A skipped the email once. There, moving back from the name in A, VoiceOver said only "Button", without the button's name, in 10 of 12 rounds, and it often skipped other buttons above the form. In B it said the buttons' names, and skipped one button once. The trial does not show the cause. These are recorded checks without a test.
- **Condition 8, after the notes in A:** at the largest text size, VoiceOver sometimes went from "Example row 1", just below the notes, back to the top of the page instead of to "Example row 2". This happened in 4 of 5 rounds with three seconds between the moves, in 0 of 5 without a wait, and in 1 of 6 where the test read the page after each move. B did not do it there in the 10 rounds of the first two kinds. The trial does not show the cause. No test states this, because it does not happen every time.
- **Condition 8, moves of a test in B:** when a test read the page straight after each move, VoiceOver missed the password in 4 of 6 rounds of B. It skipped the field twice and went back to the top of the page twice. In 10 rounds that did not read the page between the moves, it reached every field. The committed tests therefore wait three seconds after each move.
- **Condition 9:** a long email does not fit at the largest size in either form. After editing, A shows its end and B shows its start with an ellipsis.
- **Suggestions.** With autocorrection off, B still shows the row for suggestions above the keyboard, and A does not.
- **B draws over the edge of the form.** The scrolling form does not cut an embedded field at its edge. Text scrolled past the top shows over the status bar, and would show over a Compose bar. The long notes below show this.

## Choices that affect the comparison

- **Errors.** The iOS accessibility code in Compose 1.13.0 does not read the `error` semantics. This comes from reading the published library. Both forms therefore add the error to the field's label.
- **Unfinished words in B.** While a word is unfinished, B passes the text to the app but does not write to the UIKit field.
- **The keyboard in B.** The form asks Compose to bring the focused UIKit field into view when the field gets focus, when its text or height changes and when the keyboard moves. It asks for the whole field, or for the cursor's line if the field is taller than the form. A gets its own behaviour from Compose.
- **Sizes in B.** Compose does not promise intrinsic sizes for an embedded view. B answers with UIKit's sizes, as `NativeButton` does.

## Captures

A is on the left and B on the right. The password holds six characters in both. B's looks empty here because a test's capture leaves the text of a secure UIKit field out. The last picture shows what a person sees. The test for the light and dark captures also checks the brightness of each, so a dark capture that stayed light fails.

Light:

![Both forms in light](ios-text-field/light.png)

Dark:

![Both forms in dark](ios-text-field/dark.png)

Largest text size:

![Both forms at the largest text size](ios-text-field/largest-text.png)

Notes taller than the form, with the cursor on the last line:

![Long notes in both forms](ios-text-field/long-notes.png)

B's password, taken with `xcrun simctl io screenshot`, which includes the text of a secure field:

![Six dots in the password field of form B](ios-text-field/password-b.png)

## Answers

1. **Which form should a public `NativeTextField` use, or neither?** A. Both forms pass typing, the keyboard's keys, selection, scrolling, text size and intrinsic sizes. A also gets an app's change without code of our own, keeps it when typing goes on at once, is cut at the edge of the form, and keeps the cursor in the app's state, and needs no code of our own for sizes or the keyboard. A hold on a field that is not focused does nothing in A. Outside the password it also fails in places: the keyboard can cover the part of the field below the cursor's line, an app's change ends an unfinished word, VoiceOver skips a field behind the keyboard, it skips the email and the name when it moves back with the keyboard open, and at the largest text size it can go back to the top after the notes. B also skips a field behind the keyboard when the person edits the field just before it. With VoiceOver, B is clearly the better form for reaching fields. We still propose A because of the code that B needs, but only if these VoiceOver failures are solved or explained before release. If they cannot be, B is the better choice for every field.
2. **Can the secure field share it?** No. In A, anything that reads the accessibility tree gets the password, and VoiceOver says it aloud to everyone near. The secure field should be a separate function that uses B's `UITextField`, which keeps it out. If a later Compose version fixes the value, the tests for A fail, and the secure field can move to A.
3. **Which conditions remain risks?**
   - For A: a change from Kotlin during an unfinished word (2), the part of the field below the cursor's line (4), and VoiceOver (8). VoiceOver skips a field behind the keyboard, skips fields when it moves back with the keyboard open, and at the largest text size can go back to the top of the page after the notes, or say "Button" without a name. All of these need a solution or a known cause before release.
   - For the secure field in B: no accessibility element out of view while VoiceOver is off (8), which UI tests meet, VoiceOver skipping the field after it behind the keyboard (8), an app's change lost to a character typed at once (1), which a scratch copy avoided by giving UIKit the change at once, and drawing over the edge of the form.
   - For the secure field in B: the app's text must reach UIKit without the `update` block of `UIKitView` (1). The trial shows one way that works.
   - For the secure field in B: the app's state does not know the cursor (1). For a password this matters little, for ordinary text it would have to be solved.
   - For both: Next does not reach the notes (3), because the trial puts Done on the password. An order that ends in a field of several lines needs a test before release.
   - For both: filling a saved password (7) still needs a check on a physical iPhone, with a signed app, its associated domain and a saved password.
   - For both: VoiceOver (8) was tested only in simulators with iOS 27.0 and 27.2, where the test moves it. Swipes with a finger and the sound of the speech need a physical iPhone. On iOS 26 the speech was not tested.
   - Next and Done were tested within one form. A form that mixes A's fields with B's secure field was not tested, and needs a test before release.
4. **Which Kotlin declarations are proposed?**

```kotlin
/** A Compose text field with the platform's text input. The app owns [state]. */
@Composable
public expect fun NativeTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    contentType: NativeTextContentType? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    inputTransformation: InputTransformation? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
)

/** A password field: a secure `UITextField` on iOS and Compose's secure field on Android. */
@Composable
public expect fun NativeSecureTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    contentType: NativeTextContentType = NativeTextContentType.Password,
    imeAction: ImeAction = ImeAction.Done,
)

/** What AutoFill may offer for a field. */
public enum class NativeTextContentType { Name, Username, Password, NewPassword }
```

The trial used each of these parameters, in the sample's own form. It did not try `NewPassword`, a disabled field, or anything on Android.
