package app.tasca

import app.tasca.io.HttpResponse
import app.tasca.io.SessionRefused
import app.tasca.io.SymbolHit
import app.tasca.io.YahooClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class YahooClientTest {
    /** Every request the fake Yahoo received, as url and cookie. */
    private val requests = mutableListOf<Pair<String, String?>>()

    private fun yahoo(answer: (url: String, cookie: String?) -> HttpResponse) =
        YahooClient { url, cookie -> requests += url to cookie; answer(url, cookie) }

    @Test fun aRefusedCrumbIsFetchedAgainOnceAndThenKept() {
        var session = 0
        val yahoo = yahoo { url, cookie ->
            when {
                url == SESSION_URL -> HttpResponse("", listOf("B=other", "A3=d=s${++session}"))
                url == CRUMB_URL -> body("crumb/$session")
                cookie == "A3=d=s1" -> HttpResponse(INVALID_CRUMB_JSON, emptyList(), 401)
                url.contains("/SWDA.MI?") -> body(SWDA_JSON)
                else -> body(ENEL_JSON)
            }
        }
        assertEquals(SWDA_PROFILE, yahoo.fundProfile("SWDA.MI"))
        assertEquals(ENEL_PROFILE, yahoo.fundProfile("ENEL.MI"))
        assertEquals(
            listOf(
                SESSION_URL to null,
                CRUMB_URL to "A3=d=s1",
                quoteSummaryUrl("SWDA.MI", "crumb%2F1") to "A3=d=s1",
                SESSION_URL to null,
                CRUMB_URL to "A3=d=s2",
                quoteSummaryUrl("SWDA.MI", "crumb%2F2") to "A3=d=s2",
                quoteSummaryUrl("ENEL.MI", "crumb%2F2") to "A3=d=s2",
            ),
            requests,
        )
    }

    @Test fun aCrumbRefusedTwiceFails() {
        val yahoo = yahoo { url, _ ->
            when (url) {
                SESSION_URL -> HttpResponse("", listOf("A3=d=s"))
                CRUMB_URL -> body("crumb")
                else -> body(INVALID_CRUMB_JSON)
            }
        }
        assertFailsWith<SessionRefused> { yahoo.fundProfile("SWDA.MI") }
        assertEquals(6, requests.size)
    }

    @Test fun onlyTheListingsFoundByAnIsinCarryIt() {
        val yahoo = yahoo { url, _ ->
            body(
                when (url.substringAfter("&q=").uppercase()) {
                    "IE00BK5BQT80" -> """{"quotes":[{"symbol":"VWRA.L","longname":"Vanguard FTSE All-World UCITS ETF","exchDisp":"London","typeDisp":"ETF"}]}"""
                    else -> """{"quotes":[{"symbol":"VWCE.DE","longname":"Vanguard FTSE All-World UCITS ETF","exchDisp":"XETRA","typeDisp":"ETF"},""" +
                        """{"symbol":"VHYL.MI","longname":"Vanguard FTSE All-World High Dividend Yield UCITS ETF","exchDisp":"Milan","typeDisp":"ETF"}]}"""
                },
            )
        }
        assertEquals(
            listOf(
                SymbolHit("VWCE.DE", "Vanguard FTSE All-World UCITS ETF", "XETRA", "ETF"),
                SymbolHit("VHYL.MI", "Vanguard FTSE All-World High Dividend Yield UCITS ETF", "Milan", "ETF"),
                SymbolHit("VWRA.L", "Vanguard FTSE All-World UCITS ETF", "London", "ETF", isin = "IE00BK5BQT80"),
            ),
            yahoo.search(" ie00bk5bqt80 "),
            "the name search adds the High Dividend Yield sibling, which is another fund",
        )
        assertEquals(null, yahoo.search("Vanguard").first().isin, "a name search names no ISIN")
    }

    @Test fun noSessionCookieFailsWithoutAskingForTheFund() {
        val yahoo = yahoo { url, _ -> if (url == SESSION_URL) body("") else error("Unexpected $url") }
        assertEquals("Yahoo gave no session cookie", assertFailsWith<SessionRefused> { yahoo.fundProfile("SWDA.MI") }.message)
        assertEquals(listOf<Pair<String, String?>>(SESSION_URL to null), requests)
    }
}
