import AppIntents
import SwiftUI
import WidgetKit

/// The breakdown widget's part of `widget.json`: the three donuts of Investments › Breakdown, as Android's breakdown
/// widgets draw them. They hold percents and angles and no amounts, so Hide amounts does not change them.
struct BreakdownSnapshot: Decodable {
    struct Part: Decodable, Identifiable {
        let label: String
        /// The name that fits in the donut's hole, such as "N. America".
        let shortLabel: String
        let percent: String
        /// Degrees clockwise from 3 o'clock, as the Kotlin side works them out for both phones.
        let start: Double
        let sweep: Double
        /// "#RRGGBB", from the app's colour theme.
        let color: String

        var id: String { label }
    }

    struct Donut: Decodable {
        let title: String
        /// Why there is no donut, such as "No investments yet"; nil when `parts` has the donut.
        let message: String?
        let parts: [Part]
    }

    struct Charts: Decodable {
        let regions: Donut
        let sectors: Donut
        let sizes: Donut
    }

    /// Missing in a file written before the app had this widget.
    let breakdown: Charts?

    func donut(_ chart: BreakdownChoice) -> Donut? {
        switch chart {
        case .regions: return breakdown?.regions
        case .sectors: return breakdown?.sectors
        case .sizes: return breakdown?.sizes
        }
    }

    static func load() -> BreakdownSnapshot? { WidgetFile.decode(BreakdownSnapshot.self) }

    /// Made-up donuts for the widget gallery.
    static let sample: BreakdownSnapshot = {
        let regions = Donut(title: "Regions", message: nil, parts: [
            Part(label: "North America", shortLabel: "N. America", percent: "62,0%", start: -89, sweep: 221.2, color: "#338CED"),
            Part(label: "Europe", shortLabel: "Europe", percent: "18,0%", start: 134.2, sweep: 62.8, color: "#E76624"),
            Part(label: "Emerging markets", shortLabel: "Emerging", percent: "11,0%", start: 199, sweep: 37.6, color: "#00A888"),
            Part(label: "Japan", shortLabel: "Japan", percent: "6,0%", start: 238.6, sweep: 19.6, color: "#D28E05"),
            Part(label: "Other or no data", shortLabel: "Other", percent: "3,0%", start: 260.2, sweep: 8.8, color: "#7F8096"),
        ])
        let sectors = Donut(title: "Sectors", message: nil, parts: [
            Part(label: "Technology", shortLabel: "Technology", percent: "30,0%", start: -89, sweep: 106, color: "#338CED"),
            Part(label: "Financial services", shortLabel: "Financials", percent: "20,0%", start: 19, sweep: 70, color: "#E76624"),
            Part(label: "Healthcare", shortLabel: "Healthcare", percent: "15,0%", start: 91, sweep: 52, color: "#00A888"),
            Part(label: "Consumer cyclical", shortLabel: "Cons. cyclical", percent: "10,0%", start: 145, sweep: 34, color: "#D28E05"),
            Part(label: "Industrials", shortLabel: "Industrials", percent: "10,0%", start: 181, sweep: 34, color: "#E24D8B"),
            Part(label: "Other sectors", shortLabel: "Others", percent: "15,0%", start: 217, sweep: 52, color: "#B3B4C8"),
        ])
        let sizes = Donut(title: "Company size", message: nil, parts: [
            Part(label: "Large cap", shortLabel: "Large cap", percent: "85,0%", start: -89, sweep: 304, color: "#338CED"),
            Part(label: "Mid cap", shortLabel: "Mid cap", percent: "15,0%", start: 217, sweep: 52, color: "#E76624"),
        ])
        return BreakdownSnapshot(breakdown: Charts(regions: regions, sectors: sectors, sizes: sizes))
    }()
}

/// The donut one breakdown widget shows. Android has a widget for each; here one widget is set to one of them.
enum BreakdownChoice: String, AppEnum {
    case regions, sectors, sizes

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Chart"
    static let caseDisplayRepresentations: [BreakdownChoice: DisplayRepresentation] = [
        .regions: "Regions",
        .sectors: "Sectors",
        .sizes: "Company size",
    ]

    /// The title before the app has written the donuts; afterwards the file brings it.
    var title: String {
        switch self {
        case .regions: return "Regions"
        case .sectors: return "Sectors"
        case .sizes: return "Company size"
        }
    }

    /// Opens Investments › Breakdown with this donut large.
    var url: URL { URL(string: "tasca://breakdown/\(rawValue)")! }
}

struct BreakdownWidgetIntent: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Investment breakdown"
    static let description = IntentDescription("Pick Regions, Sectors or Company size.")

    @Parameter(title: "Chart", default: .regions)
    var chart: BreakdownChoice
}

struct BreakdownEntry: TimelineEntry {
    let date: Date
    /// Nil before the app has written widget.json.
    let snapshot: BreakdownSnapshot?
    let chart: BreakdownChoice
}

