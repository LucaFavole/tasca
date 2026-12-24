package app.tasca.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.domain.Money
import app.tasca.domain.MonthRecap
import app.tasca.domain.Pillar
import app.tasca.domain.PillarTargets
import app.tasca.domain.Spending
import app.tasca.domain.Target
import app.tasca.ui.AppViewModel
import app.tasca.ui.ShowAmounts
import app.tasca.ui.count
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.SegmentLabel
import app.tasca.ui.title
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import app.tasca.domain.HoldingKind
import app.tasca.domain.PillarSource
import app.tasca.domain.Pillars
import app.tasca.ui.Placed
import app.tasca.ui.name
import app.tasca.ui.whereEachCounts
import kotlin.math.roundToInt

/**
 * What the pillars aim at: the monthly spending the targets use, from the expenses or typed, and each of the first
 * three pillars' target and margin. Then where each account and holding counts, sorted by itself or chosen by hand,
 * and Reset to automatic. It opens from "Targets and choices" on the Pillars page and in Settings. Like every screen
 * opened to change something, it shows amounts while they are hidden elsewhere.
 */
@Composable
internal fun PillarsSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val targets by vm.pillarTargets.collectAsStateWithLifecycle()
    val typed by vm.pillarSpending.collectAsStateWithLifecycle()
    val result by vm.pillars.collectAsStateWithLifecycle()
    val known by vm.pillarsKnown.state.collectAsStateWithLifecycle()
    var spending by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pillar?>(null) }
    var choosing by remember { mutableStateOf<PillarSource?>(null) }
    var resetting by remember { mutableStateOf(false) }
    ShowAmounts {
        SubScreen("Targets and choices", onBack) {
            LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    SectionCard(title = "Monthly spending") {
                        // Nothing about the expenses until they are read, so "once there are 3 full months" never flashes.
                        NavRow("What the targets use", if (typed == null && !known) "" else spendingLabel(typed, result?.spending)) { spending = true }
                        Quiet("The middle of your last months of expenses, rent averaged in, unless you type your own.")
                    }
                }
                item {
                    SectionCard(title = "Targets") {
                        PillarTargets.TARGETED.forEach { p -> NavRow(p.title, targetLabel(targets, p, result?.spending?.cents)) { editing = p } }
                        Quiet("A pillar counts as in range while it's within its margin of the target, above or below.")
                    }
                }
                result?.let { r ->
                    item {
                        SectionCard(title = "Where each one counts") {
                            // The accounts with no cash that keep a pillar are listed too, so their choice can be undone.
                            whereEachCounts(r, withWaiting = true).forEach { row -> Choice(row, vm) { choosing = it } }
                        }
                    }
                }
                item {
                    SectionCard {
                        NavRow("Reset to automatic", "Every account, holding and fund sorts itself again, and the spending comes from your expenses") {
                            resetting = true
                        }
                    }
                }
            }
        }
        choosing?.let { c ->
            val account = (c as? PillarSource.Cash)?.accountId
            val held = result?.let { r -> r.sources.map { it.source } + r.leftOut }.orEmpty()
            val investments = account != null && held.any { it is PillarSource.Held && it.accountId == account }
            ChoiceDialog(c, holdsInvestments = investments, vm, onDismiss = { choosing = null })
        }
        if (resetting) AlertDialog(
            onDismissRequest = { resetting = false },
            title = { Text("Reset to automatic?") },
            text = { Text("Every account, holding and fund goes back to sorting itself, and the monthly spending to your expenses'. Targets and margins stay.") },
            confirmButton = { TextButton(onClick = { vm.resetPillarChoices(); resetting = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text("Cancel") } },
        )
        if (spending) SpendingDialog(typed, onDismiss = { spending = false }) { vm.setPillarSpending(it); spending = false }
        editing?.let { p -> TargetDialog(p, targets, result?.spending?.cents, onDismiss = { editing = null }) { vm.setPillarTargets(it); editing = null } }
    }
}

/**
 * Whether the user chose where [source] counts, or whether it is cash: shown as "Set by you" rather than "Auto". Read
 * from what is stored, so an account at or below zero still shows the pillar it keeps.
 */
private fun setByYou(source: PillarSource) = source.choice != null || (source as? PillarSource.Held)?.kind?.chosen == true

