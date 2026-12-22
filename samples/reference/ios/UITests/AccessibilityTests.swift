import XCTest

/// Audits the five screens in light and dark, and keeps a capture of each one and of the main states.
final class AccessibilityTests: ReferenceTestCase {
    override func tearDown() {
        XCUIDevice.shared.appearance = .light
        super.tearDown()
    }

    func testEveryScreenPassesTheAuditInLight() throws { try auditEveryScreen(.light, "light") }

    func testEveryScreenPassesTheAuditInDark() throws { try auditEveryScreen(.dark, "dark") }

    private func auditEveryScreen(_ appearance: XCUIDevice.Appearance, _ name: String) throws {
        guard #available(iOS 17.0, *) else { throw XCTSkip("The accessibility audit needs iOS 17") }
        continueAfterFailure = true
        XCUIDevice.shared.appearance = appearance
        launch(serviceDelayMilliseconds: 2_000)
        assertShown(app.buttons["Sign in"])
        try audit("1-sign-in-\(name)")
        signIn("alex@example.com", "wrong")
        assertShown(text(Self.signInError))
        capture("6-sign-in-error-\(name)")
        replaceText(in: field("Password"), with: "garden-42")
        tapRevealed(app.buttons["Sign in"])
        assertShown(row("Water the garden"))
        try audit("2-tasks-\(name)")
        openTask()
        try audit("3-task-detail-\(name)")
        app.buttons["Edit"].tap()
        assertShown(field("Title"))
        try audit("4-edit-task-\(name)")
        replaceText(in: field("Title"), with: "Fail to save")
        tapRevealed(app.buttons["Save"])
        assertShown(app.buttons["Saving"])
        capture("7-running-save-\(name)")
        assertShown(text(Self.saveError))
        capture("8-failed-save-\(name)")
        backButton.tap()
        assertShown(app.alerts["Discard changes?"])
        capture("9-discard-question-\(name)")
        app.alerts.buttons["Discard"].tap()
        assertShown(app.buttons["Edit"])
        app.tabBars.buttons["Account"].tap()
        assertShown(app.buttons["Sign out"])
        try audit("5-account-\(name)")
    }

    @available(iOS 17.0, *)
    private func audit(_ name: String) throws {
        Thread.sleep(forTimeInterval: 0.7)
        capture(name)
        try app.performAccessibilityAudit { issue in
            print("AUDIT \(name): \(issue.compactDescription) | \(issue.detailedDescription) | \(issue.element?.debugDescription.prefix(120) ?? "-")")
            return false
        }
    }
}
