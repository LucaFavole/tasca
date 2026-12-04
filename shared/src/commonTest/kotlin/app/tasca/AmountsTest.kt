package app.tasca

import app.tasca.domain.Money
import app.tasca.ui.MASK
import app.tasca.ui.amountText
import app.tasca.ui.quantityText
import app.tasca.ui.signedAmountText
import app.tasca.ui.spokenAmounts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How a hidden amount is written and read aloud. */
class AmountsTest {
    private val masked = "$MASK €"

    @Test fun aShownAmountIsWrittenAsMoneyWritesIt() {
        assertEquals(Money.format(123_456), amountText(123_456, hidden = false))
        assertEquals(Money.format(123_400, compact = true), amountText(123_400, hidden = false, compact = true))
        assertEquals(Money.signed(-700), signedAmountText(-700, hidden = false))
    }

    @Test fun aHiddenAmountIsFourBulletsAndTheCurrencyWhateverItsSize() {
        for (cents in listOf(0L, 5L, 123_456L, -98_765_432_100L)) {
            assertEquals(masked, amountText(cents, hidden = true))
            assertEquals(masked, amountText(cents, hidden = true, compact = true))
        }
    }

    @Test fun aHiddenSignedAmountKeepsOnlyItsSign() {
        assertEquals("+$masked", signedAmountText(700, hidden = true))
        assertEquals("−$masked", signedAmountText(-700, hidden = true))
        assertEquals(masked, signedAmountText(0, hidden = true))
    }

    @Test fun aHiddenAmountUsesTheAppCurrency() {
        try {
            Money.currency = "USD"
            val hidden = amountText(123_456, hidden = true)
            assertEquals("$MASK ${Money.symbol()}", hidden)
            assertTrue(hidden.none { it.isDigit() })
            assertEquals(Money.format(123_456).substringAfter(' '), Money.symbol())
        } finally {
            Money.currency = "EUR"
        }
    }

    @Test fun aHiddenQuantityIsTheBulletsAlone() {
        assertEquals(MASK, quantityText(37.5, hidden = true))
        assertTrue(quantityText(37.5, hidden = false).startsWith("37"))
    }

    @Test fun hiddenAmountsAreReadAsWords() {
        assertEquals("Amount hidden", spokenAmounts(masked))
        assertEquals("Amount hidden", spokenAmounts("−$masked"))
        assertEquals("Cash hidden amount", spokenAmounts("Cash $masked"))
        assertEquals("+hidden amount  +3,2%", spokenAmounts("+$masked  +3,2%"))
        assertEquals("hidden × 98,76 EUR", spokenAmounts("$MASK × 98,76 EUR"))
    }
}
