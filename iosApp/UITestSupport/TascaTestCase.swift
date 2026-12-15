import XCTest

/// What Tasca's UI tests share: the app, SpringBoard, and the steps that follow a link, answer an alert, find a label and
/// save a screenshot. Both test targets, TascaUITests and TascaFullTests, build this file.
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

    /// Answers a permission alert with Allow, when one shows.
    func allow() {
        let allow = springboard.buttons["Allow"]
        if allow.waitForExistence(timeout: 4) { allow.tap() }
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
