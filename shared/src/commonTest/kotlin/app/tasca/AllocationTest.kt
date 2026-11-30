package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.Quote
import app.tasca.data.TypedDetails
import app.tasca.domain.Allocation
import app.tasca.domain.AssetClass
import app.tasca.domain.Breakdown
import app.tasca.domain.Region
import app.tasca.domain.Sector
import app.tasca.domain.Slice
import app.tasca.domain.exposure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AllocationTest {
    private val funds = listOf(
        Fund(
            "WORLD",
            FundProfile(
                type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0),
                sectors = mapOf(Sector.TECHNOLOGY to 0.3, Sector.FINANCIAL_SERVICES to 0.2, Sector.HEALTHCARE to 0.5), yahooTerPct = 0.2,
            ),
            TypedDetails(regions = mapOf(Region.NORTH_AMERICA to 70.0, Region.EUROPE to 30.0)),
        ),
        Fund(
            "BOND", FundProfile(type = "ETF", assets = mapOf(AssetClass.BONDS to 0.99, AssetClass.CASH to 0.01), yahooTerPct = 0.1),
            TypedDetails(terPct = 0.07),
        ),
        Fund("ENEL", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy")),
    )

    /** Built as the Investments page builds it: each holding at its price in the app currency, or at cost without one. */
    private fun breakdown(holdings: List<Holding>, quotes: List<Quote>): Breakdown {
        val bySymbol = quotes.associateBy { it.symbol }
        return Allocation.of(holdings.map { it.symbol to it.valueCents(bySymbol[it.symbol]) }, funds.associate { it.symbol to it.exposure() })
    }

    @Test fun aPortfolioSplitsByAssetSectorAndRegionAndCostsItsFundsTer() {
        val b = breakdown(
            listOf(
                Holding(1, 1, "WORLD", "World", 6.0, 50_000),
                Holding(2, 2, "WORLD", "World", 4.0, 30_000),
                Holding(3, 1, "BOND", "Bonds", 5.0, 45_000),
                Holding(4, 1, "ENEL", "Enel", 100.0, 25_000),
                Holding(5, 2, "NEW", "No data, no price", 1.0, 20_000),
            ),
            listOf(
                Quote("WORLD", 100.0, null, "EUR", 1.0, 0),
                Quote("BOND", 100.0, null, "EUR", 1.0, 0),
                Quote("ENEL", 3.0, null, "EUR", 1.0, 0),
            ),
        )
        assertEquals(
            listOf(
                Slice(AssetClass.STOCKS, 130_000, 65.0), Slice(AssetClass.BONDS, 49_500, 24.75),
                Slice(AssetClass.CASH, 500, 0.25), Slice<AssetClass>(null, 20_000, 10.0),
            ),
            b.assets,
        )
        assertEquals(
            listOf(
                Slice(Sector.HEALTHCARE, 50_000, 100.0 / 3), Slice(Sector.TECHNOLOGY, 30_000, 20.0), Slice(Sector.UTILITIES, 30_000, 20.0),
                Slice(Sector.FINANCIAL_SERVICES, 20_000, 40.0 / 3), Slice<Sector>(null, 20_000, 40.0 / 3),
            ),
            b.sectors,
            "the bond fund has no stock part; the holding with no data counts in full as No data",
        )
        assertEquals(
            listOf(Slice(Region.NORTH_AMERICA, 70_000, 35.0), Slice(Region.EUROPE, 60_000, 30.0), Slice<Region>(null, 70_000, 35.0)),
            b.regions,
            "Enel is in Europe by its country; the bond fund and the holding with no data are Not set",
        )
        assertEquals(23_500.0 / 150_000, b.averageTerPct!!, 1e-12, "the user's 0.07% beats Yahoo's 0.10%; the stock is left out")
        assertEquals(235, b.yearlyCostCents)
        assertEquals(listOf("NEW"), b.missingTer)
        assertEquals(listOf("BOND", "NEW"), b.missingRegion, "a stock never asks for regions")
    }

    @Test fun slicesAddUpToTheTotalToTheCent() {
        val thirds = Fund(
            "T", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 0.5, AssetClass.BONDS to 0.5)),
            TypedDetails(regions = mapOf(Region.NORTH_AMERICA to 33.3, Region.EUROPE to 33.3, Region.JAPAN to 33.3)),
        )
        val b = Allocation.of(listOf("T" to 1_001L), mapOf("T" to thirds.exposure()))
        assertEquals(listOf(501L, 500L), b.assets.map { it.cents })
        assertEquals(listOf(Region.NORTH_AMERICA to 334L, Region.EUROPE to 334L, Region.JAPAN to 333L), b.regions.map { it.key to it.cents })
        assertEquals(listOf<Slice<Sector>>(Slice(null, 501, 100.0)), b.sectors)
    }

    @Test fun anEmptyPortfolioHasNoSlicesAndNoCost() {
        assertEquals(Breakdown(emptyList(), emptyList(), emptyList(), null, 0, emptyList(), emptyList()), Allocation.of(emptyList(), emptyMap()))
    }

    @Test fun aStockTakesItsRegionFromItsCountry() {
        fun regionOf(country: String) = Fund("X", FundProfile(type = "EQUITY", country = country)).exposure().regions
        assertEquals(mapOf(Region.EUROPE to 1.0), regionOf("Italy"))
        assertEquals(mapOf(Region.NORTH_AMERICA to 1.0), regionOf("United States"))
        assertEquals(mapOf(Region.JAPAN to 1.0), regionOf("Japan"))
        assertEquals(mapOf(Region.PACIFIC to 1.0), regionOf("Australia"))
        assertEquals(mapOf(Region.EMERGING to 1.0), regionOf("Brazil"))
        assertEquals(emptyMap(), regionOf(""))
        val stock = Fund("X", FundProfile(type = "EQUITY", country = "Italy", yahooTerPct = 0.5), TypedDetails(0.5)).exposure()
        assertFalse(stock.isFund)
        assertNull(stock.terPct)
        assertEquals(mapOf(AssetClass.STOCKS to 1.0), stock.assets)
    }

    @Test fun aSplitIsBlankOrAddsUpToAHundred() {
        assertTrue(Region.isValidSplit(emptyMap()))
        assertTrue(Region.isValidSplit(mapOf(Region.NORTH_AMERICA to 60.0, Region.EMERGING to 39.6)))
        assertFalse(Region.isValidSplit(mapOf(Region.NORTH_AMERICA to 60.0, Region.EMERGING to 39.4)))
        assertFalse(Region.isValidSplit(mapOf(Region.NORTH_AMERICA to 101.0, Region.EMERGING to -1.0)))
    }
}
