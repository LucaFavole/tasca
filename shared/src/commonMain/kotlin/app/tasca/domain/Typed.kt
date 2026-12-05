package app.tasca.domain

import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** What a typed line such as "3,20 caffè cornetto" says: an expense to save, or why there is none yet. */
sealed interface TypedLine {
    /**
     * An expense; [category] is null only when no category fits and there is no Altro to fall back on. [named] is true
     * when a word names the category, rather than hinting at it or leaving it to Altro.
     */
    data class Expense(
        val amountCents: Long, val category: Category?, val note: String, val date: LocalDate, val named: Boolean = false,
    ) : TypedLine

    data object NoAmount : TypedLine

    /** Several plain numbers, as in "2 birre 10": one may be a quantity, so none is taken as the amount. */
    data object UnclearAmount : TypedLine
}

/**
 * Reads an expense typed as an amount, a category and an optional reason, in any order and with or without spaces:
 * "12,50 alimentari spesa", "alim12.5", "cena 30€". Nothing is asked, so the category always has a fallback:
 * - the amount is the number next to a currency sign, else the one with cents, else the only number;
 * - the category is the first one a word names, abbreviates or misspells ("caffe", "alim", "trasporto"), else the
 *   first one a word hints at ("cornetto" is a coffee), else Altro; no category is ever created. A word after a
 *   preposition belongs to the reason ("cena a casa"), and a name of several words needs all of them;
 * - "ieri" and "l'altro ieri" move the date back, and whatever else was typed is the note.
 */
object TypedParser {
    private val CURRENCY = setOf("€", "\$", "£", "eur", "euro", "euros")
    private val PREPOSITIONS = setOf(
        "a", "ad", "al", "all", "allo", "alla", "ai", "agli", "alle", "di", "d", "del", "dell", "dello", "della", "dei",
        "degli", "delle", "da", "dal", "dall", "dallo", "dalla", "dai", "dagli", "dalle", "in", "nel", "nell", "nello",
        "nella", "nei", "negli", "nelle", "su", "sul", "sull", "sullo", "sulla", "sui", "sugli", "sulle", "con", "per",
        "tra", "fra",
    )
    private val ARTICLES = setOf("il", "lo", "la", "i", "gli", "le", "un", "uno", "una")

    /** One word, number or currency sign; [key] is how a word compares, "McDonald's" as "mcdonald", "l'altro" as "altro". */
    private class Token(val text: String, val range: IntRange, previous: Token?) {
        private val parts = text.split('\'', '’')
        val key = parts.maxBy { it.length }.searchKey()
        val cents = if (text[0].isLetter()) null else Money.parse(text)
        val writesCents = cents != null && Money.writesCents(text)
        /** After "a", "per" and the like, also with an article between ("per la casa"), or elided as in "dell'auto". */
        val afterPreposition: Boolean = previous != null &&
            (previous.key in PREPOSITIONS || (previous.key in ARTICLES && previous.afterPreposition)) ||
            (parts.size > 1 && parts.first().searchKey() in PREPOSITIONS)
    }

    private class Amount(val cents: Long, val at: List<Int>)

    private enum class Match { MISSPELT, ABBREVIATED, EXACT }

    fun parse(text: String, categories: List<Category>, today: LocalDate): TypedLine {
        val tokens = tokens(text)
        val currency = tokens.indices.filter { tokens[it].key in CURRENCY }
        val amount = amount(tokens, currency)
            ?: return if (tokens.count { it.cents != null } > 1) TypedLine.UnclearAmount else TypedLine.NoAmount
        val (days, dayAt) = daysBack(tokens)
        val taken = (currency + amount.at + dayAt).toSet()
        val words = tokens.indices.filter { it !in taken && tokens[it].cents == null && tokens[it].key.length >= 2 }
        val category = category(tokens, words, categories.filter { it.kind == CategoryKind.EXPENSE })
        val nameAt = category?.let { nameOf(tokens, words, it) }.orEmpty()
        val note = note(text, (taken + nameAt).map { tokens[it].range })
        return TypedLine.Expense(amount.cents, category, note, today.minus(days, DateTimeUnit.DAY), nameAt.isNotEmpty())
    }

    /** Numbers keep "," and "." between digits, or before them as in ",50"; words keep an apostrophe between letters. */
    private fun tokens(s: String): List<Token> {
        fun digit(i: Int) = i in s.indices && s[i] in '0'..'9'
        fun letter(i: Int) = i in s.indices && s[i].isLetter()
        fun point(i: Int) = i in s.indices && s[i] in ".,"
        val out = mutableListOf<Token>()
        var i = 0
        while (i < s.length) {
            val start = i
            when {
                digit(i) || (point(i) && digit(i + 1)) -> {
                    i++
                    while (digit(i) || (point(i) && digit(i - 1) && digit(i + 1))) i++
                }
                letter(i) -> while (letter(i) || (i < s.length && s[i] in "'’" && letter(i + 1))) i++
                s[i] in "€\$£" -> i++
                else -> { i++; continue }
            }
            out += Token(s.substring(start, i), start until i, out.lastOrNull())
        }
        return out
    }

