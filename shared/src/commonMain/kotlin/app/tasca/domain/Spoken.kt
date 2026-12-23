package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** What a short spoken sentence such as "15 euro pranzo" or "ricevuto 200 stipendio" says about a new transaction. */
data class Spoken(val amountCents: Long?, val kind: TxnKind, val categoryId: Long?, val note: String, val date: LocalDate)

/** A category whose name, or one of the keywords that style it, starts one of [words]; Altro is never guessed. */
fun guessCategory(words: List<String>, candidates: List<Category>): Category? {
    val choices = candidates - setOfNotNull(Defaults.catchAll(candidates))
    return choices.firstOrNull { c -> words.any { it.startsWith(c.name.lowercase().take(5)) } }
        ?: words.firstNotNullOfOrNull { w -> Defaults.iconFor(w)?.let { icon -> choices.firstOrNull { it.icon == icon } } }
}

object SpokenParser {
    private val INCOME = listOf("ricevut", "incass", "guadagn", "stipend", "income", "received", "salary")
    private val FILLER = setOf(
        "euro", "euros", "eur", "€", "e", "di", "per", "il", "la", "lo", "un", "una", "ho", "speso", "spesi", "pagato",
        "ricevuto", "ricevuti", "oggi", "ieri", "altroieri", "l'altro", "spent", "paid", "for", "on", "today", "yesterday",
    )
    private val NUMBER = Regex("""\d[\d.,]*""")
    private val EURO_AFTER = Regex("""^\s*euro\b""")
    /** Cents after "euro": one or two digits after "e", or two digits alone, so "12 euro 2 pizze" keeps its 2 pizze. */
    private val CENTS_AFTER = Regex("""^\s*euro\s+(?:e\s+(\d{1,2})|(\d{2}))\b(?:\s*centesim[oi]\b)?""")
    private val CENTS_THEN_EURO = Regex("""^\s+e\s+(\d{1,2})\s*euro\b""")
    private val CENTS_ONLY = Regex("""^\s*centesim[oi]\b""")
    private val EURO_BEFORE = Regex("""\beuro\s*$""")

    /**
     * The amount said in [t] and the part of [t] that says it: the number just before "euro", with the cents said after
     * it as in "3 euro e 5" and "3 euro 50" or before it as in "8 e 50 euro", or a number of cents as in "80 centesimi",
     * else the number just after "euro", else the first number. "2 pizze 18 euro" is 18 €, and "50 euro e 3 euro" is
     * 50 €, not 50,03.
     */
    private fun amount(t: String): Pair<Long, IntRange>? {
        val numbers = NUMBER.findAll(t).toList()
        for (n in numbers) {
            val after = t.substring(n.range.last + 1)
            fun through(m: MatchResult) = n.range.first..n.range.last + 1 + m.range.last
            val centsOnly = CENTS_ONLY.find(after)?.let { m -> n.value.toLongOrNull()?.takeIf { it > 0 }?.let { it to through(m) } }
            if (centsOnly != null) return centsOnly
            val euros = Money.parse(n.value) ?: continue
            val whole = euros % 100 == 0L
            CENTS_THEN_EURO.find(after)?.takeIf { whole }?.let { return euros + it.groupValues[1].toLong() to through(it) }
            if (!EURO_AFTER.containsMatchIn(after)) continue
            val cents = CENTS_AFTER.find(after)?.takeIf { whole && !EURO_AFTER.containsMatchIn(after.substring(it.range.last + 1)) }
                ?: return euros to n.range
            return euros + cents.groupValues[1].ifEmpty { cents.groupValues[2] }.toLong() to through(cents)
        }
        val afterEuro = numbers.filter { EURO_BEFORE.containsMatchIn(t.substring(0, it.range.first)) }
        return (afterEuro + numbers).firstNotNullOfOrNull { n -> Money.parse(n.value)?.let { it to n.range } }
    }

    fun parse(text: String, categories: List<Category>, today: LocalDate): Spoken {
        // A recognizer may put a non-breaking space next to "€", which "\s" doesn't match.
        val t = text.lowercase().map { if (it.isWhitespace()) ' ' else it }.joinToString("").replace("€", " euro ").trim()
        val words = t.split(Regex("""\s+"""))
        val kind = if (INCOME.any { k -> words.any { it.startsWith(k) } }) TxnKind.INCOME else TxnKind.EXPENSE
        val catKind = if (kind == TxnKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE

        val amount = amount(t)
        val withoutAmount = amount?.let { t.replaceRange(it.second, " ") } ?: t

        val ofKind = categories.filter { it.kind == catKind }
        val category = guessCategory(words, ofKind)

        val date = when {
            "altroieri" in words || "l'altro ieri" in t -> today.minus(2, DateTimeUnit.DAY)
            "ieri" in words || "yesterday" in words -> today.minus(1, DateTimeUnit.DAY)
            else -> today
        }
        val note = withoutAmount.split(Regex("""\s+""")).filter { it.isNotBlank() && it !in FILLER }.joinToString(" ")
        return Spoken(amount?.first, kind, category?.id, note, date)
    }
}
