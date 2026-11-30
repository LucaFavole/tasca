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

    private fun breakdown(holdings: List<Holding>, quotes: List<Quote>): Breakdown =
        Allocation.of(holdings, quotes.associateBy { it.symbol }, funds)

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

    @Test fun aHoldingWeighsItsValueAtItsQuoteOrItsCostWithoutOne() {
        val holdings = listOf(Holding(1, 1, "WORLD", "World", 10.0, 50_000), Holding(2, 1, "BOND", "Bonds", 10.0, 50_000))
        assertEquals(
            listOf(AssetClass.STOCKS to 50_000L, AssetClass.BONDS to 49_500L, AssetClass.CASH to 500L),
            breakdown(holdings, emptyList()).assets.map { it.key to it.cents },
        )
        val rising = breakdown(holdings, listOf(Quote("WORLD", 150.0, null, "USD", 0.9, 0)))
        assertEquals(
            listOf(AssetClass.STOCKS to 135_000L, AssetClass.BONDS to 49_500L, AssetClass.CASH to 500L),
            rising.assets.map { it.key to it.cents },
        )
        assertEquals(0.2 * 135_000 / 185_000 + 0.07 * 50_000 / 185_000, rising.averageTerPct!!, 1e-12)
    }

    @Test fun slicesAddUpToTheTotalToTheCent() {
        val thirds = Fund(
            "T", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 0.5, AssetClass.BONDS to 0.5)),
            TypedDetails(regions = mapOf(Region.NORTH_AMERICA to 33.3, Region.EUROPE to 33.3, Region.JAPAN to 33.3)),
        )
        val b = Allocation.of(listOf(Holding(1, 1, "T", "Thirds", 1.0, 1_001)), emptyMap(), listOf(thirds))
        assertEquals(listOf(501L, 500L), b.assets.map { it.cents })
        assertEquals(listOf(Region.NORTH_AMERICA to 334L, Region.EUROPE to 334L, Region.JAPAN to 333L), b.regions.map { it.key to it.cents })
        assertEquals(listOf<Slice<Sector>>(Slice(null, 501, 100.0)), b.sectors)
    }

    @Test fun anEmptyPortfolioHasNoSlicesAndNoCost() {
        assertEquals(
            Breakdown(emptyList(), emptyList(), emptyList(), null, 0, emptyList(), emptyList(), hasFundData = false),
            Allocation.of(emptyList(), emptyMap(), emptyList()),
        )
    }

    @Test fun thereIsFundDataOnceAHeldSymbolHasARow() {
        val world = listOf(Holding(1, 1, "WORLD", "World", 1.0, 10_000))
        assertTrue(Allocation.of(world, emptyMap(), funds).hasFundData)
        assertFalse(Allocation.of(listOf(Holding(1, 1, "NEW", "New", 1.0, 10_000)), emptyMap(), funds).hasFundData)
    }

    @Test fun aStockTakesItsRegionFromItsCountry() {
        fun regionOf(country: String) = Allocation.of(
            listOf(Holding(1, 1, "X", "X", 1.0, 10_000)), emptyMap(), listOf(Fund("X", FundProfile(type = "EQUITY", country = country))),
        ).regions.map { it.key }
        assertEquals(listOf(Region.EUROPE), regionOf("Italy"))
        assertEquals(listOf(Region.NORTH_AMERICA), regionOf("United States"))
        assertEquals(listOf(Region.JAPAN), regionOf("Japan"))
        assertEquals(listOf(Region.PACIFIC), regionOf("Australia"))
        assertEquals(listOf(Region.EMERGING), regionOf("Brazil"))
        assertEquals(listOf<Region?>(null), regionOf(""))
    }

    @Test fun aStockIsAllStocksWithNoTerEvenWhenOneWasTyped() {
        val stock = Fund("X", FundProfile(type = "EQUITY", country = "Italy", yahooTerPct = 0.5), TypedDetails(0.5))
        val b = Allocation.of(listOf(Holding(1, 1, "X", "X", 1.0, 10_000)), emptyMap(), listOf(stock))
        assertEquals(listOf(Slice(AssetClass.STOCKS, 10_000, 100.0)), b.assets)
        assertNull(b.averageTerPct)
        assertEquals(0, b.yearlyCostCents)
        assertEquals(emptyList(), b.missingTer)
        assertEquals(emptyList(), b.missingRegion)
    }

    @Test fun aSplitIsBlankOrAddsUpToAHundred() {
        assertTrue(Region.isValidSplit(emptyMap()))
        assertTrue(Region.isValidSplit(mapOf(Region.NORTH_AMERICA to 60.0, Region.EMERGING to 39.6)))
        assertFalse(Region.isValidSplit(mapOf(Region.NORTH_AMERICA to 60.0, Region.EMERGING to 39.4)))
        assertFalse(Region.isValidSplit(mapOf(Region.NORTH_AMERICA to 101.0, Region.EMERGING to -1.0)))
    }
}
