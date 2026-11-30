package app.tasca.domain

import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.Quote
import kotlin.math.floor
import kotlin.math.roundToLong

/** What a fund holds: shares, bonds, cash or anything else. */
enum class AssetClass(val label: String) { STOCKS("Stocks"), BONDS("Bonds"), CASH("Cash"), OTHER("Other") }

/** Morningstar's sectors, as Yahoo names them in a fund's weightings and a stock's profile. */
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
        /** Reads "real_estate", "realestate" and "real-estate" alike, the three spellings Yahoo uses. */
        fun ofYahoo(key: String): Sector? = key.filter { it.isLetter() }.lowercase()
            .let { k -> entries.firstOrNull { it.name.filter(Char::isLetter).lowercase() == k } }
    }
}

/** MSCI's split of the world into five buckets. */
enum class Region(val label: String) {
    NORTH_AMERICA("North America"),
    EUROPE("Europe"),
    JAPAN("Japan"),
    PACIFIC("Asia-Pacific developed"),
    EMERGING("Emerging markets");

    companion object {
        private val byCountry = buildMap {
            for (c in listOf("United States", "Canada")) put(c, NORTH_AMERICA)
            for (c in listOf(
                "Austria", "Belgium", "Denmark", "Finland", "France", "Germany", "Ireland", "Israel", "Italy", "Netherlands",
                "Norway", "Portugal", "Spain", "Sweden", "Switzerland", "United Kingdom", "Luxembourg", "Jersey", "Guernsey", "Isle of Man",
            )) put(c, EUROPE)
            put("Japan", JAPAN)
            for (c in listOf("Australia", "Hong Kong", "Singapore", "New Zealand")) put(c, PACIFIC)
        }

        /** The region of a company's home country as Yahoo writes it, "Italy" for example; any other country is emerging. */
        fun ofCountry(country: String): Region? = if (country.isBlank()) null else byCountry[country.trim()] ?: EMERGING

        /** A typed split is all blank, or percents that add up to 100 give or take half a point. */
        fun isValidSplit(percents: Map<Region, Double>): Boolean =
            percents.isEmpty() || (percents.values.all { it >= 0 } && percents.values.sum() in 99.5..100.5)
    }
}

/** What one instrument is made of; every map holds fractions summing to 1, or is empty when unknown. */
private data class Exposure(
    val assets: Map<AssetClass, Double>,
    val sectors: Map<Sector, Double>,
    val regions: Map<Region, Double>,
    val terPct: Double?,
    val isFund: Boolean,
) {
    companion object {
        /** An instrument nothing is known about yet, taken to be a fund so that it asks for its TER and regions. */
        val UNKNOWN = Exposure(emptyMap(), emptyMap(), emptyMap(), null, isFund = true)
    }
}

/**
 * A single stock is all stocks, in its own sector and its country's region, with no TER. A fund takes Yahoo's
 * asset mix and sectors and the regions the user typed; the user's TER wins over Yahoo's.
 */
private fun Fund.exposure(): Exposure =
    if (yahoo.isStock) Exposure(
        mapOf(AssetClass.STOCKS to 1.0), yahoo.sectors.normalized(), listOfNotNull(Region.ofCountry(yahoo.country)).associateWith { 1.0 },
        terPct = null, isFund = false,
    )
    else Exposure(
        yahoo.assets.normalized(), yahoo.sectors.normalized(), typed.regions.normalized(), typed.terPct ?: yahoo.yahooTerPct, isFund = true,
    )

private fun <K> Map<K, Double>.normalized(): Map<K, Double> {
    val positive = mapValues { it.value.coerceAtLeast(0.0) }.filterValues { it > 0 }
    val sum = positive.values.sum()
    return positive.mapValues { it.value / sum }
}

/** One row of a breakdown; a null [key] is the Unknown, No data or Not set row. */
data class Slice<K>(val key: K?, val cents: Long, val pct: Double)

/**
 * The portfolio split three ways, each list largest first with the null row last, and what it costs a year.
 * [missingTer] and [missingRegion] are the funds without a TER or a region split, largest first.
 * [hasFundData] is false while no held symbol has a fund row yet.
 */