/// The app reloads this widget after every change, so the timeline holds one entry and never asks for more.
struct BreakdownProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> BreakdownEntry {
        BreakdownEntry(date: .now, snapshot: .sample, chart: .regions)
    }

    func snapshot(for configuration: BreakdownWidgetIntent, in context: Context) async -> BreakdownEntry {
        let stored = BreakdownSnapshot.load()
        // The widget gallery shows a made-up donut until there is a real one to show.
        let drawn = stored?.donut(configuration.chart)?.parts.isEmpty == false
        return BreakdownEntry(date: .now, snapshot: context.isPreview && !drawn ? .sample : stored, chart: configuration.chart)
    }

    func timeline(for configuration: BreakdownWidgetIntent, in context: Context) async -> Timeline<BreakdownEntry> {
        Timeline(entries: [BreakdownEntry(date: .now, snapshot: BreakdownSnapshot.load(), chart: configuration.chart)], policy: .never)
    }
}

/// The donut alone while the widget is small, as Android's is placed by default, and with its legend when it is wide.
struct BreakdownView: View {
    let entry: BreakdownEntry

    var body: some View {
        let donut = entry.snapshot?.donut(entry.chart)
        VStack(alignment: .leading, spacing: 6) {
            Text(donut?.title ?? entry.chart.title)
                .font(.caption)
                .foregroundStyle(Color.tascaMuted)
                .lineLimit(1)
            if let donut, donut.message == nil, !donut.parts.isEmpty {
                GeometryReader { room in
                    if room.size.width < 250 {
                        DonutView(parts: donut.parts)
                    } else {
                        HStack(spacing: 14) {
                            DonutView(parts: donut.parts)
                                .frame(width: room.size.height)
                            // As many rows as fit, the largest parts first.
                            ViewThatFits(in: .vertical) {
                                LegendView(parts: donut.parts, rows: 7)
                                LegendView(parts: donut.parts, rows: 5)
                                LegendView(parts: donut.parts, rows: 3)
                            }
                        }
                    }
                }
            } else {
                // A file from before this widget has no donuts until the updated app is opened once.
                Text(donut?.message ?? "Open Tasca once")
                    .font(.caption)
                    .foregroundStyle(Color.tascaMuted)
                Spacer(minLength: 0)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .containerBackground(for: .widget) { Color.tascaBackground }
        .widgetURL(entry.chart.url)
    }
}

extension BreakdownSnapshot.Part {
    /// The part's colour. Clear and Tinted Home Screens draw widgets in accented mode, which paints everything white and
    /// keeps only its opacity, so there the `count` parts fade evenly in the legend's order, `rank` 0 first: the named
    /// parts, largest first, then the merged rest and No data, which are faintest.
    func shade(rank: Int, of count: Int, _ mode: WidgetRenderingMode) -> Color {
        mode == .accented ? .white.opacity(1 - 0.7 * Double(rank) / Double(max(count - 1, 1))) : Color(hex: color)
    }
}

/// One arc per part, with the largest part's percent and short name in the hole.
struct DonutView: View {
    @Environment(\.widgetRenderingMode) private var renderingMode
    let parts: [BreakdownSnapshot.Part]

    var body: some View {
        GeometryReader { room in
            let side = min(room.size.width, room.size.height)
            let ring = side * 0.13
            ZStack {
                ForEach(Array(parts.enumerated()), id: \.element.id) { rank, part in
                    // A trimmed circle starts at 3 o'clock and runs clockwise, as the angles in the file do.
                    Circle()
                        .trim(from: 0, to: part.sweep / 360)
                        .stroke(part.shade(rank: rank, of: parts.count, renderingMode), style: StrokeStyle(lineWidth: ring, lineCap: .butt))
                        .rotationEffect(.degrees(part.start))
                        .padding(ring / 2)
                        .widgetAccentable()
                }
                if let largest = parts.first {
                    VStack(spacing: 0) {
                        Text(largest.percent)
                            .font(.headline)
                            .foregroundStyle(.white)
                            .rollingDigits(largest.sweep)
                            .widgetAccentable()
                        Text(largest.shortLabel)
                            .font(.caption2)
                            .foregroundStyle(Color.tascaMuted)
                    }
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .frame(width: side - ring * 3)
                }
            }
            .frame(width: side, height: side)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(parts.map { "\($0.label) \($0.percent)" }.joined(separator: ", "))
    }
}

/// A row per part: its colour, its full name and its percent, as the legend of Android's wide widget.
struct LegendView: View {
    @Environment(\.widgetRenderingMode) private var renderingMode
    let parts: [BreakdownSnapshot.Part]
    let rows: Int

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            ForEach(Array(parts.prefix(rows).enumerated()), id: \.element.id) { rank, part in
                HStack(spacing: 6) {
                    Circle()
                        .fill(part.shade(rank: rank, of: parts.count, renderingMode))
                        .frame(width: 8, height: 8)
                        .widgetAccentable()
                    Text(part.label)
                        .foregroundStyle(.white)
                    Spacer(minLength: 4)
                    Text(part.percent)
                        .foregroundStyle(Color.tascaMuted)
                        .rollingDigits(part.sweep)
                }
                .font(.caption2)
                .lineLimit(1)
            }
        }
    }
}

struct BreakdownWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "BreakdownWidget", intent: BreakdownWidgetIntent.self, provider: BreakdownProvider()) { entry in
            BreakdownView(entry: entry)
        }
        .configurationDisplayName("Investment breakdown")
        .description("A donut of your investments by region, sector or company size")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
