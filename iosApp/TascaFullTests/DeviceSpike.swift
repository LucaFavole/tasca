import UIKit
import XCTest

/// Step 1's spike for the simulator's settings and devices. The workflow runs each class on its own, around what it
/// changes from outside: a virtual microphone, a screen recording, dark mode, the largest text, Reduce Motion.

/// Reduce Motion, turned on and off in the Settings app; or written by the workflow with `defaults`, then read here.
final class ReduceMotionSpike: TascaTestCase {
    private let settings = XCUIApplication(bundleIdentifier: "com.apple.Preferences")

    func testTurnOnInSettings() { reduceMotion(true) }

    func testTurnOffInSettings() { reduceMotion(false) }

    func testSeenByTheRunner() {
        note("reduce-motion-defaults", "isReduceMotionEnabled in the test runner: \(UIAccessibility.isReduceMotionEnabled)")
        XCTAssertTrue(UIAccessibility.isReduceMotionEnabled, "the setting written with defaults is on")
    }

    private func reduceMotion(_ on: Bool) {
        settings.launch()
        let accessibility = settings.descendants(matching: .any)["Accessibility"].firstMatch
        scroll(to: accessibility, in: settings)
        accessibility.tap()
        tapFirst(["Motion"], in: settings, step: "reduce-motion-row")
        let toggle = settings.switches["Reduce Motion"]
        guard toggle.waitForExistence(timeout: 5) else {
            tree("reduce-motion-no-switch", of: settings)
            XCTFail("Settings › Accessibility › Motion has no Reduce Motion switch")
            return
        }
        // The switch sits at the row's right end; a tap in the middle of the row may not reach it.
        if (toggle.value as? String) != (on ? "1" : "0") {
            toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
        }
        sleep(1)
        shot("reduce-motion-\(on ? "on" : "off")")
        note("reduce-motion-\(on ? "on" : "off")", "switch: \(toggle.value ?? "none"); isReduceMotionEnabled in the test runner: \(UIAccessibility.isReduceMotionEnabled)")
        XCTAssertEqual(UIAccessibility.isReduceMotionEnabled, on, "the test runner sees Reduce Motion \(on ? "on" : "off")")
        settings.terminate()
    }
}

/// Taps from tab to tab while the workflow records the screen, and saves when each tap began, so that a script can
/// count the frames that change after it: with motion and with Reduce Motion.
final class MotionSpike: TascaTestCase {
    func testTabs() {
        app.launch()
        allow()
        sleep(3)
        var marks: [[String: Any]] = []
        for tab in ["Accounts", "Stats", "Investments", "Home"] {
            guard let element = first([tab], in: app) else { continue }
            marks.append(["label": tab, "time": Date().timeIntervalSince1970])
            element.tap()
            // As long as frames.swift looks after each tap, so that one tap's window holds no other.
            sleep(4)
        }
        let json = try? JSONSerialization.data(withJSONObject: marks)
        note("motion-marks", json.flatMap { String(data: $0, encoding: .utf8) } ?? "[]")
        shot("motion-end")
    }
}

/// Home, the tabs and the keypad, for the workflow to run in dark mode and at the largest text, with what Vision
/// reads on the keypad.
final class VariantSpike: TascaTestCase {
    func testScreens() {
        app.launch()
        allow()
        sleep(2)
        shot("home")
        for tab in ["Accounts", "Stats", "Investments"] {
            tapFirst([tab], in: app, step: "variant-\(tab.lowercased())", mustFind: false)
            sleep(1)
            shot(tab.lowercased())
        }
        follow("tasca://add")
        sleep(1)
        let screen = XCUIScreen.main.screenshot()
        shot("keypad")
        note("keypad-vision", read(screen.image).joined(separator: "\n"))
        tree("keypad-tree")
    }
}

/// The workflow plays "3 euro e 50 caffè", in an Italian voice, into a virtual microphone over and over while this
/// runs. Voice entry must hear it.
final class VoiceSpike: TascaTestCase {
    func testHearsThePhrase() {
        app.launch()
        allow()
        follow("tasca://voice")
        allow()
        allow()
        var heard = false
        for second in stride(from: 0, to: 45, by: 3) {
            shot("voice-\(second)")
            if containing("3,50", in: app).exists {
                heard = true
                break
            }
            sleep(3)
        }
        tree("voice-end")
        XCTAssertTrue(heard, "the keypad shows 3,50 € from the phrase")
    }
}

/// Run last, as a press of an unknown button may stop the test runner.
final class ZActionButtonSpike: TascaTestCase {
    func test1SettingsHasActionButton() {
        let settings = XCUIApplication(bundleIdentifier: "com.apple.Preferences")
        settings.launch()
        let row = settings.descendants(matching: .any)["Action Button"].firstMatch
        scroll(to: row, in: settings)
        shot("action-button-settings")
        tree("action-button-settings-tree", of: settings)
        guard row.exists else {
            XCTFail("Settings has no Action Button")
            return
        }
        row.tap()
        sleep(2)
        shot("action-button-page")
        tree("action-button-page-tree", of: settings)
    }

    /// XCUIDevice.Button has home, and the volume buttons on a device only; 4 is a guess at the Action button.
    func test2PressTheActionButton() {
        XCUIDevice.shared.press(.home)
        guard let action = XCUIDevice.Button(rawValue: 4) else {
            XCTFail("no button 4")
            return
        }
        XCUIDevice.shared.press(action)
        sleep(2)
        shot("action-button-pressed")
        tree("action-button-pressed-tree", of: springboard)
    }
}
