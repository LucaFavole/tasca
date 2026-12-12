package app.tasca.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tasca.domain.MonthRecap
import app.tasca.domain.Pillar
import app.tasca.domain.PillarSource
import app.tasca.domain.PillarStatus
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsResult
import app.tasca.domain.HoldingKind
import app.tasca.domain.SourceShare
import app.tasca.domain.Target
import app.tasca.ui.AmountsText
import app.tasca.ui.AppViewModel
import app.tasca.ui.PLANNED_HINT
import app.tasca.ui.coveredLine
import app.tasca.ui.goalLine
import app.tasca.ui.plannedBy
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.filledBy
import app.tasca.ui.howItFills
import app.tasca.ui.idleLine
import app.tasca.ui.leftOutLine
import app.tasca.ui.whereEachCounts
import app.tasca.ui.legend
import app.tasca.ui.money
import app.tasca.ui.name
import app.tasca.ui.nextSavings
import app.tasca.ui.pendingLine
import app.tasca.ui.percentOf
import app.tasca.ui.pillarWarnings
import app.tasca.ui.reason
import app.tasca.ui.sharesLine
import app.tasca.ui.sharesSpoken
import app.tasca.ui.splitLine
import app.tasca.ui.statusLine
import app.tasca.ui.targetsBasis
import app.tasca.ui.warningWaits
import app.tasca.ui.title
import app.tasca.ui.components.EmptyHint
import app.tasca.ui.components.ScrollingSheet
import app.tasca.ui.components.SectionCard
import app.tasca.ui.components.ShareBar
import app.tasca.ui.components.SideBySideOrStacked
import app.tasca.ui.components.chartColors
import app.tasca.ui.components.noDataGrey
import app.tasca.ui.theme.LocalMoneyColors

/**
 * Coletti's four pillars: where the money is, what needs a look, a card per pillar that opens what fills it, the cash
 * left idle, and where each account and holding counts and why. While amounts are hidden it shows shares only. The
 * pillars are worked out only while this page shows.
 */
@Composable
internal fun PillarsPage(vm: AppViewModel, listPadding: PaddingValues, onSettings: () -> Unit, onGoals: (adding: Boolean) -> Unit) {
    val result by vm.pillars.collectAsStateWithLifecycle()
    val known by vm.pillarsKnown.state.collectAsStateWithLifecycle()
    val hidden = LocalAmountsHidden.current
    // The pillar whose sources the sheet shows; Opened(null) is idle cash.
    var opened by remember { mutableStateOf<Opened?>(null) }
    val r = result
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (r == null) return@LazyColumn
        if (r.sources.isEmpty()) {
            if (known) item { EmptyHint("Nothing to sort yet: an account's balance or an investment shows here, in its pillar.") }
            return@LazyColumn
        }
        item { Summary(r, hidden, onSettings) }
        pillarWarnings(r, hidden).forEach { item { Warning(it) } }
        if (r.pending.isNotEmpty()) item { Pending(r, vm::setCashLike) }
        Pillar.entries.forEach { p -> item(p.name) { PillarCard(r, p, hidden, onGoals) { opened = Opened(p) } } }
        if (r.idleCents > 0) item { IdleCard(r, hidden) { opened = Opened(null) } }
        item { WhereEachCounts(r) }
    }
    val o = opened
    if (o != null && r != null) FillsSheet(r, o.pillar, hidden) { opened = null }
}

/** What the sheet over the page shows: what fills [pillar], or idle cash when it is null. */
private class Opened(val pillar: Pillar?)

/** The colour of a pillar, from the chart colours in an order that keeps neighbours apart for colour-blind eyes too. */
@Composable
internal fun pillarColor(p: Pillar?): Color = if (p == null) {
    noDataGrey(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.onSurfaceVariant)
} else {
    chartColors()[p.chartColor]
}

/** Which of [chartColors] is a pillar's. */
internal val Pillar.chartColor: Int
    get() = when (this) {
        Pillar.LIQUIDITY -> 0
        Pillar.EMERGENCY -> 2
        Pillar.PLANNED -> 3
        Pillar.LONG_TERM -> 6
    }

