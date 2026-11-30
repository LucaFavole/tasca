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
    private val vwceName = "Vanguard FTSE All-World UCITS ETF USD Accumulation"

    @Test fun aTickerMatchesTheOneFundWithThatSymbolAndTheHoldingsName() {
        assertEquals("IE00BK5BQT80", Onvista.matchTicker(Onvista.parseSearch(ONVISTA_TICKER_VWCE), "VWCE", vwceName))
        assertNull(Onvista.matchTicker(Onvista.parseSearch(ONVISTA_TICKER_SWDA), "SWDA", "iShares Core MSCI World UCITS ETF USD (Acc)"))
        assertNull(Onvista.matchTicker(listOf(vwce, vwce.copy(isin = "IE00B4L5Y983")), "VWCE", vwceName), "two funds with that symbol")
        assertNull(Onvista.matchTicker(listOf(vwce.copy(type = "STOCK")), "VWCE", vwceName), "not a fund")
        assertNull(Onvista.matchTicker(listOf(vwce), "VWC", vwceName))
    }

    @Test fun aTickerHitOnAnotherFundIsNoMatch() {
        assertNull(
            Onvista.matchTicker(Onvista.parseSearch(ONVISTA_TICKER_IUSE), "IUSE", "iShares S&P 500 EUR Hedged UCITS ETF (Acc)"),
            "onvista's IUSE is iShares MSCI Emerging Markets Islamic",
        )
        assertNull(
            Onvista.matchTicker(Onvista.parseSearch(ONVISTA_TICKER_SPYG), "SPYG", "State Street SPDR Portfolio S&P 500 Growth ETF"),
            "the US-listed SPYG is not the London SPDR S&P UK Dividend Aristocrats",
        )
    }

    @Test fun aNameMatchesTheOneFundWithThatNameWhateverItsShareClass() {
        assertEquals(
            "IE00B4L5Y983",
            Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_SWDA), "iShares Core MSCI World UCITS ETF USD (Acc)"),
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
        assertNull(Onvista.matchName(listOf(vwce.copy(isin = null)), vwceName), "no ISIN")
    }

    @Test fun aHedgedClassIsNoMatchForTheUnhedgedFund() {
        assertNull(Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_MWRD), "Amundi Core MSCI World UCITS ETF Acc"))
        assertEquals(
            "IE000H7PE775",
            Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_MWRD), "Amundi Core MSCI World UCITS ETF EUR Hedged Acc"),
        )
    }

    @Test fun aFullAnswerNeverMakesANameMatchUnique() {
        assertNull(
            Onvista.matchName(Onvista.parseSearch(ONVISTA_NAME_XDWD), "Xtrackers MSCI World UCITS ETF 1C"),
            "ten hits: the 1D class, holding the same name, may be the eleventh",
        )
        val nine = Onvista.parseSearch(ONVISTA_NAME_XDWD).drop(1).take(8) + Onvista.parseSearch(ONVISTA_NAME_XDWD).first()
        assertEquals("IE00BJ0KDQ92", Onvista.matchName(nine, "Xtrackers MSCI World UCITS ETF 1C"), "the Value, Momentum and other siblings don't match")
        assertEquals(
            "IE00BJ0KDQ92",
            Onvista.matchTicker(Onvista.parseSearch(ONVISTA_NAME_XDWD), "XDWD", "Xtrackers MSCI World UCITS ETF 1C"),
            "a ticker with the name is one listing, however full the answer",
        )
    }

    @Test fun anAnswerWithoutAListHasNoHitsAndAnotherShapeFails() {
        assertEquals(emptyList(), Onvista.parseSearch("""{"expires":1,"searchValue":"nothing"}"""))
        assertEquals(
            listOf(vwce, OnvistaHit("FUND", null, "", "")),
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
                    "IUSE" -> ONVISTA_TICKER_IUSE
                    "iShares+Core+MSCI+World+UCITS+ETF+USD+%28Acc%29" -> ONVISTA_NAME_SWDA
                    else -> """{"list":[]}"""
                },
            )
        }
        assertEquals("IE00BK5BQT80", onvista.findIsin("VWCE.DE", vwceName))
        assertEquals(listOf("$ONVISTA_SEARCH=VWCE"), asked)
        asked.clear()
        assertEquals("IE00B4L5Y983", onvista.findIsin("SWDA.MI", "iShares Core MSCI World UCITS ETF USD (Acc)"))
        assertEquals(listOf("$ONVISTA_SEARCH=SWDA", "$ONVISTA_SEARCH=iShares+Core+MSCI+World+UCITS+ETF+USD+%28Acc%29"), asked)
        asked.clear()
        assertNull(onvista.findIsin("IUSE.MI", "iShares S&P 500 EUR Hedged UCITS ETF (Acc)"))
        assertEquals(listOf("$ONVISTA_SEARCH=IUSE", "$ONVISTA_SEARCH=iShares+S%26P+500+EUR+Hedged+UCITS+ETF+%28Acc%29"), asked)
        asked.clear()
        assertNull(onvista.findIsin("MEUD.PA", ""))
        assertEquals(emptyList(), asked, "without a name nothing can be checked")
    }
}

private const val ONVISTA_SEARCH = "https://api.onvista.de/api/v1/instruments/query?searchValue"
