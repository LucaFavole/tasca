package app.tasca.io

/**
 * Whether two sources name the same fund. Case, punctuation, word order and the words that tell share classes of
 * one portfolio apart are set aside. A currency-hedged class holds something else: "Hedged" always counts, and in a
 * hedged name so does the currency, the one it is hedged to.
 */
object FundName {
    /** Accumulating or paying out, the UCITS label, and the umbrella's number, as in "Xtrackers II". */
    private val SHARE_CLASS_WORDS = setOf(
        "ucits", "etf", "acc", "accumulating", "accumulation", "dis", "dist", "distributing", "distribution", "1c", "1d",
        "ii", "iii", "iv", "v", "vi", "vii",
    )
    private val CURRENCIES = setOf("usd", "eur", "gbp", "chf", "jpy")
    private val HEDGED = setOf("hedged", "hedge", "hdg", "h")

    /** [a] and [b] are names of the same portfolio; never when either is nothing but share-class words. */
    fun same(a: String, b: String): Boolean = key(a).let { it.isNotEmpty() && it == key(b) }

    private fun key(name: String): Set<String> {
        val words = name.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
            .split(' ').filter { it.isNotEmpty() && it !in SHARE_CLASS_WORDS }
            .map { if (it in HEDGED) "hedged" else it }
        val hedged = "hedged" in words
        return words.filterTo(HashSet()) { hedged || it !in CURRENCIES }
    }
}
