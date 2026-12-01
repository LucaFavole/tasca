package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.FundRefresh
import app.tasca.data.FundSource
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.TypedDetails
import app.tasca.domain.Allocation
import app.tasca.domain.AssetClass
import app.tasca.domain.Slice
import app.tasca.io.HttpResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val SWDA_EXTRAETF = """{"count":1,"results":[{"isin":"IE00B4L5Y983","fondname":"iShares Core MSCI World UCITS ETF (Acc)","ter":0.2,"portfolio_breakdown":{"asset_allocation_exposure_list":[{"code":"stock","value":100}],"country_stocks_exposure_list":[{"code":"US","value":70},{"code":"JP","value":30}],"index_date_last_update":"2026-11-26"}}]}"""

class FundRefreshTest {
    /** Every url the fake market was asked for. */
    private val requests = mutableListOf<String>()

    /** What the fake market answers; each test can change it. */
    private var answer: (url: String) -> HttpResponse = ::market

    private val ledger = inMemoryLedger { url, _ -> requests += url; answer(url) }
    private val dao = ledger.dao

    @AfterTest fun close() = ledger.close()

    private val now = 1_800_000_000_000L
    private val earlier = now - 86_400_000L

    private val names = mapOf(
        "VWCE.DE" to "Vanguard FTSE All-World UCITS ETF USD Accumulation",
        "SWDA.MI" to "iShares Core MSCI World UCITS ETF USD (Acc)",
        "AGGH.MI" to "iShares Core Global Aggregate Bond UCITS ETF EUR Hedged (Acc)",
        "IUSE.MI" to "iShares S&P 500 EUR Hedged UCITS ETF (Acc)",
        "MWRD.MI" to "Amundi Core MSCI World UCITS ETF Acc",
        "4GLD.DE" to "Xetra-Gold",
        "BTC-EUR" to "Bitcoin EUR",
        "ENEL.MI" to "Enel SpA",
    )

    private fun market(url: String) = when {
        url == SESSION_URL -> HttpResponse("", listOf("A3=d=s"))
        url == CRUMB_URL -> body("crumb")
        url.contains("/chart/SWDA.MI?") -> body(chartJson("SWDA.MI", 100.0))
        url.contains("/chart/ENEL.MI?") -> body(chartJson("ENEL.MI", 8.0))
        url.contains("/chart/EURUSD%3DX?") -> body(chartJson("EURUSD=X", 1.25))
        url.contains("/chart/ZARUSD%3DX?") -> body(chartJson("ZARUSD=X", 0.05))
        url.contains("/quoteSummary/NPN.JO?") -> body(NASPERS_JSON)
        url.contains("/quoteSummary/SWDA.MI?") -> body(SWDA_JSON)
        url.contains("/quoteSummary/VWCE.DE?") -> body(VWCE_JSON)
        url.contains("/quoteSummary/AGGH.MI?") -> body(AGGH_JSON)
        url.contains("/quoteSummary/ENEL.MI?") || url.contains("/quoteSummary/ISP.MI?") -> body(ENEL_JSON)
        url.contains("/quoteSummary/IUSE.MI?") || url.contains("/quoteSummary/MWRD.MI?") -> body(SWDA_JSON)
        url.contains("/quoteSummary/4GLD.DE?") -> body(XETRA_GOLD_JSON)
        url.contains("/quoteSummary/BTC-EUR?") -> body(BTC_EUR_JSON)
        url.contains("/quoteSummary/") -> body(UNKNOWN_JSON)
        url.startsWith(ONVISTA) -> body(
            when (url.removePrefix(ONVISTA)) {
                "VWCE" -> ONVISTA_TICKER_VWCE
                "IUSE" -> ONVISTA_TICKER_IUSE
                "Amundi+Core+MSCI+World+UCITS+ETF+Acc" -> ONVISTA_NAME_MWRD
                "iShares+Core+MSCI+World+UCITS+ETF+USD+%28Acc%29" -> ONVISTA_NAME_SWDA
                else -> """{"searchValue":"x"}"""
            },
        )
        url == EXTRAETF + "IE00BK5BQT80" -> body(EXTRAETF_VWCE)
        url == EXTRAETF + "IE00B4L5Y983" -> body(SWDA_EXTRAETF)
        url == EXTRAETF + "DE000A0S9GB0" -> body(EXTRAETF_XETRA_GOLD)
        url.startsWith(EXTRAETF) -> body(EXTRAETF_NOT_FOUND)
        else -> error("Unexpected $url")
    }

