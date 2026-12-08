import SwiftUI
import WidgetKit

@main
struct TascaWidgets: WidgetBundle {
    var body: some Widget {
        BalanceWidget()
        RecentWidget()
        BreakdownWidget()
        QuickAddWidget()
        TypingWidget()
        AddExpenseControl()
        TypeExpenseControl()
    }
}
