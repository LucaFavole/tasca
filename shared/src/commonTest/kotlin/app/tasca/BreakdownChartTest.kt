package app.tasca

import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Sector
import app.tasca.ui.BreakdownChart
import app.tasca.ui.DonutPart
import app.tasca.ui.PartColor
import app.tasca.ui.PartColor.NoData
import app.tasca.ui.PartColor.Palette
import app.tasca.ui.PartColor.Rest
import app.tasca.ui.WidgetDonut
import app.tasca.ui.components.DonutArc
import app.tasca.ui.components.donutArcs
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the dashboard's donuts and the home-screen widgets draw, from a made-up fund worth 1.000,00 in stocks. */
class BreakdownChartTest {
    private val world = Fund(
        "TEST-WORLD",
        extraEtf = LookThrough(
            assets = mapOf(AssetClass.STOCKS to 1.0),
            countries = mapOf("US" to 0.6, "JP" to 0.1, "DE" to 0.1, "BR" to 0.1, "KY" to 0.05),
            sectors = mapOf(
                Sector.TECHNOLOGY to 0.30, Sector.FINANCIAL_SERVICES to 0.20, Sector.HEALTHCARE to 0.15, Sector.CONSUMER_CYCLICAL to 0.10,
                Sector.INDUSTRIALS to 0.08, Sector.COMMUNICATION_SERVICES to 0.06, Sector.UTILITIES to 0.05, Sector.CONSUMER_DEFENSIVE to 0.04, Sector.ENERGY to 0.02,
            ),
            sizes = mapOf(CapSize.LARGE to 0.7, CapSize.MID to 0.2, CapSize.SMALL to 0.1),
            fetchedAt = 1,
        ),
    )
    private val holdings = listOf(Holding(1, 1, "TEST-WORLD", "Test World ETF", 10.0, 100_000))

    private fun shown(chart: BreakdownChart, funds: List<Fund> = listOf(world), held: List<Holding> = holdings): WidgetDonut =
        chart.widget(held, emptyMap(), funds)

    private fun part(label: String, percent: String, cents: Long, color: PartColor, members: List<DonutPart> = emptyList()) =
        DonutPart(label, percent, cents, color, members)

    @Test fun regionsAreLargestFirstWithOtherOrNoDataLastInGrey() {
        assertEquals(
            WidgetDonut(
                listOf(
                    part("North America", "60,0%", 60_000, Palette(0)),
                    part("Europe", "10,0%", 10_000, Palette(1)),
                    part("Japan", "10,0%", 10_000, Palette(2)),
                    part("Emerging markets", "10,0%", 10_000, Palette(3)),
                    part("Other or no data", "10,0%", 10_000, NoData),
                ),
                null,
            ),
            shown(BreakdownChart.REGIONS),
            "the Cayman Islands and the unclassified rest are one Other row; equal parts follow the regions' order",
        )
    }

    @Test fun sectorsKeepTheFiveLargestAndMergeTheRestIntoOtherSectors() {
        assertEquals(
            listOf(
                part("Technology", "30,0%", 30_000, Palette(0)),
                part("Financial services", "20,0%", 20_000, Palette(1)),
                part("Healthcare", "15,0%", 15_000, Palette(2)),
                part("Consumer cyclical", "10,0%", 10_000, Palette(3)),
                part("Industrials", "8,0%", 8_000, Palette(4)),
                part(
                    "Other sectors", "17,0%", 17_000, Rest,
                    listOf(
                        part("Communication services", "6,0%", 6_000, Rest),
                        part("Utilities", "5,0%", 5_000, Rest),
                        part("Consumer defensive", "4,0%", 4_000, Rest),
                        part("Energy", "2,0%", 2_000, Rest),
                    ),
                ),
            ),
            shown(BreakdownChart.SECTORS).parts,
        )
    }

    @Test fun legendsBesideADonutUseShortNamesForTheLongOnes() {
        assertEquals(listOf("N. America", "Europe", "Japan", "Emerging", "Other"), shown(BreakdownChart.REGIONS).parts.map { it.shortLabel })
        val sectors = shown(BreakdownChart.SECTORS).parts
        assertEquals(listOf("Technology", "Financials", "Healthcare", "Cons. cyclical", "Industrials", "Others"), sectors.map { it.shortLabel })
        assertEquals(listOf("Comm. services", "Utilities", "Cons. defensive", "Energy"), sectors.last().members.map { it.shortLabel })
        assertEquals("Asia-Pac. dev.", part("Asia-Pacific developed", "1,0%", 1, Palette(4)).shortLabel)
        assertEquals("Materials", part("Basic materials", "1,0%", 1, Rest).shortLabel)
        assertEquals("North America", shown(BreakdownChart.REGIONS).parts.first().label, "the full name stays for the donut's hole")
    }

