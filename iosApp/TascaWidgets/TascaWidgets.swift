import SwiftUI
import WidgetKit

extension Color {
    static let tascaBackground = Color(red: 34 / 255, green: 30 / 255, blue: 58 / 255, opacity: 0.9)
    static let tascaGreen = Color(red: 61 / 255, green: 220 / 255, blue: 151 / 255)
    static let tascaRed = Color(red: 1, green: 107 / 255, blue: 107 / 255)
    static let tascaOrange = Color(red: 1, green: 138 / 255, blue: 101 / 255)
    static let tascaPurple = Color(red: 139 / 255, green: 124 / 255, blue: 1)
    static let tascaMuted = Color.white.opacity(0.7)

    /// A colour widget.json writes as "#RRGGBB"; grey when the text is anything else.
    init(hex: String) {
        guard hex.count == 7, hex.hasPrefix("#"), let rgb = UInt32(hex.dropFirst(), radix: 16) else {
            self = .gray
            return
        }
        self.init(red: Double((rgb >> 16) & 0xFF) / 255, green: Double((rgb >> 8) & 0xFF) / 255, blue: Double(rgb & 0xFF) / 255)
    }
}

/// `widget.json`, which the Kotlin app writes to the App Group after every change. Its `updated` field is not read.
enum WidgetFile {
    static func decode<T: Decodable>(_ type: T.Type) -> T? {
        guard let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.app.tasca"),
              let data = try? Data(contentsOf: folder.appendingPathComponent("widget.json"))
        else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }
}
