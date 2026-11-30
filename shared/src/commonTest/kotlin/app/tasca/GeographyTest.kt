package app.tasca

import app.tasca.domain.Countries
import app.tasca.domain.Market
import app.tasca.domain.Region
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GeographyTest {
    @Test fun eachCountryFallsInItsRegion() {
        assertEquals(Region.NORTH_AMERICA, Region.of("US"))
        assertEquals(Region.NORTH_AMERICA, Region.of("CA"))
        for (c in listOf("IT", "DE", "GB", "CH", "IE", "IS", "LI", "MC")) assertEquals(Region.EUROPE, Region.of(c), c)
        assertEquals(Region.EUROPE, Region.of("IL"), "MSCI groups Israel with developed Europe")
        assertEquals(Region.JAPAN, Region.of("JP"))
        for (c in listOf("AU", "NZ", "HK", "SG")) assertEquals(Region.PACIFIC, Region.of(c), c)
        for (c in listOf("CN", "TW", "IN", "BR", "PL", "GR", "SA")) assertEquals(Region.EMERGING, Region.of(c), c)
        assertEquals(Region.EMERGING, Region.of("KR"), "Korea follows MSCI")
    }

    @Test fun offshoreDomicilesAndUnknownCodesAreNoRegion() {
        for (c in listOf("KY", "BM", "JE", "GG", "IM", "VG", "PA", "XX", "")) assertNull(Region.of(c), c)
    }

    @Test fun onlyEmergingMarketsAreEmerging() {
        assertEquals(listOf(Market.DEVELOPED, Market.DEVELOPED, Market.DEVELOPED, Market.DEVELOPED, Market.EMERGING), Region.entries.map { it.market })
    }

    @Test fun countriesHaveEnglishNamesAndYahooNamesHaveCodes() {
        assertEquals("Cayman Islands", Countries.name("KY"))
        assertEquals("South Korea", Countries.name("KR"))
        assertEquals("XX", Countries.name("XX"))
        assertEquals("IT", Countries.code("Italy"))
        assertEquals("US", Countries.code("United States"))
        assertEquals("KR", Countries.code("South Korea"))
        assertEquals("GB", Countries.code(" united kingdom "))
        assertNull(Countries.code("Atlantis"))
    }
}
