package app.tasca.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.clickable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.components.rememberHaptics
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import app.tasca.ui.motionSpring
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Recurring
import app.tasca.data.Txn
import app.tasca.data.TxnKind
import app.tasca.domain.Calc
import app.tasca.domain.Frequency
import app.tasca.domain.Money
import app.tasca.domain.ReceiptScan
import app.tasca.domain.Spoken
import app.tasca.domain.today
import app.tasca.ui.AppViewModel
import app.tasca.ui.Platform
import app.tasca.ui.imeVisible
import app.tasca.ui.components.IconBubble
import app.tasca.ui.components.SegmentLabel
import app.tasca.ui.components.kindColor
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Shared draft for a transaction or a recurring payment; both screens edit the same fields. */
class TxnDraft(kind: TxnKind) {
    var kind by mutableStateOf(kind)
    var expr by mutableStateOf("")
    var accountId by mutableStateOf<Long?>(null)
    /** The account was filled in from the defaults, so it follows the default of each kind until picked by hand. */
    var autoAccount by mutableStateOf(false)
    var toAccountId by mutableStateOf<Long?>(null)
    var categoryId by mutableStateOf<Long?>(null)
    /** [categoryId] was filled in by the guess, not picked, so a better guess may still replace it. */
    var guessed by mutableStateOf(false)
    var date by mutableStateOf(today())
    var note by mutableStateOf("")

    /** How many keys of the keypad were pressed; the amount pops at each one. Filling [expr] any other way leaves it alone. */
    var keys by mutableIntStateOf(0)
        private set
    /** Whether the last key pressed was backspace. */
    var erasing = false
        private set

    /** Counts a key of the keypad, [erasing] when it is backspace. */
    fun keyPressed(erasing: Boolean) {
        this.erasing = erasing
        keys++
    }

    val amount: Long? get() = Calc.evaluate(expr)

    /** Why the draft can't be saved yet, or null when it can. */
    fun problem(): String? {
        val a = amount
        return when {
            a == null || a <= 0 -> "Enter an amount"
            accountId == null -> "Pick an account"
            kind == TxnKind.TRANSFER && toAccountId == null -> "Pick the destination account"
            kind == TxnKind.TRANSFER && toAccountId == accountId -> "Choose two different accounts"
            kind != TxnKind.TRANSFER && categoryId == null -> "Pick a category"
            else -> null
        }
    }

    fun load(t: Txn) {
        kind = t.kind; expr = Money.plain(t.amountCents).replace('.', ','); accountId = t.accountId; autoAccount = false
        toAccountId = t.toAccountId; categoryId = t.categoryId; guessed = false; date = t.date; note = t.note
    }

    fun load(r: Recurring) {
        kind = r.kind; expr = Money.plain(r.amountCents).replace('.', ','); accountId = r.accountId; autoAccount = false
        toAccountId = r.toAccountId; categoryId = r.categoryId; guessed = false; date = r.startDate; note = r.name
    }

    fun load(s: Spoken) {
        kind = s.kind; expr = s.amountCents?.let { Money.plain(it).replace('.', ',') }.orEmpty()
        categoryId = s.categoryId; guessed = false; date = s.date; note = s.note
    }

    /** Fills what the receipt showed and keeps the rest; returns what to double-check, or null. */
    fun load(r: ReceiptScan, categories: List<Category>): String? {
        kind = TxnKind.EXPENSE
        r.amountCents?.let { expr = Money.plain(it).replace('.', ',') }
        r.date?.let { date = it }
        r.store?.let { note = it }
        r.categoryIn(categories)?.let { categoryId = it; guessed = false }
        return when {
            r.amountCents == null -> "Couldn't find the total: type it in"
            !r.confident -> "Check the total: the receipt was hard to read"
            else -> null
        }
    }

