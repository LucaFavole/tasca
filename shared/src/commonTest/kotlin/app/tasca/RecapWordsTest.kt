package app.tasca

import app.tasca.data.NetWorth
import app.tasca.domain.Fall
import app.tasca.domain.Money
import app.tasca.domain.Move
import app.tasca.domain.Recap
import app.tasca.domain.RecapPage
import app.tasca.domain.monthName
import app.tasca.ui.MASK
import app.tasca.ui.formatDate
import app.tasca.ui.screens.VerdictWords
import app.tasca.ui.screens.moveText
import app.tasca.ui.screens.netWorthSince
import app.tasca.ui.screens.verdictWords
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What the recap's first page says in each state, and how a move reads, in the phone's language for the month. Amounts are made up. */
class RecapWordsTest {
    private val nov = YearMonth(2026, 11)
    private val m = monthName(Month.NOVEMBER).replaceFirstChar(Char::uppercase)
    private val counted = "Counted: all expenses except rent (Casa). A usual month is the middle of 6 recent months."

    private val good = Recap.Good(nov, listOf("Alimentari"), "Casa", null, pct = 20, fell = Fall("Svago", 6_000), usualOf = 6)
    private val usual = Recap.Usual(nov, listOf("Svago"), "Casa", null, usualOf = 6)
    private val more = Recap.More(nov, listOf("Svago", "Alimentari"), "Casa", null, usualOf = 6)
    private val thin = Recap.NoVerdict(nov, listOf("Svago", "Alimentari"), "Casa", null, Recap.Why.THIN_MONTH)
    private val short = Recap.NoVerdict(nov, listOf("Svago"), "Casa", null, Recap.Why.SHORT_HISTORY)

    @Test fun aGoodMonthShowsByHowMuchLargeAndWhatFell() {
        val fell = "Svago went down the most: ${Money.format(6_000, compact = true)} less."
        assertEquals(VerdictWords("20%", "less spent than in a usual month", fell, counted), verdictWords(good, hidden = false))
        assertEquals(null, verdictWords(good.copy(fell = null), hidden = false).detail)
    }

    @Test fun aUsualMonthNamesWhereTheMostWent() {
        assertEquals(VerdictWords(null, "A usual month for spending.", "The most went to Svago.", counted), verdictWords(usual, hidden = false))
    }

    @Test fun aMonthThatWentUpSaysSoButGivesNoFigure() {
        assertEquals(
            VerdictWords(null, "More than a usual month.", "The most went to Svago and Alimentari.", counted),
            verdictWords(more, hidden = false),
        )
        assertEquals("The most went to Svago.", verdictWords(more.copy(top = listOf("Svago")), hidden = false).detail)
    }

    @Test fun aMonthWithNoVerdictSaysWhy() {
        assertEquals(
            VerdictWords(null, "See where it went on the next page.", null, "Few expenses were logged in $m, so it isn't compared with a usual month."),
            verdictWords(thin, hidden = false),
        )
        assertEquals(
            "Once you've logged 3 full months, the recap compares each month with a usual one.",
            verdictWords(short, hidden = false).caption,
        )
    }

    @Test fun hiddenAmountsLeaveOnlyPercentsAndNames() {
        assertEquals("Svago went down the most.", verdictWords(good, hidden = true).detail)
        for (recap in listOf(good, usual, more, thin, short)) {
            val w = verdictWords(recap, hidden = true)
            for (text in listOfNotNull(w.percent, w.lead, w.detail, w.caption)) {
                assertFalse(Money.symbol() in text, "$recap shows an amount: $text")
                assertFalse(MASK in text, "$recap masks an amount: $text")
                // The percent, and the count of months the captions explain, are the only figures.
                assertFalse(text.replace("20%", "").replace(" 6 ", "").replace(" 3 ", "").any { it.isDigit() }, "$recap shows a figure: $text")
            }
        }
    }

    @Test fun theCaptionSaysWhatWasCountedAndOverHowManyMonths() {
        assertEquals(
            "Counted: all expenses except rent (Casa). A usual month is the middle of 4 recent months.",
            verdictWords(usual.copy(usualOf = 4), hidden = false).caption,
        )
        assertEquals("Counted: all your expenses. A usual month is the middle of 6 recent months.", verdictWords(usual.copy(rent = null), hidden = false).caption)
        assertEquals(
            "Counted: all expenses except rent (Casa) and losses on sales (Minusvalenze). A usual month is the middle of 6 recent months.",
            verdictWords(usual.copy(losses = "Minusvalenze"), hidden = false).caption,
        )
    }

    @Test fun aMoveReadsAsItsChangeOrAsAPercentOfItsUsualMonthWhileHidden() {
        val up = Move("Regali", 0, "gift", 7_500, 2_000, new = false)
        val down = Move("Svago", 0, "celebration", 12_450, 18_450, new = false)
        val new = Move("Viaggi", 0, "plane", 30_000, 0, new = true)
        val fromNothing = Move("Salute", 0, "health", 6_000, 0, new = false)
        assertEquals("+" + Money.format(5_500, compact = true), moveText(up, hidden = false))
        assertEquals("−" + Money.format(6_000, compact = true), moveText(down, hidden = false))
        assertEquals("+" + Money.format(30_000, compact = true), moveText(new, hidden = false))
        assertEquals("+" + Money.format(6_000, compact = true), moveText(fromNothing, hidden = false))
        assertEquals("+275%", moveText(up, hidden = true))
        assertEquals("−33%", moveText(down, hidden = true))
        assertEquals("New", moveText(new, hidden = true))
        assertEquals("Up", moveText(fromNothing, hidden = true), "a usual month of nothing, but not new")
    }

    @Test fun netWorthCountsFromTheEndOfTheMonthBeforeOrFromTheMonthsFirstPoint() {
        val figures = NetWorth(100_000, 0, 0)
        val october = monthName(Month.OCTOBER).replaceFirstChar(Char::uppercase)
        val before = RecapPage.NetWorthMonth(figures, LocalDate(2026, 10, 28), figures, emptyList())
        assertEquals("since the end of $october", netWorthSince(before, nov))
        val inside = before.copy(startDate = LocalDate(2026, 11, 10))
        assertEquals("since " + formatDate(LocalDate(2026, 11, 10).atTime(0, 0), "d MMM"), netWorthSince(inside, nov))
    }
}