/** One account or holding: where it counts and why, Auto or Set by you, and Back to automatic when set. A tap changes it. */
@Composable
private fun Choice(row: Placed, vm: AppViewModel, onChoose: (PillarSource) -> Unit) {
    val source = row.source
    val set = setByYou(source)
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = "Choose where it counts") { onChoose(source) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(source.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (set) "Set by you" else "Auto",
                style = MaterialTheme.typography.labelMedium,
                color = if (set) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(row.place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(row.why, style = MaterialTheme.typography.bodyMedium)
        if (set) {
            TextButton(onClick = { backToAutomatic(source, vm) }, Modifier.semantics { contentDescription = "${source.name}: back to automatic" }) {
                Text("Back to automatic")
            }
        }
    }
}

/** Lets [source] sort itself again: its pillar, and for a holding whether its fund is cash. */
private fun backToAutomatic(source: PillarSource, vm: AppViewModel) {
    when (source) {
        is PillarSource.Cash -> vm.setAccountPillar(source.accountId, null)
        is PillarSource.Held -> {
            vm.setHoldingPillar(source.holdingId, null)
            vm.setCashLike(source.symbol, null)
        }
    }
}

/**
 * Where [source] counts: Auto, a pillar or Leave out; and for a holding whether its fund is cash, for every account
 * that holds it. An account's cash goes in the first three pillars only, and only while it is above zero: at or
 * below zero, it can only sort itself or be left out. Leaving out an account that [holdsInvestments] leaves them out
 * too.
 */
@Composable
private fun ChoiceDialog(source: PillarSource, holdsInvestments: Boolean, vm: AppViewModel, onDismiss: () -> Unit) {
    val held = source as? PillarSource.Held
    // As stored: null sorts itself, 0 leaves it out, else the pillar's number.
    val now = source.choice
    var pillar by remember { mutableStateOf(now) }
    val nowCash = held?.kind?.takeIf { it.chosen }?.let { it.kind == HoldingKind.Kind.CASH_LIKE }
    var cash by remember { mutableStateOf(nowCash) }
    val placeable = held != null || source.cents > 0
    val options = listOf<Pair<Int?, String>>(null to "Auto") +
        Pillar.entries.filter { placeable && (held != null || it != Pillar.LONG_TERM) }.map { Pillars.number(it) to it.title } +
        (Pillars.LEAVE_OUT to "Leave out")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(source.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(pillar == value, role = Role.RadioButton) { pillar = value }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(pillar == value, onClick = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            if (value == Pillars.LEAVE_OUT && holdsInvestments) {
                                Text("Leaves out its investments too", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (!placeable) {
                    Text(
                        "Only money above zero can go in a pillar.", Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (held != null) {
                    Text(
                        "Counted as cash, for every account holding it", Modifier.padding(top = 12.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val answers = listOf<Pair<Boolean?, String>>(null to "Auto", true to "Yes", false to "No")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        answers.forEachIndexed { i, (value, label) ->
                            SegmentedButton(cash == value, { cash = value }, SegmentedButtonDefaults.itemShape(i, answers.size)) { SegmentLabel(label, cash == value) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (source) {
                    is PillarSource.Cash -> if (pillar != now) vm.setAccountPillar(source.accountId, pillar)
                    is PillarSource.Held -> {
                        if (pillar != now) vm.setHoldingPillar(source.holdingId, pillar)
                        if (cash != nowCash) vm.setCashLike(source.symbol, cash)
                    }
                }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Quiet(text: String) {
    Text(
        text, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The monthly spending's row: the amount [typed], else the one [fromExpenses] gives, else why there is none yet. */
internal fun spendingLabel(typed: Long?, fromExpenses: Spending?): String = when {
    typed != null -> "${Money.format(typed, true)}, as you typed it"
    fromExpenses != null && !fromExpenses.typed -> "${Money.format(fromExpenses.cents, true)}, from your expenses"
    else -> "From your expenses, once there are ${MonthRecap.MIN_USUAL_MONTHS} full months"
}

/**
 * A pillar's row: its target and margin, months with what they come to at the monthly [spending] when there is one,
 * such as "3 months · 5.850 € · ±10%".
 */
internal fun targetLabel(targets: PillarTargets, pillar: Pillar, spending: Long?): String {
    val target = when (val t = targets.of(pillar)) {
        is Target.Months -> count(t.months, "month") + (spending?.let { " · " + Money.format(it * t.months, true) } ?: "")
        is Target.Amount -> Money.format(t.cents, true)
        Target.Goals -> "Your goals"
        null -> ""
    }
    return "$target · ±${targets.margin(pillar)}%"
}

/** [cents] as a person types it, "2500" or "2500,5", for a field that starts from it. */
private fun typedText(cents: Long?): String = cents?.let { Money.plain(it).replace('.', ',') }.orEmpty()

/**
 * The typed monthly spending; left empty, the targets go back to the one from the expenses. [Money.parse] reads what
 * is typed, "2.500" as 2.500 €, as the keypad does.
 */
@Composable
private fun SpendingDialog(typed: Long?, onDismiss: () -> Unit, onSave: (Long?) -> Unit) {
    var text by remember { mutableStateOf(typedText(typed)) }
    val cents = Money.parse(text.trim())
    val ok = text.isBlank() || cents != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Monthly spending") },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text("A month, in ${Money.symbol()}") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = !ok,
                supportingText = { Text(if (ok) "Leave it empty to use your expenses." else "Type an amount above zero, or leave it empty.") },
            )
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onSave(if (text.isBlank()) null else cents) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * [pillar]'s target and margin. Liquidity and the emergency fund aim at months of spending or an amount, Planned
 * expenses at the goals or an amount; the months stay within what [PillarTargets.allows], and come to an amount at
 * the monthly [spending] when there is one.
 */
@Composable
private fun TargetDialog(pillar: Pillar, targets: PillarTargets, spending: Long?, onDismiss: () -> Unit, onSave: (PillarTargets) -> Unit) {
    val current = targets.of(pillar)!!
    val monthsRange = PillarTargets.monthsRange(pillar) ?: 1..12
    var amountKind by remember { mutableStateOf(current is Target.Amount) }
    var months by remember { mutableIntStateOf((current as? Target.Months ?: PillarTargets().of(pillar) as? Target.Months)?.months ?: monthsRange.first) }
    var amount by remember { mutableStateOf(typedText((current as? Target.Amount)?.cents)) }
    var margin by remember { mutableFloatStateOf(targets.margin(pillar).toFloat()) }
    val cents = Money.parse(amount.trim())
    val target: Target? = when {
        amountKind -> cents?.let(Target::Amount)
        pillar == Pillar.PLANNED -> Target.Goals
        else -> Target.Months(months)
    }
    val ok = target != null && PillarTargets.allows(pillar, target)
    // Red only once something is typed that isn't an amount.
    val wrong = amountKind && amount.isNotBlank() && cents == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pillar.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val kinds = listOf(if (pillar == Pillar.PLANNED) "Your goals" else "Months", "An amount")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    kinds.forEachIndexed { i, label ->
                        SegmentedButton(amountKind == (i == 1), { amountKind = i == 1 }, SegmentedButtonDefaults.itemShape(i, kinds.size)) {
                            SegmentLabel(label, amountKind == (i == 1))
                        }
                    }
                }
                when {
                    amountKind -> OutlinedTextField(
                        amount, { amount = it }, label = { Text("Target, in ${Money.symbol()}") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = wrong,
                        supportingText = { if (wrong) Text("Type an amount above zero") },
                    )
                    pillar == Pillar.PLANNED -> Text(
                        "What your goals due within 10 years add up to.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { months-- }, enabled = months > monthsRange.first) { Icon(Icons.Outlined.Remove, "Fewer months") }
                            // Announced as it changes, so − and + say the new number of months.
                            Text(
                                "${count(months, "month")} of spending", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            IconButton(onClick = { months++ }, enabled = months < monthsRange.last) { Icon(Icons.Outlined.Add, "More months") }
                        }
                        if (spending != null) Text(
                            "= ${Money.format(spending * months, true)}", Modifier.padding(start = 48.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val percent = margin.roundToInt()
                Text("In range within ±$percent%", style = MaterialTheme.typography.bodyLarge)
                Slider(
                    margin, { margin = (it / 5).roundToInt() * 5f }, valueRange = 0f..PillarTargets.MAX_MARGIN.toFloat(),
                    steps = PillarTargets.MAX_MARGIN / 5 - 1,
                    // Read as the margin it is, not as how far along the slider.
                    modifier = Modifier.semantics {
                        contentDescription = "Margin"
                        stateDescription = "$percent percent"
                    },
                )
            }
        },
        // The view model keeps the targets valid; this only builds them.
        confirmButton = { TextButton(enabled = ok, onClick = { onSave(targets.with(pillar, target!!, margin.roundToInt())) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
