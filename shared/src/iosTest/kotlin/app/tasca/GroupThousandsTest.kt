package app.tasca

import app.tasca.domain.groupThousands
import kotlin.test.Test
import kotlin.test.assertEquals

/** Apple's Italian data groups only from 10.000; Tasca groups from 1.000 on iOS too, as Android does. */
class GroupThousandsTest {
    @Test fun groupsTheIntegerPartFromAThousand() {
        assertEquals("1.234,56 €", groupThousands("1234,56 €", ".", 3))
        assertEquals("-1.234.567,89 €", groupThousands("-1234567,89 €", ".", 3))
        assertEquals("1.234,5679", groupThousands("1234,5679", ".", 3))
        assertEquals("$1,000.00", groupThousands("$1000.00", ",", 3))
    }

    @Test fun leavesShortNumbersAndTheDecimalsAlone() {
        assertEquals("999,50 €", groupThousands("999,50 €", ".", 3))
        assertEquals("0,1234", groupThousands("0,1234", ".", 3))
        assertEquals("USD", groupThousands("USD", ".", 3))
    }
}
