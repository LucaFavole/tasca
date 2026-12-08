package app.tasca.ui

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Ledger
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.CategoryGuesser
import app.tasca.domain.Money
import app.tasca.domain.PastExpense
import app.tasca.domain.TypedLine
import app.tasca.domain.TypedParser
import app.tasca.domain.guessTyped
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/**
 * Whether a typed expense whose category the guesser is not sure of asks which one, among its suggestions and Altro,
 * instead of saving its first choice as the typing widget's Send does.
 */
internal const val ASK_WHEN_UNSURE = true

/** What [typeExpense] did with a typed line. */
sealed interface TypedEntry {
    /** Saved as transaction [txnId]; [summary] reads like the typing widget's line, e.g. "3,20 € · Caffè · cornetto". */
    data class Saved(val summary: String, val txnId: Long) : TypedEntry

    /** Not saved: the category is unsure, so ask among [categories] and call [typeExpense] again with the one picked. */
    data class Choose(val categories: List<Category>) : TypedEntry

    /** Not saved: [message] says what to change in the line. */
    data class Fix(val message: String) : TypedEntry
}

/**
 * Reads [text] as the typing widget does, such as "3,20 caffè cornetto ieri", and saves it as an expense on the
 * default expense account, with the [chosen] category or the one the line and the history give. For iPhone's
 * "Type an expense" shortcut, which has no screen to show chips on.
 */
suspend fun typeExpense(ledger: Ledger, defaults: DefaultAccounts, text: String, today: LocalDate, chosen: Long? = null): TypedEntry {
    ledger.ensureSeeded()
    val dao = ledger.dao
    val accountId = defaultAccount(defaults, dao.balances().first(), TxnKind.EXPENSE)
        ?: return TypedEntry.Fix("Add an account in Tasca first")
    val categories = dao.categories()
    val line = when (val parsed = TypedParser.parse(text, categories, today)) {
        TypedLine.NoAmount -> return TypedEntry.Fix("Add an amount, like 3,20 caffè")
        TypedLine.UnclearAmount -> return TypedEntry.Fix("Which number is the amount? Put € next to it")
        is TypedLine.Expense -> parsed
    }
    val guesser = CategoryGuesser(dao.categorizedFlow().first().mapNotNull { t ->
        t.categoryId?.let { PastExpense(t.note, t.amountCents, t.date, it, t.id) }
    })
    val read = guessTyped(text, line, categories, today, guesser)
    val picked = chosen?.let { id -> categories.firstOrNull { it.id == id } }
    if (picked == null && ASK_WHEN_UNSURE && !read.sure) {
        val options = (read.suggested.take(3) + listOfNotNull(read.category, Defaults.catchAll(categories.filter { it.kind == CategoryKind.EXPENSE })))
            .distinctBy { it.id }
        if (options.size > 1) return TypedEntry.Choose(options)
    }
    val category = picked ?: read.category ?: return TypedEntry.Fix("No category fits and there is no Altro")
    val id = dao.upsertTxn(
        Txn(kind = TxnKind.EXPENSE, amountCents = line.amountCents, date = line.date, accountId = accountId, categoryId = category.id, note = read.line.note),
    )
    return TypedEntry.Saved(typedSummary(read.line, category, today), id)
}

/** What a typed expense saves, e.g. "3,20 € · Caffè · cornetto · yesterday". */
internal fun typedSummary(line: TypedLine.Expense, category: Category, today: LocalDate): String = listOfNotNull(
    Money.format(line.amountCents),
    category.name,
    line.note.ifBlank { null },
    when (val days = line.date.daysUntil(today)) {
        0 -> null
        1 -> "yesterday"
        else -> "$days days ago"
    },
).joinToString(" · ")
