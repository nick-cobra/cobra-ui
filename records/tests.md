# Tests (#96)

- Android host, DefaultEnvironmentAndroidTest: 3 passed (2 of them go through 3 themes x 3 surfaces: NativeSheet, NativeSheet with holdDetent, NativeStepSheet).
- iOS library, CallerThemeIosTest: 5 passed, run through run_ios_tests.py's setup on a new iPhone 18 Pro simulator, iOS 27.2.
- iOS sample, real sheets in the app:
```
** TEST SUCCEEDED **
Test Case '-[PackagingUITests.ThemedSheetUITests testAnOpenSheetFollowsThePagesThemeAndKeepsTypedText]' passed (34.778 seconds).
Test Case '-[PackagingUITests.ThemedSheetUITests testAnOpenStepFollowsThePagesThemeAndKeepsTypedText]' passed (31.907 seconds).
```
