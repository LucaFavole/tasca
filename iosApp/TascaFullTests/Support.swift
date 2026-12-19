import UIKit
import Vision
import XCTest

/// The full check's own helpers, on top of TascaTestCase.
extension TascaTestCase {
    /// The lines Vision reads in [image], in Italian and English, as text recognition reads a receipt or a screenshot.
    func read(_ image: UIImage) -> [String] {
        guard let picture = image.cgImage else { return [] }
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.recognitionLanguages = ["it-IT", "en-US"]
        do {
            try VNImageRequestHandler(cgImage: picture).perform([request])
        } catch {
            note("vision-error", "\(error)")
        }
        return (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }
    }

    /// Opens Tasca and closes it again: iOS lists an app's widgets, controls and App Shortcuts only once it has run.
    func openOnce() {
        app.launch()
        allow()
        sleep(2)
        app.terminate()
    }

    /// Saves [target]'s accessibility tree as text under [name], to see what a step found.
    func tree(_ name: String, of target: XCUIApplication? = nil) {
        note(name, (target ?? app).debugDescription)
    }

    /// Saves [text] under [name].
    func note(_ name: String, _ text: String) {
        let attachment = XCTAttachment(string: text)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    /// The first element of [target] labelled one of [labels], in that order, waiting up to [timeout] seconds.
    func first(_ labels: [String], in target: XCUIApplication, timeout: TimeInterval = 5) -> XCUIElement? {
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            for label in labels {
                let element = target.descendants(matching: .any)[label].firstMatch
                if element.exists { return element }
            }
            Thread.sleep(forTimeInterval: 0.5)
        } while Date() < deadline
        return nil
    }

    /// Taps the first element of [target] labelled one of [labels]. When there is none, saves the tree under [step] and
    /// fails, when [mustFind].
    @discardableResult
    func tapFirst(_ labels: [String], in target: XCUIApplication, step: String, timeout: TimeInterval = 5, mustFind: Bool = true) -> Bool {
        if let element = first(labels, in: target, timeout: timeout) {
            element.tap()
            return true
        }
        tree("\(step)-not-found", of: target)
        if mustFind { XCTFail("\(step): none of \(labels) on screen") }
        return false
    }

