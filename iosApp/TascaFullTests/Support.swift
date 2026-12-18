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

    /// Swipes [target] up until [element] can be tapped, at most [times] times, then waits for the list to stop.
    func scroll(to element: XCUIElement, in target: XCUIApplication, times: Int = 8) {
        var left = times
        while !(element.exists && element.isHittable) && left > 0 {
            target.swipeUp()
            left -= 1
        }
        if left < times && element.exists { settle(element) }
    }

    /// Waits up to [timeout] seconds for [element] to stop moving. A list still gliding after a swipe takes a tap as
    /// "stop" and passes nothing on: run 3 lost the reminder switch's tap that way.
    func settle(_ element: XCUIElement, timeout: TimeInterval = 5) {
        let deadline = Date().addingTimeInterval(timeout)
        var last = element.frame
        while Date() < deadline {
            Thread.sleep(forTimeInterval: 0.3)
            let now = element.frame
            if now == last { return }
            last = now
        }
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
}
