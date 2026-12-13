package app.tasca

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.tasca.data.TxnKind
import app.tasca.data.WidgetFigure
import app.tasca.domain.NetWorthLine
import app.tasca.domain.NetWorthRange
import app.tasca.domain.Pillar
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.RentChoice
import app.tasca.ui.DefaultAccounts
import app.tasca.ui.Prefs
import app.tasca.ui.Settings
import app.tasca.ui.StatsPage
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsTest {
    private fun fresh() = Settings.at(Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString())

    @Test fun emptyFileReadsAsTheOldDefaults() = runTest {
        assertEquals(Prefs(ThemeMode.SYSTEM, "EUR", 26.0, reminder = true, askedNotifications = false), fresh().current())
    }

    @Test fun updateKeepsTheChangeAndReturnsWhatItReplaced() = runTest {
        val settings = fresh()
        val before = settings.update { it.copy(theme = ThemeMode.DARK, currency = "CHF", askedNotifications = true) }
        assertEquals(Prefs(), before)
        assertEquals(Prefs(ThemeMode.DARK, "CHF", askedNotifications = true), settings.current())
        assertEquals(true, settings.update { it.copy(askedNotifications = true) }.askedNotifications)
    }

    @Test fun taxRateIsStoredAsAFloatLikeBefore() = runTest {
        val settings = fresh()
        settings.update { it.copy(taxRatePct = 26.3) }
        assertEquals(26.3f.toDouble(), settings.current().taxRatePct)
    }

    @Test fun widgetFiguresAndDefaultAccountsRoundTripAndRemovedWidgetsAreForgotten() = runTest {
        val settings = fresh()
        val figures = mapOf(3 to WidgetFigure.Account(7), 4 to WidgetFigure.Total, 5 to WidgetFigure.NetWorth)
        settings.update { it.copy(defaultAccounts = DefaultAccounts(expense = 2), widgetFigures = figures) }
        settings.update { it.copy(defaultAccounts = it.defaultAccounts.with(TxnKind.INCOME, 5), widgetFigures = it.widgetFigures - 3) }
        val now = settings.current()
        assertEquals(DefaultAccounts(expense = 2, income = 5), now.defaultAccounts)
        assertEquals(mapOf(4 to WidgetFigure.Total, 5 to WidgetFigure.NetWorth), now.widgetFigures)
        assertEquals(2L, now.defaultAccounts.of(TxnKind.TRANSFER))
    }

    @Test fun vibrationStartsOnAndStaysOffOnceTurnedOff() = runTest {
        val file = Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString()
        val settings = Settings.at(file)
        assertEquals(true, settings.current().vibration)
        settings.update { it.copy(vibration = false, hideAmounts = true) }
        assertEquals(false, settings.current().vibration)
        // Another setting written later leaves it off.
        settings.update { it.copy(currency = "CHF") }
        assertEquals(Prefs(currency = "CHF", hideAmounts = true, vibration = false), settings.current())
    }

    @Test fun theMonthRecapSettingsRoundTrip() = runTest {
        val settings = fresh()
        settings.update {
            it.copy(monthRecap = false, recapClosed = YearMonth(2026, 11), recapCelebrated = YearMonth(2026, 10), rent = RentChoice.Picked(7))
        }
        assertEquals(
            Prefs(monthRecap = false, recapClosed = YearMonth(2026, 11), recapCelebrated = YearMonth(2026, 10), rent = RentChoice.Picked(7)),
            settings.current(),
        )
        settings.update { it.copy(recapClosed = null, rent = RentChoice.NoRent) }
        assertNull(settings.current().recapClosed)
        assertEquals(RentChoice.NoRent, settings.current().rent)
        settings.update { it.copy(rent = RentChoice.Guessed) }
        assertEquals(RentChoice.Guessed, settings.current().rent)
    }

    @Test fun theRentIsStoredAsACategoryIdAndABrokenMonthReadsAsNone() = runTest {
        val store = PreferenceDataStoreFactory.createWithPath(
            produceFile = { Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString().toPath() },
        )
        val settings = Settings(store)
        assertEquals(RentChoice.Guessed, settings.current().rent)
        store.edit { it[longPreferencesKey("rentCategory")] = 0 }
        assertEquals(RentChoice.NoRent, settings.current().rent)
        store.edit { it[longPreferencesKey("rentCategory")] = 7 }
        assertEquals(RentChoice.Picked(7), settings.current().rent)
        store.edit { it[stringPreferencesKey("recapClosed")] = "November" }
        assertNull(settings.current().recapClosed)
    }

    @Test fun theNetWorthChartsLinesAndRangeRoundTripAndBrokenOnesReadAsTheDefaults() = runTest {
        val store = PreferenceDataStoreFactory.createWithPath(
            produceFile = { Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString().toPath() },
        )
        val settings = Settings(store)
        assertEquals(setOf(NetWorthLine.NET_WORTH) to NetWorthRange.ALL, settings.current().let { it.netWorthLines to it.netWorthRange })
        settings.update { it.copy(netWorthLines = setOf(NetWorthLine.CASH, NetWorthLine.GAIN), netWorthRange = NetWorthRange.FIVE_YEARS) }
        assertEquals(setOf(NetWorthLine.CASH, NetWorthLine.GAIN) to NetWorthRange.FIVE_YEARS, settings.current().let { it.netWorthLines to it.netWorthRange })

        store.edit { it[stringPreferencesKey("netWorthLines")] = "CASH,BOGUS,"; it[stringPreferencesKey("netWorthRange")] = "TWO_YEARS" }
        assertEquals(setOf(NetWorthLine.CASH) to NetWorthRange.ALL, settings.current().let { it.netWorthLines to it.netWorthRange })
        store.edit { it[stringPreferencesKey("netWorthLines")] = ",," }
        assertEquals(setOf(NetWorthLine.NET_WORTH), settings.current().netWorthLines, "never no line")
    }

    @Test fun theStatsPageRoundTripsAndAnUnknownOneReadsAsSpending() = runTest {
        val store = PreferenceDataStoreFactory.createWithPath(
            produceFile = { Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString().toPath() },
        )
        val settings = Settings(store)
        assertEquals(StatsPage.SPENDING, settings.current().statsPage)
        settings.update { it.copy(statsPage = StatsPage.NET_WORTH) }
        assertEquals(StatsPage.NET_WORTH, settings.current().statsPage)
        settings.update { it.copy(statsPage = StatsPage.PILLARS) }
        assertEquals(StatsPage.PILLARS, settings.current().statsPage)
        // A page this version doesn't have, as a later one might leave.
        store.edit { it[stringPreferencesKey("statsPage")] = "GOALS" }
        assertEquals(StatsPage.SPENDING, settings.current().statsPage)
    }

    @Test fun thePillarTargetsSpendingAndAlertsRoundTripAndBrokenOnesReadAsTheDefaults() = runTest {
        val store = PreferenceDataStoreFactory.createWithPath(
            produceFile = { Files.createTempDirectory("settings").resolve("settings.preferences_pb").toString().toPath() },
        )
        val settings = Settings(store)
        assertEquals(PillarTargets(), settings.current().pillarTargets)
        assertEquals(mapOf(Pillar.LIQUIDITY to 10, Pillar.EMERGENCY to 10, Pillar.PLANNED to 10), settings.current().pillarTargets.margins)
        assertNull(settings.current().pillarSpending)
        assertFalse(settings.current().pillarAlerts)

        val targets = PillarTargets(
            Target.Amount(4_000_00), Target.Months(9), Target.Amount(12_000_00), mapOf(Pillar.LIQUIDITY to 5, Pillar.EMERGENCY to 0, Pillar.PLANNED to 50),
        )
        settings.update { it.copy(pillarTargets = targets, pillarSpending = 1_950_00, pillarAlerts = true) }
        with(settings.current()) {
            assertEquals(targets, pillarTargets)
            assertEquals(1_950_00, pillarSpending)
            assertTrue(pillarAlerts)
        }

        // Values a pillar can't take read as its default, each on its own; the valid ones stay.
        store.edit {
            it[stringPreferencesKey("pillarTargetLiquidity")] = "goals"
            it[stringPreferencesKey("pillarTargetEmergency")] = "2m"
            it[stringPreferencesKey("pillarTargetPlanned")] = "1200000"
            it[stringPreferencesKey("pillarMargins")] = "5,99,a lot"
            it[longPreferencesKey("pillarSpending")] = 0
        }
        assertEquals(
            PillarTargets(planned = Target.Amount(12_000_00), margins = mapOf(Pillar.LIQUIDITY to 5, Pillar.EMERGENCY to 10, Pillar.PLANNED to 10)),
            settings.current().pillarTargets,
        )
        assertNull(settings.current().pillarSpending)

        // What can't be kept isn't written either.
        settings.update { it.copy(pillarTargets = PillarTargets(liquidity = Target.Goals, margins = mapOf(Pillar.LIQUIDITY to -5)), pillarSpending = -1) }
        assertEquals(PillarTargets(margins = mapOf(Pillar.LIQUIDITY to 0, Pillar.EMERGENCY to 10, Pillar.PLANNED to 10)), settings.current().pillarTargets)
        assertNull(settings.current().pillarSpending)
    }

    @Test fun thePillarsStartOffAndKeepTheChoice() = runTest {
        val settings = fresh()
        assertFalse(settings.current().pillars)
        settings.update { it.copy(pillars = true) }
        assertTrue(settings.current().pillars)
        settings.update { it.copy(pillars = false) }
        assertFalse(settings.current().pillars)
    }

    @Test fun colorThemeStartsAsVioletAndKeepsTheChoice() = runTest {
        val settings = fresh()
        assertEquals(ColorTheme.VIOLET, settings.current().colors)
        settings.update { it.copy(colors = ColorTheme.MIDNIGHT) }
        assertEquals(ColorTheme.MIDNIGHT, settings.current().colors)
    }
}
