package app.tasca.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Ledger
import app.tasca.data.open
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.DailyPoint
import app.tasca.ui.INVESTMENTS_ROUTE
import app.tasca.ui.NET_WORTH_ROUTE
import app.tasca.ui.Message
import app.tasca.ui.Settings
import app.tasca.ui.TascaUi
import app.tasca.ui.TypedEntry
import app.tasca.ui.TypingChoices
import app.tasca.ui.TypingSheet
import app.tasca.ui.reminderBookings
import app.tasca.ui.theme.TascaTheme
import app.tasca.ui.typingChoices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.IO
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSThread
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIViewController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * What the Swift app calls: the Compose UI, the tasca:// links, and the hook that reloads the widgets.
 * The links are the three ways Android's QuickAdd opens the app: "open", "add" (the keypad) and "voice", plus
 * "txn/<id>", which opens a transaction as a row of Android's recent activity widget does.
 */
object IosApp {
    /** Swift sets it to reload the WidgetKit timelines; called after each new widget snapshot. */
    var reloadWidgets: (() -> Unit)? = null

    private val folder = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
    private val ledger by lazy { Ledger.open("$folder/tasca.db") }
    private val settings by lazy { Settings.at("$folder/settings.preferences_pb") }
    private val scope = MainScope()
    /** Today, set again each time the app comes back, so that a new day works the pillars line out again. */
    private val days = MutableStateFlow(today())
    private val openRoute = mutableStateOf<String?>(null)
    /** Whether `tasca://type` has the typing sheet up, as Android's typing widget opens its own. */
    private val typing = mutableStateOf(false)
    private var vm: AppViewModel? = null
    /** A link that came before the UI existed, as on a cold launch from Siri, the control or a widget. */
    private var pendingLink: String? = null

    /** The app went to the background since it last showed, and whether a link has brought it back since. */
    private var left = false
    private var linked = false

    init {
        // Apple asks for the delegate before the app finishes launching, so a tap that launched the app still arrives.
        Reminder.install(onLink = ::open)
    }

