package app.tasca.io

import app.tasca.domain.AssetClass
import app.tasca.domain.Sector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

data class SymbolHit(val symbol: String, val name: String, val exchange: String, val type: String)

/** A price in the instrument's own currency, already corrected for quotes in pence. */
data class Price(val symbol: String, val price: Double, val previousClose: Double?, val currency: String)

/**
 * What Yahoo knows about an instrument's make-up: [type] is its quoteType, such as ETF or EQUITY; [assets] and
 * [sectors] are fractions, empty when Yahoo has none; a single stock has its own sector at 1 and its [country].
 */
data class FundProfile(
    val type: String,
    val assets: Map<AssetClass, Double>,
    val sectors: Map<Sector, Double>,
    val country: String,
    val terPct: Double?,
)

/** Yahoo Finance's public endpoints: symbol search (by ISIN, ticker or name), last price and fund make-up. */
object Yahoo {
    /** How requests go out; tests put canned responses here. Changing it drops the session. */
    internal var http: (url: String, cookie: String?) -> HttpResponse = ::httpGet
        set(value) { field = value; session = null }

    /** The cookie and crumb the fund endpoint asks for, kept until Yahoo refuses the crumb. */
    private var session: Pair<String, String>? = null

    private fun get(url: String): String = http(url, null).body

    private const val SEARCH = "https://query2.finance.yahoo.com/v1/finance/search?quotesCount=10&newsCount=0&q="

    private val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")

    /**
     * An ISIN search often returns only a foreign listing, so the fund's name is searched too and the
     * listings are merged with euro exchanges first.
     */
    fun search(query: String): List<SymbolHit> {
        val q = query.trim()
        val direct = parseSearch(get(SEARCH + enc(q)))
        if (!ISIN.matches(q.uppercase()) || direct.isEmpty()) return direct
        val byName = runCatching { parseSearch(get(SEARCH + enc(direct.first().name))) }.getOrDefault(emptyList())
        return rank(direct + byName)
    }

    private val exchangeOrder = listOf("XETRA", "Milan", "Paris", "Amsterdam", "Brussels", "Vienna", "Swiss", "London")

    fun rank(hits: List<SymbolHit>): List<SymbolHit> = hits
        .distinctBy { it.symbol }
        .filterNot { it.name.contains("iNAV", ignoreCase = true) }
        .sortedBy { h -> exchangeOrder.indexOf(h.exchange).let { if (it < 0) exchangeOrder.size else it } }

    fun price(symbol: String): Price =
        parseChart(get("https://query1.finance.yahoo.com/v8/finance/chart/${enc(symbol)}?range=1d&interval=1d"))

    /** How many units of [to] one unit of [from] is worth. */
    fun rate(from: String, to: String): Double = if (from == to) 1.0 else price("$from$to=X").price

    /** The make-up of [symbol], or null when Yahoo has no such quote. */
    fun fundProfile(symbol: String): FundProfile? {
        val url = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/${enc(symbol)}" +
            "?modules=quoteType,topHoldings,fundProfile,assetProfile&crumb="
        val first = session ?: newSession()
        val json = http(url + enc(first.second), first.first).body
        if (!isInvalidCrumb(json)) return parseFundProfile(json)
        val fresh = newSession()
        return parseFundProfile(http(url + enc(fresh.second), fresh.first).body)
    }

    private fun newSession(): Pair<String, String> {
        session = null
        val cookie = http("https://fc.yahoo.com", null).cookies.firstOrNull { it.startsWith("A3=") }
            ?: error("Yahoo gave no session cookie")
        val crumb = http("https://query2.finance.yahoo.com/v1/test/getcrumb", cookie).body.trim()
        check(crumb.isNotEmpty() && crumb.none { it.isWhitespace() || it == '{' }) { "Yahoo gave no crumb" }
        return (cookie to crumb).also { session = it }
    }

    private fun isInvalidCrumb(json: String): Boolean =
        runCatching { Json.parseToJsonElement(json).jsonObject["finance"].error()?.optString("description") == "Invalid Crumb" }
            .getOrDefault(false)

    private fun JsonElement?.error(): JsonObject? = (this as? JsonObject)?.get("error") as? JsonObject

