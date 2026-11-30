package app.tasca.io

import app.tasca.domain.Isin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** One instrument in an onvista search answer; [type] is onvista's entityType, such as FUND or STOCK. */
data class OnvistaHit(val type: String, val isin: String, val symbol: String, val name: String)

/** Reads onvista's search answers and matches a holding to exactly one fund; [OnvistaClient] makes the requests. */
object Onvista {
    /** Words that tell share classes of the same fund apart, which hold the same portfolio. */
    private val SHARE_CLASS_WORDS = setOf(
        "ucits", "etf", "usd", "eur", "gbp", "chf", "jpy", "acc", "accumulating", "accumulation",
        "dis", "dist", "distributing", "distribution", "1c", "1d", "hedged",
    )

    /** The hits in a search answer; none when onvista found nothing. Fails when the answer is not onvista's. */
    fun parseSearch(json: String): List<OnvistaHit> {
        val root = Json.parseToJsonElement(json) as? JsonObject ?: error("Not an onvista answer")
        return root.array("list").mapNotNull { h ->
            val isin = h.text("isin")?.let(Isin::parse) ?: return@mapNotNull null
            OnvistaHit(h.text("entityType").orEmpty(), isin, h.text("symbol").orEmpty(), h.text("name").orEmpty())
        }
    }

    /** The ISIN of the one fund whose symbol is [ticker]; null when there is none or more than one. */
    fun matchTicker(hits: List<OnvistaHit>, ticker: String): String? =
        hits.filter { it.type == "FUND" && it.symbol.equals(ticker, ignoreCase = true) }.map { it.isin }.distinct().singleOrNull()

    /**
     * The ISIN of the one fund whose name is [name] once case, punctuation and share-class words are set aside; null
     * when there is none or more than one, as when a search returns sibling funds on other indexes.
     */
    fun matchName(hits: List<OnvistaHit>, name: String): String? {
        val key = comparable(name).ifEmpty { return null }
        return hits.filter { it.type == "FUND" && comparable(it.name) == key }.map { it.isin }.distinct().singleOrNull()
    }

    private fun comparable(name: String): String = name.lowercase()
        .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        .split(' ').filter { it.isNotEmpty() && it !in SHARE_CLASS_WORDS }
        .joinToString(" ")
}

/** onvista over the network, only to find a fund's ISIN from its Yahoo symbol or name. */
class OnvistaClient(private val http: Http = ::httpGet) {
    /**
     * The ISIN of the fund with Yahoo [symbol] and Yahoo's [name] for it, when exactly one fund matches: first by the
     * ticker, the symbol before its exchange suffix, then by name. Null when in doubt, since a wrong match would show
     * another fund's countries. Throws [SourceUnavailable] when onvista doesn't answer.
     */
    fun findIsin(symbol: String, name: String): String? {
        val ticker = symbol.substringBefore('.').trim()
        if (ticker.isNotEmpty()) Onvista.matchTicker(search(ticker), ticker)?.let { return it }
        return if (name.isBlank()) null else Onvista.matchName(search(name.trim()), name)
    }

    private fun search(text: String): List<OnvistaHit> = Onvista.parseSearch(http.fetch(SEARCH + Yahoo.enc(text)).body)

    private companion object {
        const val SEARCH = "https://api.onvista.de/api/v1/instruments/query?searchValue="
    }
}
