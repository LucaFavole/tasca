package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.Region
import app.tasca.domain.Sector
import app.tasca.io.HttpResponse
import app.tasca.io.Yahoo
import app.tasca.io.httpGet
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

// Yahoo's quoteSummary answers of 2026-11-30, cut down to the fields the parser reads.
private const val SWDA_JSON = """{"quoteSummary":{"result":[{"assetProfile":{},"fundProfile":{"legalType":"Exchange Traded Fund","feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.002,"fmt":"0.20%"}}},"topHoldings":{"cashPosition":{"raw":0.0046,"fmt":"0.46%"},"stockPosition":{"raw":0.995,"fmt":"99.50%"},"bondPosition":{"raw":0.0,"fmt":"0.00%"},"otherPosition":{"raw":4.0E-4,"fmt":"0.04%"},"preferredPosition":{"raw":0.0,"fmt":"0.00%"},"convertiblePosition":{"raw":0.0,"fmt":"0.00%"},"sectorWeightings":[{"realestate":{"raw":0.0161,"fmt":"1.61%"}},{"consumer_cyclical":{"raw":0.0861,"fmt":"8.61%"}},{"basic_materials":{"raw":0.03,"fmt":"3.00%"}},{"consumer_defensive":{"raw":0.052699998,"fmt":"5.27%"}},{"technology":{"raw":0.306,"fmt":"30.60%"}},{"communication_services":{"raw":0.0729,"fmt":"7.29%"}},{"financial_services":{"raw":0.16,"fmt":"16.00%"}},{"utilities":{"raw":0.024300002,"fmt":"2.43%"}},{"industrials":{"raw":0.1039,"fmt":"10.39%"}},{"energy":{"raw":0.0461,"fmt":"4.61%"}},{"healthcare":{"raw":0.1019,"fmt":"10.19%"}}]},"quoteType":{"exchange":"MIL","quoteType":"ETF","symbol":"SWDA.MI","longName":"iShares Core MSCI World UCITS ETF USD (Acc)"}}],"error":null}}"""

private const val VWCE_JSON = """{"quoteSummary":{"result":[{"assetProfile":{},"fundProfile":{"legalType":"Exchange Traded Fund","feesExpensesInvestment":{"annualReportExpenseRatio":{}}},"topHoldings":{"cashPosition":{"raw":0.0,"fmt":"0.00%"},"stockPosition":{"raw":0.9995,"fmt":"99.95%"},"bondPosition":{"raw":0.0,"fmt":"0.00%"},"otherPosition":{"raw":2.9999999E-4,"fmt":"0.03%"},"preferredPosition":{"raw":2.0E-4,"fmt":"0.02%"},"convertiblePosition":{"raw":0.0,"fmt":"0.00%"},"sectorWeightings":[{"realestate":{"raw":0.0176,"fmt":"1.76%"}},{"consumer_cyclical":{"raw":0.0867,"fmt":"8.67%"}},{"basic_materials":{"raw":0.0336,"fmt":"3.36%"}},{"consumer_defensive":{"raw":0.0494,"fmt":"4.94%"}},{"technology":{"raw":0.3149,"fmt":"31.49%"}},{"communication_services":{"raw":0.070700005,"fmt":"7.07%"}},{"financial_services":{"raw":0.16549999,"fmt":"16.55%"}},{"utilities":{"raw":0.024300002,"fmt":"2.43%"}},{"industrials":{"raw":0.100600004,"fmt":"10.06%"}},{"energy":{"raw":0.0448,"fmt":"4.48%"}},{"healthcare":{"raw":0.0921,"fmt":"9.21%"}}]},"quoteType":{"exchange":"GER","quoteType":"ETF","symbol":"VWCE.DE","longName":"Vanguard FTSE All-World UCITS ETF USD Accumulation"}}],"error":null}}"""

