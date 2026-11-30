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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
import app.tasca.ui.AppViewModel
import app.tasca.ui.Settings
import app.tasca.ui.fundRefreshMessage
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.InvestmentDashboard
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The investments dashboard and the holding edit screen, rendered on the desktop JVM. PNGs are written only when the
 * build is run with -Pscreenshots=<folder>.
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
            FundProfile(type = "ETF", yahooTerPct = 0.25),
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
            ),
            matchedIsin = "IE00BK5BQT80",
        ),
        Fund("BOND.MI", FundProfile(type = "ETF"), LookThrough(assets = mapOf(AssetClass.BONDS to 1.0))),
        Fund("CASH.MI", FundProfile(type = "ETF"), LookThrough(assets = mapOf(AssetClass.CASH to 1.0), terPct = 0.1)),
        Fund("ACME.MI", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy")),
    )

    private fun ComposeUiTest.show(
        theme: ColorTheme = ColorTheme.VIOLET,
        mode: ThemeMode = ThemeMode.LIGHT,
        scroll: Boolean = true,
        content: @Composable () -> Unit,
    ) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f)) {
            TascaTheme(mode, theme) {
                val base = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                Column(if (scroll) base.verticalScroll(rememberScrollState()).padding(16.dp) else base) { content() }
            }
        }
    }

    private val shots = System.getProperty("tasca.screenshots")?.let { File(it).apply { mkdirs() } }

    private fun ComposeUiTest.png(name: String) {
        val dir = shots ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    /** The texts on the line of the last node showing [label], left to right. */
    private fun ComposeUiTest.row(label: String): List<String> {
        val anchor = onAllNodesWithText(label).fetchSemanticsNodes().last()
        val top = anchor.positionInRoot.y
        val bottom = top + anchor.size.height
        return onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .filter { (it.positionInRoot.y + it.size.height / 2) in top..bottom }
            .sortedBy { it.positionInRoot.x }
            .map { n -> n.config[SemanticsProperties.Text].joinToString { it.text } }
    }

    private fun line(label: String, pct: String, cents: Long) = listOf(label, pct, Money.format(cents))

    @Test fun dashboardSplitsOnlyTheStockPart() = runDesktopComposeUiTest(840, 6400) {
        show { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) }

        onNodeWithText(
            "Based on your stocks: ${Money.format(800_000)} of ${Money.format(1_200_000)}. Bonds, money market and commodities are left out.",
        ).assertExists()
        onNodeWithText("Fund data as of 31 ", substring = true).assertExists()

        assertEquals(line("North America", "45,0%", 360_000), row("North America"))
        assertEquals(line("Europe", "40,0%", 320_000), row("Europe"))
        assertEquals(line("Japan", "8,3%", 66_000), row("Japan"))
        assertEquals(line("Emerging markets", "6,8%", 54_000), row("Emerging markets"))

        assertEquals(line("Utilities", "25,0%", 200_000), row("Utilities"))
        assertEquals(line("Technology", "22,5%", 180_000), row("Technology"))
        assertEquals(line("Industrials", "9,0%", 72_000), row("Industrials"))
        assertEquals(line("Other sectors", "17,3%", 138_000), row("Other sectors"))
        assertEquals(line("Basic materials", "3,8%", 30_000), row("Basic materials"))

        assertEquals(line("Large cap", "63,8%", 510_000), row("Large cap"))
        assertEquals(line("Small cap", "3,8%", 30_000), row("Small cap"))
        assertEquals(line("No data", "25,0%", 200_000), row("No data"))

        assertEquals(line("United States", "45,0%", 360_000), row("United States"))
        assertEquals(line("Italy", "25,0%", 200_000), row("Italy"))
        onNodeWithText("Developed markets 93,3% · Emerging markets 6,8%").assertExists()
        assertEquals(line("CNY", "6,8%", 54_000), row("CNY"))
        assertEquals(line("Fruit Computers", "3,8%", 30_000), row("Fruit Computers"))

        assertEquals(line("Stocks", "66,7%", 800_000), row("Stocks"))
        assertEquals(line("Bonds", "25,0%", 300_000), row("Bonds"))
        assertEquals(line("Cash and money market", "8,3%", 100_000), row("Cash and money market"))
        onNodeWithText("Average TER 0,19% · about ${Money.format(1_300)} a year").assertExists()
        onNodeWithText("Add the TER of:").assertExists()
        onNodeWithText("Add the ISIN of:").assertDoesNotExist()
        png("dashboard-violet-light")
    }

    @Test fun dashboardOnMidnight() {
        if (shots == null) return
        runDesktopComposeUiTest(840, 6400) {
            show(ColorTheme.MIDNIGHT, ThemeMode.DARK) { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) }
            onNodeWithText("Regions").assertExists()
            png("dashboard-midnight-dark")
        }
    }

    @Test fun onlyStocksSaySoWithoutALeftOutPart() = runDesktopComposeUiTest(840, 1600) {
        show { InvestmentDashboard(holdings.filter { it.symbol == "ACME.MI" }, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) }
        onNodeWithText("Based on your stocks: ${Money.format(200_000)}.").assertExists()
    }

    @Test fun needsAttentionOpensTheHolding() = runDesktopComposeUiTest(840, 6400) {
        var opened: Long? = null
        val mystery = Holding(5, accountId = 1, symbol = "MYST.MI", name = "Mystery ETF", quantity = 1.0, investedCents = 50_000)
        show { InvestmentDashboard(holdings + mystery, quotes, funds, updating = false, onUpdate = {}) { opened = it } }

        onNodeWithText("Needs attention").assertExists()
        onNodeWithText("Add the ISIN of:").assertExists()
        onAllNodesWithText("Mystery ETF").assertCountEquals(2)
        onAllNodesWithText("Mystery ETF")[0].performClick()
        assertEquals(5L, opened)
        onNodeWithText("Bond ETF").performClick()
        assertEquals(2L, opened)
    }

    @Test fun beforeAnyFundDataTheButtonIsTheWayIn() = runDesktopComposeUiTest(840, 800) {
        var updates = 0
        show { InvestmentDashboard(holdings, quotes, emptyList(), updating = false, onUpdate = { updates++ }, onEdit = {}) }
        onNodeWithText("Tap Update fund data to fetch regions, sectors and company sizes.").assertExists()
        onNodeWithText("Regions").assertDoesNotExist()
        onNodeWithText("Asset mix").assertDoesNotExist()
        onNodeWithText("Update fund data").performClick()
        assertEquals(1, updates)
    }

    @Test fun whileUpdatingTheButtonWaits() = runDesktopComposeUiTest(840, 800) {
        show { InvestmentDashboard(holdings, quotes, funds, updating = true, onUpdate = {}, onEdit = {}) }
        onNodeWithText("Updating fund data").assertIsNotEnabled()
    }

    @Test fun refreshMessagesAreShortSentences() {
        val day = { _: Long -> "26 Nov 2026" }
        assertEquals("Fund data updated.", fundRefreshMessage(FundRefresh(6, 6, emptyList(), emptyList(), emptySet(), 1), day))
        assertEquals(
            "Fund data updated for 5 of 6. 2 funds need an ISIN: tap them under Needs attention.",
            fundRefreshMessage(FundRefresh(5, 6, listOf("A", "B"), emptyList(), emptySet(), 1), day),
        )
        assertEquals(
            "No new fund data. extraETF didn't answer. Kept the data from 26 Nov 2026. extraETF has no data for the ISIN of C.MI.",
            fundRefreshMessage(FundRefresh(0, 3, emptyList(), listOf("C.MI"), setOf(FundSource.EXTRA_ETF), 1), day),
        )
        assertEquals("1 fund needs an ISIN: tap it under Needs attention.", fundRefreshMessage(FundRefresh(1, 1, listOf("A"), emptyList(), emptySet(), 1), day).substringAfter(". "))
    }

    /** A view model over a fresh database holding [holding], whose market requests all fail. */
    private class Edit(holding: (Long) -> Holding, fund: Fund?) {
        val ledger = inMemoryLedger { _, _ -> error("offline") }
        val id: Long = runBlocking {
            ledger.ensureSeeded()
            val h = holding(ledger.dao.accounts().first().id)
            ledger.dao.upsertHolding(h)
            fund?.let { ledger.dao.upsertFund(it) }
            h.id
        }
        val vm = AppViewModel(ledger, Settings.at(Files.createTempDirectory("settings").resolve("s.preferences_pb").toString()))

        fun fund(symbol: String) = runBlocking { ledger.dao.fund(symbol) }
        fun holding() = runBlocking { ledger.dao.holding(id) }
    }

    private val world = { account: Long -> Holding(1, account, "WORLD.MI", "World ETF", 3.0, 100_000) }

    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())

    private fun ComposeUiTest.openEdit(edit: Edit, onDone: () -> Unit = {}) {
        show(scroll = false) { EditHoldingScreen(edit.vm, edit.id, onDone) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Fund details").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun saveStoresTheTypedIsinAndTerWithoutRewritingTheHolding() = runDesktopComposeUiTest(840, 2400) {
        val edit = Edit(world, Fund("WORLD.MI", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), yahooTerPct = 0.25)))
        var done = false
        openEdit(edit) { done = true }
        onNodeWithText("Leave empty to use 0,25% from Yahoo.").assertExists()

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
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("0,15").fetchSemanticsNodes().isNotEmpty() }
        field("ISIN").assertTextContains("IE00BK5BQT80")

        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.isin != null }
        assertEquals(TypedDetails(0.15, "IE00BK5BQT80"), edit.fund("WORLD.MI")!!.typed)
    }

    @Test fun anIsinFoundByAnUpdateNamesItsFundAndStaysFound() = runDesktopComposeUiTest(840, 2400) {
        val found = Fund("WORLD.MI", FundProfile(type = "ETF"), LookThrough(name = "World ETF Acc", terPct = 0.2), matchedIsin = "IE00BK5BQT80")
        val edit = Edit(world, found)
        openEdit(edit)
        field("ISIN").assertTextContains("IE00BK5BQT80")
        onNodeWithText("Matched: World ETF Acc. Found automatically, change it if this is the wrong fund.").assertExists()
        onNodeWithText("Leave empty to use 0,20% from extraETF.").assertExists()
        png("edit-fund-matched")

        field("TER").performTextInput("0,18")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { edit.fund("WORLD.MI")?.typed?.terPct != null }
        assertEquals(TypedDetails(0.18, null), edit.fund("WORLD.MI")!!.typed)
        assertEquals("World ETF Acc", edit.fund("WORLD.MI")!!.extraEtf.name)
    }

    @Test fun aSingleStockShowsItsCountryRegionSectorAndSize() = runDesktopComposeUiTest(840, 2400) {
        val acme = { account: Long -> Holding(1, account, "ACME.MI", "Acme", 10.0, 10_000) }
        val stock = FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy", marketCap = 5e9, marketCapCurrency = "USD")
        val edit = Edit(acme, Fund("ACME.MI", stock))
        show(scroll = false) { EditHoldingScreen(edit.vm, edit.id) {} }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("About this stock").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Italy · Europe · Utilities · Mid cap").assertExists()
        onNodeWithText("Fund details").assertDoesNotExist()
    }
}
