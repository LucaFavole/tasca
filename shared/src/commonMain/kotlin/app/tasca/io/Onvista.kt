package app.tasca.io

import app.tasca.domain.Isin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** One instrument in an onvista search answer; [type] is onvista's entityType, such as FUND or STOCK. */
data class OnvistaHit(val type: String, val isin: String?, val symbol: String, val name: String)

/**
 * Reads onvista's search answers and matches a holding to exactly one fund; [OnvistaClient] makes the requests.
 * A fund matches only when its name is the holding's, by [FundName]: a ticker alone can be another fund's.
 */
object Onvista {
    /** onvista sends at most this many hits, so a full answer may leave out a second fund with the same name. */
    private const val PAGE = 10

    /** The hits in a search answer; none when onvista found nothing. Fails when the answer is not onvista's. */
    fun parseSearch(json: String): List<OnvistaHit> {
        val root = Json.parseToJsonElement(json) as? JsonObject ?: error("Not an onvista answer")
        return root.array("list").map { h ->
            OnvistaHit(h.text("entityType").orEmpty(), h.text("isin")?.let(Isin::parse), h.text("symbol").orEmpty(), h.text("name").orEmpty())
        }
    }

    /**
     * The ISIN of the one fund whose symbol is [ticker] and whose name is [name]; null when there is none or more than
     * one. onvista's symbol is a German ticker, which on another exchange can be an unrelated fund's.
     */
    fun matchTicker(hits: List<OnvistaHit>, ticker: String, name: String): String? =
        single(hits.filter { it.symbol.equals(ticker, ignoreCase = true) }, name)

    /**
     * The ISIN of the one fund whose name is [name]; null when there is none or more than one, as for the Acc and Dist
     * classes of one fund, or when the answer is full and another may be missing from it.
     */
    fun matchName(hits: List<OnvistaHit>, name: String): String? = if (hits.size >= PAGE) null else single(hits, name)

    private fun single(hits: List<OnvistaHit>, name: String): String? =
        hits.filter { it.type == "FUND" && FundName.same(it.name, name) }.map { it.isin ?: return null }.distinct().singleOrNull()
}

/** onvista over the network, only to find a fund's ISIN from its Yahoo symbol and name. */
class OnvistaClient(private val http: Http = ::httpGet) {
    /**
     * The ISIN of the fund with Yahoo [symbol] and Yahoo's [name] for it, when exactly one fund with that name is
     * found: first among the hits for the ticker, the symbol before its exchange suffix, then among those for the
     * name. Null when in doubt, since a wrong match would show another fund's countries, and without a request when
     * there is no name. Throws [SourceUnavailable] when onvista doesn't answer.
     */
    fun findIsin(symbol: String, name: String): String? {
        if (name.isBlank()) return null
        val ticker = symbol.substringBefore('.').trim()
        if (ticker.isNotEmpty()) Onvista.matchTicker(search(ticker), ticker, name)?.let { return it }
        return Onvista.matchName(search(name.trim()), name)
    }

    private fun search(text: String): List<OnvistaHit> = Onvista.parseSearch(http.fetch(SEARCH + Yahoo.enc(text)).body)

    private companion object {
        const val SEARCH = "https://api.onvista.de/api/v1/instruments/query?searchValue="
    }
}
