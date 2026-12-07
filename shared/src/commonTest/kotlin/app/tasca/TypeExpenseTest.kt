package app.tasca

import app.tasca.data.CategoryKind
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.ui.DefaultAccounts
import app.tasca.ui.TypedEntry
import app.tasca.ui.typeExpense
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** iPhone's "Type an expense" shortcut: what it saves, what it asks, and what it refuses. */
class TypeExpenseTest {
    private val ledger = inMemoryLedger()
    private val dao = ledger.dao
    private val today = LocalDate(2026, 12, 7)

    @AfterTest fun close() = ledger.close()

    private suspend fun type(text: String, chosen: Long? = null) = typeExpense(ledger, DefaultAccounts(), text, today, chosen)

    private suspend fun category(name: String) = dao.categories().single { it.kind == CategoryKind.EXPENSE && it.name == name }.id

    @Test fun aLineNamingItsCategoryIsSavedOnMainWithoutAsking() = runTest {
        val saved = assertIs<TypedEntry.Saved>(type("3,20 caffè cornetto"))
        assertEquals("3,20 € · Caffè · cornetto", saved.summary)
        val txn = dao.categorizedFlow().first().single()
        assertEquals(saved.txnId, txn.id)
        assertEquals(TxnKind.EXPENSE, txn.kind)
        assertEquals(320L, txn.amountCents)
        assertEquals(category("Caffè"), txn.categoryId)
        assertEquals("cornetto", txn.note)
        assertEquals(dao.balances().first().single { it.name == "Main" }.id, txn.accountId)
    }

    @Test fun aLineWithNoAmountIsNotSaved() = runTest {
        assertEquals(TypedEntry.Fix("Add an amount, like 3,20 caffè"), type("caffè"))
        assertTrue(dao.categorizedFlow().first().isEmpty())
    }

    @Test fun anUnsureGuessAsksAmongTheSuggestionsAndAltroThenSavesThePick() = runTest {
        type("1 caffè") // Seeds the ledger, so Main and the default categories exist.
        val account = dao.balances().first().single().id
        // Made-up history: the same note went half to Svago and half to Alimentari, so no guess is safe to pick.
        val svago = category("Svago")
        val alimentari = category("Alimentari")
        repeat(40) { i ->
            dao.upsertTxn(
                Txn(kind = TxnKind.EXPENSE, amountCents = 1_200L + i, date = today.minus(40 - i, DateTimeUnit.DAY),
                    accountId = account, categoryId = if (i % 2 == 0) svago else alimentari, note = "pranzo"),
            )
        }
        val before = dao.categorizedFlow().first().size
        val choose = assertIs<TypedEntry.Choose>(type("12 pranzo"))
        val offered = choose.categories.map { it.name }
        assertTrue("Svago" in offered && "Alimentari" in offered && "Altro" in offered, "offered $offered")
        assertEquals(before, dao.categorizedFlow().first().size)

        val saved = assertIs<TypedEntry.Saved>(type("12 pranzo", chosen = alimentari))
        assertEquals("12,00 € · Alimentari · pranzo", saved.summary)
        assertEquals(alimentari, dao.categorizedFlow().first().single { it.id == saved.txnId }.categoryId)
    }
}
