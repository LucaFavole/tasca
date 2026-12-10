import SwiftUI
import WidgetKit

/// The net worth widget's part of `widget.json`: the figure, which the balance widget's Net worth shows too, and the
/// line over the Stats card's range, as the Kotlin side works it out for both phones.
struct NetWorthSnapshot: Decodable {
    struct Chart: Decodable {
        /// "1Y", "5Y", "10Y" or "All", as the Stats card's range chips say.
        let range: String
        /// Why there is no line, such as "No days recorded yet"; nil when `values` has it.
        let message: String?
        /// Each value's place across the range, from 0 on its first day to 1 today: with less history than the range,
        /// the line starts partway across.
        let x: [Double]
        let values: [Int64]
        /// The round amounts at the line's bottom and top; nil with no line.
        let low: Int64?
        let high: Int64?
        /// `low` and `high` as the widget writes them; nil while amounts are hidden.
        let lowLabel: String?
        let highLabel: String?
        /// What VoiceOver reads for the line, with no amount while amounts are hidden.
        let description: String
        /// "#RRGGBB", the Stats card's net worth line in the app's colour theme.
        let color: String
    }

    let netWorth: BalanceSnapshot.Amount?
    /// Missing in a file written before the app had this widget.
    let netWorthChart: Chart?
    /// True while the app hides amounts: `netWorth.amount` is then "**** €".
    let hidden: Bool?

    static func load() -> NetWorthSnapshot? { WidgetFile.decode(NetWorthSnapshot.self) }

    /// A made-up year for the widget gallery.
    static let sample: NetWorthSnapshot = {
        let values: [Int64] = [3_210_000, 3_350_000, 3_300_000, 3_620_000, 3_580_000, 3_900_000, 3_860_000, 4_250_000, 4_590_070]
        let chart = Chart(
            range: "1Y", message: nil, x: values.indices.map { Double($0) / Double(values.count - 1) }, values: values,
            low: 3_000_000, high: 5_000_000, lowLabel: "30.000\u{A0}€", highLabel: "50.000\u{A0}€",
            description: "Net worth up over the last year", color: "#8B7CFF"
        )
        return NetWorthSnapshot(netWorth: BalanceSnapshot.Amount(amount: "45.900,70\u{A0}€", amountCents: 4_590_070), netWorthChart: chart, hidden: false)
    }()
}

struct NetWorthEntry: TimelineEntry {
    let date: Date
    /// Nil before the app has written widget.json.
    let snapshot: NetWorthSnapshot?
}

/// The app reloads this widget after every change, so the timeline holds one entry and never asks for more.
struct NetWorthProvider: TimelineProvider {
    func placeholder(in context: Context) -> NetWorthEntry {
        NetWorthEntry(date: .now, snapshot: .sample)
    }

    func getSnapshot(in context: Context, completion: @escaping (NetWorthEntry) -> Void) {
        let stored = NetWorthSnapshot.load()
        // The widget gallery shows a made-up line until there is a real one to show.
        let drawn = stored?.netWorthChart?.values.isEmpty == false
        completion(NetWorthEntry(date: .now, snapshot: context.isPreview && !drawn ? .sample : stored))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<NetWorthEntry>) -> Void) {
        completion(Timeline(entries: [NetWorthEntry(date: .now, snapshot: NetWorthSnapshot.load())], policy: .never))
    }
}

/// The figure and the line, as on Android. Wide, as the medium widget is, it adds the range and the scale.
struct NetWorthView: View {
    let entry: NetWorthEntry

    var body: some View {
        let snapshot = entry.snapshot
        let chart = snapshot?.netWorthChart
        let hidden = snapshot?.hidden == true
        GeometryReader { room in
            let wide = room.size.width >= 250
            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text("Net worth")
                    Spacer(minLength: 8)
                    if wide, let chart, chart.message == nil {
                        Text(chart.range)
                    }
                }
                .font(.caption)
                .foregroundStyle(Color.tascaMuted)
                .lineLimit(1)
                Text(snapshot?.netWorth?.amount ?? "—")
                    .font(.title2.bold())
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    // Low enough that a long amount at the largest accessibility text fits the smallest widget, as the
                    // balance widget's does.
                    .minimumScaleFactor(0.25)
                    .rollingDigits(hidden ? nil : snapshot?.netWorth.map { Double($0.amountCents) })
                    .widgetAccentable()
                    .accessibilityLabel(hidden ? "Amount hidden" : snapshot?.netWorth?.amount ?? "—")
                if let chart, chart.message == nil, let low = chart.low, let high = chart.high, !chart.values.isEmpty {
                    NetWorthLineView(chart: chart, low: low, high: high, wide: wide)
                        .padding(.top, 4)
                } else {
                    // A file from before this widget has no line until the updated app is opened once.
                    Text(chart?.message ?? "Open Tasca once")
                        .font(.caption)
                        .foregroundStyle(Color.tascaMuted)
                        .padding(.top, 4)
                    Spacer(minLength: 0)
                }
            }
        }
        .containerBackground(for: .widget) { Color.tascaBackground }
        .widgetURL(URL(string: "tasca://networth")!)
    }
}

