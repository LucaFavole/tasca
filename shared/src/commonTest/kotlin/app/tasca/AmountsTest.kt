package app.tasca

import app.tasca.domain.Money
import app.tasca.ui.MASK
import app.tasca.ui.amountText
import app.tasca.ui.signedAmountText
import app.tasca.ui.spokenAmounts
import kotlin.test.Test
import kotlin.test.assertEquals

/** How a hidden amount is written and read aloud. */
class AmountsTest {
    private val hiddenAmount = "$MASK\u00A0€"

    @Test fun aShownAmountIsWrittenAsMoneyWritesIt() {
        assertEquals(Money.format(123_456), amountText(123_456, hidden = false))
        assertEquals(Money.format(123_400, compact = true), amountText(123_400, hidden = false, compact = true))
    }

    @Test fun aHiddenAmountIsFourAsterisksAndTheCurrencyWhateverItsSizeOrSign() {
        assertEquals("****", MASK)
        for (cents in listOf(0L, 5L, 123_456L, -850L, -98_765_432_100L)) {
            assertEquals(hiddenAmount, amountText(cents, hidden = true))
            assertEquals(hiddenAmount, amountText(cents, hidden = true, compact = true))
        }
    }

    @Test fun aHiddenSignedAmountKeepsOnlyItsSign() {
        assertEquals(Money.signed(-700), signedAmountText(-700, hidden = false))
        assertEquals("+$hiddenAmount", signedAmountText(1_234, hidden = true))
        assertEquals("−$hiddenAmount", signedAmountText(-700, hidden = true))
        assertEquals(hiddenAmount, signedAmountText(0, hidden = true))
    }

    @Test fun aHiddenAmountUsesTheAppCurrency() {
        try {
            Money.currency = "USD"
            assertEquals("$MASK\u00A0${Money.symbol()}", amountText(123_456, hidden = true))
            assertEquals(Money.format(123_456).substringAfter('\u00A0'), Money.symbol())
        } finally {
            Money.currency = "EUR"
        }
    }

    @Test fun hiddenAmountsAreReadAsWords() {
        assertEquals("Amount hidden", spokenAmounts(hiddenAmount))
        assertEquals("Amount hidden", spokenAmounts("−$hiddenAmount"))
        assertEquals("Cash hidden amount", spokenAmounts("Cash $hiddenAmount"))
        assertEquals("+hidden amount  +3,2%", spokenAmounts("+$hiddenAmount  +3,2%"))
        assertEquals("hidden × 98,76 EUR", spokenAmounts("$MASK × 98,76 EUR"))
        assertEquals("Nothing hidden here", spokenAmounts("Nothing hidden here"))
    }
}
