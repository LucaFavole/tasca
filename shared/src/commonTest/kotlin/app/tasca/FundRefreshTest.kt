package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.TypedDetails
import app.tasca.domain.Region
import app.tasca.io.HttpResponse
import app.tasca.io.YahooClient
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DAY = 86_400_000L

class FundRefreshTest {
    /** Every url the fake Yahoo was asked for. */
    private val requests = mutableListOf<String>()

    /** What the fake Yahoo answers; each test sets it. */
    private var answer: (url: String) -> HttpResponse = { error("Unexpected $it") }

    private val ledger = inMemoryLedger(YahooClient { url, _ -> requests += url; answer(url) })
    private val dao = ledger.dao

    @AfterTest fun close() = ledger.close()

    private val now = 1_800_000_000_000L

    private fun market(url: String) = when {
        url == SESSION_URL -> HttpResponse("", listOf("A3=d=s"))
        url == CRUMB_URL -> body("crumb")
        url.contains("/chart/SWDA.MI?") -> body(chartJson("SWDA.MI", 100.0))
        url.contains("/chart/VWCE.DE?") -> body(chartJson("VWCE.DE", 120.0))
        url.contains("/chart/ENEL.MI?") -> body(chartJson("ENEL.MI", 8.0))
        url.contains("/chart/") -> body("""{"chart":{"result":null,"error":{"description":"No data found"}}}""")
        url.contains("/quoteSummary/SWDA.MI?") -> body(SWDA_JSON)
        url.contains("/quoteSummary/ENEL.MI?") -> body(ENEL_JSON)
        url.contains("/quoteSummary/NOPE.MI?") -> body(UNKNOWN_JSON)
        else -> error("Unexpected $url")
    }

    private suspend fun hold(vararg symbols: String) {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        for (s in symbols) dao.upsertHolding(Holding(accountId = main, symbol = s, name = s, quantity = 1.0, investedCents = 10_000))
    }

    @Test fun aRefreshFetchesStaleFundDataAndKeepsWhatTheUserTyped() = runTest {
        hold("SWDA.MI", "SWDA.MI", "VWCE.DE", "NOPE.MI", "ENEL.MI")
        val typed = TypedDetails(0.12, mapOf(Region.NORTH_AMERICA to 70.0, Region.EUROPE to 30.0))
        dao.upsertFund(Fund("SWDA.MI", FundProfile(type = "ETF", yahooTerPct = 0.5), typed, now - 31 * DAY))
        val recent = Fund("VWCE.DE", FundProfile(type = "ETF"), fetchedAt = now - 10 * DAY)
        dao.upsertFund(recent)
        answer = ::market

        assertEquals(listOf("NOPE.MI"), ledger.refreshQuotes("EUR", now))

        assertEquals(
            listOf(
                Fund("ENEL.MI", ENEL_PROFILE, fetchedAt = now),
                Fund("NOPE.MI", fetchedAt = now),
                Fund("SWDA.MI", SWDA_PROFILE, typed, now),
                recent,
            ),
            dao.funds(),
            "a symbol Yahoo doesn't know is stored empty so it is not asked for again for 30 days",
        )
        assertEquals(listOf("ENEL.MI", "SWDA.MI", "VWCE.DE"), dao.quotes().map { it.symbol }.sorted())
        assertEquals(0, requests.count { it.contains("/quoteSummary/VWCE.DE") })
    }

    @Test fun aFailingFundFetchLeavesThePriceRefreshAsItWas() = runTest {
        hold("SWDA.MI", "NOPE.MI")
        answer = { url -> if (url == SESSION_URL) error("Offline") else market(url) }

        assertEquals(listOf("NOPE.MI"), ledger.refreshQuotes("EUR", now))

        assertEquals(listOf("SWDA.MI" to 100.0), dao.quotes().map { it.symbol to it.price })
        assertEquals(emptyList(), dao.funds())
    }
}
