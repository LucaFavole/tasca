package app.tasca.data

object Palette {
    /** The colours a category or an account can take, in the picker's order, each with the name a screen reader says for it. */
    val names: Map<Int, String> = listOf(
        0xFF6C63FF to "Indigo", 0xFFFF6B6B to "Coral", 0xFF4ECDC4 to "Turquoise", 0xFFFFB347 to "Orange",
        0xFFA66CFF to "Purple", 0xFF3DDC97 to "Mint", 0xFFFF8FAB to "Pink", 0xFF5DA9E9 to "Sky blue",
        0xFFE9C46A to "Mustard", 0xFF2A9D8F to "Teal", 0xFFF4A261 to "Apricot", 0xFF8D99AE to "Grey",
        0xFFB5179E to "Magenta", 0xFF06D6A0 to "Emerald", 0xFFEF476F to "Raspberry", 0xFF118AB2 to "Ocean blue",
    ).associate { (c, name) -> c.toInt() to name }

    val colors: List<Int> = names.keys.toList()

    fun at(i: Int): Int = colors[i.mod(colors.size)]
}

/**
 * Default categories, and the keyword table that styles categories created by an import and guesses the category
 * of a spoken, typed or scanned word.
 */
object Defaults {
    /** [hints] are everyday words for things of this style; they only guess a category, they never style one. */
    private data class Style(
        val keywords: List<String>, val icon: String, val color: Int, val hints: List<String> = emptyList(),
    ) {
        /** Whether [word] starts with a keyword or hint; a three-letter one like "bar" must be the whole word. */
        fun matches(word: String) = (keywords + hints).any { k -> if (k.length < 4) word == k else word.startsWith(k) }
    }

    private val styles = listOf(
        Style(
            listOf("casa", "home", "affitto", "rent", "housing", "deposit"), "home", 7,
            hints = listOf("mutuo", "condomin", "ikea", "arred"),
        ),
        Style(
            listOf("svago", "fun", "leisure", "divertimento"), "celebration", 5,
            hints = listOf("cinema", "concert", "teatr", "museo", "musei", "aperitiv", "discotec"),
        ),
        Style(
            listOf(
                "aliment", "grocer", "spesa", "food", "esselunga", "conad", "coop", "lidl", "carrefour", "eurospin", "penny",
                "aldi", "despar", "famila", "iper", "supermerc", "pam",
            ),
            "cart", 2, hints = listOf("cibo", "frutta", "verdur", "macell", "panific"),
        ),
        Style(listOf("caff", "coffee", "bar"), "coffee", 3, hints = listOf("colazion", "cornett", "cappucc", "brioch")),
        Style(
            listOf("ristor", "restaurant", "mensa", "pranzo", "cena", "pizzer", "trattor", "osteria"), "restaurant", 10,
            hints = listOf("pizza", "sushi", "kebab", "panin", "burger", "mcdonald"),
        ),
        Style(listOf("wolt", "deliver", "glovo", "deliveroo"), "delivery", 13),
        Style(
            listOf("trasport", "transport", "bus", "treno", "auto", "car"), "bus", 15,
            hints = listOf("benzin", "carburant", "diesel", "metro", "taxi", "uber", "parchegg", "autostrad", "pedagg"),
        ),
        Style(
            listOf("salute", "health", "medic", "farmac"), "health", 1,
            hints = listOf("dentist", "dottor", "ospedal", "oculist", "fisioter"),
        ),
        Style(
            listOf("istruz", "educat", "school", "univ", "corso"), "school", 12,
            hints = listOf("libri", "libro", "quadern"),
        ),
        Style(listOf("regal", "gift"), "gift", 6, hints = listOf("compleann")),
        Style(listOf("famigl", "family"), "family", 14),
        Style(
            listOf("fisic", "sport", "gym", "palestra", "fitness"), "fitness", 9,
            hints = listOf("piscin", "calcett", "padel", "tennis"),
        ),
        Style(
            listOf("vestir", "cloth", "abbigl", "scarpe"), "clothes", 10,
            hints = listOf("vestit", "magli", "pantalon", "giacc", "jeans"),
        ),
        Style(listOf("rimbors", "refund"), "receipt", 8),
        Style(listOf("persi", "lost"), "money_off", 11),
        Style(listOf("stipend", "salary", "salario", "paga"), "work", 5),
        Style(listOf("interess", "interest", "dividend"), "bank", 2),
        Style(listOf("commission", "fee"), "receipt", 11),
        Style(listOf("tasse", "tax", "impost"), "bank", 1),
        Style(listOf("plusval", "minusval", "capital gain"), "invest", 0),
        Style(listOf("risparm", "saving", "invest"), "savings", 0),
        Style(listOf("bolle", "bill", "utilit", "luce", "gas"), "bolt", 3, hints = listOf("internet", "fibra")),
        Style(
            listOf("abbonam", "subscri", "netflix", "spotify"), "subscriptions", 4,
            hints = listOf("disney", "dazn", "icloud", "youtube"),
        ),
        Style(
            listOf("viagg", "travel", "volo", "flight", "vacanz"), "flight", 7,
            hints = listOf("hotel", "alberg", "airbnb", "aereo", "ryanair", "booking", "ostell"),
        ),
        Style(
            listOf("tecno", "tech", "phone", "telefon"), "phone", 15,
            hints = listOf("ricaric", "iphone", "smartphone", "cellular"),
        ),
        Style(listOf("animal", "pet"), "pets", 9, hints = listOf("veterin", "crocchett")),
    )

