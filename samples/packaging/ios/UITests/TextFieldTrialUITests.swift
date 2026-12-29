import UIKit
import XCTest

/// Conditions 1, 3 to 9 and 11 in docs/trials/ios-text-field.md, once for Compose's fields (form A) and once
/// for the embedded UIKit fields (form B). `TextFieldTrialTests` has the conditions that need the app's text.
/// The Simulator must show its software keyboard. Condition 8 also has tests with VoiceOver, which need iOS 27.
final class TextFieldTrialUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
        device.appearance = .light
    }

    override func tearDown() {
        XCUIDevice.shared.appearance = .light
        super.tearDown()
    }

    func testThePageSwitchesBetweenTheForms() {
        open(.a)
        type("Sam", into: "Name")
        app.buttons["Show form B"].tap()
        XCTAssertTrue(app.staticTexts["Form B: embedded UIKit fields"].existsWithin(5), app.debugDescription)
        XCTAssertTrue(waitUntil { self.value(of: "Name") == "Sam" }, app.debugDescription)
        app.buttons["Show form A"].tap()
        XCTAssertTrue(app.staticTexts["Form A: Compose fields"].existsWithin(5), app.debugDescription)
        XCTAssertTrue(waitUntil { self.value(of: "Name") == "Sam" }, app.debugDescription)
    }

    func testARefusedDigitDoesNotStayInFormA() { checkARefusedDigit(.a) }
    func testARefusedDigitDoesNotStayInFormB() { checkARefusedDigit(.b) }

    func testNextAndDoneInFormA() { checkNextAndDone(.a) }
    func testNextAndDoneInFormB() { checkNextAndDone(.b) }

    func testTheFocusedFieldStaysAboveTheKeyboardInFormA() { checkTheFieldStaysAboveTheKeyboard(.a) }
    func testTheFocusedFieldStaysAboveTheKeyboardInFormB() { checkTheFieldStaysAboveTheKeyboard(.b) }

    func testDoubleTapCopyAndPasteInFormA() { checkDoubleTapCopyAndPaste(.a) }
    func testDoubleTapCopyAndPasteInFormB() { checkDoubleTapCopyAndPaste(.b) }

    func testADragFromAFieldScrollsTheFormInFormA() { checkADragScrolls(.a) }
    func testADragFromAFieldScrollsTheFormInFormB() { checkADragScrolls(.b) }

    func testAHeldDragFromAFieldInFormA() { checkAHeldDrag(.a) }
    func testAHeldDragFromAFieldInFormB() { checkAHeldDrag(.b) }

    func testThePasswordIsHiddenInFormA() { checkThePasswordIsHidden(.a) }
    func testThePasswordIsHiddenInFormB() { checkThePasswordIsHidden(.b) }

    func testEachFieldIsOneElementInFormA() { checkEachFieldIsOneElement(.a) }
    func testEachFieldIsOneElementInFormB() { checkEachFieldIsOneElement(.b) }

    func testTheFieldsGrowAtTheLargestTextSizeInFormA() { checkTheLargestTextSize(.a) }
    func testTheFieldsGrowAtTheLargestTextSizeInFormB() { checkTheLargestTextSize(.b) }

    func testTextIsKeptOffScreenInFormA() { checkTextIsKeptOffScreen(.a) }
    func testTextIsKeptOffScreenInFormB() { checkTextIsKeptOffScreen(.b) }

    func testCaptureFormA() { captureLightAndDark(.a) }
    func testCaptureFormB() { captureLightAndDark(.b) }

    /// Condition 1, with the system keyboard. The hosted tests check the cursor.
    private func checkARefusedDigit(_ form: Form) {
        open(form)
        type("Sam7", into: "Name")
        settle()
        XCTAssertEqual(value(of: "Name"), "Sam")
        app.typeText("my")
        XCTAssertTrue(waitUntil { self.value(of: "Name") == "Sammy" }, value(of: "Name"))
    }

    /// Condition 3.
    private func checkNextAndDone(_ form: Form) {
        open(form)
        type("Sam", into: "Name")
        tapKey("Next")
        settle()
        app.typeText("sam@example.com")
        tapKey("Next")
        settle()
        app.typeText("secret")
        XCTAssertEqual(value(of: "Name"), "Sam")
        XCTAssertEqual(value(of: "Email"), "sam@example.com")
        XCTAssertFalse(value(of: "Password").isEmpty)
        tapKey("Done")
        XCTAssertTrue(waitUntil { !self.app.keyboards.firstMatch.exists }, app.debugDescription)
        // The keyboard covered the notes until now.
        XCTAssertEqual(value(of: "Notes"), "")
    }

    /// Condition 4. A row below the fields moves with them, and nothing cuts its frame at the edge of the form.
    private func checkTheFieldStaysAboveTheKeyboard(_ form: Form) {
        let row = app.staticTexts["Example row 1"]
        // The form starts below the status bar, at most 62 points down, and a line of text is about 20 points high.
        let lowestEndOfAHiddenLine: CGFloat = 82
        for label in ["Password", "Notes"] {
            open(form)
            let before = field(label).frame
            let rowBefore = row.frame.minY
            // The end of the first line of text, which has the cursor.
            let line = label == "Notes" ? before.minY + 31 : before.midY + 10
            field(label).tap()
            XCTAssertTrue(app.keyboards.firstMatch.existsWithin(5), "the software keyboard is off")
            settle()
            settle()
            XCTAssertGreaterThan(before.maxY, keyboardTop, "the keyboard would not have covered the field")
            let isAbove = { (edge: CGFloat) in edge + row.frame.minY - rowBefore <= self.keyboardTop + 1 }
            XCTAssertTrue(isAbove(line), "\(label): \(app.debugDescription)")
            // Compose brings only the line with the cursor above the keyboard, and form B the whole field.
            XCTAssertEqual(isAbove(before.maxY), form == .b, "\(label): \(app.debugDescription)")
            if label == "Notes" { keepScreen("\(form) above the keyboard") }

            let focused = row.frame.minY
            scroll(by: -40)
            XCTAssertLessThan(row.frame.minY, focused - 10, "\(label) did not scroll with the form")
            XCTAssertTrue(isAbove(line), "\(label): \(app.debugDescription)")
            // Typing brings a field back that the person scrolled behind the keyboard.
            scroll(by: 160)
            XCTAssertFalse(isAbove(line), "\(label) did not scroll behind the keyboard")
            // `typeText` needs the field in the accessibility tree, and an embedded field is not in it here.
            app.keyboards.keys["e"].tap()
            settle()
            settle()
            XCTAssertTrue(isAbove(line), "\(label): \(app.debugDescription)")
            XCTAssertGreaterThan(line + row.frame.minY - rowBefore, lowestEndOfAHiddenLine, "\(label) is above the form")
            XCTAssertFalse(value(of: label).isEmpty)
        }

        // These notes are taller than the form. The field ends 12 points above the row, and its text 11 above that.
        app.typeText(String(repeating: "\nExample line", count: 24))
        settle()
        settle()
        XCTAssertLessThanOrEqual(row.frame.minY - 23, keyboardTop + 1, app.debugDescription)
        XCTAssertGreaterThan(row.frame.minY - 23, lowestEndOfAHiddenLine, app.debugDescription)
        keepScreen("\(form) long notes")
    }

    /// Condition 5.
    private func checkDoubleTapCopyAndPaste(_ form: Form) {
        // A copy left by an earlier test must not pass for this one.
        UIPasteboard.general.string = "Stale"
        open(form)
        type("Yellow boat", into: "Name")
        doubleTapTheFirstWord(of: "Name")
        XCTAssertTrue(menuItem("Copy").existsWithin(5), app.debugDescription)
        keepScreen("\(form) edit menu")
        menuItem("Copy").tap()

        type("Purple", into: "Notes")
        doubleTapTheFirstWord(of: "Notes")
        XCTAssertTrue(menuItem("Paste").existsWithin(5), app.debugDescription)
        XCTAssertTrue(menuItem("Copy").exists, app.debugDescription)
        menuItem("Paste").tap()
        // Only the word "Yellow" was copied, so the double tap selected one word in each field.
        XCTAssertTrue(waitUntil { self.value(of: "Notes") == "Yellow" }, value(of: "Notes"))
        XCTAssertEqual(value(of: "Name"), "Yellow boat")
    }

    /// Condition 6.
    private func checkADragScrolls(_ form: Form) {
        for label in ["Name", "Notes"] {
            openWithText(in: label, form)
            let dragged = field(label)
            let start = dragged.frame
            // Short enough to keep the field in view: form B has no element for a field out of view.
            let from = dragged.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -100)),
                       withVelocity: .default, thenHoldForDuration: 0.3)
            settle()
            XCTAssertLessThan(dragged.frame.minY, start.minY - 50, "\(label): the form did not scroll")
            XCTAssertFalse(app.keyboards.firstMatch.exists, "\(label): the drag also focused the field")
        }
    }

    /// Condition 6, for a finger that rests before it moves. This states the behaviour seen: neither form scrolls,
    /// and only UIKit's field takes the hold as its own.
    private func checkAHeldDrag(_ form: Form) {
        for label in ["Name", "Notes"] {
            openWithText(in: label, form)
            let dragged = field(label)
            let start = dragged.frame
            let from = dragged.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: label == "Notes" ? 0.2 : 0.5))
            from.press(forDuration: 0.6, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -160)),
                       withVelocity: .default, thenHoldForDuration: 0.3)
            settle()
            XCTAssertEqual(dragged.frame.minY, start.minY, accuracy: 1, "\(label): the form scrolled")
            XCTAssertEqual(app.keyboards.firstMatch.exists, form == .b, "\(label): the keyboard")
            XCTAssertEqual(value(of: label), "sam lee")
        }
    }

    /// Condition 7. The hosted tests check the content types.
    private func checkThePasswordIsHidden(_ form: Form) {
        open(form)
        type("secret", into: "Password")
        // The last character can show for a moment.
        settle()
        settle()
        // Compose draws dots, but its accessibility value is the password itself.
        XCTAssertEqual(value(of: "Password"), form == .a ? "secret" : "••••••")
        XCTAssertEqual(app.debugDescription.contains("secret"), form == .a, app.debugDescription)
        keepScreen("\(form) password")
    }

    /// Condition 8, from the accessibility tree. The VoiceOver tests below have what is spoken.
    private func checkEachFieldIsOneElement(_ form: Form) {
        open(form)
        type("Sam", into: "Name")
        app.buttons["Show an email error"].tap()
        XCTAssertTrue(app.buttons["Clear the email error"].existsWithin(5))
        settle()
        let tree = XCTAttachment(string: app.debugDescription)
        tree.name = "\(form) accessibility tree"
        tree.lifetime = .keepAlways
        add(tree)
        let labels = [
            "Name": "Name", "Email": "Email. Enter an email address", "Password": "Password", "Notes": "Notes",
        ]
        // The keyboard covers the notes now. Compose keeps its own field in the tree, and drops an embedded one.
        XCTAssertEqual(elements("Notes").count, form == .a ? 1 : 0, app.debugDescription)
        for (name, label) in labels {
            reveal(name)
            XCTAssertEqual(elements(name).count, 1, "\(name): \(app.debugDescription)")
            XCTAssertEqual(field(name).label, label)
        }
        XCTAssertEqual(value(of: "Name"), "Sam")
    }

    /// Condition 9.
    private func checkTheLargestTextSize(_ form: Form) {
        open(form)
        let labels = ["Name", "Email", "Password", "Notes"]
        let normal = labels.map { field($0).frame.height }
        open(form, ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        type("Sam", into: "Name")
        tapKey("Next")
        app.typeText("sam@example.com")
        tapKey("Next")
        app.typeText("secret")
        tapKey("Done")
        XCTAssertTrue(waitUntil { !self.app.keyboards.firstMatch.exists })
        settle()
        for (label, height) in zip(labels, normal) {
            reveal(label)
            XCTAssertGreaterThan(field(label).frame.height, max(60, height * 1.3), "\(label) did not grow")
        }
        reveal("Name")
        keepScreen("\(form) at the largest text size")
        XCTAssertEqual(value(of: "Name"), "Sam")
    }

    /// Condition 11.
    private func checkTextIsKeptOffScreen(_ form: Form) {
        open(form)
        type("Example note", into: "Notes")
        type("Sam", into: "Name")
        tapKey("Next")
        for _ in 0..<12 where isOnScreen("Notes") { scroll(by: -250) }
        XCTAssertFalse(isOnScreen("Name"), app.debugDescription)
        XCTAssertFalse(isOnScreen("Notes"), app.debugDescription)
        for _ in 0..<12 where !isOnScreen("Name") { scroll(by: 250) }
        settle()
        XCTAssertEqual(value(of: "Name"), "Sam")
        XCTAssertEqual(value(of: "Notes"), "Example note")
    }

    private func captureLightAndDark(_ form: Form) {
        for (name, appearance) in [("light", XCUIDevice.Appearance.light), ("dark", .dark)] {
            XCUIDevice.shared.appearance = appearance
            open(form)
            app.buttons["Show an email error"].tap()
            type("Example note", into: "Notes")
            type("Sam", into: "Name")
            tapKey("Next")
            app.typeText("sam")
            tapKey("Next")
            app.typeText("secret")
            tapKey("Done")
            XCTAssertTrue(waitUntil { !self.app.keyboards.firstMatch.exists })
            settle()
            let brightness = keepScreen("\(form) \(name)")
            // The page's own background fills most of the screen.
            if appearance == .dark {
                XCTAssertLessThan(brightness, 0.35, """
                \(form): the dark capture is not dark. A new simulator can stay light until it restarts: run \
                `xcrun simctl ui <UDID> appearance dark` once, restart it, and test again.
                """)
            } else {
                XCTAssertGreaterThan(brightness, 0.65, "\(form): the light capture is not light")
            }
        }
    }

    private enum Form: String, CustomStringConvertible {
        case a = "Form A", b = "Form B"
        var description: String { rawValue }
    }

    private func open(_ form: Form, _ arguments: [String] = []) {
        app.terminate()
        app.launchArguments = ["--text-field-trial"] + arguments
        app.launch()
        XCTAssertTrue(app.staticTexts["Form A: Compose fields"].existsWithin(10), app.debugDescription)
        if form == .b {
            let button = app.buttons["Show form B"]
            for _ in 0..<6 where !(button.exists && app.frame.contains(button.frame) && button.isHittable) {
                scroll(by: -150)
            }
            button.tap()
            XCTAssertTrue(app.staticTexts["Form B: embedded UIKit fields"].existsWithin(5), app.debugDescription)
        }
        settle()
        reveal("Name")
    }

    /// The two forms can have different element types, so the search accepts every kind of text field.
    private func field(_ label: String) -> XCUIElement {
        let types: [XCUIElement.ElementType] = [.textField, .secureTextField, .textView]
        let predicate = NSPredicate(
            format: "elementType IN %@ AND label BEGINSWITH %@",
            argumentArray: [types.map { NSNumber(value: $0.rawValue) }, label]
        )
        return app.descendants(matching: .any).matching(predicate).firstMatch
    }

    private func elements(_ label: String) -> XCUIElementQuery {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", label))
    }

    private func value(of label: String) -> String { field(label).value as? String ?? "" }

    /// Leaves the field with text in it, on the screen and without the keyboard.
    private func openWithText(in label: String, _ form: Form) {
        open(form)
        type("sam lee", into: label)
        // Done on the password is the way to leave the fields without the keyboard.
        type("a", into: "Password")
        tapKey("Done")
        XCTAssertTrue(waitUntil { !self.app.keyboards.firstMatch.exists }, app.debugDescription)
        reveal(label)
    }

    private func type(_ text: String, into label: String) {
        reveal(label)
        field(label).tap()
        settle()
        app.typeText(text)
    }

    private func tapKey(_ name: String) {
        let predicate = NSPredicate(format: "label ==[c] %@ OR identifier ==[c] %@", name, name)
        let key = app.keyboards.buttons.matching(predicate).firstMatch
        // A key that still moves with the keyboard has no point to tap.
        let isStill = { key.exists && self.app.frame.contains(key.frame) && key.isHittable }
        XCTAssertTrue(waitUntil(isStill), app.debugDescription)
        key.tap()
    }

    private func doubleTapTheFirstWord(of label: String) {
        field(label).coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 24, dy: 22)).doubleTap()
    }

    private func menuItem(_ name: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "elementType IN %@ AND label == %@", argumentArray: [
                [XCUIElement.ElementType.menuItem, .button].map { NSNumber(value: $0.rawValue) }, name,
            ])).firstMatch
    }

    private func isOnScreen(_ label: String) -> Bool {
        let element = field(label)
        // The page has no content in the first 50 points, where the status bar is.
        return element.exists && element.frame.maxY > 50 && element.frame.minY < app.frame.maxY
    }

    /// The top of the keyboard with its row of suggestions.
    private var keyboardTop: CGFloat {
        let input = app.otherElements["inputView"]
        return min(app.keyboards.firstMatch.frame.minY, input.exists ? input.frame.minY : .infinity)
    }

    private func reveal(_ label: String) {
        for _ in 0..<12 {
            let bottom = app.keyboards.firstMatch.exists ? keyboardTop + 1 : app.frame.maxY - 40
            let element = field(label)
            if element.exists, element.frame.minY > 60, element.frame.maxY < bottom { return }
            scroll(by: element.exists && element.frame.minY <= 60 ? 150 : -150)
        }
        XCTFail("\(label) is not on the screen: \(app.debugDescription)")
    }

    /// Drags in the page's margin, where there is no field. The hold stops the page from moving on.
    private func scroll(by distance: CGFloat) {
        let start = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: 10, dy: app.frame.height * (distance < 0 ? 0.5 : 0.2)))
        start.press(forDuration: 0, thenDragTo: start.withOffset(CGVector(dx: 0, dy: distance)),
                    withVelocity: .default, thenHoldForDuration: 0.3)
        settle()
    }

    /// Keeps a capture of the screen and answers with its average brightness, from 0 for black to 1 for white.
    @discardableResult
    private func keepScreen(_ name: String) -> CGFloat {
        let screenshot = XCUIScreen.main.screenshot()
        let screen = XCTAttachment(screenshot: screenshot)
        screen.name = name
        screen.lifetime = .keepAlways
        add(screen)
        var pixel: UInt8 = 0
        guard let image = screenshot.image.cgImage, let context = CGContext(
            data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 1,
            space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
        ) else {
            XCTFail("could not read the capture")
            return .nan
        }
        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return CGFloat(pixel) / 255
    }

    private func settle() {
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: 1)
    }

    private func waitUntil(_ predicate: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(5)
        while !predicate(), Date() < deadline { RunLoop.current.run(until: Date().addingTimeInterval(0.05)) }
        return predicate()
    }
}

