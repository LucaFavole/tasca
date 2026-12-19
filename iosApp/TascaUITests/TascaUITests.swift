import XCTest

/// Follows Tasca's tasca:// links in the simulator, with the app running and after it was closed, refuses
/// notifications, opens each tab, then hides the amounts.
/// Each step saves a screenshot to the result bundle, which the workflow exports. The workflow first writes one
/// expense, transaction 1, on a fresh install; without it the tests that open tasca://txn/1 fail.
final class TascaUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "app.tasca")
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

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

        follow("tasca://txn/1")
        expect("Edit transaction", "tasca://txn/1 with the app open")
        shot("04-warm-txn")

        follow("tasca://breakdown/sectors")
        expect("Value now", "tasca://breakdown/sectors with the app open shows Investments")
        shot("04b-warm-breakdown")

        follow("tasca://networth")
        expectNetWorthPage("tasca://networth with the app open")
        shot("04c-warm-networth")
    }

    func testLinksFromAClosedApp() {
        app.terminate()
        follow("tasca://add")
        expect("New transaction", "tasca://add after the app was closed")
        shot("05-cold-add")

        app.terminate()
        follow("tasca://txn/1")
        expect("Edit transaction", "tasca://txn/1 after the app was closed")
        shot("06-cold-txn")

        app.terminate()
        follow("tasca://breakdown/regions")
        expect("Value now", "tasca://breakdown/regions after the app was closed shows Investments")
        shot("06b-cold-breakdown")

        app.terminate()
        follow("tasca://networth")
        expectNetWorthPage("tasca://networth after the app was closed")
        shot("06c-cold-networth")

        // The simulator has no microphone, so after the permissions the app may fall back to the keypad, as on refusal.
        app.terminate()
        follow("tasca://voice")
        allow()
        allow()
        XCTAssertTrue(found("Listening…") || found("New transaction"), "tasca://voice shows Listening… or falls back to the keypad")
        shot("07-cold-voice")
    }

    func testTabs() {
        app.launch()
        allow()
        let tabs = [("Home", "Search"), ("Accounts", "Transfer"), ("Stats", "Spending"), ("Investments", "Value now")]
        for (index, (tab, content)) in tabs.enumerated() {
            open(tab, showing: content)
            // Stats opens on the page last shown, which the links may have left on Net worth.
            if tab == "Stats" { open("Spending", showing: "This month") }
            shot("1\(index)-tab-\(tab.lowercased())")
        }
        open("Settings", showing: "Default accounts")
        shot("14-settings")
    }

    /// Daily reminder with notifications refused: the switch stays on, Settings says they are off, and Open Settings
    /// opens the Settings app. It needs a simulator where Tasca's notifications were never allowed or refused, as the
    /// workflow's fresh one: only then does turning the reminder on ask.
    func testNotificationsRefused() {
        app.launch()
        refuse()
        open("Settings", showing: "Default accounts")
        let toggle = reminderSwitch()
        let hint = app.descendants(matching: .any)["Notifications are off for Tasca in the iPhone's Settings."]
        // Compose may put the row's supporting text in its label or in its value.
        let on = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS 'Asks every day' OR value CONTAINS 'Asks every day'")).firstMatch
        if on.exists {
            toggle.tap()
            XCTAssertTrue(hint.waitForNonExistence(timeout: 5), "with the reminder off, Settings doesn't say notifications are off")
        }
        toggle.tap()
        XCTAssertTrue(refuse(within: 10), "turning the reminder on asks for notifications")
        // The hint and its button appear under the switch, which can leave the button below the screen.
        let openSettings = app.descendants(matching: .any)["Open Settings"].firstMatch
        scroll(to: openSettings)
        expect("Notifications are off for Tasca in the iPhone's Settings.", "a refusal")
        XCTAssertTrue(on.waitForExistence(timeout: 5), "after a refusal the reminder is still on")
        XCTAssertTrue(openSettings.waitForExistence(timeout: 5), "Settings shows Open Settings under the hint")
        shot("16-reminder-refused")

        openSettings.tap()
        let settings = XCUIApplication(bundleIdentifier: "com.apple.Preferences")
        XCTAssertTrue(settings.wait(for: .runningForeground, timeout: 10), "Open Settings opens the Settings app")
        shot("17-notification-settings")
        app.activate()
    }

    /// The typing widget's link: the sheet opens with the field focused, reads a line and suggests categories. Nothing is
    /// saved, so the widget.json checks keep their one expense.
    func testTypingSheet() {
        app.launch()
        allow()
        follow("tasca://type")
        expect("Amount, category and reason, in any order", "tasca://type opens the typing sheet")
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10), "the keyboard is up, with the field focused")
        app.typeText("3,20 caffè cornetto")
        let summary = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Caffè · cornetto'")).firstMatch
        XCTAssertTrue(summary.waitForExistence(timeout: 10), "the line under the field reads the typed expense")
        XCTAssertTrue(app.buttons["Save"].isEnabled, "Save is enabled once the line can be saved")
        shot("15-typing-sheet")
    }

    /// The note on New transaction, typed with the keyboard up: the top bar stays below the status bar, the note stays
    /// above the keyboard, and Save sits just above it, with only the keypad's own margin between them. Nothing is saved,
    /// so the widget.json checks keep their one expense.
    func testNewTransactionKeyboard() {
        app.launch()
        allow()
        follow("tasca://add")
        expect("New transaction", "tasca://add opens the keypad")
        let back = app.buttons["Back"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 10), "New transaction shows Back")
        let top = back.frame.minY
        let note = app.textViews.firstMatch
        XCTAssertTrue(note.waitForExistence(timeout: 10), "New transaction shows its note field")
        // The note starts below the keypad. Swipes on the app don't move the form, so this drags the form itself, slowly
        // and without a fling, from its right edge, where no tile takes the touch.
        let keypadTop = app.buttons["7"].frame.minY
        let edge = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: app.frame.width - 8, dy: 0))
        var drags = 0
        while note.frame.maxY > keypadTop && drags < 4 {
            edge.withOffset(CGVector(dx: 0, dy: keypadTop - 24))
                .press(forDuration: 0.1, thenDragTo: edge.withOffset(CGVector(dx: 0, dy: 160)), withVelocity: .slow, thenHoldForDuration: 0.3)
            drags += 1
        }
        XCTAssertTrue(note.isHittable, "after \(drags) drags the note field is above the keypad")
        note.tap()
        let keyboard = app.keyboards.firstMatch
        XCTAssertTrue(keyboard.waitForExistence(timeout: 10), "tapping the note brings up the keyboard")
        app.typeText("Caffè")
        // The keyboard has slid in and the screen has made room for it.
        sleep(2)
        let save = app.buttons["Save"].firstMatch
        XCTAssertEqual(back.frame.minY, top, accuracy: 1, "with the keyboard up the top bar stays below the status bar")
        XCTAssertLessThanOrEqual(note.frame.maxY, keyboard.frame.minY, "the note stays above the keyboard")
        let gap = keyboard.frame.minY - save.frame.maxY
        XCTAssertTrue((0...24).contains(gap), "Save sits just above the keyboard, not \(gap) points above it")
        shot("08-add-keyboard")
    }

    /// Runs last, by its name: it leaves Hide amounts on, and the workflow then checks the widget.json the app wrote.
    /// On a simulator where it already ran, the tap turns Hide amounts off and it fails: erase the simulator first.
    func testZHideAmounts() {
        app.launch()
        allow()
        open("Hide amounts", showing: "Amount hidden")
        shot("20-home-amounts-hidden")
        open("Accounts", showing: "Amount hidden")
        shot("21-accounts-amounts-hidden")
        // The app writes widget.json as soon as the setting changes; this leaves it time to finish.
        sleep(4)
    }

    /// Opens [link] as another app would, and confirms iOS's "Open in Tasca?".
    private func follow(_ link: String) {
        XCUIDevice.shared.system.open(URL(string: link)!)
        let open = springboard.buttons["Open"]
        if open.waitForExistence(timeout: 5) { open.tap() }
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "\(link) brings Tasca to the front")
    }

    /// Answers a permission alert with Allow, when one shows.
    private func allow() {
        let allow = springboard.buttons["Allow"]
        if allow.waitForExistence(timeout: 4) { allow.tap() }
    }

    /// Answers a permission alert with Don't Allow, when one shows within [timeout] seconds, and says whether one did.
    @discardableResult
    private func refuse(within timeout: TimeInterval = 4) -> Bool {
        let refuse = springboard.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Don'")).firstMatch
        guard refuse.waitForExistence(timeout: timeout) else { return false }
        refuse.tap()
        return true
    }

    /// The Daily reminder switch, scrolled into view in Settings: of the elements named "Daily reminder", the one
    /// furthest right, as the row around the switch may carry the name too.
    private func reminderSwitch() -> XCUIElement {
        let named = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Daily reminder'"))
        scroll(to: named.firstMatch)
        XCTAssertTrue(named.firstMatch.exists, "Settings shows Daily reminder")
        return named.allElementsBoundByIndex.max { $0.frame.midX < $1.frame.midX } ?? named.firstMatch
    }

    /// Swipes up, at most 8 times, until [element] is on screen and at least 100 points above its foot. Compose names a
    /// button only once it is on screen, so further down it can't be found by its label; and the list ends above the
    /// home indicator's strip, where an element can be found but is hidden.
    private func scroll(to element: XCUIElement) {
        var swipes = 0
        while !(element.exists && element.isHittable && element.frame.maxY < app.frame.maxY - 100) && swipes < 8 {
            app.swipeUp()
            swipes += 1
        }
    }

    private func found(_ label: String) -> Bool {
        app.descendants(matching: .any)[label].waitForExistence(timeout: 10)
    }

    private func expect(_ label: String, _ step: String) {
        XCTAssertTrue(found(label), "\(step): \"\(label)\" is on screen")
    }

    /// Stats shows its Net worth page: the chart's ranges or, before the first day is recorded, what the card says
    /// instead; and not the Spending page.
    private func expectNetWorthPage(_ step: String) {
        let page = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label == '10Y' OR label BEGINSWITH 'Tasca records your net worth'")).firstMatch
        XCTAssertTrue(page.waitForExistence(timeout: 10), "\(step): Stats shows the Net worth page")
        XCTAssertFalse(app.descendants(matching: .any)["This month"].exists, "\(step): Stats doesn't show the Spending page")
    }

    /// Taps the element labelled [label], then checks that [content] of the screen it opens shows.
    private func open(_ label: String, showing content: String) {
        let element = app.descendants(matching: .any)[label].firstMatch
        XCTAssertTrue(element.waitForExistence(timeout: 5), "\(label) is on screen")
        element.tap()
        expect(content, "\(label) opens its screen")
    }

    private func shot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