    fun styleFor(name: String, fallbackIndex: Int): Pair<String, Int> {
        val n = name.lowercase()
        val s = styles.firstOrNull { st -> st.keywords.any { n.contains(it) } }
        return if (s != null) s.icon to Palette.at(s.color) else "category" to Palette.at(fallbackIndex)
    }

    /** The icon of the style the lowercase [word] names, e.g. "spesa" or "frutta" give the cart. */
    fun iconFor(word: String): String? = styles.firstOrNull { it.matches(word) }?.icon

    /** The category for anything else: the one called Altro or Other, else the one with Altro's icon. */
    fun catchAll(categories: List<Category>): Category? =
        categories.firstOrNull { it.name.trim().lowercase() in CATCH_ALL } ?: categories.firstOrNull { it.icon == "other" }

    private val CATCH_ALL = setOf("altro", "other")

    /** The expense category a sale at a loss records the loss into, made by the first such sale. */
    const val LOSSES = "Minusvalenze"

    /** The expense category a trade's fee is recorded into, made by the first trade with a fee. */
    const val FEES = "Commissioni"

    /** The expense category the tax on a sale's gain is recorded into, made by the first such sale. */
    const val TAX = "Tasse"

    /** The income category a sale at a gain records the gain into, made by the first such sale. */
    const val GAINS = "Plusvalenze"

    private val expenseNames = listOf(
        "Casa", "Alimentari", "Caffè", "Svago", "Trasporti", "Salute", "Istruzione", "Regali",
        "Famiglia", "Attività fisica", "Roba da vestire", "Bollette", "Abbonamenti", "Viaggi", "Altro",
    )
    private val incomeNames = listOf("Stipendio", "Regalo", "Interessi", "Rimborsi", "Altro")

    fun categories(): List<Category> =
        expenseNames.mapIndexed { i, n -> category(n, CategoryKind.EXPENSE, i) } +
            incomeNames.mapIndexed { i, n -> category(n, CategoryKind.INCOME, i + 3) }

    fun category(name: String, kind: CategoryKind, index: Int): Category {
        val (icon, color) = styleFor(name, index)
        return Category(name = name, kind = kind, color = color, icon = if (name == "Altro") "other" else icon)
    }

    fun account(name: String, index: Int) = Account(
        name = name, color = Palette.at(index), icon = if (name.lowercase().contains("risparm")) "savings" else "wallet",
    )
}