    /// The first element of [target] labelled [label], or whose label contains it when [containing], that a tap can
    /// reach, for a label that is also on something covered, such as a Home Screen icon under a sheet. Waits up to
    /// [timeout] seconds.
    func hittable(_ label: String, in target: XCUIApplication, timeout: TimeInterval = 5, containing: Bool = false) -> XCUIElement? {
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            let matches = target.descendants(matching: .any).matching(NSPredicate(format: containing ? "label CONTAINS %@" : "label == %@", label))
            if let element = matches.allElementsBoundByIndex.first(where: { $0.isHittable }) { return element }
            Thread.sleep(forTimeInterval: 0.5)
        } while Date() < deadline
        return nil
    }

    /// One of Tasca's text fields, which Compose shows to XCUITest as text views: the [index]-th text field or text view
    /// when there are enough, else the first element whose label or placeholder contains one of [hints], else one whose
    /// value or label is one of [values]. Saves what it found under [step], with its element type, as evidence of how
    /// VoiceOver sees the field.
    func field(_ hints: [String], values: [String] = [], index: Int, step: String) -> XCUIElement? {
        let fields = app.textFields.allElementsBoundByIndex + app.textViews.allElementsBoundByIndex
        var found: XCUIElement? = fields.count > index ? fields[index] : nil
        for hint in hints where found == nil {
            let match = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label CONTAINS[c] %@ OR placeholderValue CONTAINS[c] %@", hint, hint)).firstMatch
            if match.exists { found = match }
        }
        for value in values where found == nil {
            let match = app.descendants(matching: .any).matching(NSPredicate(format: "value == %@ OR label == %@", value, value)).firstMatch
            if match.exists { found = match }
        }
        let evidence = found.map { $0.debugDescription } ?? "nothing for \(hints) or \(values)"
        note("\(step)-field", "text fields and text views on screen: \(fields.count)\n\(evidence)")
        return found
    }

    /// Taps [field], saves under [step] whether the keyboard came up, then types [text] after deleting what was there.
    func retype(_ text: String, into field: XCUIElement, step: String) {
        field.tap()
        sleep(1)
        keyboardTip()
        note("\(step)-keyboard", "keyboard up after a tap: \(app.keyboards.count > 0)")
        app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + text)
    }

    /// The first element of [target] whose label contains [text].
    func containing(_ text: String, in target: XCUIApplication) -> XCUIElement {
        target.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// Waits up to [timeout] seconds for [element] to go.
    @discardableResult
    func gone(_ element: XCUIElement, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while element.exists && Date() < deadline { Thread.sleep(forTimeInterval: 0.5) }
        return !element.exists
    }

    /// The switch on the same row as the text [label], for a switch that has no label of its own.
    func switchBeside(_ label: String) -> XCUIElement? {
        let text = app.descendants(matching: .any)[label].firstMatch
        guard text.waitForExistence(timeout: 5) else { return nil }
        let row = text.frame.midY
        return app.switches.allElementsBoundByIndex.first { abs($0.frame.midY - row) < 60 }
    }

    /// Drags on SpringBoard from one point to another, in fractions of the screen.
    func drag(from start: CGVector, to end: CGVector) {
        let from = springboard.coordinate(withNormalizedOffset: start)
        from.press(forDuration: 0.1, thenDragTo: springboard.coordinate(withNormalizedOffset: end))
    }

    /// The element labelled [label], whatever its type.
    func labelled(_ label: String) -> XCUIElement {
        app.descendants(matching: .any)[label].firstMatch
    }

    /// The first element whose label starts with [text], such as a tappable row, whose label Compose may make of all
    /// the texts in it.
    func starting(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch
    }

    /// What the row of the element labelled [name], or whose label starts with it, shows: its label and the texts
    /// beside it, joined by " | ". Compose may merge a tappable row into one label, or keep its texts apart.
    func row(_ name: String) -> String {
        let anchor = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", name, name)).firstMatch
        guard anchor.waitForExistence(timeout: 5) else { return "" }
        let middle = anchor.frame.midY
        let beside = app.staticTexts.allElementsBoundByIndex.filter { abs($0.frame.midY - middle) < 24 }.map { $0.label }
        return ([anchor.label] + beside).joined(separator: " | ")
    }

    /// Empties [field] and types [text] into it. The tap goes left of the middle, past a short entry and clear of a
    /// button at the field's end, so that the cursor ends up after what is there.
    func replace(_ field: XCUIElement, with text: String) {
        field.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.5)).tap()
        sleep(1)
        keyboardTip()
        let old = (field.value as? String) ?? ""
        app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count + 2) + text)
    }

    /// Puts [text] on the clipboard and pastes it into the empty [field] through the field's own menu, as a person pastes
    /// from Notes: a tap, a long press, then Paste. Saves the menu under [step].
    func paste(_ text: String, into field: XCUIElement, step: String) {
        UIPasteboard.general.string = text
        field.tap()
        sleep(1)
        keyboardTip()
        field.press(forDuration: 1.2)
        sleep(1)
        shot("\(step)-menu")
        tapFirst(["Paste"], in: app, step: "\(step)-paste")
        sleep(1)
    }

    /// Drags the keypad screen's form up until [element] shows above the keypad, at most [times] times, and says whether
    /// it does. Slowly and from the form's right edge, where no tile takes the touch: step 1's spike found that a swipe
    /// doesn't move the form. [found] is called after each drag, for what only shows while it is on screen.
    @discardableResult
    func bringAboveKeypad(_ element: XCUIElement?, times: Int = 6, found: () -> Void = {}) -> Bool {
        let keypadTop = app.buttons["7"].frame.minY
        let edge = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: app.frame.width - 8, dy: 0))
        func shown() -> Bool {
            guard let element = element else { return false }
            return element.exists && element.isHittable && element.frame.maxY < keypadTop
        }
        found()
        var drags = 0
        while !shown() && drags < times {
            edge.withOffset(CGVector(dx: 0, dy: keypadTop - 24))
                .press(forDuration: 0.1, thenDragTo: edge.withOffset(CGVector(dx: 0, dy: 160)), withVelocity: .slow, thenHoldForDuration: 0.3)
            drags += 1
            found()
        }
        return shown()
    }

    /// Closes the tip a keyboard shows in place of its keys the first time it comes up on a new simulator, about
    /// sliding to type, when it shows.
    func keyboardTip() {
        let tip = app.buttons["Continue"]
        if tip.waitForExistence(timeout: 3) && tip.isHittable { tip.tap() }
    }

    /// Launches Tasca with Italy's dates and numbers: the decimal pad's key is then ",", and dates are written in
    /// Italian. The language stays English, as Tasca's texts and iOS's own Paste are.
    func launchInItaly() {
        app.launchArguments = ["-AppleLocale", "it_IT"]
        app.launch()
        allow()
    }

    /// A date [days] days before today, written as Italy writes [format].
    func italian(_ format: String, daysAgo days: Int = 0) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "it_IT")
        formatter.dateFormat = format
        return formatter.string(from: Calendar.current.date(byAdding: .day, value: -days, to: Date())!)
    }
}
