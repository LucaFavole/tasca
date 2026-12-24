package app.tasca

import androidx.compose.ui.graphics.toArgb
import app.tasca.data.Account
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.NetWorth
import app.tasca.data.NetWorthPoint
import app.tasca.data.Quote
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Money
import app.tasca.domain.NetWorthRange
import app.tasca.domain.Sector
import app.tasca.domain.today
import app.tasca.ui.DefaultAccounts
import app.tasca.ui.amountText
import app.tasca.ui.screens.relativeDay
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.look
import app.tasca.ui.widgetSnapshot
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** widget.json is the contract with the Swift widgets in iosApp/TascaWidgets. */
class WidgetSnapshotTest {
    private val ledger = inMemoryLedger()
    private val updated = Instant.parse("2026-10-14T21:00:00Z")

    private val day = LocalDate(2026, 10, 14)

    @AfterTest fun close() {
        Features.investmentBreakdown = true
        Features.netWorthChart = true
        ledger.close()
    }

    private suspend fun snapshot(
        defaults: DefaultAccounts = DefaultAccounts(),
        hidden: Boolean = false,
        colors: ColorTheme = ColorTheme.VIOLET,
        range: NetWorthRange = NetWorthRange.ALL,
    ) = Json.parseToJsonElement(widgetSnapshot(ledger, defaults, hidden, colors, range, day, updated)).jsonObject

    private fun JsonObject.chart() = this["netWorthChart"]!!.jsonObject
    private fun JsonObject.numbers(key: String) = this[key]!!.jsonArray.map { it.jsonPrimitive.double }
    private fun JsonObject.long(key: String) = this[key]!!.jsonPrimitive.long

    private fun JsonObject.donut(chart: String) = this["breakdown"]!!.jsonObject[chart]!!.jsonObject
    private fun JsonObject.parts() = this["parts"]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.text(key: String) = this[key]!!.jsonPrimitive.content

    /** Made-up holdings, those of Android's BreakdownWidgetTest: a stock ETF worth 6.000,00 with fund data, and a bond ETF that stays out. */
    private suspend fun seedPortfolio() {
        val main = ledger.saveAccount(Account(name = "Main", color = 0))
        ledger.dao.upsertHolding(Holding(1, main, "TASCA-WORLD.TEST", "World ETF", 10.0, 600_000))
        ledger.dao.upsertHolding(Holding(2, main, "TASCA-BOND.TEST", "Bond ETF", 5.0, 400_000))
        ledger.dao.upsertFund(
            Fund(
                "TASCA-WORLD.TEST",
                extraEtf = LookThrough(
                    assets = mapOf(AssetClass.STOCKS to 1.0),
                    countries = mapOf("US" to 0.7, "JP" to 0.1, "GB" to 0.1),
                    sectors = mapOf(
                        Sector.TECHNOLOGY to 0.30, Sector.FINANCIAL_SERVICES to 0.20, Sector.HEALTHCARE to 0.15, Sector.INDUSTRIALS to 0.10,
                        Sector.CONSUMER_CYCLICAL to 0.10, Sector.COMMUNICATION_SERVICES to 0.08, Sector.ENERGY to 0.07,
                    ),
                    sizes = mapOf(CapSize.LARGE to 0.85, CapSize.MID to 0.15),
                    fetchedAt = 1,
                ),
            ),
        )
        ledger.dao.upsertFund(Fund("TASCA-BOND.TEST", extraEtf = LookThrough(assets = mapOf(AssetClass.BONDS to 1.0), fetchedAt = 1)))
    }

    private fun amount(cents: Long) = buildJsonObject {
        put("amount", Money.format(cents))
        put("amountCents", cents)
    }

    private fun account(id: Long, name: String, cents: Long) = JsonObject(mapOf("id" to JsonPrimitive(id), "name" to JsonPrimitive(name)) + amount(cents))

