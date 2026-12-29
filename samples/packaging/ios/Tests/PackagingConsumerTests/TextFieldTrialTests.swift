import PackagingSample
import UIKit
import XCTest

/// Conditions 1, 2, 7 and 10 in docs/trials/ios-text-field.md, which need the app's text or the native input.
/// `TextFieldTrialUITests` has the others.
@MainActor
final class TextFieldTrialTests: XCTestCase {
    func testAChangeFromKotlinKeepsTheCursorInFormA() async throws { try await assertAChangeKeepsTheCursor(.a) }
    func testAChangeFromKotlinKeepsTheCursorInFormB() async throws { try await assertAChangeKeepsTheCursor(.b) }

    func testACharacterTypedRightAfterAChangeFromKotlinInFormA() async throws { try await assertAChangeThenTyping(.a) }
    func testACharacterTypedRightAfterAChangeFromKotlinInFormB() async throws { try await assertAChangeThenTyping(.b) }

    func testAChangeFromKotlinDuringAnUnfinishedWordInFormA() async throws { try await assertAChangeDuringAWord(.a) }
    func testAChangeFromKotlinDuringAnUnfinishedWordInFormB() async throws { try await assertAChangeDuringAWord(.b) }

    func testARefusedChangeIsUndoneInFormA() async throws { try await assertARefusedChangeIsUndone(.a) }
    func testARefusedChangeIsUndoneInFormB() async throws { try await assertARefusedChangeIsUndone(.b) }

    func testAnUnfinishedWordIsKeptInFormA() async throws { try await assertAnUnfinishedWordIsKept(.a) }
    func testAnUnfinishedWordIsKeptInFormB() async throws { try await assertAnUnfinishedWordIsKept(.b) }

    func testTheFieldsTellAutoFillWhatTheyHoldInFormA() async throws { try await assertAutoFillTraits(.a) }
    func testTheFieldsTellAutoFillWhatTheyHoldInFormB() async throws { try await assertAutoFillTraits(.b) }

    func testAParentCanAskForTheSizesInFormA() async throws { try await assertIntrinsicSizes(.a) }
    func testAParentCanAskForTheSizesInFormB() async throws { try await assertIntrinsicSizes(.b) }

    /// A capture leaves the text of a secure UIKit field out, so this draws the field's own layer.
    func testThePasswordIsDrawnAsDotsInFormB() async throws {
        let empty = try await pictureOfThePassword("")
        let first = try await pictureOfThePassword("secret")
        XCTAssertNotEqual(first, empty, "the field draws something")
        // These letters have other shapes and widths, so only dots draw the same picture.
        let second = try await pictureOfThePassword("wwwiii")
        XCTAssertEqual(first, second)
    }

    private func pictureOfThePassword(_ password: String) async throws -> Data {
        let page = try await mount(.b)
        let input = try await focus("Password", in: page)
        input.insertText(password)
        try await eventually { page.demo.text(label: "Password") == password }
        // Without the keyboard there is no cursor, and the last character no longer shows.
        input.resignFirstResponder()
        try await settle()
        let picture = UIGraphicsImageRenderer(bounds: input.bounds).image { input.layer.render(in: $0.cgContext) }
        let attachment = XCTAttachment(image: picture)
        attachment.name = "Form B password layer, \(password.count) characters"
        attachment.lifetime = .keepAlways
        add(attachment)
        page.unmount()
        return try XCTUnwrap(picture.pngData())
    }

    private func assertAChangeKeepsTheCursor(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let input = try await focus("Name", in: page)
        input.insertText("sam lee")
        try await eventually { page.demo.text(label: "Name") == "sam lee" }
        input.placeCursor(at: 3)
        try await eventually { input.cursor == 3 }

        page.demo.capitaliseName()
        try await eventually { input.wholeText == "Sam Lee" }
        try await settle()
        XCTAssertEqual(page.demo.text(label: "Name"), "Sam Lee")
        XCTAssertEqual(input.cursor, 3)
        // Form B does not tell the app where the cursor is, so the app's state still has the start.
        XCTAssertEqual(page.demo.cursor(label: "Name"), form == .a ? 3 : 0)
        XCTAssertTrue(page.input === input, "the field keeps the keyboard")

        input.insertText("m")
        try await eventually { page.demo.text(label: "Name") == "Samm Lee" }
        XCTAssertEqual(input.wholeText, "Samm Lee")
    }

