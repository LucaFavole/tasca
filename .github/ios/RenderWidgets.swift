import SwiftUI
import UIKit
import WidgetKit

/// Draws the widgets' SwiftUI views to PNGs from a widget.json, because the simulator offers no command to add a widget
/// to the Home Screen. It fails if the widgets' Decodable types cannot read the file the app wrote. It runs inside the
/// iOS simulator: on macOS, ImageRenderer draws SwiftUI's Link as a placeholder. Usage: render-widgets <widget.json> <folder> [<widget.json written with amounts hidden>]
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
        let breakdown = try JSONDecoder().decode(BreakdownSnapshot.self, from: data)
        guard breakdown.breakdown != nil else { throw RenderError(name: "widget.json has no breakdown") }
        let worth = try JSONDecoder().decode(NetWorthSnapshot.self, from: data)
        guard let written = worth.netWorthChart else { throw RenderError(name: "widget.json has no netWorthChart") }
        print("decoded \(balance.accounts.count) accounts, \(recent.recent.count) recent rows, the breakdown donuts and \(written.values.count) net worth days")

        func draw(_ view: some View, _ name: String) throws -> UIImage {
            let renderer = ImageRenderer(content: view.environment(\.colorScheme, .dark))
            renderer.scale = 2
            guard let image = renderer.uiImage else { throw RenderError(name: name) }
            return image
        }

        /// Saves `name`.png as a full-colour Home Screen shows the widget, and accented/`name`.png as a Clear or Tinted
        /// one does: drawn in accented mode without its background, then painted white keeping only each pixel's
        /// opacity, here on grey in place of the glass.
        func save(_ view: some View, _ size: CGSize, _ name: String) throws {
            let widget = view.padding(16).frame(width: size.width, height: size.height)
            // A widget's container background shows only on the Home Screen, so the frame paints it here.
            let full = try draw(widget.background(Color.tascaBackground).clipShape(RoundedRectangle(cornerRadius: 22)), name)
            let content = try draw(widget.environment(\.widgetRenderingMode, .accented), name)
            let accented = try draw(
                Image(uiImage: content)
                    .renderingMode(.template)
                    .resizable()
                    .frame(width: size.width, height: size.height)
                    .foregroundStyle(.white)
                    .background(Color(white: 0.3))
                    .clipShape(RoundedRectangle(cornerRadius: 22)),
                name
            )
            for (image, path) in [(full, "\(name).png"), (accented, "accented/\(name).png")] {
                guard let png = image.pngData() else { throw RenderError(name: path) }
                try png.write(to: folder.appendingPathComponent(path))
            }
            print("rendered \(name)")
        }

        let figures: [(String, BalanceFigure?)] = [("default", nil), ("total", .total), ("net-worth", .netWorth)]
        for (name, figure) in figures {
            for (family, size) in [("small", small), ("medium", medium)] {
                try save(BalanceView(entry: BalanceEntry(date: .now, snapshot: balance, account: figure)), size, "balance-\(name)-\(family)")
            }
        }
        try save(BalanceView(entry: BalanceEntry(date: .now, snapshot: nil, account: nil)), small, "balance-before-first-launch")
        // A long made-up amount at the default, the largest and the largest accessibility text, and at the largest in an
        // iPhone SE's small widget, 148 points: it must shrink to fit, not end in "…". The short balance must still grow.
        let long = BalanceSnapshot(
            defaultId: 1,
            accounts: [BalanceSnapshot.Account(id: 1, name: "Main", amount: "−123.456,78\u{A0}€", amountCents: -12_345_678)],
            total: BalanceSnapshot.sample.total,
            netWorth: BalanceSnapshot.sample.netWorth,
            hidden: false
        )
        let texts: [(String, DynamicTypeSize)] = [("default", .large), ("largest", .xxxLarge), ("largest-accessibility", .accessibility5)]
        for (name, text) in texts {
            let view = BalanceView(entry: BalanceEntry(date: .now, snapshot: long, account: nil)).environment(\.dynamicTypeSize, text)
            try save(view, small, "balance-long-small-\(name)-text")
        }
        let largest = BalanceView(entry: BalanceEntry(date: .now, snapshot: long, account: nil)).environment(\.dynamicTypeSize, .accessibility5)
        try save(largest, CGSize(width: 148, height: 148), "balance-long-small-se-largest-accessibility-text")
        let short = BalanceView(entry: BalanceEntry(date: .now, snapshot: balance, account: nil)).environment(\.dynamicTypeSize, .accessibility5)
        try save(short, small, "balance-default-small-largest-accessibility-text")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: recent)), medium, "recent-medium")
        // The same file drawn at the midnight after the day it was written, as the widget's timeline does without the
        // app: the expense of that day reads Yesterday.
        let isoDay = DateFormatter()
        isoDay.locale = Locale(identifier: "en_US_POSIX")
        isoDay.calendar = Calendar(identifier: .gregorian)
        isoDay.timeZone = .current
        isoDay.dateFormat = "yyyy-MM-dd"
        guard let writtenOn = recent.days?.first.flatMap(isoDay.date(from:)) else { throw RenderError(name: "widget.json has no days") }
        let nextDay = RecentEntry(date: Calendar.current.date(byAdding: .day, value: 1, to: writtenOn)!, snapshot: recent)
        guard let first = recent.recent.first, first.line(on: nextDay.day, days: recent.days) == "Main · Yesterday" else {
            throw RenderError(name: "recent-next-day: the first row does not read Main · Yesterday")
        }
        try save(RecentView(entry: nextDay), medium, "recent-next-day")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: .sample)), medium, "recent-sample-medium")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: RecentSnapshot(recent: []))), medium, "recent-empty")
        try save(RecentView(entry: RecentEntry(date: .now, snapshot: nil)), medium, "recent-before-first-launch")
        try save(QuickAddView(), small, "quick-add")
        try save(TypingView(), medium, "typing-medium")

        // The breakdown widget: what the app wrote, which on this install is a message, then made-up donuts, then a file from before the widget.
        let charts: [(String, BreakdownChoice)] = [("regions", .regions), ("sectors", .sectors), ("sizes", .sizes)]
        for (name, chart) in charts {
            try save(BreakdownView(entry: BreakdownEntry(date: .now, snapshot: breakdown, chart: chart)), small, "breakdown-\(name)-as-written-small")
            for (family, size) in [("small", small), ("medium", medium)] {
                try save(BreakdownView(entry: BreakdownEntry(date: .now, snapshot: .sample, chart: chart)), size, "breakdown-\(name)-sample-\(family)")
            }
        }
        let old = try JSONDecoder().decode(BreakdownSnapshot.self, from: Data(#"{"hidden": false}"#.utf8))
        try save(BreakdownView(entry: BreakdownEntry(date: .now, snapshot: old, chart: .regions)), small, "breakdown-file-from-before-the-widget")
        try save(BreakdownView(entry: BreakdownEntry(date: .now, snapshot: nil, chart: .sectors)), medium, "breakdown-before-first-launch")

        // The net worth widget: what the app wrote, then made-up lines: a year, five years with the first two missing,
        // amounts hidden, a single day, a long amount at the largest accessibility text, and the messages.
        for (family, size) in [("small", small), ("medium", medium)] {
            try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: worth)), size, "net-worth-as-written-\(family)")
            try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: .sample)), size, "net-worth-sample-\(family)")
        }
        func madeUp(_ range: String, x: [Double], values: [Int64], amount: String = "45.900,70\u{A0}€", hidden: Bool = false, message: String? = nil) -> NetWorthSnapshot {
            let step: Int64 = 500_000
            let low: Int64? = values.min().map { (cents: Int64) -> Int64 in cents / step * step }
            let high: Int64? = values.max().map { (cents: Int64) -> Int64 in (cents + step - 1) / step * step }
            func label(_ cents: Int64?) -> String? {
                guard let cents else { return nil }
                return "\(cents / 100_000).000\u{A0}€"
            }
            let chart = NetWorthSnapshot.Chart(
                range: range, message: message, x: x, values: values, low: low, high: high,
                lowLabel: hidden ? nil : label(low), highLabel: hidden ? nil : label(high),
                description: "Made-up net worth", color: "#8B7CFF"
            )
            return NetWorthSnapshot(netWorth: BalanceSnapshot.Amount(amount: hidden ? "****\u{A0}€" : amount, amountCents: 4_590_070), netWorthChart: chart, hidden: hidden)
        }
        let fiveYears: [Double] = (0...60).map { (day: Int) -> Double in 0.4 + 0.6 * Double(day) / 60 }
        let rising: [Int64] = (0...60).map { (day: Int) -> Int64 in
            let wave: Int64 = Int64(day % 7) * 40_000
            return 2_400_000 + Int64(day) * 36_000 + wave
        }
        for (family, size) in [("small", small), ("medium", medium)] {
            try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: madeUp("5Y", x: fiveYears, values: rising))), size, "net-worth-5y-partway-\(family)")
            try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: madeUp("5Y", x: fiveYears, values: rising, hidden: true))), size, "net-worth-hidden-\(family)")
        }
        try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: madeUp("All", x: [1], values: [4_590_070]))), medium, "net-worth-one-day-medium")
        let longWorth = madeUp("5Y", x: fiveYears, values: rising, amount: "1.234.567,89\u{A0}€")
        try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: longWorth)).environment(\.dynamicTypeSize, .accessibility5), small, "net-worth-long-small-largest-accessibility-text")
        try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: longWorth)).environment(\.dynamicTypeSize, .accessibility5), medium, "net-worth-long-medium-largest-accessibility-text")
        try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: madeUp("All", x: [], values: [], message: "No days recorded yet"))), small, "net-worth-no-days-small")
        let before = try JSONDecoder().decode(NetWorthSnapshot.self, from: Data(#"{"hidden": false}"#.utf8))
        try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: before)), small, "net-worth-file-from-before-the-widget")
        try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: nil)), medium, "net-worth-before-first-launch")

        // The balance widget from the file the app wrote while amounts were hidden, when there is one.
        if CommandLine.arguments.count > 3 {
            let hiddenData = try Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[3]))
            let hidden = try JSONDecoder().decode(BalanceSnapshot.self, from: hiddenData)
            let rows = try JSONDecoder().decode(RecentSnapshot.self, from: hiddenData)
            for (name, figure) in figures {
                try save(BalanceView(entry: BalanceEntry(date: .now, snapshot: hidden, account: figure)), small, "balance-hidden-\(name)-small")
            }
            try save(RecentView(entry: RecentEntry(date: .now, snapshot: rows)), medium, "recent-with-amounts-hidden-medium")
            let worthHidden = try JSONDecoder().decode(NetWorthSnapshot.self, from: hiddenData)
            try save(NetWorthView(entry: NetWorthEntry(date: .now, snapshot: worthHidden)), medium, "net-worth-with-amounts-hidden-medium")
        }
    }
}

struct RenderError: Error {
    let name: String
}
