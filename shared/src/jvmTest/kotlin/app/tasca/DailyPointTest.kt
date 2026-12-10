package app.tasca

import app.tasca.data.Account
import app.tasca.data.Holding
import app.tasca.data.NetWorth
import app.tasca.data.Quote
import app.tasca.ui.DailyPoint
import app.tasca.ui.PointTries
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** The daily point's price fetch, against a fake market and a fake clock in UTC. */
class DailyPointTest {
    /** Whether the fake market answers, and at what price. */
    private var online = true
    private var price = 110.0
    /** Every request the fake market received. */
    private val asked = mutableListOf<String>()
    private val ledger = inMemoryLedger { url, _ ->
        asked += url
        check(online) { "offline" }
        body(chartJson(url.substringAfter("/chart/").substringBefore("?"), price))
    }
    private val settings = tempSettings()
    private val day = LocalDate(2026, 12, 10)

    @AfterTest fun close() = ledger.close()

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = day): Instant = LocalDateTime(date, LocalTime(hour, minute)).toInstant(TimeZone.UTC)

    private suspend fun take(now: Instant, lastChance: Boolean = false) = DailyPoint.take(ledger, settings, lastChance, now, TimeZone.UTC)

    /** 1,500 € in Main, 1,000 € of it paid for ten shares of an ETF quoted in euros. */
    private suspend fun hold() {
        val main = ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 150_000))
        ledger.dao.upsertHolding(Holding(accountId = main, symbol = "WORLD.MI", name = "World ETF", quantity = 10.0, investedCents = 100_000))
    }

    @Test fun theFirstTakeOfTheDayFetchesThePricesAndLaterOnesDoNothing() = runTest {
        hold()
        assertTrue(take(at(8)))
        assertEquals(1, asked.size, "one batch: one price, and no rate for a euro price")
        assertEquals(listOf(NetWorth(50_000, 100_000, 10_000)), ledger.dao.points().map { it.figures })

        price = 120.0
        assertFalse(take(at(18)))
        assertEquals(1, asked.size, "no fetch once the day has its point")
        assertEquals(listOf(NetWorth(50_000, 100_000, 10_000)), ledger.dao.points().map { it.figures })
    }

    @Test fun aFailedFetchStoresNothingAndALaterTryStores() = runTest {
        hold()
        online = false
        assertFalse(take(at(8)))
        assertEquals(emptyList(), ledger.dao.points())

        online = true
        assertFalse(take(at(8, 59)), "too soon after the last try")
        assertEquals(1, asked.size)
        assertTrue(take(at(9)))
        assertEquals(2, asked.size)
        assertEquals(listOf(NetWorth(50_000, 100_000, 10_000)), ledger.dao.points().map { it.figures })
    }

    @Test fun aDayTriesAtMostThreeTimesAnHourApart() = runTest {
        hold()
        online = false
        for (time in listOf(at(8), at(8, 30), at(9), at(9, 59), at(10, 0), at(11), at(23, 30))) take(time)
        assertEquals(3, asked.size)
        assertEquals(PointTries(day, 3, at(10)), settings.current().pointTries, "kept in Settings, so a restart doesn't reset them")

        online = true
        assertTrue(take(at(0, 30, LocalDate(2026, 12, 11))), "a new day starts again")
        assertEquals(4, asked.size)
    }

    @Test fun theNightJobStoresWithTheLastPricesWhenTheFetchFails() = runTest {
        hold()
        ledger.dao.upsertQuotes(listOf(Quote("WORLD.MI", 105.0, null, "EUR", 1.0, 0)))
        online = false
        assertTrue(take(at(23), lastChance = true))
        assertEquals(1, asked.size, "its try counts")
        assertEquals(PointTries(day, 1, at(23)), settings.current().pointTries)
        assertEquals(listOf(NetWorth(50_000, 100_000, 5_000)), ledger.dao.points().map { it.figures })
    }

    @Test fun theNightJobStoresWithoutARequestWhenNoTryIsLeft() = runTest {
        hold()
        online = false
        for (hour in listOf(8, 9, 10)) take(at(hour))
        assertTrue(take(at(10, 30), lastChance = true))
        assertEquals(3, asked.size)
        assertEquals(listOf(NetWorth(50_000, 100_000, 0)), ledger.dao.points().map { it.figures }, "no price yet: the ETF counts at cost")
    }

    @Test fun withNothingToPriceThePointIsStoredWithoutARequest() = runTest {
        ledger.saveAccount(Account(name = "Main", color = 0, initialCents = 5_000))
        assertTrue(take(at(8)))
        assertEquals(emptyList(), asked)
        assertNull(settings.current().pointTries)
        assertEquals(listOf(NetWorth(5_000, 0, 0)), ledger.dao.points().map { it.figures })
    }

    @Test fun aTakeAfterMidnightBelongsToTheNewDay() = runTest {
        hold()
        assertTrue(take(at(23) + 2.hours))
        assertEquals(listOf(LocalDate(2026, 12, 11)), ledger.dao.points().map { it.date })
    }
}
