import SwiftUI
import WidgetKit

@main
struct TascaWidgets: WidgetBundle {
    var body: some Widget {
        BalanceWidget()
        RecentWidget()
        QuickAddWidget()
        TypingWidget()
        AddExpenseControl()
        TypeExpenseControl()
    }
}
