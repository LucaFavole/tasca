package app.tasca

import app.tasca.data.ImportResult
import app.tasca.ui.importMessage
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the snackbar says after an Excel import: a count of one reads in the singular, any other count in the plural. */
class ImportMessageTest {
    private fun result(n: Int) = ImportResult(
        added = n, skipped = n, newAccounts = n, newCategories = n, keptAccounts = n, newRecurring = n, newBudgets = n,
    )

    @Test fun oneOfEachReadsInTheSingular() = assertEquals(
        "Imported 1 (1 already present, 1 row unreadable). New: 1 account, 1 category, 1 regular payment, 1 budget. " +
            "1 account already in use kept its current balance and investments",
        importMessage(result(1), 1),
    )

    @Test fun twoOfEachReadInThePlural() = assertEquals(
        "Imported 2 (2 already present, 2 rows unreadable). New: 2 accounts, 2 categories, 2 regular payments, 2 budgets. " +
            "2 accounts already in use kept their current balance and investments",
        importMessage(result(2), 2),
    )

    @Test fun noneReadsInThePluralAndLeavesOutWhatIsOptional() =
        assertEquals("Imported 0 (0 already present). New: 0 accounts, 0 categories", importMessage(result(0), 0))
}