    // To verify on a Mac: the app opens full screen on Home with the data in Documents/tasca.db.
    fun mainViewController(): UIViewController {
        val model = vm ?: start()
        // The screens make room for the keyboard themselves, as on Android. iOS's default would lift the whole view on top
        // of that, top bar included, to clear a field near the keyboard.
        val controller = ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
            Box(Modifier.fillMaxSize()) {
                TascaUi(model, IosPlatform, openRoute)
                val theme by model.theme.collectAsState()
                val colors by model.colors.collectAsState()
                TascaTheme(theme, colors) {
                    Voice.Dialog()
                    if (typing.value) Typing(model)
                }
            }
        }
        IosPlatform.host = controller
        pendingLink?.let {
            pendingLink = null
            follow(it, model)
        }
        return controller
    }

    // To verify on a Mac: tasca://add opens the keypad, tasca://txn/<id> that transaction and tasca://voice listens, tasca://breakdown/sectors opens Investments › Breakdown, and tasca://networth opens Stats on its Net worth page, also on a cold launch.
    fun open(url: String) {
        if (!NSThread.isMainThread) return dispatch_async(dispatch_get_main_queue()) { open(url) }
        val model = vm
        if (model == null) pendingLink = url else follow(url, model)
    }

    private fun follow(url: String, model: AppViewModel) {
        val path = url.removePrefix("tasca://").substringBefore('?').split('/')
        // A link came to do something else: the month recap waits until the app next comes back on its own.
        if (path.first() != "open") {
            model.holdRecap()
            linked = true
        }
        // Any other link opens a screen the typing sheet would cover.
        typing.value = path.first() == "type"
        when (path.first()) {
            "add" -> openRoute.value = "txn"
            "txn" -> path.getOrNull(1)?.toLongOrNull()?.let { openRoute.value = "txn?id=$it" }
            // The breakdown widget: Investments › Breakdown with that donut large, as on Android.
            "breakdown" -> openRoute.value = listOfNotNull(INVESTMENTS_ROUTE, path.getOrNull(1)?.uppercase()).joinToString("/")
            // The net worth widget: Stats, on its Net worth page, as on Android.
            "networth" -> openRoute.value = NET_WORTH_ROUTE
            "voice" -> Voice.listen(
                onHeard = { text ->
                    scope.launch {
                        model.prepareSpoken(text)
                        openRoute.value = "txn"
                    }
                },
                onUnavailable = { why ->
                    openRoute.value = "txn"
                    model.sayOnceShown(why)
                },
            )
        }
    }

    // To verify on an iPhone: the typing widget opens the sheet with the keyboard up, also on a cold launch, and Send saves.
    /** The typing sheet over the current screen. Send saves on the default expense account and says so in a snackbar. */
    @Composable
    private fun Typing(model: AppViewModel) {
        val choices by produceState<TypingChoices?>(null) { value = typingChoices(ledger, settings.current().defaultAccounts) }
        // The keyboard's Send and the Save button can both land before the sheet leaves; save once, as Android does.
        var sent by remember { mutableStateOf(false) }
        TypingSheet(
            choices,
            onSend = { status ->
                val txn = status.txn
                if (txn != null && !sent) {
                    sent = true
                    typing.value = false
                    scope.launch {
                        val said = runCatching { ledger.dao.upsertTxn(txn) }
                            .fold({ "Saved ${status.message}" }, { "Nothing saved: ${it.message}" })
                        model.messages.tryEmit(Message(said))
                    }
                }
            },
            onDismiss = { typing.value = false },
        )
    }

    // To verify on a Mac: a payment due today is posted when the app opens or comes back to the foreground.
    // To verify on a Mac: a few seconds after the app opens, the day's net worth point is stored, once a day.
    /**
     * Builds the model once and starts what Android's TascaApp and daily job do: the widget, posting, the reminder,
     * the day's net worth point.
     */
    @OptIn(FlowPreview::class)
    private fun start(): AppViewModel {
        Money.currency = runBlocking { settings.current().currency }
        val model = AppViewModel(ledger, settings)
        vm = model
        scope.launch(Dispatchers.IO) {
            ledger.dao.ledgerChanges().debounce(500).collect { runCatching { WidgetSnapshot.write(ledger, settings) } }
        }
        scope.launch { ledger.dao.reminderBookings(settings.prefs, days).flowOn(Dispatchers.Default).collect { Reminder.schedule(it) } }
        scope.launch(Dispatchers.IO) {
            settings.prefs.map { listOf(it.widgetsHideAmounts, it.defaultAccounts, it.colors, it.netWorthRange, it.currency) }.distinctUntilChanged().drop(1).collect { runCatching { WidgetSnapshot.write(ledger, settings) } }
        }
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            left = true
            linked = false
        }
        // Back from the background with no link since: the month recap may open again. An alert going away, as for a
        // permission, makes the app active again without it having left.
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
            if (left && !linked) model.releaseRecap()
            left = false
        }
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            scope.launch {
                runCatching { ledger.postDueRecurring() }
                runCatching { WidgetSnapshot.write(ledger, settings) }
                Reminder.rebook()
            }
            days.value = today()
            takePointSoon()
        }
        takePointSoon()
        return model
    }

    /** Takes the day's net worth point a few seconds after the app opens or comes back, off the main thread. */
    private fun takePointSoon() {
        scope.launch(Dispatchers.IO) {
            delay(DailyPoint.AFTER_OPEN)
            runCatching { DailyPoint.take(ledger, settings) }
        }
    }

    // To verify on a Mac: Siri's or Shortcuts' "Type an expense" saves "3,20 caffè" with Tasca closed, and the widgets show it.
    /**
     * The "Type an expense" shortcut: reads [text] as the typing widget does and saves it, with [category] when the user
     * picked one after a [TypedEntry.Choose]. It may run with no screen, in a launch the shortcut started, so it sets
     * the currency and writes widget.json itself rather than waiting for [start].
     */
    @Throws(Throwable::class)
    suspend fun typeExpense(text: String, category: Long?): TypedEntry {
        val prefs = settings.current()
        Money.currency = prefs.currency
        val entry = app.tasca.ui.typeExpense(ledger, prefs.defaultAccounts, text, today(), category)
        if (entry is TypedEntry.Saved) runCatching { WidgetSnapshot.write(ledger, settings) }
        return entry
    }

    /** The expense categories, for the shortcut's category picker. */
    @Throws(Throwable::class)
    suspend fun expenseCategories(): List<Category> {
        ledger.ensureSeeded()
        return ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }
    }

    internal fun widgetsChanged() = reloadWidgets?.invoke()
}
