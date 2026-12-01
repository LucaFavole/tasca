package app.tasca

import app.tasca.data.LookThrough
import app.tasca.data.TopHolding
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Sector
import app.tasca.io.ExtraEtf
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

/** Each map of [actual] has the keys of [expected], with values within 1e-9. */
internal fun <K> assertNear(expected: Map<K, Double>, actual: Map<K, Double>, message: String? = null) {
    assertEquals(expected.keys, actual.keys, message)
    for ((k, v) in expected) assertTrue(abs(v - actual.getValue(k)) < 1e-9, "$message: $k is ${actual[k]}, expected $v")
}

class ExtraEtfTest {
    @Test fun anEquityEtfHasItsCountriesSectorsSizesCurrenciesAndLargestPositions() {
        val vwce = ExtraEtf.parse(EXTRAETF_VWCE, "IE00BK5BQT80")
        assertEquals("Vanguard FTSE All-World UCITS ETF (Acc)", vwce.name)
        assertEquals(0.14, vwce.terPct)
        assertEquals(LocalDate(2026, 10, 31), vwce.asOf)
        assertNear(mapOf(AssetClass.STOCKS to 0.9995435, AssetClass.OTHER to 0.0005499), vwce.assets, "preferred shares count as other")
        assertNear(mapOf(CapSize.LARGE to 0.8175574, CapSize.MID to 0.1755993, CapSize.SMALL to 0.0037969), vwce.sizes)
        assertEquals(11, vwce.sectors.size)
        assertEquals(0.0492973, vwce.sectors.getValue(Sector.CONSUMER_DEFENSIVE), 1e-12, "extraETF's consumer_defense")
        assertEquals(0.0175465, vwce.sectors.getValue(Sector.REAL_ESTATE), 1e-12)
        assertEquals(53, vwce.countries.size, "countries at 0% are left out")
        assertEquals(0.627517261629934, vwce.countries.getValue("US"), 1e-12, "a fraction of the stock part")
        assertEquals(99.94936 / 99.95435, vwce.countries.values.sum(), 1e-12, "the country percents sum to 99.94936 of a 99.95435% stock part")
        assertEquals(39, vwce.currencies.size)
        assertEquals(0.6336719093610308, vwce.currencies.getValue("USD"), 1e-12)
        assertEquals(10, vwce.top.size)
        assertEquals("Apple" to "US0378331005", vwce.top.first().let { it.name to it.isin })
        assertEquals(0.0480394, vwce.top.first().weight, 1e-12)
    }

    @Test fun aBondEtfHasNoStockData() {
        val aggh = ExtraEtf.parse(EXTRAETF_AGGH, "IE00BDBRDM35")
        assertNear(
            mapOf(AssetClass.BONDS to 0.9886528, AssetClass.CASH to 0.0326294, AssetClass.OTHER to 0.0000363),
            aggh.assets,
            "convertibles are left out; preferred shares count as other",
        )
        assertEquals(emptyMap(), aggh.countries, "only stock countries are read")
        assertEquals(emptyMap(), aggh.sectors)
        assertEquals(emptyMap(), aggh.sizes)
        assertEquals(emptyList(), aggh.top, "its largest positions are bonds and a fund, not companies")
        assertEquals(0.1, aggh.terPct)
    }

    @Test fun aSmallCapEtfIsMostlySmall() {
        val wsml = ExtraEtf.parse(EXTRAETF_WSML, "IE00BF4RFH31")
        assertNear(mapOf(CapSize.LARGE to 0.0048376, CapSize.MID to 0.3154546, CapSize.SMALL to 0.6651203), wsml.sizes)
    }

    @Test fun aMoneyMarketFundIsCashAndAnEtcIsCommodities() {
        val xeon = ExtraEtf.parse(EXTRAETF_XEON, "LU0290358497")
        assertEquals(mapOf(AssetClass.CASH to 1.0), xeon.assets, "its mix is all other; its asset class says money market")
        assertEquals(emptyMap(), xeon.countries)
        assertEquals(emptyMap(), xeon.currencies, "extraETF's currency is Unbekannt")
        assertEquals(emptyList(), xeon.top, "its one position is a swap")
        assertEquals(mapOf(AssetClass.COMMODITIES to 1.0), ExtraEtf.parse(EXTRAETF_GOLD, "IE00B4ND3602").assets)
    }

    @Test fun aHedgedFundsCurrencyForwardsAreNotCash() {
        fun assets(vararg mix: Pair<String, Double>) = ExtraEtf.parse(
            """{"count":1,"results":[{"isin":"IE00B3ZW0K18","asset_class":2,"portfolio_breakdown":{"asset_allocation_exposure_list":[""" +
                mix.joinToString(",") { """{"code":"${it.first}","value":${it.second}}""" } + "]}}]}",
            "IE00B3ZW0K18",
        ).assets
        assertEquals(mapOf(AssetClass.STOCKS to 1.0), assets("stock" to 101.29265, "cash" to 112.86297), "iShares S&P 500 EUR Hedged")
        assertNear(
            mapOf(AssetClass.STOCKS to 100.34452 / 100.38253, AssetClass.OTHER to 0.03801 / 100.38253),
            assets("stock" to 100.34452, "cash" to 102.56174, "other" to 0.03801),
            "iShares MSCI World EUR Hedged: stocks and other are scaled to the whole",
        )
        assertEquals(mapOf(AssetClass.BONDS to 1.0), assets("bond" to 101.88322, "cash" to 105.26691), "iShares J.P. Morgan EM Bond EUR Hedged")
        assertNear(mapOf(AssetClass.STOCKS to 0.95, AssetClass.CASH to 0.05), assets("stock" to 95.0, "cash" to 120.0), "cash is the rest")
        assertNear(
            mapOf(AssetClass.BONDS to 0.9886528, AssetClass.CASH to 0.0326294),
            assets("bond" to 98.86528, "cash" to 3.26294),
            "a mix a little over the whole is left as it is",
        )
    }

