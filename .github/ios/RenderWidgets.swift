import SwiftUI
import WidgetKit
#if canImport(UIKit)
import UIKit
#else
import AppKit
#endif

/// Draws the widgets' SwiftUI views to PNGs from a widget.json, because the simulator offers no command to add a widget
/// to the Home Screen. It also proves that the widgets' Decodable types read the file the app wrote. The workflow runs
/// it inside the iOS simulator, where SwiftUI draws Link; on macOS ImageRenderer leaves Link as a placeholder.
/// Usage: render-widgets <widget.json> <folder>
@main
struct RenderWidgets {
    static let small = CGSize(width: 170, height: 170)
    static let medium = CGSize(width: 364, height: 170)

    @MainActor
    static func main() throws {
        let data = try Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[1]))
        let folder = URL(fileURLWithPath: CommandLine.arguments[2])
        let balance = try JSONDecoder().decode(BalanceSnapshot.self, from: data)
        let recent = try JSONDecoder().decode(RecentSnapshot.self, from: data)
        print("decoded \(balance.accounts.count) accounts and \(recent.recent.count) recent rows")

        func save(_ view: some View, _ size: CGSize, _ name: String) throws {
            // A widget's container background shows only on the Home Screen, so the frame paints it here.
            let framed = view
                .padding(16)
                .frame(width: size.width, height: size.height)
                .background(Color.tascaBackground)
                .clipShape(RoundedRectangle(cornerRadius: 22))
                .environment(\.colorScheme, .dark)
            let renderer = ImageRenderer(content: framed)
            renderer.scale = 2
            #if canImport(UIKit)
            let png = renderer.uiImage?.pngData()
            #else
            let png = renderer.cgImage.flatMap { NSBitmapImageRep(cgImage: $0).representation(using: .png, properties: [:]) }
            #endif
            guard let png else { throw RenderError(name: name) }
            try png.write(to: folder.appendingPathComponent("\(name).png"))
            print("rendered \(name)")
        }

        let figures: [(String, BalanceFigure?)] = [("default", nil), ("total", .total), ("net-worth", .netWorth)]
        for (name, figure) in figures {
            for (family, size) in [("small", small), ("medium", medium)] {
                try save(BalanceView(entry: BalanceEntry(date: .now, snapshot: balance, account: figure)), size, "balance-\(name)-\(family)")
            }
        }
        try save(BalanceView(entry: BalanceEntry(date: .now, snapshot: nil, account: nil)), small, "balance-before-first-launch")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: recent)), medium, "recent-medium")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: RecentSnapshot(recent: []))), medium, "recent-empty")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: nil)), medium, "recent-before-first-launch")
        try save(QuickAddView(), small, "quick-add")
    }
}

struct RenderError: Error {
    let name: String
}