private const val AGGH_JSON = """{"quoteSummary":{"result":[{"assetProfile":{},"fundProfile":{"legalType":"Exchange Traded Fund","feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.001,"fmt":"0.10%"}}},"topHoldings":{"cashPosition":{"raw":0.0085,"fmt":"0.85%"},"stockPosition":{"raw":0.0,"fmt":"0.00%"},"bondPosition":{"raw":0.9915,"fmt":"99.15%"},"otherPosition":{"raw":0.0,"fmt":"0.00%"},"preferredPosition":{"raw":0.0,"fmt":"0.00%"},"convertiblePosition":{"raw":1.0E-4,"fmt":"0.01%"},"sectorWeightings":[]},"quoteType":{"exchange":"MIL","quoteType":"ETF","symbol":"AGGH.MI","longName":"iShares Core Global Aggregate Bond UCITS ETF EUR Hedged (Acc)"}}],"error":null}}"""

private const val ENEL_JSON = """{"quoteSummary":{"result":[{"assetProfile":{"country":"Italy","sector":"Utilities","sectorKey":"utilities"},"quoteType":{"exchange":"MIL","quoteType":"EQUITY","symbol":"ENEL.MI","longName":"Enel SpA"}}],"error":null}}"""

private const val INVALID_CRUMB_JSON = """{"finance":{"result":null,"error":{"code":"Unauthorized","description":"Invalid Crumb"}}}"""

private const val UNKNOWN_JSON = """{"quoteSummary":{"result":null,"error":{"code":"Not Found","description":"Quote not found for symbol: NOPE123XYZ.MI"}}}"""

private fun chart(symbol: String, price: Double) =
    """{"chart":{"result":[{"meta":{"symbol":"$symbol","currency":"EUR","regularMarketPrice":$price}}]}}"""

private const val DAY = 86_400_000L

class FundDataTest {
    /** Every request the fake Yahoo received, as url and cookie. */
    private val requests = mutableListOf<Pair<String, String?>>()

    private fun fakeYahoo(answer: (url: String, cookie: String?) -> HttpResponse) {
        Yahoo.http = { url, cookie -> requests += url to cookie; answer(url, cookie) }
    }

    @AfterTest fun realYahoo() { Yahoo.http = ::httpGet }

    @Test fun anEtfWithItsTer() {
        assertEquals(
            FundProfile(
                type = "ETF",
                assets = mapOf(AssetClass.STOCKS to 0.995, AssetClass.CASH to 0.0046, AssetClass.OTHER to 4.0E-4),
                sectors = mapOf(
                    Sector.REAL_ESTATE to 0.0161, Sector.CONSUMER_CYCLICAL to 0.0861, Sector.BASIC_MATERIALS to 0.03,
                    Sector.CONSUMER_DEFENSIVE to 0.052699998, Sector.TECHNOLOGY to 0.306, Sector.COMMUNICATION_SERVICES to 0.0729,
                    Sector.FINANCIAL_SERVICES to 0.16, Sector.UTILITIES to 0.024300002, Sector.INDUSTRIALS to 0.1039,
                    Sector.ENERGY to 0.0461, Sector.HEALTHCARE to 0.1019,
                ),
                country = "",
                yahooTerPct = 0.2,
            ),
            Yahoo.parseFundProfile(SWDA_JSON),
        )
    }

    @Test fun anEtfWithoutTerCountsPreferredSharesAsOther() {
        val vwce = Yahoo.parseFundProfile(VWCE_JSON)
        assertNull(vwce.yahooTerPct)
        assertEquals(mapOf(AssetClass.STOCKS to 0.9995, AssetClass.OTHER to 2.9999999E-4 + 2.0E-4), vwce.assets)
        assertEquals(11, vwce.sectors.size)
        assertEquals(0.3149, vwce.sectors[Sector.TECHNOLOGY])
    }

