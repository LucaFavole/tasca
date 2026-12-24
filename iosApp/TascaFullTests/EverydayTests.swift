import XCTest

/// Section 2 of the checklist, on the simulator FirstLaunchTests left, once the workflow has added two made-up
/// expenses: "Pizza al taglio", 8,50 € in Alimentari today, and "Biglietto del cinema", 12,00 € in Svago three days
/// ago. The workflow runs test04 again at the largest text, and test09 with the simulator in dark mode.
final class EverydayTests: TascaTestCase {
    /// 2.1, what a screenshot shows of it: each key changes the amount, and Save says in red what is missing. The taps
    /// felt wait for hook H3, the pop and the shake for step 9.
    func test01KeypadAndRefusal() {
        launchToKeypad()
        for key in ["1", "2", ",", "5"] { app.buttons[key].tap() }
        XCTAssertTrue(containing("12,50", in: app).waitForExistence(timeout: 5), "the keys make 12,50 €")
        shot("typed")
        tapFirst(["Save"], in: app, step: "save")
        expect("Pick a category", "Save without a category")
        shot("refused")
        for _ in 0..<4 { app.buttons["Backspace"].tap() }
        XCTAssertTrue(containing("0,00", in: app).waitForExistence(timeout: 5), "Backspace takes the amount back to 0,00 €")
        tapFirst(["Save"], in: app, step: "save-empty")
        expect("Enter an amount", "Save without an amount")
        shot("refused-empty")
        tapFirst(["Back"], in: app, step: "back")
    }

    /// 2.2, what a screenshot shows of it: after Save, the new row is in Home's list. The slide and the glow wait for
    /// step 9.
    func test02SavedRowInList() {
        launchToKeypad()
        for key in ["7", ",", "2", "0"] { app.buttons[key].tap() }
        let tile = labelled("Caffè")
        XCTAssertTrue(bringAboveKeypad(tile), "Caffè's tile shows above the keypad")
        tile.tap()
        tapFirst(["Save"], in: app, step: "save")
        XCTAssertTrue(labelled("Add transaction").waitForExistence(timeout: 10), "Save goes back to Home")
        tapFirst(["Transactions"], in: app, step: "list")
        // A row's amount has its sign, which the categories' totals and the day's header for today don't have.
        XCTAssertTrue(containing("\u{2212}7,20", in: app).waitForExistence(timeout: 5), "Home's list shows the new row, −7,20 €")
        shot("saved")
    }

    /// 2.3: the note field brings the keyboard up and the number keys go; with the keyboard closed, they are back.
    func test03NoteKeyboard() {
        launchToKeypad()
        guard let noteField = field(["What was it for", "Note"], index: 0, step: "note") else {
            XCTFail("the keypad shows no note field")
            return
        }
        XCTAssertTrue(bringAboveKeypad(noteField), "the note field shows above the keypad")
        noteField.tap()
        let keyboard = app.keyboards.firstMatch
        XCTAssertTrue(keyboard.waitForExistence(timeout: 5), "the keyboard comes up")
        keyboardTip()
        XCTAssertTrue(gone(app.buttons["7"], timeout: 5), "the number keys go")
        shot("keyboard-up")

        var closedBy = "nothing"
        for key in ["Done", "done", "Return", "return"] where keyboard.exists && keyboard.buttons[key].exists {
            keyboard.buttons[key].tap()
            closedBy = "the keyboard's \(key) key"
            sleep(1)
        }
        if keyboard.exists {
            labelled("New transaction").tap()
            closedBy = "a tap on the title"
            sleep(1)
        }
        if keyboard.exists {
            app.swipeDown()
            closedBy = "a swipe down"
            sleep(1)
        }
        note("closed-by", keyboard.exists ? "still up" : closedBy)
        XCTAssertTrue(gone(keyboard, timeout: 5), "the keyboard closes")
        XCTAssertTrue(app.buttons["7"].waitForExistence(timeout: 5), "the number keys come back")
        shot("keyboard-closed")
        tapFirst(["Back"], in: app, step: "back")
    }

    /// 2.4: eight digits make the amount smaller, and all of it is drawn, as Vision reads it on the screenshot. The
    /// workflow runs it again at the largest text.
    func test04EightDigits() {
        launchToKeypad()
        for key in ["1", "2", "3", "4", "5", "6", "7", "8"] { app.buttons[key].tap() }
        let amount = containing("12.345.678", in: app)
        XCTAssertTrue(amount.waitForExistence(timeout: 5), "the amount holds all eight digits")
        let screenshot = XCUIScreen.main.screenshot()
        let lines = read(screenshot.image)
        note("amount", "\(amount.label) at \(amount.frame) on a screen of \(app.frame)\nVision reads:\n\(lines.joined(separator: "\n"))")
        XCTAssertTrue(amount.frame.minX >= app.frame.minX && amount.frame.maxX <= app.frame.maxX, "the amount is inside the screen")
        let compact = lines.map { $0.filter { !$0.isWhitespace } }
        XCTAssertTrue(compact.contains { $0.contains("12.345.678,00") }, "the screenshot shows 12.345.678,00 whole")
        shot("eight-digits")
        tapFirst(["Back"], in: app, step: "back")
    }

