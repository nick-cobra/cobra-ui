import Vision
import XCTest

/// The Segmented controls section of the scrolling Compose Gallery.
final class PackagingSegmentedControlTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    /// Every control in the section, from the top. The labels of "Training sessions" and "Weekend matches" are cut off.
    private let controls: [(labels: [String], selected: String?)] = [
        (labels: ["System", "Light", "Dark"], selected: "System"),
        (labels: ["Day", "Week", "All"], selected: "Week"),
        (labels: ["Upcoming", "Completed"], selected: "Upcoming"),
        (labels: ["Training sessions", "Weekend matches"], selected: "Weekend matches"),
        (labels: ["Yes", "No"], selected: nil),
        (labels: ["Home", "Away"], selected: nil),
    ]

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
    }

    func testATapSelectsAnotherSegmentOnceAndTheSelectedOneReportsNothing() {
        launch()
        assertSelected("System", among: ["System", "Light", "Dark"])
        segment("System").tap()
        assertTaps(0)
        segment("Dark").tap()
        assertTaps(1)
        assertSelected("Dark", among: ["System", "Light", "Dark"])
        segment("Dark").tap()
        assertTaps(1)
        segment("Completed").tap()
        assertTaps(2)
        assertSelected("Completed", among: ["Upcoming", "Completed"])
    }

    func testAQuestionHasNoAnswerUntilATapAndAfterItIsCleared() {
        launch()
        reveal(from: "Yes", to: "No", above: app.buttons["Clear answer"])
        for taps in 1...2 {
            assertSelected(nil, among: ["Yes", "No"])
            keepScreen("no answer, after \(taps - 1) taps")
            segment("No").tap()
            assertTaps(taps)
            assertSelected("No", among: ["Yes", "No"])
            keepScreen("an answer, after \(taps) taps")
            app.buttons["Clear answer"].tap()
            assertTaps(taps)
        }
        assertSelected(nil, among: ["Yes", "No"])
    }

    func testEachAnswerIsFoundByItsTagAlsoAfterTheAnswersChange() {
        launch()
        let change = app.buttons["Other answers"]
        reveal(from: "Yes", to: "No", above: change)
        let answers = [("answer-yes", "Yes"), ("answer-no", "No")]
        let others = [("answer-maybe", "Maybe"), ("answer-yes", "Sure"), ("answer-no", "Sorry")]
        var taps = 0
        for shown in [answers, others, answers] {
            for (tag, label) in shown {
                // The subscript would also find a segment by its label.
                XCTAssertEqual(elements(withTag: tag).count, 1, "\(tag): \(app.debugDescription)")
                let found = app.segmentedControls.buttons[tag]
                XCTAssertEqual(found.identifier, tag)
                XCTAssertEqual(found.label, label)
                found.tap()
                taps += 1
                assertTaps(taps)
                assertSelected(label, among: shown.map(\.1))
            }
            for (tag, _) in others where !shown.contains(where: { $0.0 == tag }) {
                XCTAssertEqual(elements(withTag: tag).count, 0, tag)
            }
            change.tap()
            settle()
        }
    }

    private func elements(withTag tag: String) -> XCUIElementQuery {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier == %@", tag))
    }

    func testADisabledControlWithoutAChoiceSelectsNothing() {
        launch()
        reveal(from: "Yes", to: "Away")
        for label in ["Home", "Away"] {
            segment(label).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
        assertTaps(0)
        assertSelected(nil, among: ["Home", "Away"])
    }

    func testAVerticalDragFromTheControlScrollsAndSelectsNothing() {
        launch()
        let dark = segment("Dark")
        let start = dark.frame
        let from = dark.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        // Down, so there is always content left to scroll towards.
        from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 120)),
                   withVelocity: .default, thenHoldForDuration: 0.3)
        settle()
        XCTAssertGreaterThan(dark.frame.minY, start.minY + 60, "the gallery did not scroll")
        assertTaps(0)
        assertSelected("System", among: ["System", "Light", "Dark"])
        // The control still works after the drag it gave up.
        reveal()
        dark.tap()
        assertTaps(1)
        assertSelected("Dark", among: ["System", "Light", "Dark"])
    }

    func testADisabledControlSelectsNothing() {
        launch()
        for label in ["Day", "All"] {
            segment(label).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
        assertTaps(0)
        assertSelected("Week", among: ["Day", "Week", "All"])
    }

    func testEachSegmentIsOneElementWithItsLabelAndState() {
        launch()
        let labels = controls.flatMap(\.labels)
        for appearance in ["Light", "Dark"] {
            reveal(upwards: appearance == "Dark")
            segment(appearance).tap()
            settle()
            // The whole section is too high for a small iPhone.
            for (name, group) in [("first", controls.prefix(4)), ("last", controls.suffix(2))] {
                reveal(from: group.first!.labels.first!, to: group.last!.labels.last!)
                for control in group {
                    assertSelected(control.labels.contains(appearance) ? appearance : control.selected, among: control.labels)
                }
                keepScreen("the \(name) segmented controls in \(appearance)")
                let tree = XCTAttachment(string: app.debugDescription)
                tree.name = "accessibility tree of the \(name) controls in \(appearance)"
                tree.lifetime = .keepAlways
                add(tree)
                for label in group.flatMap(\.labels) {
                    let elements = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label))
                    XCTAssertEqual(elements.count, 1, "\(label): \(app.debugDescription)")
                    XCTAssertGreaterThanOrEqual(segment(label).frame.height, 44 - 0.01, label)
                    // UIKit reports the selected segment of a disabled control as available.
                    if label != "Week" {
                        XCTAssertEqual(segment(label).isEnabled, !["Day", "All", "Home", "Away"].contains(label), label)
                    }
                }
                let others = app.segmentedControls.buttons.matching(NSPredicate(format: "NOT label IN %@", labels))
                XCTAssertEqual(others.count, 0, app.debugDescription)
            }
        }
    }

    func testTheControlGrowsWithTheTextSize() {
        launch()
        let height = segment("Upcoming").frame.height
        app.terminate()
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL")
        for appearance in ["Light", "Dark"] {
            segment(appearance).tap()
            settle()
            XCTAssertGreaterThan(segment("Upcoming").frame.height, height, "the largest text size did not reach the control")
            keepScreen("segmented controls at the largest text size in \(appearance)")
        }
    }

    func testShortLabelsCanBeReadInFullInANarrowWindow() throws {
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL", narrow: true)
        XCTAssertEqual(app.scrollViews.firstMatch.frame.width, 320, app.debugDescription)
        for appearance in ["Light", "Dark"] {
            segment(appearance).tap()
            settle()
            let screen = XCUIScreen.main.screenshot()
            keep(screen, "segmented controls in 320 points in \(appearance)")
            let shown = try lines(in: screen.image.cgImage!).joined(separator: " ")
            for label in ["Upcoming", "Completed"] {
                XCTAssertTrue(shown.contains(label), "\(label) is not shown in full: \(shown)")
            }
        }
    }

    /// The app cannot be asked anything until the press ends, so the test reads the capture taken during it.
    func testALongPressAtTheLargestTextSizeShowsThePressedLabelAndSelectsNothing() throws {
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL")
        for control in controls {
            reveal(from: control.labels.first!, to: control.labels.last!)
            let before = XCUIScreen.main.screenshot()
            for label in control.labels {
                let during = try screenWhilePressing(segment(label))
                keep(during, "\(label) pressed at the largest text size")
                // Nothing has been touched since the press.
                assertTaps(0)
                assertSelected(control.selected, among: control.labels)
                XCTAssertEqual(try enlargedText(in: during, but: before, over: segment(label)), label)
            }
        }
        reveal(upwards: true)
        segment("Dark").tap()
        assertTaps(1)
        assertSelected("Dark", among: ["System", "Light", "Dark"])
    }

    func testALabelThatIsCutOffIsReportedInFull() throws {
        for (name, textSize) in [("default", "UICTContentSizeCategoryL"), ("largest", "UICTContentSizeCategoryAccessibilityXXXL")] {
            app.terminate()
            launch(textSize: textSize)
            reveal(from: "Training sessions", to: "Weekend matches")
            let screen = XCUIScreen.main.screenshot()
            keep(screen, "cut-off labels at the \(name) text size")
            let shown = try lines(in: screen.image.cgImage!)
            // The ellipsis can be read as one character or as one to three dots, and both labels as one line. No label has a dot.
            let drawn = shown.joined().lowercased().replacingOccurrences(of: " ", with: "").replacingOccurrences(of: "…", with: ".")
            for (label, start) in [("Training sessions", "trainings."), ("Weekend matches", "weekend.")] {
                XCTAssertFalse(shown.contains { $0.contains(label) }, "\(label) is not cut off: \(shown)")
                XCTAssertTrue(drawn.contains(start), "\(label) is not shown with an ellipsis: \(shown)")
                XCTAssertEqual(segment(label).label, label)
                XCTAssertEqual(segment(label).frame.width, 80, accuracy: 1, label)
            }
        }
    }

