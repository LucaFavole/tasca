package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.FundRefresh
import app.tasca.data.Holding
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.Region
import app.tasca.io.HttpResponse
import app.tasca.io.YahooClient
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class FundRefreshTest {
    /** Every url the fake Yahoo was asked for. */
    private val requests = mutableListOf<String>()

    /** What the fake Yahoo answers; each test sets it. */
    private var answer: (url: String) -> HttpResponse = ::market

    private val ledger = inMemoryLedger(YahooClient { url, _ -> requests += url; answer(url) })
    private val dao = ledger.dao

    @AfterTest fun close() = ledger.close()

    private val now = 1_800_000_000_000L
    private val earlier = now - 86_400_000L

    private fun market(url: String) = when {
        url == SESSION_URL -> HttpResponse("", listOf("A3=d=s"))
        url == CRUMB_URL -> body("crumb")
        url.contains("/chart/SWDA.MI?") -> body(chartJson("SWDA.MI", 100.0))
        url.contains("/chart/VWCE.DE?") -> body(chartJson("VWCE.DE", 120.0))
        url.contains("/chart/ENEL.MI?") -> body(chartJson("ENEL.MI", 8.0))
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

    /** What SWDA.MI had from an earlier fetch, with what the user typed. */
    private val stored = Fund(
        "SWDA.MI", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), yahooTerPct = 0.5),
        TypedDetails(0.12, mapOf(Region.NORTH_AMERICA to 70.0, Region.EUROPE to 30.0)), earlier,
    )

    @Test fun aPriceRefreshNeverAsksForFundData() = runTest {
        hold("SWDA.MI", "ENEL.MI")

        assertEquals(emptyList(), ledger.refreshQuotes("EUR"))

        assertEquals(listOf("ENEL.MI", "SWDA.MI"), dao.quotes().map { it.symbol }.sorted())
        assertEquals(emptyList(), requests.filterNot { it.contains("/chart/") })
        assertEquals(emptyList(), dao.funds())
    }

    @Test fun updatingFundDataFetchesEveryHeldSymbolAndKeepsWhatTheUserTyped() = runTest {
        hold("SWDA.MI", "SWDA.MI", "NOPE.MI", "ENEL.MI")
        dao.upsertFund(stored)
        dao.upsertFund(Fund("ENEL.MI", FundProfile(type = "EQUITY"), fetchedAt = now - 60_000))

        assertEquals(FundRefresh(updated = 2, held = 3, lastFetchedAt = now), ledger.refreshFunds(now))

        assertEquals(
            listOf(
                Fund("ENEL.MI", ENEL_PROFILE, fetchedAt = now),
                Fund("SWDA.MI", SWDA_PROFILE, stored.typed, now),
            ),
            dao.funds(),
            "a symbol Yahoo doesn't know gets no row; one fetched a minute ago is fetched again",
        )
        assertEquals(emptyList(), dao.quotes(), "updating fund data fetches no prices")
    }

    @Test fun aFailedOrEmptyFetchKeepsTheStoredData() = runTest {
        hold("SWDA.MI")
        dao.upsertFund(stored)
        val answers = listOf(
            body(UNKNOWN_JSON),
            body("{}"),
            body("""{"quoteSummary":{"result":[{}],"error":null}}"""),
            body("""{"quoteSummary":{"result":[{"quoteType":"ETF","topHoldings":[1,2],"assetProfile":{"country":7}}],"error":null}}"""),
            body("""{"quoteSummary":{"result":"none"}}"""),
            body("[]"),
            body("Service unavailable"),
        )
        for (a in answers) {
            answer = { url -> if (url.contains("/quoteSummary/")) a else market(url) }
            assertEquals(FundRefresh(updated = 0, held = 1, lastFetchedAt = earlier), ledger.refreshFunds(now), a.body)
            assertEquals(listOf(stored), dao.funds(), a.body)
        }
    }

    @Test fun aSymbolThatFailsDoesNotStopTheOthers() = runTest {
        hold("BAD.MI", "SWDA.MI")
        answer = { url -> if (url.contains("/quoteSummary/BAD.MI?")) body("Service unavailable") else market(url) }

        assertEquals(FundRefresh(updated = 1, held = 2, lastFetchedAt = now), ledger.refreshFunds(now))

        assertEquals(listOf(Fund("SWDA.MI", SWDA_PROFILE, fetchedAt = now)), dao.funds())
    }

    @Test fun aRefusedSessionStopsTheUpdate() = runTest {
        hold("SWDA.MI", "VWCE.DE", "ENEL.MI")
        dao.upsertFund(stored)
        answer = { url -> if (url.contains("/quoteSummary/")) body(INVALID_CRUMB_JSON) else market(url) }

        assertEquals(FundRefresh(updated = 0, held = 3, lastFetchedAt = earlier), ledger.refreshFunds(now))
        assertEquals(listOf(stored), dao.funds())
        assertEquals(
            listOf(SESSION_URL, CRUMB_URL, quoteSummaryUrl("SWDA.MI", "crumb"), SESSION_URL, CRUMB_URL, quoteSummaryUrl("SWDA.MI", "crumb")),
            requests,
            "one session, one fresh one, and no request for VWCE.DE or ENEL.MI",
        )

        requests.clear()
        answer = { url -> if (url == SESSION_URL) error("Blocked") else body(INVALID_CRUMB_JSON) }
        assertEquals(FundRefresh(updated = 0, held = 3, lastFetchedAt = earlier), ledger.refreshFunds(now))
        assertEquals(
            listOf(quoteSummaryUrl("SWDA.MI", "crumb"), SESSION_URL),
            requests,
            "the kept crumb is refused, and a blocked fc.yahoo.com stops the update",
        )
    }
}