    fun parseFundProfile(json: String): FundProfile? {
        val root = Json.parseToJsonElement(json).jsonObject
        val summary = root["quoteSummary"] as? JsonObject
            ?: error(root["finance"].error()?.optString("description") ?: "No fund data")
        val result = (summary["result"] as? JsonArray)?.getOrNull(0) as? JsonObject
        if (result == null) {
            val e = summary.error()
            return if (e?.optString("code") == "Not Found") null else error(e?.optString("description") ?: "No fund data")
        }
        val type = result.obj("quoteType")?.optString("quoteType").orEmpty()
        val holdings = result.obj("topHoldings")
        val profile = result.obj("assetProfile")
        val assets = if (holdings == null) emptyMap() else listOf(
            AssetClass.STOCKS to holdings.raw("stockPosition"),
            AssetClass.BONDS to holdings.raw("bondPosition"),
            AssetClass.CASH to holdings.raw("cashPosition"),
            AssetClass.OTHER to holdings.raw("otherPosition"),
            AssetClass.OTHER to holdings.raw("preferredPosition"),
        ).groupingBy { it.first }.fold(0.0) { sum, p -> sum + (p.second ?: 0.0) }.filterValues { it > 0 }
        val weightings = (holdings?.get("sectorWeightings") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .flatMap { it.entries }
            .mapNotNull { (key, v) -> Sector.ofYahoo(key)?.let { s -> (v as? JsonObject)?.raw()?.let { s to it } } }
            .filter { it.second > 0 }.toMap()
        val ownSector = profile?.optString("sectorKey")?.let(Sector::ofYahoo)
        return FundProfile(
            type = type,
            assets = assets,
            sectors = if (ownSector != null && type == "EQUITY") mapOf(ownSector to 1.0) else weightings,
            country = profile?.optString("country").orEmpty(),
            terPct = result.obj("fundProfile")?.obj("feesExpensesInvestment")?.obj("annualReportExpenseRatio")?.raw()?.times(100),
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    /** The "raw" number of a Yahoo value such as {"raw": 0.002, "fmt": "0.20%"}; null when it is {}. */
    private fun JsonObject.raw(): Double? = (this["raw"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toDoubleOrNull()

    private fun JsonObject.raw(key: String): Double? = obj(key)?.raw()

    fun parseSearch(json: String): List<SymbolHit> {
        val quotes = Json.parseToJsonElement(json).jsonObject["quotes"] as? JsonArray ?: return emptyList()
        return quotes.map { it as? JsonObject ?: error("Not an object: $it") }
            .filter { "symbol" in it && it.optBoolean("isYahooFinance", true) }
            .map {
                SymbolHit(
                    symbol = it.string("symbol"),
                    name = it.optString("longname").ifEmpty { it.optString("shortname") }.ifEmpty { it.string("symbol") },
                    exchange = it.optString("exchDisp").ifEmpty { it.optString("exchange") },
                    type = it.optString("typeDisp"),
                )
            }
    }

    fun parseChart(json: String): Price {
        val chart = Json.parseToJsonElement(json).jsonObject.getValue("chart").jsonObject
        val result = (chart["result"] as? JsonArray)?.getOrNull(0) as? JsonObject
            ?: error((chart["error"] as? JsonObject)?.optString("description") ?: "No price found")
        val meta = result.getValue("meta").jsonObject
        val raw = meta.double("regularMarketPrice")
        val prev = if ("chartPreviousClose" in meta) meta.double("chartPreviousClose") else null
        val currency = meta.optString("currency", "EUR")
        val pence = currency == "GBp" || currency == "GBX"
        val div = if (pence) 100.0 else 1.0
        return Price(meta.optString("symbol"), raw / div, prev?.div(div), if (pence) "GBP" else currency)
    }

    // Reads values the way Android's org.json did, which this code used before: a JSON null reads as "null".
    private fun JsonElement.asText(): String = if (this is JsonPrimitive) content else toString()

    private fun JsonObject.string(key: String): String = getValue(key).asText()

    private fun JsonObject.optString(key: String, fallback: String = ""): String = this[key]?.asText() ?: fallback

    private fun JsonObject.optBoolean(key: String, fallback: Boolean): Boolean {
        val v = this[key] as? JsonPrimitive ?: return fallback
        if (v is JsonNull) return fallback
        return v.content.lowercase().toBooleanStrictOrNull() ?: fallback
    }

    private fun JsonObject.double(key: String): Double {
        val v = getValue(key)
        if (v !is JsonPrimitive || v is JsonNull) error("$key is not a number")
        return v.content.toDouble()
    }

    /** As java.net.URLEncoder encodes form values in UTF-8. */
    internal fun enc(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            when {
                c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_" -> append(c)
                c == ' ' -> append('+')
                else -> append('%').append(HEX[(b.toInt() shr 4) and 0xF]).append(HEX[b.toInt() and 0xF])
            }
        }
    }

    private const val HEX = "0123456789ABCDEF"
}

/** The body of a response, error bodies too, and the cookies it set as "name=value". */
internal class HttpResponse(val body: String, val cookies: List<String> = emptyList())

/** A GET to [url] with a browser user agent, 10 second timeouts and [cookie] as its Cookie header. */
internal expect fun httpGet(url: String, cookie: String?): HttpResponse
