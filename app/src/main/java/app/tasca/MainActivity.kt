package app.tasca

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import app.tasca.data.Ledger
import app.tasca.domain.CategoryGuesser
import app.tasca.data.get
import app.tasca.domain.Money
import app.tasca.ui.AppViewModel
import app.tasca.ui.DailyPoint
import app.tasca.ui.INVESTMENTS_ROUTE
import app.tasca.ui.Message
import app.tasca.ui.NET_WORTH_ROUTE
import app.tasca.ui.Prefs
import app.tasca.ui.Settings
import app.tasca.ui.TascaUi
import app.tasca.ui.VoiceFailure
import app.tasca.ui.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class TascaApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        useStoredCurrency(this)
        // Off unless asked for with `adb shell setprop log.tag.TascaGuess DEBUG`, so it costs nothing otherwise.
        if (android.util.Log.isLoggable("TascaGuess", android.util.Log.DEBUG)) {
            CategoryGuesser.timing = { what, nanos -> android.util.Log.d("TascaGuess", "$what ${nanos / 1_000} µs") }
        }
        WorkManager.getInstance(this).cancelUniqueWork("recurring")
        Daily.schedule(this)
        scope.launch {
            // At launch a reminder already booked is kept; turning it on or off, or a new time, books it again or removes it.
            Settings.get(this@TascaApp).prefs.map { it.reminder to it.reminderMinutes }.distinctUntilChanged().withIndex().collect { (change, _) ->
                runCatching { Reminder.schedule(this@TascaApp, if (change == 0) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE) }
            }
        }
        scope.launch {
            Ledger.get(this@TascaApp).dao.ledgerChanges().debounce(500).collect {
                runCatching { LeftWidget.refresh(this@TascaApp) }
                runCatching { RecentWidget.refresh(this@TascaApp) }
                runCatching { BreakdownWidget.refresh(this@TascaApp) }
                runCatching { NetWorthWidget.refresh(this@TascaApp) }
            }
        }
        scope.launch { repaintWidgetsOnChanges(this@TascaApp, Settings.get(this@TascaApp).prefs) }
    }

    /**
     * Posts the regular payments due and takes the day's net worth point a few seconds later, each time Tasca comes to
     * the front, on the app's own scope, so that turning the phone can't stop it halfway.
     */
    fun cameToFront() {
        scope.launch {
            runCatching { DailyPoint.afterOpen(Ledger.get(this@TascaApp), Settings.get(this@TascaApp)) }
        }
    }

    /** A new wallpaper changes the Wallpaper theme's colours, and before Android 12 widgets can't follow dark mode alone. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scope.launch { repaintWidgets(this@TascaApp) }
    }
}

/**
 * Repaints the widgets each time [prefs] change a setting they show: the theme, the colours, Hide amounts, the default
 * accounts, the net worth range or the currency. A new currency's amounts follow [Money.currency], which is set before
 * the setting is stored.
 */
internal suspend fun repaintWidgetsOnChanges(context: Context, prefs: Flow<Prefs>) {
    prefs.map { listOf(it.theme, it.colors, it.widgetsHideAmounts, it.defaultAccounts, it.netWorthRange, it.currency) }
        .distinctUntilChanged().drop(1).collect { repaintWidgets(context) }
}

private suspend fun repaintWidgets(context: Context) {
    runCatching { LeftWidget.refresh(context) }
    runCatching { RecentWidget.refresh(context) }
    runCatching { QuickAddWidget.refresh(context) }
    runCatching { TypingWidget.refresh(context) }
    runCatching { BreakdownWidget.refresh(context) }
    runCatching { NetWorthWidget.refresh(context) }
}

/** Money is shown in the stored currency from the start: the widgets and the daily job run without the screens. */
internal fun useStoredCurrency(context: Context) {
    Money.currency = runBlocking { Settings.get(context).current().currency }
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels {
        viewModelFactory { initializer { AppViewModel(Ledger.get(application), Settings.get(application)) } }
    }
    /** A screen a widget or the reminder asked for, such as the keypad; the UI opens it and clears the request. */
    private val openRoute = mutableStateOf<String?>(null)
    /** While the speech recognizer is up: it hides Tasca, but the user hasn't left. */
    private var listening = false
    /** Tasca went to the background since it last showed, and whether a widget or a link has brought it back since. */
    private var left = false
    private var linked = false
    private val listen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        listening = false
        // An error code of the recognizer's own, such as no network or no microphone, as against Back or Cancel.
        if (result.resultCode != RESULT_OK && result.resultCode != RESULT_CANCELED) {
            openRoute.value = "txn"
            vm.sayOnceShown(Message(VoiceFailure.UNAVAILABLE.message))
            return@registerForActivityResult
        }
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
        lifecycleScope.launch {
            vm.prepareSpoken(heard)
            openRoute.value = "txn"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { TascaUi(vm, AndroidPlatform, openRoute) }
    }

    override fun onResume() {
        super.onResume()
        // The app tests run the activity in a plain Application, which neither posts nor takes a point here.
        (application as? TascaApp)?.cameToFront()
        // Back from the background with nothing asked for: the month recap may open again.
        if (left && !linked) vm.releaseRecap()
        left = false
    }

    override fun onStop() {
        super.onStop()
        if (!listening && !isChangingConfigurations) {
            left = true
            linked = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // Anything but a plain open came to do something else: the month recap waits until the app next comes back on its own.
        val plain = intent.getLongExtra(EXTRA_TXN, -1) <= 0 && !intent.getBooleanExtra(EXTRA_INVESTMENTS, false) &&
            !intent.getBooleanExtra(EXTRA_NET_WORTH, false) && QuickAdd.of(intent).let { it == null || it == QuickAdd.OPEN }
        if (!plain) {
            vm.holdRecap()
            linked = true
        }
        intent.getLongExtra(EXTRA_TXN, -1).takeIf { it > 0 }?.let { openRoute.value = "txn?id=$it"; return }
        if (intent.getBooleanExtra(EXTRA_INVESTMENTS, false)) {
            openRoute.value = listOfNotNull(INVESTMENTS_ROUTE, intent.getStringExtra(EXTRA_CHART)).joinToString("/")
            return
        }
        if (intent.getBooleanExtra(EXTRA_NET_WORTH, false)) {
            openRoute.value = NET_WORTH_ROUTE
            return
        }
        val mode = QuickAdd.of(intent) ?: return
        NotificationManagerCompat.from(this).cancel(Reminder.ID)
        when (mode) {
            QuickAdd.OPEN -> Unit
            QuickAdd.KEYPAD -> openRoute.value = "txn"
            QuickAdd.VOICE -> try {
                listening = true
                listen.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, "Es. \"15 euro pranzo\""),
                )
            } catch (_: ActivityNotFoundException) {
                listening = false
                openRoute.value = "txn"
                vm.sayOnceShown(Message(VoiceFailure.UNAVAILABLE.message))
            }
        }
    }

    companion object {
        /** Id of a transaction to open, sent by the recent activity widget. */
        const val EXTRA_TXN = "txn"
        /** Sent by the breakdown widgets: open Investments › Breakdown. */
        const val EXTRA_INVESTMENTS = "investments"

        /** With [EXTRA_INVESTMENTS], the name of the BreakdownChart to open large. */
        const val EXTRA_CHART = "chart"

        /** Sent by the net worth widget: open Stats on its Net worth page. */
        const val EXTRA_NET_WORTH = "netWorth"
    }
}
