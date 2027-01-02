import XCTest

/// A wide window shows recipes beside the open one. Run them on an iPad or an open iPhone Duo.
final class ListDetailUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUpWithError() throws {
        continueAfterFailure = false
        app.launchArguments = ["--list-detail", "--changes-width"]
        app.launch()
        try XCTSkipUnless(app.windows.firstMatch.frame.width > 700, "A narrow screen has no room for two columns")
        assertShown(app.staticTexts["Choose a recipe"])
        assertShown(recipe("Apple cake"))
    }

    func testTheRecipeKeepsItsCommentAndPlaceWhenTheWidthChanges() {
        recipe("Apple cake").tap()
        assertShown(steps)
        steps.swipeUp()
        let field = app.descendants(matching: .any)["comment"].firstMatch
        field.tap()
        field.typeText("More")
        let place = placeAtRest(steps)
        XCTAssertFalse(place.hasSuffix("step 1"), place)
        take("wide")
        var comment = "More"
        // Without another tap: the field is still the one that takes the keys.
        func type(_ text: String) {
            app.typeText(text)
            comment += text
            XCTAssertEqual(field.value as? String, comment)
        }
        for _ in 1...2 {
            changeWidth()
            assertShown(back)
            XCTAssertFalse(recipe("Bean soup").isHittable)
            XCTAssertEqual(steps.identifier, place)
            XCTAssertEqual(field.value as? String, comment)
            type(" salt")
            changeWidth()
            assertShown(recipe("Bean soup"))
            XCTAssertEqual(steps.identifier, place)
            XCTAssertEqual(field.value as? String, comment)
            type(" and")
        }
    }

    func testTheListAndAPageAboveTheRecipeStayWhenTheWidthChanges() {
        changeWidth()
        assertShown(recipe("Apple cake"))
        XCTAssertFalse(app.staticTexts["Choose a recipe"].exists)
        changeWidth()
        assertShown(app.staticTexts["Choose a recipe"])
        recipe("Apple cake").tap()
        app.buttons["Earlier versions"].tap()
        assertShown(app.staticTexts["Third version"])
        changeWidth()
        assertShown(app.staticTexts["Third version"])
        take("narrow page above")
        changeWidth()
        assertShown(app.staticTexts["Third version"])
        back.tap()
        assertShown(steps)
        XCTAssertTrue(back.waitForNonExistence(timeout: 5), "a recipe beside the list has nothing to go back to")
        changeWidth()
        back.tap()
        assertShown(recipe("Apple cake"))
        changeWidth()
        assertShown(app.staticTexts["Choose a recipe"])
    }

    func testTheListAndARecipeBelowAnotherPageKeepTheirPlace() {
        app.terminate()
        app.launchArguments.append("--long-list")
        app.launch()
        let list = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'list from '")).firstMatch
        assertShown(list)
        comment()
        steps.swipeUp()
        list.swipeUp()
        let place = placeAtRest(steps)
        let row = placeAtRest(list)
        XCTAssertFalse(place.hasSuffix("step 1"), place)
        XCTAssertNotEqual(row, "list from 1")
        app.buttons["Earlier versions"].tap()
        assertShown(app.staticTexts["Third version"])
        for _ in 1...2 { changeWidth() }
        XCTAssertEqual(list.identifier, row)
        back.tap()
        assertShown(steps)
        XCTAssertEqual(steps.identifier, place)
        XCTAssertEqual(app.descendants(matching: .any)["comment"].firstMatch.value as? String, "More")
        changeWidth()
        back.tap()
        answer("Discard")
        assertShown(list)
        XCTAssertEqual(list.identifier, row)
    }

    func testBackAsksOnceAfterTheWidthChanged() {
        comment()
        for _ in 1...3 { changeWidth() }
        back.tap()
        answer("Keep editing")
        XCTAssertTrue(steps.exists)
        // XCTest's drag does not start a Back swipe on an open iPhone Duo. A finger's does.
        if UIDevice.current.userInterfaceIdiom == .pad {
            swipeBack()
            answer("Keep editing")
            XCTAssertTrue(steps.exists)
        }
        back.tap()
        answer("Discard")
        assertShown(recipe("Apple cake"))
        XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
    }

    func testAGuardedPageAboveTheRecipeAsksOnceAfterTheWidthChanged() {
        app.terminate()
        app.launchArguments.append("--guarded-history")
        app.launch()
        for endsNarrow in [false, true] {
            comment()
            app.buttons["Earlier versions"].tap()
            assertShown(app.staticTexts["Third version"])
            assertShown(app.navigationBars["Recipes"])
            assertShown(listPane)
            XCTAssertFalse(listPane.frame.isEmpty, "the list pane has a non-empty frame before the width changes")
            XCTAssertTrue(app.windows.firstMatch.frame.intersects(listPane.frame), "the list pane is on screen before the width changes")
            assertShown(recipe("Bean soup"))
            XCTAssertTrue(recipe("Bean soup").isHittable, "the list is visible before the width changes")
            for step in 1...(endsNarrow ? 3 : 2) {
                changeWidth()
                let isNarrow = !step.isMultiple(of: 2)
                if isNarrow {
                    XCTAssertTrue(app.navigationBars["Recipes"].waitForNonExistence(timeout: 5), "the Recipes list bar is hidden while narrow")
                    XCTAssertTrue(listPane.waitForNonExistence(timeout: 5), "the list pane is hidden while narrow")
                    XCTAssertFalse(recipe("Bean soup").exists, "the list rows are hidden while narrow")
                } else {
                    assertShown(app.navigationBars["Recipes"])
                    assertShown(listPane)
                    XCTAssertFalse(listPane.frame.isEmpty, "the list pane has a non-empty frame while wide")
                    XCTAssertTrue(app.windows.firstMatch.frame.intersects(listPane.frame), "the list pane is on screen while wide")
                    assertShown(recipe("Bean soup"))
                    XCTAssertTrue(recipe("Bean soup").isHittable, "the list is visible while wide")
                }
                assertShown(app.navigationBars["Earlier versions"])
                assertShown(app.staticTexts["Third version"])
                XCTAssertTrue(app.staticTexts["Third version"].isHittable, "the page above the recipe stays in front")
                XCTAssertFalse(steps.isHittable, "the recipe stays behind the page above it")
                assertShown(back)
            }
            back.tap()
            take(endsNarrow ? "narrow guarded page" : "wide guarded page")
            answer("Keep editing")
            XCTAssertTrue(app.staticTexts["Third version"].isHittable)
            XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
            back.tap()
            answer("Discard")
            // Only that page has closed.
            assertShown(steps)
            XCTAssertFalse(app.staticTexts["Third version"].exists)
            XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
            XCTAssertEqual(app.descendants(matching: .any)["comment"].firstMatch.value as? String, "More")
            if !endsNarrow {
                recipe("Bean soup").tap()
                answer("Discard")
                assertShown(app.navigationBars["Bean soup"])
            }
        }
    }

    func testASwipeBesideTheListDoesNotAsk() {
        comment()
        let start = steps.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 300, dy: 0)))
        XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 2))
        XCTAssertTrue(app.navigationBars["Apple cake"].exists)
    }

    func testAnotherRecipeOpensOnlyAfterTheAnswer() {
        comment()
        recipe("Bean soup").tap()
        take("question")
        answer("Keep editing")
        XCTAssertTrue(recipe("Apple cake").isSelected)
        XCTAssertTrue(app.navigationBars["Apple cake"].exists)
        recipe("Bean soup").tap()
        answer("Discard")
        assertShown(app.navigationBars["Bean soup"])
        XCTAssertTrue(recipe("Bean soup").isSelected)
        XCTAssertFalse(app.navigationBars["Apple cake"].exists)
    }

    private var listPane: XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'list from '")).firstMatch
    }
    private var steps: XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'page '")).firstMatch
    }
    private var back: XCUIElement { app.buttons["BackButton"].firstMatch }

    private func recipe(_ name: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS 'Serves'", name)).firstMatch
    }

    private func comment() {
        recipe("Apple cake").tap()
        let field = app.descendants(matching: .any)["comment"].firstMatch
        assertShown(field)
        field.tap()
        field.typeText("More")
    }

    /// A swipe moves the rows for a while after the finger has left.
    private func placeAtRest(_ rows: XCUIElement) -> String {
        var place = rows.identifier
        for _ in 1...10 {
            Thread.sleep(forTimeInterval: 1.5)
            let next = rows.identifier
            if next == place { break }
            place = next
        }
        return place
    }

    private func changeWidth() {
        app.buttons["Change width"].tap()
        // The columns move without a sign that a test can wait for.
        Thread.sleep(forTimeInterval: 1)
    }

    private func swipeBack() {
        let bar = app.navigationBars.firstMatch.frame
        // On an iPad, a drag from the edge itself changes the size of the window.
        let edge = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: bar.minX + 20, dy: 500))
        edge.press(forDuration: 0.05, thenDragTo: edge.withOffset(CGVector(dx: 300, dy: 0)))
    }

    private func answer(_ button: String) {
        let question = app.alerts["Discard your comment?"]
        assertShown(question)
        question.buttons[button].tap()
        XCTAssertTrue(question.waitForNonExistence(timeout: 5))
    }

    private func assertShown(_ element: XCUIElement, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 15), app.debugDescription, line: line)
    }

    private func take(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