    /// 2.5: a swipe to the left deletes a row and "Deleted" offers Undo, which brings it back; a swipe to the right does
    /// nothing. Then test02's row goes for good, to time how long "Deleted" shows.
    func test05SwipeToDelete() {
        app.launch()
        allow()
        tapFirst(["Transactions"], in: app, step: "list")
        let pizza = containing("Pizza al taglio", in: app)
        guard pizza.waitForExistence(timeout: 10) else {
            XCTFail("Home's list doesn't show the made-up Pizza al taglio")
            return
        }
        pizza.swipeLeft()
        let deleted = labelled("Deleted")
        XCTAssertTrue(deleted.waitForExistence(timeout: 5), "the swipe says Deleted")
        shot("deleted")
        tapFirst(["Undo"], in: app, step: "undo")
        XCTAssertTrue(containing("Pizza al taglio", in: app).waitForExistence(timeout: 5), "Undo brings the row back")
        shot("undone")
        gone(deleted, timeout: 10)

        containing("Pizza al taglio", in: app).swipeRight()
        XCTAssertFalse(deleted.waitForExistence(timeout: 3), "a swipe to the right deletes nothing")
        XCTAssertTrue(containing("Pizza al taglio", in: app).exists, "after a swipe to the right the row is still there")
        shot("swiped-right")

        let coffee = containing("\u{2212}7,20", in: app)
        guard coffee.exists else {
            note("timing", "no −7,20 € row from test02, so Deleted wasn't timed")
            return
        }
        coffee.swipeLeft()
        XCTAssertTrue(deleted.waitForExistence(timeout: 5), "the second swipe says Deleted")
        let start = Date()
        gone(deleted, timeout: 15)
        let shown = Date().timeIntervalSince(start)
        note("timing", "Deleted showed for \(shown) seconds")
        XCTAssertTrue(shown >= 2.5 && shown <= 10, "Deleted shows for about 4 seconds, not \(shown)")
    }

