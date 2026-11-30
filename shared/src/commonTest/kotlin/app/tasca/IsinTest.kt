package app.tasca

import app.tasca.domain.Isin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IsinTest {
    @Test fun anIsinNeedsItsFormatAndCheckDigit() {
        for (isin in listOf("IE00BK5BQT80", "US0378331005", "IE00B4L5Y983", "LU0290358497", "DE0005557508")) assertTrue(Isin.isValid(isin), isin)
        for (isin in listOf("IE00BK5BQT81", "US0378331006", "IE00BK5BQT8", "IE00BK5BQT800", "1E00BK5BQT80", "IE00BK5BQT8X", "ie00bk5bqt80", ""))
            assertFalse(Isin.isValid(isin), isin)
    }

    @Test fun parsingTrimsAndCapitalises() {
        assertEquals("IE00BK5BQT80", Isin.parse(" ie00bk5bqt80 "))
        assertNull(Isin.parse("ie00bk5bqt81"))
    }
}
