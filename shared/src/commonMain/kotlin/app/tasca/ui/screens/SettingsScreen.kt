package app.tasca.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.Features
import app.tasca.data.TxnKind
import androidx.compose.material.icons.outlined.Check
import app.tasca.data.Account
import app.tasca.data.AccountBalance
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Defaults
import app.tasca.data.Palette
import app.tasca.data.TradeRole
import app.tasca.domain.Money
import app.tasca.domain.RentChoice
import app.tasca.io.LedgerSheets
import app.tasca.ui.AppIcons
import app.tasca.ui.AppViewModel
import app.tasca.ui.CategoryUsage
import app.tasca.ui.Platform
import app.tasca.ui.clockText
import app.tasca.ui.components.IconBubble
import app.tasca.ui.components.SectionCard
import app.tasca.ui.theme.ColorTheme
import app.tasca.ui.theme.ThemeMode
import app.tasca.ui.theme.availableColorThemes
import app.tasca.ui.theme.scheme
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            actions = { actions() },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, platform: Platform, onBack: () -> Unit, onCategories: () -> Unit, onRecap: () -> Unit, onPillars: () -> Unit) {
    val theme by vm.theme.collectAsStateWithLifecycle()
    val colors by vm.colors.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    var confirmErase by remember { mutableStateOf(false) }
    // Kept, with the code typed, through rotation and Android closing the app in the background.
    var editCurrency by rememberSaveable { mutableStateOf(false) }
    var pickReminderTime by remember { mutableStateOf(false) }
    var pickDefault by remember { mutableStateOf<TxnKind?>(null) }
    val balances by vm.balances.collectAsStateWithLifecycle()
    val defaults by vm.defaultAccounts.collectAsStateWithLifecycle()
    val defaultNames = remember(balances, defaults) {
        TxnKind.entries.associateWith { k -> balances.firstOrNull { it.id == vm.defaultAccount(k) }?.name ?: "None" }
    }
    val reminder by vm.reminder.collectAsStateWithLifecycle()
    val reminderMinutes by vm.reminderMinutes.collectAsStateWithLifecycle()
    val amountsHidden by vm.amountsHidden.collectAsStateWithLifecycle()
    val vibration by vm.vibration.collectAsStateWithLifecycle()
    val recapOn by vm.monthRecap.collectAsStateWithLifecycle()
    val pillarsOn by vm.pillarsOn.collectAsStateWithLifecycle()
    val pillarAlerts by vm.pillarAlerts.collectAsStateWithLifecycle()
    val rent by vm.rentCategory.collectAsStateWithLifecycle()
    val rentKnown by vm.rentCategoryKnown.state.collectAsStateWithLifecycle()
    val lastRecap by vm.lastRecap.collectAsStateWithLifecycle()
    val lastRecapKnown by vm.lastRecapKnown.state.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var pickRent by remember { mutableStateOf(false) }
    // A refusal leaves the reminder on. Whether the phone blocks it is read again as the screen shows, as the app comes
    // back, as the reminder turns on and once the question is answered, so the line under it follows the phone's settings.
    var notificationChecks by remember { mutableIntStateOf(0) }
    val notifications = platform.rememberNotificationAsk(onAnswer = { notificationChecks++ })
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notificationChecks++ }
    val blocked by produceState(false, reminder, notificationChecks) { value = reminder && !notifications.allowed() }
    val late by produceState(false, reminder, notificationChecks) { value = reminder && notifications.late() }
    val importer = platform.rememberImportPicker(vm::importExcel)
    val exporter = platform.rememberExportPicker(vm::exportExcel)
    val scope = rememberCoroutineScope()

    SubScreen("Settings", onBack) {
        LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard {
                    NavRow("Categories", "Edit names, icons and colours", onCategories)
                }
            }
            item {
                SectionCard(title = "Default accounts") {
                    NavRow("Expenses", defaultNames.getValue(TxnKind.EXPENSE)) { pickDefault = TxnKind.EXPENSE }
                    NavRow("Income", defaultNames.getValue(TxnKind.INCOME)) { pickDefault = TxnKind.INCOME }
                }
            }
            item {
                SectionCard(title = "Excel") {
                    ActionRow(Icons.Outlined.FileUpload, "Import from Excel", "Your old app's file or a Tasca backup. Anything already present is skipped.") {
                        importer()
                    }
                    ActionRow(Icons.Outlined.FileDownload, "Export to Excel", "Everything: transactions, accounts, opening balances and investments. Keep it as a backup.") {
                        exporter(vm.exportFileName())
                    }
                }
            }
            item {
                SectionCard(title = "Appearance") {
                    ThemePicker(colors, vm::setColors)
                    Spacer(Modifier.height(12.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { i, m ->
                            SegmentedButton(
                                theme == m, { vm.setTheme(m) }, SegmentedButtonDefaults.itemShape(i, 3), enabled = !colors.darkOnly,
                            ) {
                                Text(m.name.lowercase().replaceFirstChar(Char::uppercase))
                            }
                        }
                    }
                    if (colors.darkOnly) Text(
                        "${colors.label} is always dark",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    NavRow("Currency", currency) { editCurrency = true }
                }
            }
            item {
                SectionCard(title = "Privacy") {
                    ListItem(
                        headlineContent = { Text("Hide amounts") },
                        supportingContent = { Text("Shows asterisks in place of your total, your balances, the month's totals and your investments. Your default expense account's balance, single transactions, budgets and Stats stay visible, except the net worth chart, the pillars and the pillars line in the daily reminder.") },
                        trailingContent = { Switch(amountsHidden, vm::setAmountsHidden) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
            item {
                SectionCard(title = "Month recap") {
                    ListItem(
                        headlineContent = { Text("Recap on the 1st") },
                        supportingContent = { Text("Opens on the 1st to show how the month just ended went.") },
                        trailingContent = { Switch(recapOn, vm::setMonthRecap) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    // No choice shown before it is known, so "None" never flashes before the category.
                    if (recapOn) NavRow("Rent", if (!rentKnown) "" else rent?.name ?: "None: rent counts too") { pickRent = true }
                    // Last month's recap, also once seen or with the switch off; nothing to show says so, once known.
                    val last = lastRecap
                    if (last != null) {
                        NavRow("Show last month's recap", last.month.format(LONG_MONTH).replaceFirstChar(Char::uppercase), onRecap)
                    } else if (lastRecapKnown) {
                        ListItem(
                            headlineContent = { Text("Show last month's recap") },
                            supportingContent = { Text("Nothing to show for last month.") },
                            colors = ListItemDefaults.colors(
                                containerColor = Color.Transparent,
                                headlineColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
            if (Features.pillars) item {
                SectionCard(title = "Pillars") {
                    ListItem(
                        headlineContent = { Text("Four pillars") },
                        supportingContent = {
                            Text(
                                "Sort your money into liquidity, an emergency fund, planned expenses and long-term investments, " +
                                    "as Paolo Coletti suggests. Off: Stats has no Pillars page.",
                            )
                        },
                        trailingContent = { Switch(pillarsOn, vm::setPillars) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    if (pillarsOn) ListItem(
                        headlineContent = { Text("Pillars in the daily reminder") },
                        supportingContent = { Text("Adds a line when a pillar is out of its range. Needs the daily reminder.") },
                        trailingContent = { Switch(pillarAlerts, vm::setPillarAlerts) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    if (pillarsOn) NavRow("Targets and choices", "Monthly spending, targets and margins", onPillars)
                }
            }
            item {
                SectionCard {
                    ListItem(
                        headlineContent = { Text("Vibration") },
                        supportingContent = { Text("A light tap under the keypad's keys, on Save and when you change a choice.") },
                        trailingContent = { Switch(vibration, vm::setVibration) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
            item {
                SectionCard {
                    // One row: the switch turns the reminder on and off, and a tap anywhere else on it, while it is on, changes the time.
                    ListItem(
                        headlineContent = { Text("Daily reminder") },
                        supportingContent = {
                            Text(
                                if (reminder) "Asks every day at ${clockText(reminderMinutes)} if you recorded the day's expenses. Tap to change the time."
                                else "Off",
                            )
                        },
                        trailingContent = {
                            Switch(
                                reminder,
                                { on ->
                                    vm.setReminder(on)
                                    // Undispatched, so Android asks within the tap as before; iOS has to wait for the answer.
                                    if (on) scope.launch(start = CoroutineStart.UNDISPATCHED) { if (!notifications.allowed()) notifications.ask() }
                                },
                                // The row around it is a button of its own, so a screen reader needs the switch named.
                                modifier = Modifier.semantics { contentDescription = "Daily reminder" },
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clip(MaterialTheme.shapes.medium)
                            .clickable(enabled = reminder, onClickLabel = "Change the time") { pickReminderTime = true },
                    )
                    // On but blocked: the switch keeps the choice, and this says why nothing arrives and where to fix it.
                    if (blocked) {
                        Text(
                            notifications.blocked,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        // The button's own padding lines its word up with the line above.
                        TextButton(onClick = notifications.openSettings, modifier = Modifier.padding(start = 4.dp)) { Text("Open Settings") }
                    } else if (late) {
                        // It still comes, so this stays quiet: a plain line, and where to put the reminder back on time.
                        Text(
                            "May arrive up to an hour late.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        TextButton(onClick = notifications.allowExact, modifier = Modifier.padding(start = 4.dp)) { Text("Allow exact time") }
                    }
                }
            }
            item {
                SectionCard {
                    ActionRow(Icons.Outlined.DeleteForever, "Erase all data", "Removes every account, category and transaction") { confirmErase = true }
                }
            }
            item {
                Text(
                    "Tasca ${platform.version} · no ads, no tracking, no account. Your data stays on this phone: export to Excel to back it up.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Erase everything?") },
            text = { Text("This cannot be undone. Export to Excel first if you want a backup.") },
            confirmButton = { TextButton(onClick = { vm.eraseAll(); confirmErase = false }) { Text("Erase", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
        )
    }
    pickDefault?.let { kind ->
        AlertDialog(
            onDismissRequest = { pickDefault = null },
            title = { Text(if (kind == TxnKind.INCOME) "New income goes to" else "New expenses go to") },
            text = {
                // Many accounts don't fit at large text.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    balances.filter { !it.deleted }.forEach { a ->
                        ListItem(
                            headlineContent = { Text(a.name) },
                            trailingContent = { if (a.id == vm.defaultAccount(kind)) Icon(Icons.Outlined.Check, null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable {
                                vm.setDefaultAccount(kind, a.id)
                                pickDefault = null
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickDefault = null }) { Text("Cancel") } },
        )
    }

    if (pickRent) {
        AlertDialog(
            onDismissRequest = { pickRent = false },
            title = { Text("Rent") },
            text = {
                // 15 categories or more don't fit at large text.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "The recap leaves this category out, so a month isn't judged by when the rent was paid.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
                    )
                    val choices: List<Pair<String, RentChoice>> = categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.name to RentChoice.Picked(it.id) } +
                        ("None" to RentChoice.NoRent)
                    choices.forEach { (name, choice) ->
                        val chosen = if (choice is RentChoice.Picked) rent?.id == choice.categoryId else rent == null
                        ListItem(
                            headlineContent = { Text(name) },
                            trailingContent = { if (chosen) Icon(Icons.Outlined.Check, null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable {
                                vm.setRentChoice(choice)
                                pickRent = false
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickRent = false }) { Text("Cancel") } },
        )
    }

    if (pickReminderTime) {
        val time = rememberTimePickerState(initialHour = reminderMinutes / 60, initialMinute = reminderMinutes % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickReminderTime = false },
            title = { Text("Reminder time") },
            text = { TimeInput(time) },
            confirmButton = { TextButton(onClick = { vm.setReminderMinutes(time.hour * 60 + time.minute); pickReminderTime = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { pickReminderTime = false }) { Text("Cancel") } },
        )
    }
    if (editCurrency) {
        var code by rememberSaveable { mutableStateOf(currency) }
        AlertDialog(
            onDismissRequest = { editCurrency = false },
            title = { Text("Currency") },
            text = {
                Column {
                    OutlinedTextField(code, { code = it.uppercase().take(3) }, singleLine = true, label = { Text("ISO code, e.g. EUR, USD, CHF") })
                    Text("Only changes how amounts are shown.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { vm.setCurrency(code); editCurrency = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editCurrency = false }) { Text("Cancel") } },
        )
    }
}

/** Each colour theme as a swatch of its background and accent, three to a row. */
@Composable
private fun ThemePicker(selected: ColorTheme, onPick: (ColorTheme) -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        availableColorThemes().chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { t ->
                    val look = t.scheme(dark)
                    val ring = if (t == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                            .selectable(t == selected, role = Role.RadioButton) { onPick(t) }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(48.dp).border(if (t == selected) 3.dp else 1.dp, ring, CircleShape).padding(4.dp)
                                .clip(CircleShape).background(look.background),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(18.dp).clip(CircleShape).background(look.primary))
                        }
                        Text(
                            t.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp),
                            fontWeight = if (t == selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
    )
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StylePicker(icon: String, color: Int, onIcon: (String) -> Unit, onColor: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Colour", style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Palette.names.forEach { (c, name) ->
                StyleChoice(name, c == color, { onColor(c) }) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                            .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                    )
                }
            }
        }
        Text("Icon", style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AppIcons.all.forEach { (k, i) ->
                StyleChoice(i.name, k == icon, { onIcon(k) }) { IconBubble(k, Color(color), 36.dp, selected = k == icon) }
            }
        }
    }
}

/**
 * A colour or an icon of [StylePicker], which a screen reader calls [name]. Smaller than 48 dp, it still takes touches
 * up to 48 dp across: Compose widens a touch target to its minimum size, and in the gaps the nearest choice wins.
 */
@Composable
private fun StyleChoice(name: String, selected: Boolean, onClick: () -> Unit, look: @Composable () -> Unit) {
    Box(Modifier.clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name }) {
        look()
    }
}

/** The id the category dialog opens on for a category not saved yet. */
private const val NEW_CATEGORY = 0L

/** What trades book into a category with [role], told in its edit dialog: the role can't be seen anywhere else. */
private fun tradeNote(role: TradeRole) = when (role) {
    TradeRole.FEES -> "Trades book their fees here."
    TradeRole.TAX -> "Trades book the tax on their gains here."
    TradeRole.LOSSES -> "Trades book their losses here."
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoriesScreen(vm: AppViewModel, onBack: () -> Unit) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    // The kind shown and the category being edited, by id, survive rotation and Android closing the app in the background.
    var kind by rememberSaveable { mutableStateOf(CategoryKind.EXPENSE) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editing = editingId?.let { id ->
        if (id == NEW_CATEGORY) Defaults.category("", kind, categories.size).copy(icon = "category") else categories.firstOrNull { it.id == id }
    }
    var deleting by remember { mutableStateOf<Pair<Category, CategoryUsage>?>(null) }
    val scope = rememberCoroutineScope()

    SubScreen("Categories", onBack, actions = {
        IconButton(onClick = { editingId = NEW_CATEGORY }) { Icon(Icons.Outlined.Add, "Add category") }
    }) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(CategoryKind.EXPENSE to "Expenses", CategoryKind.INCOME to "Income").forEachIndexed { i, (k, l) ->
                    SegmentedButton(kind == k, { kind = k }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                }
            }
            Spacer(Modifier.height(12.dp))
            FlowRow(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.filter { it.kind == kind }.forEach { c -> CategoryTile(c) { editingId = c.id } }
            }
        }
    }

    editing?.let { c ->
        var name by rememberSaveable(c.id) { mutableStateOf(c.name) }
        var icon by rememberSaveable(c.id) { mutableStateOf(c.icon) }
        var color by rememberSaveable(c.id) { mutableStateOf(c.color) }
        // Said here, as the view model would refuse it, so the dialog stays open with the icon and colour picked.
        val taken = categories.any { it.id != c.id && it.kind == c.kind && it.name.equals(name.trim(), ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { editingId = null },
            title = { Text(if (c.id == NEW_CATEGORY) "New category" else "Edit category") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name, { name = it }, label = { Text("Name") }, singleLine = true, isError = taken,
                        supportingText = if (taken) { { Text("A category called ${name.trim()} already exists") } } else null,
                    )
                    c.trade?.let {
                        Text(tradeNote(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StylePicker(icon, color, { icon = it }, { color = it })
                    if (c.id != NEW_CATEGORY) TextButton(onClick = {
                        scope.launch { deleting = c to vm.categoryUsage(c.id); editingId = null }
                    }) { Text("Delete category", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !taken, onClick = { vm.saveCategory(c.copy(name = name.trim(), icon = icon, color = color)); editingId = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingId = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { (c, used) ->
        var target by remember(c) { mutableStateOf<Long?>(null) }
        val others = categories.filter { it.kind == c.kind && it.id != c.id }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${c.name}?") },
            text = {
                // Many categories don't fit at large text.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (used.txns == 0) Text("No transactions use it.")
                    else if (others.isEmpty()) {
                        Text(
                            if (used.txns == 1) "Add another category first: its transaction needs one to move to."
                            else "Add another category first: its ${used.txns} transactions need one to move to.",
                        )
                    } else {
                        Text(if (used.txns == 1) "1 transaction uses it. Move it to:" else "${used.txns} transactions use it. Move them to:")
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            others.forEach { o -> FilterChip(target == o.id, { target = o.id }, label = { Text(o.name) }) }
                        }
                    }
                    if (used.recurring > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (used.recurring == 1) "Its regular payment will be deleted too."
                            else "Its ${used.recurring} regular payments will be deleted too.",
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = used.txns == 0 || target != null, onClick = { vm.deleteCategory(c.id, target); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
