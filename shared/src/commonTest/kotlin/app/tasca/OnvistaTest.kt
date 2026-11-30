package app.tasca

import app.tasca.io.Onvista
import app.tasca.io.OnvistaClient
import app.tasca.io.OnvistaHit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

class OnvistaTest {
    private val vwce = OnvistaHit("FUND", "IE00BK5BQT80", "VWCE", "Vanguard FTSE All-World UCITS ETF USD Acc.")

    @Test fun aTickerMatchesTheOneFundWithThatSymbol() {
        assertEquals("IE00BK5BQT80", Onvista.matchTicker(Onvista.parseSearch(ONVISTA_TICKER_VWCE), "VWCE"))
        assertNull(Onvista.matchTicker(Onvista.parseSearch(ONVISTA_TICKER_SWDA), "SWDA"))
        assertNull(Onvista.matchTicker(listOf(vwce, vwce.copy(isin = "IE00B4L5Y983")), "VWCE"), "two funds with that symbol")
        assertNull(Onvista.matchTicker(listOf(vwce.copy(type = "STOCK")), "VWCE"), "not a fund")
        assertNull(Onvista.matchTicker(listOf(vwce), "VWC"))
    }

    @Test fun aNameMatchesTheOneFundWithThatNameWhateverItsShareClass() {
        assertEquals(
            "IE00B4L5Y983",
            Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_SWDA), "iShares Core MSCI World UCITS ETF USD (Acc)"),
        )
        assertEquals(
            "IE00BJ0KDQ92",
            Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_XDWD), "Xtrackers MSCI World UCITS ETF 1C"),
            "the Information Technology, Value and other sibling funds don't match",
        )
        assertNull(Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_MEUD), "Amundi Core Stoxx Europe 600 UCITS ETF Acc"))
        assertNull(
            Onvista.matchName(listOf(OnvistaHit("FUND", "LU0908500753", "LYP6", "Amundi STOXX EUROPE 600 UCITS ETF Acc.")), "Amundi Core Stoxx Europe 600 UCITS ETF Acc"),
            "a word other than the share class differs",
        )
        assertNull(
            Onvista.matchName(listOf(vwce, vwce.copy(isin = "IE00B3RBWM25", name = "Vanguard FTSE All-World UCITS ETF USD Dis.")), "Vanguard FTSE All-World UCITS ETF"),
            "two funds share the name",
        )
        assertNull(Onvista.matchName(listOf(vwce), "UCITS ETF Acc"), "nothing but share-class words")
    }

    @Test fun anAnswerWithoutAListHasNoHitsAndAnotherShapeFails() {
        assertEquals(emptyList(), Onvista.parseSearch("""{"expires":1,"searchValue":"nothing"}"""))
        assertEquals(
            listOf(vwce),
            Onvista.parseSearch("""{"list":[{"entityType":"FUND","isin":"IE00BK5BQT80","symbol":"VWCE","name":"Vanguard FTSE All-World UCITS ETF USD Acc."},{"entityType":"FUND","isin":"bad"}]}"""),
        )
        assertFails { Onvista.parseSearch("[]") }
    }

    @Test fun theClientTriesTheTickerThenTheName() {
        val asked = mutableListOf<String>()
        val onvista = OnvistaClient { url, _ ->
            asked += url
            body(
                when (url.substringAfter("searchValue=")) {
                    "VWCE" -> ONVISTA_TICKER_VWCE
                    "SWDA" -> ONVISTA_TICKER_SWDA
                    "iShares+Core+MSCI+World+UCITS+ETF+USD+%28Acc%29" -> ONVISTA_NAME_SWDA
                    else -> """{"list":[]}"""
                },
            )
        }
        assertEquals("IE00BK5BQT80", onvista.findIsin("VWCE.DE", "Vanguard FTSE All-World UCITS ETF USD Accumulation"))
        assertEquals(listOf("$ONVISTA_SEARCH=VWCE"), asked)
        asked.clear()
        assertEquals("IE00B4L5Y983", onvista.findIsin("SWDA.MI", "iShares Core MSCI World UCITS ETF USD (Acc)"))
        assertEquals(listOf("$ONVISTA_SEARCH=SWDA", "$ONVISTA_SEARCH=iShares+Core+MSCI+World+UCITS+ETF+USD+%28Acc%29"), asked)
        assertNull(onvista.findIsin("MEUD.PA", ""))
    }
}

private const val ONVISTA_SEARCH = "https://api.onvista.de/api/v1/instruments/query?searchValue"
