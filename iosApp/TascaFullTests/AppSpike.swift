import UIKit
import XCTest

/// Step 1's spike for what the full check needs inside Tasca and around it: pasting into a field, the Files picker,
/// Vision's text recognition, custom accessibility actions, Spotlight, the Shortcuts app, Siri, and the files a test can
/// read. Runs on a simulator where Tasca has opened before. Each test saves screenshots and trees as it goes.
final class AppSpike: TascaTestCase {
    /// The clipboard, filled by the test, pasted through the field's own menu, as a person pastes from Notes.
    func test1Paste() {
        UIPasteboard.general.string = "5.000"
        app.launch()
        allow()
        follow("tasca://add")
        expect("New transaction", "the keypad opens")
        tree("paste-keypad")
        guard let noteField = field(["What was it for", "Note"], index: 0, step: "paste") else {
            XCTFail("the keypad shows no note field")
            return
        }
        // The note is below the keypad until the form above it scrolls. Run 3's swipes on the app did not move the form,
        // so this drags the form itself, slowly and without a fling, from its right edge, where no tile takes the touch.
        let keypadTop = app.buttons["7"].frame.minY
        let edge = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: app.frame.width - 8, dy: 0))
        var drags = 0
        while noteField.frame.maxY > keypadTop && drags < 4 {
            edge.withOffset(CGVector(dx: 0, dy: keypadTop - 24))
                .press(forDuration: 0.1, thenDragTo: edge.withOffset(CGVector(dx: 0, dy: 160)), withVelocity: .slow, thenHoldForDuration: 0.3)
            drags += 1
        }
        note("paste-scrolled", "after \(drags) drags the note field is at \(noteField.frame), the keypad starts at \(keypadTop)")
        shot("paste-scrolled")
        guard noteField.isHittable else {
            XCTFail("the note field is still under the keypad or off screen")
            return
        }
        noteField.tap()
        sleep(1)
        note("paste-keyboard", "keyboard up after a tap: \(app.keyboards.count > 0)")
        noteField.press(forDuration: 1.2)
        sleep(1)
        shot("paste-menu")
        tree("paste-menu-tree")
        guard tapFirst(["Paste"], in: app, step: "paste-button") else { return }
        sleep(1)
        shot("paste-done")
        let value = (noteField.value as? String) ?? ""
        note("paste-value", value)
        XCTAssertTrue(value.contains("5.000") || containing("5.000", in: app).exists, "the field holds the pasted 5.000")
    }

    /// The workflow put spike.xlsx, which is no workbook, in the Files app's On My iPhone.
    func test2ImportPicker() {
        app.launch()
        allow()
        tapFirst(["Settings"], in: app, step: "import-settings")
        let row = containing("Import from Excel", in: app)
        scroll(to: row, in: app)
        row.tap()
        sleep(3)
        shot("import-picker")
        tree("import-picker-tree")
        tapFirst(["Browse"], in: app, step: "import-browse", timeout: 3, mustFind: false)
        tapFirst(["On My iPhone"], in: app, step: "import-on-my-iphone", mustFind: false)
        sleep(2)
        shot("import-folder")
        tree("import-folder-tree")
        guard let file = first(["spike", "spike.xlsx"], in: app) else {
            XCTFail("the picker does not show spike.xlsx")
            return
        }
        file.tap()
        sleep(3)
        shot("import-picked")
        tree("import-picked-tree")
    }

    /// Vision reads a made-up receipt in the simulator, as the receipt scanner reads a scan.
    func test3VisionReadsAReceipt() {
        let lines = read(receipt())
        note("vision-receipt", lines.joined(separator: "\n"))
        XCTAssertTrue(lines.contains { $0.contains("3,70") }, "Vision reads the total 3,70")
    }

    /// Vision reads Tasca's screen from a screenshot, which the tour needs to find text that is cut off.
    func test4VisionReadsTheScreen() {
        app.launch()
        allow()
        sleep(2)
        let lines = read(XCUIScreen.main.screenshot().image)
        note("vision-home", lines.joined(separator: "\n"))
        XCTAssertTrue(lines.contains("Home"), "Vision reads the tab name Home")
    }

    /// Two goals carry Move up and Move down as custom actions. Whether a test can see them in an element's snapshot.
    func test5CustomActionsInTheSnapshot() {
        app.launch()
        allow()
        tapFirst(["Settings"], in: app, step: "goals-settings")
        let pillars = app.descendants(matching: .any)["Four pillars"].firstMatch
        scroll(to: pillars, in: app)
        guard let toggle = switchBeside("Four pillars") else {
            tree("goals-no-switch")
            XCTFail("Settings shows no Four pillars switch")
            return
        }
        if (toggle.value as? String) != "1" { toggle.tap() }
        shot("goals-pillars-on")
        tapFirst(["Back"], in: app, step: "goals-back", mustFind: false)
        tapFirst(["Stats"], in: app, step: "goals-stats")
        tapFirst(["Pillars"], in: app, step: "goals-pillars-page")
        let add = app.descendants(matching: .any)["Add a goal"].firstMatch
        scroll(to: add, in: app)
        shot("goals-pillars")
        guard add.exists else {
            tree("goals-no-add")
            XCTFail("the Pillars page offers no Add a goal")
            return
        }
        add.tap()
        newGoal("Car", "12000")
        tapFirst(["Add a goal"], in: app, step: "goals-second")
        newGoal("Bike", "800")
        shot("goals-two")
        tree("goals-two-tree")
        for name in ["Car", "Bike"] {
            let row = containing(name, in: app)
            guard row.exists, let snapshot = try? row.snapshot() else { continue }
            note("goals-\(name.lowercased())-snapshot", "\(snapshot.dictionaryRepresentation)")
            // XCTest's private additionalAttributes, where other tools find custom actions.
            if let object = snapshot as? NSObject, object.responds(to: NSSelectorFromString("additionalAttributes")) {
                note("goals-\(name.lowercased())-additional", "\(object.value(forKey: "additionalAttributes") ?? "none")")
            }
        }
    }

    /// Spotlight finds Tasca's App Shortcut Add expense, and running it opens the keypad.
    func test6Spotlight() {
        openOnce()
        XCUIDevice.shared.press(.home)
        if !tapFirst(["Search"], in: springboard, step: "spotlight-button", timeout: 3, mustFind: false) {
            drag(from: CGVector(dx: 0.5, dy: 0.35), to: CGVector(dx: 0.5, dy: 0.75))
        }
        // On iOS 26 Spotlight runs in its own process, not in SpringBoard; its keyboard is up once it is open.
        let spotlight = XCUIApplication(bundleIdentifier: "com.apple.Spotlight")
        let opened = spotlight.keyboards.firstMatch.waitForExistence(timeout: 5) || spotlight.searchFields.firstMatch.exists
        shot("spotlight-open")
        tree("spotlight-open-tree", of: spotlight)
        guard opened else {
            XCTFail("Spotlight did not open")
            return
        }
        // Spotlight shows an app's App Shortcuts under the app itself, so this searches for Tasca first, then for the
        // shortcut's name. Results come a while after the typing: run 3's screenshot, 3 seconds on, still showed none.
        let shortcuts = spotlight.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "Add expense"))
        var found: XCUIElement?
        for query in ["Tasca", "Add expense"] where found == nil {
            let name = query.lowercased().replacingOccurrences(of: " ", with: "-")
            spotlight.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 12) + query)
            let answered = spotlight.cells.matching(NSPredicate(format: "label CONTAINS[c] %@", query)).firstMatch.waitForExistence(timeout: 10)
            sleep(1)
            shot("spotlight-\(name)")
            tree("spotlight-\(name)-tree", of: spotlight)
            found = shortcuts.allElementsBoundByIndex.first { $0.elementType != .searchField && $0.isHittable }
            note("spotlight-\(name)", "a result for \(query): \(answered), Tasca's Add expense: \(found != nil)")
        }
        guard let result = found else {
            XCTFail("Spotlight shows no Add expense")
            return
        }
        result.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "Spotlight's Add expense opens Tasca")
        expect("New transaction", "Spotlight's Add expense opens the keypad")
        shot("spotlight-opened")
    }

    /// The Shortcuts app lists Tasca's App Shortcuts without any setup, and runs Add expense.
    func test7ShortcutsApp() {
        openOnce()
        let shortcuts = XCUIApplication(bundleIdentifier: "com.apple.shortcuts")
        shortcuts.launch()
        sleep(3)
        tapFirst(["Continue", "Not Now"], in: shortcuts, step: "shortcuts-welcome", timeout: 3, mustFind: false)
        shot("shortcuts-open")
        tree("shortcuts-open-tree", of: shortcuts)
        let tasca = containing("Tasca", in: shortcuts)
        if tasca.waitForExistence(timeout: 5) {
            tasca.tap()
            sleep(2)
            shot("shortcuts-tasca")
            tree("shortcuts-tasca-tree", of: shortcuts)
        }
        guard let add = hittable("Add expense", in: shortcuts, timeout: 3) else {
            XCTFail("the Shortcuts app does not list Tasca's Add expense")
            return
        }
        add.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20), "the shortcut opens Tasca")
        shot("shortcuts-ran")
    }

    /// Siri, given the words instead of a voice.
    func test8Siri() {
        openOnce()
        XCUIDevice.shared.press(.home)
        XCUIDevice.shared.siriService.activate(voiceRecognitionText: "Add an expense in Tasca")
        sleep(8)
        shot("siri")
        tree("siri-tree", of: springboard)
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10), "Siri opens Tasca")
    }

    /// Whether the test can read Tasca's data folder and a file of the runner, whose paths the workflow passes. A hook
    /// that records vibrations to a file needs one of them.
    func test9FilesTheTestCanRead() {
        let environment = ProcessInfo.processInfo.environment
        var lines: [String] = []
        for key in ["TASCA_DATA", "SPIKE_FILE"] {
            guard let path = environment[key] else {
                lines.append("\(key): not set")
                continue
            }
            let listing = (try? FileManager.default.contentsOfDirectory(atPath: path)).map { "\($0)" } ?? "not a readable folder"
            let text = (try? String(contentsOfFile: path, encoding: .utf8)).map { String($0.prefix(200)) } ?? "not a readable file"
            lines.append("\(key) = \(path)\n  listing: \(listing)\n  text: \(text)")
        }
        note("files-readable", lines.joined(separator: "\n"))
        let data = environment["TASCA_DATA"].flatMap { try? FileManager.default.contentsOfDirectory(atPath: $0) }
        XCTAssertNotNil(data, "the test can list Tasca's data folder")
    }

    /// Fills the sheet New goal, Name then Amount, and saves it.
    private func newGoal(_ name: String, _ amount: String) {
        sleep(1)
        tree("goal-sheet-\(name.lowercased())")
        let goal = name.lowercased()
        guard let nameField = field(["Name"], index: 0, step: "goal-\(goal)-name"),
              let amountField = field(["Amount"], index: 1, step: "goal-\(goal)-amount") else {
            XCTFail("the goal sheet shows no Name and Amount fields")
            return
        }
        retype(name, into: nameField, step: "goal-\(goal)-name")
        retype(amount, into: amountField, step: "goal-\(goal)-amount")
        tapFirst(["Save"], in: app, step: "goal-save-\(name.lowercased())")
        sleep(1)
    }

    /// A made-up receipt, in black on white, with an invented shop, two items and a total of 3,70.
    private func receipt() -> UIImage {
        let lines = ["NEGOZIO DI PROVA", "Via Esempio 1", "12/12/2026 10:30", "", "PANE            2,50", "LATTE           1,20", "",
                     "TOTALE EURO     3,70"]
        let font = UIFont.monospacedSystemFont(ofSize: 28, weight: .regular)
        let size = CGSize(width: 520, height: 80 + 44 * lines.count)
        return UIGraphicsImageRenderer(size: size).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            for (index, line) in lines.enumerated() {
                (line as NSString).draw(at: CGPoint(x: 30, y: 40 + 44 * index), withAttributes: [.font: font, .foregroundColor: UIColor.black])
            }
        }
    }
}
