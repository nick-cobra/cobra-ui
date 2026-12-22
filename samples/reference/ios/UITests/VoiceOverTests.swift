import XCTest

// Xcode 27 added control of VoiceOver to UI tests.
#if compiler(>=6.4)
/// Goes through the app with VoiceOver on, where a double tap activates.
final class VoiceOverTests: ReferenceTestCase {
    func testTheWholeJourneyAndBothErrorsAreSpoken() throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        launch(serviceDelayMilliseconds: 2_000)
        assertShown(app.buttons["Sign in"])
        let voiceOver = XCUIDevice.shared.voiceOverService
        try voiceOver.enable()
        defer { try? voiceOver.disable() }

        waitForSpeech("Sign in Heading", from: voiceOver)
        try assertSpeaks(["Email", "Text field"], try voiceOver.moveForward())
        try assertSpeaks(["Password", "Text field"], try voiceOver.moveForward())
        try assertSpeaks(["Sign in", "Button"], try voiceOver.moveForward())

        type("alex@example.com", into: "Email")
        type("wrong", into: "Password")
        activate(app.buttons["Sign in"])
        try assertAnnounced(Self.signInError, focusStaysAfter: "Email", with: voiceOver)

        type("garden-42", into: "Password", replacing: 5)
        activate(app.buttons["Sign in"])
        assertShown(row("Water the garden"))
        activate(row("Water the garden"))
        assertShown(app.buttons["Edit"])
        activate(app.buttons["Edit"])

        type("Fail to save", into: "Title", replacing: "Water the garden".count)
        activate(app.buttons["Save"])
        try assertAnnounced(Self.saveError, focusStaysAfter: "Edit task", with: voiceOver)

        type("Water the balcony", into: "Title", replacing: "Fail to save".count)
        activate(app.buttons["Save"])
        assertShown(app.navigationBars["Task detail"])
        assertShown(text("Water the balcony"))
        capture("voiceover-saved")
        activate(app.tabBars.buttons["Account"])
        activate(app.buttons["Sign out"])
        assertShown(app.buttons["Sign in"])
        XCTAssertFalse(app.tabBars.firstMatch.exists)
        capture("voiceover-signed-out")
    }

    /// The error is the last thing spoken although nothing moved VoiceOver to it. One step back then
    /// reaches the element before the edited field, so VoiceOver's focus was still on that field.
    @available(iOS 27.0, *)
    private func assertAnnounced(_ error: String, focusStaysAfter previous: String,
                                 with voiceOver: XCUIVoiceOverService, file: StaticString = #filePath, line: UInt = #line) throws {
        waitForSpeech(error, from: voiceOver, file: file, line: line)
        // Speech is reported a moment before the error is drawn.
        Thread.sleep(forTimeInterval: 0.7)
        capture("voiceover-\(error == Self.saveError ? "failed-save" : "wrong-password")-spoken")
        try assertSpeaks([previous], try voiceOver.moveBackward(), file: file, line: line)
    }

    @available(iOS 27.0, *)
    private func waitForSpeech(_ expected: String, from voiceOver: XCUIVoiceOverService,
                               file: StaticString = #filePath, line: UInt = #line) {
        let deadline = Date(timeIntervalSinceNow: 15)
        var last = ""
        while !last.hasSuffix(expected), Date() < deadline {
            last = (try? voiceOver.currentSpeech().utterance) ?? last
        }
        print("VoiceOver spoke: \(last)")
        XCTAssertTrue(last.hasSuffix(expected), "Last spoken: \(last)", file: file, line: line)
    }

    @available(iOS 27.0, *)
    private func assertSpeaks(_ parts: [String], _ output: XCUIVoiceOverService.Output,
                              file: StaticString = #filePath, line: UInt = #line) throws {
        print("VoiceOver focused: \(output.utterance)")
        for part in parts {
            XCTAssertTrue(output.utterance.contains(part), "\(part) is not in: \(output.utterance)", file: file, line: line)
        }
    }

    private func type(_ text: String, into label: String, replacing count: Int = 0) {
        activate(field(label))
        assertShown(app.keyboards.firstMatch)
        app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: count) + text)
        let spoken = label == "Password" ? String(repeating: "•", count: text.count) : text
        // Typing reaches the field a little later while VoiceOver is on.
        let arrived = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", spoken), object: field(label))
        XCTAssertEqual(XCTWaiter().wait(for: [arrived], timeout: 15), .completed, "\(field(label).value ?? "nothing")")
    }

    private func activate(_ element: XCUIElement) {
        assertShown(element)
        element.doubleTap()
    }
}
#endif
