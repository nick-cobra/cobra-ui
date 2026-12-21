# Changelog

## 0.1.7

- Use the presented view's safe area for iOS sheet content (#18, #19).

## 0.1.6

- Add a `NativeSheet` overload with `holdDetent` to keep the current height and prevent user dismissal during an operation (#14).

## 0.1.5

- Measure `CobraNavigationChrome`'s bar-strip background across the bottom safe area as well as the horizontal edges. The page below the native bar reaches the window's bottom edge, so a caller that mirrors the app screen gradient's radius fraction now receives the same height the page measures; it previously got a height short by the bottom inset, which drew a faint step along the shared edge (nick-cobra/cobra#8280).

## 0.1.4

- Add `NativeStepSheet`: a caller-owned step stack in one native surface, with system Back on iOS, a re-arming root Close, swipe-down confirmation, a dismissal guard, one completion per presentation and a full-screen style (#2).
- Add `NativeDatePickerContent` and `NativeTimePickerContent`, the picker controls without a presentation of their own.

## 0.1.3

- Build Cobra UI, Cobra Navigation and the packaging sample against Compose Multiplatform and Material 3 1.13.0 with Android compile SDK 37.1. The Android and iOS deployment minima are unchanged.

## 0.1.2

- Restore `CobraTabContent` in `Canvas.swift` to `0.1.0` behaviour (ignoring `.container` safe area only, preserving SwiftUI keyboard shrinking for consumers whose Compose screens do not apply `imePadding()`).
- Apply `.ignoresSafeArea(.keyboard)` strictly on the packaging sample tab content in `samples/packaging/ios/App/PackagingScene.swift`, whose `TaskNavigationContent` owns its own `imePadding()`, preventing double keyboard avoidance on compact and iPhone Duo displays (#1).

## 0.1.1 (superseded by 0.1.2)

- Ignore `.keyboard` safe area in `CobraTabContent` so SwiftUI tab hosts do not shrink Compose forms before Compose applies `imePadding()`, preventing double keyboard avoidance on compact and iPhone Duo displays (fixes #1).

## 0.1.0

- Material Compose and UIKit sheets, confirmation alerts, date and time pickers, and menus.
- Kotlin navigation contracts and Navigation 3 adapters for Android and Compose-hosted iOS screens.
- Swift source package for native iOS tabs, toolbars, screen stacks and guarded Back.
- Standalone Kotlin and Swift sample with Gallery controls and a Tasks editor.