    private func assertAChangeThenTyping(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let input = try await focus("Name", in: page)
        input.insertText("sam lee")
        try await eventually { page.demo.text(label: "Name") == "sam lee" }
        page.demo.capitaliseName()
        input.insertText("s")
        try await settle()
        // Form B gets the app's text in the next Compose update, so the typed character replaces the change.
        let expected = form == .a ? "Sam Lees" : "sam lees"
        XCTAssertEqual(page.demo.text(label: "Name"), expected)
        XCTAssertEqual(input.wholeText, expected)
    }

    private func assertAChangeDuringAWord(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let input = try await focus("Name", in: page)
        input.insertText("sam ")
        try await eventually { page.demo.text(label: "Name") == "sam " }
        input.setMarkedText("にほん", selectedRange: NSRange(location: 3, length: 0))
        try await eventually { page.demo.text(label: "Name") == "sam にほん" }
        page.demo.capitaliseName()
        try await settle()
        XCTAssertEqual(page.demo.text(label: "Name"), "Sam にほん")
        if form == .a {
            // The change ends the word, so the keyboard can no longer convert it.
            XCTAssertNil(input.markedTextRange)
            XCTAssertEqual(input.wholeText, "Sam にほん")
        } else {
            // The word goes on, and the finished text replaces the change.
            XCTAssertNotNil(input.markedTextRange)
            input.setMarkedText("日本", selectedRange: NSRange(location: 2, length: 0))
            input.unmarkText()
            try await settle()
            XCTAssertEqual(page.demo.text(label: "Name"), "sam 日本")
            XCTAssertEqual(input.wholeText, "sam 日本")
        }
    }

    private func assertARefusedChangeIsUndone(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let input = try await focus("Name", in: page)
        input.insertText("Sam")
        try await eventually { page.demo.text(label: "Name") == "Sam" }
        input.placeCursor(at: 1)
        try await eventually { input.cursor == 1 }

        input.insertText("7")
        try await settle()
        XCTAssertEqual(page.demo.text(label: "Name"), "Sam")
        XCTAssertEqual(input.wholeText, "Sam")
        XCTAssertEqual(input.cursor, 1)
        XCTAssertEqual(page.demo.cursor(label: "Name"), form == .a ? 1 : 0)
        // The next accepted character goes where the refused one would have been.
        input.insertText("e")
        try await eventually { page.demo.text(label: "Name") == "Seam" && input.wholeText == "Seam" }
    }

    /// Uses the calls an input method makes. It does not use the system's Japanese keyboard.
    private func assertAnUnfinishedWordIsKept(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let input = try await focus("Name", in: page)
        input.insertText("Sam ")
        try await eventually { page.demo.text(label: "Name") == "Sam " }
        input.setMarkedText("にほん", selectedRange: NSRange(location: 3, length: 0))
        try await eventually { page.demo.text(label: "Name") == "Sam にほん" }

        // The page draws again while the word is unfinished.
        page.demo.emailError = true
        try await settle()
        XCTAssertNotNil(input.markedTextRange, "the word is still unfinished")
        XCTAssertEqual(input.wholeText, "Sam にほん")

        input.setMarkedText("日本", selectedRange: NSRange(location: 2, length: 0))
        input.unmarkText()
        try await eventually { page.demo.text(label: "Name") == "Sam 日本" }
        try await settle()
        XCTAssertNil(input.markedTextRange)
        XCTAssertEqual(input.wholeText, "Sam 日本")
        XCTAssertEqual(page.demo.text(label: "Name"), "Sam 日本")
    }

    private func assertAutoFillTraits(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let email = try await focus("Email", in: page)
        try await eventually { page.input?.contentType == .username }
        XCTAssertEqual(email.keyboardType, .emailAddress)
        XCTAssertNotEqual(email.isSecureTextEntry, true)

        _ = try await focus("Password", in: page)
        try await eventually { page.input?.contentType == .password }
        XCTAssertEqual(page.input?.isSecureTextEntry, true)
    }