// Xcode 27 added control of VoiceOver to UI tests.
#if compiler(>=6.4)
/// Condition 8 with VoiceOver on, where a double tap activates. Each test states what was spoken, good or bad.
extension TextFieldTrialUITests {
    func testVoiceOverReadsEachFieldInFormA() throws { try checkVoiceOverReadsEachField(.a) }
    func testVoiceOverReadsEachFieldInFormB() throws { try checkVoiceOverReadsEachField(.b) }

    func testVoiceOverSpeaksTypedCharactersInFormA() throws { try checkSpeechWhileTyping(.a) }
    func testVoiceOverSpeaksTypedCharactersInFormB() throws { try checkSpeechWhileTyping(.b) }

    func testVoiceOverReachesFieldsOutOfViewInFormA() throws { try checkVoiceOverReachesFieldsOutOfView(.a) }
    func testVoiceOverReachesFieldsOutOfViewInFormB() throws { try checkVoiceOverReachesFieldsOutOfView(.b) }

    func testVoiceOverBehindTheKeyboardInFormA() throws { try checkVoiceOverBehindTheKeyboard(.a) }
    func testVoiceOverBehindTheKeyboardInFormB() throws { try checkVoiceOverBehindTheKeyboard(.b) }

    private func checkVoiceOverReadsEachField(_ form: Form) throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        open(form)
        app.buttons["Show an email error"].tap()
        type("Example", into: "Notes")
        type("Sam", into: "Name")
        tapKey("Next")
        app.typeText("sam")
        tapKey("Next")
        app.typeText("secret")
        tapKey("Done")
        XCTAssertTrue(waitUntil { !self.app.keyboards.firstMatch.exists })
        settle()
        for label in ["Name", "Email", "Password", "Notes"] { XCTAssertTrue(isOnScreen(label), label) }