    @Test fun aBondEtfHasNoSectors() {
        assertEquals(
            FundProfile("ETF", mapOf(AssetClass.BONDS to 0.9915, AssetClass.CASH to 0.0085), emptyMap(), "", 0.1),
            Yahoo.parseFundProfile(AGGH_JSON),
        )
    }

    @Test fun aStockHasItsCountryAndSector() {
        assertEquals(
            FundProfile("EQUITY", emptyMap(), mapOf(Sector.UTILITIES to 1.0), "Italy", null),
            Yahoo.parseFundProfile(ENEL_JSON),
        )
    }

    @Test fun anUnknownSymbolHasNoProfileAndOtherErrorsFail() {
        assertEquals(FundProfile(), Yahoo.parseFundProfile(UNKNOWN_JSON))
        assertEquals("Invalid Crumb", assertFailsWith<IllegalStateException> { Yahoo.parseFundProfile(INVALID_CRUMB_JSON) }.message)
    }

    @Test fun aRefusedCrumbIsFetchedAgainOnceAndThenKept() {
        var session = 0
        fakeYahoo { url, cookie ->
            when {
                url == "https://fc.yahoo.com" -> HttpResponse("", listOf("B=other", "A3=d=s${++session}"))
                url.endsWith("/getcrumb") -> HttpResponse("crumb/$session")
                cookie == "A3=d=s1" -> HttpResponse(INVALID_CRUMB_JSON)
                url.contains("/SWDA.MI?") -> HttpResponse(SWDA_JSON)
                else -> HttpResponse(ENEL_JSON)
            }
        }
        assertEquals(0.2, Yahoo.fundProfile("SWDA.MI").yahooTerPct)
        assertEquals("Italy", Yahoo.fundProfile("ENEL.MI").country)
        val summary = "https://query2.finance.yahoo.com/v10/finance/quoteSummary"
        val modules = "?modules=quoteType,topHoldings,fundProfile,assetProfile&crumb="
        assertEquals(
            listOf(
                "https://fc.yahoo.com" to null,
                "https://query2.finance.yahoo.com/v1/test/getcrumb" to "A3=d=s1",
                "$summary/SWDA.MI${modules}crumb%2F1" to "A3=d=s1",
                "https://fc.yahoo.com" to null,
                "https://query2.finance.yahoo.com/v1/test/getcrumb" to "A3=d=s2",
                "$summary/SWDA.MI${modules}crumb%2F2" to "A3=d=s2",
                "$summary/ENEL.MI${modules}crumb%2F2" to "A3=d=s2",
            ),
            requests,
        )
    }

    @Test fun aCrumbRefusedTwiceFails() {
        fakeYahoo { url, _ ->
            when {
                url == "https://fc.yahoo.com" -> HttpResponse("", listOf("A3=d=s"))
                url.endsWith("/getcrumb") -> HttpResponse("crumb")
                else -> HttpResponse(INVALID_CRUMB_JSON)
            }
        }
        assertFailsWith<IllegalStateException> { Yahoo.fundProfile("SWDA.MI") }
        assertEquals(6, requests.size)
    }

    private val ledger = inMemoryLedger()
    private val dao = ledger.dao

    @AfterTest fun close() = ledger.close()

    private val now = 1_800_000_000_000L

    private fun market(url: String) = when {
        url == "https://fc.yahoo.com" -> HttpResponse("", listOf("A3=d=s"))
        url.endsWith("/getcrumb") -> HttpResponse("crumb")
        url.contains("/chart/SWDA.MI?") -> HttpResponse(chart("SWDA.MI", 100.0))
        url.contains("/chart/VWCE.DE?") -> HttpResponse(chart("VWCE.DE", 120.0))
        url.contains("/chart/ENEL.MI?") -> HttpResponse(chart("ENEL.MI", 8.0))
        url.contains("/chart/") -> HttpResponse("""{"chart":{"result":null,"error":{"description":"No data found"}}}""")
        url.contains("/quoteSummary/SWDA.MI?") -> HttpResponse(SWDA_JSON)
        url.contains("/quoteSummary/ENEL.MI?") -> HttpResponse(ENEL_JSON)
        url.contains("/quoteSummary/NOPE.MI?") -> HttpResponse(UNKNOWN_JSON)
        else -> error("Unexpected $url")
    }

