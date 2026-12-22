import XCTest

final class JourneyTests: ReferenceTestCase {
    func testEachAccountOpensItsOwnTasks() {
        launch()
        signIn("alex@example.com", "garden-42")
        assertShown(row("Water the garden"))
        XCTAssertTrue(row("Book the community hall").exists)
        XCTAssertTrue(row("Return library books").exists)
        XCTAssertFalse(row("Repair the bicycle").exists)
        signOut()
        signIn("sam@example.com", "harbour-17")
        assertShown(row("Repair the bicycle"))
        XCTAssertTrue(row("Plan the harbour walk").exists)
        XCTAssertFalse(row("Water the garden").exists)
    }

    func testAWrongPasswordShowsTheErrorAndKeepsTheEmail() {
        launch()
        signIn("alex@example.com", "wrong")
        assertShown(text(Self.signInError))
        XCTAssertEqual(field("Email").value as? String, "alex@example.com")
        XCTAssertEqual(field("Password").value as? String, "•••••", "A screen reader must not speak the password")
        XCTAssertTrue(app.buttons["Sign in"].isEnabled)
        replaceText(in: field("Password"), with: "garden-42")
        tapRevealed(app.buttons["Sign in"])
        assertShown(row("Water the garden"))
    }

    func testSigningOutFromAnOpenTaskLeavesNoWayBack() {
        launch()
        signIn()
        openTask()
        signOut()
        XCTAssertFalse(backButton.exists)
        swipeBack(to: 0.9)
        XCTAssertTrue(app.buttons["Sign in"].exists)
        XCTAssertFalse(app.buttons["Edit"].exists)
        signIn("sam@example.com", "harbour-17")
        assertShown(row("Repair the bicycle"))
        XCTAssertFalse(app.buttons["Edit"].exists)
        XCTAssertFalse(backButton.exists)
    }

    func testSavingReturnsToTheTaskAndTheListShowsTheNewTitle() {
        launch()
        signIn()
        openEditor()
        replaceText(in: field("Title"), with: "Water the balcony")
        tapRevealed(app.buttons["Save"])
        assertShown(app.navigationBars["Task detail"])
        assertShown(text("Water the balcony"))
        backButton.tap()
        assertShown(row("Water the balcony"))
        XCTAssertTrue(row("Book the community hall").exists)
        XCTAssertFalse(row("Water the garden").exists)
    }

    func testBackFromAChangedFormAsksAndEachAnswerIsKept() {
        launch()
        signIn()
        openEditor()
        replaceText(in: field("Title"), with: "Half-finished title")
        backButton.tap()
        let question = app.alerts["Discard changes?"]
        assertShown(question)
        question.buttons["Keep editing"].tap()
        assertGone(question)
        XCTAssertEqual(field("Title").value as? String, "Half-finished title")
        swipeBack(to: 0.9)
        assertShown(question)
        question.buttons["Discard"].tap()
        assertShown(app.navigationBars["Task detail"])
        assertShown(text("Water the garden"))
        XCTAssertFalse(text("Half-finished title").exists)
    }

    func testBackDuringASaveDoesNothing() {
        launch(serviceDelayMilliseconds: 8_000)
        signIn()
        openEditor()
        replaceText(in: field("Title"), with: "Water the balcony")
        tapRevealed(app.buttons["Save"])
        let saving = app.buttons["Saving"]
        assertShown(saving)
        backButton.tap()
        swipeBack(to: 0.9)
        XCTAssertTrue(saving.exists, "The save must still be running for this check to mean anything")
        XCTAssertFalse(saving.isEnabled)
        XCTAssertFalse(app.alerts.firstMatch.exists)
        XCTAssertFalse(app.tabBars.firstMatch.isHittable)
        XCTAssertEqual(field("Title").value as? String, "Water the balcony")
        assertShown(app.navigationBars["Task detail"])
        assertShown(text("Water the balcony"))
    }

    func testACancelledSwipeBackLeavesAnUnchangedFormOpenAndUsable() {
        launch()
        signIn()
        openEditor()
        // Far enough to move the form, not far enough to leave it.
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.6))
        start.press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.6)),
                    withVelocity: .slow, thenHoldForDuration: 0.5)
        XCTAssertTrue(app.navigationBars["Edit task"].exists)
        XCTAssertFalse(app.alerts.firstMatch.exists)
        replaceText(in: field("Title"), with: "Water the balcony")
        tapRevealed(app.buttons["Save"])
        assertShown(app.navigationBars["Task detail"])
        assertShown(text("Water the balcony"))
        // The same swipe, completed, does leave an unchanged form.
        app.buttons["Edit"].tap()
        assertShown(app.navigationBars["Edit task"])
        swipeBack(to: 0.9)
        assertShown(app.navigationBars["Task detail"])
    }

    func testNotesAndSaveCanBeReachedWithTheKeyboardOpen() {
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryXXXL"]
        launch()
        signIn()
        openEditor()
        field("Title").tap()
        assertShown(app.keyboards.firstMatch)
        reveal(field("Notes"))
        field("Notes").tap()
        field("Notes").typeText("\nSecond line\nThird line\nFourth line\nFifth line\nSixth line")
        XCTAssertTrue(app.keyboards.firstMatch.exists)
        reveal(app.buttons["Save"])
        XCTAssertTrue(app.keyboards.firstMatch.exists, "Save must be reachable while the keyboard is still open")
        capture("keyboard-open-save-reached")
        app.buttons["Save"].tap()
        assertShown(app.navigationBars["Task detail"])
    }

    func testASaveThatFinishesInTheBackgroundIsShownOnReturn() {
        launch(serviceDelayMilliseconds: 2_500)
        signIn()
        openEditor()
        replaceText(in: field("Title"), with: "Water the balcony")
        tapRevealed(app.buttons["Save"])
        assertShown(app.buttons["Saving"])
        XCUIDevice.shared.press(.home)
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 5) || app.state == .runningBackgroundSuspended)
        Thread.sleep(forTimeInterval: 5)
        app.activate()
        assertShown(app.navigationBars["Task detail"])
        assertShown(text("Water the balcony"))
        XCTAssertFalse(app.buttons["Saving"].exists)
    }

    private func swipeBack(to end: CGFloat) {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.6))
            .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: end, dy: 0.6)),
                   withVelocity: .default, thenHoldForDuration: 0.05)
    }
}