data class Breakdown(
    val assets: List<Slice<AssetClass>>,
    val sectors: List<Slice<Sector>>,
    val regions: List<Slice<Region>>,
    val averageTerPct: Double?,
    val yearlyCostCents: Long,
    val missingTer: List<String>,
    val missingRegion: List<String>,
    val hasFundData: Boolean,
)

/** Splits a portfolio by asset class, region and sector, and works out what its funds cost. */
object Allocation {
    /**
     * Each holding weighs its value at its quote in the app currency, or its cost without one; holdings of the same
     * symbol add up. A symbol without a row in [funds] counts as a fund nothing is known about.
     * Assets and regions split the whole value; sectors split the stock part. A holding whose asset mix is unknown
     * counts in full towards the sectors, spread over its sectors when it has them and in No data when it has none.
     * The TER average is over the funds that have one.
     */
    fun of(holdings: List<Holding>, quotes: Map<String, Quote>, funds: List<Fund>): Breakdown {
        val exposures = funds.associate { it.symbol to it.exposure() }
        val bySymbol = holdings.groupingBy { it.symbol }.fold(0L) { sum, h -> sum + h.valueCents(quotes[h.symbol]) }
            .entries.sortedByDescending { it.value }
        val total = bySymbol.sumOf { it.value }
        val assets = HashMap<AssetClass?, Double>()
        val sectors = HashMap<Sector?, Double>()
        val regions = HashMap<Region?, Double>()
        var terWeight = 0L
        var terSum = 0.0
        val missingTer = mutableListOf<String>()
        val missingRegion = mutableListOf<String>()
        for ((symbol, cents) in bySymbol) {
            if (cents <= 0) continue
            val e = exposures[symbol] ?: Exposure.UNKNOWN
            val value = cents.toDouble()
            spread(assets, value, e.assets)
            val stockPart = if (e.assets.isEmpty()) value else value * (e.assets[AssetClass.STOCKS] ?: 0.0)
            spread(sectors, stockPart, e.sectors)
            spread(regions, value, e.regions)
            if (e.isFund) {
                if (e.terPct != null) { terWeight += cents; terSum += value * e.terPct } else missingTer += symbol
                if (e.regions.isEmpty()) missingRegion += symbol
            }
        }
        return Breakdown(
            slices(assets, total),
            slices(sectors, sectors.values.sum().roundToLong()),
            slices(regions, total),
            if (terWeight > 0) terSum / terWeight else null,
            (terSum / 100).roundToLong(),
            missingTer,
            missingRegion,
            hasFundData = holdings.any { it.symbol in exposures },
        )
    }

    private fun <K> spread(into: HashMap<K?, Double>, value: Double, fractions: Map<K, Double>) {
        if (value <= 0) return
        if (fractions.isEmpty()) into[null] = (into[null] ?: 0.0) + value
        else for ((k, f) in fractions) into[k] = (into[k] ?: 0.0) + value * f
    }

    /** [amounts] scaled to [totalCents] by largest remainder, so the cents add up to it exactly. */
    private fun <K : Enum<K>> slices(amounts: Map<K?, Double>, totalCents: Long): List<Slice<K>> {
        val sum = amounts.values.sum()
        if (totalCents <= 0 || sum <= 0) return emptyList()
        val exact = amounts.mapValues { it.value / sum * totalCents }
        val cents = exact.mapValues { floor(it.value).toLong() }.toMutableMap()
        val left = totalCents - cents.values.sum()
        exact.entries.sortedWith(compareByDescending<Map.Entry<K?, Double>> { it.value - floor(it.value) }.thenBy { it.key?.ordinal })
            .take(left.toInt())
            .forEach { cents[it.key] = cents.getValue(it.key) + 1 }
        return cents.filterValues { it > 0 }
            .map { (k, c) -> Slice(k, c, c * 100.0 / totalCents) }
            .sortedWith(compareBy<Slice<K>> { it.key == null }.thenByDescending { it.cents }.thenBy { it.key?.ordinal })
    }
}
