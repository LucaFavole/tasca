package app.tasca.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.data.Goal
import app.tasca.domain.CoveredGoal
import app.tasca.domain.Pillar
import app.tasca.domain.Money
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.Illustration
import app.tasca.ui.LONG_TERM_GOAL
import app.tasca.ui.coverText
import app.tasca.ui.goalsWait
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.components.ScrollingSheet
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.SideBySideOrStacked
import app.tasca.ui.components.rememberHaptics
import app.tasca.ui.motion
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

/**
 * A goal being dragged by its handle: [ids] are the goals not done in the order reached so far, [from] the order when
 * the drag began, [top] where the goal sat in the list then, and [moved] how far the finger has gone since.
 */
private data class Drag(val id: Long, val from: List<Long>, val ids: List<Long>, val top: Int, val moved: Float)

/**
 * The goals for planned expenses, the most important first, each with how much of it Planned expenses hold. A goal
 * moves by dragging its handle, or with Move up and Move down from TalkBack or VoiceOver, and the new order is saved
 * when it is let go. A tap edits a goal in a sheet; [adding] opens on a new one. Done goals wait below, keeping their
 * places among the others, until marked not done.
 */
@Composable
fun GoalsScreen(vm: AppViewModel, adding: Boolean = false, onBack: () -> Unit) {
    val goals by vm.goals.collectAsStateWithLifecycle()
    val known by vm.goalsKnown.state.collectAsStateWithLifecycle()
    val pillars by vm.pillars.collectAsStateWithLifecycle()
    val pillarsKnown by vm.pillarsKnown.state.collectAsStateWithLifecycle()
    fun newGoal() = Goal(name = "", amountCents = 0, due = today().yearMonth.plus(1, DateTimeUnit.YEAR))
    // The sheet open, by its goal's id, survives rotation and Android closing the app in the background.
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editing = editingId?.let { id -> if (id == NEW_GOAL) newGoal() else goals.firstOrNull { it.id == id } }
    // Opened on a new goal once: the screen's argument stays as it was when it is rebuilt or comes back.
    var added by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (adding && !added) editingId = NEW_GOAL
        added = true
    }
    val haptics = rememberHaptics()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var drag by remember { mutableStateOf<Drag?>(null) }
    // The order shown after a move, until the database has it, so the list doesn't step back meanwhile.
    var pending by remember { mutableStateOf<List<Long>?>(null) }
    // The goal just let go, sliding from where it was dropped into its place.
    var settling by remember { mutableStateOf<Long?>(null) }
    val settle = remember { Animatable(0f) }
    val settleSpec = motion<Float>(200)

    val stored = goals.filter { !it.done }
    LaunchedEffect(stored) { if (pending == stored.map { it.id }) pending = null }
    val order = drag?.ids ?: pending
    val open = if (order == null) stored else stored.sortedBy { order.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    val done = goals.filter { it.done }
    // What Planned expenses hold for each goal they cover, while they fill, and the goals too far ahead, which are
    // long-term. While they wait for the pillars before them, with money to sort, the goals say so.
    val result = pillars?.takeIf { pillarsKnown }
    val waits = result?.takeIf { it.sources.isNotEmpty() }?.let(::goalsWait)
    val covered = result?.takeIf { Pillar.PLANNED in it.filling }?.goals?.associate { it.goal.id to it }.orEmpty()
    val longTerm = result?.otherGoals?.filter { !it.done }?.map { it.id }?.toSet().orEmpty()
    val openIds by rememberUpdatedState(open.map { it.id })

    fun move(ids: List<Long>) {
        pending = ids
        vm.moveGoals(ids)
    }

    fun offsetOf(id: Long): Int? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset

    fun startDrag(id: Long) {
        val top = offsetOf(id) ?: return
        drag = Drag(id, openIds, openIds, top, 0f)
    }

    fun dragBy(dy: Float) {
        val d = drag ?: return
        val info = list.layoutInfo
        val self = info.visibleItemsInfo.firstOrNull { it.key == d.id } ?: return
        val top = d.top + d.moved + dy
        val middle = top + self.size / 2f
        val rows = info.visibleItemsInfo.filter { it.key in d.ids }
        // Until the list is laid out in the order reached, its rows' places are the old ones.
        val laidOut = rows.map { it.key } == d.ids.filter { id -> rows.any { it.key == id } }
        // The goal passes its neighbour once its middle passes the neighbour's middle, so that after the swap the
        // neighbour's middle is behind it, however tall either row is.
        val at = d.ids.indexOf(d.id)
        val next = if (dy > 0) at + 1 else at - 1
        val target = rows.firstOrNull { laidOut && it.key == d.ids.getOrNull(next) }?.takeIf {
            val its = it.offset + it.size / 2f
            if (dy > 0) middle > its else middle < its
        }
        var ids = d.ids
        if (target != null) {
            // The list keeps its first row in view by key; moving that row would scroll the list instead.
            if (list.firstVisibleItemIndex == self.index || list.firstVisibleItemIndex == target.index) {
                list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            }
            ids = d.ids.swapped(at, next)
            haptics.tick()
        }
        drag = d.copy(ids = ids, moved = d.moved + dy)
        // Pushed on past either end of the list, the goal scrolls the list as far as the finger goes.
        val past = (dy < 0 && top < info.viewportStartOffset) || (dy > 0 && top + self.size > info.viewportEndOffset)
        if (past) scope.launch { list.scrollBy(dy) }
    }

    fun drop() {
        val d = drag ?: return
        if (d.ids != d.from) move(d.ids)
        scope.launch {
            settle.snapTo(d.top + d.moved - (offsetOf(d.id) ?: d.top))
            settling = d.id
            drag = null
            settle.animateTo(0f, settleSpec)
            settling = null
        }
    }

    SubScreen("Planned expenses", onBack) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "What you plan to pay, most important first. Pillar 3 covers the ones due within 10 years, in this order; later ones count as long-term.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (waits != null && open.isNotEmpty()) item {
                Text(waits, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
            if (known && goals.isEmpty()) item { EmptyHint("No goals yet. Add what you're saving for, such as a car or a wedding.", Illustration.SPROUT) }
            items(open, key = { it.id }) { g ->
                val i = open.indexOf(g)
                val dragged = drag?.id == g.id
                val placed = if (dragged || settling == g.id) {
                    Modifier.zIndex(1f).graphicsLayer {
                        translationY = drag?.takeIf { it.id == g.id }?.let { d -> d.top + d.moved - (offsetOf(g.id) ?: d.top) } ?: settle.value
                    }
                } else placed()
                GoalRow(
                    g, raised = dragged, covered = covered[g.id], longTerm = g.id in longTerm,
                    modifier = placed.semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Move up") { move(openIds.swapped(i, i - 1)); true }.takeIf { i > 0 },
                            CustomAccessibilityAction("Move down") { move(openIds.swapped(i, i + 1)); true }.takeIf { i < open.lastIndex },
                        )
                    },
                    handle = Modifier.pointerInput(g.id) {
                        detectVerticalDragGestures(
                            onDragStart = { startDrag(g.id) }, onDragEnd = ::drop, onDragCancel = ::drop,
                        ) { change, dy -> change.consume(); dragBy(dy) }
                    },
                ) { editingId = g.id }
            }
            item(key = "add") {
                OutlinedButton(onClick = { editingId = NEW_GOAL }, Modifier.fillMaxWidth().then(placed())) {
                    Icon(Icons.Outlined.Add, null)
                    Text("Add a goal", Modifier.padding(start = 8.dp))
                }
            }
            if (done.isNotEmpty()) item(key = "done") {
                Text(
                    "Done", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp).then(placed()),
                )
            }
            items(done, key = { it.id }) { g -> GoalRow(g, raised = false, covered = null, longTerm = false, placed(), handle = null) { editingId = g.id } }
        }
    }

    editing?.let { g ->
        GoalSheet(
            g, goals, onDismiss = { editingId = null },
            onSave = { vm.saveGoal(it); haptics.confirm(); editingId = null },
            onDelete = { vm.deleteGoal(g); editingId = null },
        )
    }
}

