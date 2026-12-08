package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import kotlinx.datetime.LocalDate

/**
 * A typed expense with its category settled: [line]'s note is what is saved, [suggested] the categories to offer.
 * [sure] when the line named the category or the guesser's pick chose it, not a first choice or a hint.
 */
data class TypedGuess(val line: TypedLine.Expense, val category: Category?, val suggested: List<Category>, val sure: Boolean = false)

/**
 * Settles the category of a typed [line] with the user's history, so a word in a comment that happens to name a
 * category ("cena famiglia", "aperitivo vicino casa") does not take over the expense:
 * - a word naming a category keeps it when the guesser ranks that category among its three for the whole comment,
 *   when there is too little history to judge, or when it names Altro; the word then leaves the note;
 * - otherwise the whole comment is the note, and the category is the guesser's pick for a note it knows, else its
 *   first choice once it has learned, else the category a word hints at, else Altro.
 */
fun guessTyped(
    text: String, line: TypedLine.Expense, categories: List<Category>, today: LocalDate, guesser: CategoryGuesser,
): TypedGuess {
    val expense = categories.filter { it.kind == CategoryKind.EXPENSE }
    val byId = expense.associateBy { it.id }
    val catchAll = Defaults.catchAll(expense)
    // The line read with no category to name, so its note keeps every word of the comment.
    val whole = TypedParser.parse(text, listOfNotNull(catchAll), today) as TypedLine.Expense
    val guess = guesser.guess(whole.note, line.amountCents, line.date, allowed = byId.keys)
    val suggested = guess.ranked.mapNotNull { byId[it] }
    val named = line.category?.takeIf { line.named }
    if (named != null && (named == catchAll || !guesser.learned || named.id in guess.ranked)) {
        return TypedGuess(line, named, suggested, sure = true)
    }
    val hint = if (named == null) line.category else
        (TypedParser.parse(text, categories - named, today) as TypedLine.Expense).let { if (it.named) catchAll else it.category }
    val picked = guess.pick?.let { byId[it] }
    val category = picked
        ?: guess.ranked.firstOrNull()?.takeIf { guesser.learned }?.let { byId[it] }
        ?: hint
    return TypedGuess(whole.copy(named = false), category, suggested, sure = picked != null)
}
