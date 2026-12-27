# Tests (#96), commit aa2bf70902e58c7ec0c9cb8af24343fee265d8af

Android, all host tests of cobra-ui and checkKotlinAbi: 317 tests, 0 failed. DefaultEnvironmentAndroidTest is 3 of them; two of these go through 3 themes and 3 surfaces.

iOS library, CallerThemeIosTest, run with the setup of run_ios_tests.py on an iPhone 18 Pro simulator, iOS 27.2. "old" is the same tests with the library code of the first commit, cff0dd3 (numbers: ran, failed):
```
ok 7 0
--- old
FAILED 7 2
iosSimulatorArm64Test.cobra.ui.CallerThemeIosTest.coloursOfAnOuterCobraThemeAreMadeAgainToo[iosSimulatorArm64]: kotlin.AssertionError: kotlin.AssertionError: the sheet is not dimmed. Expected <Color(0.0, 1.0, 0.0, 1.0, sRGB IEC61966-2.1)>, actual <Color(0.8627451, 0.8627451, 0.8627451, 0.8, sRGB IEC61966-2.1)>.
iosSimulatorArm64Test.cobra.ui.CallerThemeIosTest.theContentIsKeptWhenAnAppReplacesTheColoursOfItsCobraTheme[iosSimulatorArm64]: kotlin.AssertionError: kotlin.AssertionError: the content was kept. Expected <kotlin.Any@a7e3f38>, actual <kotlin.Any@a7e5f48> is not same.
```
CI runs all iOS library tests; the full run on this computer did not start its simulator, because the computer was overloaded.

iOS sample app:
```
** TEST SUCCEEDED **
Test Case '-[PackagingConsumerTests.AccentTests testAnAppsOwnAccentStaysBehindAnAlertAndASheet]' passed (5.624 seconds).
Test Case '-[PackagingConsumerTests.AccentTests testTheAccentIsGreyBehindASheetAndHasItsColourAfterwards]' passed (2.310 seconds).
Test Case '-[PackagingConsumerTests.AccentTests testTheAccentIsGreyBehindAnAlertAndHasItsColourAfterwards]' passed (2.077 seconds).
Test Case '-[PackagingUITests.KeyboardFormUITests testALowFieldInAStepSheetIsAboveTheKeyboard]' passed (36.434 seconds).
Test Case '-[PackagingUITests.ThemedSheetUITests testAnOpenSheetFollowsThePagesThemeAndKeepsTypedText]' passed (46.461 seconds).
Test Case '-[PackagingUITests.ThemedSheetUITests testAnOpenStepFollowsThePagesThemeAndKeepsTypedText]' passed (178.034 seconds).
```
