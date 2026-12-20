import XCTest

final class PackagingInteractionTests: XCTestCase {
    func testChangedDateRangeKeepsTheCommittedValueUntilDone() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        let range = app.buttons["Date range: 2026"]
        XCTAssertTrue(range.existsWithin(10), app.debugDescription)
        range.tap()
        XCTAssertTrue(app.staticTexts["Task date: 2026-07-14"].exists)
        app.buttons["Choose date"].tap()
        chooseCalendarDay(4, app: app)
        dragSystemGrabber(app)
        XCTAssertTrue(app.staticTexts["Task date: 2026-07-14"].existsWithin(5))
        app.buttons["Choose date"].tap()
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Task date: 2026-08-03"].existsWithin(5))
    }

    func testGalleryTasksSaveReturnsToTheExactTaskAndRetainedTab() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        app.buttons["Tasks"].tap()
        app.buttons["task-row-task-a"].tap()
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5))
        replaceTitle(title, with: "Independent consumer")
        app.buttons["Save"].tap()
        XCTAssertTrue(app.staticTexts["Independent consumer"].existsWithin(5))
        app.buttons["Back"].tap()
        XCTAssertTrue(app.buttons["task-row-task-a"].existsWithin(5))
        XCTAssertTrue(app.staticTexts["Independent consumer"].existsWithin(5))
        XCTAssertTrue(app.staticTexts["Review example screens"].exists)
        app.buttons["Gallery"].tap()
        XCTAssertTrue(app.staticTexts["Component gallery"].exists)
        app.buttons["Tasks"].tap()
        XCTAssertTrue(app.staticTexts["Independent consumer"].exists)
    }

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
    }

    func testNativeMenuCommitsSortAndConfirmsOnlyTheSecondTaskAcrossBack() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        openMenu(app)
        XCTAssertFalse(app.buttons["Rename workspace"].isEnabled)
        app.buttons["Title"].tap()
        XCTAssertTrue(app.staticTexts["Sort: Title"].existsWithin(5))
        openMenu(app)
        app.buttons["Manual"].tap()
        XCTAssertTrue(app.staticTexts["Sort: Manual"].exists)
        openMenu(app)
        app.buttons["Remove second task"].tap()
        let alert = app.alerts["Remove second task?"]
        XCTAssertTrue(alert.existsWithin(5))
        alert.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["Second task: present"].exists)
        openMenu(app)
        app.buttons["Remove second task"].tap()
        XCTAssertTrue(alert.existsWithin(5))
        alert.buttons["Remove"].tap()
        XCTAssertTrue(app.staticTexts["Second task: removed"].existsWithin(5))
        XCTAssertTrue(app.staticTexts["First task: Sketch onboarding"].exists)
        openMenu(app)
        XCTAssertFalse(app.buttons["Remove second task"].isEnabled)
        app.buttons["Title"].tap()
        openTaskAfterScrolling(app)
        XCTAssertTrue(app.staticTexts["Task detail"].existsWithin(5))
        app.buttons["Back"].tap()
        revealMenu(app)
        XCTAssertTrue(app.staticTexts["Sort: Title"].exists)
        XCTAssertTrue(app.staticTexts["Second task: removed"].exists)
    }

    private func openTaskAfterScrolling(_ app: XCUIApplication) {
        let tab = app.buttons["Tasks"]
        XCTAssertTrue(tab.existsWithin(10), app.debugDescription)
        tab.tap()
        let task = app.buttons["task-row-task-a"]
        XCTAssertTrue(task.existsWithin(5) && task.isHittable, app.debugDescription)
        task.tap()
    }

    private func revealMenu(_ app: XCUIApplication) {
        app.buttons["Gallery"].tap()
        let button = app.buttons["Native menu"]
        for _ in 0..<6 where !button.isHittable { app.scrollViews.firstMatch.swipeUp() }
        XCTAssertTrue(button.existsWithin(5) && button.isHittable, app.debugDescription)
    }

    private func openMenu(_ app: XCUIApplication) {
        revealMenu(app)
        XCTAssertEqual(app.buttons.matching(identifier: "Native menu").count, 1)
        app.buttons["Native menu"].tap()
        XCTAssertTrue(app.buttons["Manual"].existsWithin(5), app.debugDescription)
    }

    func testDateConfirmationUpdatesTheRetainedTaskAndSwipeCancels() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        let openDate = app.buttons["Choose date"]
        XCTAssertTrue(openDate.existsWithin(10), app.debugDescription)
        openDate.tap()
        chooseCalendarDay(21, app: app)
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Task date: 2026-07-21"].existsWithin(5))

        openDate.tap()
        chooseCalendarDay(22, app: app)
        dragSystemGrabber(app)
        XCTAssertTrue(app.staticTexts["Task date: 2026-07-21"].existsWithin(5))
        XCTAssertFalse(app.staticTexts["Task date: 2026-07-22"].exists)
        openDate.tap()
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Task date: 2026-07-21"].existsWithin(5))
        openTaskAfterScrolling(app)
        XCTAssertTrue(app.staticTexts["Task detail"].existsWithin(5))
        app.buttons["Back"].tap()
        app.buttons["Gallery"].tap()
        XCTAssertTrue(app.staticTexts["Task date: 2026-07-21"].existsWithin(5))
    }

    func testTimeConfirmationUpdatesTheRetainedTaskAndSwipeCancels() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        let openTime = app.buttons["Choose time"]
        XCTAssertTrue(openTime.existsWithin(10), app.debugDescription)
        openTime.tap()
        chooseHour(twelveHour: 7, twentyFourHour: 19, app: app)
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Task time: 19:00"].existsWithin(5))

        openTime.tap()
        chooseHour(twelveHour: 8, twentyFourHour: 20, app: app)
        dragSystemGrabber(app)
        XCTAssertTrue(app.staticTexts["Task time: 19:00"].existsWithin(5))
        XCTAssertFalse(app.staticTexts["Task time: 20:00"].exists)
        openTime.tap()
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Task time: 19:00"].existsWithin(5))
        openTaskAfterScrolling(app)
        XCTAssertTrue(app.staticTexts["Task detail"].existsWithin(5))
        app.buttons["Back"].tap()
        app.buttons["Gallery"].tap()
        XCTAssertTrue(app.staticTexts["Task time: 19:00"].existsWithin(5))
    }

    private func chooseCalendarDay(_ day: Int, app: XCUIApplication) {
        let date = app.buttons.matching(NSPredicate(format: "label MATCHES %@", ".*\\b\(day)\\b.*")).firstMatch
        XCTAssertTrue(date.existsWithin(5), app.debugDescription)
        date.tap()
    }

    private func chooseHour(twelveHour: Int, twentyFourHour: Int, app: XCUIApplication) {
        let hour = app.pickerWheels.element(boundBy: 0)
        XCTAssertTrue(hour.existsWithin(5), app.debugDescription)
        let count = app.pickerWheels.count
        XCTAssertTrue((2...3).contains(count), app.debugDescription)
        hour.adjust(toPickerWheelValue: String(count == 3 ? twelveHour : twentyFourHour))
    }

    func testSheetHoldsItsSingleDetentUntilRelease() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        func capture(_ name: String) {
            let frame = XCTAttachment(screenshot: app.screenshot())
            frame.name = name
            frame.lifetime = .keepAlways
            add(frame)
        }

        app.launch()
        let show = app.buttons["Show sheet"]
        XCTAssertTrue(show.existsWithin(10))
        show.tap()
        let hold = app.buttons["Hold height"]
        XCTAssertTrue(hold.existsWithin(5))
        capture("Before hold")
        hold.tap()
        let release = app.buttons["Release height"]
        XCTAssertTrue(release.existsWithin(5))
        dragSystemGrabber(app)
        XCTAssertTrue(release.isHittable)
        XCTAssertTrue(app.buttons["Save example"].isHittable)
        XCTAssertFalse(app.staticTexts["Sheet dismissed"].exists)
        capture("Held after drag")
        release.tap()
        XCTAssertTrue(hold.existsWithin(5))
        capture("Released")
        dragSystemGrabber(app)
        XCTAssertTrue(app.staticTexts["Sheet dismissed"].existsWithin(5))
        XCTAssertTrue(app.staticTexts["Dismissals: 1"].existsWithin(5))
        capture("Dismissed")
    }

    func testSheetTypingLiveThemeGuardAndDismissal() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        XCTAssertTrue(app.buttons["Show sheet"].existsWithin(10))
        app.buttons["Show sheet"].tap()
        XCTAssertTrue(app.staticTexts["Sheet form"].existsWithin(5))
        let draft = app.textViews["Draft"]
        XCTAssertTrue(draft.existsWithin(5), app.debugDescription)
        draft.tap()
        draft.typeText("Retained draft\n")
        app.buttons["Sheet appearance: System"].tap()
        XCTAssertTrue(app.buttons["Sheet appearance: Light"].existsWithin(5))
        app.buttons["Sheet appearance: Light"].tap()
        XCTAssertTrue(app.buttons["Sheet appearance: Dark"].existsWithin(5))
        XCTAssertEqual(draft.value as? String, "Retained draft")
        let guardSwitch = app.switches["Prevent dismissal"]
        guardSwitch.tap()
        dragSystemGrabber(app)
        XCTAssertTrue(app.staticTexts["Sheet form"].exists)
        XCTAssertEqual(draft.value as? String, "Retained draft")
        let guarded = XCTAttachment(screenshot: app.screenshot())
        guarded.name = "Dismissal guard"
        guarded.lifetime = .keepAlways
        add(guarded)
        guardSwitch.tap()
        app.buttons["Save example"].tap()
        XCTAssertTrue(app.staticTexts["Saved"].existsWithin(5))
        dragSystemGrabber(app)
        XCTAssertTrue(app.staticTexts["Sheet dismissed"].existsWithin(5))
        app.buttons["Show sheet"].tap()
        XCTAssertTrue(app.staticTexts["Sheet form"].existsWithin(5))
        app.buttons["Close sheet"].tap()
        XCTAssertTrue(app.buttons["Show sheet"].existsWithin(5))
    }

    private func dragSystemGrabber(_ app: XCUIApplication) {
        let grabber = app.buttons["Sheet Grabber"].firstMatch
        XCTAssertTrue(grabber.exists, app.debugDescription)
        // The large sheet's grabber can overlap the top system gesture edge on Duo.
        // Start within its lower edge so this exercises sheet dismissal on both detents.
        grabber.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
            .press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))
    }

    func testEditorKeyboardKeepsTheFieldReadableAndGuardReachable() {
        continueAfterFailure = false
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        openTaskAfterScrolling(app)
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5))
        title.tap()
        title.typeText(" keyboard")
        XCTAssertTrue(app.keyboards.firstMatch.existsWithin(5))
        let fieldLabel = title.staticTexts["Task title"]
        XCTAssertGreaterThanOrEqual(fieldLabel.frame.height, 12,
                                   "keyboard avoidance must not crush the floating field label")
        let guardControl = app.switches["Prevent exit"]
        for _ in 0..<4 where !guardControl.isHittable { app.scrollViews.firstMatch.swipeUp() }
        XCTAssertTrue(guardControl.existsWithin(5), app.debugDescription)
        XCTAssertTrue(guardControl.isHittable, app.debugDescription)
        guardControl.tap()
        app.navigationBars.buttons["Save"].tap()
        XCTAssertTrue(app.staticTexts["No changes"].existsWithin(5))
        XCTAssertTrue(app.navigationBars["Edit task"].exists,
                      "a guarded Save must retain the exact editor with its keyboard")
        app.terminate()
    }

    func testEditorSaveUpdatesOnlyItsTaskAndReturnsToTheRetainedList() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        openTaskAfterScrolling(app)
        XCTAssertTrue(app.buttons["Edit"].existsWithin(5))
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5), app.debugDescription)
        XCTAssertEqual(nativeReturnButtons(in: app, labelled: "Cancel").count, 1)
        XCTAssertEqual(nativeReturnButtons(in: app, labelled: "Back").count, 0)
        replaceTitle(title, with: "Reviewed onboarding")
        app.navigationBars.buttons["Save"].tap()
        XCTAssertTrue(app.staticTexts["Reviewed onboarding"].existsWithin(5), app.debugDescription)
        nativeReturnButtons(in: app, labelled: "Back").element.tap()
        XCTAssertTrue(app.staticTexts["Reviewed onboarding"].existsWithin(5))
        XCTAssertTrue(app.staticTexts["Review example screens"].exists)
    }

    func testKeyboardReplacementPreservesEntireTitleFromExistingAndEmptyValues() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        openTaskAfterScrolling(app)
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5), app.debugDescription)
        replaceTitle(title, with: "Retained local draft")
        // Re-tapping the focused field opens the text edit menu during Save.
        replaceFocusedTitle(title, with: "")
        replaceFocusedTitle(title, with: "Deferred native draft")
        app.navigationBars.buttons["Save"].tap()
        XCTAssertTrue(app.staticTexts["Deferred native draft"].existsWithin(5), app.debugDescription)
    }

    func testDirtyCancelKeepsTheDraftUntilTheNativeConfirmationExplicitlyDiscardsIt() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        openTaskAfterScrolling(app)
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5))
        replaceTitle(title, with: "Retained local draft")
        nativeReturnButtons(in: app, labelled: "Cancel").element.tap()
        let alert = app.alerts["Save changes?"]
        XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
        XCTAssertEqual(alert.buttons.count, 3)
        alert.buttons["Keep editing"].tap()
        XCTAssertEqual(title.value as? String, "Retained local draft")
        nativeReturnButtons(in: app, labelled: "Cancel").element.tap()
        XCTAssertTrue(alert.existsWithin(5))
        alert.buttons["Discard"].tap()
        XCTAssertTrue(app.staticTexts["Sketch onboarding"].existsWithin(5))
        XCTAssertFalse(app.staticTexts["Retained local draft"].exists)
    }

    func testCancelledNativeEditorSwipeRetainsItsExactEntryAndHasNoCompletionAlert() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launchArguments.append("--observe-back-gesture")
        app.launch()
        openTaskAfterScrolling(app)
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5))
        let draft = title.value as? String
        title.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.6)).tap()
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.45))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.5)
        XCTAssertTrue(app.navigationBars.buttons["Save"].existsWithin(5), app.debugDescription)
        let nativeCancellation = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value == %@", "native-transition-cancelled"),
            object: app.navigationBars["Edit task"]
        )
        XCTAssertEqual(XCTWaiter.wait(for: [nativeCancellation], timeout: 5), .completed,
                       "UIKit must report a cancelled native transition, not an ignored swipe")
        XCTAssertEqual(title.value as? String, draft)
        XCTAssertFalse(app.alerts["Save changes?"].exists)
        // The same real gesture must also complete, otherwise an ignored swipe could pass above.
        let completed = app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: completed, withVelocity: .slow, thenHoldForDuration: 0.1)
        XCTAssertTrue(app.buttons["Edit"].existsWithin(5), app.debugDescription)
        let nativeCompletion = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value == %@", "native-transition-completed"),
            object: app.navigationBars["Task detail"]
        )
        XCTAssertEqual(XCTWaiter.wait(for: [nativeCompletion], timeout: 5), .completed,
                       "UIKit must report the corresponding completed transition")
    }

    func testCancelledDirtyNativeEditorSwipeKeepsItsExactTypedDraft() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launchArguments.append("--observe-back-gesture")
        app.launch()
        openTaskAfterScrolling(app)
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5), app.debugDescription)
        title.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.6)).tap()
        title.typeText("R")
        let exactDraft = "Sketch onboardingR"
        let settled = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value == %@", exactDraft), object: title
        )
        XCTAssertEqual(XCTWaiter.wait(for: [settled], timeout: 5), .completed)
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.45))
        let ignored = app.coordinate(withNormalizedOffset: CGVector(dx: 0.012, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: ignored, withVelocity: .slow, thenHoldForDuration: 0.5)
        let bar = app.navigationBars["Edit task"]
        XCTAssertFalse((bar.value as? String ?? "").hasPrefix("gesture-cancelled:"))
        let cancelled = app.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: cancelled, withVelocity: .slow, thenHoldForDuration: 0.5)
        XCTAssertTrue(app.navigationBars.buttons["Save"].existsWithin(5), app.debugDescription)
        let observedCancellation = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value BEGINSWITH %@", "gesture-cancelled:editor-"),
            object: bar
        )
        XCTAssertEqual(XCTWaiter.wait(for: [observedCancellation], timeout: 5), .completed,
                       "The interrupted gesture must reach and cancel the current editor's deferred exit")
        let firstCancellation = bar.value as? String ?? ""
        XCTAssertTrue(firstCancellation.hasSuffix(":1"), firstCancellation)
        let cancellationPrefix = String(firstCancellation.dropLast())
        XCTAssertEqual(title.value as? String, exactDraft)
        let confirmation = app.alerts["Save changes?"]
        let unexpectedConfirmation = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "exists == true"), object: confirmation
        )
        unexpectedConfirmation.isInverted = true
        XCTAssertEqual(XCTWaiter.wait(for: [unexpectedConfirmation], timeout: 1), .completed)
        let cancelledEvidence = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        cancelledEvidence.name = "Dirty editor after interrupted swipe"
        cancelledEvidence.lifetime = .keepAlways
        add(cancelledEvidence)
        let longerCancelled = app.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: longerCancelled, withVelocity: .slow, thenHoldForDuration: 0.5)
        let secondCancellation = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value == %@", cancellationPrefix + "2"), object: bar
        )
        XCTAssertEqual(XCTWaiter.wait(for: [secondCancellation], timeout: 5), .completed,
                       "The second interrupted gesture must cancel the same editor entry")
        XCTAssertEqual(title.value as? String, exactDraft)
        XCTAssertFalse(confirmation.exists)
        let halfWay = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: halfWay, withVelocity: .slow, thenHoldForDuration: 0.5)
        XCTAssertEqual(title.value as? String, exactDraft)
        XCTAssertFalse(confirmation.exists)
        let shortFlick = app.coordinate(withNormalizedOffset: CGVector(dx: 0.05, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: shortFlick, withVelocity: .fast, thenHoldForDuration: 0)
        XCTAssertEqual(title.value as? String, exactDraft)
        XCTAssertFalse(confirmation.exists)
        let completed = app.coordinate(withNormalizedOffset: CGVector(dx: 0.10, dy: 0.45))
        start.press(forDuration: 0.3, thenDragTo: completed, withVelocity: .fast, thenHoldForDuration: 0)
        XCTAssertTrue(confirmation.existsWithin(5), app.debugDescription)
        let completedEvidence = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        completedEvidence.name = "Dirty editor after completed swipe"
        completedEvidence.lifetime = .keepAlways
        add(completedEvidence)
        confirmation.buttons["Keep editing"].tap()
        XCTAssertEqual(title.value as? String, exactDraft)
    }

    func testCompletedDirtyNativeSwipeReleasesItsExactDeferredConfirmation() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        openTaskAfterScrolling(app)
        app.buttons["Edit"].tap()
        let title = app.textViews["Task title"]
        XCTAssertTrue(title.existsWithin(5))
        replaceTitle(title, with: "Deferred native draft")
        XCTAssertFalse(app.alerts["Save changes?"].exists)
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.45))
            .press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.45)),
                   withVelocity: .slow, thenHoldForDuration: 0.1)
        let confirmation = app.alerts["Save changes?"]
        XCTAssertTrue(confirmation.existsWithin(5), app.debugDescription)
        confirmation.buttons["Keep editing"].tap()
        XCTAssertTrue(app.navigationBars.buttons["Save"].exists)
        XCTAssertEqual(title.value as? String, "Deferred native draft")
    }

    private func nativeReturnButtons(in app: XCUIApplication, labelled title: String) -> XCUIElementQuery {
        // On Duo the system hosts this action in the side rail outside the navigation bar.
        app.buttons.matching(NSPredicate(format: "label == %@", title))
    }

    private func replaceTitle(_ field: XCUIElement, with title: String) {
        field.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.6)).tap()
        replaceFocusedTitle(field, with: title)
    }

    private func replaceFocusedTitle(_ field: XCUIElement, with title: String) {
        let input = TitleInputDriver(
            value: field.value,
            placeholder: field.placeholderValue,
            typeText: { field.typeText($0) },
            matches: { NSPredicate(format: "value == %@", $0).evaluate(with: field) },
            wait: { expected, timeout in
                let settled = XCTNSPredicateExpectation(
                    predicate: NSPredicate(format: "value == %@", expected), object: field
                )
                return XCTWaiter.wait(for: [settled], timeout: timeout) == .completed
            },
            fail: { XCTFail($0) }
        )
        guard input.replace(with: title) else { return }
        XCTAssertEqual(field.value as? String, title)
    }

    func testElementExistenceChecksImmediatelyAndRetainsItsBoundedWait() {
        var waits: [TimeInterval] = []
        func waiter(returning result: Bool) -> (TimeInterval) -> Bool {
            { timeout in
                waits.append(timeout)
                return result
            }
        }
        XCTAssertTrue(observeExistence(true, timeout: 5, wait: waiter(returning: false)))
        XCTAssertEqual(waits, [])
        XCTAssertTrue(observeExistence(false, timeout: 10, wait: waiter(returning: true)))
        XCTAssertEqual(waits, [10])
        XCTAssertFalse(observeExistence(false, timeout: 5, wait: waiter(returning: false)))
        XCTAssertEqual(waits, [10, 5])
    }

    func testTitleInputImmediateAndDelayedSettlement() {
        let immediate = TitleInputTrace()
        XCTAssertTrue(immediate.driver.replace(with: "AB"))
        XCTAssertEqual(immediate.waits.count, 0, "Satisfied predicates must not create a waiter")
        XCTAssertEqual(immediate.typed, [String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3), "A", "B"])
        XCTAssertTrue(immediate.failures.isEmpty)

        let delayed = TitleInputTrace()
        delayed.immediateMatches = ["", "AB"]
        XCTAssertTrue(delayed.driver.replace(with: "AB"))
        XCTAssertEqual(delayed.waits.map(\.expected), ["A"])
        XCTAssertEqual(delayed.waits.map(\.timeout), [5])
        XCTAssertEqual(delayed.events, ["type:delete", "observe:", "type:A", "observe:A", "wait:A", "type:B", "observe:AB"])
        XCTAssertTrue(delayed.failures.isEmpty)
    }

    func testTitleInputTimeoutStopsFurtherTyping() {
        let emptyTimeout = TitleInputTrace()
        emptyTimeout.immediateMatches = []
        emptyTimeout.waitCompletes = false
        XCTAssertFalse(emptyTimeout.driver.replace(with: "AB"))
        XCTAssertEqual(emptyTimeout.typed, [String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3)])
        XCTAssertEqual(emptyTimeout.waits.map(\.expected), [""])
        XCTAssertEqual(emptyTimeout.waits.map(\.timeout), [5])
        XCTAssertEqual(emptyTimeout.failures, ["The existing title must clear before typing"])

        let prefixTimeout = TitleInputTrace()
        prefixTimeout.immediateMatches = [""]
        prefixTimeout.waitCompletes = false
        XCTAssertFalse(prefixTimeout.driver.replace(with: "AB"))
        XCTAssertEqual(prefixTimeout.typed, [String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3), "A"])
        XCTAssertEqual(prefixTimeout.waits.map(\.expected), ["A"])
        XCTAssertEqual(prefixTimeout.waits.map(\.timeout), [5])
        XCTAssertEqual(prefixTimeout.failures, ["Each keystroke must settle before the next"])
    }

    func testTitleInputDeletionPolicy() {
        for text in ["", "old", " ", "Task title", String(repeating: "a", count: 80)] {
            XCTAssertEqual(TitleInputDriver.deletionCount(value: text, placeholder: nil), text.utf8.count)
        }
        let ambiguousValues: [Any?] = [nil, 42, "café", "e\u{301}", "👨‍👩‍👧", "line\nbreak", "\t", "\u{7f}", String(repeating: "a", count: 81)]
        for value in ambiguousValues {
            XCTAssertEqual(TitleInputDriver.deletionCount(value: value, placeholder: nil), 80)
        }
        XCTAssertEqual(TitleInputDriver.deletionCount(value: "Task title", placeholder: "Task title"), 80)
        XCTAssertEqual(TitleInputDriver.deletionCount(value: "", placeholder: ""), 80)
        XCTAssertEqual(TitleInputDriver.deletionCount(value: "old", placeholder: "Task title"), 3)

        let empty = TitleInputTrace()
        empty.value = ""
        XCTAssertTrue(empty.driver.replace(with: ""))
        XCTAssertTrue(empty.typed.isEmpty, "An observed unambiguous empty field needs no Delete event")
        XCTAssertTrue(empty.failures.isEmpty)
    }

    func testComposeCallbacksReachNativeStackAndPresentation() {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launch()
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10))

        openTaskAfterScrolling(app)
        XCTAssertTrue(app.staticTexts["Task detail"].existsWithin(5))
        XCTAssertTrue(app.staticTexts["Sketch onboarding"].exists)
        app.buttons["Back"].tap()
        app.buttons["Gallery"].tap()
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(5))

        app.buttons["Show confirmation"].tap()
        let confirmation = app.alerts["Complete task?"]
        XCTAssertTrue(confirmation.existsWithin(5))
        confirmation.buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["Component gallery"].exists)
        XCTAssertFalse(app.staticTexts["Task completed"].exists)
        app.buttons["Show confirmation"].tap()
        XCTAssertTrue(confirmation.existsWithin(5))
        confirmation.buttons["Complete"].tap()
        XCTAssertTrue(app.staticTexts["Component gallery"].exists)
        XCTAssertTrue(app.staticTexts["Task completed"].existsWithin(5))
    }
}

