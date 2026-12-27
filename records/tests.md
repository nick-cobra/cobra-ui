# Tests (#96)

The iOS results are for commit b3f362c0e69b30bf3ee932cc9648ad8e0186d2e5. The Android results are for d6c253918fbb86e6db094b425aa9b2f61c774e31, which differs from it only in DefaultEnvironmentAndroidTest.kt.

**Android**, all host tests of cobra-ui and checkKotlinAbi: 317 tests, 0 failed. DefaultEnvironmentAndroidTest is 3 of them; two of these go through 3 themes and 3 surfaces.

**iOS library**, CallerThemeIosTest, run with the setup of run_ios_tests.py on an iPhone 18 Pro simulator, iOS 27.2: 8 ran, 0 failed. Against earlier library code (numbers: ran, failed):

First commit, cff0dd3, with the 7 tests of that time:
```
FAILED 7 2
iosSimulatorArm64Test.cobra.ui.CallerThemeIosTest.coloursOfAnOuterCobraThemeAreMadeAgainToo[iosSimulatorArm64]: kotlin.AssertionError: kotlin.AssertionError: the sheet is not dimmed. Expected <Color(0.0, 1.0, 0.0, 1.0, sRGB IEC61966-2.1)>, actual <Color(0.8627451, 0.8627451, 0.8627451, 0.8, sRGB IEC61966-2.1)>.
iosSimulatorArm64Test.cobra.ui.CallerThemeIosTest.theContentIsKeptWhenAnAppReplacesTheColoursOfItsCobraTheme[iosSimulatorArm64]: kotlin.AssertionError: kotlin.AssertionError: the content was kept. Expected <kotlin.Any@a7e3f38>, actual <kotlin.Any@a7e5f48> is not same.
```
Second commit, aa2bf70, with all 8 tests:
```
FAILED 8 1
theContentIsKeptWhenAnAppMovesItsPageIntoACobraTheme: the content was kept. Expected <kotlin.Any@ae45798>, actual <kotlin.Any@ae48d08> is not same.
```
CI runs all iOS library tests. The full run on this computer did not start its simulator, because the computer was overloaded.

**iOS sample app:**
```
** TEST SUCCEEDED **
Test Case '-[PackagingConsumerTests.AccentTests testAnAppsOwnAccentStaysBehindAnAlertAndASheet]' passed (5.525 seconds).
Test Case '-[PackagingConsumerTests.AccentTests testTheAccentIsGreyBehindASheetAndHasItsColourAfterwards]' passed (2.271 seconds).
Test Case '-[PackagingConsumerTests.AccentTests testTheAccentIsGreyBehindAnAlertAndHasItsColourAfterwards]' passed (2.081 seconds).
Test Case '-[PackagingUITests.KeyboardFormUITests testALowFieldInAStepSheetIsAboveTheKeyboard]' passed (28.278 seconds).
Test Case '-[PackagingUITests.ThemedSheetUITests testAnOpenSheetFollowsThePagesThemeAndKeepsTypedText]' passed (37.232 seconds).
Test Case '-[PackagingUITests.ThemedSheetUITests testAnOpenStepFollowsThePagesThemeAndKeepsTypedText]' passed (34.173 seconds).
```

## A sheet that stopped drawing, once

An earlier run of the same app tests on b3f362c failed: 5 passed, and testAnOpenSheetFollowsThePagesThemeAndKeepsTypedText failed ("sheet in cobra"). `frames/one-freeze.png` has its pictures over 10.7 seconds. After the first typed letter the content of the sheet drew nothing new. It still took a tap: the page and the keyboard went dark. The computer was also building and testing other things.

The cause is not known. The same steps (type, change to dark, look for 6 seconds), half without an environment and half with one:

| Runs | Without | With | Stopped drawing |
| --- | --- | --- | --- |
| One simulator | 12 | 12 | 0 |
| Two simulators and the Android tests at once | 70 | 70 | 0 |
| A new simulator each time, same tests before it, also busy | 5 | 5 | 0 |

In the last row 2 more runs, one of each kind, ended before a sheet opened, because the simulator could not start the app. The slowest change to dark there was 3.9 seconds, with an environment.