    @Test fun sixSectorsAreAllShownSinceOneLeftOverIsNotWorthMerging() {
        val six = world.copy(extraEtf = world.extraEtf.copy(sectors = world.extraEtf.sectors.filterKeys { it !in setOf(Sector.UTILITIES, Sector.CONSUMER_DEFENSIVE, Sector.ENERGY) }))
        val parts = shown(BreakdownChart.SECTORS, listOf(six)).parts
        assertEquals(listOf(Palette(0), Palette(1), Palette(2), Palette(3), Palette(4), Palette(5)), parts.map { it.color })
        assertEquals("Communication services", parts[5].label)
    }

    @Test fun sizesAreLargestFirstAndATinyPartReadsLessThanATenth() {
        assertEquals(
            listOf(
                part("Large cap", "70,0%", 70_000, Palette(0)),
                part("Mid cap", "20,0%", 20_000, Palette(1)),
                part("Small cap", "10,0%", 10_000, Palette(2)),
            ),
            shown(BreakdownChart.SIZES).parts,
        )
        val tiny = world.copy(extraEtf = world.extraEtf.copy(sizes = mapOf(CapSize.LARGE to 0.9996, CapSize.SMALL to 0.0004)))
        assertEquals(listOf("100,0%", "<0,1%"), shown(BreakdownChart.SIZES, listOf(tiny)).parts.map { it.percent })
    }

    @Test fun aStockWithNoSectorOrSizeIsTheGreyNoDataPartLast() {
        val stock = Fund("TEST-STOCK", yahoo = FundProfile(type = "EQUITY", country = "Italy"))
        val both = holdings + Holding(2, 1, "TEST-STOCK", "Test Stock", 1.0, 25_000)
        for (chart in listOf(BreakdownChart.SECTORS, BreakdownChart.SIZES)) {
            assertEquals(part("No data", "20,0%", 25_000, NoData), shown(chart, listOf(world, stock), both).parts.last(), chart.title)
        }
    }

    @Test fun everyDonutAddsUpToTheStocksAndItsPercentsToAHundred() {
        for (chart in BreakdownChart.entries) {
            val parts = shown(chart).parts
            assertEquals(100_000, parts.sumOf { it.cents }, chart.title)
            val sum = parts.sumOf { it.percent.removeSuffix("%").replace(',', '.').toDouble() }
            assertTrue(abs(sum - 100) <= 0.05 * parts.size, "${chart.title}: $sum")
        }
    }

    @Test fun withNothingToDrawTheWidgetSaysWhatToDo() {
        val none = WidgetDonut(emptyList(), "No investments yet")
        assertEquals(none, shown(BreakdownChart.REGIONS, held = emptyList()))
        val waiting = WidgetDonut(emptyList(), "Open Tasca and tap Update fund data")
        assertEquals(waiting, shown(BreakdownChart.REGIONS, funds = emptyList()), "no fund row yet")
        assertEquals(waiting, shown(BreakdownChart.SECTORS, funds = listOf(Fund("TEST-WORLD"))),"a row nothing was fetched for")
        val bonds = Fund("TEST-WORLD", extraEtf = LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), fetchedAt = 1))
        assertEquals(WidgetDonut(emptyList(), "None of your investments hold stocks"), shown(BreakdownChart.SIZES, listOf(bonds)))
    }

    @Test fun arcsStartAtTheTopWithAGapAndNothingForAnEmptyPart() {
        assertEquals(listOf(DonutArc(-89f, 268f), DonutArc(181f, 88f), DonutArc(271f, 0f)), donutArcs(listOf(300, 100, 0)))
        assertEquals(listOf(DonutArc(-90f, 360f)), donutArcs(listOf(5)), "one part closes the ring")
        assertTrue(donutArcs(listOf(1_000_000, 1)).last().sweep > 0f, "a tiny part still gets a sliver")
    }
}
