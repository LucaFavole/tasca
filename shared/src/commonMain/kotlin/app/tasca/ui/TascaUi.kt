package app.tasca.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.slideInHorizontally
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.ui.components.LocalVibration
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import app.tasca.Features
import app.tasca.data.TxnKind
import app.tasca.ui.screens.RecapScreen
import app.tasca.ui.screens.AccountsScreen
import app.tasca.ui.screens.CategoriesScreen
import app.tasca.ui.screens.CategoryScreen
import app.tasca.ui.screens.EditHoldingScreen
import app.tasca.ui.screens.EditRecurringScreen
import app.tasca.ui.screens.EditTxnScreen
import app.tasca.ui.screens.GoalsScreen
import app.tasca.ui.screens.HomeScreen
import app.tasca.ui.screens.PlanScreen
import app.tasca.ui.screens.PillarsSettingsScreen
import app.tasca.ui.screens.SettingsScreen
import app.tasca.ui.screens.StatsScreen
import app.tasca.ui.screens.StocksScreen
import app.tasca.ui.theme.TascaTheme
import kotlinx.coroutines.flow.first

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Outlined.Home),
    ACCOUNTS("accounts", "Accounts", Icons.Outlined.AccountBalanceWallet),
    STATS("stats", "Stats", Icons.Outlined.BarChart),
    INVESTMENTS("investments", "Investments", Icons.AutoMirrored.Outlined.ShowChart),
}

/** The [TascaUi] route a breakdown widget opens: Investments, switched to Breakdown; with the breakdown off, just the app. */
const val INVESTMENTS_ROUTE = "investments/breakdown"

/** The full-screen recap of last month, which opens by itself on the 1st and from Settings › Month recap. */
internal const val RECAP_ROUTE = "recap"

/** The pillars' targets and choices, from the Pillars page and from Settings. */
internal const val PILLARS_ROUTE = "pillars"

/** The [TascaUi] route the net worth widget opens: Stats, on its Net worth page; with the chart off, just the app. */
const val NET_WORTH_ROUTE = "stats/networth"

/** The goals for planned expenses, which the Pillars page's Planned expenses card opens; with `?add=true`, on a new goal. */
internal const val GOALS_ROUTE = "goals"

/**
 * The whole app, the same on every phone. Setting [openRoute] opens that screen, such as "txn" for the keypad,
 * "txn?id=7" for a transaction, [INVESTMENTS_ROUTE] (followed by "/" and a [BreakdownChart]'s name to open that donut
 * large) or [NET_WORTH_ROUTE], and clears the request.
 */
@Composable
fun TascaUi(vm: AppViewModel, platform: Platform, openRoute: MutableState<String?>) {
    val theme by vm.theme.collectAsStateWithLifecycle()
    val colors by vm.colors.collectAsStateWithLifecycle()
    val amountsHidden by vm.amountsHidden.collectAsStateWithLifecycle()
    val vibration by vm.vibration.collectAsStateWithLifecycle()
    // Read again when the app comes back, as the phone's setting may have changed meanwhile. The day may have changed
    // too, on whatever screen the app comes back to: Stats and the budgets move to a new month as Home does.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumes++
        vm.newDay()
    }
    val reduceMotion = key(resumes) { systemReducesMotion() }
    TascaTheme(theme, colors) {
        CompositionLocalProvider(
            LocalAmountsHidden provides amountsHidden, LocalVibration provides vibration, LocalReduceMotion provides reduceMotion,
        ) { AppRoot(vm, platform, openRoute) }
    }
}