    /// 2.7, before the tour: the keypad, Plan and Settings each have Back, which returns to Home. The swipe from the
    /// left edge is tried on each, and what it did is noted.
    func test06BackAndEdgeSwipe() {
        app.launch()
        allow()
        var swipes: [String] = []
        for (opener, title) in [("Add transaction", "New transaction"), ("Plan", "Regular payments"), ("Settings", "Default accounts")] {
            guard let button = hittable(opener, in: app) else {
                XCTFail("Home has no \(opener)")
                continue
            }
            button.tap()
            expect(title, "\(opener) opens its screen")
            XCTAssertTrue(labelled("Back").exists, "\(title)'s screen has a back arrow")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)))
            sleep(1)
            let wentBack = labelled("Add transaction").exists && !labelled(title).exists
            swipes.append("\(title): the swipe from the left edge \(wentBack ? "went back" : "did nothing")")
            shot("edge-swipe-\(opener.lowercased().replacingOccurrences(of: " ", with: "-"))")
            if !wentBack {
                tapFirst(["Back"], in: app, step: "back")
                XCTAssertTrue(labelled("Add transaction").waitForExistence(timeout: 5), "Back from \(title) returns to Home")
            }
        }
        note("edge-swipes", swipes.joined(separator: "\n"))
    }

    /// 2.8: each tab's gear opens Settings, and Back returns to the tab.
    func test07GearOnEveryTab() {
        app.launch()
        allow()
        for (tab, content) in [("Home", "Search"), ("Accounts", "Transfer"), ("Stats", "Spending"), ("Investments", "Value now")] {
            open(tab, showing: content)
            guard let gear = hittable("Settings", in: app) else {
                XCTFail("\(tab) has no gear")
                continue
            }
            gear.tap()
            expect("Default accounts", "\(tab)'s gear opens Settings")
            shot("gear-\(tab.lowercased())")
            tapFirst(["Back"], in: app, step: "back-\(tab.lowercased())")
            expect(content, "Back returns to \(tab)")
        }
    }

    /// 2.9: Light, Dark and System change the app at once, and the choice stays after Tasca is closed. Each colour
    /// theme changes the look, and Midnight is always dark. Puts System and Violet back. The simulator is in light mode.
    func test08Appearance() {
        app.launch()
        allow()
        openAppearance()
        tapFirst(["Dark"], in: app, step: "dark")
        sleep(1)
        XCTAssertLessThan(background(), 0.2, "Dark makes the background dark")
        shot("dark")
        app.terminate()
        app.launch()
        allow()
        sleep(2)
        XCTAssertLessThan(background(), 0.2, "Dark is still on after Tasca was closed")
        shot("dark-relaunched")

        openAppearance()
        tapFirst(["Light"], in: app, step: "light")
        sleep(1)
        XCTAssertGreaterThan(background(), 0.8, "Light makes the background light")
        shot("light")
        tapFirst(["System"], in: app, step: "system")
        sleep(1)
        XCTAssertGreaterThan(background(), 0.8, "System follows the simulator, which is light")
        shot("system")

        var last = Picture(XCUIScreen.main.screenshot())
        var changes: [String] = []
        for theme in ["Tasca", "Professional", "Forest", "Graphite", "Violet"] {
            tapFirst([theme], in: app, step: "theme-\(theme.lowercased())")
            sleep(1)
            let now = Picture(XCUIScreen.main.screenshot())
            // The themes' light backgrounds differ by only a few steps of a channel; a simulator draws a screen the same
            // way each time, so 3 is no noise.
            let share = now.changed(from: last, limit: 3)
            changes.append("\(theme): \(Int(share * 1000)) points in 1000 changed")
            XCTAssertGreaterThan(share, 0.01, "\(theme) changes the look")
            shot("theme-\(theme.lowercased())")
            last = now
        }
        note("themes", changes.joined(separator: "\n"))

        tapFirst(["Midnight"], in: app, step: "midnight")
        sleep(1)
        expect("Midnight is always dark", "Midnight")
        XCTAssertLessThan(background(), 0.2, "Midnight is dark")
        XCTAssertFalse(labelled("Light").isEnabled, "with Midnight, Light can't be chosen")
        shot("midnight")
        tapFirst(["Violet"], in: app, step: "violet")
        sleep(1)
    }

    /// 2.9, the status bar: with Midnight, the clock at the top is readable, a contrast of at least 4.5. The workflow runs
    /// it with the simulator in light mode, then in dark mode. Puts Violet back.
    func test09MidnightStatusBar() {
        app.launch()
        allow()
        openAppearance()
        tapFirst(["Midnight"], in: app, step: "midnight")
        sleep(1)
        tapFirst(["Back"], in: app, step: "back")
        expect("Add transaction", "Home")
        sleep(1)
        let clock = Picture(XCUIScreen.main.screenshot()).clockContrast()
        note("clock", "contrast \(clock.contrast), behind the clock \(clock.behind), the clock \(clock.clock)")
        shot("midnight-home")
        XCTAssertGreaterThanOrEqual(clock.contrast, 4.5, "the status bar's clock is readable over Midnight")
        openAppearance()
        tapFirst(["Violet"], in: app, step: "violet")
        sleep(1)
    }

    /// 2.10: with the iPhone in Italian, a day header reads like "lun 5 ott", and Stats names its months like
    /// "ottobre 2026". The made-up cinema ticket three days ago has such a header, in this month's list or last month's.
    func test10ItalianDates() {
        app.launchArguments = ["-AppleLanguages", "(it)", "-AppleLocale", "it_IT"]
        app.launch()
        tapFirst(["Transactions"], in: app, step: "list")
        let header = italian("EEE d MMM", daysAgo: 3)
        if !containing(header, in: app).waitForExistence(timeout: 5) {
            tapFirst(["Previous"], in: app, step: "previous-month")
        }
        XCTAssertTrue(containing(header, in: app).waitForExistence(timeout: 5), "Home's day header reads \(header)")
        shot("home-italian")
        open("Stats", showing: "Spending")
        open("Spending", showing: "This month")
        let month = italian("MMMM yyyy")
        XCTAssertTrue(containing(month, in: app).waitForExistence(timeout: 10), "Stats names this month \(month)")
        shot("stats-italian")
    }

    /// Opens Tasca on the keypad for a new expense.
    private func launchToKeypad() {
        app.launch()
        allow()
        open("Add transaction", showing: "New transaction")
    }

    /// Opens Settings from Home's gear and scrolls to Appearance's mode buttons, below its colour themes. The swipe that
    /// brings them up can carry the first row of themes, Violet's, under the top bar, where their names are hidden, so
    /// slow drags down bring that row back. They go down the cards' right margin: the list stops 16 points from the
    /// screen's edge, and the buttons 16 points inside the cards.
    private func openAppearance() {
        guard let gear = hittable("Settings", in: app) else {
            XCTFail("no gear on screen")
            return
        }
        gear.tap()
        expect("Default accounts", "Settings")
        scroll(to: labelled("Dark"))
        let violet = labelled("Violet")
        let edge = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: app.frame.width - 24, dy: 0))
        var drags = 0
        while !(violet.exists && violet.isHittable) && drags < 3 {
            edge.withOffset(CGVector(dx: 0, dy: 300))
                .press(forDuration: 0.1, thenDragTo: edge.withOffset(CGVector(dx: 0, dy: 430)), withVelocity: .slow, thenHoldForDuration: 0.3)
            drags += 1
        }
        note("appearance", "every theme on screen after \(drags) drags down: \(violet.exists && violet.isHittable)")
    }

    /// How light the screen's background is, from 0 to 1: at its left edge, halfway down, where lists leave a margin.
    private func background() -> Double {
        let picture = Picture(XCUIScreen.main.screenshot())
        return picture.luminance(4, picture.size.height / 2)
    }
}
