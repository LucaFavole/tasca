package app.tasca.ui

import app.tasca.data.Ledger
import app.tasca.data.NoPrices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The price fetches tried on [day] for a net worth point: [count] of them, the last one started at [lastAt]. */
data class PointTries(val day: LocalDate, val count: Int, val lastAt: Instant)

/**
 * The day's net worth point ([Ledger.storePoint]), taken a few seconds after Tasca opens or comes back, and by
 * Android's 23:00 job. The first take of a day fetches prices as Refresh does, then stores the point with them.
 * Fund data is never fetched here.
 *
 * When no request gets any response, as with no network, nothing is stored and a later take tries again: at most
 * [MAX_TRIES] fetches a day, at least [GAP] apart, counted in [Prefs.pointTries] so that a restart doesn't reset
 * them. The last try of the day stores the point whatever happens, at the prices stored before. When Yahoo answers,
 * even with "no such symbol", the point is stored, and a holding with no fresh price counts at its last price, or at
 * cost. Once the day has its point, a take only checks that.
 */
object DailyPoint {
    /** How long after Tasca opens or comes back the point is taken, so the screen comes first. */
    val AFTER_OPEN = 3.seconds
    const val MAX_TRIES = 3
    val GAP = 1.hours

    /** One take at a time: a take that starts while another one runs does nothing, unless it is the last chance. */
    private val taking = Mutex()

    /**
     * What Tasca does when it opens or comes back: posts the regular payments due, then, [wait] later, takes the day's
     * point, so the point counts a payment due today, as Android's 23:00 job does. [clock] and [zone] say which day it
     * is, read again after the wait, which a sleeping phone can stretch.
     */
    suspend fun afterOpen(
        ledger: Ledger,
        settings: Settings,
        wait: Duration = AFTER_OPEN,
        clock: Clock = Clock.System,
        zone: TimeZone = TimeZone.currentSystemDefault(),
    ) {
        ledger.postDueRecurring(clock.now().toLocalDateTime(zone).date)
        delay(wait)
        take(ledger, settings, now = clock.now(), zone = zone)
    }

    /**
     * Takes [day]'s point, unless it has one. [now] and [zone] say which day the fetch counts against. With
     * [lastChance], Android's 23:00 job, the take waits for one that is running, may fetch less than [GAP] after
     * the last try, and stores the point at the prices stored before when the fetch fails or no try is left. Returns
     * whether it stored the point.
     */
    suspend fun take(
        ledger: Ledger,
        settings: Settings,
        lastChance: Boolean = false,
        now: Instant = Clock.System.now(),
        zone: TimeZone = TimeZone.currentSystemDefault(),
        day: LocalDate = now.toLocalDateTime(zone).date,
    ): Boolean {
        suspend fun locked(): Boolean {
            if (ledger.dao.hasPoint(day)) return false
            if (ledger.dao.heldSymbols().isNotEmpty() && !priced(ledger, settings, now, now.toLocalDateTime(zone).date, lastChance)) return false
            return ledger.storePoint(day)
        }
        if (lastChance) return taking.withLock { locked() }
        if (!taking.tryLock()) return false
        return try {
            locked()
        } finally {
            taking.unlock()
        }
    }

    /**
     * Fetches the prices when [today] has a try left, counting it first. Returns whether the point may be stored:
     * Yahoo answered, this was the day's last try, or it is the [lastChance].
     */
    private suspend fun priced(ledger: Ledger, settings: Settings, now: Instant, today: LocalDate, lastChance: Boolean): Boolean {
        val prefs = settings.current()
        val tries = prefs.pointTries?.takeIf { it.day == today }
        val count = tries?.count ?: 0
        val allowed = count < MAX_TRIES && (tries == null || lastChance || now - tries.lastAt >= GAP)
        if (!allowed) return lastChance
        settings.update { it.copy(pointTries = PointTries(today, count + 1, now)) }
        return answered(ledger, prefs.currency) || count + 1 == MAX_TRIES || lastChance
    }

    /** Refreshes the prices; false only when no request got any response. */
    private suspend fun answered(ledger: Ledger, currency: String): Boolean = try {
        withContext(Dispatchers.IO) { ledger.refreshQuotes(currency) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: NoPrices) {
        e.answered
    } catch (e: Exception) {
        false
    }
}
