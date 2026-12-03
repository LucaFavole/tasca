import XCTest

/// Follows Tasca's tasca:// links in the simulator, with the app running and after it was closed, then opens each tab.
/// Each step saves a screenshot to the result bundle, which the workflow exports. The workflow passes the id of a
/// transaction it wrote as TEST_RUNNER_TASCA_TXN_ID.
final class TascaUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "app.tasca")
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private let txnId = ProcessInfo.processInfo.environment["TASCA_TXN_ID"] ?? "1"

    override func setUp() {
        continueAfterFailure = true
    }

    func testLinksWhileOpen() {
        app.launch()
        allow()
        shot("01-home")

        follow("tasca://add")
        expect("New transaction", "tasca://add with the app open")
        shot("02-warm-add")

        follow("tasca://open")
        expect("New transaction", "tasca://open keeps the screen it was showing")
        shot("03-warm-open")

        follow("tasca://txn/\(txnId)")
        expect("Edit transaction", "tasca://txn/<id> with the app open")
        shot("04-warm-txn")
    }

    func testLinksFromAClosedApp() {
        app.terminate()
        follow("tasca://add")
        expect("New transaction", "tasca://add after the app was closed")
        shot("05-cold-add")

        app.terminate()
        follow("tasca://txn/\(txnId)")
        expect("Edit transaction", "tasca://txn/<id> after the app was closed")
        shot("06-cold-txn")

        // The simulator has no microphone, so after the permissions the app may fall back to the keypad, as on refusal.
        app.terminate()
        follow("tasca://voice")
        allow()
        allow()
        let listening = app.descendants(matching: .any)["Listening…"].waitForExistence(timeout: 5)
        XCTAssertTrue(listening || found("New transaction"), "tasca://voice shows Listening… or falls back to the keypad")
        shot("07-cold-voice")
    }

    func testTabs() {
        app.launch()
        allow()
        for (index, tab) in ["Home", "Accounts", "Stats", "Investments"].enumerated() {
            tap(tab, orAt: CGVector(dx: 0.125 + 0.25 * Double(index), dy: 0.935))
            shot("1\(index)-tab-\(tab.lowercased())")
        }
        tap("Settings", orAt: CGVector(dx: 0.93, dy: 0.07))
        shot("14-settings")
    }

    /// Opens [link] as another app would, and confirms iOS's "Open in Tasca?".
    private func follow(_ link: String) {
        XCUIDevice.shared.system.open(URL(string: link)!)
        let open = springboard.buttons["Open"]
        if open.waitForExistence(timeout: 5) { open.tap() }
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "\(link) brings Tasca to the front")
        sleep(3)
    }

    /// Answers a permission alert with Allow, when one shows.
    private func allow() {
        let allow = springboard.buttons["Allow"]
        if allow.waitForExistence(timeout: 4) { allow.tap() }
    }

    private func found(_ label: String) -> Bool {
        app.descendants(matching: .any)[label].waitForExistence(timeout: 10)
    }

    private func expect(_ label: String, _ step: String) {
        XCTAssertTrue(found(label), "\(step): \"\(label)\" is on screen")
    }

    /// Taps the element labelled [label]; Compose may not expose it, so the point is the fallback.
    private func tap(_ label: String, orAt point: CGVector) {
        let element = app.descendants(matching: .any)[label].firstMatch
        if element.waitForExistence(timeout: 3), element.isHittable {
            element.tap()
        } else {
            print("\(label) not found by label; tapping at \(point)")
            app.coordinate(withNormalizedOffset: point).tap()
        }
        sleep(2)
    }

    private func shot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
