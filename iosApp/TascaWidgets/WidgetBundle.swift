import SwiftUI
import WidgetKit

@main
struct TascaWidgets: WidgetBundle {
    var body: some Widget {
        BalanceWidget()
        RecentWidget()
        BreakdownWidget()
        NetWorthWidget()
        QuickAddWidget()
        TypingWidget()
        AddExpenseControl()
        TypeExpenseControl()
    }
}
