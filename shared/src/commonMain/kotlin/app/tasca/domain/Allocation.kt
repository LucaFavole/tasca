package app.tasca.domain

import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
import kotlinx.datetime.LocalDate
import kotlin.math.floor
import kotlin.math.roundToLong

/** What a fund holds: shares, bonds, cash and money market, commodities such as gold, or anything else. */
enum class AssetClass(val label: String) {
    STOCKS("Stocks"),
    BONDS("Bonds"),
    CASH("Cash and money market"),
    COMMODITIES("Commodities"),
    OTHER("Other"),
}

/** Morningstar's sectors, as Yahoo and extraETF name them. */
enum class Sector(val label: String) {
    TECHNOLOGY("Technology"),
    FINANCIAL_SERVICES("Financial services"),
    HEALTHCARE("Healthcare"),
    CONSUMER_CYCLICAL("Consumer cyclical"),
    INDUSTRIALS("Industrials"),
    COMMUNICATION_SERVICES("Communication services"),
    CONSUMER_DEFENSIVE("Consumer defensive"),
    ENERGY("Energy"),
    BASIC_MATERIALS("Basic materials"),
    REAL_ESTATE("Real estate"),
    UTILITIES("Utilities");

    companion object {
        /** Reads "real_estate", "realestate" and "real-estate" alike, and extraETF's "consumer_defense". */
        fun of(key: String): Sector? = when (val k = key.filter { it.isLetter() }.lowercase()) {
            "consumerdefense" -> CONSUMER_DEFENSIVE
            else -> entries.firstOrNull { it.name.filter(Char::isLetter).lowercase() == k }
        }
    }
}

/** A company's size by market value. */
enum class CapSize(val label: String) {
    LARGE("Large cap"),
    MID("Mid cap"),
    SMALL("Small cap");

    companion object {
        /** 10 bn USD and over is large, 2 to 10 bn mid, under 2 bn small. */
        fun ofUsd(marketCap: Double): CapSize = when {
            marketCap >= 10e9 -> LARGE
            marketCap >= 2e9 -> MID
            else -> SMALL
        }
    }
}

/** One row of a breakdown; a null [key] is the Unknown, Other or No data row. */
data class Slice<K>(val key: K?, val cents: Long, val pct: Double)

/** A company the portfolio holds, directly or through its funds' largest positions; [pct] is of the stock part. */
data class Company(val name: String, val isin: String?, val cents: Long, val pct: Double)

/**
 * The portfolio split many ways. Each slice list adds up to its total to the cent, largest first with the null row
 * last. [assets] splits the whole value. Every other list splits only the stock part, [stockCents]: what the holdings
 * hold in stocks, a holding whose asset mix is unknown counting in full. [leftOutCents] is the rest: bonds, cash and
 * money market, commodities. [countries] and [currencies] are keyed by ISO code.
 * [topCompanies] are the ten largest companies known, with [Company.pct] of [stockCents]; a lower bound, since only
 * each fund's ten largest positions are known.
 * [averageTerPct] and [yearlyCostCents] are over the whole value. [asOf] spans the dates of the fund portfolios the
 * data describes.
 * [missingTer], [missingIsin] and [missingCountries] list symbols, largest first: funds without a TER; funds without
 * an ISIN, unless their data says they hold no stocks; and holdings with a stock part whose countries are unknown.
 * [hasFundData] is false while no held symbol has a fund row yet.
 */
data class Breakdown(
    val stockCents: Long,
    val leftOutCents: Long,
    val assets: List<Slice<AssetClass>>,
    val regions: List<Slice<Region>>,
    val countries: List<Slice<String>>,
    val markets: List<Slice<Market>>,
    val sectors: List<Slice<Sector>>,
    val sizes: List<Slice<CapSize>>,
    val currencies: List<Slice<String>>,
    val topCompanies: List<Company>,
    val averageTerPct: Double?,
    val yearlyCostCents: Long,
    val asOf: ClosedRange<LocalDate>?,
    val missingTer: List<String>,
    val missingIsin: List<String>,
    val missingCountries: List<String>,
    val hasFundData: Boolean,
)

/** Splits a portfolio by what its holdings are made of, and works out what its funds cost. */
object Allocation {
    private const val TOP_COMPANIES = 10

