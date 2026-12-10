package app.tasca.ui

import app.tasca.data.Ledger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The price fetches tried for [day]'s net worth point: [count] of them, the last one started at [lastAt]. */
data class PointTries(val day: LocalDate, val count: Int, val lastAt: Instant)

/**
 * The day's net worth point ([Ledger.storePoint]), taken a few seconds after Tasca opens or comes back, and by
 * Android's 23:00 job. The first take of a day fetches prices as Refresh does, then stores the point with them. A
 * fetch that gets no price at all stores nothing, so a later take can try again: at most [MAX_TRIES] a day, at least
 * [GAP] apart, counted in [Prefs.pointTries] so that a restart doesn't reset them. Once the day has its point, a take
 * only checks that. Fund data is never fetched here.
 */
object DailyPoint {
    /** How long after Tasca opens or comes back the point is taken, so the screen comes first. */
    val AFTER_OPEN = 3.seconds
    const val MAX_TRIES = 3
    val GAP = 1.hours

    /** A take that starts while another one runs does nothing. */
    private val taking = Mutex()

    /**
     * Takes the point of [now]'s day in [zone], unless the day has one. With [lastChance], Android's 23:00 job, a
     * fetch that fails or isn't allowed any more still stores the point, at the prices stored before. Returns
     * whether it stored the point.
     */
    suspend fun take(
        ledger: Ledger,
        settings: Settings,
        lastChance: Boolean = false,
        now: Instant = Clock.System.now(),
        zone: TimeZone = TimeZone.currentSystemDefault(),
    ): Boolean {
        if (!taking.tryLock()) return false
        try {
            val day = now.toLocalDateTime(zone).date
            if (ledger.dao.hasPoint(day)) return false
            if (ledger.dao.heldSymbols().isNotEmpty() && !fetch(ledger, settings, day, now) && !lastChance) return false
            return ledger.storePoint(day)
        } finally {
            taking.unlock()
        }
    }

    /** Fetches every held symbol's price when a try is left, counting it first. Returns whether any price came. */
    private suspend fun fetch(ledger: Ledger, settings: Settings, day: LocalDate, now: Instant): Boolean {
        val prefs = settings.current()
        val tries = prefs.pointTries?.takeIf { it.day == day }
        if (tries != null && (tries.count >= MAX_TRIES || now - tries.lastAt < GAP)) return false
        settings.update { it.copy(pointTries = PointTries(day, (tries?.count ?: 0) + 1, now)) }
        return try {
            withContext(Dispatchers.IO) { ledger.refreshQuotes(prefs.currency) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
}
