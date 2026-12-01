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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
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

    private fun ComposeUiTest.dashboard(holdings: List<Holding>, funds: List<Fund>, quotes: Map<String, Quote> = this@InvestmentScreensTest.quotes) =
        show { InvestmentDashboard(holdings, quotes, funds, updating = false, onUpdate = {}, onEdit = {}) }

    @Test fun dashboardSplitsOnlyTheStockPart() = runDesktopComposeUiTest(840, 6400) {
        dashboard(holdings, funds)

        onNodeWithText(
            "Based on your stocks: ${Money.format(800_000)} of ${Money.format(1_200_000)}. Bonds, money market and commodities are left out.",
        ).assertExists()
        onNodeWithText("Fund data as of 31 ", substring = true).assertExists()
        onNodeWithText("have no fund data yet", substring = true).assertDoesNotExist()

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
        onNodeWithText("Your funds cost 0,19% a year on average, about ${Money.format(1_300)}.").assertExists()
        onNodeWithText("Not counting 1 fund with no TER.").assertExists()
        onNodeWithText("Add the TER of:").assertExists()
        onNodeWithText("Add the ISIN of:").assertDoesNotExist()
        onNodeWithText("No country data, counted under Other:").assertDoesNotExist()
        png("dashboard-violet-light")
    }

    @Test fun dashboardOnMidnight() {
        if (shots == null) return
        runDesktopComposeUiTest(840, 6400) {
            show(ColorTheme.MIDNIGHT, ThemeMode.DARK) {
                InvestmentDashboard(holdings, quotes, funds, updating = false, lastUpdate = "Updated 3 of 4 investments.", onUpdate = {}, onEdit = {})
            }
            onNodeWithText("Last update: Updated 3 of 4 investments.").assertExists()
            png("dashboard-midnight-dark")
        }
    }

    @Test fun onlyStocksSaySoWithoutALeftOutPart() = runDesktopComposeUiTest(840, 1600) {
        dashboard(holdings.filter { it.symbol == "ACME.MI" }, funds)
        onNodeWithText("Based on your stocks: ${Money.format(200_000)}.").assertExists()
    }

    @Test fun aFewPerMilleOfCashLeaveNothingOut() = runDesktopComposeUiTest(840, 1600) {
        val world = funds.first().let { it.copy(extraEtf = it.extraEtf.copy(assets = mapOf(AssetClass.STOCKS to 0.9995, AssetClass.CASH to 0.0005))) }
        dashboard(holdings.take(1), listOf(world))
        onNodeWithText("Based on your stocks: ${Money.format(599_700)}.").assertExists()
    }

    @Test fun withoutStocksOnlyTheAssetMixAndCostsShow() = runDesktopComposeUiTest(840, 2400) {
        dashboard(holdings.filter { it.symbol == "BOND.MI" || it.symbol == "CASH.MI" }, funds)
        onNodeWithText("None of your investments hold stocks, so there are no regions, sectors or sizes to show.").assertExists()
        onNodeWithText("Regions").assertDoesNotExist()
        assertEquals(line("Bonds", "75,0%", 300_000), row("Bonds"))
        onNodeWithText("Your funds cost 0,10% a year on average, about ${Money.format(100)}.").assertExists()
    }

    @Test fun needsAttentionOpensTheHolding() = runDesktopComposeUiTest(840, 6400) {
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

    @Test fun aFundWithAnIsinButNoCountriesIsListedForThem() = runDesktopComposeUiTest(840, 6400) {
        val us = Holding(5, accountId = 1, symbol = "SPY", name = "US Fund", quantity = 1.0, investedCents = 50_000)
        val noCountries = Fund("SPY", FundProfile(type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0), fetchedAt = 1), typed = TypedDetails(0.09, "US78462F1030"))
        dashboard(holdings + us, funds + noCountries)
        onNodeWithText("No country data, counted under Other:").assertExists()
        onNodeWithText("US Fund").assertExists()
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

    @Test fun rowsNothingWasFetchedForStillWaitForTheFirstUpdate() = runDesktopComposeUiTest(840, 800) {
        val typedOnly = funds.map { Fund(it.symbol, typed = TypedDetails(0.2, "IE00BK5BQT80")) }
        dashboard(holdings, typedOnly)
        onNodeWithText("Tap Update fund data to fetch regions, sectors and company sizes.").assertExists()
        onNodeWithText("Regions").assertDoesNotExist()
    }

    @Test fun holdingsNothingWasFetchedForWaitApartFromTheRest() = runDesktopComposeUiTest(840, 6400) {
        val stock = Holding(5, accountId = 1, symbol = "ZETA.MI", name = "Zeta Stock", quantity = 1.0, investedCents = 50_000)
        val added = Holding(6, accountId = 1, symbol = "NEW.MI", name = "New ETF", quantity = 1.0, investedCents = 50_000)
        dashboard(holdings + stock + added, funds + Fund("NEW.MI", typed = TypedDetails(isin = "IE00BK5BQT80")))

        onNodeWithText(
            "Based on your stocks: ${Money.format(900_000)} of ${Money.format(1_300_000)}, including 2 investments with no data, " +
                "counted as stocks. Bonds, money market and commodities are left out.",
        ).assertExists()
        onNodeWithText("2 investments have no fund data yet. Tap Update fund data.").assertExists()
        onNodeWithText("Zeta Stock").assertDoesNotExist()
        onNodeWithText("New ETF").assertDoesNotExist()
        assertEquals(line("Other or no data", "11,1%", 100_000), row("Other or no data"))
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
    private val nine = mapOf(
        "US" to 0.30, "JP" to 0.15, "GB" to 0.12, "FR" to 0.10, "CA" to 0.09, "DE" to 0.08, "CH" to 0.07, "AU" to 0.05, "NL" to 0.04,
    )

    @Test fun aNinthCountryAndASixthSectorShowByName() = runDesktopComposeUiTest(840, 6400) {
        val six = mapOf(
            Sector.TECHNOLOGY to 0.3, Sector.FINANCIAL_SERVICES to 0.2, Sector.HEALTHCARE to 0.15, Sector.INDUSTRIALS to 0.15,
            Sector.ENERGY to 0.1, Sector.UTILITIES to 0.1,
        )
        dashboard(one, oneFund(nine, six), oneQuote)
        assertEquals(line("Netherlands", "4,0%", 24_000), row("Netherlands"))
        onNodeWithText("more countries", substring = true).assertDoesNotExist()
        assertEquals(line("Utilities", "10,0%", 60_000), row("Utilities"))
        onNodeWithText("Other sectors").assertDoesNotExist()
    }

    @Test fun moreThanNineCountriesEndWithACount() = runDesktopComposeUiTest(840, 6400) {
        dashboard(one, oneFund(nine + mapOf("US" to 0.28, "SE" to 0.02)), oneQuote)
        assertEquals(line("2 more countries", "6,0%", 36_000), row("2 more countries"))
        onNodeWithText("Netherlands").assertDoesNotExist()
    }

    @Test fun aTinyPartShowsAsLessThanATenth() = runDesktopComposeUiTest(840, 6400) {
        dashboard(one, oneFund(mapOf("US" to 0.9996, "BR" to 0.0004)), oneQuote)
        assertEquals(line("Emerging markets", "<0,1%", 240), row("Emerging markets"))
        onNodeWithText("Developed markets 100,0%").assertExists()
    }

    @Test fun whileUpdatingTheButtonWaits() = runDesktopComposeUiTest(840, 800) {
        show { InvestmentDashboard(holdings, quotes, funds, updating = true, onUpdate = {}, onEdit = {}) }
        onNodeWithText("Updating fund data").assertIsNotEnabled()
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

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