    fun toTxn(id: Long, recurringId: Long?) = Txn(
        id = id, kind = kind, amountCents = amount!!, date = date, accountId = accountId!!,
        toAccountId = if (kind == TxnKind.TRANSFER) toAccountId else null,
        categoryId = if (kind == TxnKind.TRANSFER) null else categoryId,
        note = note.trim(), recurringId = recurringId,
    )

    companion object {
        val Saver = listSaver<TxnDraft, Any?>(
            save = { listOf(it.kind.name, it.expr, it.accountId, it.toAccountId, it.categoryId, it.date.toEpochDays(), it.note, it.autoAccount, it.guessed) },
            restore = {
                TxnDraft(TxnKind.valueOf(it[0] as String)).apply {
                    expr = it[1] as String
                    accountId = it[2] as Long?
                    toAccountId = it[3] as Long?
                    categoryId = it[4] as Long?
                    date = LocalDate.fromEpochDays(it[5] as Long)
                    note = it[6] as String
                    autoAccount = it[7] as Boolean
                    guessed = it.getOrNull(8) as? Boolean ?: false
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditTxnScreen(vm: AppViewModel, platform: Platform, txnId: Long?, initialKind: TxnKind = TxnKind.EXPENSE, onDone: () -> Unit) {
    val draft = rememberSaveable(saver = TxnDraft.Saver) { TxnDraft(initialKind) }
    var recurringId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Set once the draft is filled, so a draft restored after rotation or process death isn't overwritten.
    var filled by rememberSaveable { mutableStateOf(false) }
    var repeat by rememberSaveable { mutableStateOf<Frequency?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val selected by vm.selectedAccount.collectAsStateWithLifecycle()
    var reading by remember { mutableStateOf(false) }
    val scanReceipt = platform.rememberReceiptScanner(onStart = { reading = true }, onFailed = { reading = false; error = it.message }) { r ->
        reading = false
        if (r != null) error = draft.load(r, vm.categories.value)
    }

    LaunchedEffect(txnId) {
        if (filled) return@LaunchedEffect
        if (txnId != null) vm.txn(txnId)?.let { draft.load(it); recurringId = it.recurringId }
        else {
            draft.accountId = selected
            vm.spoken?.let { draft.load(it); vm.spoken = null }
        }
        filled = true
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = { Text(if (txnId == null) "New transaction" else "Edit transaction") },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            actions = {
                if (txnId != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete") }
                else if (reading) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                else IconButton(onClick = scanReceipt) { Icon(Icons.Outlined.DocumentScanner, "Scan a receipt") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        val form = rememberScrollState()
        val keys = rememberKeysFold(form)
        Column(Modifier.weight(1f).nestedScroll(keys.watch).verticalScroll(form).padding(horizontal = 16.dp)) {
            DraftFields(vm, draft, onShowKeys = if (keys.folded) { { keys.folded = false } } else null)
            if (txnId == null) {
                Label("Repeat")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(repeat == null, { repeat = null }, label = { Text("Never") })
                    listOf(Frequency.WEEKLY, Frequency.MONTHLY, Frequency.YEARLY).forEach { f ->
                        FilterChip(repeat == f, { repeat = f }, label = { Text(f.label) })
                    }
                }
                if (repeat != null) {
                    Text(
                        "Saved as a regular payment starting on the chosen date. It's added automatically on each due date.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else if (recurringId != null) {
                Text(
                    "Created by a regular payment. Editing changes only this occurrence.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        Keypad(
            draft,
            saveLabel = if (repeat != null) "Save regular payment" else "Save",
            error = error,
            folded = keys.folded,
            onSave = dropUnlessResumed {
                error = draft.problem()
                if (error != null) return@dropUnlessResumed
                val freq = repeat
                if (freq != null) {
                    vm.saveRecurring(
                        Recurring(
                            name = draft.note.trim().ifEmpty { vm.categories.value.firstOrNull { it.id == draft.categoryId }?.name ?: "Transfer" },
                            kind = draft.kind, amountCents = draft.amount!!, accountId = draft.accountId!!,
                            toAccountId = if (draft.kind == TxnKind.TRANSFER) draft.toAccountId else null,
                            categoryId = if (draft.kind == TxnKind.TRANSFER) null else draft.categoryId,
                            frequency = freq, startDate = draft.date,
                        )
                    )
                } else {
                    vm.saveTxn(draft.toTxn(txnId ?: 0, recurringId))
                }
                onDone()
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this transaction?") },
            confirmButton = { TextButton(onClick = dropUnlessResumed { vm.deleteTxn(txnId!!); confirmDelete = false; onDone() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/**
 * The amount being typed, large, with its cents and currency sign smaller, like a price tag. It always shows, also
 * while amounts are hidden elsewhere: nobody can type a figure blind. A long amount or the phone's large text makes it
 * smaller instead of cutting it off. Each key of the keypad makes it pop: it dips and springs back for a digit, and
 * settles from slightly larger for backspace. An amount filled in any other way, as when a transaction opens, doesn't.
 */
@Composable
private fun TypedAmount(draft: TxnDraft) {
    val text = Money.format(draft.amount ?: 0)
    // The line keeps the full size's height whatever size the amount is shown at, so nothing under it moves while typing.
    val style = LocalTextStyle.current.copy(fontSize = TYPED_AMOUNT_SIZE, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val scale = remember { Animatable(1f) }
    val spring = motionSpring<Float>()
    val still = LocalReduceMotion.current
    val keysAtFirst = remember { draft.keys }
    LaunchedEffect(draft.keys) {
        if (draft.keys == keysAtFirst || still) return@LaunchedEffect
        scale.snapTo(if (draft.erasing) 1.05f else 0.94f)
        scale.animateTo(1f, spring)
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val room = constraints.maxWidth
        // The two sizes are set in sp and worked out here, as a text that sizes itself gives a smaller part the wrong size.
        val shown = remember(text, style, room, LocalDensity.current) {
            // Glyph widths don't shrink exactly with the size, so a size worked out from the width is measured again.
            var size = TYPED_AMOUNT_SIZE
            repeat(4) {
                val width = measurer.measure(typedAmount(text, size), style, softWrap = false, maxLines = 1).size.width
                if (width <= room || room <= 0) return@remember typedAmount(text, size)
                size *= room * 0.98f / width
            }
            typedAmount(text, size)
        }
        Text(
            shown, Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
            color = kindColor(draft.kind), maxLines = 1, softWrap = false, style = style,
        )
    }
}

/** [text] with its euros at [size] and, from the decimal comma on, its cents and currency sign at [CENTS_SHARE] of it. */
private fun typedAmount(text: String, size: TextUnit) = buildAnnotatedString {
    append(text)
    val cents = text.lastIndexOf(',').let { if (it < 0) text.length else it }
    addStyle(SpanStyle(fontSize = size), 0, cents)
    addStyle(SpanStyle(fontSize = size * CENTS_SHARE), cents, text.length)
}

/** The size of the amount being typed, when it fits. */
private val TYPED_AMOUNT_SIZE = 40.sp

/** The size of the cents and the currency sign of the amount being typed, as a share of its euros'. */
private const val CENTS_SHARE = 0.6f

@Composable
fun Label(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DraftFields(vm: AppViewModel, draft: TxnDraft, showDate: Boolean = true, onShowKeys: (() -> Unit)? = null) {
    val balances by vm.balances.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var newCategory by rememberSaveable { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val accounts = balances.filter { !it.deleted || it.id == draft.accountId || it.id == draft.toAccountId }

    LaunchedEffect(accounts.size, draft.kind) {
        if (draft.accountId == null) draft.autoAccount = true
        if (draft.autoAccount) draft.accountId = vm.defaultAccount(draft.kind)
    }

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(TxnKind.EXPENSE to "Expense", TxnKind.INCOME to "Income", TxnKind.TRANSFER to "Transfer").forEachIndexed { i, (k, label) ->
            val selected = draft.kind == k
            SegmentedButton(selected, {
                if (draft.kind != k) { draft.categoryId = null; draft.guessed = false; haptics.tick() }
                draft.kind = k
            }, SegmentedButtonDefaults.itemShape(i, 3)) { SegmentLabel(label, selected) }
        }
    }

    Column(
        Modifier.fillMaxWidth()
            .then(if (onShowKeys != null) Modifier.clickable(onClickLabel = "Show the keys", onClick = onShowKeys) else Modifier)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TypedAmount(draft)
        if (draft.expr.any(Calc::isOperator)) {
            Text(draft.expr, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    Label(if (draft.kind == TxnKind.TRANSFER) "From account" else "Account")
    ChipRow(accounts.map { it.id to it.name }, draft.accountId) {
        draft.accountId = it
        draft.autoAccount = false
        if (draft.toAccountId == it) draft.toAccountId = null
    }
    if (draft.kind == TxnKind.TRANSFER) {
        Label("To account")
        ChipRow(accounts.map { it.id to it.name }, draft.toAccountId, disabled = draft.accountId) { draft.toAccountId = it }
    } else {
        val kind = if (draft.kind == TxnKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        val guesser by vm.categoryGuesser.collectAsStateWithLifecycle()
        val ofKind = remember(categories, kind) { categories.filter { it.kind == kind } }
        val allowed = remember(ofKind) { ofKind.map { it.id }.toSet() }
        val guess = remember(guesser, allowed, draft.note, draft.amount, draft.date) {
            guesser.guesser.guess(draft.note, draft.amount ?: 0, draft.date, allowed)
        }
        LaunchedEffect(guess) {
            // A guess only fills an empty choice or replaces an earlier guess, and never clears one while typing.
            val pick = guess.pick
            if (pick != null && (draft.categoryId == null || draft.guessed)) {
                draft.categoryId = pick
                draft.guessed = true
            }
        }
        Label(if (draft.guessed) "Category · suggested" else "Category")
        if (guess.ranked.isNotEmpty()) {
            SuggestedCategories(guess.ranked.mapNotNull { id -> ofKind.firstOrNull { it.id == id } }, draft.categoryId) {
                draft.categoryId = it
                draft.guessed = false
            }
        }
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ofKind.forEach { c ->
                CategoryTile(c, draft.categoryId == c.id) { draft.categoryId = c.id; draft.guessed = false }
            }
            Column(
                Modifier.width(76.dp).clickable { newCategory = true }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(2.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.padding(10.dp))
                }
                Text("New", style = MaterialTheme.typography.labelSmall)
            }
        }
        if (newCategory) {
            NewCategoryDialog(ofKind.map { it.name }, onDismiss = { newCategory = false }) { name ->
                vm.saveCategory(Defaults.category(name, kind, categories.size))
                newCategory = false
            }
        }
    }

    if (showDate) {
        Label("Date")
        val today = today()
        val yesterday = today.minus(1, DateTimeUnit.DAY)
        // At large text a chip that doesn't fit beside the others moves to the next line instead of breaking its word.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(draft.date == today, { draft.date = today }, label = { Text("Today") })
            FilterChip(draft.date == yesterday, { draft.date = yesterday }, label = { Text("Yesterday") })
            val custom = draft.date != today && draft.date != yesterday
            AssistChip(
                onClick = { picking = true },
                label = { Text(if (custom) relativeDay(draft.date) else "Pick…") },
                leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null) },
            )
        }
    }

    // Named by its label rather than a heading above it, so a screen reader still names the field once it holds text.
    OutlinedTextField(
        draft.note, { draft.note = it }, Modifier.fillMaxWidth().padding(top = 16.dp),
        label = { Text(if (showDate) "Note" else "Name") },
        placeholder = { Text(if (showDate) "What was it for?" else "e.g. Rent, Spotify, Salary") },
        singleLine = true, shape = MaterialTheme.shapes.medium,
    )

    if (picking) {
        val state = rememberDatePickerState(draft.date.pickerMillis())
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { draft.date = pickedDate(it) }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

/** The date picker works in milliseconds since 1970 at midnight UTC. */
internal fun LocalDate.pickerMillis(): Long = toEpochDays() * MILLIS_PER_DAY

internal fun pickedDate(millis: Long): LocalDate = LocalDate.fromEpochDays(millis.floorDiv(MILLIS_PER_DAY))

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * One scrollable line of chips, so many accounts never push the rest of the form off screen. It brings the [selected]
 * chip into view, also when the selection or the chips arrive after the first frame, as when a transaction opens.
 */
@Composable
fun ChipRow(items: List<Pair<Long, String>>, selected: Long?, disabled: Long? = null, onSelect: (Long) -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val index = items.indexOfFirst { it.first == selected }
    LaunchedEffect(index) {
        if (index < 0) return@LaunchedEffect
        // Once the row has laid the chip out: one in view stays where it is, one cut off moves only as far as it is
        // hidden, and one out of sight is brought in.
        val info = snapshotFlow { state.layoutInfo }.first { it.totalItemsCount > index }
        val shown = info.visibleItemsInfo.firstOrNull { it.index == index }
        when {
            shown == null -> state.scrollToItem(index)
            shown.offset < info.viewportStartOffset -> state.scrollBy((shown.offset - info.viewportStartOffset).toFloat())
            shown.offset + shown.size > info.viewportEndOffset -> state.scrollBy((shown.offset + shown.size - info.viewportEndOffset).toFloat())
        }
    }
    androidx.compose.foundation.lazy.LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items.size) { i ->
            val (id, name) = items[i]
            FilterChip(selected == id && id != disabled, { onSelect(id) }, label = { Text(name) }, enabled = id != disabled)
        }
    }
}

/** The categories the guess ranks first, one tap each, above the full grid. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuggestedCategories(suggested: List<Category>, selected: Long?, onSelect: (Long) -> Unit) {
    FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        suggested.forEach { c ->
            FilterChip(
                selected == c.id, { onSelect(c.id) }, label = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { IconBubble(c.icon, Color(c.color), 20.dp, selected == c.id) },
            )
        }
    }
}

/**
 * A category's bubble and name. Given [selected], the tile is one choice among the tiles around it and says whether
 * it is the one picked; without it, the tile is a plain button.
 */
@Composable
fun CategoryTile(c: Category, selected: Boolean? = null, onClick: () -> Unit) {
    val tap = if (selected == null) Modifier.clickable(onClick = onClick) else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
    Column(
        Modifier.width(90.dp).then(tap).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBubble(c.icon, Color(c.color), 44.dp, selected == true)
        Text(
            c.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected == true) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center,
        )
    }
}

/** Asks for a new category's name; one of [taken], the names its kind already has, is said under the field. */
@Composable
fun NewCategoryDialog(taken: List<String>, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val exists = taken.any { it.equals(name.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New category") },
        text = {
            // A label, not a placeholder, so the field keeps its name for a screen reader once something is typed.
            OutlinedTextField(
                name, { name = it }, singleLine = true, label = { Text("Name") }, isError = exists,
                supportingText = if (exists) { { Text("A category called ${name.trim()} already exists") } } else null,
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && !exists, onClick = { onCreate(name.trim()) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * At large text the keypad leaves the [form] above it little room, so its keys fold away while the form is scrolled
 * down by hand, and come back when it is scrolled back up past its top; the caller also brings them back with a tap
 * on the amount. Only the hand's scrolling counts, so the form growing into the room the keys leave changes nothing.
 */
@Stable
internal class KeysFold(private val form: ScrollState, private val large: Boolean) {
    var folded by mutableStateOf(false)

    /** Goes on a parent of the form's scroll, which tells it each scroll by hand before it scrolls. */
    val watch = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (large && available.y < 0 && form.canScrollForward) folded = true
            if (available.y > 0 && !form.canScrollBackward) folded = false
            return Offset.Zero
        }
    }
}

@Composable
internal fun rememberKeysFold(form: ScrollState): KeysFold {
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_FROM
    return remember(form, large) { KeysFold(form, large) }
}

/**
 * The text size from which a screen gives up side-by-side room for the text: the keypad's keys fold, and a dialog's
 * fields that share a row go one under the other. iOS's accessibility sizes and Android's largest ones.
 */
internal const val LARGE_TEXT_FROM = 1.5f

/**
 * The keys, the line that says why Save did nothing, and Save. Each key and Save can be felt: a key as a light tap,
 * Save as a confirmation, or as a refusal with the [error] line shaking once when the draft is [blocked]. While
 * [folded], or while the phone's keyboard is up, only the line and Save show.
 */
@Composable
fun Keypad(
    draft: TxnDraft, saveLabel: String, error: String?, blocked: () -> Boolean = { draft.problem() != null }, folded: Boolean = false,
    onSave: () -> Unit,
) {
    val showKeys = !folded && !imeVisible()
    val haptics = rememberHaptics()
    val still = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    // In dp, to the side of where the line rests.
    val shake = remember { Animatable(0f) }
    fun save() {
        if (blocked()) {
            haptics.reject()
            if (!still) scope.launch {
                shake.snapTo(0f)
                shake.animateTo(0f, keyframes {
                    durationMillis = 200
                    4f at 33
                    -4f at 100
                    4f at 167
                })
            }
        } else haptics.confirm()
        onSave()
    }
    fun press(k: String) {
        haptics.keyTap()
        val e = draft.expr
        val typed = when (k) {
            "⌫" -> e.dropLast(1)
            "," -> {
                val lastNumber = e.takeLastWhile { !Calc.isOperator(it) }
                if (lastNumber.contains(',')) e else e + (if (lastNumber.isEmpty()) "0," else ",")
            }
            in listOf("+", "-", "×", "÷") -> when {
                e.isEmpty() -> e
                Calc.isOperator(e.last()) -> e.dropLast(1) + k
                else -> e + k
            }
            else -> {
                val decimals = e.takeLastWhile { !Calc.isOperator(it) }.substringAfter(',', "")
                if (e.takeLastWhile { !Calc.isOperator(it) }.contains(',') && decimals.length >= 2) e else e + k
            }
        }
        // A key that changes nothing, such as a third decimal, is felt but moves nothing.
        if (typed != e) draft.keyPressed(erasing = k == "⌫")
        draft.expr = typed
    }
    // Every key is 44 dp tall, or as tall as its label's line when the phone's text size needs more, so the digits keep
    // that size and are never cut off. The line has room above and below a digit, so the label needs no padding. Where
    // the font's own height sets the line, as on the desktop, it passes 44 dp from about 170 %.
    val keyLabel = MaterialTheme.typography.labelLarge.copy(fontSize = 20.sp)
    val measurer = rememberTextMeasurer()
    val keyHeight = with(LocalDensity.current) { maxOf(44.dp, measurer.measure("0", keyLabel).size.height.toDp()) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp) {
        Column(Modifier.navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (error != null) {
                Text(
                    error, Modifier.graphicsLayer { translationX = shake.value.dp.toPx() },
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
            }
            if (showKeys) listOf(
                listOf("7", "8", "9", "÷"),
                listOf("4", "5", "6", "×"),
                listOf("1", "2", "3", "-"),
                listOf(",", "0", "⌫", "+"),
            ).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { k ->
                        val op = Calc.isOperator(k[0])
                        FilledTonalButton(
                            onClick = { press(k) },
                            modifier = Modifier.weight(1f).height(keyHeight),
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(0.dp),
                            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (op) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = if (op) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            ),
                        ) {
                            if (k == "⌫") Icon(Icons.AutoMirrored.Outlined.Backspace, "Backspace")
                            else Text(if (k == "-") "−" else k, style = keyLabel)
                        }
                    }
                }
            }
            Button(onClick = ::save, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
                Text(saveLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