    @Test fun listsTheAccountsATotalWithDeletedOnesTheNetWorthAndTheDefault() = runTest {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 10_000))
        val card = ledger.saveAccount(Account(name = "Carta", color = 0, initialCents = -1_250))
        ledger.saveAccount(Account(name = "Old", color = 0, initialCents = 2_500, deleted = true))
        ledger.dao.upsertHolding(Holding(accountId = main, symbol = "VWRA.L", name = "All-World", quantity = 10.0, investedCents = 150_000))
        ledger.dao.upsertQuotes(listOf(Quote("VWRA.L", 193.5, 192.5, "USD", 0.9, 0)))

        val json = snapshot(DefaultAccounts(expense = card))

        assertEquals(listOf("defaultId", "accounts", "total", "netWorth", "recent", "days", "breakdown", "netWorthChart", "hidden", "updated"), json.keys.toList())
        assertEquals(JsonPrimitive(false), json["hidden"])
        assertEquals(JsonPrimitive(card), json["defaultId"])
        assertEquals(buildJsonArray { add(account(main, "Main", 10_000)); add(account(card, "Carta", -1_250)) }, json["accounts"])
        assertEquals(amount(11_250), json["total"])
        assertEquals(amount(11_250 + 24_150), json["netWorth"])
        assertEquals(JsonPrimitive("2026-10-14T21:00:00Z"), json["updated"])
    }

    @Test fun listsTheSixLatestTransactionsWithTheRowTexts() = runTest {
        val main = ledger.saveAccount(Account(name = "Main", color = 0))
        val food = ledger.dao.upsertCategory(Category(name = "Cibo", kind = CategoryKind.EXPENSE, color = 0, icon = "cart"))
        val ids = (1..7).map { n ->
            ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = n * 100L, date = day, accountId = main, categoryId = food, note = "n$n"))
        }

        val json = snapshot(DefaultAccounts())
        val recent = json["recent"]!!.jsonArray

        assertEquals(ids.reversed().take(6), recent.map { it.jsonObject["id"]!!.jsonPrimitive.long })
        assertEquals(buildJsonArray { for (d in listOf("2026-10-14", "2026-10-15", "2026-10-16", "2026-10-17")) add(d) }, json["days"])
        // The row of the day written, then as the widget reads it on each day after, without the app.
        val dated = "Main · " + relativeDay(day, on = day.plus(2, DateTimeUnit.DAY))
        assertEquals(
            buildJsonObject {
                put("id", ids.last())
                put("name", "n7")
                put("detail", "Main · Today")
                put("details", buildJsonArray { for (d in listOf("Main · Today", "Main · Yesterday", dated, dated)) add(d) })
                put("amount", "−" + Money.format(700))
                put("kind", "EXPENSE")
            },
            recent.first(),
        )
        assertTrue(dated.contains("14"), dated)
    }

    @Test fun withAmountsHiddenOnlyTheDefaultAccountAndTransactionsStillShow() = runTest {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 10_000))
        val card = ledger.saveAccount(Account(name = "Carta", color = 0, initialCents = -1_250))
        val food = ledger.dao.upsertCategory(Category(name = "Cibo", kind = CategoryKind.EXPENSE, color = 0, icon = "cart"))
        ledger.dao.upsertTxn(Txn(kind = TxnKind.EXPENSE, amountCents = 700, date = today(), accountId = main, categoryId = food))
        val masked = amountText(0, hidden = true)

        val json = snapshot(DefaultAccounts(), hidden = true)

        assertEquals(JsonPrimitive(true), json["hidden"])
        for (figure in listOf(json["total"]!!, json["netWorth"]!!)) {
            assertEquals(JsonPrimitive(masked), figure.jsonObject["amount"])
            assertEquals(8_050, figure.jsonObject["amountCents"]!!.jsonPrimitive.long)
        }
        val hiddenCard = buildJsonObject { put("id", card); put("name", "Carta"); put("amount", masked); put("amountCents", -1_250) }
        assertEquals(buildJsonArray { add(account(main, "Main", 9_300)); add(hiddenCard) }, json["accounts"])
        // The default account is the one picked in Settings: with the card picked, Main is hidden and the card shows.
        val picked = snapshot(DefaultAccounts(expense = card), hidden = true)
        val hiddenMain = buildJsonObject { put("id", main); put("name", "Main"); put("amount", masked); put("amountCents", 9_300) }
        assertEquals(buildJsonArray { add(hiddenMain); add(account(card, "Carta", -1_250)) }, picked["accounts"])
        assertEquals(JsonPrimitive("−" + Money.format(700)), json["recent"]!!.jsonArray.single().jsonObject["amount"])
    }

    @Test fun eachBreakdownDonutHasThePartsPercentsAndAnglesOfAndroidsWidgets() = runTest {
        seedPortfolio()

        val json = snapshot()

        assertEquals(listOf("regions", "sectors", "sizes"), json["breakdown"]!!.jsonObject.keys.toList())
        val regions = json.donut("regions")
        assertEquals(listOf("title", "message", "parts"), regions.keys.toList())
        assertEquals("Regions", regions.text("title"))
        assertEquals(JsonNull, regions["message"])
        assertEquals(listOf("label", "shortLabel", "percent", "start", "sweep", "color"), regions.parts().first().keys.toList())
        assertEquals(
            listOf("North America|N. America|70,0%", "Europe|Europe|10,0%", "Japan|Japan|10,0%", "Other or no data|Other|10,0%"),
            regions.parts().map { it.text("label") + "|" + it.text("shortLabel") + "|" + it.text("percent") },
        )
        assertEquals(
            listOf("Technology 30,0%", "Financial services 20,0%", "Healthcare 15,0%", "Consumer cyclical 10,0%", "Industrials 10,0%", "Other sectors 15,0%"),
            json.donut("sectors").parts().map { it.text("label") + " " + it.text("percent") },
        )
        assertEquals("Company size", json.donut("sizes").text("title"))
        assertEquals(listOf("Large cap 85,0%", "Mid cap 15,0%"), json.donut("sizes").parts().map { it.text("label") + " " + it.text("percent") })

        // The arcs start at the top and go round once, each 2 degrees short of the next, as Android draws them.
        for (chart in listOf("regions", "sectors", "sizes")) {
            val parts = json.donut(chart).parts()
            assertEquals(-89.0, parts.first()["start"]!!.jsonPrimitive.double, chart)
            val round = parts.sumOf { it["sweep"]!!.jsonPrimitive.double + 2 }
            assertTrue(round in 359.5..360.5, "$chart goes round $round degrees")
            parts.zipWithNext { a, b ->
                val next = a["start"]!!.jsonPrimitive.double + a["sweep"]!!.jsonPrimitive.double + 2
                assertTrue(b["start"]!!.jsonPrimitive.double in next - 0.2..next + 0.2, "$chart: ${b.text("label")} starts at $next")
            }
        }
        // Nothing in the donuts is an amount.
        assertTrue("cents" !in json["breakdown"].toString() && "€" !in json["breakdown"].toString())
    }

    @Test fun theDonutsUseTheDarkChartColoursAndTheGreysOfTheColourTheme() = runTest {
        seedPortfolio()

        val violet = snapshot(colors = ColorTheme.VIOLET)
        val forest = snapshot(colors = ColorTheme.FOREST)

        // The chart colours are the same in every theme; the dark ones, since the iOS widgets are always dark.
        for (json in listOf(violet, forest)) {
            assertEquals(listOf("#338CED", "#E76624", "#00A888"), json.donut("regions").parts().take(3).map { it.text("color") })
        }
        // The greys of Other sectors and of Other or no data are the theme's own.
        fun JsonObject.greys() = listOf(donut("sectors").parts().last(), donut("regions").parts().last()).map { it.text("color") }
        assertTrue(violet.greys().all { Regex("#[0-9A-F]{6}").matches(it) }, violet.greys().toString())
        assertNotEquals(violet.greys(), forest.greys())
        // A theme the iPhone cannot draw from the wallpaper reads as Violet.
        assertEquals(violet["breakdown"], snapshot(colors = ColorTheme.WALLPAPER)["breakdown"])
    }

    @Test fun aDonutWithNothingToDrawSaysWhyAndHidingAmountsChangesNoDonut() = runTest {
        val empty = snapshot()
        for (chart in listOf("regions", "sectors", "sizes")) {
            assertEquals("No investments yet", empty.donut(chart).text("message"))
            assertEquals(emptyList(), empty.donut(chart).parts())
        }

        val main = ledger.saveAccount(Account(name = "Main", color = 0))
        ledger.dao.upsertHolding(Holding(accountId = main, symbol = "VWRA.L", name = "All-World", quantity = 10.0, investedCents = 150_000))
        assertEquals("Open Tasca and tap Update fund data", snapshot().donut("sectors").text("message"))

        ledger.dao.clearHoldings()
        seedPortfolio()
        assertEquals(snapshot()["breakdown"], snapshot(hidden = true)["breakdown"])
    }

    @Test fun withTheBreakdownFeatureOffEveryDonutSaysNotAvailable() = runTest {
        seedPortfolio()
        Features.investmentBreakdown = false

        val json = snapshot()

        for (chart in listOf("regions", "sectors", "sizes")) {
            assertEquals("Not available", json.donut(chart).text("message"))
            assertEquals(emptyList(), json.donut(chart).parts())
        }
    }

    @Test fun theNetWorthLineFollowsTheRangeOnARoundScaleInTheThemesAccent() = runTest {
        ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 4_590_070))
        // Made-up points over two years, every seventh day missing, rising from 32.000 to 45.900,70 €.
        ledger.dao.insertPoints(
            (0 until 730).filter { it % 7 != 3 }.map { i ->
                NetWorthPoint(day.minus(729 - i, DateTimeUnit.DAY), NetWorth(3_200_000L + i * 1_904L, 0, 0))
            },
        )

        val year = snapshot(range = NetWorthRange.YEAR).chart()

        assertEquals(listOf("range", "message", "x", "values", "low", "high", "lowLabel", "highLabel", "description", "color"), year.keys.toList())
        assertEquals("1Y", year.text("range"))
        assertEquals(JsonNull, year["message"])
        val x = year.numbers("x")
        assertEquals(x.size, year["values"]!!.jsonArray.size)
        assertTrue(x.size <= 90 && x.first() == 0.0 && x.last() == 1.0, "$x")
        assertEquals(3_200_000L + 729 * 1_904L, year["values"]!!.jsonArray.last().jsonPrimitive.long, "today's point, at the right")
        assertEquals(listOf(Money.format(year.long("low"), compact = true), Money.format(year.long("high"), compact = true)), listOf(year.text("lowLabel"), year.text("highLabel")))
        val accent = ColorTheme.VIOLET.look(dark = true, wallpaper = null).accent.toArgb() and 0xFFFFFF
        assertEquals("#" + accent.toString(16).padStart(6, '0').uppercase(), year.text("color"))
        assertTrue(year.text("description").startsWith("Net worth chart from"), year.text("description"))

        // Ten years back, the two years of points start four fifths of the way across.
        val ten = snapshot(range = NetWorthRange.TEN_YEARS).chart()
        assertEquals("10Y", ten.text("range"))
        assertEquals(0.8, ten.numbers("x").first(), 0.001)
    }

    @Test fun withAmountsHiddenTheNetWorthLineStaysWithNoAmountOnIt() = runTest {
        ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 4_590_070))
        ledger.dao.insertPoints((0 until 60).map { i -> NetWorthPoint(day.minus(59 - i, DateTimeUnit.DAY), NetWorth(4_000_000L + i * 10_000L, 0, 0)) })

        val shown = snapshot().chart()
        val hidden = snapshot(hidden = true)

        assertEquals(amountText(4_590_070, hidden = true), hidden["netWorth"]!!.jsonObject.text("amount"))
        val chart = hidden.chart()
        for (key in listOf("x", "values", "low", "high", "color")) assertEquals(shown[key], chart[key], key)
        assertEquals(JsonNull, chart["lowLabel"])
        assertEquals(JsonNull, chart["highLabel"])
        assertFalse("€" in chart.text("description"), chart.text("description"))
    }

    @Test fun withNoPointOrTheChartOffTheNetWorthWidgetSaysWhyInsteadOfALine() = runTest {
        ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 1_000))
        val none = snapshot().chart()
        assertEquals("No days recorded yet", none.text("message"))
        assertEquals(emptyList(), none["x"]!!.jsonArray.toList())
        assertEquals(JsonNull, none["low"])

        ledger.dao.insertPoints(listOf(NetWorthPoint(day, NetWorth(1_000, 0, 0))))
        Features.netWorthChart = false
        val off = snapshot()
        assertEquals("Not available", off.chart().text("message"))
        assertEquals(emptyList(), off.chart()["values"]!!.jsonArray.toList())
        assertEquals(amount(1_000), off["netWorth"], "the figure still shows, as the balance widget's Net worth does")
    }

    @Test fun withoutAccountsThereIsNoDefault() = runTest {
        val json = snapshot(DefaultAccounts())
        assertEquals(JsonNull, json["defaultId"])
        assertEquals(amount(0), json["total"])
    }
}