/// The line over the range, with the area under it lightly filled, as the Stats card draws net worth alone. Wide, it
/// has a faint rule at its bottom and top, each running through its round amount while amounts show and both amounts
/// fit one above the other: with large text on a short widget they don't, and the line shows without them.
struct NetWorthLineView: View {
    @Environment(\.widgetRenderingMode) private var renderingMode
    /// Half a caption2 line, so that each rule runs through the middle of its amount at any text size.
    @ScaledMetric(relativeTo: .caption2) private var labelHalf: CGFloat = 7
    let chart: NetWorthSnapshot.Chart
    let low: Int64
    let high: Int64
    let wide: Bool

    private let stroke: CGFloat = 2.5

    // Written out, since a private wrapped property with a value would make the memberwise one private too.
    init(chart: NetWorthSnapshot.Chart, low: Int64, high: Int64, wide: Bool) {
        self.chart = chart
        self.low = low
        self.high = high
        self.wide = wide
    }

    /// The scale's top and bottom amounts on the wide widget, while amounts show.
    private var labels: (high: String, low: String)? {
        guard wide, let high = chart.highLabel, let low = chart.lowLabel else { return nil }
        return (high, low)
    }

    var body: some View {
        GeometryReader { room in
            // Two caption2 lines, one above the other.
            let shown = room.size.height >= labelHalf * 4 ? labels : nil
            let edge = min(shown == nil ? stroke : max(labelHalf, stroke), room.size.height / 2)
            HStack(spacing: 6) {
                plot(edge: edge)
                if let shown {
                    VStack(alignment: .trailing, spacing: 0) {
                        Text(shown.high)
                        Spacer(minLength: 0)
                        Text(shown.low)
                    }
                    .font(.caption2)
                    .foregroundStyle(Color.tascaMuted)
                    .lineLimit(1)
                }
            }
        }
        .clipped()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(chart.description)
    }

    /// The rules and the line, between `edge` from the top and `edge` from the bottom.
    private func plot(edge: CGFloat) -> some View {
        GeometryReader { room in
            let top = edge
            let bottom = room.size.height - edge
            let span = Double(max(high - low, 1))
            let across = Double(room.size.width - stroke)
            let up = Double(bottom - top)
            let points: [CGPoint] = zip(chart.x, chart.values).map { x, value in
                CGPoint(x: Double(stroke / 2) + x * across, y: Double(bottom) - Double(value - low) / span * up)
            }
            // Clear and Tinted Home Screens draw widgets in accented mode, which keeps only each part's opacity.
            let color = renderingMode == .accented ? Color.white : Color(hex: chart.color)
            ZStack {
                if wide {
                    Path { path in
                        for y in [top, bottom] {
                            path.move(to: CGPoint(x: 0, y: y))
                            path.addLine(to: CGPoint(x: room.size.width, y: y))
                        }
                    }
                    .stroke(Color.white.opacity(0.25), lineWidth: 1)
                }
                if points.count == 1, let only = chart.x.first {
                    // A dot as wide as the line is thick, kept whole at either end.
                    Circle()
                        .fill(color)
                        .frame(width: stroke * 2, height: stroke * 2)
                        .position(x: stroke + CGFloat(only) * (room.size.width - stroke * 2), y: min(max(points[0].y, stroke), room.size.height - stroke))
                        .widgetAccentable()
                } else if let first = points.first, let last = points.last {
                    Path { path in
                        path.addLines(points)
                        path.addLine(to: CGPoint(x: last.x, y: bottom))
                        path.addLine(to: CGPoint(x: first.x, y: bottom))
                        path.closeSubpath()
                    }
                    .fill(color.opacity(0.12))
                    Path { path in path.addLines(points) }
                        .stroke(color, style: StrokeStyle(lineWidth: stroke, lineCap: .round, lineJoin: .round))
                        .widgetAccentable()
                }
            }
        }
    }
}

struct NetWorthWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NetWorthWidget", provider: NetWorthProvider()) { entry in
            NetWorthView(entry: entry)
        }
        .configurationDisplayName("Net worth")
        .description("Your net worth and its line over time, as in Stats")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