    private suspend fun hold(vararg symbols: String) {
        ledger.ensureSeeded()
        val main = dao.accounts().single().id
        for (s in symbols) dao.upsertHolding(Holding(accountId = main, symbol = s, name = names[s] ?: s, quantity = 1.0, investedCents = 10_000))
    }

    private fun asked(prefix: String) = requests.filter { it.startsWith(prefix) }

    /** What VWCE.DE had from an earlier update, with the TER and ISIN the user typed. */
    private val stored = Fund(
        "VWCE.DE",
        FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), fetchedAt = earlier),
        LookThrough(name = "Earlier", assets = mapOf(AssetClass.STOCKS to 1.0), countries = mapOf("US" to 1.0), fetchedAt = earlier),
        TypedDetails(0.12, "IE00BK5BQT80"),
    )

    @Test fun aPriceRefreshNeverAsksForFundData() = runTest {
        hold("SWDA.MI", "ENEL.MI")

        assertEquals(emptyList(), ledger.refreshQuotes("EUR"))

        assertEquals(listOf("ENEL.MI", "SWDA.MI"), dao.quotes().map { it.symbol }.sorted())
        assertEquals(emptyList(), requests.filterNot { it.contains("/chart/") })
        assertEquals(emptyList(), dao.funds())
    }

    @Test fun anUpdateMatchesIsinsAndFetchesEachSource() = runTest {
        hold("VWCE.DE", "SWDA.MI", "ENEL.MI", "ISP.MI", "AGGH.MI", "NOPE.MI")

        assertEquals(
            FundRefresh(updated = 5, held = 6, needIsin = listOf("NOPE.MI"), unknownIsin = emptyList(), unavailable = emptySet(), lastFetchedAt = now),
            ledger.refreshFunds(now),
            "the bond fund has no ISIN, but holds no stocks",
        )

        val funds = dao.funds().associateBy { it.symbol }
        assertEquals(listOf("AGGH.MI", "ENEL.MI", "ISP.MI", "SWDA.MI", "VWCE.DE"), funds.keys.toList(), "Yahoo doesn't know NOPE.MI")
        val vwce = funds.getValue("VWCE.DE")
        assertEquals("IE00BK5BQT80" to null, vwce.matchedIsin to vwce.typed.isin, "matched by its ticker")
        assertEquals("Vanguard FTSE All-World UCITS ETF (Acc)" to now, vwce.extraEtf.name to vwce.extraEtf.fetchedAt)
        assertEquals(0.627517261629934, vwce.extraEtf.countries.getValue("US"), 1e-12)
        assertEquals("ETF" to now, vwce.yahoo.type to vwce.yahoo.fetchedAt)
        val swda = funds.getValue("SWDA.MI")
        assertEquals("IE00B4L5Y983", swda.matchedIsin, "matched by its name")
        assertEquals(mapOf("US" to 0.7, "JP" to 0.3), swda.extraEtf.countries)
        assertEquals(SWDA_PROFILE.copy(fetchedAt = now), swda.yahoo)
        assertEquals(
            ENEL_PROFILE.copy(marketCap = 95_912_976_384.0 * 1.25, marketCapCurrency = "USD", fetchedAt = now),
            funds.getValue("ENEL.MI").yahoo,
            "its market cap in USD",
        )
        assertEquals(LookThrough(), funds.getValue("ENEL.MI").extraEtf)
        assertNull(funds.getValue("AGGH.MI").isin)

        assertEquals(1, requests.count { it.contains("/chart/EURUSD%3DX?") }, "one rate for both euro stocks")
        assertEquals(
            listOf("VWCE", "SWDA", "iShares+Core+MSCI+World+UCITS+ETF+USD+%28Acc%29", "AGGH", "iShares+Core+Global+Aggregate+Bond+UCITS+ETF+EUR+Hedged+%28Acc%29", "NOPE", "NOPE.MI")
                .sorted(),
            asked(ONVISTA).map { it.removePrefix(ONVISTA) }.sorted(),
            "stocks are never looked up",
        )
        assertEquals(listOf("IE00B4L5Y983", "IE00BK5BQT80"), asked(EXTRAETF).map { it.removePrefix(EXTRAETF) }.sorted())
        assertEquals(emptyList(), dao.quotes(), "updating fund data fetches no prices")
    }

    @Test fun aTickerHitOnAnotherFundOrAHedgedSiblingStoresNoIsin() = runTest {
        hold("IUSE.MI", "MWRD.MI")

        val r = ledger.refreshFunds(now)

        assertEquals(listOf("IUSE.MI", "MWRD.MI"), r.needIsin)
        assertEquals(listOf(null, null), dao.funds().map { it.isin })
        assertEquals(emptyList(), asked(EXTRAETF), "no fund matched, so there is nothing to fetch")
    }

    @Test fun aMatchIsKeptOnlyWhenExtraEtfNamesTheSameFund() = runTest {
        hold("VWCE.DE")
        answer = { url -> if (url == EXTRAETF + "IE00BK5BQT80") body(SWDA_EXTRAETF.replace("IE00B4L5Y983", "IE00BK5BQT80")) else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(listOf("VWCE.DE"), r.needIsin)
        val vwce = dao.fund("VWCE.DE")!!
        assertEquals(null to LookThrough(), vwce.matchedIsin to vwce.extraEtf, "extraETF's fund is iShares Core MSCI World")
    }

    @Test fun aStoredMatchThatNoLongerHoldsIsDropped() = runTest {
        hold("IUSE.MI")
        val wrong = LookThrough(name = "iShares MSCI Emerging Markets Islamic UCITS ETF", assets = mapOf(AssetClass.STOCKS to 1.0), countries = mapOf("KR" to 1.0), fetchedAt = earlier)
        dao.upsertFund(Fund("IUSE.MI", extraEtf = wrong, matchedIsin = "IE00B27YCP72"))

        val r = ledger.refreshFunds(now)

        assertEquals(listOf("IUSE.MI") to 1, r.needIsin to r.updated)
        val iuse = dao.fund("IUSE.MI")!!
        assertNull(iuse.matchedIsin)
        assertEquals(LookThrough(), iuse.extraEtf, "the data of the wrong fund goes with its ISIN")
    }

    @Test fun onvistaDownKeepsTheStoredMatchAndRefreshesItsData() = runTest {
        hold("VWCE.DE")
        dao.upsertFund(Fund("VWCE.DE", extraEtf = stored.extraEtf, matchedIsin = "IE00BK5BQT80"))
        answer = { url -> if (url.startsWith(ONVISTA)) error("Timeout") else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(emptyList(), r.needIsin)
        val vwce = dao.fund("VWCE.DE")!!
        assertEquals("IE00BK5BQT80", vwce.matchedIsin)
        assertEquals("Vanguard FTSE All-World UCITS ETF (Acc)" to now, vwce.extraEtf.name to vwce.extraEtf.fetchedAt)
    }

    @Test fun extraEtfDownKeepsTheStoredMatch() = runTest {
        hold("VWCE.DE")
        val matched = Fund("VWCE.DE", extraEtf = stored.extraEtf, matchedIsin = "IE00BK5BQT80")
        dao.upsertFund(matched)
        answer = { url -> if (url.startsWith(EXTRAETF) || url.contains("yahoo.com")) error("Timeout") else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(0 to emptyList<String>(), r.updated to r.needIsin)
        assertEquals(matched, dao.fund("VWCE.DE"))
    }

    @Test fun aGoldNoteYahooCallsEquityNeedsAnIsinAndTheUsersIsinIsAlwaysAsked() = runTest {
        hold("4GLD.DE")

        assertEquals(listOf("4GLD.DE"), ledger.refreshFunds(now).needIsin)
        assertEquals(listOf("4GLD", "Xetra-Gold"), asked(ONVISTA).map { it.removePrefix(ONVISTA) }, "not taken for a stock")

        ledger.saveFundDetails("4GLD.DE", TypedDetails(isin = "DE000A0S9GB0"))
        ledger.refreshFunds(now)

        val gold = dao.fund("4GLD.DE")!!
        assertEquals(mapOf(AssetClass.COMMODITIES to 1.0), gold.extraEtf.assets)
        val b = Allocation.of(dao.holdings(), emptyMap(), dao.funds())
        assertEquals(listOf(Slice(AssetClass.COMMODITIES, 10_000, 100.0)), b.assets, "extraETF's data wins over Yahoo's EQUITY")
        assertEquals(0L to emptyList<String>(), b.stockCents to b.missingCountries)
    }

    @Test fun aCryptocurrencyIsNeverLookedUp() = runTest {
        hold("BTC-EUR")

        val r = ledger.refreshFunds(now)

        assertEquals(1 to emptyList<String>(), r.updated to r.needIsin)
        assertEquals(emptyList(), asked(ONVISTA))
        assertEquals(emptyList(), asked(EXTRAETF))
    }

    @Test fun withYahooDownASymbolNeverFetchedIsNotLookedUp() = runTest {
        hold("ENEL.MI")
        answer = { url -> if (url.contains("yahoo.com")) error("Timeout") else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(emptyList(), r.needIsin, "it may be a stock")
        assertEquals(emptyList(), asked(ONVISTA))
    }

    @Test fun aJohannesburgStockIsSizedInRand() = runTest {
        hold("NPN.JO")

        ledger.refreshFunds(now)

        assertEquals(470_417_539_072.0 * 0.05, dao.fund("NPN.JO")!!.yahoo.marketCapUsd!!, 1.0)
        assertEquals(listOf("ZARUSD%3DX"), requests.filter { it.contains("/chart/") }.map { it.substringAfter("/chart/").substringBefore('?') })
    }

    @Test fun aMatchTheUserRejectedGoesAndIsNeverMatchedAgain() = runTest {
        hold("VWCE.DE")
        ledger.refreshFunds(now)
        assertEquals("IE00BK5BQT80", dao.fund("VWCE.DE")!!.matchedIsin)

        ledger.saveFundDetails("VWCE.DE", TypedDetails(rejectedIsin = "IE00BK5BQT80"))
        val rejected = dao.fund("VWCE.DE")!!
        assertEquals(null to LookThrough(), rejected.matchedIsin to rejected.extraEtf, "the match and its data go at once")

        val r = ledger.refreshFunds(now)
        assertEquals(listOf("VWCE.DE"), r.needIsin)
        assertNull(dao.fund("VWCE.DE")!!.isin)
        assertEquals(emptyList(), asked(EXTRAETF).drop(1), "the rejected ISIN isn't fetched again")

        ledger.saveFundDetails("VWCE.DE", TypedDetails(isin = "IE00B4L5Y983", rejectedIsin = "IE00BK5BQT80"))
        ledger.refreshFunds(now)
        val typed = dao.fund("VWCE.DE")!!
        assertEquals("IE00B4L5Y983", typed.isin, "an ISIN the user types wins as before")
        assertEquals(mapOf("US" to 0.7, "JP" to 0.3), typed.extraEtf.countries)
    }

    @Test fun anotherMatchThanTheRejectedOneIsKept() = runTest {
        hold("SWDA.MI")
        ledger.saveFundDetails("SWDA.MI", TypedDetails(rejectedIsin = "IE00B0M62Q58"))

        ledger.refreshFunds(now)

        assertEquals("IE00B4L5Y983", dao.fund("SWDA.MI")!!.matchedIsin)
    }

    @Test fun theIsinTheUserSetIsUsedAndNeverReplaced() = runTest {
        hold("VWCE.DE")
        dao.upsertFund(Fund("VWCE.DE", typed = TypedDetails(isin = "IE00B4L5Y983")))

        assertEquals(1, ledger.refreshFunds(now).updated)

        val vwce = dao.fund("VWCE.DE")!!
        assertEquals(TypedDetails(isin = "IE00B4L5Y983"), vwce.typed)
        assertNull(vwce.matchedIsin)
        assertEquals(mapOf("US" to 0.7, "JP" to 0.3), vwce.extraEtf.countries, "the data of the ISIN the user set")
        assertEquals(emptyList(), asked(ONVISTA))
    }

    @Test fun extraEtfDownKeepsItsDataWhileYahooUpdates() = runTest {
        hold("VWCE.DE", "SWDA.MI")
        dao.upsertFund(stored)
        dao.upsertFund(Fund("SWDA.MI", typed = TypedDetails(isin = "IE00B4L5Y983")))
        answer = { url -> if (url.startsWith(EXTRAETF)) error("Timeout") else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(setOf(FundSource.EXTRA_ETF), r.unavailable)
        assertEquals(2, r.updated)
        val vwce = dao.fund("VWCE.DE")!!
        assertEquals(stored.extraEtf, vwce.extraEtf)
        assertEquals(stored.typed, vwce.typed)
        assertEquals(now, vwce.yahoo.fetchedAt)
        assertEquals(1, asked(EXTRAETF).size, "not asked again for SWDA.MI")
    }

    @Test fun yahooDownKeepsItsDataWhileExtraEtfUpdates() = runTest {
        hold("VWCE.DE", "SWDA.MI")
        dao.upsertFund(stored)
        dao.upsertFund(Fund("SWDA.MI", typed = TypedDetails(isin = "IE00B4L5Y983")))
        answer = { url -> if (url.contains("yahoo.com")) error("Timeout") else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(setOf(FundSource.YAHOO), r.unavailable)
        assertEquals(2, r.updated)
        val vwce = dao.fund("VWCE.DE")!!
        assertEquals(stored.yahoo, vwce.yahoo)
        assertEquals("Vanguard FTSE All-World UCITS ETF (Acc)" to now, vwce.extraEtf.name to vwce.extraEtf.fetchedAt)
        assertEquals(listOf(SESSION_URL), requests.filter { it.contains("yahoo.com") }, "one session try for both symbols")
    }

    @Test fun onvistaDownIsAskedOnceAndLeavesTheIsinsToTheUser() = runTest {
        hold("VWCE.DE", "SWDA.MI")
        answer = { url -> if (url.startsWith(ONVISTA)) error("Timeout") else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(setOf(FundSource.ONVISTA), r.unavailable)
        assertEquals(listOf("SWDA.MI", "VWCE.DE"), r.needIsin.sorted())
        assertEquals(1, asked(ONVISTA).size)
        assertEquals(emptyList(), asked(EXTRAETF))
        assertEquals(listOf(null, null), dao.funds().map { it.isin })
    }

    @Test fun aFailedUnknownOrEmptyAnswerKeepsTheStoredData() = runTest {
        hold("VWCE.DE")
        dao.upsertFund(stored)
        val answers = listOf(
            body(UNKNOWN_JSON) to body(EXTRAETF_NOT_FOUND),
            body("{}") to body("{}"),
            body("""{"quoteSummary":{"result":[{}],"error":null}}""") to body("""{"count":1,"results":[{"isin":"IE00BK5BQT80"}]}"""),
            body("""{"quoteSummary":{"result":"none"}}""") to body("""{"count":1,"results":[{"isin":"IE00BK5BQT80","portfolio_breakdown":{}}]}"""),
        )
        for ((yahoo, extraEtf) in answers) {
            answer = { url ->
                when {
                    url.contains("/quoteSummary/") -> yahoo
                    url.startsWith(EXTRAETF) -> extraEtf
                    else -> market(url)
                }
            }
            val r = ledger.refreshFunds(now)
            assertEquals(0 to emptySet(), r.updated to r.unavailable, extraEtf.body)
            assertEquals(earlier, r.lastFetchedAt)
            assertEquals(listOf(stored), dao.funds(), extraEtf.body)
        }
        answer = { url -> if (url.startsWith(EXTRAETF)) body(EXTRAETF_NOT_FOUND) else market(url) }
        assertEquals(listOf("VWCE.DE"), ledger.refreshFunds(now).unknownIsin)
    }

    @Test fun anErrorPageOrRateLimitMakesTheSourceUnavailableForTheRestOfTheUpdate() = runTest {
        hold("VWCE.DE", "SWDA.MI")
        dao.upsertFund(stored)
        dao.upsertFund(Fund("SWDA.MI", typed = TypedDetails(isin = "IE00B4L5Y983")))
        answer = { url ->
            when {
                url.contains("/quoteSummary/") -> HttpResponse("Too Many Requests", emptyList(), 429)
                url.startsWith(EXTRAETF) -> HttpResponse("""{"detail":"Forbidden"}""", emptyList(), 403)
                else -> market(url)
            }
        }

        val r = ledger.refreshFunds(now)

        assertEquals(setOf(FundSource.YAHOO, FundSource.EXTRA_ETF), r.unavailable)
        assertEquals(0, r.updated)
        assertEquals(stored, dao.fund("VWCE.DE"))
        assertEquals(1, requests.count { it.contains("/quoteSummary/") }, "Yahoo is asked once")
        assertEquals(1, asked(EXTRAETF).size, "extraETF is asked once")
    }

    @Test fun yahooNotFoundComesAsA404AndOnlyMeansThatSymbolIsUnknown() = runTest {
        hold("NOPE.MI", "SWDA.MI")
        answer = { url -> if (url.contains("/quoteSummary/NOPE.MI?")) HttpResponse(UNKNOWN_JSON, emptyList(), 404) else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(emptySet(), r.unavailable)
        assertEquals(listOf("SWDA.MI"), dao.funds().map { it.symbol })
    }

    @Test fun aPartialAnswerKeepsWhatItLacks() = runTest {
        hold("VWCE.DE")
        val bond = stored.copy(yahoo = FundProfile(type = "ETF", assets = mapOf(AssetClass.BONDS to 1.0), yahooTerPct = 0.1, fetchedAt = earlier))
        dao.upsertFund(bond)
        answer = { url ->
            when {
                url.contains("/quoteSummary/") -> body("""{"quoteSummary":{"result":[{"quoteType":{"quoteType":"ETF"}}],"error":null}}""")
                url.startsWith(EXTRAETF) -> body(
                    """{"count":1,"results":[{"isin":"IE00BK5BQT80","fondname":"Later","portfolio_breakdown":{"asset_allocation_exposure_list":[{"code":"stock","value":100}]}}]}""",
                )
                else -> market(url)
            }
        }

        assertEquals(1, ledger.refreshFunds(now).updated)

        val vwce = dao.fund("VWCE.DE")!!
        assertEquals(bond.yahoo.copy(fetchedAt = now), vwce.yahoo, "an answer with only the type keeps the asset mix and TER")
        assertEquals(bond.extraEtf.copy(name = "Later", fetchedAt = now), vwce.extraEtf, "an answer without countries keeps them")
    }

    @Test fun aSymbolThatFailsDoesNotStopTheOthers() = runTest {
        hold("BAD.MI", "SWDA.MI")
        answer = { url ->
            if (url.contains("/quoteSummary/BAD.MI?")) body("""{"quoteSummary":{"result":null,"error":{"code":"Internal","description":"Broken"}}}""")
            else market(url)
        }

        val r = ledger.refreshFunds(now)

        assertEquals(1, r.updated)
        assertEquals(listOf("SWDA.MI"), dao.funds().map { it.symbol })
    }

    @Test fun aRefusedSessionStopsOnlyYahoo() = runTest {
        hold("SWDA.MI", "VWCE.DE", "ENEL.MI")
        dao.upsertFund(stored)
        answer = { url -> if (url.contains("/quoteSummary/")) body(INVALID_CRUMB_JSON) else market(url) }

        val r = ledger.refreshFunds(now)

        assertEquals(setOf(FundSource.YAHOO), r.unavailable)
        assertEquals(
            listOf(SESSION_URL, CRUMB_URL, quoteSummaryUrl("SWDA.MI", "crumb"), SESSION_URL, CRUMB_URL, quoteSummaryUrl("SWDA.MI", "crumb")),
            requests.filter { it.contains("yahoo.com") },
            "one session, one fresh one, and no Yahoo request for VWCE.DE or ENEL.MI",
        )
        assertEquals(stored.yahoo, dao.fund("VWCE.DE")!!.yahoo)
        assertEquals(now, dao.fund("VWCE.DE")!!.extraEtf.fetchedAt, "extraETF still answers")
    }
}

private const val ONVISTA = "https://api.onvista.de/api/v1/instruments/query?searchValue="
private const val EXTRAETF = "https://extraetf.com/api-v2/detail/?isin="
