# Trial: native text fields in a scrolling Compose form

Issue [#45](https://github.com/nick-cobra/cobra-ui/issues/45). Tested on 22 and 23 December 2026.

**Overall result: A for ordinary text, and B for a password in its own function.** A keeps more of what an app expects from a Compose field. It cannot hold a password yet, because Compose puts the password itself in the accessibility value.

Nothing here is a released API. The trial types live in `samples/packaging`.

## The two forms

| | A: Compose's fields | B: embedded UIKit fields |
| --- | --- | --- |
| Name, email | `BasicTextField` | `UITextField` in `UIKitView` |
| Password | `BasicSecureTextField` | `UITextField` with `secureTextEntry` |
| Notes, three lines or more | `BasicTextField` | `UITextView` that does not scroll by itself |
| Native input | `PlatformImeOptions { usingNativeTextInput(true) }` | UIKit's own |

Both forms use the same `TextFieldState` for each field, the same label, frame and error, and a 17-point font that follows the text size. Autocorrection and automatic capitals are off, so that a test finds the text it typed.

B uses configuration B of [the glass button trial (#38)](https://github.com/nick-cobra/cobra-ui/issues/38):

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

- iPhone 18 Pro simulator with iOS 27.0, for every result and capture below. The final versions of all the trial's tests passed there in one run, with the rest of the sample's iOS tests.
- iPhone 17 Pro simulator with iOS 26.5: the same final versions of all the trial's tests also passed in one run, the dark captures included.
- A new simulator stays light when a test first asks for dark, and the capture tests then fail. Run `xcrun simctl ui booted appearance dark` once and restart the simulator before the tests.
- Xcode 27.3, Compose Multiplatform 1.13.0, Kotlin 2.4.20.
- Tested on 22 and 23 December 2026.

## Results

Where a condition has more than one part, each part has a row. A failed condition keeps its test, which states the behaviour seen and fails if that changes.

| Condition | A | B | Evidence |
| --- | --- | --- | --- |
| 1. A change from Kotlin keeps the cursor, and a refused change is undone | Pass | Pass | Hosted: `testAChangeFromKotlinKeepsTheCursor…`, `testARefusedChangeIsUndone…`. UI, with the system keyboard: `testARefusedDigitDoesNotStay…` |
| 1. A change from Kotlin survives a character typed at once after it | Pass | **Fail:** the typed character brings the old text back | Hosted: `testACharacterTypedRightAfterAChangeFromKotlin…` |
| 2. Typing Japanese with an unfinished word loses nothing | Pass | Pass | Hosted: `testAnUnfinishedWordIsKept…`. Recorded check with the Japanese keyboard |
| 2. A change from Kotlin during an unfinished word | **Fail:** the change stays, but the word ends and can no longer be converted | **Fail:** the word goes on, but the change is lost | Hosted: `testAChangeFromKotlinDuringAnUnfinishedWord…`. Recorded check with the Japanese keyboard |
| 3. Next moves through the fields, and Done closes the keyboard | Pass | Pass | UI: `testNextAndDone…` |
| 4. The line with the cursor stays above the keyboard while the form scrolls, also in notes taller than the form | Pass | Pass, with the trial's own code | UI: `testTheFocusedFieldStaysAboveTheKeyboard…` |
| 4. The whole focused field stays above the keyboard, when it fits | **Fail:** the keyboard covers what is below the cursor's line | Pass, with the trial's own code | The same test |
| 5. Double tap selects a word, and Copy and Paste work | Pass | Pass | UI: `testDoubleTapCopyAndPaste…` |
| 6. A drag that starts on a field scrolls the form | Pass | Pass | UI: `testADragFromAFieldScrollsTheForm…` |
| 7. The password is hidden on screen | Pass | Pass | A: the captures show dots. B: hosted `testThePasswordIsDrawnAsDotsInFormB`, and the Simulator picture below |
| 7. The password is not in the accessibility value | **Fail:** the value is the password | Pass: the value is dots | UI: `testThePasswordIsHidden…` |
| 7. AutoFill's content types are set | Pass | Pass | Hosted: `testTheFieldsTellAutoFillWhatTheyHold…` |
| 7. Filling a saved password | Not testable | Not testable | A simulator run has no saved password and no associated domain for the sample |
| 8. A field in view is one accessibility element with its label, value and error | Pass | Pass | UI: `testEachFieldIsOneElement…`, with the tree attached |
| 8. A field scrolled out of view is still an accessibility element | Pass | **Fail:** it has no element until it scrolls into view | The same test |
| 8. What VoiceOver says | Not testable | Not testable | The tests read the accessibility tree. VoiceOver does not run in the Simulator |
| 9. At the largest text size the field grows and its text is readable | Pass: 44 to 85 points | Pass: 44 to 85 points | UI: `testTheFieldsGrowAtTheLargestTextSize…`, and the captures |
| 10. A parent can ask for `IntrinsicSize` | Pass | Pass, with the trial's own sizes | Hosted: `testAParentCanAskForTheSizes…`. The form's rows also use `height(IntrinsicSize.Min)` |
| 11. Scrolling a field off screen and back keeps its text | Pass | Pass | UI: `testTextIsKeptOffScreen…` |

More about these results:

- **Condition 1, a change that B lost at first:** the first version of B gave the app's text to UIKit in the `update` block of `UIKitView`. That lost an ordinary change, with nothing typed after it, in 13 of 40 runs of `testAChangeFromKotlinKeepsTheCursorInFormB`. The logs show why. Compose composed the form with the new text but did not run the block. It ran the block at its next drawing, and new text in a UIKit field gives Compose nothing to draw. In another 40 runs the field still showed the old text after two seconds in 15, and a forced drawing brought the new text in all 15. B now gives UIKit the text in a `SideEffect`, right after the composition. The same test then passed 60 times out of 60. **A public field must not rely on the `update` block for the app's text.**
- **Condition 1, a character typed at once:** B gives the app's text to UIKit in the next composition. Only a character that arrives before that shows the failure, so the hosted test types it in the same turn. This comes from the way the trial connects the field, not from UIKit: in a scratch copy that passed the change to the field at once, the field kept both the change and the character.
- **Condition 2, recorded check:** the simulator had the Japanese (Romaji) keyboard, and a UI test tapped its keys. Both forms showed にほん, kept it while the page drew an error, and finished it as 日本語. When **Capitalise the name** changed "sam" before the unfinished word, A showed "Sam にほn", and the next keys started a new word. B kept "sam", and choosing 日本語 finished the word. The committed test makes an input method's calls, because a simulator does not have this keyboard at first. The recorded check ran on the first version of B. The hosted tests passed on the final one.
- **Condition 3:** Return starts a new line in the notes, so the order is name, email, password, and Done is on the password.
- **Condition 4:** in a scratch copy whose form did not end at the keyboard, this test failed for both forms.
- **Condition 7:** the value was also the password with `usingNativeTextInput` off, so it does not come from the native input. The accessibility tree also shows this field as an ordinary text view, not as a secure field. The email field has the content type `username`, because AutoFill pairs a saved password with that type.
- **Condition 8:** the Simulator cannot show whether VoiceOver scrolls to an embedded field that has no element yet.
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

1. **Which form should a public `NativeTextField` use, or neither?** A. Both forms pass typing, the keyboard's keys, selection, scrolling, text size and intrinsic sizes. A also gets an app's change without code of our own, keeps it when typing goes on at once, stays in the accessibility tree out of view, is cut at the edge of the form, and needs no code of our own for sizes or the keyboard. Its two failures outside the password are smaller: the keyboard can cover the part of the field below the cursor's line, and an app's change ends an unfinished word.
2. **Can the secure field share it?** No. In A, anything that reads the accessibility tree gets the password. The secure field should be a separate function that uses B's `UITextField`, which keeps it out. If a later Compose version fixes the value, the test for A fails, and the secure field can move to A.
3. **Which conditions remain risks?**
   - For A: a change from Kotlin during an unfinished word (2), and the part of the field below the cursor's line (4).
   - For the secure field in B: no accessibility element out of view (8), an app's change lost to a character typed at once (1), which a scratch copy avoided by giving UIKit the change at once, and drawing over the edge of the form.
   - For the secure field in B: the app's text must reach UIKit without the `update` block of `UIKitView` (1). The trial shows one way that works.
   - For both: filling a saved password (7) and what VoiceOver says (8) need a physical iPhone.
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