/** A row sliding to its new place when the order changes, at once while the phone reduces motion. */
@Composable
private fun LazyItemScope.placed() = Modifier.animateItem(fadeInSpec = null, placementSpec = motion(250), fadeOutSpec = null)

/** [ids] with the goals at [a] and [b] swapped. */
private fun List<Long>.swapped(a: Int, b: Int) = toMutableList().also { it[a] = this[b]; it[b] = this[a] }

/**
 * One goal: its name, amount and month, and [handle] to drag it by, or a check when it is done. Under it, how much of
 * it Planned expenses hold ([covered]) with a bar, or that it counts as [longTerm]. [raised] lifts it while it is
 * dragged.
 */
@Composable
private fun GoalRow(g: Goal, raised: Boolean, covered: CoveredGoal?, longTerm: Boolean, modifier: Modifier, handle: Modifier?, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
        shadowElevation = if (raised) 6.dp else 0.dp,
    ) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).then(handle ?: Modifier), contentAlignment = Alignment.Center) {
                if (handle != null) Icon(Icons.Outlined.DragHandle, null, tint = muted)
                else Icon(Icons.Outlined.CheckCircle, "Done", tint = muted)
            }
            Column(Modifier.weight(1f)) {
                SideBySideOrStacked(
                    lead = {
                        Text(
                            g.name, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            color = if (g.done) muted else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    first = {
                        Text(
                            Money.format(g.amountCents, compact = true), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            color = if (g.done) muted else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    separator = {},
                    second = {},
                    stackedAlignment = Alignment.End,
                )
                val month = @Composable { Text(g.due.format(LONG_MONTH), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = muted) }
                if (covered == null) month()
                else SideBySideOrStacked(
                    lead = month,
                    first = { Text(coverText(covered), style = MaterialTheme.typography.bodyMedium, color = muted) },
                    separator = {},
                    second = {},
                    stackedAlignment = Alignment.End,
                )
                if (covered != null) {
                    Spacer(Modifier.height(8.dp))
                    ShareBar(covered.coveredCents.toFloat() / covered.goal.amountCents, pillarColor(Pillar.PLANNED))
                }
                if (longTerm && !g.done) Text(LONG_TERM_GOAL, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }
    }
}

/**
 * Adds [goal], when its id is 0, or edits it. Save and Mark done are offered once it has a name no other of [goals] has
 * and an amount; one that isn't above zero is said under the field on Save. Mark done saves the edits too.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun GoalSheet(goal: Goal, goals: List<Goal>, onDismiss: () -> Unit, onSave: (Goal) -> Unit, onDelete: () -> Unit) {
    val saved = goal.id != 0L
    // What was typed survives rotation and Android closing the app in the background.
    var name by rememberSaveable { mutableStateOf(goal.name) }
    var amount by rememberSaveable { mutableStateOf(if (saved) Money.plain(goal.amountCents) else "") }
    var due by rememberSaveable(stateSaver = MonthSaver) { mutableStateOf(goal.due) }
    val cents = Money.parse(amount)
    // Said on Save, or once the entry can't become an amount, never for a lone "," while typing.
    var tried by rememberSaveable { mutableStateOf(false) }
    val showError = amount.isNotBlank() && cents == null && (tried || !Money.mayBecome(amount, signed = false))
    val taken = goals.any { it.id != goal.id && it.name.equals(name.trim(), ignoreCase = true) }
    val ready = name.isNotBlank() && !taken && amount.isNotBlank() && !showError
    fun save(done: Boolean) {
        if (cents == null) tried = true
        else onSave(goal.copy(name = name.trim(), amountCents = cents, due = due, done = done))
    }

    ScrollingSheet(onDismiss) {
        Text(if (saved) "Edit goal" else "New goal", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = taken,
            supportingText = if (taken) { { Text("Another goal has this name") } } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        OutlinedTextField(
            amount, { amount = it; tried = false }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Amount") }, singleLine = true,
            isError = showError, supportingText = if (showError) { { Text("Write an amount above zero, such as 12.000") } } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Text("By", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
        MonthAndYear(due, goal.due) { due = it }
        FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (saved) {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { save(!goal.done) }, enabled = ready) { Text(if (goal.done) "Not done yet" else "Mark done") }
            }
            TextButton(onClick = onDismiss) { Text("Cancel") }
            TextButton(onClick = { save(goal.done) }, enabled = ready) { Text("Save") }
        }
    }
}

/** The id the sheet opens on for a goal not saved yet. */
private const val NEW_GOAL = 0L

/** A month saved as a whole number, as a phone keeps saved state only in simple types. */
private val MonthSaver = Saver<YearMonth, Int>(save = { it.year * 12 + it.month.ordinal }, restore = { YearMonth(it / 12, it % 12 + 1) })

/**
 * A month from this one to 30 years ahead, picked as a month and a year. [initial], a goal's month already in the past,
 * stays on offer too.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthAndYear(value: YearMonth, initial: YearMonth, onChange: (YearMonth) -> Unit) {
    val now = today().yearMonth
    val first = minOf(now, initial)
    fun allowed(m: YearMonth) = m >= now || m == initial
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(value.format("MMMM"), Month.entries.map { YearMonth(value.year, it) }.filter(::allowed), { it.format("MMMM") }, onChange)
        Choice(
            value.year.toString(), (first.year..now.year + 30).toList(), { it.toString() },
        ) { year -> onChange(YearMonth(year, value.month).takeIf(::allowed) ?: maxOf(now, YearMonth(year, Month.JANUARY))) }
    }
}

@Composable
private fun <T> Choice(shown: String, choices: List<T>, label: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(shown)
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            choices.forEach { c -> DropdownMenuItem({ Text(label(c)) }, { onPick(c); open = false }) }
        }
    }
}
