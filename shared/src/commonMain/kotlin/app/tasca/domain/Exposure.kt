package app.tasca.domain

import app.tasca.data.Fund
import app.tasca.data.TopHolding
import kotlinx.datetime.LocalDate

/**
 * What one instrument is made of. [assets] are fractions of the whole, [stockShare] the part in stocks, 1 when the
 * asset mix is unknown. The other maps are fractions of the stock part: [sectors], [sizes] and [currencies] sum to 1
 * or are empty when unknown; [countries] sum to at most 1, the rest being unclassified. [top] weights are of the whole.
 */
internal class Exposure(
    val assets: Map<AssetClass, Double>,
    val stockShare: Double,
    val sectors: Map<Sector, Double>,
    val sizes: Map<CapSize, Double>,
    val countries: Map<String, Double>,
    val currencies: Map<String, Double>,
    val top: List<TopHolding>,
    val terPct: Double?,
    val isFund: Boolean,
    val isin: String?,
    val asOf: LocalDate?,
) {
    companion object {
        /** An instrument nothing is known about yet, taken to be a fund so that it asks for its TER and ISIN. */
        val UNKNOWN = Exposure(emptyMap(), 1.0, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyList(), null, true, null, null)
    }
}

/**
 * extraETF's data, which only an ISIN brings, makes it a fund whatever Yahoo's type. Otherwise a single stock is all
 * stocks: its own sector, size, country and trading [currency], one company called [name], no TER; and a
 * cryptocurrency, currency or the like is all Other, with no TER or ISIN to ask for. Anything else, an unknown
 * instrument too, is a fund. A fund takes each group of data from extraETF when it has it and from Yahoo otherwise;
 * the user's TER wins over both. A fund's currencies are of the whole fund, applied to its stock part.
 */
internal fun Fund.exposure(name: String, currency: String?): Exposure = when {
    extraEtf.isEmpty && yahoo.isStock -> Exposure(
        assets = mapOf(AssetClass.STOCKS to 1.0),
        stockShare = 1.0,
        sectors = yahoo.sectors.normalized(),
        sizes = yahoo.marketCapUsd?.let { mapOf(CapSize.ofUsd(it) to 1.0) }.orEmpty(),
        countries = Countries.code(yahoo.country)?.let { mapOf(it to 1.0) }.orEmpty(),
        currencies = currency?.let { mapOf(it to 1.0) }.orEmpty(),
        top = listOf(TopHolding(name, isin, 1.0)),
        terPct = null,
        isFund = false,
        isin = isin,
        asOf = null,
    )
    extraEtf.isEmpty && yahoo.isOther -> Exposure(
        mapOf(AssetClass.OTHER to 1.0), 0.0, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyList(), null, false, isin, null,
    )
    else -> extraEtf.assets.ifEmpty { yahoo.assets }.normalized().let { assets ->
        Exposure(
            assets = assets,
            stockShare = if (assets.isEmpty()) 1.0 else assets[AssetClass.STOCKS] ?: 0.0,
            sectors = extraEtf.sectors.ifEmpty { yahoo.sectors }.normalized(),
            sizes = extraEtf.sizes.normalized(),
            countries = extraEtf.countries,
            currencies = extraEtf.currencies.normalized(),
            top = extraEtf.top,
            terPct = typed.terPct ?: extraEtf.terPct ?: yahoo.yahooTerPct,
            isFund = true,
            isin = isin,
            asOf = extraEtf.asOf,
        )
    }
}

private fun <K> Map<K, Double>.normalized(): Map<K, Double> {
    val positive = filterValues { it > 0 }
    val sum = positive.values.sum()
    return positive.mapValues { it.value / sum }
}
