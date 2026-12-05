package app.tasca

import app.tasca.domain.Money
import app.tasca.ui.MASK
import app.tasca.ui.amountText
import app.tasca.ui.spokenAmounts
import app.tasca.ui.veiled
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How a hidden amount is written, where it is blurred and where it can't be, and how it is read aloud. */
class AmountsTest {
    private val start = '\uE000'
    private val end = '\uE001'

    @Test fun aShownAmountIsWrittenAsMoneyWritesIt() {
        assertEquals(Money.format(123_456), amountText(123_456, hidden = false))
        assertEquals(Money.format(123_400, compact = true), amountText(123_400, hidden = false, compact = true))
    }

    @Test fun whereNothingCanBeBlurredAHiddenAmountIsFourAsterisksWhateverItsSize() {
        for (cents in listOf(0L, 5L, 123_456L, -98_765_432_100L)) {
            assertEquals("$MASK\u00A0€", amountText(cents, hidden = true))
            assertEquals("$MASK\u00A0€", amountText(cents, hidden = true, compact = true))
        }
    }

    @Test fun aVeiledAmountKeepsItsLengthSignAndCurrencyButNoneOfItsDigits() {
        assertEquals("${start}8.888,88$end\u00A0€", veiled(Money.format(123_456)))
        assertEquals("−${start}8,88$end\u00A0€", veiled(Money.signed(-700)))
        assertEquals("+${start}88,88$end\u00A0€", veiled(Money.signed(1_234)))
        assertEquals("${start}88,8$end", veiled("37,5"))
        assertEquals("no figure", veiled("no figure"))
        assertTrue(veiled(Money.format(123_456)).none { it in "1234567" })
    }

    @Test fun veiledAmountsAreReadAsWords() {
        assertEquals("Amount hidden", spokenAmounts(veiled(Money.format(123_456))))
        assertEquals("Amount hidden", spokenAmounts(veiled(Money.signed(-700))))
        assertEquals("Cash hidden amount", spokenAmounts("Cash ${veiled(Money.format(5_000))}"))
        assertEquals("+hidden amount  +3,2%", spokenAmounts("${veiled(Money.signed(700))}  +3,2%"))
        assertEquals("hidden × 98,76 EUR", spokenAmounts("${veiled("37")} × 98,76 EUR"))
        assertEquals("Nothing hidden here", spokenAmounts("Nothing hidden here"))
    }
}
