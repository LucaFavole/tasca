package app.tasca

import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.domain.Allocation
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Contribution
import app.tasca.domain.Region
import app.tasca.domain.Sector
import app.tasca.domain.SliceDetail
import kotlin.test.Test
import kotlin.test.assertEquals

/** The holdings behind one slice of the dashboard's donuts, from made-up funds valued at their cost. */
class SliceDetailTest {
    private val holdings = listOf(
        Holding(1, 1, "WORLD", "World ETF", 1.0, 100_000),
        Holding(2, 2, "WORLD", "World ETF", 1.0, 50_000),
        Holding(3, 1, "MIX", "Mixed Fund", 1.0, 100_000),
        Holding(4, 1, "TRI", "Three Countries", 1.0, 10_000),
        Holding(5, 1, "ODD", "Odd Fund", 1.0, 33_333),
    )
    private val funds = listOf(
        stocks("WORLD", mapOf("US" to 0.6, "CA" to 0.1, "DE" to 0.2, "CN" to 0.1), Sector.TECHNOLOGY, CapSize.LARGE),
        stocks("MIX", mapOf("US" to 1.0), Sector.FINANCIAL_SERVICES, CapSize.MID, share = 0.6),
        stocks("TRI", mapOf("US" to 1.0 / 3, "CA" to 1.0 / 3, "JP" to 1.0 / 3), Sector.TECHNOLOGY, CapSize.LARGE),
    )
    private val stockCents = 150_000L + 60_000 + 10_000 + 33_333

    private fun stocks(symbol: String, countries: Map<String, Double>, sector: Sector, size: CapSize, share: Double = 1.0) = Fund(
        symbol,
        extraEtf = LookThrough(
            assets = if (share < 1) mapOf(AssetClass.STOCKS to share, AssetClass.BONDS to 1 - share) else mapOf(AssetClass.STOCKS to 1.0),
            countries = countries, sectors = mapOf(sector to 1.0), sizes = mapOf(size to 1.0), fetchedAt = 1,
        ),
    )

    private fun region(r: Region?) = Allocation.regionDetail(holdings, emptyMap(), funds, r)

    private fun contribution(symbol: String, name: String, cents: Long) = Contribution(symbol, name, cents, cents * 100.0 / stockCents)

    @Test fun aRegionListsItsHoldingsLargestFirstAndItsCountries() {
        val b = Allocation.of(holdings, emptyMap(), funds)
        assertEquals(stockCents, b.stockCents)
        assertEquals(
            SliceDetail(
                listOf(
                    contribution("WORLD", "World ETF", 105_000),
                    contribution("MIX", "Mixed Fund", 60_000),
                    contribution("TRI", "Three Countries", 6_667),
                ),
                b.countries.filter { it.key == "US" || it.key == "CA" },
            ),
            region(Region.NORTH_AMERICA),
            "the two accounts' World ETF counts once; the mixed fund for its 60% in stocks; a third of a cent is rounded up so they add up",
        )
        assertEquals(listOf("US", "CA"), region(Region.NORTH_AMERICA).countries.map { it.key })
        assertEquals(171_667L, b.regions.single { it.key == Region.NORTH_AMERICA }.cents)
    }

    @Test fun everySlicesHoldingsAddUpToItToTheCent() {
        val b = Allocation.of(holdings, emptyMap(), funds)
        for (s in b.regions) assertEquals(s.cents, region(s.key).holdings.sumOf { it.cents }, "${s.key}")
        for (s in b.sectors) assertEquals(s.cents, Allocation.sectorDetail(holdings, emptyMap(), funds, s.key).holdings.sumOf { it.cents }, "${s.key}")
        for (s in b.sizes) assertEquals(s.cents, Allocation.sizeDetail(holdings, emptyMap(), funds, s.key).holdings.sumOf { it.cents }, "${s.key}")
    }

    @Test fun aHoldingWithNoDataIsInEveryNoDataDetail() {
        val odd = listOf(contribution("ODD", "Odd Fund", 33_333))
        assertEquals(SliceDetail(odd), region(null), "no countries are listed for Other or no data")
        assertEquals(SliceDetail(odd), Allocation.sectorDetail(holdings, emptyMap(), funds, null))
        assertEquals(SliceDetail(odd), Allocation.sizeDetail(holdings, emptyMap(), funds, null))
    }

    @Test fun aSectorAndASizeListTheirHoldings() {
        assertEquals(
            listOf(contribution("WORLD", "World ETF", 150_000), contribution("TRI", "Three Countries", 10_000)),
            Allocation.sectorDetail(holdings, emptyMap(), funds, Sector.TECHNOLOGY).holdings,
        )
        assertEquals(listOf(contribution("MIX", "Mixed Fund", 60_000)), Allocation.sizeDetail(holdings, emptyMap(), funds, CapSize.MID).holdings)
        assertEquals(SliceDetail(emptyList()), Allocation.sectorDetail(holdings, emptyMap(), funds, Sector.ENERGY), "a slice nobody holds")
    }
}
