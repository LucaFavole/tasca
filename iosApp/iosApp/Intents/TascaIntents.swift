import AppIntents
import Shared
import WidgetKit

struct AddExpenseIntent: AppIntent {
    static let title: LocalizedStringResource = "Add expense"
    static let description = IntentDescription("Opens Tasca on the keypad for a new expense.")
    static let openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        TascaRouter.open?(TascaLink.add.url)
        return .result()
    }
}

struct VoiceExpenseIntent: AppIntent {
    static let title: LocalizedStringResource = "Add expense by voice"
    static let description = IntentDescription("Opens Tasca and listens for an expense, like \"15 euro pranzo\".")
    static let openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        TascaRouter.open?(TascaLink.voice.url)
        return .result()
    }
}

/// Saves a line like "3,20 caffè cornetto" as an expense without opening Tasca, as the Android typing widget's Send
/// does. Siri asks for the line by voice; Shortcuts, Spotlight and the Action button show a text field. When the guess
/// of the category is unsure, it asks among the suggestions and Altro (`ASK_WHEN_UNSURE` in TypeExpense.kt).
struct TypeExpenseIntent: AppIntent {
    static let title: LocalizedStringResource = "Type an expense"
    static let description = IntentDescription("Saves an expense from a line like \"3,20 caffè cornetto\", with the category Tasca guesses.")
    static let openAppWhenRun = false
    // Nobody can add expenses from a locked phone.
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    @Parameter(title: "Expense", requestValueDialog: IntentDialog("What did you spend?"))
    var line: String

    @Parameter(title: "Category")
    var category: ExpenseCategory?

    // To verify on an iPhone: "Scrivi una spesa con Tasca", then "3,20 caffè", saves it, and the widgets show it.
    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        var entry = try await IosApp.shared.typeExpense(text: line, category: category.map { KotlinLong(value: Int64($0.id)) })
        if let choose = entry as? TypedEntryChoose {
            let options = choose.categories.map { ExpenseCategory(id: Int($0.id), name: $0.name) }
            let picked = try await $category.requestDisambiguation(among: options, dialog: "Which category?")
            entry = try await IosApp.shared.typeExpense(text: line, category: KotlinLong(value: Int64(picked.id)))
        }
        if let saved = entry as? TypedEntrySaved {
            WidgetCenter.shared.reloadAllTimelines()
            return .result(dialog: "Saved \(saved.summary)")
        }
        if let fix = entry as? TypedEntryFix {
            throw $line.needsValueError("\(fix.message)")
        }
        return .result(dialog: "Nothing saved")
    }
}

/// An expense category, for the shortcut's Category and the question it asks when its guess is unsure.
struct ExpenseCategory: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Category"
    static let defaultQuery = ExpenseCategoryQuery()

    // Int, not Int64: App Intents doesn't accept Int64 as an entity id.
    let id: Int
    let name: String

    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)") }
}

struct ExpenseCategoryQuery: EntityQuery {
    @MainActor
    func entities(for identifiers: [Int]) async throws -> [ExpenseCategory] {
        try await suggestedEntities().filter { identifiers.contains($0.id) }
    }

    @MainActor
    func suggestedEntities() async throws -> [ExpenseCategory] {
        try await IosApp.shared.expenseCategories().map { ExpenseCategory(id: Int($0.id), name: $0.name) }
    }
}

/// Italian phrases live in it.lproj/AppShortcuts.strings, keyed by these English ones.
struct TascaShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: AddExpenseIntent(),
            phrases: [
                "Add an expense in \(.applicationName)",
                "New expense in \(.applicationName)",
            ],
            shortTitle: "Add expense",
            systemImageName: "plus.circle.fill"
        )
        AppShortcut(
            intent: TypeExpenseIntent(),
            phrases: [
                "Type an expense in \(.applicationName)",
            ],
            shortTitle: "Type an expense",
            systemImageName: "keyboard"
        )
        AppShortcut(
            intent: VoiceExpenseIntent(),
            phrases: [
                "Dictate an expense in \(.applicationName)",
            ],
            shortTitle: "Add by voice",
            systemImageName: "mic.fill"
        )
    }
}
