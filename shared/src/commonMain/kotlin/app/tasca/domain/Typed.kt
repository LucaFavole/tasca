package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * A new expense read from a typed line such as "3,20 caffè cornetto". [amountCents] is null when the line has no
 * amount; [categoryId] is null only when no category matched and there is no Altro to fall back on.
 */
data class TypedExpense(val amountCents: Long?, val categoryId: Long?, val note: String, val date: LocalDate)

/**
 * Reads an expense typed as an amount, a category and an optional reason, in any order and with or without spaces:
 * "12,50 alimentari spesa", "alim12.5", "cena 30€". Nothing is asked, so every part has a fallback:
 * - the amount is the number next to a currency sign or "euro", else the first with cents, else the first one;
 * - the category is the one a word names, abbreviates or misspells ("caffe", "alim", "trasporto"), else the one a
 *   word hints at ("cornetto" is a coffee), else Altro; no category is ever created;
 * - "ieri" and "l'altro ieri" move the date back, and whatever else was typed is the note.
 */
object TypedParser {
    private val CURRENCY = setOf("€", "\$", "£", "eur", "euro", "euros")
    /** Short words that would otherwise abbreviate or misspell a category, like "tra" for Trasporti. */
    private val STOP = setOf(
        "per", "con", "tra", "fra", "del", "dei", "dal", "dai", "nel", "nei", "sul", "sui", "col", "coi", "alla", "alle",
        "allo", "agli", "della", "delle", "dello", "degli", "dalla", "dalle", "nella", "nelle", "sulla", "sulle", "una",
        "uno", "che", "non", "piu", "the", "and", "for", "with",
    )

    private class Token(val text: String, val range: IntRange) {
        val number = text[0] in '0'..'9'
        /** Folded and without an elided article: "L'Aperitivo" is "aperitivo". */
        val key = fold(text.substringAfterLast('\'').substringAfterLast('’'))
    }

    fun parse(text: String, categories: List<Category>, today: LocalDate): TypedExpense {
        val tokens = tokens(text)
        val used = tokens.indices.filterTo(mutableSetOf()) { tokens[it].key in CURRENCY }

        val numbers = tokens.indices.filter { tokens[it].number && Money.parse(tokens[it].text) != null }
        val amountAt = numbers.firstOrNull { it - 1 in used || it + 1 in used }
            ?: numbers.firstOrNull { hasCents(tokens[it].text) }
            ?: numbers.firstOrNull()
        amountAt?.let { used += it }

        var date = today
        val dayAt = tokens.indices.firstOrNull { tokens[it].key == "ieri" || tokens[it].key == "altroieri" }
        if (dayAt != null) {
            val dayBefore = tokens[dayAt].key == "altroieri" || tokens.getOrNull(dayAt - 1)?.key == "altro"
            if (dayBefore && tokens[dayAt].key == "ieri") used += dayAt - 1
            used += dayAt
            date = today.minus(if (dayBefore) 2 else 1, DateTimeUnit.DAY)
        }

        val expense = categories.filter { it.kind == CategoryKind.EXPENSE }
        val fallback = expense.firstOrNull { fold(it.name) in setOf("altro", "other") } ?: expense.firstOrNull { it.icon == "other" }
        val choices = expense.filter { it != fallback }
        val words = tokens.indices.filter { it !in used && !tokens[it].number && tokens[it].key.length >= 2 && tokens[it].key !in STOP }
        // The category comes before the reason, so the first word that names one decides.
        val named = words.firstNotNullOfOrNull { i ->
            choices.mapNotNull { c -> strength(tokens[i].key, c)?.let { Named(c, i, it) } }.maxByOrNull { it.strength }
        }
        val hinted = words.firstNotNullOfOrNull { i ->
            Defaults.iconFor(listOf(tokens[i].key))?.let { icon -> choices.firstOrNull { it.icon == icon } }
        }
        val category = when {
            named != null -> named.category.also { used += nameAround(tokens, named, used) }
            hinted != null -> hinted
            else -> fallback?.also { f -> used += words.filter { strength(tokens[it].key, f) == 3 } }
        }

        val amount = amountAt?.let { Money.parse(tokens[it].text) }
        return TypedExpense(amount, category?.id, note(text, used.map { tokens[it].range }), date)
    }

    private class Named(val category: Category, val at: Int, val strength: Int)

    /** Numbers keep "," and "." between digits; letters keep an apostrophe between letters; € $ £ stand alone. */
    private fun tokens(s: String): List<Token> {
        fun digit(i: Int) = i in s.indices && s[i] in '0'..'9'
        fun letter(i: Int) = i in s.indices && s[i].isLetter()
        val out = mutableListOf<Token>()
        var i = 0
        while (i < s.length) {
            val start = i
            when {
                digit(i) -> while (digit(i) || (i < s.length && s[i] in ".," && digit(i - 1) && digit(i + 1))) i++
                letter(i) -> while (letter(i) || (i < s.length && s[i] in "'’" && letter(i + 1))) i++
                s[i] in "€\$£" -> i++
                else -> { i++; continue }
            }
            out += Token(s.substring(start, i), start until i)
        }
        return out
    }

    private fun hasCents(number: String) = number.indexOfLast { it == '.' || it == ',' }.let { it >= 0 && number.length - it - 1 in 1..2 }

    /** The words of a category's name that a typed word can match: all of a one-word name, else those of 3 letters or more. */
    private fun labels(c: Category): List<String> {
        val words = fold(c.name).split(' ', '-', '/').filter { it.isNotEmpty() }
        return if (words.size == 1) words else words.filter { it.length >= 3 }
    }

    /** 3 when [word] is a word of the category's name, 2 when it abbreviates one, 1 when it misspells one. */
    private fun strength(word: String, c: Category): Int? = labels(c).maxOfOrNull { label ->
        when {
            word == label -> 3
            word.length >= 4 && label.startsWith(word) -> 2
            similar(word, label) -> 1
            else -> 0
        }
    }?.takeIf { it > 0 }

    /** The matched word and the words of the same name typed next to it, so "roba da vestire" all goes. */
    private fun nameAround(tokens: List<Token>, named: Named, used: Set<Int>): IntRange {
        val parts = fold(named.category.name).split(' ', '-', '/').toSet()
        fun part(i: Int) = i in tokens.indices && i !in used && (tokens[i].key in parts || strength(tokens[i].key, named.category) != null)
        var from = named.at
        var to = named.at
        while (part(from - 1)) from--
        while (part(to + 1)) to++
        return from..to
    }

    /** [text] without the [cut] ranges, keeping the user's own words, case and punctuation. */
    private fun note(text: String, cut: List<IntRange>): String {
        val kept = buildString {
            var at = 0
            for (r in cut.sortedBy { it.first }) {
                append(text.substring(at, r.first)).append(' ')
                at = r.last + 1
            }
            append(text.substring(at))
        }
        return kept.replace(SPACES, " ")
            .replace(SPACE_BEFORE_MARK, "$1")
            .replace(REPEATED_MARK, "$1")
            .replace(EMPTY_BRACKETS, "")
            .trim { it.isWhitespace() || it in ",;:.-–—/+*" }
    }

    private val SPACES = Regex("""\s+""")
    private val SPACE_BEFORE_MARK = Regex(""" ([,;:.!?)])""")
    private val REPEATED_MARK = Regex("""([,;:])[,;:]+""")
    private val EMPTY_BRACKETS = Regex("""\(\s*\)""")
}
