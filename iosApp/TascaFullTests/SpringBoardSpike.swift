import XCTest

/// Step 1's spike, run first on a fresh simulator. It tries whether a test can put Tasca's widgets on the Home Screen
/// from the gallery, switch the Home Screen to Clear and Tinted, add Tasca's control to Control Center and lock the
/// simulator. Each step saves a screenshot, and SpringBoard's tree where it matters, so a step that fails still shows
/// how far it got.
final class SpringBoardSpike: TascaTestCase {
    /// Quick add and Account balance from the gallery, which lists Tasca only once it has run. Then Quick add's + opens
    /// the keypad.
    func test1WidgetsFromTheGallery() {
        openOnce()
        place("Quick add", step: "widget-quick-add")
        place("Account balance", step: "widget-balance")
        XCUIDevice.shared.press(.home)
        sleep(3)
        shot("widgets-placed")
        tree("widgets-placed-tree", of: springboard)
        let waiting = containing("Open Tasca once", in: springboard).exists
        note("widgets-open-tasca-once", "\"Open Tasca once\" on the Home Screen after Tasca has run: \(waiting)")

        guard let plus = hittable("Add expense", in: springboard) else {
            XCTFail("Quick add's + is not on the Home Screen")
            return
        }
        plus.tap()
        allow()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "Quick add's + opens Tasca")
        expect("New transaction", "Quick add's + opens the keypad")
        shot("widgets-plus-opened")
    }

    /// Edit › Customize, then Clear, Tinted and back to Default, with the widgets of the test before on the Home Screen.
    func test2ClearAndTinted() {
        guard editHomeScreen(step: "customize") else { return }
        tapFirst(["Edit"], in: springboard, step: "customize-edit", timeout: 3, mustFind: false)
        guard tapFirst(["Customize"], in: springboard, step: "customize-menu") else { return }
        sleep(2)
        tree("customize-sheet", of: springboard)
        for look in ["Clear", "Tinted", "Default"] {
            guard tapFirst([look], in: springboard, step: "customize-\(look.lowercased())", timeout: 3) else { continue }
            sleep(2)
            shot("customize-\(look.lowercased())")
        }
        XCUIDevice.shared.press(.home)
        sleep(1)
        XCUIDevice.shared.press(.home)
        shot("customize-done")
    }

    /// Control Center's editing, Add a Control, Tasca's Add expense, then a tap on it.
    func test3ControlCenter() {
        openOnce()
        XCUIDevice.shared.press(.home)
        openControlCenter()
        shot("controls-open")
        tree("controls-open-tree", of: springboard)
        if first(["Add a Control"], in: springboard, timeout: 2) == nil,
           !tapFirst(["Add Controls", "Edit Controls", "Edit"], in: springboard, step: "controls-edit", timeout: 3, mustFind: false) {
            // A long press on an empty spot of Control Center starts its editing too.
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.88)).press(forDuration: 2)
        }
        shot("controls-editing")
        tree("controls-editing-tree", of: springboard)
        guard let add = first(["Add a Control"], in: springboard) else {
            tree("controls-add-not-found", of: springboard)
            XCTFail("Control Center shows no Add a Control")
            return
        }
        // A plain tap first scrolls the button into view, which on a simulator just booted outlasted the test; a tap at
        // its place does not.
        add.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(2)
        let search = springboard.searchFields.firstMatch
        if search.waitForExistence(timeout: 5) {
            search.tap()
            springboard.typeText("Tasca")
            sleep(2)
        }
        shot("controls-gallery")
        tree("controls-gallery-tree", of: springboard)
        // The gallery may list Tasca first, with its controls a tap further.
        if hittable("Add expense", in: springboard, timeout: 2) == nil, let tasca = hittable("Tasca", in: springboard, timeout: 2) {
            tasca.tap()
            sleep(2)
            shot("controls-tasca")
            tree("controls-tasca-tree", of: springboard)
        }
        guard let pick = hittable("Add expense", in: springboard) else {
            XCTFail("Tasca's Add expense is not in the controls gallery")
            return
        }
        pick.tap()
        sleep(2)
        shot("controls-added")

        XCUIDevice.shared.press(.home)
        sleep(1)
        XCUIDevice.shared.press(.home)
        openControlCenter()
        shot("controls-with-tasca")
        tree("controls-with-tasca-tree", of: springboard)
        // Quick add's + has the same label, under Control Center, where it cannot be tapped.
        guard let control = hittable("Add expense", in: springboard) else {
            XCTFail("Tasca's Add expense is not in Control Center")
            return
        }
        control.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "the control opens Tasca")
        expect("New transaction", "the control opens the keypad")
        shot("controls-opened")
    }

    /// Locks the simulator through XCUIDevice's private pressLockButton, then wakes and unlocks it.
    func test4LockScreen() {
        let lock = NSSelectorFromString("pressLockButton")
        guard XCUIDevice.shared.responds(to: lock) else {
            XCTFail("XCUIDevice has no pressLockButton")
            return
        }
        _ = XCUIDevice.shared.perform(lock)
        sleep(2)
        shot("lock-locked")
        tree("lock-locked-tree", of: springboard)
        XCUIDevice.shared.press(.home)
        sleep(1)
        shot("lock-awake")
        drag(from: CGVector(dx: 0.5, dy: 0.99), to: CGVector(dx: 0.5, dy: 0.3))
        sleep(2)
        shot("lock-unlocked")
        tree("lock-unlocked-tree", of: springboard)
    }

    /// Adds Tasca's widget [name], in the first size the gallery offers, through Edit › Add Widget.
    private func place(_ name: String, step: String) {
        guard editHomeScreen(step: step) else { return }
        // iOS 18 and later put Add Widget under Edit; iOS 17 shows it as a + at once.
        if first(["Add Widget"], in: springboard, timeout: 2) == nil {
            tapFirst(["Edit"], in: springboard, step: "\(step)-edit")
        }
        guard let item = first(["Add Widget"], in: springboard, timeout: 10) else {
            tree("\(step)-add-widget-not-found", of: springboard)
            XCTFail("\(step): Edit shows no Add Widget")
            return
        }
        // Tapped at its place once Edit's menu has opened: on 26.2 a plain tap first scrolled the item into view and lost
        // it as the menu opened.
        sleep(1)
        item.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(2)
        shot("\(step)-gallery")
        let search = springboard.searchFields.firstMatch
        if search.waitForExistence(timeout: 5) {
            search.tap()
            springboard.typeText("Tasca")
            sleep(2)
        }
        shot("\(step)-search")
        tree("\(step)-search-tree", of: springboard)
        // Tasca's row in the gallery, not its icon on the Home Screen beneath.
        let rows = springboard.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "Tasca"))
        let other = rows.allElementsBoundByIndex.first { $0.isHittable && $0.elementType != .icon && $0.elementType != .searchField }
        guard let row = hittable("Tasca", in: springboard) ?? other else {
            XCTFail("\(step): Tasca is not in the widget gallery")
            return
        }
        row.tap()
        sleep(2)
        shot("\(step)-tasca-widgets")
        tree("\(step)-tasca-widgets-tree", of: springboard)
        var pages = 0
        while !springboard.staticTexts[name].exists && pages < 8 {
            springboard.swipeLeft()
            sleep(1)
            pages += 1
        }
        shot("\(step)-chosen")
        // The gallery's button reads " Add Widget": its + comes first, as a space.
        guard let add = hittable("Add Widget", in: springboard, containing: true) else {
            tree("\(step)-add-not-found", of: springboard)
            XCTFail("\(step): the gallery shows no Add Widget button")
            return
        }
        add.tap()
        sleep(2)
        shot("\(step)-added")
        tapFirst(["Done"], in: springboard, step: "\(step)-done", timeout: 3, mustFind: false)
        XCUIDevice.shared.press(.home)
    }

    /// Makes the Home Screen's icons jiggle. A long press on an empty spot does it; on an icon it opens a menu with
    /// Edit Home Screen instead.
    private func editHomeScreen(step: String) -> Bool {
        XCUIDevice.shared.press(.home)
        sleep(1)
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72)).press(forDuration: 2)
        tapFirst(["Edit Home Screen"], in: springboard, step: "\(step)-menu", timeout: 2, mustFind: false)
        let editing = first(["Done", "Edit", "Add Widget"], in: springboard, timeout: 5) != nil
        shot("\(step)-editing")
        if !editing {
            tree("\(step)-editing-tree", of: springboard)
            XCTFail("\(step): the Home Screen does not start editing")
        }
        return editing
    }

    private func openControlCenter() {
        drag(from: CGVector(dx: 0.93, dy: 0.005), to: CGVector(dx: 0.93, dy: 0.6))
        sleep(2)
    }
}
