import XCTest

/// Section 3 of the checklist, typing amounts, after EverydayTests on the same simulator. Tasca runs with Italy's
/// numbers, so the decimal pad's key is "," as on an Italian iPhone. Pasted amounts go through the field's own Paste,
/// as a person pastes what they copied in Notes. Each account a test makes has a name of its own, with a number from
/// the clock, so that a test run again finds its own.
final class AmountTests: TascaTestCase {
    /// 3.1: a starting balance of 5000, typed, gives 5.000,00 €, and so does a pasted "5.000", not 5 €.
    func test1StartingBalance() {
        launchInItaly()
        let typed = newAccount("Typed 5000")
        replace(balanceField(), with: "5000")
        shot("typed")
        tapFirst(["Save"], in: app, step: "save-typed")
        XCTAssertTrue(row(typed).contains("5.000,00"), "a typed 5000 gives 5.000,00 €: \(row(typed))")

        let pasted = newAccount("Pasted 5.000")
        paste("5.000", into: balanceField(), step: "paste")
        shot("pasted")
        tapFirst(["Save"], in: app, step: "save-pasted")
        XCTAssertTrue(row(pasted).contains("5.000,00"), "a pasted 5.000 gives 5.000,00 €: \(row(pasted))")
        shot("accounts")
    }

    /// 3.2: on an empty field, ± and then 50 read "-50" and save −50,00 €. Opened again, ± makes it 50,00 €.
    func test2SignKey() {
        launchInItaly()
        let name = newAccount("Sign")
        tapFirst(["Change the sign"], in: app, step: "sign")
        let balance = balanceField()
        balance.tap()
        sleep(1)
        app.typeText("50")
        let value = (balance.value as? String) ?? ""
        note("signed", value)
        XCTAssertTrue(value == "-50" || value == "\u{2212}50", "± then 50 read -50, not \(value)")
        shot("signed")
        tapFirst(["Save"], in: app, step: "save")
        let saved = row(name)
        XCTAssertTrue(saved.contains("-50,00") || saved.contains("\u{2212}50,00"), "the account is at −50,00 €: \(saved)")

        starting(name).tap()
        XCTAssertTrue(labelled("Current balance").waitForExistence(timeout: 5), "the account opens")
        tapFirst(["Change the sign"], in: app, step: "sign-again")
        shot("unsigned")
        tapFirst(["Save"], in: app, step: "save-again")
        let unsigned = row(name)
        XCTAssertTrue(unsigned.contains("50,00") && !unsigned.contains("-50,00") && !unsigned.contains("\u{2212}50,00"),
                      "± made it 50,00 €: \(unsigned)")
        shot("accounts")
    }

    /// 3.3: "12,345" and Save show "Write an amount, such as 1.234,56 or -50" under the field, and nothing is saved. A
    /// lone "," while typing shows no error.
    func test3Refused() {
        launchInItaly()
        let name = newAccount("Refused")
        let balance = balanceField()
        replace(balance, with: ",")
        XCTAssertFalse(labelled("Write an amount, such as 1.234,56 or -50").waitForExistence(timeout: 2), "a lone comma shows no error")
        shot("comma")
        replace(balance, with: "12,345")
        tapFirst(["Save"], in: app, step: "save")
        expect("Write an amount, such as 1.234,56 or -50", "Save with 12,345")
        XCTAssertTrue(labelled("New account").exists, "the dialog stays open")
        shot("refused")
        tapFirst(["Cancel"], in: app, step: "cancel")
        XCTAssertFalse(starting(name).waitForExistence(timeout: 3), "no account was saved")
    }

    /// 3.4: a pasted "1.234,56 €" is saved as 1.234,56 €.
    func test4PastedAmount() {
        launchInItaly()
        let name = newAccount("Pasted 1.234,56")
        paste("1.234,56 €", into: balanceField(), step: "paste")
        shot("pasted")
        tapFirst(["Save"], in: app, step: "save")
        XCTAssertTrue(row(name).contains("1.234,56"), "a pasted 1.234,56 € gives 1.234,56 €: \(row(name))")
        shot("accounts")
    }

    /// 3.5: a monthly budget of 1200 for Svago shows 1.200,00 €; 0 and Save say "Write an amount above zero, such as
    /// 1.200"; an empty field and Save remove the budget.
    func test5Budget() {
        launchInItaly()
        open("Plan", showing: "Regular payments")
        let section = labelled("Monthly budgets")
        scroll(to: section)
        // A run before may have left Svago's budget.
        if starting("Svago").exists {
            starting("Svago").tap()
            tapFirst(["Remove"], in: app, step: "remove-left-over")
        }
        let beside = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Add'")).allElementsBoundByIndex
            .first { abs($0.frame.midY - section.frame.midY) < 30 }
        guard let add = beside else {
            tree("budgets-add-not-found")
            XCTFail("Monthly budgets has no Add")
            return
        }
        add.tap()
        expect("Budget for which category?", "Add")
        tapFirst(["Svago"], in: app, step: "pick")
        expect("Monthly budget · Svago", "Svago's budget")
        let amount = budgetField()
        replace(amount, with: "1200")
        tapFirst(["Save"], in: app, step: "save")
        XCTAssertTrue(containing("1.200,00", in: app).waitForExistence(timeout: 5), "the budget shows 1.200,00 €")
        shot("budget")

        starting("Svago").tap()
        expect("Monthly budget · Svago", "the budget opens")
        replace(budgetField(), with: "0")
        tapFirst(["Save"], in: app, step: "save-zero")
        expect("Write an amount above zero, such as 1.200", "Save with 0")
        shot("zero")
        replace(budgetField(), with: "")
        tapFirst(["Save"], in: app, step: "save-empty")
        XCTAssertTrue(gone(labelled("Monthly budget · Svago"), timeout: 5), "Save closes the dialog")
        XCTAssertTrue(gone(containing("1.200,00", in: app), timeout: 5), "an empty field removes the budget")
        shot("removed")
    }

    /// 3.6: Main saved without a change keeps its balance.
    func test6UntouchedSave() {
        launchInItaly()
        open("Accounts", showing: "Transfer")
        let before = row("Main")
        XCTAssertFalse(before.isEmpty, "Accounts shows Main")
        starting("Main").tap()
        XCTAssertTrue(labelled("Current balance").waitForExistence(timeout: 5), "Main opens")
        shot("main")
        tapFirst(["Save"], in: app, step: "save")
        sleep(1)
        let after = row("Main")
        note("main", "before: \(before)\nafter: \(after)")
        XCTAssertEqual(after, before, "Main's balance stays the same")
    }

    /// Opens Accounts' New account dialog and names the account [name] and a number from the clock, which it returns.
    private func newAccount(_ name: String) -> String {
        let unique = "\(name) \(Int(Date().timeIntervalSince1970) % 100_000)"
        if !labelled("Account").exists { open("Accounts", showing: "Transfer") }
        open("Account", showing: "New account")
        if let nameField = field(["Name"], index: 0, step: "name") {
            nameField.tap()
            sleep(1)
            keyboardTip()
            app.typeText(unique)
        } else {
            XCTFail("New account has no Name field")
        }
        return unique
    }

    /// The account dialog's balance field: its second field, after Name.
    private func balanceField() -> XCUIElement {
        field(["Starting balance", "Current balance"], index: 1, step: "balance") ?? app.textFields.element(boundBy: 1)
    }

    /// The budget dialog's one field.
    private func budgetField() -> XCUIElement {
        field(["Amount"], index: 0, step: "budget") ?? app.textFields.firstMatch
    }
}
