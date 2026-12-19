import XCTest

/// Step 1's spike: the daily reminder fires in the simulator, and a test can open it each way a person does. Each test
/// sets the reminder, through Settings, to a minute about two minutes ahead, then waits for it: the simulator follows
/// the runner's clock, which a test cannot move. Runs after the SpringBoard spike, on its simulator, where Tasca has
/// been allowed notifications or not yet asked: never where they were refused, as iOS asks only once.
final class NotificationSpike: TascaTestCase {
    /// Part of the reminder's title, "Have you recorded all of today's expenses?".
    private let reminder = "recorded all of today"
    /// The time the reminder's dialog shows, 23:00 on a fresh install, then the last one booked.
    private static var shown = (hour: "23", minute: "00")

    func test1BannerTap() {
        let fire = book(step: "banner")
        XCUIDevice.shared.press(.home)
        guard let banner = arrival(of: fire, step: "banner") else { return }
        banner.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "a tap on the banner opens Tasca")
        shot("banner-opened")
    }

    /// A long press shows the reminder's Add expense action. If it doesn't, a banner pulled down shows it too.
    func test2LongPressAddExpense() {
        let fire = book(step: "action")
        XCUIDevice.shared.press(.home)
        guard let banner = arrival(of: fire, step: "action") else { return }
        banner.press(forDuration: 1.5)
        sleep(1)
        shot("action-pressed")
        tree("action-pressed-tree", of: springboard)
        if hittable("Add expense", in: springboard, timeout: 3) == nil {
            let pulled = containing(reminder, in: springboard)
            if pulled.exists {
                pulled.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                    .press(forDuration: 0.2, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)))
            }
            sleep(1)
            shot("action-pulled")
            tree("action-pulled-tree", of: springboard)
        }
        guard let add = hittable("Add expense", in: springboard, timeout: 3) else {
            XCTFail("the reminder shows no Add expense action")
            return
        }
        add.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "Add expense opens Tasca")
        expect("New transaction", "Add expense opens the keypad")
        shot("action-opened")
    }

    /// The banner goes after a few seconds; the reminder then waits in Notification Center, opened from the top left.
    func test3NotificationCenter() {
        let fire = book(step: "center")
        XCUIDevice.shared.press(.home)
        guard let banner = arrival(of: fire, step: "center") else { return }
        gone(banner, timeout: 20)
        drag(from: CGVector(dx: 0.3, dy: 0.005), to: CGVector(dx: 0.3, dy: 0.7))
        sleep(2)
        shot("center-open")
        tree("center-open-tree", of: springboard)
        let row = containing(reminder, in: springboard)
        guard row.waitForExistence(timeout: 5) else {
            XCTFail("the reminder is not in Notification Center")
            return
        }
        row.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "a tap in Notification Center opens Tasca")
        shot("center-opened")
    }

    /// With the simulator locked, through XCUIDevice's private pressLockButton. Last, in case it stays locked.
    func test9LockScreen() {
        let fire = book(step: "locked")
        let lock = NSSelectorFromString("pressLockButton")
        guard XCUIDevice.shared.responds(to: lock) else {
            XCTFail("XCUIDevice has no pressLockButton")
            return
        }
        _ = XCUIDevice.shared.perform(lock)
        guard let row = arrival(of: fire, step: "locked") else { return }
        row.tap()
        sleep(2)
        shot("locked-tapped")
        tree("locked-tapped-tree", of: springboard)
        if app.state != .runningForeground {
            // A simulator with no passcode unlocks with a swipe up.
            drag(from: CGVector(dx: 0.5, dy: 0.99), to: CGVector(dx: 0.5, dy: 0.3))
        }
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "a tap on the Lock Screen opens Tasca")
        shot("locked-opened")
    }

    /// With Tasca in front, the reminder still shows as a banner, and a tap keeps Tasca in front.
    func test5WhileOpen() {
        let fire = book(step: "open")
        guard let banner = arrival(of: fire, step: "open") else { return }
        banner.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "Tasca stays in front")
        shot("open-tapped")
    }

    /// Turns the daily reminder off and on again and sets it, in Settings, to the start of the next minute at least 75
    /// seconds away, which it returns. Leaves Tasca on Settings.
    private func book(step: String) -> Date {
        let fire = minute(atLeast: 75)
        app.launch()
        allow()
        tapFirst(["Settings"], in: app, step: "\(step)-settings")
        let toggle = app.switches["Daily reminder"]
        scroll(to: toggle, in: app)
        // While the reminder is on, its row tells the time.
        let row = containing("Asks every day at", in: app)
        // Turning the reminder on is when Tasca asks for notifications, if the question was never answered, as when a
        // first launch closed with the question still open.
        let wasOn = row.exists
        var wentOff = true
        if wasOn {
            toggle.tap()
            wentOff = gone(row, timeout: 5)
        }
        toggle.tap()
        allow()
        let on = row.waitForExistence(timeout: 5)
        note("\(step)-reminder-on", "on before: \(wasOn), off in between: \(wentOff), on after the question: \(on)")
        guard on else {
            tree("\(step)-no-reminder-row")
            XCTFail("\(step): Settings shows no reminder time")
            return fire
        }
        row.tap()
        if !app.staticTexts["Reminder time"].waitForExistence(timeout: 5) {
            XCTFail("\(step): the reminder row opens no time dialog")
        }
        tree("\(step)-time-dialog")
        guard let hourField = field(["hour"], values: [Self.shown.hour], index: 0, step: "\(step)-hour"),
              let minuteField = field(["minute"], values: [Self.shown.minute], index: 1, step: "\(step)-minute") else {
            XCTFail("\(step): the time dialog shows no hour and minute fields")
            return fire
        }
        let time = Calendar.current.dateComponents([.hour, .minute], from: fire)
        let hh = String(format: "%02d", time.hour!), mm = String(format: "%02d", time.minute!)
        retype(hh, into: hourField, step: "\(step)-hour")
        retype(mm, into: minuteField, step: "\(step)-minute")
        shot("\(step)-time-typed")
        tree("\(step)-time-typed-tree")
        tapFirst(["Save"], in: app, step: "\(step)-save")
        let booked = containing("Asks every day at \(hh):\(mm)", in: app).waitForExistence(timeout: 5)
        XCTAssertTrue(booked, "\(step): the reminder is set to \(hh):\(mm)")
        if booked { Self.shown = (hh, mm) }
        shot("\(step)-booked")
        return fire
    }

    /// The start of the first minute at least [lead] seconds from now.
    private func minute(atLeast lead: TimeInterval) -> Date {
        let earliest = Date().addingTimeInterval(lead)
        let start = Calendar.current.dateInterval(of: .minute, for: earliest)!.start
        return start == earliest ? earliest : start.addingTimeInterval(60)
    }

    /// Waits for the reminder booked for [fire] to show on SpringBoard, up to 45 seconds after that time.
    private func arrival(of fire: Date, step: String) -> XCUIElement? {
        let shown = containing(reminder, in: springboard)
        let arrived = shown.waitForExistence(timeout: max(fire.timeIntervalSinceNow, 0) + 45)
        note("\(step)-timing", "booked for \(fire), now \(Date()), arrived: \(arrived)")
        shot("\(step)-arrived")
        tree("\(step)-arrived-tree", of: springboard)
        if !arrived {
            XCTFail("\(step): the reminder did not arrive")
            return nil
        }
        return shown
    }
}
