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
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.TypedDetails
import app.tasca.domain.AssetClass
import app.tasca.domain.Money
import app.tasca.domain.Region
import app.tasca.domain.Sector
import app.tasca.ui.screens.BreakdownView
import app.tasca.ui.screens.FundDetails
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.theme.ThemeMode
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Breakdown view and the Fund details section, rendered on the desktop JVM; PNGs land in build/screenshots. */
@OptIn(ExperimentalTestApi::class)
class InvestmentScreensTest {
    private val holdings = listOf(
        Holding(1, accountId = 1, symbol = "WORLD.MI", name = "World ETF", quantity = 10.0, investedCents = 600_000),
        Holding(2, accountId = 1, symbol = "BOND.MI", name = "Bond ETF", quantity = 5.0, investedCents = 400_000),
    )
    private val funds = listOf(
        Fund(
            "WORLD.MI",
            FundProfile(
                type = "ETF", assets = mapOf(AssetClass.STOCKS to 1.0),
                sectors = mapOf(Sector.TECHNOLOGY to 0.5, Sector.FINANCIAL_SERVICES to 0.5), yahooTerPct = 0.2,
            ),
            TypedDetails(regions = mapOf(Region.NORTH_AMERICA to 70.0, Region.EUROPE to 30.0)),
        ),
        Fund("BOND.MI", FundProfile(type = "ETF", assets = mapOf(AssetClass.BONDS to 1.0))),
    )

    private fun ComposeUiTest.show(theme: ColorTheme = ColorTheme.VIOLET, mode: ThemeMode = ThemeMode.LIGHT, content: @Composable () -> Unit) =
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                TascaTheme(mode, theme) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        content()
                    }
                }
            }
        }

    private fun ComposeUiTest.png(name: String) {
        val dir = File("build/screenshots").apply { mkdirs() }
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    @Test fun breakdownShowsEachSplitAndWhatIsMissing() = runDesktopComposeUiTest(840, 2600) {
        var opened: Long? = null
        show { BreakdownView(holdings, emptyMap(), funds) { opened = it } }

        onNodeWithText("Stocks").assertExists()
        onNodeWithText("60,0%").assertExists()
        onAllNodesWithText(Money.format(600_000)).assertCountEquals(1)
        onNodeWithText("Bonds").assertExists()
        onNodeWithText("North America").assertExists()
        onNodeWithText("42,0%").assertExists()
        onNodeWithText("Not set").assertExists()
        onNodeWithText("Share of the stock part").assertExists()
        onAllNodesWithText("50,0%").assertCountEquals(2)
        onNodeWithText("Average TER", substring = true).assertExists()
        onNodeWithText("about ${Money.format(1_200)} a year", substring = true).assertExists()
        onNodeWithText("Add the region split of:").assertExists()
        onNodeWithText("Add the TER of:").assertExists()
        png("breakdown-violet-light")

        onAllNodesWithText("Bond ETF")[0].performClick()
        assertEquals(2L, opened)
    }

    @Test fun breakdownLooksRightOnADarkTheme() = runDesktopComposeUiTest(840, 2600) {
        show(ColorTheme.MIDNIGHT, ThemeMode.DARK) { BreakdownView(holdings, emptyMap(), funds) {} }
        onNodeWithText("Asset mix").assertExists()
        png("breakdown-midnight-dark")
    }

    @Test fun breakdownBeforeFundDataIsFetched() = runDesktopComposeUiTest(840, 800) {
        show { BreakdownView(holdings, emptyMap(), emptyList()) {} }
        onNodeWithText("Fund data is fetched from Yahoo Finance with the prices.").assertExists()
        onNodeWithText("Asset mix").assertDoesNotExist()
    }

    @Test fun fundDetailsSaveOnlyASplitThatAddsUpTo100() = runDesktopComposeUiTest(840, 2000) {
        var saved: TypedDetails? = null
        show { FundDetails(Fund("WORLD.MI", FundProfile(type = "ETF", yahooTerPct = 0.2))) { saved = it } }

        onNodeWithText("From Yahoo: ", substring = true).assertExists()
        onNode(hasText("North America") and hasSetTextAction()).performTextInput("59,5")
        onNode(hasText("Europe") and hasSetTextAction()).performTextInput("30")
        onNodeWithText("Total 89,5%, needs to be 100%").assertExists()
        onNodeWithText("Save fund details").assertIsNotEnabled()
        png("fund-details-invalid")

        onNode(hasText("Japan") and hasSetTextAction()).performTextInput("10,5")
        onNodeWithText("Total 100%").assertExists()
        onNodeWithText("Save fund details").assertIsEnabled().performClick()
        assertEquals(TypedDetails(null, mapOf(Region.NORTH_AMERICA to 59.5, Region.EUROPE to 30.0, Region.JAPAN to 10.5)), saved)
        png("fund-details-valid")
    }

    @Test fun aSingleStockShowsItsCountryRegionAndSector() = runDesktopComposeUiTest(840, 600) {
        show { FundDetails(Fund("ACME.MI", FundProfile(type = "EQUITY", sectors = mapOf(Sector.UTILITIES to 1.0), country = "Italy"))) {} }
        onNodeWithText("Italy · Europe · Utilities").assertExists()
        onNodeWithText("Save fund details").assertDoesNotExist()
    }
}
