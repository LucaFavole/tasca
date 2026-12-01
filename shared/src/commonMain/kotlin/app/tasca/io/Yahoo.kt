package app.tasca.io

import app.tasca.data.FundProfile
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.Sector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * One listing a symbol search found. [isin] is the searched ISIN when Yahoo listed this hit for it, so it is that
 * security; null for a search by ticker or name, and for the funds with a similar name an ISIN search adds.
 */
data class SymbolHit(val symbol: String, val name: String, val exchange: String, val type: String, val isin: String? = null)

/** A price in the instrument's own currency, already corrected for quotes in pence, cents or agorot. */
data class Price(val symbol: String, val price: Double, val previousClose: Double?, val currency: String)

/** Reads Yahoo Finance's answers; [YahooClient] makes the requests. */
object Yahoo {
    /** Yahoo's codes for hundredths of a currency: London's pence, Johannesburg's cents, Tel Aviv's agorot. */
    private val MINOR_UNITS = mapOf("GBp" to "GBP", "GBX" to "GBP", "ZAc" to "ZAR", "ILA" to "ILS")

    private val exchangeOrder = listOf("XETRA", "Milan", "Paris", "Amsterdam", "Brussels", "Vienna", "Swiss", "London")

    fun rank(hits: List<SymbolHit>): List<SymbolHit> = hits
        .distinctBy { it.symbol }
        .filterNot { it.name.contains("iNAV", ignoreCase = true) }
        .sortedBy { h -> exchangeOrder.indexOf(h.exchange).let { if (it < 0) exchangeOrder.size else it } }

    private fun JsonElement?.error(): JsonObject? = (this as? JsonObject)?.get("error") as? JsonObject

    /**
     * The make-up in a quoteSummary answer; empty for "Quote not found". A field that is missing or of an unexpected
     * type reads as unknown. Throws [SessionRefused] for "Invalid Crumb" and fails on any other error.
     */
    fun parseFundProfile(json: String): FundProfile {
        val root = Json.parseToJsonElement(json).jsonObject
        val summary = root["quoteSummary"] as? JsonObject ?: run {
            val description = root["finance"].error()?.optString("description")
            if (description == "Invalid Crumb") throw SessionRefused(description)
            error(description ?: "No fund data")
        }
        val result = (summary["result"] as? JsonArray)?.getOrNull(0) as? JsonObject
        if (result == null) {
            val e = summary.error()
            return if (e?.optString("code") == "Not Found") FundProfile() else error(e?.optString("description") ?: "No fund data")
        }
        val type = result.obj("quoteType")?.text("quoteType").orEmpty()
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
            .mapNotNull { (key, v) -> Sector.of(key)?.let { s -> (v as? JsonObject)?.raw()?.let { s to it } } }
            .filter { it.second > 0 }.toMap()
        val ownSector = profile?.text("sectorKey")?.let(Sector::of)
        val detail = result.obj("summaryDetail")
        val capCurrency = detail?.text("currency").orEmpty()
        val cap = detail?.raw("marketCap")?.takeIf { it > 0 && capCurrency.isNotEmpty() }
        val fund = FundProfile(
            type = type,
            assets = assets,
            sectors = weightings,
            country = profile?.text("country").orEmpty(),
            yahooTerPct = result.obj("fundProfile")?.obj("feesExpensesInvestment")?.obj("annualReportExpenseRatio")?.raw()?.times(100)
                ?.takeIf(TypedDetails::isTer),
            marketCap = cap,
            // A London, Johannesburg or Tel Aviv stock's price is in hundredths, but its market cap is in whole units.
            marketCapCurrency = if (cap == null) "" else MINOR_UNITS[capCurrency] ?: capCurrency,
        )
        return if (type == "EQUITY" && ownSector != null) fund.copy(sectors = mapOf(ownSector to 1.0)) else fund
    }

    /** The "raw" number of a Yahoo value such as {"raw": 0.002, "fmt": "0.20%"}; null when it is {}. */
    private fun JsonObject.raw(): Double? = number("raw")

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
        val major = MINOR_UNITS[currency]
        val div = if (major != null) 100.0 else 1.0
        return Price(meta.optString("symbol"), raw / div, prev?.div(div), major ?: currency)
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
