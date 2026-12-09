import AppIntents
import SwiftUI
import WidgetKit

struct TypingEntry: TimelineEntry {
    let date: Date
}

struct TypingProvider: TimelineProvider {
    func placeholder(in context: Context) -> TypingEntry {
        TypingEntry(date: .now)
    }

    func getSnapshot(in context: Context, completion: @escaping (TypingEntry) -> Void) {
        completion(TypingEntry(date: .now))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<TypingEntry>) -> Void) {
        completion(Timeline(entries: [TypingEntry(date: .now)], policy: .never))
    }
}

/// Drawn like a text field, as Android's typing widget is. A widget can hold no real field, so a tap opens Tasca on
/// the typing sheet, `tasca://type`, with the keyboard up and the category chips.
struct TypingView: View {
    @Environment(\.widgetRenderingMode) private var renderingMode

    var body: some View {
        HStack(spacing: 10) {
            Text("3,20 caffè cornetto")
                .font(.subheadline)
                .foregroundStyle(Color.tascaMuted)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "paperplane.fill")
                .font(.body)
                .foregroundStyle(.white)
                .frame(width: 36, height: 36)
                .background(Circle().fill(renderingMode.disc(.tascaPurple)))
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Capsule().stroke(Color.tascaMuted, lineWidth: 1))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Type an expense")
        .containerBackground(for: .widget) { Color.tascaBackground }
        .widgetURL(TascaLink.type.url)
    }
}

struct TypingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "TypingWidget", provider: TypingProvider()) { _ in
            TypingView()
        }
        .configurationDisplayName("Type an expense")
        .description("Type a line like 3,20 caffè cornetto: Tasca reads the amount and suggests the category.")
        .supportedFamilies([.systemMedium])
    }
}

/// Opens the typing sheet from Control Center, the Lock Screen or the Action button.
struct TypeExpenseControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "app.tasca.widgets.TypeExpense") {
            ControlWidgetButton(action: OpenTascaIntent(target: .type)) {
                Label("Type an expense", systemImage: "keyboard")
            }
        }
        .displayName("Type an expense")
        .description("Open Tasca on the typing sheet.")
    }
}