private extension XCUIElement {
    func existsWithin(_ timeout: TimeInterval) -> Bool {
        observeExistence(exists, timeout: timeout, wait: waitForExistence(timeout:))
    }
}

private func observeExistence(_ exists: Bool, timeout: TimeInterval, wait: (TimeInterval) -> Bool) -> Bool {
    exists || wait(timeout)
}

private struct TitleInputDriver {
    let value: Any?
    let placeholder: String?
    let typeText: (String) -> Void
    let matches: (String) -> Bool
    let wait: (String, TimeInterval) -> Bool
    let fail: (String) -> Void

    static func deletionCount(value: Any?, placeholder: String?) -> Int {
        guard let text = value as? String,
              text != placeholder,
              text.utf8.count <= 80,
              text.unicodeScalars.allSatisfy({ (32...126).contains($0.value) }) else {
            return 80
        }
        return text.utf8.count
    }

    func replace(with title: String) -> Bool {
        let count = Self.deletionCount(value: value, placeholder: placeholder)
        print("Title input: \(count) Delete keys, \(title.count) typed characters")
        if count > 0 {
            typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: count))
        }
        guard settle("", failure: "The existing title must clear before typing") else { return false }
        var prefix = ""
        for character in title {
            prefix.append(character)
            typeText(String(character))
            guard settle(prefix, failure: "Each keystroke must settle before the next") else { return false }
        }
        return true
    }

    private func settle(_ expected: String, failure: String) -> Bool {
        if matches(expected) { return true }
        if wait(expected, 5) { return true }
        fail(failure)
        return false
    }
}

private final class TitleInputTrace {
    var value: Any? = "old"
    var placeholder: String?
    var immediateMatches: Set<String> = ["", "A", "AB"]
    var waitCompletes = true
    var typed: [String] = []
    var waits: [(expected: String, timeout: TimeInterval)] = []
    var failures: [String] = []
    var events: [String] = []

    var driver: TitleInputDriver {
        TitleInputDriver(
            value: value,
            placeholder: placeholder,
            typeText: { text in
                self.typed.append(text)
                self.events.append("type:\(text.first == Character(XCUIKeyboardKey.delete.rawValue) ? "delete" : text)")
            },
            matches: { expected in
                self.events.append("observe:\(expected)")
                return self.immediateMatches.contains(expected)
            },
            wait: { expected, timeout in
                self.events.append("wait:\(expected)")
                self.waits.append((expected, timeout))
                return self.waitCompletes
            },
            fail: { self.failures.append($0) }
        )
    }
}