#if compiler(>=6.4)
    /// Xcode 27 added control of VoiceOver to UI tests.
    func testVoiceOverSpeaksEachSegmentOnceWithItsState() throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        // From the top of the page, so that VoiceOver itself scrolls to the section.
        app.launch()
        XCTAssertTrue(app.staticTexts["Component gallery"].waitForExistence(timeout: 20))
        let voiceOver = XCUIDevice.shared.voiceOverService
        try voiceOver.enable()
        // A failure ends the test without its `defer`, and with VoiceOver on, no later test could scroll.
        addTeardownBlock { try? voiceOver.disable() }
        settle()
        var spoken: [String] = []
        func move(until last: String, _ step: () throws -> String) throws {
            spoken = []
            while spoken.last != last, spoken.count < 120 {
                spoken.append(try step())
                print("VoiceOver spoke: \(spoken.last!)")
                if spoken.last!.contains("Week") { keepScreen("VoiceOver on Week") }
            }
            XCTAssertEqual(spoken.last, last, "VoiceOver did not get there: \(spoken)")
        }
        let forward = { try voiceOver.moveForward().utterance }
        try move(until: "Segmented controls", forward)
        try move(until: "Other answers Button", forward)
        XCTAssertEqual(spoken, [
            "Segment taps: 0",
            "selected System Button 1 of 3", "Light Button 2 of 3", "Dark Button 3 of 3",
            // UIKit does not report the selected segment of a disabled control as dimmed.
            "Disabled choice", "Day dimmed Button 1 of 3", "selected Week Button 2 of 3", "All dimmed Button 3 of 3",
            "Full width", "selected Upcoming Button 1 of 2", "Completed Button 2 of 2",
            "Long labels", "Training sessions Button 1 of 2", "selected Weekend matches Button 2 of 2",
            "Can you come?", "Yes Button 1 of 2", "No Button 2 of 2", "Clear answer Button", "Other answers Button",
        ])
        // With VoiceOver on, two taps activate a button.
        app.buttons["Other answers"].doubleTap()
        settle()
        try move(until: "Can you come?") { try voiceOver.moveBackward().utterance }
        XCTAssertEqual(spoken, ["Clear answer Button", "Sorry Button 3 of 3", "Sure Button 2 of 3", "Maybe Button 1 of 3", "Can you come?"])
        try move(until: "Native buttons", forward)
        XCTAssertEqual(spoken, [
            "Maybe Button 1 of 3", "Sure Button 2 of 3", "Sorry Button 3 of 3", "Clear answer Button", "Other answers Button",
            "Disabled without a choice", "Home dimmed Button 1 of 2", "Away dimmed Button 2 of 2", "Native buttons",
        ])
    }
