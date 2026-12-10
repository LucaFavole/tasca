package app.tasca

import app.tasca.domain.Fall
import app.tasca.domain.Money
import app.tasca.domain.Recap
import app.tasca.domain.monthName
import app.tasca.ui.MASK
import app.tasca.ui.screens.RecapWords
import app.tasca.ui.screens.recapWords
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What the month recap card says in each state, in the phone's language for the month. Amounts are made up. */
class RecapWordsTest {
    private val nov = YearMonth(2026, 11)
    private val m = monthName(Month.NOVEMBER).replaceFirstChar(Char::uppercase)
    private val title = "$m is done"
    private val open = "Show $m's categories"
    private val counted = "Counted: all expenses except rent (Casa). A usual month is the middle of 6 recent months."

    private val good = Recap.Good(nov, listOf("Alimentari"), "Casa", null, pct = 20, fell = Fall("Svago", 6_000), usualOf = 6)
    private val usual = Recap.Usual(nov, listOf("Svago"), "Casa", null, usualOf = 6)
    private val more = Recap.More(nov, listOf("Svago", "Alimentari"), "Casa", null, usualOf = 6)
    private val thin = Recap.NoVerdict(nov, listOf("Svago", "Alimentari"), "Casa", null, Recap.Why.THIN_MONTH)
    private val short = Recap.NoVerdict(nov, listOf("Svago"), "Casa", null, Recap.Why.SHORT_HISTORY)

    @Test fun aGoodMonthSaysByHowMuchInGreenAndWhatFell() {
        val body = "You spent 20% less than in a usual month. Svago went down the most: ${Money.format(6_000, compact = true)} less."
        assertEquals(RecapWords(title, body, "20% less", counted, open), recapWords(good, hidden = false))
        assertEquals("You spent 20% less than in a usual month.", recapWords(good.copy(fell = null), hidden = false).body)
    }

    @Test fun aUsualMonthNamesWhereTheMostWent() {
        assertEquals(RecapWords(title, "A usual month for spending. The most went to Svago.", null, counted, open), recapWords(usual, hidden = false))
    }

    @Test fun aMonthThatWentUpNamesWhereButGivesNoFigure() {
        assertEquals(RecapWords(title, "The most went to Svago and Alimentari. See where it went.", null, counted, open), recapWords(more, hidden = false))
        assertEquals("The most went to Svago. See where it went.", recapWords(more.copy(top = listOf("Svago")), hidden = false).body)
    }

    @Test fun aMonthWithNoVerdictSaysWhy() {
        assertEquals(
            RecapWords(title, "See where it went.", null, "Few expenses were logged in $m, so it isn't compared with a usual month.", open),
            recapWords(thin, hidden = false),
        )
        assertEquals(
            RecapWords(title, "See where it went.", null, "Once you've logged 3 full months, this card compares each month with a usual one.", open),
            recapWords(short, hidden = false),
        )
    }

    @Test fun hiddenAmountsLeaveOnlyPercentsAndNames() {
        assertEquals("You spent 20% less than in a usual month. Svago went down the most.", recapWords(good, hidden = true).body)
        for (recap in listOf(good, usual, more, thin, short)) {
            val w = recapWords(recap, hidden = true)
            for (text in listOf(w.title, w.body, w.caption, w.openLabel)) {
                assertFalse(Money.symbol() in text, "$recap shows an amount: $text")
                assertFalse(MASK in text, "$recap masks an amount: $text")
                // The percent, and the count of months the captions explain, are the only figures.
                assertFalse(text.replace("20%", "").replace(" 6 ", "").replace(" 3 ", "").any { it.isDigit() }, "$recap shows a figure: $text")
            }
        }
    }

    @Test fun theCaptionSaysHowManyMonthsTheUsualOneIsTheMiddleOf() {
        assertEquals(
            "Counted: all expenses except rent (Casa). A usual month is the middle of 4 recent months.",
            recapWords(usual.copy(usualOf = 4), hidden = false).caption,
        )
    }

    @Test fun theCaptionNamesWhatWasLeftOut() {
        assertEquals("Counted: all your expenses. A usual month is the middle of 6 recent months.", recapWords(usual.copy(rent = null), hidden = false).caption)
        assertEquals(
            "Counted: all expenses except rent (Casa) and losses on sales (Minusvalenze). A usual month is the middle of 6 recent months.",
            recapWords(usual.copy(losses = "Minusvalenze"), hidden = false).caption,
        )
        assertEquals(
            "Counted: all expenses except losses on sales (Minusvalenze). A usual month is the middle of 6 recent months.",
            recapWords(more.copy(rent = null, losses = "Minusvalenze"), hidden = false).caption,
        )
    }
}