@Composable
private fun AppRoot(vm: AppViewModel, platform: Platform, openRoute: MutableState<String?>) {
    val nav = rememberNavController()
    // The tab a link is opening, until it shows: a link lands on its tab at once, without the slide a tap gets.
    var landingOn by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(openRoute.value) {
        val route = openRoute.value ?: return@LaunchedEffect
        // The app was opened to do something else: the month recap doesn't open beneath it.
        vm.holdRecap()
        // The NavHost sets its graph when it is first laid out, which can come after this effect starts.
        nav.currentBackStackEntryFlow.first()
        openRoute.value = null
        when {
            route == NET_WORTH_ROUTE -> if (Features.netWorthChart) {
                vm.setStatsPage(StatsPage.NET_WORTH)
                landingOn = Tab.STATS.route
                nav.goTab(Tab.STATS.route)
            }
            !route.startsWith(INVESTMENTS_ROUTE) -> nav.navigate(route)
            Features.investmentBreakdown -> {
                vm.breakdownAsked.value = true
                vm.chartAskedLarge.value = BreakdownChart.entries.firstOrNull { it.name == route.substringAfter("$INVESTMENTS_ROUTE/", "") }
                landingOn = Tab.INVESTMENTS.route
                nav.goTab(Tab.INVESTMENTS.route)
            }
        }
    }
    // A refusal leaves the reminder on: Settings then says that notifications are off, and where to turn them on.
    val notifications = platform.rememberNotificationAsk(onAnswer = {})
    LaunchedEffect(Unit) {
        if (vm.reminder.value && !notifications.allowed() && vm.firstNotificationPrompt()) notifications.ask()
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tab = Tab.entries.firstOrNull { it.route == route }
    // Last month's recap opens by itself over Home, once, when the app opens or comes back with nothing else to do:
    // never beneath a link, a widget's screen or a quick add (vm.recapHeld), and never again once closed.
    val recapDue by vm.recapDue.collectAsStateWithLifecycle()
    val recapHeld by vm.recapHeld.collectAsStateWithLifecycle()
    LaunchedEffect(recapDue, route, recapHeld) {
        val month = recapDue ?: return@LaunchedEffect
        if (route == Tab.HOME.route && openRoute.value == null && vm.recapStillDue(month)) nav.navigate(RECAP_ROUTE)
    }
    LaunchedEffect(route) {
        if (landingOn != null && route == landingOn) {
            // One frame with the tab in place, so that nothing is left to slide when the next tap comes.
            withFrameNanos { }
            landingOn = null
        }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            if (snackbar.showSnackbar(m.text, m.actionLabel, duration = m.duration) == SnackbarResult.ActionPerformed) m.action?.invoke()
        }
    }

    Scaffold(
        // On a holding's edit screen the snackbar sits above Save instead of covering it.
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (route?.startsWith("holding") == true) 72.dp else 0.dp)) },
        // The Scaffold pads the screens and lifts Home's add button by the bar's whole height, margins included.
        bottomBar = { if (tab != null) TabBar(tab, slides = landingOn == null) { nav.goTab(it.route) } },
        floatingActionButton = {
            if (tab == Tab.HOME) {
                FloatingActionButton(
                    onClick = { nav.navigate("txn") },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ) { Icon(Icons.Outlined.Add, "Add transaction") }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        // Consumed, so a screen that pads for the keyboard or the navigation bar counts from this foot instead of adding
        // the bar's height again.
        val foot = PaddingValues(bottom = if (tab == null) padding.calculateBottomPadding() else 0.dp)
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(foot).consumeWindowInsets(foot)) {
            val still = LocalReduceMotion.current || landingOn != null
            val tabSlide = with(LocalDensity.current) { TAB_SLIDE.roundToPx() }
            val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
            NavHost(
                nav, startDestination = Tab.HOME.route,
                // Navigation's own cross-fade takes 700 ms, which feels like lag on every tab and screen.
                // From one tab to another the new screen also comes a little way from the side its tab is on; while the
                // phone reduces motion, or when a link opens the tab, it is simply there.
                enterTransition = {
                    val from = initialState.tabIndex()
                    val to = targetState.tabIndex()
                    when {
                        from == null || to == null || from == to -> fadeIn(tween(SCREEN_FADE_MS))
                        still -> EnterTransition.None
                        else -> fadeIn(tween(SCREEN_FADE_MS)) +
                            slideInHorizontally(tween(SCREEN_FADE_MS)) { if ((to > from) != rightToLeft) tabSlide else -tabSlide }
                    }
                },
                exitTransition = {
                    if (still && initialState.tabIndex() != null && targetState.tabIndex() != null) ExitTransition.None
                    else fadeOut(tween(SCREEN_FADE_MS))
                },
            ) {
                composable(Tab.HOME.route) {
                    HomeScreen(
                        vm, padding,
                        onEditTxn = { nav.navigate("txn?id=$it") },
                        onAdd = { nav.navigate("txn?kind=${it.name}") },
                        onPlan = { nav.navigate("plan") },
                        onSettings = { nav.navigate("settings") },
                    )
                }
                composable(Tab.ACCOUNTS.route) {
                    AccountsScreen(
                        vm, padding,
                        onTransfer = { nav.navigate("txn?kind=TRANSFER") },
                        onTransactions = { id ->
                            vm.showTransactions(id)
                            nav.goTab(Tab.HOME.route)
                        },
                        onInvestments = { nav.goTab(Tab.INVESTMENTS.route) },
                        onSettings = { nav.navigate("settings") },
                    )
                }
                composable(Tab.INVESTMENTS.route) {
                    StocksScreen(vm, padding, onSettings = { nav.navigate("settings") }) { id -> nav.navigate(if (id == null) "holding" else "holding?id=$id") }
                }
                composable(
                    "holding?id={id}",
                    arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L }),
                ) { e -> ShowAmounts { EditHoldingScreen(vm, e.id()) { nav.popBackStack() } } }
                composable(Tab.STATS.route) {
                    StatsScreen(
                        vm, padding, onCategory = { nav.navigate("category/$it") }, onSettings = { nav.navigate("settings") },
                        onPillarsSettings = { nav.navigate(PILLARS_ROUTE) },
                        onGoals = { adding -> nav.navigate(if (adding) "$GOALS_ROUTE?add=true" else GOALS_ROUTE) },
                    )
                }
                composable("category/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                    CategoryScreen(vm, e.id()!!, { nav.popBackStack() }) { nav.navigate("txn?id=$it") }
                }
                composable("plan") {
                    PlanScreen(vm, { nav.popBackStack() }) { id -> nav.navigate(if (id == null) "recurring" else "recurring?id=$id") }
                }
                composable(
                    "txn?id={id}&kind={kind}",
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                        navArgument("kind") { type = NavType.StringType; defaultValue = TxnKind.EXPENSE.name },
                    ),
                ) { e ->
                    val kind = TxnKind.valueOf(e.arguments!!.read { getString("kind") })
                    ShowAmounts { EditTxnScreen(vm, platform, e.id(), kind) { nav.popBackStack() } }
                }
                composable(
                    "recurring?id={id}",
                    arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L }),
                ) { e ->
                    ShowAmounts { EditRecurringScreen(vm, e.id()) { nav.popBackStack() } }
                }
                composable("settings") {
                    SettingsScreen(
                        vm, platform, { nav.popBackStack() }, { nav.navigate("categories") }, onRecap = { nav.navigate(RECAP_ROUTE) },
                        onPillars = { nav.navigate(PILLARS_ROUTE) },
                    )
                }
                composable(RECAP_ROUTE) { entry ->
                    val review by vm.lastRecap.collectAsStateWithLifecycle()
                    val known by vm.lastRecapKnown.state.collectAsStateWithLifecycle()
                    val shown = review
                    // Closed by the X, Back, a swipe down or Done, maybe two at once: the month is seen, and the recap leaves once.
                    fun close(month: kotlinx.datetime.YearMonth) {
                        vm.closeRecap(month)
                        if (nav.currentBackStackEntry == entry) nav.popBackStack()
                    }
                    if (shown != null) RecapScreen(shown, celebrate = { vm.celebrate(shown.month) }, onClose = { close(shown.month) })
                    // A recap with nothing left to say, as after deleting the month's transactions, just leaves.
                    else if (known) LaunchedEffect(Unit) { if (nav.currentBackStackEntry == entry) nav.popBackStack() }
                }
                composable("categories") { CategoriesScreen(vm) { nav.popBackStack() } }
                composable(PILLARS_ROUTE) { PillarsSettingsScreen(vm) { nav.popBackStack() } }
                composable(
                    "$GOALS_ROUTE?add={add}",
                    arguments = listOf(navArgument("add") { type = NavType.BoolType; defaultValue = false }),
                ) { e -> ShowAmounts { GoalsScreen(vm, adding = e.arguments?.read { getBoolean("add") } ?: false) { nav.popBackStack() } } }
            }
        }
    }
}

