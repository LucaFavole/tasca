import XCTest

/// Section 1 of the checklist, on a Tasca never opened before: the workflow erased the simulator, and these tests run
/// first. The first one answers the question iOS asks only once, so the class can't run twice on one simulator.
final class FirstLaunchTests: TascaTestCase {
    private let tabs = ["Home", "Accounts", "Stats", "Investments"]

    /// 1.2: the first launch asks for notifications, and Allow is the answer. The next launch asks nothing.
    func test1NotificationPromptOnce() {
        app.launch()
        let allowButton = springboard.buttons["Allow"]
        XCTAssertTrue(allowButton.waitForExistence(timeout: 20), "the first launch asks for notifications")
        let alert = springboard.alerts.firstMatch
        note("prompt", alert.exists ? alert.label : "no alert element; Allow is \(allowButton.debugDescription)")
        XCTAssertTrue(!alert.exists || alert.label.contains("Notifications"), "the question is about notifications")
        shot("prompt")
        allowButton.tap()
        expect("Home", "Home after Allow")
        shot("allowed")

        app.terminate()
        app.launch()
        expect("Home", "Home at the next launch")
        XCTAssertFalse(springboard.buttons["Allow"].waitForExistence(timeout: 8), "the next launch asks nothing")
        shot("relaunched")
    }

    /// 1.1: full screen on Home, the four tabs in the pill above the home indicator, the + above the pill, and no bar
    /// of another colour above or below Tasca.
    func test2FullScreen() {
        app.launch()
        allow()
        for tab in tabs { expect(tab, "the tab bar") }
        let add = labelled("Add transaction")
        XCTAssertTrue(add.waitForExistence(timeout: 5), "Home shows the + button")
        let screen = app.frame
        let frames = tabs.map { labelled($0).frame }
        let pillTop = frames.map { $0.minY }.min() ?? 0
        let pillBottom = frames.map { $0.maxY }.max() ?? 0
        note("frames", "screen \(screen)\ntabs \(frames)\n+ \(add.frame)")
        // An iPhone without a home button keeps its bottom 34 points for the home indicator.
        XCTAssertLessThan(pillBottom, screen.maxY - 34, "the tabs end above the home indicator")
        XCTAssertLessThanOrEqual(add.frame.maxY, pillTop, "the + is above the tabs")

        // Behind the status bar and the home indicator, Home's own background: the colour at the left edge, halfway
        // down, where the list leaves a margin.
        let picture = Picture(XCUIScreen.main.screenshot())
        let background = picture.rgb(4, picture.size.height / 2)
        let top = picture.rgb(4, 2)
        let bottom = picture.rgb(4, picture.size.height - 2)
        note("bars", "screen \(picture.size) points at \(picture.scale) pixels each; background \(background), top \(top), bottom \(bottom)")
        XCTAssertLessThanOrEqual(Picture.distance(top, background), 6, "no bar of another colour above Tasca")
        XCTAssertLessThanOrEqual(Picture.distance(bottom, background), 6, "no bar of another colour below Tasca")
        shot("home")
    }

    /// 1.3: the account Main, and the default expense categories on the keypad.
    func test3Defaults() {
        app.launch()
        allow()
        open("Accounts", showing: "Transfer")
        XCTAssertFalse(row("Main").isEmpty, "Accounts shows Main")
        shot("accounts")

        open("Home", showing: "Search")
        open("Add transaction", showing: "New transaction")
        let names = ["Abbonamenti", "Alimentari", "Altro", "Attività fisica", "Bollette", "Caffè", "Casa", "Famiglia",
                     "Istruzione", "Regali", "Roba da vestire", "Salute", "Svago", "Trasporti", "Viaggi"]
        var seen = Set<String>()
        shot("keypad")
        bringAboveKeypad(labelled("Note"), times: 6) {
            for name in names where !seen.contains(name) && labelled(name).exists { seen.insert(name) }
        }
        shot("keypad-categories")
        let missing = names.filter { !seen.contains($0) }
        note("categories", "seen: \(seen.sorted())\nmissing: \(missing)")
        XCTAssertTrue(missing.isEmpty, "the keypad shows every default category; missing \(missing)")
        tapFirst(["Back"], in: app, step: "keypad-back")
    }

    /// 1.4: Tasca is portrait only. Turned sideways it stays upright, and the tabs don't move.
    func test4Sideways() {
        app.launch()
        allow()
        expect("Home", "Home")
        let home = labelled("Home")
        let before = home.frame
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(3)
        let window = app.windows.firstMatch.frame
        note("sideways", "Home's tab before \(before), after \(home.frame); window \(window); device \(XCUIDevice.shared.orientation.rawValue)")
        shot("sideways")
        XCTAssertEqual(home.frame, before, "the tabs stay where they were")
        XCTAssertGreaterThan(window.height, window.width, "Tasca stays upright")
        XCUIDevice.shared.orientation = .portrait
        sleep(2)
        shot("upright")
    }
}