#endif

    private func launch(textSize: String = "UICTContentSizeCategoryL", narrow: Bool = false) {
        app.launchArguments = ["-UIPreferredContentSizeCategoryName", textSize] + (narrow ? ["--narrow-window"] : [])
        app.launch()
        reveal(besideAt: narrow ? 0.86 : 0.97)
    }

    private func segment(_ label: String) -> XCUIElement {
        app.segmentedControls.buttons[label]
    }

    /// Brings these segments and all between them on to the screen, clear of the clock and the tab bar. Segments that are far
    /// from the screen cannot be found, so the caller says if they are above it.
    private func reveal(from top: String = "System", to bottom: String = "Completed", above lowest: XCUIElement? = nil,
                        upwards: Bool = false, besideAt x: CGFloat = 0.97) {
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        let first = segment(top), last = lowest ?? segment(bottom)
        let shown = app.frame.insetBy(dx: 0, dy: 100)
        // A swipe would run on past the section, so drag beside it and stop.
        for _ in 0..<40 where !(first.exists && last.exists && shown.contains(first.frame) && shown.contains(last.frame)) {
            let above = first.exists && first.frame.minY < shown.minY
            let distance = above ? first.frame.minY - shown.minY - 20
                : last.exists ? last.frame.maxY - shown.maxY + 20 : upwards ? -300 : 300
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: 0.5))
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -min(max(distance, -300), 300))),
                       withVelocity: .fast, thenHoldForDuration: 0.2)
            // A tap while the page still moves would only stop it.
            settle()
        }
        XCTAssertTrue(shown.contains(first.frame) && shown.contains(last.frame), app.debugDescription)
    }

    private func assertSelected(_ selected: String?, among labels: [String]) {
        for label in labels {
            let element = segment(label)
            XCTAssertTrue(element.existsWithin(5), app.debugDescription)
            XCTAssertEqual(element.isSelected, label == selected, "\(label): \(app.debugDescription)")
        }
    }

    private func assertTaps(_ count: Int) {
        let expected = app.staticTexts["Segment taps: \(count)"]
        XCTAssertTrue(expected.existsWithin(5), app.debugDescription)
        settle()
        XCTAssertTrue(expected.exists, "a second event arrived: \(app.debugDescription)")
    }

    /// The screen while a finger is on the element. `press` can start late on a busy Mac, so the end of the press
    /// decides: the finger is down for the four seconds before it is lifted, and `press` returns soon after that.
    private func screenWhilePressing(_ element: XCUIElement) throws -> XCUIScreenshot {
        var screens: [(started: Date, finished: Date, screen: XCUIScreenshot)] = []
        let captures = OperationQueue()
        let capture = BlockOperation()
        capture.addExecutionBlock { [unowned capture] in
            while !capture.isCancelled {
                let started = Date(), screen = XCUIScreen.main.screenshot()
                screens.append((started, Date(), screen))
            }
        }
        captures.addOperation(capture)
        element.press(forDuration: 4)
        let end = Date()
        capture.cancel()
        captures.waitUntilAllOperationsAreFinished()
        let during = screens.last { $0.started > end - 4 && $0.finished < end - 1.5 }
        return try XCTUnwrap(during, "no capture was taken during the press").screen
    }

    /// The text in the part of the screen that has changed. A pressed segment can change too, but the viewer is far higher.
    private func enlargedText(in screen: XCUIScreenshot, but before: XCUIScreenshot, over segment: XCUIElement) throws -> String {
        let image = screen.image.cgImage!
        guard let changed = changedPart(of: image, since: before.image.cgImage!) else { return "" }
        let height = changed.height / screen.image.scale
        print("The changed part is \(height) points high, the segment \(segment.frame.height)")
        guard height > 2 * segment.frame.height else { return "" }
        // Clear of the edge, where a piece of the text behind can remain.
        return try lines(in: image.cropping(to: changed.insetBy(dx: 24, dy: 24))!).joined(separator: " ")
            // UIKit can hyphenate a word that is too wide for its viewer.
            .replacingOccurrences(of: "- ", with: "")
    }

    /// Compares grey values at an eighth of the size, below the clock.
    private func changedPart(of image: CGImage, since before: CGImage) -> CGRect? {
        let scale = 8, width = image.width / scale, height = image.height / scale
        func grey(_ image: CGImage) -> [UInt8] {
            var pixels = [UInt8](repeating: 0, count: width * height)
            pixels.withUnsafeMutableBytes { bytes in
                let context = CGContext(data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                                        space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue)!
                context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            }
            return pixels
        }
        let old = grey(before), new = grey(image)
        // Part of the viewer can be only four or five values darker than the page.
        let points = (width * height / 10..<width * height).filter { abs(Int(old[$0]) - Int(new[$0])) > 1 }
        guard let top = points.first, let bottom = points.last else { return nil }
        let left = points.map { $0 % width }.min()!, right = points.map { $0 % width }.max()!
        return CGRect(x: left * scale, y: top / width * scale, width: (right - left + 1) * scale, height: (bottom / width - top / width + 1) * scale)
    }

    private func lines(in image: CGImage) throws -> [String] {
        let request = VNRecognizeTextRequest()
        request.usesLanguageCorrection = false
        try VNImageRequestHandler(cgImage: image).perform([request])
        let lines = (request.results ?? []).map { $0.topCandidates(1)[0].string }
        print("Text in the capture: \(lines)")
        return lines
    }

    private func keepScreen(_ name: String) {
        keep(XCUIScreen.main.screenshot(), name)
    }

    private func keep(_ screenshot: XCUIScreenshot, _ name: String) {
        let screen = XCTAttachment(screenshot: screenshot)
        screen.name = name
        screen.lifetime = .keepAlways
        add(screen)
    }

    private func settle() {
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: 1)
    }
}

private extension XCUIElement {
    func existsWithin(_ timeout: TimeInterval) -> Bool {
        exists || waitForExistence(timeout: timeout)
    }
}
