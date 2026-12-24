import XCTest

/// Sections 7 and 8 of the checklist, with the demo data: tasca-demo.xlsx, made up by the JVM test DemoBackupTest on
/// the day of the run, which the workflow put in the Files app's On My iPhone of a simulator where Tasca has not run
/// yet. The tests run in the order of their names: the first one imports the file, the ones after it use what it
/// brought.
final class HistoryTests: TascaTestCase {
    /// 7.1: the Files picker shows the demo file and picking it imports it; importing it again adds nothing.
    func test1ImportTwice() {
        app.launch()
        expect("Home", "Tasca opens on Home")
        // Tasca asks for notifications at its first launch.
        allow()
        tapFirst(["Settings"], in: app, step: "settings")
        // "Imported 1234 (0 already present). New: …"
        let first = importDemo("import-first")
        let added = first.split(separator: " ").dropFirst().first.map(String.init) ?? ""
        XCTAssertTrue(first.hasPrefix("Imported ") && added != "0" && first.contains("(0 already present"),
                      "the first import adds every transaction: \(first)")
        // The next message must be the second import's, not this one still on screen.
        XCTAssertTrue(gone(containing("Imported", in: app), timeout: 30), "the first import's message goes")
        let again = importDemo("import-again")
        XCTAssertTrue(again.hasPrefix("Imported 0 (\(added) already present") && again.contains("New: 0 accounts, 0 categories"),
                      "importing it again adds nothing: \(again)")
    }

    /// 7.2, the opening: Tasca's next opening shows last month's recap over Home, and the demo data's last month, a
    /// quiet one, is a good month. Its X brings Home back. The demo data is made on the run's day, so a run that crosses
    /// into a new month in between finds another month's recap.
    func test2RecapOpens() {
        app.launch()
        let title = "\(lastMonthName()) is done"
        let verdict = containing(title, in: app)
        XCTAssertTrue(verdict.waitForExistence(timeout: 20), "\"\(title)\" opens by itself over Home")
        XCTAssertTrue(containing("less spent than in a usual month", in: app).exists, "the recap calls it a good month")
        shot("recap-opened")
        tree("recap-opened-tree")
        tapFirst(["Close recap"], in: app, step: "recap-close")
        XCTAssertTrue(gone(verdict, timeout: 10), "the X closes the recap")
        expect("Home", "Home is back")
        shot("recap-closed")
    }

    /// Imports tasca-demo.xlsx through Settings › Import from Excel and the Files picker, saving screenshots under
    /// [step], and returns the message the import shows, or "" when it shows none.
    private func importDemo(_ step: String) -> String {
        let row = containing("Import from Excel", in: app)
        // On the full check's iPhone Settings shows the row without a swipe, but it slides in after the gear's tap. A
        // swipe before it is there flings the list and carries the row above it, where it has no label and the tap finds
        // nothing.
        _ = row.waitForExistence(timeout: 15)
        scroll(to: row)
        row.tap()
        // The clock time, to find the tap in Tasca's own log, which the workflow saves.
        note("\(step)-tapped", "Import from Excel tapped at \(Date())")
        // The picker opens on Recents, or in the folder it showed last, slowly the first time: 21 seconds after the tap on
        // a slow runner. Browse is there either way: the tab, or the folder's back button. Both lead to the list of places.
        // Once a second import's tap opened no picker at all, so after a long wait one more tap follows, and its note
        // tells whether that keeps happening.
        if !tapFirst(["Browse"], in: app, step: "\(step)-browse", timeout: 40, mustFind: false) {
            shot("\(step)-no-picker")
            row.tap()
            note("\(step)-tapped-again", "no picker 40 seconds after a tap on Import from Excel, so a second tap at \(Date())")
            guard tapFirst(["Browse"], in: app, step: "\(step)-browse-again", timeout: 40) else { return "" }
        }
        tapFirst(["On My iPhone"], in: app, step: "\(step)-on-my-iphone", timeout: 5, mustFind: false)
        // The file's cell, named "tasca-demo, xlsx".
        let file = app.cells.matching(NSPredicate(format: "identifier BEGINSWITH 'tasca-demo'")).firstMatch
        guard file.waitForExistence(timeout: 10) else {
            tree("\(step)-picker-tree")
            XCTFail("\(step): the picker shows no tasca-demo.xlsx")
            return ""
        }
        shot("\(step)-picker")
        // Step 1's spike tapped the file's name and the picker stayed open, so this taps the cell, then its icon. A pick
        // closes the picker.
        let taps: [(String, () -> Void)] = [
            ("the file", { file.tap() }),
            ("its icon", { file.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)).tap() }),
        ]
        var picked: String?
        for (way, tap) in taps where picked == nil {
            tap()
            if gone(file, timeout: 8) { picked = way }
        }
        note("\(step)-picked", picked.map { "picked by a tap on \($0)" } ?? "the picker stayed open")
        guard picked != nil else {
            shot("\(step)-not-picked")
            tree("\(step)-not-picked-tree")
            XCTFail("\(step): a tap does not pick tasca-demo.xlsx")
            return ""
        }
        // A short message, gone after about 4 seconds: read at once.
        let message = containing("Imported", in: app)
        guard message.waitForExistence(timeout: 60) else {
            tree("\(step)-no-message")
            XCTFail("\(step): no message after the import")
            return ""
        }
        let text = message.label
        shot("\(step)-message")
        note("\(step)-message", text)
        return text
    }

    /// The month before today's, by its English name, as Tasca names it on a simulator set to English.
    private func lastMonthName() -> String {
        let calendar = Calendar(identifier: .gregorian)
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US")
        formatter.dateFormat = "LLLL"
        return formatter.string(from: calendar.date(byAdding: .month, value: -1, to: Date())!)
    }
}
