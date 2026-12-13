package app.tasca.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.tasca.data.TxnKind
import app.tasca.data.WidgetFigure
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.Pillar
import app.tasca.domain.PillarPrefs
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.RentChoice
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import okio.Path.Companion.toPath
import kotlin.time.Instant

/** What the user chose in Settings. A value never stored reads as its default. */
data class Prefs(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val currency: String = "EUR",
    val taxRatePct: Double = 26.0,
    val reminder: Boolean = true,
    /** Whether the app already asked for notifications at launch, which it does once. */
    val askedNotifications: Boolean = false,
    val defaultAccounts: DefaultAccounts = DefaultAccounts(),
    /** What each placed balance widget shows, by widget id. */
    val widgetFigures: Map<Int, WidgetFigure> = emptyMap(),
    val colors: ColorTheme = ColorTheme.VIOLET,
    /** Whether what you have and earn is hidden: balances, the month's totals and investments. */
    val hideAmounts: Boolean = false,
    /** When the daily reminder arrives, in minutes after midnight: 23:00 unless changed. */
    val reminderMinutes: Int = DEFAULT_REMINDER_MINUTES,
    /** Whether keys, Save and choices give a light vibration. */
    val vibration: Boolean = true,
    /** Whether the month recap opens by itself on or after the 1st of each month. */
    val monthRecap: Boolean = true,
    /** The month whose recap was seen, which doesn't open by itself again. */
    val recapClosed: YearMonth? = null,
    /** The month whose recap already played its confetti. */
    val recapCelebrated: YearMonth? = null,
    /** The expense category the month recap leaves out as rent. */
    val rent: RentChoice = RentChoice.Guessed,
    /** The price fetches tried for the latest day's net worth point, which [DailyPoint] limits. */
    val pointTries: PointTries? = null,
    /** The lines the net worth chart in Stats draws; never empty. */
    val netWorthLines: Set<NetWorthLine> = NetWorthLine.DEFAULT,
    /** The range picked for the net worth chart, shown while the points reach back that far. */
    val netWorthRange: NetWorthRange = NetWorthRange.ALL,
    /** The Stats page last shown, which Stats opens on. */
    val statsPage: StatsPage = StatsPage.SPENDING,
    /** Whether Stats sorts the money into the four pillars, on a page of its own. */
    val pillars: Boolean = false,
    /** The monthly spending typed for the pillars' targets; null while it comes from the expenses. */
    val pillarSpending: Long? = null,
    /** The first three pillars' targets and margins. */
    val pillarTargets: PillarTargets = PillarTargets(),
    /** Whether the daily reminder also says when a pillar is out of its range. */
    val pillarAlerts: Boolean = false,
) {
    /** What the pillars read from these settings, for every place that works them out. */
    fun pillarPrefs(): PillarPrefs = PillarPrefs(rent, defaultAccounts.expense, pillarTargets, pillarSpending)

    /** Whether the balance widget hides every figure but the default expense account. */
    val widgetsHideAmounts: Boolean get() = WIDGETS_FOLLOW_HIDDEN_AMOUNTS && hideAmounts

    /** Whether a balance widget hides [figure]: while amounts are hidden, every figure but the account [main], the default expense account. */
    fun widgetHides(figure: WidgetFigure, main: Long?): Boolean = widgetsHideAmounts && figure != main?.let { WidgetFigure.Account(it) }
}

/** 23:00, when the daily reminder arrives unless another time is picked. */
const val DEFAULT_REMINDER_MINUTES = 23 * 60

/** [minutes] after midnight as a 24-hour time, such as "23:00". */
fun clockText(minutes: Int): String = "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"

/** The accounts picked in Settings › Default accounts; null where none was picked. Transfers use the expense one. */
data class DefaultAccounts(val expense: Long? = null, val income: Long? = null) {
    fun of(kind: TxnKind): Long? = if (kind == TxnKind.INCOME) income else expense
    fun with(kind: TxnKind, id: Long) = if (kind == TxnKind.INCOME) copy(income = id) else copy(expense = id)
}

/**
 * The settings file, shared by the screens, the daily job and the widgets.
 * Keys and types are those of the SharedPreferences file "settings" that earlier Android versions wrote.
 */
class Settings internal constructor(private val store: DataStore<Preferences>) {
    val prefs: Flow<Prefs> = store.data.map { it.toPrefs() }

    suspend fun current(): Prefs = prefs.first()

    /** Applies [change] in one atomic write and returns the values it replaced. Finishes even if the caller is cancelled. */
    suspend fun update(change: (Prefs) -> Prefs): Prefs = withContext(NonCancellable) {
        lateinit var old: Prefs
        store.edit {
            old = it.toPrefs()
            it.put(change(old))
        }
        old
    }

