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
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.SegmentLabel
import app.tasca.ui.title
import kotlin.math.roundToInt

/**
 * What the pillars aim at: the monthly spending the targets use, from the expenses or typed, and each of the first
 * three pillars' target and margin. It opens from "Targets and choices" on the Pillars page and in Settings. Like
 * every screen opened to change something, it shows amounts while they are hidden elsewhere.
 */
@Composable
internal fun PillarsSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val targets by vm.pillarTargets.collectAsStateWithLifecycle()
    val typed by vm.pillarSpending.collectAsStateWithLifecycle()
    val result by vm.pillars.collectAsStateWithLifecycle()
    val known by vm.pillarsKnown.state.collectAsStateWithLifecycle()
    var spending by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pillar?>(null) }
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
            }
        }
        if (spending) SpendingDialog(typed, onDismiss = { spending = false }) { vm.setPillarSpending(it); spending = false }
        editing?.let { p -> TargetDialog(p, targets, result?.spending?.cents, onDismiss = { editing = null }) { vm.setPillarTargets(it); editing = null } }
    }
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
        is Target.Months -> "${t.months} months" + (spending?.let { " · " + Money.format(it * t.months, true) } ?: "")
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
                                "$months months of spending", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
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
