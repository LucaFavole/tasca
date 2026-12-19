package app.tasca

import app.tasca.data.Account
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Holding
import app.tasca.data.NetWorth
import app.tasca.data.Quote
import app.tasca.data.Recurring
import app.tasca.data.TxnKind
import app.tasca.domain.Frequency
import app.tasca.io.HttpResponse
import app.tasca.ui.DailyPoint
import app.tasca.ui.PointTries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** The daily point's price fetch, against a fake market and a fake clock in UTC. */
class DailyPointTest {
    /** Whether the fake market gives any response, and at what price. */
    @Volatile private var online = true
    private var price = 110.0
    /** When set, the fake market holds every answer until it opens. */
    @Volatile private var gate: CountDownLatch? = null
    /** Every request the fake market received. */
    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val ledger = inMemoryLedger { url, _ ->
        asked += url
        gate?.await()
        check(online) { "no network" }
        val symbol = url.substringAfter("/chart/").substringBefore("?")
        if (symbol == GONE) HttpResponse(NOT_FOUND_JSON, emptyList(), 404) else body(chartJson(symbol, price))
    }
    private val settings = tempSettings()
    private val day = LocalDate(2026, 12, 10)
    private val nextDay = LocalDate(2026, 12, 11)

    @AfterTest fun close() = ledger.close()

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = day): Instant = LocalDateTime(date, LocalTime(hour, minute)).toInstant(TimeZone.UTC)

    private suspend fun take(now: Instant, lastChance: Boolean = false, day: LocalDate? = null) =
        if (day == null) DailyPoint.take(ledger, settings, lastChance, now, TimeZone.UTC)
        else DailyPoint.take(ledger, settings, lastChance, now, TimeZone.UTC, day)

    /** 1,500 € in Main, 1,000 € of it paid for ten shares of an ETF quoted in euros. Returns Main's id. */
    private suspend fun hold(): Long {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 150_000))
        ledger.dao.upsertHolding(Holding(accountId = main, symbol = "WORLD.MI", name = "World ETF", quantity = 10.0, investedCents = 100_000))
        return main
    }

    private suspend fun figures() = ledger.dao.points().map { it.figures }

    @Test fun theFirstTakeOfTheDayFetchesThePricesAndLaterOnesDoNothing() = runTest {
        hold()
        assertTrue(take(at(8)))
        assertEquals(1, asked.size, "one batch: one price, and no rate for a euro price")
        assertEquals(listOf(NetWorth(50_000, 100_000, 10_000)), figures())

        price = 120.0
        assertFalse(take(at(18)))
        assertEquals(1, asked.size, "no fetch once the day has its point")
        assertEquals(listOf(NetWorth(50_000, 100_000, 10_000)), figures())
    }

    @Test fun withNoResponseNothingIsStoredAndALaterTryStores() = runTest {
        hold()
        online = false
        assertFalse(take(at(8)))
        assertEquals(emptyList(), ledger.dao.points())

        online = true
        assertFalse(take(at(8, 59)), "too soon after the last try")
        assertEquals(1, asked.size)
        assertTrue(take(at(9)))
        assertEquals(2, asked.size)
        assertEquals(listOf(NetWorth(50_000, 100_000, 10_000)), figures())
    }

    @Test fun aSymbolYahooDoesNotKnowKeepsItsLastPrice() = runTest {
        val main = hold()
        ledger.dao.upsertHolding(Holding(accountId = main, symbol = GONE, name = "Delisted", quantity = 1.0, investedCents = 10_000))
        ledger.dao.upsertQuotes(listOf(Quote(GONE, 90.0, null, "EUR", 1.0, 0)))
        assertTrue(take(at(8)))
        assertEquals(listOf(NetWorth(40_000, 110_000, 9_000)), figures(), "the ETF at 110, the delisted share still at 90")
    }

    @Test fun whenYahooKnowsNoneOfTheSymbolsThePointIsStoredAtCost() = runTest {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 50_000))
        ledger.dao.upsertHolding(Holding(accountId = main, symbol = GONE, name = "Delisted", quantity = 1.0, investedCents = 10_000))
        assertTrue(take(at(8)), "Yahoo answered, so this is the day's point")
        assertEquals(1, asked.size)
        assertEquals(listOf(NetWorth(40_000, 10_000, 0)), figures())
    }

    @Test fun theThirdTryOfTheDayStoresWithTheLastPrices() = runTest {
        hold()
        ledger.dao.upsertQuotes(listOf(Quote("WORLD.MI", 105.0, null, "EUR", 1.0, 0)))
        online = false
        for (time in listOf(at(8), at(8, 30), at(9), at(9, 59))) assertFalse(take(time))
        assertEquals(2, asked.size, "tries an hour apart")
        assertTrue(take(at(10)))
        assertEquals(3, asked.size)
        assertEquals(PointTries(day, 3, at(10)), settings.current().pointTries, "kept in Settings, so a restart doesn't reset them")
        assertEquals(listOf(NetWorth(50_000, 100_000, 5_000)), figures())

        online = true
        assertFalse(take(at(11)))
        assertTrue(take(at(0, 30, nextDay)), "a new day starts again")
        assertEquals(4, asked.size)
    }

    @Test fun noFourthTryIsMade() = runTest {
        hold()
        settings.update { it.copy(pointTries = PointTries(day, 3, at(8))) }
        assertFalse(take(at(12)))
        assertEquals(emptyList(), asked)
    }

    @Test fun theNightJobStoresWithTheLastPricesWhenTheFetchFails() = runTest {
        hold()
        ledger.dao.upsertQuotes(listOf(Quote("WORLD.MI", 105.0, null, "EUR", 1.0, 0)))
        online = false
        assertFalse(take(at(22, 30)))
        assertTrue(take(at(23), lastChance = true), "it tries again, less than an hour later")
        assertEquals(2, asked.size, "its try counts")
        assertEquals(PointTries(day, 2, at(23)), settings.current().pointTries)
        assertEquals(listOf(NetWorth(50_000, 100_000, 5_000)), figures())
    }

    @Test fun theNightJobStoresWithoutARequestWhenNoTryIsLeft() = runTest {
        hold()
        settings.update { it.copy(pointTries = PointTries(day, 3, at(10))) }
        assertTrue(take(at(23), lastChance = true))
        assertEquals(emptyList(), asked)
        assertEquals(listOf(NetWorth(50_000, 100_000, 0)), figures(), "no price yet: the ETF counts at cost")
    }

    @Test fun aNightJobHeldPastMidnightTakesTheDayItWasBookedFor() = runTest {
        hold()
        assertTrue(take(at(0, 40, nextDay), lastChance = true, day = day))
        assertEquals(listOf(day), ledger.dao.points().map { it.date })
        assertEquals(PointTries(nextDay, 1, at(0, 40, nextDay)), settings.current().pointTries, "the try counts on the day it was made")
    }

    @Test fun theNightJobWaitsForATakeThatIsRunning() = runTest {
        hold()
        online = false
        val open = CountDownLatch(1)
        gate = open
        val first = async(Dispatchers.Default) { take(at(22, 59)) }
        withContext(Dispatchers.Default) { while (asked.isEmpty()) Thread.sleep(5) }
        val night = async(Dispatchers.Default) { take(at(23), lastChance = true) }
        withContext(Dispatchers.Default) { Thread.sleep(200) }
        assertFalse(night.isCompleted, "it waits instead of giving up")

        open.countDown()
        assertFalse(first.await(), "no response: nothing stored")
        assertTrue(night.await(), "then the night job tries and stores with the last prices")
        assertEquals(2, asked.size)
    }

    @Test fun withNothingToPriceThePointIsStoredWithoutARequest() = runTest {
        ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 5_000))
        assertTrue(take(at(8)))
        assertEquals(emptyList(), asked)
        assertNull(settings.current().pointTries)
        assertEquals(listOf(NetWorth(5_000, 0, 0)), figures())
    }

    @Test fun comingBackPostsThePaymentDueTodayBeforeThePoint() = runTest {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 5_000))
        val rent = ledger.dao.upsertCategory(Category(name = "Rent", kind = CategoryKind.EXPENSE, color = 0, icon = "home"))
        ledger.dao.upsertRecurring(Recurring(
            name = "Rent", kind = TxnKind.EXPENSE, amountCents = 1_000, accountId = main, categoryId = rent,
            frequency = Frequency.MONTHLY, startDate = day,
        ))

        DailyPoint.afterOpen(ledger, settings, Duration.ZERO, object : Clock { override fun now() = at(8) }, TimeZone.UTC)

        assertEquals(listOf(day), ledger.dao.allTxns().map { it.date })
        assertEquals(listOf(NetWorth(4_000, 0, 0)), figures())
    }

    @Test fun aTakeAfterMidnightBelongsToTheNewDay() = runTest {
        hold()
        assertTrue(take(at(23) + 2.hours))
        assertEquals(listOf(nextDay), ledger.dao.points().map { it.date })
    }

    private companion object {
        const val GONE = "GONE.MI"
        const val NOT_FOUND_JSON = """{"chart":{"result":null,"error":{"code":"Not Found","description":"No data found, symbol may be delisted"}}}"""
    }
}