    companion object {
        /** The file name, also of the SharedPreferences file it replaces. */
        const val NAME = "settings"

        private val THEME = stringPreferencesKey("theme")
        private val COLORS = stringPreferencesKey("colors")
        private val CURRENCY = stringPreferencesKey("currency")
        private val TAX_RATE = floatPreferencesKey("taxRate")
        private val REMINDER = booleanPreferencesKey("reminder")
        private val REMINDER_MINUTES = intPreferencesKey("reminderMinutes")
        private val ASKED_NOTIFICATIONS = booleanPreferencesKey("askedNotifications")
        private val HIDE_AMOUNTS = booleanPreferencesKey("hideAmounts")
        private val VIBRATION = booleanPreferencesKey("vibration")
        private val MONTH_RECAP = booleanPreferencesKey("monthRecap")
        private val RECAP_CLOSED = stringPreferencesKey("recapClosed")
        private val RECAP_CELEBRATED = stringPreferencesKey("recapCelebrated")
        /** Absent while the rent category is guessed, 0 when none was picked, else the picked category's id. */
        private val RENT_CATEGORY = longPreferencesKey("rentCategory")
        private val DEFAULT_EXPENSE_ACCOUNT = longPreferencesKey("defaultExpenseAccount")
        private val DEFAULT_INCOME_ACCOUNT = longPreferencesKey("defaultIncomeAccount")
        private val POINT_TRIES_DAY = stringPreferencesKey("pointTriesDay")
        private val POINT_TRIES = intPreferencesKey("pointTries")
        private val POINT_TRIED_AT = longPreferencesKey("pointTriedAt")
        /** The names of the lines that are on, separated by commas. */
        private val NET_WORTH_LINES = stringPreferencesKey("netWorthLines")
        private val NET_WORTH_RANGE = stringPreferencesKey("netWorthRange")
        private val STATS_PAGE = stringPreferencesKey("statsPage")
        private val PILLARS = booleanPreferencesKey("pillars")
        private val PILLAR_SPENDING = longPreferencesKey("pillarSpending")
        /** Each as [Target.encode] writes it, which the backup's Settings sheet carries as it is. */
        private val PILLAR_TARGETS = mapOf(
            Pillar.LIQUIDITY to stringPreferencesKey("pillarTargetLiquidity"),
            Pillar.EMERGENCY to stringPreferencesKey("pillarTargetEmergency"),
            Pillar.PLANNED to stringPreferencesKey("pillarTargetPlanned"),
        )
        /** The three margins in percent, Liquidity's first, separated by commas. */
        private val PILLAR_MARGINS = stringPreferencesKey("pillarMargins")
        private val PILLAR_ALERTS = booleanPreferencesKey("pillarAlerts")
        /** Followed by the widget id. The name is from when a widget could only show an account. */
        private const val WIDGET_FIGURE = "widgetAccount"

        private fun Preferences.toPrefs() = Prefs().let { d ->
            Prefs(
                theme = this[THEME]?.let { t -> ThemeMode.entries.firstOrNull { it.name == t } } ?: d.theme,
                colors = this[COLORS]?.let { t -> ColorTheme.entries.firstOrNull { it.name == t } } ?: d.colors,
                currency = this[CURRENCY] ?: d.currency,
                taxRatePct = this[TAX_RATE]?.toDouble() ?: d.taxRatePct,
                reminder = this[REMINDER] ?: d.reminder,
                reminderMinutes = this[REMINDER_MINUTES]?.takeIf { it in 0 until 24 * 60 } ?: d.reminderMinutes,
                askedNotifications = this[ASKED_NOTIFICATIONS] ?: d.askedNotifications,
                hideAmounts = this[HIDE_AMOUNTS] ?: d.hideAmounts,
                vibration = this[VIBRATION] ?: d.vibration,
                monthRecap = this[MONTH_RECAP] ?: d.monthRecap,
                recapClosed = this[RECAP_CLOSED]?.let(::yearMonthOrNull),
                recapCelebrated = this[RECAP_CELEBRATED]?.let(::yearMonthOrNull),
                rent = when (val id = this[RENT_CATEGORY]) {
                    null -> RentChoice.Guessed
                    0L -> RentChoice.NoRent
                    else -> RentChoice.Picked(id)
                },
                defaultAccounts = DefaultAccounts(this[DEFAULT_EXPENSE_ACCOUNT], this[DEFAULT_INCOME_ACCOUNT]),
                pointTries = this[POINT_TRIES_DAY]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { day ->
                    PointTries(day, this[POINT_TRIES] ?: 0, Instant.fromEpochMilliseconds(this[POINT_TRIED_AT] ?: 0))
                },
                netWorthLines = this[NET_WORTH_LINES]?.split(',')
                    ?.mapNotNull { name -> NetWorthLine.entries.firstOrNull { it.name == name } }?.toSet()
                    ?.ifEmpty { null } ?: d.netWorthLines,
                netWorthRange = this[NET_WORTH_RANGE]?.let { r -> NetWorthRange.entries.firstOrNull { it.name == r } } ?: d.netWorthRange,
                statsPage = this[STATS_PAGE]?.let { p -> StatsPage.entries.firstOrNull { it.name == p } } ?: d.statsPage,
                pillars = this[PILLARS] ?: d.pillars,
                pillarSpending = this[PILLAR_SPENDING]?.takeIf { it in 1..Target.MAX_AMOUNT },
                pillarTargets = d.pillarTargets.let { t ->
                    // Each target and each margin on its own: one that a pillar can't take reads as its default.
                    fun target(p: Pillar) = this[PILLAR_TARGETS.getValue(p)]?.let(Target::decode)?.takeIf { PillarTargets.allows(p, it) } ?: t.of(p)!!
                    val margins = this[PILLAR_MARGINS]?.split(',').orEmpty()
                    PillarTargets(
                        target(Pillar.LIQUIDITY), target(Pillar.EMERGENCY), target(Pillar.PLANNED),
                        PillarTargets.TARGETED.withIndex().associate { (i, p) ->
                            p to (margins.getOrNull(i)?.trim()?.toIntOrNull()?.takeIf { it in 0..PillarTargets.MAX_MARGIN } ?: t.margin(p))
                        },
                    )
                },
                pillarAlerts = this[PILLAR_ALERTS] ?: d.pillarAlerts,
                widgetFigures = asMap().entries.mapNotNull { (key, value) ->
                    val widget = key.name.takeIf { it.startsWith(WIDGET_FIGURE) }?.removePrefix(WIDGET_FIGURE)?.toIntOrNull()
                    val figure = (value as? Long)?.let(WidgetFigure::decode)
                    if (widget != null && figure != null) widget to figure else null
                }.toMap(),
            )
        }

        private fun MutablePreferences.put(p: Prefs) {
            this[THEME] = p.theme.name
            this[COLORS] = p.colors.name
            this[CURRENCY] = p.currency
            this[TAX_RATE] = p.taxRatePct.toFloat()
            this[REMINDER] = p.reminder
            this[REMINDER_MINUTES] = p.reminderMinutes
            this[ASKED_NOTIFICATIONS] = p.askedNotifications
            this[HIDE_AMOUNTS] = p.hideAmounts
            this[VIBRATION] = p.vibration
            this[MONTH_RECAP] = p.monthRecap
            putOrRemove(RECAP_CLOSED, p.recapClosed?.toString())
            putOrRemove(RECAP_CELEBRATED, p.recapCelebrated?.toString())
            putOrRemove(
                RENT_CATEGORY,
                when (val rent = p.rent) {
                    RentChoice.Guessed -> null
                    RentChoice.NoRent -> 0L
                    is RentChoice.Picked -> rent.categoryId
                },
            )
            putOrRemove(DEFAULT_EXPENSE_ACCOUNT, p.defaultAccounts.expense)
            putOrRemove(DEFAULT_INCOME_ACCOUNT, p.defaultAccounts.income)
            putOrRemove(POINT_TRIES_DAY, p.pointTries?.day?.toString())
            putOrRemove(POINT_TRIES, p.pointTries?.count)
            putOrRemove(POINT_TRIED_AT, p.pointTries?.lastAt?.toEpochMilliseconds())
            this[NET_WORTH_LINES] = NetWorthLine.entries.filter { it in p.netWorthLines }.joinToString(",") { it.name }
            this[NET_WORTH_RANGE] = p.netWorthRange.name
            this[STATS_PAGE] = p.statsPage.name
            this[PILLARS] = p.pillars
            putOrRemove(PILLAR_SPENDING, p.pillarSpending?.takeIf { it in 1..Target.MAX_AMOUNT })
            val targets = p.pillarTargets.valid()
            PILLAR_TARGETS.forEach { (pillar, key) -> this[key] = targets.of(pillar)!!.encode() }
            this[PILLAR_MARGINS] = PillarTargets.TARGETED.joinToString(",") { targets.margin(it).toString() }
            this[PILLAR_ALERTS] = p.pillarAlerts
            asMap().keys.filter { it.name.startsWith(WIDGET_FIGURE) }.forEach { this -= it }
            p.widgetFigures.forEach { (widget, figure) -> this[longPreferencesKey("$WIDGET_FIGURE$widget")] = figure.encode() }
        }

        private fun yearMonthOrNull(text: String): YearMonth? = runCatching { YearMonth.parse(text) }.getOrNull()

        private fun <T : Any> MutablePreferences.putOrRemove(key: Preferences.Key<T>, value: T?) {
            if (value == null) remove(key) else this[key] = value
        }

        /** Settings kept in the file at [path], which must end in ".preferences_pb". One instance per file. */
        fun at(path: String) = Settings(PreferenceDataStoreFactory.createWithPath(produceFile = { path.toPath() }))
    }
}
