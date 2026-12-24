import SwiftUI
import WidgetKit

/// The recent activity widget's part of `widget.json`: the latest transactions, newest first, with Android's row texts.
/// Each row's line under its name is written for the day written and the days after it, as `days` lists them, since
/// the widget draws its coming days ahead and "Today" turns into "Yesterday" at midnight.
struct RecentSnapshot: Decodable {
    struct Row: Decodable, Identifiable {
        let id: Int64
        let name: String
        /// The line as read on the day written: "Main · Today".
        let detail: String
        /// The line as read on each of `days`; nil in a file written before there were any.
        var details: [String]? = nil
        let amount: String
        /// "EXPENSE", "INCOME" or "TRANSFER".
        let kind: String

        var color: Color {
            switch kind {
            case "EXPENSE": .tascaRed
            case "INCOME": .tascaGreen
            default: .white
            }
        }

        var url: URL { URL(string: "tasca://txn/\(id)")! }

        /// The line as read on `day`, "2026-12-24": its own text while `days` lists it, the last one after them.
        func line(on day: String, days: [String]?) -> String {
            guard let details, let days, details.count == days.count, let last = details.last else { return detail }
            if let i = days.firstIndex(of: day) { return details[i] }
            return day < days[0] ? details[0] : last
        }
    }

    let recent: [Row]
    /// The days the rows' lines are written for, as yyyy-MM-dd; nil in a file written before there were any.
    var days: [String]? = nil

    static let sample = RecentSnapshot(recent: [
        Row(id: 1, name: "Pizza", detail: "Main · Today", amount: "−8,50 €", kind: "EXPENSE"),
        Row(id: 2, name: "Stipendio", detail: "Main · Yesterday", amount: "+1.500,00 €", kind: "INCOME"),
    ])

    static func load() -> RecentSnapshot? { WidgetFile.decode(RecentSnapshot.self) }
}

struct RecentEntry: TimelineEntry {
    let date: Date
    /// Nil before the app has written widget.json.
    let snapshot: RecentSnapshot?

    /// The day the entry shows, as widget.json lists days: "2026-12-24", on the phone's clock.
    var day: String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
    }
}

/// The app reloads this widget after every change. Until then the timeline shows now and each of the next three
/// midnights, so a row's "Today" turns into "Yesterday" on its own; the widget.json days end there.
struct RecentProvider: TimelineProvider {
    func placeholder(in context: Context) -> RecentEntry {
        RecentEntry(date: .now, snapshot: .sample)
    }

    func getSnapshot(in context: Context, completion: @escaping (RecentEntry) -> Void) {
        completion(RecentEntry(date: .now, snapshot: RecentSnapshot.load() ?? .sample))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<RecentEntry>) -> Void) {
        let snapshot = RecentSnapshot.load()
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let today = calendar.startOfDay(for: .now)
        let midnights = (1...3).compactMap { calendar.date(byAdding: .day, value: $0, to: today) }
        let entries = [RecentEntry(date: .now, snapshot: snapshot)] + midnights.map { RecentEntry(date: $0, snapshot: snapshot) }
        completion(Timeline(entries: entries, policy: .never))
    }
}

/// Android's widget scrolls through 30 rows; WidgetKit cannot scroll, so the large size shows the 6 the app writes.
struct RecentView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let entry: RecentEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Link(destination: TascaLink.open.url) {
                Text("Recent activity")
                    .font(.caption)
                    .foregroundStyle(Color.tascaMuted)
            }
            if let rows = entry.snapshot?.recent, !rows.isEmpty {
                // Keyed by transaction, a new one slides in at the top, pushing the others down, and the row pushed off
                // the bottom leaves downwards. With Reduce Motion on, rows are keyed by their place instead, so each
                // place crossfades to its new transaction and nothing moves.
                let keyed = rows.prefix(family == .systemLarge ? 6 : 3).enumerated().map { place, row in
                    (key: reduceMotion ? Int64(place) : row.id, row: row)
                }
                ForEach(keyed, id: \.key) { _, row in
                    Link(destination: row.url) {
                        HStack {
                            VStack(alignment: .leading, spacing: 0) {
                                Text(row.name)
                                    .font(.subheadline)
                                    .foregroundStyle(.white)
                                Text(row.line(on: entry.day, days: entry.snapshot?.days))
                                    .font(.caption2)
                                    .foregroundStyle(Color.tascaMuted)
                            }
                            Spacer()
                            Text(row.amount)
                                .font(.subheadline.bold())
                                .foregroundStyle(row.color)
                                .widgetAccentable()
                        }
                        .lineLimit(1)
                    }
                    .transition(reduceMotion ? AnyTransition.opacity : .push(from: .top))
                }
            } else {
                Text(entry.snapshot == nil ? "Open Tasca once" : "No transactions yet")
                    .font(.caption)
                    .foregroundStyle(Color.tascaMuted)
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .containerBackground(for: .widget) { Color.tascaBackground }
        .widgetURL(TascaLink.open.url)
    }
}

struct RecentWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "RecentWidget", provider: RecentProvider()) { entry in
            RecentView(entry: entry)
        }
        .configurationDisplayName("Recent activity")
        .description("Your latest transactions; tap one to open it")
        .supportedFamilies([.systemMedium, .systemLarge])
    }
}