/**
 * Black or white, whichever stands out more on [disc]. The better of the two always reaches 4.5:1, the contrast small
 * text needs: white on the chart's teal or amber wouldn't.
 */
internal fun inkOn(disc: Color): Color = if ((disc.luminance() + 0.05f) * (disc.luminance() + 0.05f) > 1.05f * 0.05f) Color.Black else Color.White

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Summary(r: PillarsResult, hidden: Boolean, onSettings: () -> Unit) {
    SectionCard(
        title = "Your money in pillars",
        action = { if (!hidden) AmountsText(money(r.totalCents, true), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
    ) {
        SharesBar(r)
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Pillar.entries.forEach { Key(pillarColor(it), it.legend) }
            if (r.idleCents > 0) Key(pillarColor(null), "Idle")
        }
        Spacer(Modifier.height(10.dp))
        if (hidden) Text(sharesLine(r), style = MaterialTheme.typography.bodyMedium)
        Text(targetsBasis(r, hidden), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        leftOutLine(r, hidden)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        nextSavings(r, hidden)?.let {
            Spacer(Modifier.height(6.dp))
            AmountsText(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        // Not a gear: Stats' own opens the app's Settings.
        TextButton(onClick = onSettings, Modifier.padding(top = 4.dp)) { Text("Targets and choices") }
    }
}

/** One bar split into the four pillars and idle cash, by their shares of the total; a screen reader hears the shares. */
@Composable
private fun SharesBar(r: PillarsResult) {
    val parts = (Pillar.entries.map { r.amount(it) } + r.idleCents).map { it.coerceAtLeast(0).toFloat() }
    val colors = Pillar.entries.map { pillarColor(it) } + pillarColor(null)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val spoken = sharesSpoken(r)
    Canvas(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).semantics { contentDescription = spoken }) {
        drawRect(track)
        val total = parts.sum()
        if (total <= 0f) return@Canvas
        var x = 0f
        parts.forEachIndexed { i, part ->
            val w = size.width * part / total
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - x - w else x
            if (w > 0f) drawRect(colors[i], Offset(left, 0f), Size(w, size.height))
            x += w
        }
    }
}

@Composable
private fun Key(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Warning(text: String) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = pillarColor(Pillar.PLANNED).copy(alpha = 0.16f)) {
        AmountsText(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** The holdings that may be money market funds: why, what would settle it, and the warning that waits for them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pending(r: PillarsResult, onAnswer: (symbol: String, cash: Boolean) -> Unit) {
    SectionCard(title = "May be cash") {
        r.pendingFunds.forEachIndexed { i, h ->
            Column(Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 12.dp)) {
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Text(h.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(pendingLine(h), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // The answer is kept on the fund, for every account holding it. A screen reader hears which fund each is for.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onAnswer(h.symbol, true) }, Modifier.semantics { contentDescription = "${h.name}: it's cash" }) {
                        Text("It's cash")
                    }
                    TextButton(onClick = { onAnswer(h.symbol, false) }, Modifier.semantics { contentDescription = "${h.name}: it isn't cash" }) {
                        Text("It isn't")
                    }
                }
            }
        }
        warningWaits(r)?.let { Text(it, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

/**
 * A pillar: its number, name and what fills it, its amount against its target, a bar and how far it is from full. A
 * tap opens what fills it, except on Planned expenses, where it opens the goals ([onGoals]), its goals listed under it
 * with how much of each it holds, and What fills it has a button of its own.
 */
@Composable
private fun PillarCard(r: PillarsResult, pillar: Pillar, hidden: Boolean, onGoals: (adding: Boolean) -> Unit, onOpen: () -> Unit) {
    val color = pillarColor(pillar)
    val amount = r.amount(pillar)
    val planned = pillar == Pillar.PLANNED
    // Planned expenses has a target once there are goals or one is typed.
    val target = r.targets[pillar]?.takeIf { !planned || it > 0 }
    val months = r.months[pillar]
    val share = r.percents()[pillar.ordinal]
    val (figure, under) = when {
        pillar == Pillar.LONG_TERM -> if (hidden) "$share%" to "of what you have" else money(amount, true) to "what is left"
        planned && target == null -> (if (hidden) null else money(amount, true)) to null
        target == null -> (if (hidden) null else money(amount, true)) to "no target yet"
        // A target typed as an amount has no months to say.
        hidden -> "${percentOf(amount, target)}%" to when {
            months != null -> "of $months months"
            planned && r.chosen.planned is Target.Goals -> "of the goals"
            else -> "of its target"
        }
        else -> money(amount, true) to "of ${money(target, true)}" + if (months != null) " · $months months" else ""
    }
    val tap = if (planned) Modifier.clickable(onClickLabel = "See your goals") { onGoals(false) } else Modifier.clickable(onClickLabel = "See what fills it", onClick = onOpen)
    SectionCard(Modifier.clip(MaterialTheme.shapes.large).then(tap)) {
        Row {
            Number(pillar.ordinal + 1, color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                SideBySideOrStacked(
                    first = {
                        Column(horizontalAlignment = Alignment.End) {
                            if (figure != null) AmountsText(figure, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                            if (under != null) AmountsText(under, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
                        }
                    },
                    separator = { Spacer(Modifier.width(12.dp)) },
                    second = {},
                    stackedAlignment = Alignment.End,
                    lead = {
                        Column {
                            Text(pillar.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            val by = if (planned) plannedBy(r, hidden)
                            else filledBy(r, pillar, hidden) ?: if (pillar == Pillar.LONG_TERM) "Nothing invested yet" else "Nothing yet"
                            Text(by, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
                Spacer(Modifier.height(10.dp))
                ShareBar(
                    when {
                        pillar == Pillar.LONG_TERM -> share / 100f
                        target == null || target <= 0 -> 0f
                        else -> (amount.toFloat() / target).coerceAtMost(1f)
                    },
                    color,
                )
                Spacer(Modifier.height(8.dp))
                Status(r, pillar, amount, target, hidden)
                if (planned) PlannedGoals(r, hidden, onAdd = { onGoals(true) }, onFills = onOpen)
            }
        }
    }
}

/**
 * Under Planned expenses: each goal it covers, in order, with how much of it it holds, and What fills it while it holds
 * anything. With no goals to cover, while they are its target, what it is for and a button to add one.
 */
@Composable
private fun PlannedGoals(r: PillarsResult, hidden: Boolean, onAdd: () -> Unit, onFills: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    if (r.goals.isEmpty() && r.chosen.planned is Target.Goals) {
        Text(PLANNED_HINT, style = MaterialTheme.typography.bodyMedium, color = quiet)
        TextButton(onClick = onAdd) { Text("Add a goal") }
    }
    r.goals.forEachIndexed { i, c ->
        SideBySideOrStacked(
            lead = { Text(goalLine(i + 1, c.goal), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium) },
            first = { AmountsText(coveredLine(c, hidden), style = MaterialTheme.typography.bodyMedium, color = quiet, textAlign = TextAlign.End) },
            separator = {},
            second = {},
            stackedAlignment = Alignment.End,
            modifier = Modifier.padding(top = if (i == 0) 8.dp else 4.dp).semantics(mergeDescendants = true) {},
        )
    }
    if (r.amount(Pillar.PLANNED) > 0) TextButton(onClick = onFills) { Text("What fills it") }
}

/**
 * A pillar's number in a disc of its colour. The digit keeps its size at the phone's large text sizes, as the disc
 * does, so it never spills out of it: the pillar's name beside it grows, and says the same to a screen reader.
 */
@Composable
private fun Number(n: Int, color: Color) {
    val digit = with(LocalDensity.current) { 18.dp.toSp() }
    Box(Modifier.size(36.dp).clip(CircleShape).background(color).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Text("$n", color = inkOn(color), fontSize = digit, lineHeight = digit, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Where a pillar stands: full or in range within its margin, else how far under or over its target; for a pillar
 * without a target to fill, what it is for.
 */
@Composable
private fun Status(r: PillarsResult, pillar: Pillar, amount: Long, target: Long?, hidden: Boolean) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        // With no goals, what it is for comes with the button to add one.
        pillar == Pillar.PLANNED && target == null -> Unit
        pillar == Pillar.LONG_TERM -> Text(
            if (amount > 0) "Not needed for 10 years or more" else "Nothing invested yet",
            style = MaterialTheme.typography.bodyMedium, color = quiet,
        )
        target == null -> Text("Needs ${MonthRecap.MIN_USUAL_MONTHS} full months of expenses", style = MaterialTheme.typography.bodyMedium, color = quiet)
        else -> {
            val line = statusLine(r, pillar, hidden).orEmpty()
            when (r.status(pillar)) {
                // Saving towards goals is no shortfall, so their "to go" is in the quiet colour.
                is PillarStatus.Under -> Text(
                    line, style = MaterialTheme.typography.labelLarge,
                    color = if (pillar == Pillar.PLANNED && r.chosen.planned is Target.Goals) quiet else LocalMoneyColors.current.expense,
                )
                is PillarStatus.Over -> Text(line, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                PillarStatus.InRange, null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    val good = LocalMoneyColors.current.income
                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = good)
                    Spacer(Modifier.width(4.dp))
                    Text(line, style = MaterialTheme.typography.labelLarge, color = good)
                }
            }
        }
    }
}

/** Cash left once the first pillars are full, or all the cash while there are no targets. A tap opens where it is. */
@Composable
private fun IdleCard(r: PillarsResult, hidden: Boolean, onOpen: () -> Unit) {
    SectionCard(Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = "See where it is", onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(pillarColor(null)))
            Spacer(Modifier.width(10.dp))
            Text("Idle cash", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            AmountsText(
                if (hidden) "${r.percents().last()}%" else money(r.idleCents, true),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            idleLine(r),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Every account and holding, where it counts and why, so that no choice made by itself is hidden. */
@Composable
private fun WhereEachCounts(r: PillarsResult) {
    SectionCard(title = "Where each one counts") {
        whereEachCounts(r, withWaiting = false).forEachIndexed { i, row ->
            Column(Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 12.dp).semantics(mergeDescendants = true) {}) {
                Text(row.source.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(row.place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                Text(row.why, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** What fills [pillar], or where idle cash is when it is null: each source's part, largest first, and why it is there or how it splits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FillsSheet(r: PillarsResult, pillar: Pillar?, hidden: Boolean, onDismiss: () -> Unit) {
    fun part(s: SourceShare) = if (pillar == null) s.idleCents else s.inPillar[pillar] ?: 0
    val rows = r.sources.filter { part(it) > 0 }.sortedByDescending(::part)
    val total = rows.sumOf(::part)
    val shares = Pillars.percents(rows.map(::part))
    val target = pillar?.let { r.targets[it] }?.takeIf { pillar != Pillar.PLANNED || it > 0 }
    val months = pillar?.let { r.months[it] }
    ScrollingSheet(onDismiss) {
        Text(pillar?.title ?: "Idle cash", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        val caption = when {
            pillar == Pillar.LONG_TERM -> if (hidden) "${r.percents()[pillar.ordinal]}% of what you have" else "${money(total, true)}: what is left"
            target != null && hidden -> "${percentOf(total, target)}% of " + when {
                months != null -> "$months months"
                pillar == Pillar.PLANNED && r.chosen.planned is Target.Goals -> "the goals"
                else -> "its target"
            }
            target != null -> "${money(total, true)} of ${money(target, true)}" + if (months != null) " · $months months" else ""
            hidden -> null
            else -> money(total, true)
        }
        if (caption != null) AmountsText(caption, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("What fills it", Modifier.padding(top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (rows.isEmpty()) Text("Nothing in it yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEachIndexed { i, s ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
                Row(verticalAlignment = Alignment.Top) {
                    val what = when (val src = s.source) {
                        is PillarSource.Cash -> " · account"
                        is PillarSource.Held -> if (src.kind.kind == HoldingKind.Kind.CASH_LIKE) " · counted as cash" else ""
                    }
                    Text(s.source.name + what, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(12.dp))
                    AmountsText(if (hidden) "${shares[i]}%" else money(part(s), true), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
                AmountsText(
                    splitLine(s, pillar, hidden) ?: reason(s.source),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        howItFills(pillar)?.let {
            Text(it, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
