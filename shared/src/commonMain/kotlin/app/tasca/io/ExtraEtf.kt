package app.tasca.io

import app.tasca.data.LookThrough
import app.tasca.data.TopHolding
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Isin
import app.tasca.domain.Sector
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Reads extraETF's fund detail answers; [ExtraEtfClient] makes the requests. */
object ExtraEtf {
    private val ASSET_CODES = mapOf(
        "stock" to AssetClass.STOCKS, "bond" to AssetClass.BONDS, "cash" to AssetClass.CASH, "preferred" to AssetClass.OTHER,
    )

    /**
     * What the "other" share of a fund holds, by extraETF's asset_class: money market funds and commodity ETCs report
     * what they hold as other. In a fund of any other class, such as a short or leveraged swap ETF, it stays Other.
     */
    private val OTHER_BY_FUND_CLASS = mapOf(4 to AssetClass.COMMODITIES, 5 to AssetClass.CASH)

    /**
     * What the fund with [isin] holds; empty when extraETF has no such fund (it lists no US-listed ones). Percents
     * become fractions; a field that is missing or of an unexpected type reads as unknown. Fails when the answer is
     * not extraETF's, or has no portfolio part.
     */
    fun parse(json: String, isin: String): LookThrough {
        val root = Json.parseToJsonElement(json) as? JsonObject
        val results = root?.get("results") as? JsonArray ?: error("Not an extraETF answer")
        val fund = results.firstOrNull() as? JsonObject ?: return LookThrough()
        if (fund.text("isin") != isin) return LookThrough()
        val p = fund.obj("portfolio_breakdown") ?: error("extraETF sent no portfolio for $isin")
        val other = fund.number("asset_class")?.toInt()?.let(OTHER_BY_FUND_CLASS::get) ?: AssetClass.OTHER
        val mix = p.array("asset_allocation_exposure_list").mapNotNull { a ->
            val v = a.number("value")?.takeIf { it > 0 } ?: return@mapNotNull null
            a.text("code")?.let { it to v / 100 }
        }.groupingBy { it.first }.fold(0.0) { sum, a -> sum + a.second }
            .ifEmpty { if (other == AssetClass.OTHER) emptyMap() else mapOf("other" to 1.0) }
        val assets = cashAsRest(
            mix.mapNotNull { (code, v) -> (if (code == "other") other else ASSET_CODES[code])?.let { it to v } }
                .groupingBy { it.first }.fold(0.0) { sum, a -> sum + a.second },
        )
        val sizes = listOf(
            CapSize.LARGE to p.number("marketcap_giant"), CapSize.LARGE to p.number("marketcap_large"),
            CapSize.MID to p.number("marketcap_medium"),
            CapSize.SMALL to p.number("marketcap_small"), CapSize.SMALL to p.number("marketcap_micro"),
        ).groupingBy { it.first }.fold(0.0) { sum, s -> sum + (s.second ?: 0.0) / 100 }.filterValues { it > 0 }
        return LookThrough(
            name = fund.text("fondname").orEmpty(),
            assets = assets,
            countries = ofStockPart(codes(p, "country_stocks_exposure_list", 2), mix["stock"]),
            sectors = p.array("global_stock_exposure_list").mapNotNull { s ->
                val v = s.number("value")?.takeIf { it > 0 } ?: return@mapNotNull null
                s.text("code")?.let(Sector::of)?.let { it to v / 100 }
            }.toMap(),
            sizes = sizes,
            currencies = codes(p, "currency_allocations", 3).mapValues { it.value / 100 },
            top = p.array("items").filter { it.text("breakdown_type") == "stock" }.mapNotNull { item ->
                val name = item.text("name")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
                val weight = item.number("weight")?.takeIf { it > 0 } ?: return@mapNotNull null
                TopHolding(name, item.text("isin")?.let(Isin::parse), (weight / 100).coerceAtMost(1.0))
            },
            terPct = fund.number("ter")?.takeIf(TypedDetails::isTer),
            asOf = p.text("index_date_last_update")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }

    /**
     * [parts] of a fund whose mix may count its currency forwards as cash: a currency-hedged fund reports about 100%
     * stocks or bonds plus about 100% cash. When the parts sum to more than [OVERFULL], cash is what the other parts
     * leave of the fund, never below nothing, and those are scaled down to the whole only if they alone exceed it. A
     * mix a little over the whole, from rounding or leverage, is left as it is.
     */
    private fun cashAsRest(parts: Map<AssetClass, Double>): Map<AssetClass, Double> {
        if (parts.values.sum() <= OVERFULL) return parts
        val held = parts - AssetClass.CASH
        val sum = held.values.sum()
        return if (sum >= 1) held.mapValues { it.value / sum } else held + (AssetClass.CASH to 1 - sum)
    }

    private const val OVERFULL = 1.1

    /**
     * The stock countries as fractions of the fund's stock part. The list holds percents of the whole fund, summing to
     * its [stockShare]; one that sums to more is read as percents of the stock part, and one without a known stock
     * share is taken to cover all of it.
     */
    private fun ofStockPart(pcts: Map<String, Double>, stockShare: Double?): Map<String, Double> {
        val sum = pcts.values.sum() / 100
        val base = maxOf(stockShare ?: sum, sum)
        return if (base <= 0) emptyMap() else pcts.mapValues { it.value / 100 / base }
    }

    /** The positive percents of [list] by their code of [length] capitals; entries with no such code are left out. */
    private fun codes(p: JsonObject, list: String, length: Int): Map<String, Double> = p.array(list).mapNotNull { c ->
        val code = c.text("code")?.takeIf { it.length == length && it.all { ch -> ch in 'A'..'Z' } } ?: return@mapNotNull null
        c.number("value")?.takeIf { it > 0 }?.let { code to it }
    }.groupingBy { it.first }.fold(0.0) { sum, c -> sum + c.second }
}

/** extraETF over the network: what a fund holds, by ISIN. */
class ExtraEtfClient(private val http: Http = ::httpGet) {
    /** What the fund with [isin] holds; empty when extraETF doesn't know it. Throws [SourceUnavailable] when it doesn't answer. */
    fun fund(isin: String): LookThrough = ExtraEtf.parse(http.fetch(URL + isin).body, isin)

    private companion object {
        const val URL = "https://extraetf.com/api-v2/detail/?isin="
    }
}