        let voiceOver = try startVoiceOver()
        var fields: [String] = []
        for _ in 0..<14 where fields.count < 4 {
            let spoken = try moveForward(voiceOver)
            if fieldName(in: spoken) != nil { fields.append(spoken) }
        }
        keepScreen("\(form) VoiceOver on the notes")
        let expected = [
            "Name Sam Text field",
            "Email. Enter an email address sam Text field",
            // Form A says the password itself, and does not say that the field is secure.
            form == .a ? "Password secret Text field" : "Password •••••• Secure text field",
            "Notes Example Text field",
        ]
        XCTAssertEqual(fields.count, expected.count, "\(fields)")
        for (spoken, start) in zip(fields, expected) { XCTAssertTrue(spoken.hasPrefix(start), "\(fields)") }
    }

    /// Types with the software keyboard: a touch says the key, and a double tap types it.
    private func checkSpeechWhileTyping(_ form: Form) throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        for (label, value) in [("Name", "red"), ("Password", form == .a ? "red" : "•••")] {
            open(form)
            let voiceOver = try startVoiceOver()
            field(label).doubleTap()
            XCTAssertTrue(app.keyboards.firstMatch.existsWithin(10), app.debugDescription)
            settle()
            for (character, key) in [("r", "r Romeo"), ("e", "e Echo"), ("d", "d Delta")] {
                app.keyboards.keys[character].tap()
                let touched = speech(from: voiceOver, for: 2)
                XCTAssertTrue(touched.contains(key), "\(label): \(touched)")
                app.keyboards.keys[character].doubleTap()
                let typed = speech(from: voiceOver, for: 3)
                // For the password this looks only for the single letter. In the recorded runs only the touched key
                // was spoken there, but longer speech, or a letter that this did not hear, would also pass.
                XCTAssertEqual(typed.contains(character), label == "Name", "\(label): \(typed)")
            }
            XCTAssertTrue(waitUntil { self.value(of: label) == value }, self.value(of: label))
            // A single tap, which the next round starts with, only moves VoiceOver while it is on.
            try voiceOver.disable()
        }
    }

    /// At the largest text size every field starts below the screen.
    private func checkVoiceOverReachesFieldsOutOfView(_ form: Form) throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        open(form, ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        for _ in 0..<4 { scroll(by: 250) }
        let labels = ["Name", "Email", "Password", "Notes"]
        for label in labels { XCTAssertFalse(isOnScreen(label), "\(label) is already on the screen") }

        let voiceOver = try startVoiceOver()
        var reached: [String] = []
        for _ in 0..<12 where reached.last != "Notes" {
            guard let label = fieldName(in: try moveForward(voiceOver)) else { continue }
            reached.append(label)
            let frame = field(label).frame
            XCTAssertTrue(frame.minY > 50 && frame.maxY <= app.frame.maxY, "\(label) did not scroll into view: \(frame)")
        }
        // Form B shows all of the notes, 212 points. In form A the edge of the form still cuts their lower part.
        XCTAssertEqual(field("Notes").frame.height > 200, form == .b, "\(field("Notes").frame)")
        keepScreen("\(form) VoiceOver at the largest text size")
        XCTAssertEqual(reached, labels)
    }

    /// The keyboard covers the notes. VoiceOver reaches them only in form B, and only when it comes from a field
    /// above the password, because the form then scrolls at the password. Otherwise it goes on to a later row. From
    /// the password itself it sometimes goes into the keyboard instead, to its "Passwords" button or its first key.
    private func checkVoiceOverBehindTheKeyboard(_ form: Form) throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        for (label, expected) in [("Name", ["Email", "Password"]), ("Password", [])] {
            open(form)
            let voiceOver = try startVoiceOver()
            field(label).doubleTap()
            XCTAssertTrue(app.keyboards.firstMatch.existsWithin(10), app.debugDescription)
            settle()
            settle()
            let isEditing = { (try? voiceOver.currentSpeech().utterance)?.contains("Is editing") == true }
            XCTAssertTrue(waitUntil(isEditing), "VoiceOver is not on the \(label) field")
            XCTAssertGreaterThan(field("Notes").frame.maxY, keyboardTop, "the keyboard does not cover the notes")
            for next in expected { XCTAssertEqual(fieldName(in: try moveForward(voiceOver)), next) }
            let spoken = try moveForward(voiceOver)
            keepScreen("\(form) VoiceOver after the password, from \(label)")
            XCTAssertTrue(app.keyboards.firstMatch.exists)
            if form == .b, label == "Name" {
                XCTAssertEqual(fieldName(in: spoken), "Notes", spoken)
                XCTAssertLessThanOrEqual(field("Notes").frame.maxY, keyboardTop + 1)
            } else if label == "Password", let key = ["Passwords Button": "q ", "q Qwuh-bec": "w "][spoken] {
                // In the keyboard. The next move must go to the next key, not to the notes.
                let next = try moveForward(voiceOver)
                XCTAssertTrue(next.hasPrefix(key), "after \(spoken): \(next)")
            } else {
                XCTAssertTrue(spoken.hasPrefix("Example row"), "\(label): \(spoken)")
            }
            try voiceOver.disable()
        }
    }

    /// Turns VoiceOver on and waits until it speaks. It can stay silent for a while in a new simulator.
    @available(iOS 27.0, *)
    private func startVoiceOver() throws -> XCUIVoiceOverService {
        let voiceOver = XCUIDevice.shared.voiceOverService
        // Also runs after a failed assertion.
        addTeardownBlock { try? XCUIDevice.shared.voiceOverService.disable() }
        try voiceOver.enable()
        let deadline = Date(timeIntervalSinceNow: 30)
        var spoken = ""
        while spoken.isEmpty, Date() < deadline { spoken = (try? voiceOver.currentSpeech().utterance) ?? "" }
        print("VoiceOver started: \(spoken)")
        XCTAssertFalse(spoken.isEmpty, "VoiceOver said nothing")
        settle()
        return voiceOver
    }

    /// Waits after the move, as a person who listens does. When a test read the page straight after each move,
    /// form B sometimes skipped the password or went back to the top of the page.
    @available(iOS 27.0, *)
    private func moveForward(_ voiceOver: XCUIVoiceOverService) throws -> String {
        let spoken = try voiceOver.moveForward().utterance
        print("VoiceOver moved: \(spoken)")
        Thread.sleep(forTimeInterval: 3)
        return spoken
    }

    /// Everything spoken in this time, without repeats.
    @available(iOS 27.0, *)
    private func speech(from voiceOver: XCUIVoiceOverService, for seconds: TimeInterval) -> [String] {
        let deadline = Date(timeIntervalSinceNow: seconds)
        var all: [String] = []
        while Date() < deadline {
            if let spoken = try? voiceOver.currentSpeech().utterance, spoken != all.last { all.append(spoken) }
        }
        print("VoiceOver spoke: \(all)")
        return all
    }

    private func fieldName(in spoken: String) -> String? {
        guard spoken.lowercased().contains("text field") else { return nil }
        return ["Name", "Email", "Password", "Notes"].first { spoken.hasPrefix($0) }
    }
}
#endif

private extension XCUIElement {
    func existsWithin(_ timeout: TimeInterval) -> Bool {
        exists || waitForExistence(timeout: timeout)
    }
}
