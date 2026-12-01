package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.data.TopHolding
import app.tasca.data.TypedDetails
import app.tasca.domain.Allocation
import app.tasca.domain.AssetClass
import app.tasca.domain.Breakdown
import app.tasca.domain.CapSize
import app.tasca.domain.Company
import app.tasca.domain.Market
import app.tasca.domain.Region
import app.tasca.domain.Sector
import app.tasca.domain.Slice
import kotlinx.datetime.LocalDate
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
        ),
        Fund(
            "BOND", FundProfile(type = "ETF", assets = mapOf(AssetClass.BONDS to 0.99, AssetClass.CASH to 0.01), yahooTerPct = 0.1),
            typed = TypedDetails(terPct = 0.07),
        ),
        Fund("ENEL", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy")),
    )

    private fun breakdown(holdings: List<Holding>, quotes: List<Quote>): Breakdown =
        Allocation.of(holdings, quotes.associateBy { it.symbol }, funds)

    @Test fun yahooDataSplitsTheStockPartAndCostsTheFundsTer() {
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
        assertEquals(150_000, b.stockCents, "the holding with no data counts in full as stocks")
        assertEquals(50_000, b.leftOutCents)
        assertEquals(
            listOf(
                Slice(Sector.HEALTHCARE, 50_000, 100.0 / 3), Slice(Sector.TECHNOLOGY, 30_000, 20.0), Slice(Sector.UTILITIES, 30_000, 20.0),
                Slice(Sector.FINANCIAL_SERVICES, 20_000, 40.0 / 3), Slice<Sector>(null, 20_000, 40.0 / 3),
            ),
            b.sectors,
        )
        assertEquals(
            listOf(Slice(Region.EUROPE, 30_000, 20.0), Slice<Region>(null, 120_000, 80.0)),
            b.regions,
            "Enel is in Europe by its country; Yahoo has no countries for a fund",
        )
        assertEquals(listOf(Slice("IT", 30_000, 20.0), Slice<String>(null, 120_000, 80.0)), b.countries)
        assertEquals(23_500.0 / 150_000, b.averageTerPct!!, 1e-12, "the user's 0.07% beats Yahoo's 0.10%; the stock is left out")
        assertEquals(235, b.yearlyCostCents)
        assertEquals(listOf("NEW"), b.missingTer)
        assertEquals(listOf("WORLD", "NEW"), b.missingIsin, "the bond fund holds no stocks, so its ISIN isn't asked for")
        assertEquals(listOf("WORLD", "NEW"), b.missingCountries)
    }

    /** An equity fund with extraETF data, a bond fund, a money market fund and a stock, worth 2,000.00 in all. */
    private val mixed = listOf(
        Fund(
            "EQ.MI",
            FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), sectors = mapOf(Sector.TECHNOLOGY to 1.0), yahooTerPct = 0.3),
            LookThrough(
                assets = mapOf(AssetClass.STOCKS to 0.9, AssetClass.CASH to 0.1),
                countries = mapOf("US" to 0.6, "JP" to 0.1, "KR" to 0.1, "KY" to 0.1),
                sectors = mapOf(Sector.TECHNOLOGY to 0.5, Sector.HEALTHCARE to 0.5),
                sizes = mapOf(CapSize.LARGE to 0.8, CapSize.MID to 0.2),
                currencies = mapOf("USD" to 0.7, "JPY" to 0.1, "KRW" to 0.2),
                top = listOf(TopHolding("Apple", "US0378331005", 0.05), TopHolding("Samsung", "KR7005930003", 0.02)),
                terPct = 0.2,
                asOf = LocalDate(2026, 10, 31),
            ),
            TypedDetails(isin = "IE00BK5BQT80"),
        ),
        Fund(
            "BOND.MI",
            extraEtf = LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), currencies = mapOf("USD" to 1.0), terPct = 0.1, asOf = LocalDate(2026, 11, 25)),
            matchedIsin = "IE00BDBRDM35",
        ),
        Fund("XEON.DE", extraEtf = LookThrough(assets = mapOf(AssetClass.CASH to 1.0), terPct = 0.1)),
        Fund(
            "AAPL",
            FundProfile(type = "EQUITY", sectors = mapOf(Sector.TECHNOLOGY to 1.0), country = "United States", marketCap = 5.16e12, marketCapCurrency = "USD"),
            typed = TypedDetails(isin = "US0378331005"),
        ),
    )

    private val mixedHoldings = listOf(
        Holding(1, 1, "EQ.MI", "Equity ETF", 1.0, 100_000),
        Holding(2, 1, "BOND.MI", "Bond ETF", 1.0, 50_000),
        Holding(3, 1, "XEON.DE", "Money market", 1.0, 30_000),
        Holding(4, 1, "AAPL", "Apple Inc.", 1.0, 15_000),
    )

    @Test fun regionsSectorsAndSizesAreOverTheStockPartOnly() {
        val b = Allocation.of(mixedHoldings, mapOf("AAPL" to Quote("AAPL", 200.0, null, "USD", 1.0, 0)), mixed)
        assertEquals(
            listOf(Slice(AssetClass.STOCKS, 110_000, 55.0), Slice(AssetClass.BONDS, 50_000, 25.0), Slice(AssetClass.CASH, 40_000, 20.0)),
            b.assets,
            "the money market fund is cash; the stock is at its quote",
        )
        assertEquals(110_000, b.stockCents)
        assertEquals(90_000, b.leftOutCents)
        val ninth = 9_000 * 100.0 / 110_000
        assertEquals(
            listOf(
                Slice("US", 74_000, 74_000 * 100.0 / 110_000), Slice("JP", 9_000, ninth), Slice("KR", 9_000, ninth), Slice("KY", 9_000, ninth),
                Slice<String>(null, 9_000, ninth),
            ),
            b.countries,
            "the fund's unclassified tenth of its stock part is Other",
        )
        assertEquals(
            listOf(
                Slice(Region.NORTH_AMERICA, 74_000, 74_000 * 100.0 / 110_000), Slice(Region.JAPAN, 9_000, ninth),
                Slice(Region.EMERGING, 9_000, ninth), Slice<Region>(null, 18_000, 2 * ninth),
            ),
            b.regions,
            "the Cayman Islands are no region",
        )
        assertEquals(
            listOf(Slice(Market.DEVELOPED, 83_000, 83_000 * 100.0 / 110_000), Slice(Market.EMERGING, 9_000, ninth), Slice<Market>(null, 18_000, 2 * ninth)),
            b.markets,
        )
        assertEquals(
            listOf(Slice(Sector.TECHNOLOGY, 65_000, 65_000 * 100.0 / 110_000), Slice(Sector.HEALTHCARE, 45_000, 45_000 * 100.0 / 110_000)),
            b.sectors,
            "extraETF's sectors win over Yahoo's",
        )
        assertEquals(
            listOf(Slice(CapSize.LARGE, 92_000, 92_000 * 100.0 / 110_000), Slice(CapSize.MID, 18_000, 18_000 * 100.0 / 110_000)),
            b.sizes,
        )
        assertEquals(
            listOf(Slice("USD", 83_000, 83_000 * 100.0 / 110_000), Slice("KRW", 18_000, 18_000 * 100.0 / 110_000), Slice("JPY", 9_000, ninth)),
            b.currencies,
        )
        assertEquals(
            listOf(
                Company("Apple", "US0378331005", 25_000, 25_000 * 100.0 / 110_000),
                Company("Samsung", "KR7005930003", 2_000, 2_000 * 100.0 / 110_000),
            ),
            b.topCompanies,
            "Apple held directly merges with the fund's Apple by ISIN",
        )
        assertEquals(28_000.0 / 180_000, b.averageTerPct!!, 1e-12, "bond and money market funds cost too; extraETF's TER beats Yahoo's")
        assertEquals(280, b.yearlyCostCents)
        assertEquals(LocalDate(2026, 10, 31)..LocalDate(2026, 10, 31), b.asOf, "the bond fund's date is of data left out")
        assertEquals(emptyList(), b.missingTer)
        assertEquals(emptyList(), b.missingIsin, "the money market fund has no ISIN, but holds no stocks")
        assertEquals(emptyList(), b.missingCountries)
    }

    @Test fun companiesMergeByIsinAcrossFundsAndAStockWithoutIsinIsItsOwnRow() {
        fun fund(symbol: String, vararg top: TopHolding) =
            Fund(symbol, extraEtf = LookThrough(assets = mapOf(AssetClass.STOCKS to 1.0), top = top.toList()))
        val funds = listOf(
            fund("A", TopHolding("Apple", "US0378331005", 0.1), TopHolding("Microsoft", "US5949181045", 0.05)),
            fund("B", TopHolding("Apple Inc", "US0378331005", 0.2), TopHolding("Nestle", null, 0.01)),
            Fund("MSFT", FundProfile(type = "EQUITY", country = "United States")),
        )
        val holdings = listOf(
            Holding(1, 1, "A", "A", 1.0, 100_000), Holding(2, 1, "B", "B", 1.0, 50_000), Holding(3, 1, "MSFT", "Microsoft Corp", 1.0, 2_000),
        )
        assertEquals(
            listOf(
                Company("Apple", "US0378331005", 20_000, 20_000 * 100.0 / 152_000),
                Company("Microsoft", "US5949181045", 5_000, 5_000 * 100.0 / 152_000),
                Company("Microsoft Corp", null, 2_000, 2_000 * 100.0 / 152_000),
                Company("Nestle", null, 500, 500 * 100.0 / 152_000),
            ),
            Allocation.of(holdings, emptyMap(), funds).topCompanies,
        )
    }

    @Test fun aCompanyOfAFundWithNoStockPartHasNoPercent() {
        val odd = Fund("F", extraEtf = LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), top = listOf(TopHolding("Odd", null, 0.1))))
        val b = Allocation.of(listOf(Holding(1, 1, "F", "F", 1.0, 100_000)), emptyMap(), listOf(odd))
        assertEquals(0, b.stockCents)
        assertEquals(listOf(Company("Odd", null, 10_000, 0.0)), b.topCompanies)
    }

    @Test fun onlyTheTenLargestCompaniesAreListed() {
        val top = (1..12).map { TopHolding("Company $it", null, it / 100.0) }
        val b = Allocation.of(
            listOf(Holding(1, 1, "F", "F", 1.0, 100_000)), emptyMap(),
            listOf(Fund("F", extraEtf = LookThrough(assets = mapOf(AssetClass.STOCKS to 1.0), top = top))),
        )
        assertEquals((12 downTo 3).map { "Company $it" }, b.topCompanies.map { it.name })
        assertEquals(12_000, b.topCompanies.first().cents)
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

    @Test fun slicesAddUpToTheirTotalToTheCent() {
        val thirds = Fund(
            "T",
            FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 0.5, AssetClass.BONDS to 0.5)),
            LookThrough(
                sectors = mapOf(Sector.TECHNOLOGY to 0.333, Sector.ENERGY to 0.333, Sector.UTILITIES to 0.333),
                countries = mapOf("US" to 1.0 / 3, "JP" to 1.0 / 3, "KR" to 1.0 / 3),
            ),
        )
        val b = Allocation.of(listOf(Holding(1, 1, "T", "Thirds", 1.0, 1_001)), emptyMap(), listOf(thirds))
        assertEquals(listOf(AssetClass.STOCKS to 501L, AssetClass.BONDS to 500L), b.assets.map { it.key to it.cents }, "a tie goes to the first class")
        assertEquals(501, b.stockCents, "the stock part is 500.5 cents")
        assertEquals(listOf(Sector.TECHNOLOGY to 167L, Sector.ENERGY to 167L, Sector.UTILITIES to 167L), b.sectors.map { it.key to it.cents })
        assertEquals(listOf("JP" to 167L, "KR" to 167L, "US" to 167L), b.countries.map { it.key to it.cents })
        assertEquals(listOf(Region.NORTH_AMERICA to 167L, Region.JAPAN to 167L, Region.EMERGING to 167L), b.regions.map { it.key to it.cents })
        assertEquals(listOf(Market.DEVELOPED to 334L, Market.EMERGING to 167L), b.markets.map { it.key to it.cents })
        assertEquals(listOf<Slice<CapSize>>(Slice(null, 501, 100.0)), b.sizes)
    }

    @Test fun anEmptyPortfolioHasNoSlicesAndNoCost() {
        assertEquals(
            Breakdown(
                stockCents = 0, leftOutCents = 0, assets = emptyList(), regions = emptyList(), countries = emptyList(), markets = emptyList(),
                sectors = emptyList(), sizes = emptyList(), currencies = emptyList(), topCompanies = emptyList(), averageTerPct = null,
                yearlyCostCents = 0, asOf = null, missingTer = emptyList(), missingIsin = emptyList(), missingCountries = emptyList(),
                hasFundData = false,
            ),
            Allocation.of(emptyList(), emptyMap(), emptyList()),
        )
    }

    @Test fun aPortfolioWithoutStocksHasOnlyItsAssetMix() {
        val b = Allocation.of(listOf(Holding(1, 1, "XEON.DE", "Money market", 1.0, 30_000)), emptyMap(), mixed)
        assertEquals(listOf(Slice(AssetClass.CASH, 30_000, 100.0)), b.assets)
        assertEquals(0, b.stockCents)
        assertEquals(30_000, b.leftOutCents)
        assertEquals(emptyList(), b.regions)
        assertEquals(emptyList(), b.sectors)
        assertEquals(emptyList(), b.topCompanies)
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
        assertEquals(listOf<Region?>(null), regionOf("Bermuda"))
        assertEquals(listOf<Region?>(null), regionOf(""))
    }

    @Test fun aStockTakesItsSizeFromItsMarketCapInUsd() {
        fun sizeOf(cap: Double?, currency: String) = Allocation.of(
            listOf(Holding(1, 1, "X", "X", 1.0, 10_000)), emptyMap(),
            listOf(Fund("X", FundProfile(type = "EQUITY", country = "Italy", marketCap = cap, marketCapCurrency = currency))),
        ).sizes.map { it.key }
        assertEquals(listOf(CapSize.LARGE), sizeOf(10e9, "USD"))
        assertEquals(listOf(CapSize.MID), sizeOf(9.9e9, "USD"))
        assertEquals(listOf(CapSize.MID), sizeOf(2e9, "USD"))
        assertEquals(listOf(CapSize.SMALL), sizeOf(1.9e9, "USD"))
        assertEquals(listOf<CapSize?>(null), sizeOf(95e9, "EUR"), "a cap not converted into USD is no data")
        assertEquals(listOf<CapSize?>(null), sizeOf(null, ""))
    }

    @Test fun anEquityWithoutCountryOrSectorIsAnUnknownInstrument() {
        val gold = Fund("4GLD.DE", FundProfile(type = "EQUITY"))
        val b = Allocation.of(listOf(Holding(1, 1, "4GLD.DE", "Xetra-Gold", 1.0, 10_000)), emptyMap(), listOf(gold))
        assertEquals(listOf(Slice<AssetClass>(null, 10_000, 100.0)), b.assets, "not Stocks")
        assertEquals(emptyList(), b.topCompanies, "not a company")
        assertEquals(listOf("4GLD.DE"), b.missingIsin)
        assertEquals(listOf("4GLD.DE"), b.missingTer)
    }

    @Test fun aCryptocurrencyIsAllOtherAndAsksForNothing() {
        val btc = Fund("BTC-EUR", FundProfile(type = "CRYPTOCURRENCY"))
        val b = Allocation.of(listOf(Holding(1, 1, "BTC-EUR", "Bitcoin EUR", 1.0, 10_000)), emptyMap(), listOf(btc))
        assertEquals(listOf(Slice(AssetClass.OTHER, 10_000, 100.0)), b.assets)
        assertEquals(0, b.stockCents)
        assertEquals(emptyList(), b.missingIsin + b.missingTer + b.missingCountries)
    }

    @Test fun aStockIsAllStocksWithNoTerEvenWhenOneWasTyped() {
        val stock = Fund("X", FundProfile(type = "EQUITY", country = "Italy", yahooTerPct = 0.5), typed = TypedDetails(0.5))
        val b = Allocation.of(listOf(Holding(1, 1, "X", "X", 1.0, 10_000)), emptyMap(), listOf(stock))
        assertEquals(listOf(Slice(AssetClass.STOCKS, 10_000, 100.0)), b.assets)
        assertNull(b.averageTerPct)
        assertEquals(0, b.yearlyCostCents)
        assertEquals(emptyList(), b.missingTer)
        assertEquals(emptyList(), b.missingIsin, "a stock's ISIN only merges it with funds' positions")
    }
}