    /** The number next to a currency sign, else the first with cents, else the only number; null when unclear. */
    private fun amount(tokens: List<Token>, currency: List<Int>): Amount? {
        val numbers = tokens.indices.mapNotNull { i -> tokens[i].cents?.let { Amount(it, listOf(i)) } }
        val marked = numbers.firstOrNull { a -> a.at[0] - 1 in currency || a.at[0] + 1 in currency }
        if (marked != null) return eurosAndCents(tokens, marked) ?: marked
        return numbers.firstOrNull { tokens[it.at[0]].writesCents } ?: numbers.singleOrNull()
    }

    /** "3€50" is 3,50 €. */
    private fun eurosAndCents(tokens: List<Token>, euros: Amount): Amount? {
        val i = euros.at[0]
        val sign = tokens.getOrNull(i + 1) ?: return null
        val cents = tokens.getOrNull(i + 2) ?: return null
        val glued = sign.range.first == tokens[i].range.last + 1 && cents.range.first == sign.range.last + 1
        val twoDigits = cents.text.length == 2 && cents.text.all { it in '0'..'9' }
        if (sign.key !in CURRENCY || !glued || !twoDigits || tokens[i].writesCents) return null
        return Amount(euros.cents + cents.text.toLong(), listOf(i, i + 1, i + 2))
    }

    /** How many days "ieri" or "l'altro ieri" move the date back, and the words that said so. */
    private fun daysBack(tokens: List<Token>): Pair<Int, List<Int>> {
        val at = tokens.indexOfFirst { it.key == "ieri" || it.key == "altroieri" }
        return when {
            at < 0 -> 0 to emptyList()
            tokens[at].key == "altroieri" -> 2 to listOf(at)
            tokens.getOrNull(at - 1)?.key == "altro" -> 2 to listOf(at - 1, at)
            else -> 1 to listOf(at)
        }
    }

    /**
     * The category the [words] name, else the one they hint at, else the catch-all. A name of several words names
     * it when all of them are typed, or when it is typed whole, prepositions and all ("roba da vestire").
     */
    private fun category(tokens: List<Token>, words: List<Int>, expense: List<Category>): Category? {
        val catchAll = Defaults.catchAll(expense)
        val choices = expense - setOfNotNull(catchAll)
        val naming = words.filter { !tokens[it].afterPreposition }
        fun names(c: Category, i: Int): Match? {
            val labels = labels(c)
            val best = labels.mapNotNull { match(tokens[i].key, it) }.maxOrNull() ?: return null
            return best.takeIf { labels.all { l -> naming.any { match(tokens[it].key, l) != null } } }
        }
        val byWord = naming.firstNotNullOfOrNull { i ->
            choices.mapNotNull { c -> names(c, i)?.let { c to it } }
                .maxWithOrNull(compareBy<Pair<Category, Match>>({ labels(it.first).size }, { it.second }))
                ?.let { i to it.first }
        }
        val byPhrase = choices.mapNotNull { c -> phrase(tokens, c)?.let { it.first to c } }.minByOrNull { it.first }
        return listOfNotNull(byWord, byPhrase).minByOrNull { it.first }?.second
            ?: words.firstNotNullOfOrNull { i ->
                Defaults.iconFor(tokens[i].key)?.let { icon -> choices.firstOrNull { it.icon == icon } }
            }
            ?: catchAll
    }

    /** Where a name of several words is typed whole, one word after the other. */
    private fun phrase(tokens: List<Token>, c: Category): IntRange? {
        val name = nameWords(c)
        if (name.size < 2) return null
        val start = (0..tokens.size - name.size).firstOrNull { s ->
            name.indices.all { k -> match(tokens[s + k].key, name[k]) != null }
        }
        return start?.let { it until it + name.size }
    }

    /** The words that name [c]: "cena a casa" keeps its "casa", "roba da vestire" all goes. */
    private fun nameOf(tokens: List<Token>, words: List<Int>, c: Category): List<Int> {
        val hits = words.filter { i -> !tokens[i].afterPreposition && labels(c).any { match(tokens[i].key, it) != null } }
        return (hits + phrase(tokens, c)?.toList().orEmpty()).distinct()
    }

    private fun nameWords(c: Category) = c.name.searchKey().split(' ', '-', '/').filter { it.isNotEmpty() }

    /** The words of a name a typed word is matched against: all of a one-word name, else those of 3 letters or more. */
    private fun labels(c: Category): List<String> {
        val words = nameWords(c)
        return if (words.size == 1) words else words.filter { it.length >= 3 }
    }

    private fun match(word: String, label: String): Match? = when {
        word == label -> Match.EXACT
        word.length >= 4 && label.startsWith(word) -> Match.ABBREVIATED
        similar(word, label) -> Match.MISSPELT
        else -> null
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