    private suspend fun hold(vararg symbols: String) {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        for (s in symbols) dao.upsertHolding(Holding(accountId = main, symbol = s, name = s, quantity = 1.0, investedCents = 10_000))
    }

    @Test fun aRefreshFetchesStaleFundDataAndKeepsWhatTheUserTyped() = runTest {
        hold("SWDA.MI", "SWDA.MI", "VWCE.DE", "ENEL.MI", "NOPE.MI")
        val typed = mapOf(Region.NORTH_AMERICA to 70.0, Region.EUROPE to 30.0)
        dao.upsertFund(Fund("SWDA.MI", FundProfile(type = "ETF", yahooTerPct = 0.5), TypedDetails(0.12, typed), now - 31 * DAY))
        val recent = Fund("VWCE.DE", FundProfile(type = "ETF"), fetchedAt = now - 10 * DAY)
        dao.upsertFund(recent)
        fakeYahoo { url, _ -> market(url) }

        assertEquals(listOf("NOPE.MI"), ledger.refreshQuotes("EUR", now))

        val swda = Yahoo.parseFundProfile(SWDA_JSON)
        assertEquals(
            listOf(
                Fund("ENEL.MI", FundProfile("EQUITY", emptyMap(), mapOf(Sector.UTILITIES to 1.0), "Italy", null), fetchedAt = now),
                Fund("NOPE.MI", fetchedAt = now),
                Fund("SWDA.MI", swda, TypedDetails(0.12, typed), now),
                recent,
            ),
            dao.funds(),
        )
        assertEquals(listOf("ENEL.MI", "SWDA.MI", "VWCE.DE"), dao.quotes().map { it.symbol }.sorted())
        assertEquals(0, requests.count { it.first.contains("/quoteSummary/VWCE.DE") })
    }

    @Test fun aFailingFundFetchLeavesThePriceRefreshAsItWas() = runTest {
        hold("SWDA.MI", "NOPE.MI")
        fakeYahoo { url, _ -> if (url == "https://fc.yahoo.com") error("Offline") else market(url) }

        assertEquals(listOf("NOPE.MI"), ledger.refreshQuotes("EUR", now))

        assertEquals(listOf("SWDA.MI" to 100.0), dao.quotes().map { it.symbol to it.price })
        assertEquals(emptyList(), dao.funds())
    }

    @Test fun theUsersDetailsAreSavedForTheSymbolAndChecked() = runTest {
        dao.upsertFund(Fund("SWDA.MI", FundProfile(type = "ETF", yahooTerPct = 0.2), fetchedAt = now))
        val split = mapOf(Region.NORTH_AMERICA to 72.4, Region.EUROPE to 15.1, Region.JAPAN to 5.5, Region.PACIFIC to 3.0, Region.EMERGING to 4.2)
        ledger.saveFundDetails("SWDA.MI", TypedDetails(0.12, split))
        ledger.saveFundDetails("VWCE.DE", TypedDetails(0.19))
        assertEquals(
            listOf(
                Fund("SWDA.MI", FundProfile(type = "ETF", yahooTerPct = 0.2), TypedDetails(0.12, split), now),
                Fund("VWCE.DE", typed = TypedDetails(0.19)),
            ),
            dao.funds(),
        )
        assertFailsWith<IllegalArgumentException> { ledger.saveFundDetails("SWDA.MI", TypedDetails(null, mapOf(Region.EUROPE to 90.0))) }
        assertEquals(0.12, dao.fund("SWDA.MI")!!.typed.terPct)
    }
}