    private func assertIntrinsicSizes(_ form: TrialForm) async throws {
        let page = try await mount(form)
        let input = try await focus("Notes", in: page)
        // Long enough to need more than the field's three lines on any phone.
        input.insertText(String(repeating: "Example note. ", count: 20))
        try await eventually { page.demo.text(label: "Notes").count == 280 }
        try await settle()
        for label in ["Name", "Email", "Password", "Notes"] {
            let sizes = page.demo.sizes(label: label).map(\.intValue)
            print("TEXT_FIELD_TRIAL_SIZES \(form) \(label) \(sizes)")
            XCTAssertEqual(sizes.count, 5, label)
            guard sizes.count == 5 else { continue }
            XCTAssertGreaterThanOrEqual(sizes[1], sizes[0], "\(label) widths")
            XCTAssertGreaterThan(sizes[2], 0, "\(label) minimum height")
            XCTAssertGreaterThanOrEqual(sizes[3], sizes[2], "\(label) heights")
            XCTAssertEqual(sizes[4], sizes[2], "\(label) has the height it asked for")
        }
        let heights = ["Name", "Notes"].compactMap { page.demo.sizes(label: $0).last?.intValue }
        XCTAssertGreaterThan(heights.last ?? 0, 3 * (heights.first ?? 0), "the notes grow with their text")
    }

    private func mount(_ form: TrialForm) async throws -> MountedTrial {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let demo = TextFieldTrialDemo()
        demo.embedded = form == .b
        let page = MountedTrial(demo: demo, window: UIWindow(windowScene: try XCTUnwrap(scenes.first)))
        addTeardownBlock { @MainActor in page.unmount() }
        try await eventually { page.field("Name") != nil }
        return page
    }

    private func focus(_ label: String, in page: MountedTrial) async throws -> TrialInput {
        try await eventually { page.field(label) != nil }
        page.focus(label)
        try await eventually { page.input != nil }
        // The keyboard moves from the previous field, if there is one.
        try await settle()
        return try XCTUnwrap(page.input)
    }

    private func settle() async throws { try await Task.sleep(for: .milliseconds(400)) }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = ContinuousClock.now + .seconds(8)
        while !autoreleasepool(invoking: predicate), ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(20))
        }
        XCTAssertTrue(
            autoreleasepool(invoking: predicate), "The form did not reach the expected state", file: file, line: line
        )
    }
}

/// A shows Compose's fields and B shows UIKit's.
private enum TrialForm { case a, b }

/// The view that has the keyboard: a hidden view of Compose's in form A, and the field itself in form B.
private typealias TrialInput = UIView & UITextInput

private extension UITextInput {
    var wholeText: String? {
        textRange(from: beginningOfDocument, to: endOfDocument).flatMap { text(in: $0) }
    }

    var cursor: Int? { selectedTextRange.map { offset(from: beginningOfDocument, to: $0.start) } }

    var contentType: UITextContentType? { textContentType ?? nil }

    func placeCursor(at offset: Int) {
        guard let position = position(from: beginningOfDocument, offset: offset) else { return }
        selectedTextRange = textRange(from: position, to: position)
    }
}

@MainActor
private final class MountedTrial {
    let demo: TextFieldTrialDemo
    private let window: UIWindow
    private let controller: UIViewController

    init(demo: TextFieldTrialDemo, window: UIWindow) {
        self.demo = demo
        self.window = window
        controller = TextFieldTrialKt.createTextFieldTrialController(demo: demo)
        window.rootViewController = controller
        window.makeKeyAndVisible()
    }

    func unmount() {
        window.endEditing(true)
        window.isHidden = true
        window.rootViewController = nil
    }

    var input: TrialInput? { descendants(window).first { $0.isFirstResponder } as? TrialInput }

    func field(_ label: String) -> NSObject? {
        demo.embedded ? nativeField(label) : elements(controller.view).first { $0.accessibilityLabel == label }
    }

    func focus(_ label: String) {
        if demo.embedded {
            nativeField(label)?.becomeFirstResponder()
        } else {
            _ = field(label)?.accessibilityActivate()
        }
    }

    private func nativeField(_ label: String) -> UIView? {
        descendants(window).first { ($0 is UITextField || $0 is UITextView) && $0.accessibilityLabel == label }
    }

    private func descendants(_ view: UIView) -> [UIView] { [view] + view.subviews.flatMap(descendants) }

    private func elements(_ root: NSObject) -> [NSObject] {
        if root.isAccessibilityElement { return [root] }
        if let children = root.accessibilityElements as? [NSObject] { return children.flatMap(elements) }
        return (root as? UIView)?.subviews.flatMap(elements) ?? []
    }
}