private const val SCREEN_FADE_MS = 250

/** How far from its place a tab's screen starts when it comes in from its tab's side. */
private val TAB_SLIDE = 24.dp

/** Where this screen's tab stands in the bar, from 0, or null when it is not a tab's screen. */
private fun NavBackStackEntry.tabIndex(): Int? = Tab.entries.indexOfFirst { it.route == destination.route }.takeIf { it >= 0 }

/**
 * The tabs on a pill that floats clear of the screen's sides and foot, with the selected tab on a pill of its own,
 * which slides to another tab when that one is picked, unless [slides] is off. The screens scroll on behind it, and
 * touches beside it reach them.
 */
@Composable
private fun TabBar(current: Tab, slides: Boolean, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Material's letter spacing as a share of the size, so that it shrinks with a label that has to.
    val labelStyle = MaterialTheme.typography.labelMedium.let { it.copy(letterSpacing = (it.letterSpacing.value / it.fontSize.value).em) }
    val smallest = with(LocalDensity.current) { 9.dp.toSp() }
    Box(
        Modifier.fillMaxWidth()
            // The largest of Material's own bar insets, a cutout at the side or foot, and 8 dp; with the 8 dp below, the
            // pill sits 8 dp above the gesture handle or the buttons, and 16 dp above a bare foot.
            .windowInsetsPadding(
                NavigationBarDefaults.windowInsets
                    .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .union(WindowInsets(bottom = 8.dp)),
            )
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            // A phone's width at most, on a tablet or in landscape.
            Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            shape = CircleShape,
            color = colors.surfaceContainer,
            border = BorderStroke(1.dp, colors.outlineVariant),
            shadowElevation = 6.dp,
        ) {
            // Where each tab was placed in the row, for the pill to cover the selected one exactly.
            val places = remember { List(Tab.entries.size) { mutableStateOf(Rect.Zero) } }
            // The selected tab's place in the bar, on its way to a newly picked one. Read while drawing, so that the
            // slide redraws the pill without recomposing or laying out the bar on every frame.
            val position = animateFloatAsState(current.ordinal.toFloat(), if (slides) motion(TAB_PILL_MS) else snap())
            val pillColor = colors.secondaryContainer
            Row(
                Modifier.padding(4.dp)
                    .drawBehind {
                        val at = position.value.coerceIn(0f, places.lastIndex.toFloat())
                        val from = places[at.toInt()].value
                        val to = places[minOf(at.toInt() + 1, places.lastIndex)].value
                        val pill = lerp(from, to, at - at.toInt())
                        drawRoundRect(pillColor, pill.topLeft, pill.size, CornerRadius(pill.minDimension / 2))
                    }
                    .selectableGroup(),
            ) {
                Tab.entries.forEachIndexed { i, tab ->
                    val selected = tab == current
                    // The icon and the label take their new colour at once, a moment before the pill arrives or leaves.
                    val content = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).onPlaced { places[i].value = it.boundsInParent() }.clip(CircleShape)
                            .selectable(selected, role = Role.Tab, onClick = { onSelect(tab) })
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(tab.icon, null, tint = content)
                        Text(
                            tab.label, color = content, style = labelStyle, maxLines = 1, softWrap = false,
                            // A label too wide for its tab, at large text or on a narrow screen, shrinks instead of breaking,
                            // down to 9 dp at any text scale. Its line keeps the style's height, so that every tab is as tall.
                            autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = labelStyle.fontSize),
                        )
                    }
                }
            }
        }
    }
}

/** How long the selected tab's pill takes to reach another tab. */
private const val TAB_PILL_MS = 250

/** The "id" argument, or null for -1, which routes use for something new. */
private fun NavBackStackEntry.id(): Long? = arguments!!.read { getLong("id") }.takeIf { it >= 0 }

private fun NavHostController.goTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