    @Test fun onlyTheOtherShareTakesTheFundsClass() {
        fun assets(assetClass: Int, vararg mix: Pair<String, Double>) = ExtraEtf.parse(
            """{"count":1,"results":[{"isin":"LU0292106753","asset_class":$assetClass,"portfolio_breakdown":{"asset_allocation_exposure_list":[""" +
                mix.joinToString(",") { """{"code":"${it.first}","value":${it.second}}""" } + "]}}]}",
            "LU0292106753",
        ).assets
        assertEquals(mapOf(AssetClass.OTHER to 1.0), assets(2, "other" to 100.0), "a short or leveraged swap ETF holds no stocks of its own")
        assertNear(
            mapOf(AssetClass.COMMODITIES to 0.9682387, AssetClass.BONDS to 0.0314966, AssetClass.CASH to 0.0002647),
            assets(4, "bond" to 3.14966, "cash" to 0.02647, "other" to 96.82387),
            "iShares Diversified Commodity Swap",
        )
        assertEquals(mapOf(AssetClass.COMMODITIES to 1.0), assets(4), "Xetra-Gold sends no mix at all")
        assertEquals(emptyMap(), assets(2), "an equity fund without a mix has none")
        assertEquals(mapOf(AssetClass.OTHER to 1.0), assets(4, "preferred" to 100.0), "preferred shares are never commodities")
    }

    @Test fun aSwapBasedEtfReportsItsIndex() {
        val spx = ExtraEtf.parse(EXTRAETF_SP500_SWAP, "IE00B3YCGJ38")
        assertEquals(mapOf(AssetClass.STOCKS to 1.0), spx.assets)
        assertEquals(0.9952327, spx.countries.getValue("US"), 1e-12)
        assertEquals(11, spx.sectors.size)
        assertEquals(emptyList(), spx.top)
    }

    @Test fun aTerOutsideZeroToTwentyPercentIsUnknown() {
        fun ter(value: String) = ExtraEtf.parse(
            """{"count":1,"results":[{"isin":"IE00BK5BQT80","ter":$value,"portfolio_breakdown":{}}]}""", "IE00BK5BQT80",
        ).terPct
        assertEquals(0.14, ter("0.14"))
        assertEquals(null, ter("-0.1"))
        assertEquals(null, ter("250"))
        assertEquals(null, ter("1e400"))
    }

    @Test fun anUnknownIsinOrAnotherFundIsEmpty() {
        assertEquals(LookThrough(), ExtraEtf.parse(EXTRAETF_NOT_FOUND, "US78462F1030"))
        assertEquals(LookThrough(), ExtraEtf.parse(EXTRAETF_VWCE, "IE00B4L5Y983"))
    }

    @Test fun anAnswerOfAnotherShapeFails() {
        for (json in listOf("{}", "[]", "Service unavailable", """{"results":"none"}""", """{"count":1,"results":[{"isin":"IE00BK5BQT80"}]}""")) {
            assertFails(json) { ExtraEtf.parse(json, "IE00BK5BQT80") }
        }
    }

    @Test fun missingOrMistypedFieldsReadAsUnknown() {
        val json = """{"count":1,"results":[{"isin":"IE00BK5BQT80","fondname":7,"ter":"0.2","asset_class":"x","portfolio_breakdown":{
            "asset_allocation_exposure_list":[{"code":"stock","value":"60"},{"code":"bond","value":null},{"code":7,"value":40}],
            "country_stocks_exposure_list":[{"code":"US","value":30},{"code":null,"value":10},{"code":"usa","value":5},{"code":"JP"}],
            "global_stock_exposure_list":{"technology":1},"marketcap_giant":"x","marketcap_large":50,"marketcap_small":null,
            "currency_allocations":[{"code":"USD","value":-1}],"items":[{"name":"A","isin":"bad","weight":2,"breakdown_type":"stock"},{"name":"B","breakdown_type":"stock"},
                {"name":"C","weight":250,"breakdown_type":"stock"},{"name":"D","weight":-3,"breakdown_type":"stock"}],
            "index_date_last_update":"31.10.2026"}}]}"""
        assertEquals(
            LookThrough(
                assets = mapOf(AssetClass.STOCKS to 0.6), countries = mapOf("US" to 0.5), sizes = mapOf(CapSize.LARGE to 0.5),
                top = listOf(TopHolding("A", null, 0.02), TopHolding("C", null, 1.0)), terPct = 0.2,
            ),
            ExtraEtf.parse(json, "IE00BK5BQT80"),
        )
    }
}
