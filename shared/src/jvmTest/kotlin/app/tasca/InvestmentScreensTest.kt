package app.tasca

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tasca.data.Account
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.FundRefresh
import app.tasca.data.FundSource
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.data.TopHolding
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Money
import app.tasca.domain.Sector
import app.tasca.io.Http
import app.tasca.io.HttpResponse
import app.tasca.ui.AppViewModel
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.OTHER_OR_NO_DATA
import app.tasca.ui.Settings
import app.tasca.ui.fundRefreshMessage
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.InvestmentDashboard
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The investments dashboard, the holding edit screen and the update message, the screens rendered on the desktop
 * JVM. PNGs are written only when the build is run with -Pscreenshots=<folder>.
 */
@OptIn(ExperimentalTestApi::class)
class InvestmentScreensTest {
    private val holdings = listOf(
        Holding(1, accountId = 1, symbol = "WORLD.MI", name = "World ETF", quantity = 10.0, investedCents = 500_000),
        Holding(2, accountId = 1, symbol = "BOND.MI", name = "Bond ETF", quantity = 10.0, investedCents = 300_000),
        Holding(3, accountId = 1, symbol = "CASH.MI", name = "Cash ETF", quantity = 10.0, investedCents = 100_000),
        Holding(4, accountId = 1, symbol = "ACME.MI", name = "Acme", quantity = 100.0, investedCents = 150_000),
    )
    private val quotes = listOf(
        Quote("WORLD.MI", 600.0, null, "EUR", 1.0, 0),
        Quote("BOND.MI", 300.0, null, "EUR", 1.0, 0),
        Quote("CASH.MI", 100.0, null, "EUR", 1.0, 0),
        Quote("ACME.MI", 20.0, null, "EUR", 1.0, 0),
    ).associateBy { it.symbol }
    private val funds = listOf(
        Fund(
            "WORLD.MI",
            FundProfile(type = "ETF", yahooTerPct = 0.25, fetchedAt = 1),
            LookThrough(
                name = "World ETF Acc",
                assets = mapOf(AssetClass.STOCKS to 1.0),
                countries = mapOf("US" to 0.6, "DE" to 0.2, "JP" to 0.11, "CN" to 0.09),
                sectors = mapOf(
                    Sector.TECHNOLOGY to 0.3, Sector.FINANCIAL_SERVICES to 0.2, Sector.HEALTHCARE to 0.15, Sector.INDUSTRIALS to 0.12,
                    Sector.CONSUMER_CYCLICAL to 0.1, Sector.ENERGY to 0.08, Sector.BASIC_MATERIALS to 0.05,
                ),
                sizes = mapOf(CapSize.LARGE to 0.85, CapSize.MID to 0.1, CapSize.SMALL to 0.05),
                currencies = mapOf("USD" to 0.6, "EUR" to 0.2, "JPY" to 0.11, "CNY" to 0.09),
                top = listOf(TopHolding("Fruit Computers", "US0000000001", 0.05)),
                terPct = 0.2,
                asOf = LocalDate(2026, 10, 31),
                fetchedAt = 1,
            ),
            matchedIsin = "IE00BK5BQT80",
        ),
        Fund("BOND.MI", FundProfile(type = "ETF", fetchedAt = 1), LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), fetchedAt = 1)),
        Fund("CASH.MI", FundProfile(type = "ETF", fetchedAt = 1), LookThrough(assets = mapOf(AssetClass.CASH to 1.0), terPct = 0.1, fetchedAt = 1)),
        Fund("ACME.MI", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy", fetchedAt = 1)),
    )

    private fun ComposeUiTest.show(
        theme: ColorTheme = ColorTheme.VIOLET,
        mode: ThemeMode = ThemeMode.LIGHT,
        scroll: Boolean = true,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) {
            TascaTheme(mode, theme) {
                val base = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                Column(if (scroll) base.verticalScroll(rememberScrollState()).padding(16.dp) else base) { content() }
            }
        }
    }

    private val shots = System.getProperty("tasca.screenshots")?.let { File(it).apply { mkdirs() } }

    /** Writes the screen as [name].png, an open sheet over it included. */
    private fun ComposeUiTest.png(name: String) {
        val dir = shots ?: return
        ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    private val anywhere = SemanticsMatcher("anywhere") { true }

    /** Nodes on the open bottom sheet, which the desktop shows in a dialog over the screen. */
    private val inSheet = hasAnyAncestor(isDialog())

    /** The texts on the line of the last node showing [label] [within] a part of the screen, from it rightwards: the name and its value. */
    private fun ComposeUiTest.row(label: String, within: SemanticsMatcher = anywhere): List<String> {
        val anchor = onAllNodes(hasText(label) and within, useUnmergedTree = true).fetchSemanticsNodes().last()
        val top = anchor.positionInRoot.y
        val bottom = top + anchor.size.height
        return onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and within, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { (it.positionInRoot.y + it.size.height / 2) in top..bottom && it.positionInRoot.x >= anchor.positionInRoot.x }
            .sortedBy { it.positionInRoot.x }
            .map { n -> n.config[SemanticsProperties.Text].joinToString { it.text } }
    }

    /** Whether the last text showing [label] is laid out on one line, with nothing cut off by an ellipsis. */
    private fun ComposeUiTest.fitsOnOneLine(label: String, substring: Boolean = false): Boolean {
        val node = onAllNodesWithText(label, substring, useUnmergedTree = true).fetchSemanticsNodes().last()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single().let { it.lineCount == 1 && !it.isLineEllipsized(0) }
    }

    private fun amount(cents: Long) = Money.format(cents, compact = true)

    private fun ComposeUiTest.dashboard(holdings: List<Holding>, funds: List<Fund>, quotes: Map<String, Quote> = this@InvestmentScreensTest.quotes) =
        show { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) }

    private fun ComposeUiTest.top(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().first().positionInRoot.y

    /** Each legend row of the main portfolio's three charts: its short name, its percent and its amount. */
    private val chartRows = listOf(
        Triple("N. America", "45,0%", 360_000L), Triple("Europe", "40,0%", 320_000L), Triple("Japan", "8,3%", 66_000L),
        Triple("Emerging", "6,8%", 54_000L),
        Triple("Utilities", "25,0%", 200_000L), Triple("Technology", "22,5%", 180_000L), Triple("Financials", "15,0%", 120_000L),
        Triple("Healthcare", "11,3%", 90_000L), Triple("Industrials", "9,0%", 72_000L), Triple("Cons. cyclical", "7,5%", 60_000L),
        Triple("Energy", "6,0%", 48_000L), Triple("Materials", "3,8%", 30_000L),
        Triple("Large cap", "63,8%", 510_000L), Triple("Mid cap", "7,5%", 60_000L), Triple("Small cap", "3,8%", 30_000L), Triple("No data", "25,0%", 200_000L),
    )

    /** Rows under More details, once it is open. */
    private val detailRows = listOf(
        Triple("United States", "45,0%", 360_000L), Triple("Italy", "25,0%", 200_000L), Triple("CNY", "6,8%", 54_000L),
        Triple("Fruit Computers", "3,8%", 30_000L),
        Triple("Stocks", "66,7%", 800_000L), Triple("Bonds", "25,0%", 300_000L), Triple("Cash and money market", "8,3%", 100_000L),
    )

    @Test fun theThreeChartsComeFirstWithAPercentOnEveryRow() = runDesktopComposeUiTest(822, 6400) {
        dashboard(holdings, funds)

        onNodeWithText("Stocks 67% · data 31 ", substring = true).assertExists()
        onNodeWithText("Fund data from", substring = true).assertDoesNotExist()
        onNodeWithText("have no fund data yet", substring = true).assertDoesNotExist()
        for ((label, pct, _) in chartRows) assertEquals(listOf(label, pct), row(label), label)
        onNodeWithText("more sectors", substring = true).assertDoesNotExist()
        onNodeWithText("Show all", substring = true).assertDoesNotExist()
        onNodeWithText("Top countries").assertDoesNotExist()
        png("dashboard-violet-light")
    }

    @Test fun moreDetailsIsFoldedUntilTappedAndFoldsAgain() = runDesktopComposeUiTest(822, 6400) {
        val details = listOf("Top countries", "Largest companies", "Currencies", "Asset mix", "Costs")
        dashboard(holdings, funds)
        details.forEach { onNodeWithText(it).assertDoesNotExist() }

        onNodeWithText("More details").performClick()
        details.forEach { onNodeWithText(it).assertExists() }
        onNodeWithText("Developed markets 93,3% · Emerging markets 6,8%").assertExists()
        for ((label, pct, _) in detailRows) assertEquals(listOf(label, pct), row(label), label)
        onNodeWithText("Your funds cost 0,19% a year on average, about ${Money.format(1_300)}.").assertExists()
        onNodeWithText("Not counting 1 fund with no TER.").assertExists()
        png("dashboard-violet-light-details")

        onNodeWithText("More details").performClick()
        details.forEach { onNodeWithText(it).assertDoesNotExist() }
    }

    @Test fun theSwitchShowsAmountsInsteadOfPercentsOnEveryRow() = runDesktopComposeUiTest(822, 6400) {
        dashboard(holdings, funds)
        onNodeWithText("More details").performClick()
        val symbol = Money.format(0, compact = true).filterNot { it.isDigit() }.trim()

        onNodeWithContentDescription("Show amounts").performClick()
        for ((label, _, cents) in chartRows + detailRows) {
            val r = row(label)
            assertEquals(listOf(label, amount(cents)), r, label)
            assertTrue(r.none { "%" in it }, "$label shows a percent too")
        }
        png("dashboard-violet-light-amounts")

        onNodeWithContentDescription("Show percents").performClick()
        for ((label, pct, _) in chartRows + detailRows) {
            val r = row(label)
            assertEquals(listOf(label, pct), r, label)
            assertTrue(r.none { symbol in it }, "$label shows an amount too")
        }
    }

    /** The main portfolio with its world fund holding all eleven sectors, so Sectors has a rest to show. */
    private fun everySector() = funds.map { if (it.symbol == "WORLD.MI") it.copy(extraEtf = it.extraEtf.copy(sectors = eleven)) else it }

    /** The main portfolio with its world fund in every region, Other included, and all eleven sectors. */
    private fun everyPart() = everySector().map {
        if (it.symbol != "WORLD.MI") it
        else it.copy(extraEtf = it.extraEtf.copy(countries = mapOf("US" to 0.5, "DE" to 0.15, "JP" to 0.1, "AU" to 0.08, "CN" to 0.07, "KY" to 0.05)))
    }

    /** Every short name the legends show for [everyPart], once Show all lists each sector. */
    private val everyLegendLabel = listOf(
        "N. America", "Europe", "Japan", "Asia-Pac. dev.", "Emerging", "Other",
        "Utilities", "Technology", "Financials", "Healthcare", "Industrials", "Cons. cyclical", "Comm. services", "Cons. defensive",
        "Energy", "Materials", "Real estate",
        "Large cap", "Mid cap", "Small cap", "No data",
    )

    @Test fun atATextScaleOf130TheLegendStaysBesideTheDonutAndNoNameWraps() = runDesktopComposeUiTest(822, 6400) {
        show(fontScale = 1.3f) { InvestmentDashboard(holdings, quotes, everyPart(), updating = false, onUpdate = {}, onEdit = {}) }
        onNodeWithText("Show all 11").performClick()
        val hole = onAllNodesWithText("North America").fetchSemanticsNodes().single()
        val legend = onAllNodesWithText("N. America", useUnmergedTree = true).fetchSemanticsNodes().single()
        assertTrue(legend.positionInRoot.x > hole.positionInRoot.x + hole.size.width, "the legend is beside the donut")
        for (switch in listOf("Show percents", "Show amounts")) {
            onNodeWithContentDescription(switch).performClick()
            for (label in everyLegendLabel) assertTrue(fitsOnOneLine(label), "$label, $switch")
        }
        assertTrue(fitsOnOneLine("Stocks 67% · data 31 ", substring = true), "the header's first line")
    }

    @Test fun tappingARegionShowsItsCountriesThenTheHoldingsThatBringIt() = runDesktopComposeUiTest(822, 6400) {
        dashboard(holdings, funds)
        onNodeWithText("Europe").assertHasClickAction().performClick()

        onNode(hasText("Europe") and inSheet).assertExists()
        onNode(hasText("40,0% of your stocks") and inSheet).assertExists()
        assertEquals(listOf("Italy", "25,0%"), row("Italy", inSheet))
        assertEquals(listOf("Germany", "15,0%"), row("Germany", inSheet))
        assertEquals(listOf("Acme", "25,0%"), row("Acme", inSheet))
        assertEquals(listOf("World ETF", "15,0%"), row("World ETF", inSheet))
        val y = { text: String -> onAllNodes(hasText(text) and inSheet, useUnmergedTree = true).fetchSemanticsNodes().single().positionInRoot.y }
        assertTrue(y("Countries") < y("Italy") && y("Italy") < y("Germany") && y("Germany") < y("Held through") && y("Held through") < y("Acme") && y("Acme") < y("World ETF"))
        onNode(hasText("Tap one to open it.") and inSheet).assertDoesNotExist()
    }

    /** With amounts hidden, the breakdown, its details, a part's sheet and the large chart show shares only, and the switch can't bring amounts back. */
    @Test fun withAmountsHiddenTheBreakdownShowsPercentsOnly() = runDesktopComposeUiTest(822, 6400) {
        show { CompositionLocalProvider(LocalAmountsHidden provides true) { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) } }
        val euro = Money.symbol()
        fun amounts() = onAllNodes(anywhere, useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
            // The switch's own label is the currency symbol alone.
            .filter { euro in it && it != euro }
        onNodeWithContentDescription("Show amounts").assertIsNotEnabled()
        onNodeWithText("More details").performClick()
        waitForIdle()
        onNodeWithText("Your funds cost 0,19% a year on average, about hidden amount.").assertExists()
        assertEquals(emptyList(), amounts().filter { "hidden amount" !in it }, "the breakdown and its details")
        onNodeWithText("Europe").performClick()
        waitForIdle()
        assertTrue(onAllNodes(hasText("of your stocks", substring = true) and inSheet).fetchSemanticsNodes().isNotEmpty(), "the sheet is open")
        assertEquals(emptyList(), amounts().filter { "hidden amount" !in it }, "a part's sheet")
    }

    @Test fun theSheetFollowsTheSwitchAndCloses() = runDesktopComposeUiTest(822, 6400) {
        dashboard(holdings, funds)
        onNodeWithContentDescription("Show amounts").performClick()
        onNodeWithText("Europe").performClick()
        onNode(hasText("${amount(320_000)} of your stocks") and inSheet).assertExists()
        assertEquals(listOf("Italy", amount(200_000)), row("Italy", inSheet))
        assertEquals(listOf("Germany", amount(120_000)), row("Germany", inSheet))
        assertEquals(listOf("Acme", amount(200_000)), row("Acme", inSheet))
        assertEquals(listOf("World ETF", amount(120_000)), row("World ETF", inSheet))

        onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(centerX, 40f)) }
        onAllNodes(isDialog()).assertCountEquals(0)
        onNodeWithContentDescription("Show percents").performClick()
        onNodeWithText("Technology").performClick()
        onNode(hasText("22,5% of your stocks") and inSheet).assertExists()
        assertEquals(listOf("World ETF", "22,5%"), row("World ETF", inSheet))
        onNode(hasText("Acme") and inSheet).assertDoesNotExist()
    }

    @Test fun aNoDataRowListsTheHoldingsWithoutAndOpensOne() = runDesktopComposeUiTest(822, 6400) {
        var opened: Long? = null
        show { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}) { opened = it } }
        onNodeWithText("No data").performClick()

        onNode(hasText("Tap one to open it.") and inSheet).assertExists()
        assertEquals(listOf("Acme", "25,0%"), row("Acme", inSheet))
        onNode(hasText("Acme") and inSheet).assertHasClickAction().performClick()
        waitUntil(timeoutMillis = 10_000) { opened != null }
        assertEquals(4L, opened)
        onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test fun theMergedSectorsLineListsThemInsteadOfOpeningASheet() = runDesktopComposeUiTest(822, 6400) {
        dashboard(one, oneFund(six, eleven), oneQuote)
        onNodeWithText("4 more sectors").performClick()
        onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(listOf("Energy", "5,0%"), row("Energy"))
        onNodeWithText("Show fewer").assertExists()
    }

    @Test fun sheetsOnForest() {
        if (shots == null) return
        val mystery = Holding(5, accountId = 1, symbol = "MYST.MI", name = "Mystery ETF", quantity = 1.0, investedCents = 50_000)
        val fetchedEmpty = Fund("MYST.MI", FundProfile(type = "ETF", fetchedAt = 1))
        val sheets = listOf(Triple("Europe", "sheet-region", 1f), Triple("Europe", "sheet-region-130", 1.3f), Triple("Technology", "sheet-sector", 1f), Triple("Other", "sheet-no-data", 1f))
        for ((label, name, scale) in sheets) runDesktopComposeUiTest(822, 1828) {
            show(ColorTheme.FOREST, ThemeMode.DARK, fontScale = scale) {
                InvestmentDashboard(holdings + mystery, quotes, everyPart() + fetchedEmpty, updating = false, onUpdate = {}, onEdit = {})
            }
            onNodeWithText(label).performScrollTo().performClick()
            onNode(hasText("Held through") and inSheet).assertExists()
            png(name)
        }
    }

    @Test fun dashboardOnForest() {
        if (shots == null) return
        for (scale in listOf(1f, 1.3f)) runDesktopComposeUiTest(822, 6400) {
            val suffix = if (scale == 1f) "" else "-130"
            show(ColorTheme.FOREST, ThemeMode.DARK, fontScale = scale) {
                InvestmentDashboard(holdings, quotes, everyPart(), updating = false, lastUpdate = "Updated 3 of 4 investments.", onUpdate = {}, onEdit = {})
            }
            onNodeWithText("Last update: Updated 3 of 4 investments.").assertExists()
            png("dashboard-forest-dark$suffix")
            onNodeWithText("Show all", substring = true).performClick()
            onNodeWithText("More details").performClick()
            png("dashboard-forest-dark-details$suffix")
            onNodeWithContentDescription("Show amounts").performClick()
            png("dashboard-forest-dark-amounts$suffix")
        }
    }

    @Test fun dashboardOnMidnight() {
        if (shots == null) return
        runDesktopComposeUiTest(822, 6400) {
            show(ColorTheme.MIDNIGHT, ThemeMode.DARK) {
                InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {})
            }
            png("dashboard-midnight-dark")
        }
    }

    @Test fun atALargeFontTheLegendGoesUnderTheDonut() = runDesktopComposeUiTest(822, 6400) {
        show(fontScale = 1.5f) { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) }
        for ((label, pct, _) in chartRows) assertEquals(listOf(label, pct), row(label), label)
        val hole = onAllNodesWithText("North America").fetchSemanticsNodes().single()
        val legend = onAllNodesWithText("N. America", useUnmergedTree = true).fetchSemanticsNodes().single()
        assertTrue(legend.positionInRoot.y > hole.positionInRoot.y + hole.size.height)
        png("dashboard-violet-light-large-font")
    }

    @Test fun needsAttentionStaysBetweenTheHeaderAndTheCharts()= runDesktopComposeUiTest(822, 6400) {
        dashboard(holdings, funds)
        onNodeWithText("Add the TER of:").assertExists()
        assertTrue(top("Stocks 67%") < top("Needs attention"))
        assertTrue(top("Needs attention") < top("Regions"))
    }

    @Test fun onlyStocksSaySoWithoutALeftOutPart() = runDesktopComposeUiTest(840, 1600) {
        dashboard(holdings.filter { it.symbol == "ACME.MI" }, funds)
        onNodeWithText("All stocks").assertExists()
    }

    @Test fun aFewPerMilleOfCashLeaveNothingOut() = runDesktopComposeUiTest(840, 1600) {
        val world = funds.first().let { it.copy(extraEtf = it.extraEtf.copy(assets = mapOf(AssetClass.STOCKS to 0.9995, AssetClass.CASH to 0.0005))) }
        dashboard(holdings.take(1), listOf(world))
        onNodeWithText("All stocks · data 31 ", substring = true).assertExists()
    }

    @Test fun fundsOfDifferentDatesShowTheNewestAboveAndTheRangeUnder() = runDesktopComposeUiTest(840, 1600) {
        val europe = Holding(5, accountId = 1, symbol = "EURO.MI", name = "Europe ETF", quantity = 1.0, investedCents = 100_000)
        val later = funds.first().let { it.copy(symbol = "EURO.MI", extraEtf = it.extraEtf.copy(asOf = LocalDate(2026, 11, 26))) }
        dashboard(holdings + europe, funds + later)
        onNodeWithText("Stocks 69% · data 26 ", substring = true).assertExists()
        onNodeWithText("Fund data from 31 ", substring = true).assertExists()
        onNodeWithText(" to 26 ", substring = true).assertExists()
    }

    @Test fun withoutStocksOnlyTheAssetMixAndCostsShow() = runDesktopComposeUiTest(840, 2400) {
        dashboard(holdings.filter { it.symbol == "BOND.MI" || it.symbol == "CASH.MI" }, funds)
        onNodeWithText("No stocks").assertExists()
        onNodeWithText("None of your investments hold stocks, so there are no regions, sectors or sizes to show.").assertExists()
        onNodeWithText("Regions").assertDoesNotExist()
        assertEquals(listOf("Bonds", "75,0%"), row("Bonds"))
        onNodeWithText("Your funds cost 0,10% a year on average, about ${Money.format(100)}.").assertExists()
    }

    @Test fun needsAttentionOpensTheHolding() = runDesktopComposeUiTest(822, 6400) {
        var opened: Long? = null
        val mystery = Holding(5, accountId = 1, symbol = "MYST.MI", name = "Mystery ETF", quantity = 1.0, investedCents = 50_000)
        val fetchedEmpty = Fund("MYST.MI", FundProfile(type = "ETF", fetchedAt = 1))
        show { InvestmentDashboard(holdings + mystery, quotes, funds + fetchedEmpty, updating = false, onUpdate = {}) { opened = it } }

        onNodeWithText("Needs attention").assertExists()
        onNodeWithText("Add the ISIN of:").assertExists()
        onNodeWithText("No country data, counted under Other:").assertDoesNotExist()
        onAllNodesWithText("Mystery ETF").assertCountEquals(2)
        onAllNodesWithText("MYST.MI").assertCountEquals(2)
        onAllNodesWithText("Mystery ETF")[0].performClick()
        assertEquals(5L, opened)
        onNodeWithText("Bond ETF").performClick()
        assertEquals(2L, opened)
    }

    @Test fun aFundWithAnIsinButNoCountriesIsListedForThem() = runDesktopComposeUiTest(822, 6400) {
        val us = Holding(5, accountId = 1, symbol = "SPY", name = "US Fund", quantity = 1.0, investedCents = 50_000)
        val noCountries = Fund("SPY", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), fetchedAt = 1), typed = TypedDetails(0.09, "US78462F1030"))
        dashboard(holdings + us, funds + noCountries)
        onNodeWithText("No country data, counted under Other:").assertExists()
        onNodeWithText("US Fund").assertExists()
    }

    @Test fun beforeAnyFundDataALabelledButtonIsTheWayIn() = runDesktopComposeUiTest(840, 800) {
        var updates = 0
        show { InvestmentDashboard(holdings, quotes, emptyList(), updating = false, onUpdate = { updates++ }, onEdit = {}) }
        onNodeWithText("Tap Update fund data to fetch regions, sectors and company sizes.").assertExists()
        onNodeWithText("Regions").assertDoesNotExist()
        onNodeWithText("More details").assertDoesNotExist()
        onNodeWithContentDescription("Show amounts").assertDoesNotExist()
        onNodeWithText("Update fund data").performClick()
        assertEquals(1, updates)
        png("dashboard-first-run")
    }

    @Test fun onceFetchedTheUpdateIsAnIconOnTheHeaderLine() = runDesktopComposeUiTest(840, 1600) {
        var updates = 0
        show { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = { updates++ }, onEdit = {}) }
        onNodeWithText("Update fund data").assertDoesNotExist()
        onNodeWithContentDescription("Update fund data").performClick()
        assertEquals(1, updates)
    }

    @Test fun rowsNothingWasFetchedForStillWaitForTheFirstUpdate() = runDesktopComposeUiTest(840, 800) {
        val typedOnly = funds.map { Fund(it.symbol, typed = TypedDetails(0.2, "IE00BK5BQT80")) }
        dashboard(holdings, typedOnly)
        onNodeWithText("Tap Update fund data to fetch regions, sectors and company sizes.").assertExists()
        onNodeWithText("Regions").assertDoesNotExist()
    }

    @Test fun holdingsNothingWasFetchedForWaitApartFromTheRest() = runDesktopComposeUiTest(822, 6400) {
        val stock = Holding(5, accountId = 1, symbol = "ZETA.MI", name = "Zeta Stock", quantity = 1.0, investedCents = 50_000)
        val added = Holding(6, accountId = 1, symbol = "NEW.MI", name = "New ETF", quantity = 1.0, investedCents = 50_000)
        dashboard(holdings + stock + added, funds + Fund("NEW.MI", typed = TypedDetails(isin = "IE00BK5BQT80")))

        onNodeWithText("Stocks 69% · data 31 ", substring = true).assertExists()
        onNodeWithText("2 investments with no data count as stocks.").assertExists()
        onNodeWithText("2 investments have no fund data yet: tap the cloud icon.").assertExists()
        onNodeWithText("Zeta Stock").assertDoesNotExist()
        onNodeWithText("New ETF").assertDoesNotExist()
        assertEquals(listOf("Other", "11,1%"), row("Other"))
        png("dashboard-unfetched")
    }

    private val one = listOf(Holding(1, accountId = 1, symbol = "W.MI", name = "World ETF", quantity = 10.0, investedCents = 500_000))
    private val oneQuote = mapOf("W.MI" to Quote("W.MI", 600.0, null, "EUR", 1.0, 0))
    private fun oneFund(countries: Map<String, Double>, sectors: Map<Sector, Double> = mapOf(Sector.TECHNOLOGY to 1.0)) = listOf(
        Fund(
            "W.MI", FundProfile(type = "ETF", fetchedAt = 1),
            LookThrough(assets = mapOf(AssetClass.STOCKS to 1.0), countries = countries, sectors = sectors, terPct = 0.2, fetchedAt = 1),
            typed = TypedDetails(isin = "IE00BK5BQT80"),
        ),
    )
    private val six = mapOf("US" to 0.30, "JP" to 0.25, "GB" to 0.15, "FR" to 0.12, "CA" to 0.10, "DE" to 0.08)
    private val eleven = mapOf(
        Sector.TECHNOLOGY to 0.25, Sector.FINANCIAL_SERVICES to 0.15, Sector.HEALTHCARE to 0.12, Sector.INDUSTRIALS to 0.10,
        Sector.CONSUMER_CYCLICAL to 0.09, Sector.COMMUNICATION_SERVICES to 0.08, Sector.CONSUMER_DEFENSIVE to 0.06,
        Sector.ENERGY to 0.05, Sector.BASIC_MATERIALS to 0.04, Sector.UTILITIES to 0.03, Sector.REAL_ESTATE to 0.03,
    )

    @Test fun sectorsKeepSevenInColourAndShowAllListsTheRest() = runDesktopComposeUiTest(822, 6400) {
        dashboard(one, oneFund(six, eleven), oneQuote)
        assertEquals(listOf("Cons. defensive", "6,0%"), row("Cons. defensive"))
        assertEquals(listOf("4 more sectors", "15,0%"), row("4 more sectors"))
        listOf("Energy", "Materials", "Utilities", "Real estate").forEach { onNodeWithText(it).assertDoesNotExist() }

        onNodeWithText("Show all 11").performClick()
        assertEquals(listOf("Energy", "5,0%"), row("Energy"))
        assertEquals(listOf("Real estate", "3,0%"), row("Real estate"))
        onNodeWithText("4 more sectors").assertDoesNotExist()

        onNodeWithText("Show fewer").performClick()
        onNodeWithText("Energy").assertDoesNotExist()
        onNodeWithText("Show all 11").assertExists()
    }

    @Test fun aSixthCountryShowsByName() = runDesktopComposeUiTest(822, 6400) {
        dashboard(one, oneFund(six), oneQuote)
        onNodeWithText("More details").performClick()
        assertEquals(listOf("Germany", "8,0%"), row("Germany"))
        onNodeWithText("more countries", substring = true).assertDoesNotExist()
    }

    @Test fun moreThanSixCountriesEndWithACount() = runDesktopComposeUiTest(822, 6400) {
        dashboard(one, oneFund(six + mapOf("US" to 0.20, "CH" to 0.05, "AU" to 0.05)), oneQuote)
        onNodeWithText("More details").performClick()
        assertEquals(listOf("3 more countries", "18,0%"), row("3 more countries"))
        onNodeWithText("Germany").assertDoesNotExist()
    }

    @Test fun rowsUnderATenthOfAPercentAreLeftOut() = runDesktopComposeUiTest(822, 6400) {
        dashboard(one, oneFund(mapOf("US" to 0.9993, "BR" to 0.0004)), oneQuote)
        onNodeWithText("More details").performClick()
        onNodeWithText("Emerging").assertDoesNotExist()
        onNodeWithText("Emerging markets").assertDoesNotExist()
        onNodeWithText("Brazil").assertDoesNotExist()
        onNodeWithText("Other").assertDoesNotExist()
        onNodeWithText(OTHER_OR_NO_DATA).assertDoesNotExist()
        onNodeWithText("<", substring = true).assertDoesNotExist()
        assertEquals(listOf("United States", "99,9%"), row("United States"))
        onNodeWithText("Developed markets 99,9%").assertExists()
    }

    @Test fun whileUpdatingTheButtonWaits() = runDesktopComposeUiTest(840, 800) {
        show { InvestmentDashboard(holdings, quotes, funds, updating = true, onUpdate = {}, onEdit = {}) }
        onNodeWithContentDescription("Updating fund data").assertIsNotEnabled()
    }

    private val day = { t: Long -> if (t == 1L) "26 Nov 2026" else "day $t" }

    @Test fun refreshMessagesAreShortSentences() {
        val fetched = listOf(Fund("A", FundProfile(fetchedAt = 1)), Fund("B", FundProfile(fetchedAt = 1)))
        assertEquals("Fund data updated.", fundRefreshMessage(FundRefresh(6, 6, emptyList(), emptyList(), emptySet(), 1), fetched, 2, day))
        assertEquals(
            "Updated 5 of 6 investments. 2 funds need an ISIN: tap them under Needs attention.",
            fundRefreshMessage(FundRefresh(5, 6, listOf("A", "B"), emptyList(), emptySet(), 1), fetched, 2, day),
        )
        assertEquals(
            "No new fund data. Yahoo Finance, extraETF and onvista didn't answer. Kept Yahoo Finance's data from 26 Nov 2026. Try again later.",
            fundRefreshMessage(FundRefresh(0, 3, listOf("A"), emptyList(), FundSource.entries.toSet(), 1), fetched, 2, day),
        )
    }

    /** A ledger holding [symbols], each with what [stored] has for it, whose market answers through [http]. */
    private fun updated(http: Http, vararg symbols: String, stored: List<Fund> = emptyList(), check: (String) -> Unit) {
        val ledger = inMemoryLedger(http)
        try {
            val message = runBlocking {
                ledger.ensureSeeded()
                val main = ledger.dao.accounts().single().id
                symbols.forEach { ledger.dao.upsertHolding(Holding(accountId = main, symbol = it, name = it, quantity = 1.0, investedCents = 10_000)) }
                stored.forEach { ledger.dao.upsertFund(it) }
                val r = ledger.refreshFunds(NOW)
                fundRefreshMessage(r, ledger.dao.funds(), NOW, day)
            }
            check(message)
        } finally {
            ledger.close()
        }
    }

    /** Yahoo answers VWCE.DE and SWDA.MI; onvista finds nothing when [onvista] is up; extraETF is down. */
    private fun market(onvista: Boolean): Http = { url, _ ->
        when {
            url == SESSION_URL -> HttpResponse("", listOf("A3=d=s"))
            url == CRUMB_URL -> body("crumb")
            url.contains("/quoteSummary/VWCE.DE?") -> body(VWCE_JSON)
            url.contains("/quoteSummary/SWDA.MI?") -> body(SWDA_JSON)
            url.contains("/quoteSummary/") -> body(UNKNOWN_JSON)
            onvista && url.startsWith("https://api.onvista.de/") -> body("""{"searchValue":"x"}""")
            else -> error("offline")
        }
    }

    private val userIsin = Fund("VWCE.DE", typed = TypedDetails(isin = "IE00BK5BQT80"))

    @Test fun aFirstUpdateWithExtraEtfDownKeepsNothingFromIt() = updated(market(onvista = true), "VWCE.DE", stored = listOf(userIsin)) {
        assertEquals("Fund data updated. extraETF didn't answer. Try again later.", it)
    }

    @Test fun anUpdateWithExtraEtfDownKeepsTheDataOfTheLastOne() =
        updated(market(onvista = true), "VWCE.DE", stored = listOf(userIsin.copy(extraEtf = LookThrough(name = "Earlier", fetchedAt = 1)))) {
            assertEquals("Fund data updated. extraETF didn't answer. Kept extraETF's data from 26 Nov 2026. Try again later.", it)
        }

    @Test fun offlineSaysNothingAboutIsins() = updated({ _, _ -> error("offline") }, "VWCE.DE", "SWDA.MI") {
        assertEquals("No new fund data. Yahoo Finance didn't answer. Try again later.", it)
    }

    @Test fun onvistaDownDoesntCountTheFundsItCouldNotLookUp() = updated(market(onvista = false), "SWDA.MI") {
        assertEquals("Fund data updated. onvista didn't answer. Try again later.", it)
    }

    @Test fun aFundLeftWithoutAnIsinIsUnderNeedsAttention() = updated(market(onvista = true), "SWDA.MI") {
        assertEquals("Fund data updated. 1 fund needs an ISIN: tap it under Needs attention.", it)
    }

    @Test fun aSymbolYahooDoesntKnowIsNamed() = updated(market(onvista = true), "NOPE.MI") {
        assertEquals("No new fund data. 1 fund needs an ISIN: NOPE.MI.", it)
    }

    /** A view model over a fresh database holding [holding], when given, whose market requests go through [http]. */
    private class Edit(holding: ((Long) -> Holding)?, fund: Fund?, http: Http = { _, _ -> error("offline") }) {
        val ledger = inMemoryLedger(http)
        val id: Long? = runBlocking {
            ledger.ensureSeeded()
            val h = holding?.invoke(ledger.dao.accounts().first().id)
            h?.let { ledger.dao.upsertHolding(it) }
            fund?.let { ledger.dao.upsertFund(it) }
            h?.id
        }
        val vm = AppViewModel(ledger, Settings.at(Files.createTempDirectory("settings").resolve("s.preferences_pb").toString()))

        fun fund(symbol: String) = runBlocking { ledger.dao.fund(symbol) }
        fun holding() = runBlocking { ledger.dao.holding(id!!) }
        fun holdings() = runBlocking { ledger.dao.holdings() }
    }

    private val world = { account: Long -> Holding(1, account, "WORLD.MI", "World ETF", 3.0, 100_000) }

    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())

    private fun ComposeUiTest.openEdit(edit: Edit, waitFor: String = "Fund details", onDone: () -> Unit = {}) {
        show(scroll = false) { EditHoldingScreen(edit.vm, edit.id, onDone) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(waitFor).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.waitFor(text: String) = waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun saveStoresTheTypedIsinAndTerWithoutRewritingTheHolding() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, Fund("WORLD.MI", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), yahooTerPct = 0.25)))
        var done = false
        openEdit(edit) { done = true }
        onNodeWithText("Leave empty to use 0,25% from Yahoo.").assertExists()
        onNodeWithText("Update fund data tries to find it. Type it only if it can't.").assertExists()

        field("ISIN").performTextInput("ie00bk5bqt80")
        field("TER").performTextInput("0,22")
        png("edit-fund-details")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.isEmpty == false }

        assertTrue(done)
        val saved = edit.fund("WORLD.MI")!!
        assertEquals(TypedDetails(0.22, "IE00BK5BQT80"), saved.typed)
        assertEquals(mapOf(AssetClass.STOCKS to 1.0), saved.yahoo.assets)
        assertEquals(100_000, edit.holding()?.investedCents)
    }

    @Test fun saveRefusesAWrongIsinAndSaysWhy() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, Fund("WORLD.MI", FundProfile(type = "ETF")))
        var done = false
        openEdit(edit) { done = true }

        field("ISIN").performTextInput("IE00BK5BQT81")
        onNodeWithText("Not a valid ISIN", substring = true).assertExists()
        onNodeWithText("Save").performClick()
        onNodeWithText("The ISIN isn't valid. Correct it or clear it.").assertExists()
        assertEquals(false, done)
        assertNull(edit.fund("WORLD.MI")?.typed?.isin)
    }

    @Test fun saveRefusesATerAbove20() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, Fund("WORLD.MI", FundProfile(type = "ETF")))
        var done = false
        openEdit(edit) { done = true }

        field("TER").performTextInput("25")
        onNodeWithText("A TER is a percent between 0 and 20, such as 0,22.").assertExists()
        onNodeWithText("Save").performClick()
        onNodeWithText("Enter the TER as a percent between 0 and 20, such as 0,22, or clear it.").assertExists()
        assertEquals(false, done)
    }

    @Test fun typingSurvivesTheFundRowArriving() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, null)
        openEdit(edit)
        field("ISIN").performTextInput("IE00BK5BQT80")

        runBlocking {
            edit.ledger.dao.upsertFund(
                Fund(
                    "WORLD.MI", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0)),
                    typed = TypedDetails(terPct = 0.15), matchedIsin = "IE00B4L5Y983",
                ),
            )
        }
        waitFor("0,15")
        field("ISIN").assertTextContains("IE00BK5BQT80")

        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.isin != null }
        assertEquals(TypedDetails(0.15, "IE00BK5BQT80"), edit.fund("WORLD.MI")!!.typed)
    }

    @Test fun sharesTypedWithAThousandsPointAreThousands() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, null)
        openEdit(edit)
        field("333,33").performTextReplacement("10")
        field("3").performTextReplacement("2.150")

        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.holding()?.quantity != 3.0 }
        assertEquals(2150.0, edit.holding()!!.quantity)
        assertEquals(2_150_000, edit.holding()!!.investedCents)
    }

    private val found = Fund(
        "WORLD.MI", FundProfile(type = "ETF", fetchedAt = 1),
        LookThrough(name = "World ETF Acc", assets = mapOf(AssetClass.STOCKS to 1.0), terPct = 0.2, fetchedAt = 1),
        matchedIsin = "IE00BK5BQT80",
    )

    @Test fun anIsinFoundByAnUpdateNamesItsFundAndStaysFound() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, found)
        openEdit(edit)
        field("ISIN").assertTextContains("IE00BK5BQT80")
        onNodeWithText("Matched: World ETF Acc. Found automatically: correct or clear it if this is the wrong fund.").assertExists()
        onNodeWithText("Leave empty to use 0,20% from extraETF.").assertExists()
        png("edit-fund-matched")

        field("TER").performTextInput("0,18")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.terPct != null }
        assertEquals(TypedDetails(0.18, null), edit.fund("WORLD.MI")!!.typed)
        assertEquals("World ETF Acc", edit.fund("WORLD.MI")!!.extraEtf.name)
    }

    @Test fun clearingAnIsinFoundByAnUpdateDropsThatFund() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, found.copy(typed = TypedDetails(terPct = 0.15)))
        openEdit(edit)
        waitFor("0,15")

        field("ISIN").performTextReplacement("")
        onNodeWithText("Save to drop the fund that was found automatically. You can type the right ISIN later.").assertExists()
        png("edit-fund-cleared-match")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.matchedIsin == null }

        val saved = edit.fund("WORLD.MI")!!
        assertEquals(TypedDetails(0.15, null, rejectedIsin = "IE00BK5BQT80"), saved.typed)
        assertEquals(LookThrough(), saved.extraEtf)
    }

    @Test fun clearingOnesOwnIsinOverAMatchSaysTheMatchComesBack() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, found.copy(typed = TypedDetails(isin = "IE00B4L5Y983")))
        openEdit(edit)
        waitFor("IE00B4L5Y983")

        field("ISIN").performTextReplacement("")
        onNodeWithText("Save to go back to IE00BK5BQT80, the ISIN found automatically.").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.isin == null }
        assertEquals("IE00BK5BQT80", edit.fund("WORLD.MI")!!.isin)
    }

    @Test fun clearingTheTerSavesNone() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, found.copy(typed = TypedDetails(terPct = 0.15)))
        openEdit(edit)
        waitFor("0,15")

        field("TER").performTextReplacement("")
        onNodeWithText("Leave empty to use 0,20% from extraETF.").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.terPct == null }
        assertEquals("IE00BK5BQT80", edit.fund("WORLD.MI")!!.matchedIsin)
    }

    @Test fun movingAHoldingToAnotherAccountKeepsItsCost() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, found)
        val broker = runBlocking { edit.ledger.saveAccount(Account(name = "Broker", color = 0)) }
        openEdit(edit)
        waitFor("Broker")
        onNodeWithText("Total paid ${Money.format(100_000)}").assertExists()

        onNodeWithText("Broker").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.holding()?.accountId == broker }
        assertEquals(3.0 to 100_000L, edit.holding()!!.let { it.quantity to it.investedCents })
    }

    @Test fun correctingOnlyTheShareCountKeepsTheCost() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, found)
        openEdit(edit)

        onAllNodes(hasSetTextAction())[0].performTextReplacement("4")
        onNodeWithText("Total paid ${Money.format(100_000)}").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.holding()?.quantity == 4.0 }
        assertEquals(100_000, edit.holding()!!.investedCents)
    }

    @Test fun thePriceLeftAloneShowsTheAverageTheNewSharesMake() = runDesktopComposeUiTest(840, 2400) {
        // 3 shares for 1.000 €.
        val edit = Edit(world, found)
        openEdit(edit)
        png("edit-holding-shares-before")

        field("3").performTextReplacement("4")
        field("250").assertExists()
        onNodeWithText("Total paid ${Money.format(100_000)}").assertExists()
        png("edit-holding-shares-after")
        field("4").performTextReplacement("3")
        field("333,33").assertExists()

        field("333,33").performTextReplacement("300")
        field("3").performTextReplacement("5")
        field("300").assertExists()
        onNodeWithText("Total paid ${Money.format(150_000)}").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.holding()?.quantity == 5.0 }
        assertEquals(150_000, edit.holding()!!.investedCents)
    }

    @Test fun aFundThatTurnsOutAStockNoLongerAsksForItsIsin() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, null)
        var done = false
        openEdit(edit) { done = true }
        field("ISIN").performTextInput("IE00BK5BQT81")

        val stock = FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy", fetchedAt = 1)
        runBlocking { edit.ledger.dao.upsertFund(Fund("WORLD.MI", stock)) }
        waitFor("About this stock")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { done }
        assertTrue(edit.fund("WORLD.MI")!!.typed.isEmpty)
    }

    @Test fun aSingleStockShowsItsCountryRegionSectorAndSize() = runDesktopComposeUiTest(840, 2400) {
        val acme = { account: Long -> Holding(1, account, "ACME.MI", "Acme", 10.0, 10_000) }
        val stock = FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy", marketCap = 5e9, marketCapCurrency = "USD")
        val edit = Edit(acme, Fund("ACME.MI", stock))
        openEdit(edit, waitFor = "About this stock")
        onNodeWithText("Italy · Europe · Utilities · Mid cap").assertExists()
        onNodeWithText("Fund details").assertDoesNotExist()
    }

    /** Yahoo's search: by the ISIN it finds the fund's own listing; by the fund's name, a sibling fund too. */
    private val search: Http = { url, _ ->
        fun hits(vararg h: Pair<String, String>) =
            body("""{"quotes":[${h.joinToString(",") { (s, n) -> """{"symbol":"$s","longname":"$n","exchDisp":"XETRA","typeDisp":"ETF"}""" }}]}""")
        val own = "VWCE.DE" to "Vanguard FTSE All-World UCITS ETF USD Accumulation"
        when {
            url.contains("/finance/search") && url.endsWith("q=IE00BK5BQT80") -> hits(own)
            url.contains("/finance/search") -> hits(own, "VHYL.DE" to "Vanguard FTSE All-World High Dividend Yield UCITS ETF")
            else -> error("offline")
        }
    }

    private fun ComposeUiTest.addThroughIsinSearch(edit: Edit, pick: String) {
        show(scroll = false) { EditHoldingScreen(edit.vm, null) {} }
        onNode(hasSetTextAction()).performTextInput("IE00BK5BQT80")
        onNodeWithContentDescription("Search").performClick()
        waitFor(pick)
        onNodeWithText(pick).performClick()
        waitFor("Save")
        onAllNodes(hasSetTextAction())[0].performTextInput("2")
        onAllNodes(hasSetTextAction())[1].performTextInput("100")
    }

    @Test fun addingTheIsinsOwnListingRemembersTheIsin() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(null, null, search)
        addThroughIsinSearch(edit, "Vanguard FTSE All-World UCITS ETF USD Accumulation")
        onNodeWithText("ISIN IE00BK5BQT80").assertExists()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("VWCE.DE")?.typed?.isin != null }
        assertEquals("IE00BK5BQT80", edit.fund("VWCE.DE")!!.typed.isin)
    }

    @Test fun addingASiblingFoundByNameRemembersNoIsin() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(null, null, search)
        addThroughIsinSearch(edit, "Vanguard FTSE All-World High Dividend Yield UCITS ETF")
        onNodeWithText("ISIN IE00BK5BQT80").assertDoesNotExist()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.holdings().isNotEmpty() }
        Thread.sleep(500)
        assertNull(edit.fund("VHYL.DE"))
    }

    /** Runs [block] with [Features.investmentBreakdown] off, then turns it back on. */
    private fun breakdownOff(block: () -> Unit) {
        Features.investmentBreakdown = false
        try {
            block()
        } finally {
            Features.investmentBreakdown = true
        }
    }

    @Test fun offTheEditScreenHasNoFundDetailsAndSaveKeepsTheFundAsItWas() = runDesktopComposeUiTest(840, 2400) {
        val stored = found.copy(typed = TypedDetails(terPct = 0.15))
        val edit = Edit(world, stored)
        breakdownOff {
            openEdit(edit, waitFor = "Buy more")
            onNodeWithText("Fund details").assertDoesNotExist()
            onNode(hasText("ISIN") and hasSetTextAction()).assertDoesNotExist()

            onAllNodes(hasSetTextAction())[0].performTextReplacement("4")
            onNodeWithText("Save").performClick()
            waitUntil(timeoutMillis = 10_000) { edit.holding()?.quantity == 4.0 }
            assertEquals(stored, edit.fund("WORLD.MI"))
        }
    }

    @Test fun savingAFundCountedAsCashWithItsDetailsUnchangedSavesNoDetails() = runDesktopComposeUiTest(840, 2400) {
        val stored = found.copy(typed = TypedDetails(terPct = 0.15, cashLike = true))
        val edit = Edit(world, stored)
        val said = CopyOnWriteArrayList<String>()
        val listening = CoroutineScope(Dispatchers.Default).launch { edit.vm.messages.collect { said += it.text } }
        try {
            openEdit(edit)
            onAllNodes(hasSetTextAction())[0].performTextReplacement("4")
            onNodeWithText("Save").performClick()
            waitUntil(timeoutMillis = 10_000) { edit.holding()?.quantity == 4.0 }
            // Offline, the prices fetched after the save fail last; by then a save of the details would have spoken.
            waitUntil(timeoutMillis = 10_000) { said.any { it.startsWith("Couldn't reach") || it.startsWith("No price") } }
            assertEquals(stored, edit.fund("WORLD.MI"))
            assertTrue("Fund details saved" !in said, said.toString())
        } finally {
            listening.cancel()
        }
    }

    @Test fun offAStockShowsNothingAboutItself() = runDesktopComposeUiTest(840, 2400) {
        val acme = { account: Long -> Holding(1, account, "ACME.MI", "Acme", 10.0, 10_000) }
        val edit = Edit(acme, Fund("ACME.MI", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy")))
        breakdownOff {
            openEdit(edit, waitFor = "Buy more")
            // Long enough for the fund row to arrive, as it does within a few frames when the breakdown is on.
            Thread.sleep(500)
            waitForIdle()
            onNodeWithText("About this stock").assertDoesNotExist()
            onNodeWithText("Italy", substring = true).assertDoesNotExist()
        }
    }

    @Test fun offAddingThroughAnIsinSearchRemembersNoIsin() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(null, null, search)
        breakdownOff {
            addThroughIsinSearch(edit, "Vanguard FTSE All-World UCITS ETF USD Accumulation")
            onNodeWithText("ISIN IE00BK5BQT80").assertDoesNotExist()
            onNodeWithText("Save").performClick()
            waitUntil(timeoutMillis = 10_000) { edit.holdings().isNotEmpty() }
            Thread.sleep(500)
            assertNull(edit.fund("VWCE.DE"))
        }
    }

    @Test fun offUpdateFundDataAsksNoSourceAndOnItDoes() = runDesktopComposeUiTest(840, 800) {
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        val edit = Edit(world, null, http = { url, _ -> asked += url; error("offline") })
        breakdownOff {
            edit.vm.refreshFunds()
            assertEquals(false, edit.vm.updatingFunds.value)
            Thread.sleep(500)
            assertEquals(emptyList(), asked.toList())
        }

        edit.vm.refreshFunds()
        waitUntil(timeoutMillis = 10_000) { asked.isNotEmpty() && !edit.vm.updatingFunds.value }
        assertTrue(asked.first().startsWith("https://fc.yahoo.com"))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