    /**
     * Each holding weighs its value at its quote in the app currency, or its cost without one; holdings of the same
     * symbol add up. A symbol without a row in [funds] counts as a fund nothing is known about.
     * The asset mix splits each holding's value; every other list splits its stock part only, so bond, money market
     * and commodity funds stay out of them. A holding whose asset mix is unknown counts in full as stocks, in the
     * No data rows where it has no data. Regions and markets come from the countries. The TER average is over the
     * funds that have one.
     */
    fun of(holdings: List<Holding>, quotes: Map<String, Quote>, funds: List<Fund>): Breakdown {
        val fundBySymbol = funds.associateBy { it.symbol }
        val held = holdings.groupBy { it.symbol }
            .map { (symbol, hs) -> Held(symbol, hs.first().name, hs.sumOf { it.valueCents(quotes[symbol]) }) }
            .sortedByDescending { it.cents }
        val total = held.sumOf { it.cents }
        val assets = HashMap<AssetClass?, Double>()
        val sectors = HashMap<Sector?, Double>()
        val sizes = HashMap<CapSize?, Double>()
        val countries = HashMap<String?, Double>()
        val currencies = HashMap<String?, Double>()
        val companies = LinkedHashMap<String, Owned>()
        var stocks = 0.0
        var terWeight = 0L
        var terSum = 0.0
        val dates = mutableListOf<LocalDate>()
        val missingTer = mutableListOf<String>()
        val missingIsin = mutableListOf<String>()
        val missingCountries = mutableListOf<String>()
        for ((symbol, name, cents) in held) {
            if (cents <= 0) continue
            val e = fundBySymbol[symbol]?.exposure(name, quotes[symbol]?.currency) ?: Exposure.UNKNOWN
            val value = cents.toDouble()
            spread(assets, value, e.assets)
            val stockPart = value * e.stockShare
            stocks += stockPart
            spread(sectors, stockPart, e.sectors)
            spread(sizes, stockPart, e.sizes)
            spread(countries, stockPart, e.countries)
            spread(currencies, stockPart, e.currencies)
            for (t in e.top) {
                val key = t.isin ?: if (e.isFund) "name:" + t.name.lowercase() else "symbol:$symbol"
                companies.getOrPut(key) { Owned(t.name, t.isin) }.amount += value * t.weight
            }
            if (stockPart > 0) e.asOf?.let { dates += it }
            if (stockPart > 0 && e.countries.isEmpty()) missingCountries += symbol
            if (!e.isFund) continue
            if (e.terPct != null) { terWeight += cents; terSum += value * e.terPct } else missingTer += symbol
            if (e.isin == null && stockPart > 0) missingIsin += symbol
        }
        val stockCents = stocks.roundToLong()
        val regions = countries.entries.groupingBy { it.key?.let(Region::of) }.fold(0.0) { sum, c -> sum + c.value }
        val markets = regions.entries.groupingBy { it.key?.market }.fold(0.0) { sum, r -> sum + r.value }
        return Breakdown(
            stockCents = stockCents,
            leftOutCents = total - stockCents,
            assets = slices(assets, total),
            regions = slices(regions, stockCents),
            countries = slices(countries, stockCents),
            markets = slices(markets, stockCents),
            sectors = slices(sectors, stockCents),
            sizes = slices(sizes, stockCents),
            currencies = slices(currencies, stockCents),
            topCompanies = companies.values.sortedByDescending { it.amount }.take(TOP_COMPANIES).map {
                val c = it.amount.roundToLong()
                Company(it.name, it.isin, c, if (stockCents > 0) c * 100.0 / stockCents else 0.0)
            },
            averageTerPct = if (terWeight > 0) terSum / terWeight else null,
            yearlyCostCents = (terSum / 100).roundToLong(),
            asOf = if (dates.isEmpty()) null else dates.min()..dates.max(),
            missingTer = missingTer,
            missingIsin = missingIsin,
            missingCountries = missingCountries,
            hasFundData = holdings.any { it.symbol in fundBySymbol },
        )
    }

    private data class Held(val symbol: String, val name: String, val cents: Long)

    private class Owned(val name: String, val isin: String?) {
        var amount = 0.0
    }

    /**
     * Adds [value] split by [fractions] into [into]; the part they leave unclassified, all of it when they are empty,
     * goes to the null key. Fractions summing to more than 1 are scaled down to 1.
     */
    private fun <K> spread(into: HashMap<K?, Double>, value: Double, fractions: Map<K, Double>) {
        if (value <= 0) return
        val sum = fractions.values.sum()
        val scale = if (sum > 1) 1 / sum else 1.0
        for ((k, f) in fractions) into[k] = (into[k] ?: 0.0) + value * f * scale
        val rest = value * (1 - sum * scale)
        if (rest > value * 1e-9) into[null] = (into[null] ?: 0.0) + rest
    }

    /** [amounts] scaled to [totalCents] by largest remainder, so the cents add up to it exactly. */
    private fun <K : Comparable<K>> slices(amounts: Map<K?, Double>, totalCents: Long): List<Slice<K>> {
        val sum = amounts.values.sum()
        if (totalCents <= 0 || sum <= 0) return emptyList()
        val exact = amounts.mapValues { it.value / sum * totalCents }
        val cents = exact.mapValues { floor(it.value).toLong() }.toMutableMap()
        val left = totalCents - cents.values.sum()
        exact.entries.sortedWith(compareByDescending<Map.Entry<K?, Double>> { it.value - floor(it.value) }.thenBy(nullsLast()) { it.key })
            .take(left.toInt())
            .forEach { cents[it.key] = cents.getValue(it.key) + 1 }
        return cents.filterValues { it > 0 }
            .map { (k, c) -> Slice(k, c, c * 100.0 / totalCents) }
            .sortedWith(compareBy<Slice<K>> { it.key == null }.thenByDescending { it.cents }.thenBy(nullsLast()) { it.key })
    }
}
