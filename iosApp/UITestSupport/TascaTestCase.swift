import XCTest

/// What Tasca's UI tests share: the app, SpringBoard, and the steps that follow a link, answer an alert, scroll to an
/// element, find a label and save a screenshot. Both test targets, TascaUITests and TascaFullTests, build this file.
class TascaTestCase: XCTestCase {
    let app = XCUIApplication(bundleIdentifier: "app.tasca")
    let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() {
        continueAfterFailure = true
    }

    /// Opens [link] as another app would, and confirms iOS's "Open in Tasca?".
    func follow(_ link: String) {
        XCUIDevice.shared.system.open(URL(string: link)!)
        let open = springboard.buttons["Open"]
        if open.waitForExistence(timeout: 5) { open.tap() }
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "\(link) brings Tasca to the front")
    }

    /// Answers a permission alert with Allow, when one shows within [timeout] seconds, and says whether one did.
    @discardableResult
    func allow(within timeout: TimeInterval = 4) -> Bool {
        let allow = springboard.buttons["Allow"]
        guard allow.waitForExistence(timeout: timeout) else { return false }
        allow.tap()
        return true
    }

    /// Answers a permission alert with Don't Allow, when one shows within [timeout] seconds, and says whether one did.
    @discardableResult
    func refuse(within timeout: TimeInterval = 4) -> Bool {
        let refuse = springboard.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Don'")).firstMatch
        guard refuse.waitForExistence(timeout: timeout) else { return false }
        refuse.tap()
        return true
    }

    /// The Daily reminder switch, scrolled into view in Settings: of the elements named "Daily reminder", the one
    /// furthest right, as the row around the switch may carry the name too.
    func reminderSwitch() -> XCUIElement {
        let named = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Daily reminder'"))
        scroll(to: named.firstMatch)
        XCTAssertTrue(named.firstMatch.exists, "Settings shows Daily reminder")
        return named.allElementsBoundByIndex.max { $0.frame.midX < $1.frame.midX } ?? named.firstMatch
    }

    /// Swipes [target], Tasca unless given, up at most [times] times until [element] is on screen and at least 100
    /// points above its foot, then waits for the list to stop. Compose names a button only once it is on screen, so
    /// further down it can't be found by its label; the list ends above the home indicator's strip, where an element
    /// can be found but is hidden; and a list still gliding takes a tap as "stop" and passes nothing on.
    func scroll(to element: XCUIElement, in target: XCUIApplication? = nil, times: Int = 8) {
        let target = target ?? app
        var swipes = 0
        while !(element.exists && element.isHittable && element.frame.maxY < target.frame.maxY - 100) && swipes < times {
            target.swipeUp()
            swipes += 1
        }
        if swipes > 0 && element.exists { settle(element) }
    }

    /// Waits up to [timeout] seconds for [element] to stop moving.
    func settle(_ element: XCUIElement, timeout: TimeInterval = 5) {
        let deadline = Date().addingTimeInterval(timeout)
        var last = element.frame
        while Date() < deadline {
            Thread.sleep(forTimeInterval: 0.3)
            let now = element.frame
            if now == last { return }
            last = now
        }
    }

    func found(_ label: String) -> Bool {
        app.descendants(matching: .any)[label].waitForExistence(timeout: 10)
    }

    func expect(_ label: String, _ step: String) {
        XCTAssertTrue(found(label), "\(step): \"\(label)\" is on screen")
    }

    /// Taps the element labelled [label], then checks that [content] of the screen it opens shows.
    func open(_ label: String, showing content: String) {
        let element = app.descendants(matching: .any)[label].firstMatch
        XCTAssertTrue(element.waitForExistence(timeout: 5), "\(label) is on screen")
        element.tap()
        expect(content, "\(label) opens its screen")
    }

    /// Saves a screenshot of the whole simulator, SpringBoard included, under [name]: letters, digits and dashes.
    func shot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
