package app.tasca.ui

import app.tasca.Features
import app.tasca.domain.AccountRole
import app.tasca.data.Goal
import app.tasca.domain.Confidence
import app.tasca.domain.CoveredGoal
import app.tasca.domain.HoldingKind
import app.tasca.domain.Money
import app.tasca.domain.MonthRecap
import app.tasca.domain.Pillar
import app.tasca.domain.PillarStatus
import app.tasca.domain.PillarTargets
import app.tasca.domain.PillarSource
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsResult
import app.tasca.domain.SourceShare
import app.tasca.domain.Target
import app.tasca.ui.screens.format

// What the Pillars page says, apart from how it draws it. While amounts are hidden, it says no amount.

/**
 * What the daily reminder adds about the pillars, in two lines at most; null when there is nothing to say, and without
 * targets.
 * - While a pillar is out of its range ([PillarsResult.status]), a line such as "Liquidity is 400 € under its target",
 *   or one naming them all when more than one is. Which ones count:
 *   - Liquidity and the emergency fund, under or over;
 *   - Planned expenses under or over only while its target is an amount typed in the pillars' settings. While it is
 *     the goals, only over: being under while saving towards goals is how it is meant to be, and would come up every
 *     night.
 *   The amount is how far from the target, as [PillarStatus] measures it. While the page holds back its warning
 *   because funds that may be cash could fill what the emergency fund lacks ([PillarsResult.investedWhileShortWaits]),
 *   its being under isn't said either, so that the evening and the page agree.
 * - While idle cash is worth pointing out ([PillarsResult.idleNotable], as on the page), a line such as "7.450 € of
 *   cash is idle": account cash beyond what the pillars take. Money market funds over the targets make the
 *   emergency fund over instead, and a choice by hand can make any pillar over.
 * While [hidden], no amount: the line names the pillar and whether it is under or over, and says "Some of your cash is
 * idle". Both phones show it as it is.
 */
fun pillarAlert(r: PillarsResult, hidden: Boolean): String? {
    val waits = r.investedWhileShortWaits
    val out = PillarTargets.TARGETED.mapNotNull { p ->
        when (val status = r.status(p)) {
            is PillarStatus.Over -> Triple(p, status.cents, "over")
            is PillarStatus.Under -> Triple(p, status.cents, "under").takeIf {
                if (p == Pillar.PLANNED) r.chosen.planned is Target.Amount else !waits
            }
            PillarStatus.InRange, null -> null
        }
    }
    val pillars = out.singleOrNull()?.let { (pillar, cents, side) ->
        val how = if (hidden) side else "${Money.format(cents, true)} $side"
        // Planned expenses are many, so they take "are" and "their".
        if (pillar == Pillar.PLANNED) "${pillar.inSentence.capitalized} are $how their target" else "${pillar.inSentence.capitalized} is $how its target"
    } ?: out.takeIf { it.size > 1 }?.let { "${andList(it.map { o -> o.first.inSentence }).capitalized} are out of range" }
    val idle = when {
        !r.idleNotable -> null
        hidden -> "Some of your cash is idle"
        else -> "${Money.format(r.idleCents, true)} of cash is idle"
    }
    return listOfNotNull(pillars, idle).joinToString("\n").ifEmpty { null }
}

private val String.capitalized: String get() = replaceFirstChar(Char::uppercaseChar)

/** A pillar's name on its card. */
internal val Pillar.title: String
    get() = when (this) {
        Pillar.LIQUIDITY -> "Liquidity"
        Pillar.EMERGENCY -> "Emergency fund"
        Pillar.PLANNED -> "Planned expenses"
        Pillar.LONG_TERM -> "Long-term"
    }

/** A pillar's name in the summary's legend, where the four share a line or two. */
internal val Pillar.legend: String
    get() = when (this) {
        Pillar.LIQUIDITY -> "Liquidity"
        Pillar.EMERGENCY -> "Emergency"
        Pillar.PLANNED -> "Planned"
        Pillar.LONG_TERM -> "Long-term"
    }

/** A pillar's name inside a sentence. */
private val Pillar.inSentence: String
    get() = when (this) {
        Pillar.LIQUIDITY -> "Liquidity"
        Pillar.EMERGENCY -> "your emergency fund"
        Pillar.PLANNED -> "planned expenses"
        Pillar.LONG_TERM -> "long-term investing"
    }

internal val PillarSource.name: String
    get() = when (this) {
        is PillarSource.Cash -> name
        is PillarSource.Held -> name
    }

/** "Account", "Deleted account" or "Holding": what a source is, before where it counts. */
internal val PillarSource.what: String
    get() = when (this) {
        is PillarSource.Cash -> if (deleted) "Deleted account" else "Account"
        is PillarSource.Held -> if (kind.kind == HoldingKind.Kind.CASH_LIKE) "Holding counted as cash" else "Holding"
    }

/** [part] as a whole percent of [whole], rounded down so that a pillar short of its target never reads 100%. */
internal fun percentOf(part: Long, whole: Long): Int = if (whole <= 0) 0 else (part.coerceAtLeast(0) * 100 / whole).toInt()

/** What the targets rest on, under the summary; without spending, why there are none. */
internal fun targetsBasis(r: PillarsResult, hidden: Boolean): String {
    val s = r.spending ?: return "Targets in months need ${MonthRecap.MIN_USUAL_MONTHS} full months of expenses, or a monthly spending typed in " +
        "Targets and choices." + if (r.targets.values.none { it > 0 }) " Until then your account cash shows as idle." else ""
    return when {
        s.typed && hidden -> "Targets use the monthly spending you typed."
        s.typed -> "Targets use ${Money.format(s.cents, true)} a month, as you typed it."
        hidden && s.rentCents > 0 -> "Targets use the middle of your last ${s.months} months of spending without rent, plus your rent on average."
        hidden -> "Targets use the middle of your last ${s.months} months of spending."
        s.rentCents > 0 -> "Targets use ${wholeEuros(s.cents)} a month: the middle of your last ${s.months} months without rent, " +
            "plus ${wholeEuros(s.rentCents)} of rent on average."
        else -> "Targets use ${wholeEuros(s.cents)} a month: the middle of your last ${s.months} months."
    }
}

/** A spending worked out from the expenses, rounded to whole euros: "647 €", never "647,08 €" beside "1.373 €". */
private fun wholeEuros(cents: Long): String = Money.format((cents + 50).floorDiv(100L) * 100, true)

/** Where the next savings go: the first pillar still short, else long-term; null without targets. */
internal fun nextSavings(r: PillarsResult, hidden: Boolean): String? {
    val next = r.next ?: return null
    if (next == Pillar.LONG_TERM) return "The first pillars are full: your next savings can go to long-term investing."
    val short = if (hidden) "" else ", ${Money.format(r.short(next), true)} ${if (next == Pillar.PLANNED) "to go" else "short"}"
    return "Your next savings go to ${next.inSentence}$short."
}

/** What the page points out above the pillars, most pressing first. Idle cash is said on its own card ([idleLine]). */
internal fun pillarWarnings(r: PillarsResult, hidden: Boolean): List<String> = buildList {
    if (r.investedWhileShort) {
        val short = listOf(Pillar.LIQUIDITY, Pillar.EMERGENCY).filter { r.status(it) is PillarStatus.Under }
        val who = andList(short.map { it.inSentence }).replaceFirstChar(Char::uppercase)
        val verb = if (short.size == 1) "is" else "are"
        val how = if (hidden) "$who $verb short while money is invested."
        else "$who $verb ${Money.format(short.sumOf { r.short(it) }, true)} short while ${Money.format(r.amount(Pillar.LONG_TERM), true)} is invested."
        add("$how The pillars fill in order: the first two come before long-term investing.")
    }
    if (r.beyondCents > 0) {
        add(if (hidden) "The first three pillars need more than you have." else "The first three pillars need ${Money.format(r.beyondCents, true)} more than you have.")
    }
}

/** What the idle cash card says: with a month of spending or more idle, what to do with it; a smaller leftover doesn't nag. */
internal fun idleLine(r: PillarsResult): String = when {
    r.filling.none { (r.targets[it] ?: 0) > 0 } -> "Your cash, until the pillars have targets to fill."
    r.idleNotable -> "Cash beyond what the first pillars need: invest it, or keep it for a goal."
    else -> "Cash beyond what the first pillars need."
}

/**
 * Where [pillar] stands, under its bar: "Full", "In range", "X € under" or "X € over", how far from the target; while
 * [hidden], "Under" or "Over" with no amount. Under goals, Planned expenses have "X € to go" ("To go"): saving towards
 * them is how it is meant to be. Null without a target.
 */
internal fun statusLine(r: PillarsResult, pillar: Pillar, hidden: Boolean): String? = when (val s = r.status(pillar)) {
    is PillarStatus.Under -> when {
        pillar == Pillar.PLANNED && r.chosen.planned is Target.Goals -> if (hidden) "To go" else "${Money.format(s.cents, true)} to go"
        hidden -> "Under"
        else -> "${Money.format(s.cents, true)} under"
    }
    is PillarStatus.Over -> if (hidden) "Over" else "${Money.format(s.cents, true)} over"
    PillarStatus.InRange -> if (r.short(pillar) == 0L) "Full" else "In range"
    null -> null
}

/** The four pillars' shares of what is sorted, as the summary reads them while amounts are hidden: "12% · 24% · 16% · 48% of what you have." */
internal fun sharesLine(r: PillarsResult): String {
    val p = r.percents()
    val idle = if (p.last() > 0) ", and ${p.last()}% is idle" else ""
    return p.take(4).joinToString(" · ") { "$it%" } + " of what you have$idle."
}

/** The four pillars and idle cash, each with its share, for a screen reader on the summary's bar. */
internal fun sharesSpoken(r: PillarsResult): String {
    val p = r.percents()
    return (Pillar.entries.map { "${it.title} ${p[it.ordinal]}%" } + listOfNotNull(p.last().takeIf { it > 0 }?.let { "Idle cash $it%" })).joinToString(", ")
}

/** How many goals Planned expenses cover, beside what fills them: "1 goal", "2 goals"; null with none. */
internal fun goalCount(r: PillarsResult): String? = r.goals.size.takeIf { it > 0 }?.let { if (it == 1) "1 goal" else "$it goals" }

/**
 * Under Planned expenses' name: what fills it and how many goals it covers, or, with nothing of either, that there is
 * no goal within [Pillars.PLANNED_YEARS] years while one not done is further away, else that there are no goals yet.
 */
internal fun plannedBy(r: PillarsResult, hidden: Boolean): String =
    listOfNotNull(filledBy(r, Pillar.PLANNED, hidden), goalCount(r)).joinToString(" · ").ifEmpty {
        if (r.otherGoals.any { !it.done }) "No goals within ${Pillars.PLANNED_YEARS} years" else "No goals yet"
    }

/**
 * On the goals, while Planned expenses have a target but wait for Liquidity and the emergency fund to have theirs
 * ([PillarsResult.filling]); null otherwise.
 */
internal fun goalsWait(r: PillarsResult): String? = if (Pillar.PLANNED !in r.targets || Pillar.PLANNED in r.filling) null
else "Covered once Liquidity and the emergency fund have targets: ${MonthRecap.MIN_USUAL_MONTHS} months of expenses, or amounts you type in Targets and choices."

/** What Planned expenses are for, while they have no goal to cover. */
internal val PLANNED_HINT = "Known costs within ${Pillars.PLANNED_YEARS} years, such as a car or a wedding."

/**
 * A goal on the Planned expenses card: its place, name and month, such as "1. Wedding · Sep 2027". The month stays
 * on one line at large text.
 */
internal fun goalLine(place: Int, g: Goal): String = "$place. ${g.name} · ${g.due.format("MMM yyyy").replace(' ', '\u00A0')}"

/** On the Goals screen, how much of a goal Planned expenses hold: "7.450 € covered", "Covered" or "Not covered yet". */
internal fun coverText(c: CoveredGoal): String = when (c.coveredCents) {
    c.goal.amountCents -> "Covered"
    0L -> "Not covered yet"
    else -> "${Money.format(c.coveredCents, true)} covered"
}

/** On the Goals screen, a goal not done but due more than [Pillars.PLANNED_YEARS] years ahead. */
internal val LONG_TERM_GOAL = "More than ${Pillars.PLANNED_YEARS} years away: counts as long-term"

/** How much of a goal Planned expenses hold: "7.450 € of 12.000 €", or its percent while [hidden]. */
internal fun coveredLine(c: CoveredGoal, hidden: Boolean): String =
    if (hidden) "${percentOf(c.coveredCents, c.goal.amountCents)}%" else "${Money.format(c.coveredCents, true)} of ${Money.format(c.goal.amountCents, true)}"

/** What fills [pillar], or idle cash when it is null, as its sheet lists it: every source with a part, largest first. */
internal fun fillers(r: PillarsResult, pillar: Pillar?): List<SourceShare> {
    fun part(s: SourceShare) = if (pillar == null) s.idleCents else s.inPillar[pillar] ?: 0
    return r.sources.filter { part(it) > 0 }.sortedByDescending(::part)
}

/**
 * What fills [pillar], in a line under its name: the funds by name, largest first and each once, three at most or
 * two and "and N more", then how much of it is account cash, as a share of the pillar while amounts are [hidden].
 * Beside a holding, the share stays between 1% and 99%, so that it never reads as none or all of the pillar.
 */
internal fun filledBy(r: PillarsResult, pillar: Pillar, hidden: Boolean): String? {
    val parts = r.sources.filter { (it.inPillar[pillar] ?: 0) > 0 }
    // A fund held in several accounts is named once, the funds largest first, as the sheet lists them.
    val held = fillers(r, pillar).filter { it.source is PillarSource.Held }.groupBy { (it.source as PillarSource.Held).symbol }.values
        .sortedByDescending { shares -> shares.sumOf { it.inPillar[pillar] ?: 0 } }.map { it.first().source.name }
    val cash = parts.filter { it.source is PillarSource.Cash }.sumOf { it.inPillar[pillar] ?: 0 }
    val inAccounts = when {
        cash <= 0 -> null
        hidden -> Pillars.percents(listOf(cash, r.amount(pillar) - cash)).first().let { if (held.isEmpty()) it else it.coerceIn(1, 99) }.let { "$it% in accounts" }
        else -> "${Money.format(cash, true)} in accounts"
    }
    // Past three funds, the rest are counted, so the line stays short on a phone; the sheet lists them all.
    val named = if (held.size > 3) listOf("${held[0]}, ${held[1]} and ${held.size - 2} more") else held
    return (named + listOfNotNull(inAccounts)).joinToString(" · ").ifEmpty { null }
}

/**
 * What the page says about a [pending] holding, which may be a money market fund: why it might be, that it counts as
 * long-term meanwhile, and what would settle it, the answer under it among them.
 */
internal fun pendingLine(h: PillarSource.Held): String {
    val settle = if (Features.investmentBreakdown) "Update fund data on Investments may settle it, or answer below. Until then it counts as long-term."
    else "Answer below; until then it counts as long-term."
    return when {
        // extraETF is sure, so only the user's answer could settle it.
        h.kind.clue == HoldingKind.Clue.EXTRA_ETF ->
            "Its name says money market, but extraETF says it isn't, so it counts as long-term unless you answer that it's cash."
        (h.kind.suggestion as? HoldingKind.Suggestion.CashLike)?.clue == HoldingKind.Clue.YAHOO ->
            "Yahoo lists it as mostly cash, but for some funds that cash only backs other assets. $settle"
        else -> "Its name says money market, so it may be cash. $settle"
    }
}

/** Under the [PillarsResult.pending] holdings, when the warning about investing while a pillar is short waits for them. */
internal fun warningWaits(r: PillarsResult): String? {
    if (!r.investedWhileShortWaits) return null
    val they = if (r.pendingFunds.count { it.kind.clue != HoldingKind.Clue.EXTRA_ETF } == 1) "it is cash, it" else "they are cash, they"
    return "If $they may fill your emergency fund, so the warning about investing while it is short waits."
}

/**
 * How much the user left out of the pillars, under the summary; null when what is left out holds nothing. Left-out
 * debts larger than the rest read as debt, never as a negative amount.
 */
internal fun leftOutLine(r: PillarsResult, hidden: Boolean): String? {
    if (r.leftOut.none { it.cents != 0L }) return null
    val cents = r.leftOut.sumOf { it.cents }
    return when {
        hidden || cents == 0L -> "Some of your money is left out, as you chose."
        cents > 0 -> "${Money.format(cents, true)} is left out, as you chose."
        else -> "${Money.format(-cents, true)} of debt is left out, as you chose."
    }
}

/** An account or holding in Where each one counts: [place] says where it counts, [why] why. */
internal data class Placed(val source: PillarSource, val place: String, val why: String)

/**
 * Every account and holding with where it counts and why: the sorted ones, then, [withWaiting], the accounts whose
 * pillar waits for money, then those left out.
 */
internal fun whereEachCounts(r: PillarsResult, withWaiting: Boolean): List<Placed> =
    r.sources.map { Placed(it.source, places(it), reason(it.source)) } +
        (if (withWaiting) r.waiting.map { Placed(it, it.what + " · No cash now", reason(it)) } else emptyList()) +
        r.leftOut.map { Placed(it, it.what + " · Left out", leftOutReason(it)) }

/** Why a left-out source counts nowhere: the user left it out, or the account holding it. */
internal fun leftOutReason(source: PillarSource): String =
    if (source is PillarSource.Held && source.choice != Pillars.LEAVE_OUT) "Its account is left out, so it is too."
    else if (source is PillarSource.Cash && source.role.kind == AccountRole.Kind.INVESTMENT) "You left it out, with its investments: none of it counts."
    else "You left it out, so it counts in no pillar and not in the total."

/**
 * Where [share] counts, after what it is: "Account · Liquidity, Emergency fund". A source below zero is a debt; one
 * also paying other accounts' debts, or left idle, says so.
 */
internal fun places(share: SourceShare): String {
    val below = (share.source as? PillarSource.Cash)?.role?.kind == AccountRole.Kind.INVESTMENT
    val where = if (share.source.cents < 0) listOf(if (below) "Below zero, covered by its investments" else "Debt")
    else Pillar.entries.filter { (share.inPillar[it] ?: 0) > 0 }.map { it.title } +
        listOfNotNull("Pays debts".takeIf { share.debtCents > 0 }, "Idle".takeIf { share.idleCents > 0 })
    return share.source.what + " · " + where.joinToString(", ")
}

/** How [share] splits when only part of it is in [pillar] (null for idle cash); null when it is all there. */
internal fun splitLine(share: SourceShare, pillar: Pillar?, hidden: Boolean): String? {
    val here = if (pillar == null) share.idleCents else share.inPillar[pillar] ?: 0
    val total = share.source.cents
    if (here >= total) return null
    val elsewhere = Pillar.entries.filter { it != pillar && (share.inPillar[it] ?: 0) > 0 }.map { (share.inPillar[it] ?: 0) to "in ${it.title}" } +
        listOfNotNull(
            (share.idleCents to "idle").takeIf { pillar != null && share.idleCents > 0 },
            (share.debtCents to "paying debts").takeIf { share.debtCents > 0 },
        )
    if (hidden) {
        val pct = Pillars.percents(listOf(here, total - here)).first()
        return "$pct% of it; the rest is ${andList(elsewhere.map { it.second })}."
    }
    val rest = andList(elsewhere.map { (cents, where) -> "${Money.format(cents, true)} is $where" })
    return "${Money.format(here, true)} of its ${Money.format(total, true)}: $rest."
}

/** How a pillar fills, under what fills it; null for idle cash, which is what is left. */
internal fun howItFills(pillar: Pillar?): String? = when (pillar) {
    Pillar.LIQUIDITY -> "Liquidity takes your everyday account's cash first, then your other accounts', in the order of your list."
    Pillar.EMERGENCY -> "The emergency fund takes every money market fund first, and keeps what planned expenses don't need, even beyond its target; " +
        "if they fall short, your accounts' cash fills the rest, in the order of your list, your everyday account last."
    Pillar.PLANNED -> "Planned expenses take the cash left, in the same order, then money market funds."
    Pillar.LONG_TERM -> "Long-term holds every investment that isn't counted as cash: stocks, bonds and mixed funds."
    null -> null
}

/** Why [source] is where it is, in a sentence or two without amounts. */
internal fun reason(source: PillarSource): String {
    source.pinned?.let { return "You put it in ${it.title}." }
    // An account at or below zero keeps the pillar it was put in for when it has money.
    if (source is PillarSource.Cash) Pillars.pillar(source.choice, Pillar.PLANNED)?.let { return "You put it in ${it.title}, where it counts once it holds money." }
    return when (source) {
        is PillarSource.Cash -> cashReason(source)
        is PillarSource.Held -> if (source.kind.chosen) cashLikeReason(source.kind) else heldReason(source)
    }
}

/**
 * Why a holding is or isn't cash, as the user answered, and whether its fund data says otherwise. Only extraETF's
 * data is said to disagree, since Yahoo's and a name's are only hints.
 */
private fun cashLikeReason(k: HoldingKind): String {
    val dataSaysCash = k.dataKind == HoldingKind.Kind.CASH_LIKE
    return if (k.kind == HoldingKind.Kind.CASH_LIKE) when {
        dataSaysCash -> "You count it as cash, as its fund data does."
        k.clue == HoldingKind.Clue.EXTRA_ETF -> "You count it as cash, though its fund data doesn't."
        else -> "You count it as cash."
    } else if (dataSaysCash) "You don't count it as cash, though its fund data does, so it is long-term."
    else "You don't count it as cash, so it is long-term."
}

private fun cashReason(c: PillarSource.Cash): String {
    val kind = c.role.kind
    return when {
        kind == AccountRole.Kind.DEBT -> "Below zero, as a card can be: the cash of your other accounts pays it off first."
        kind == AccountRole.Kind.INVESTMENT && c.cents < 0 -> "Its balance is below what its investments cost, so its investments cover the difference first."
        c.deleted && kind == AccountRole.Kind.INVESTMENT ->
            "Deleted, but it still holds money and investments, so its cash is used after your other accounts' cash."
        c.deleted -> "Deleted, but it still holds money, so its cash is used after your open accounts' cash."
        kind == AccountRole.Kind.EVERYDAY && c.role.fromSettings ->
            "Your default account for expenses in Settings, so it is your everyday account: it fills Liquidity first."
        kind == AccountRole.Kind.EVERYDAY ->
            "The first account in your list with money, so it is your everyday account: it fills Liquidity first. " +
                "Pick a default account for expenses in Settings to choose another."
        kind == AccountRole.Kind.INVESTMENT -> "It holds investments, so its cash is used after your other accounts' cash."
        else -> "Its cash fills the pillars after your everyday account's, in the order of your list."
    }
}

private fun heldReason(h: PillarSource.Held): String {
    val k = h.kind
    val source = when (k.clue) {
        HoldingKind.Clue.EXTRA_ETF -> "extraETF"
        HoldingKind.Clue.YAHOO -> "Yahoo"
        else -> null
    }
    val check = if (Features.investmentBreakdown) " Update fund data on Investments to check." else ""
    val matures = " Long-term, as nothing says when it matures."
    val what = when {
        k.kind == HoldingKind.Kind.CASH_LIKE -> "Its fund data says it holds cash ($source): it counts in the emergency fund and, once that's full, in planned expenses, never in Liquidity."
        k.kind == HoldingKind.Kind.BOND && k.clue == HoldingKind.Clue.NAME -> "Its name reads like a bond fund.$matures$check"
        k.kind == HoldingKind.Kind.BOND && k.confidence == Confidence.SURE -> "A bond fund ($source).$matures"
        k.kind == HoldingKind.Kind.BOND -> "Likely a bond fund ($source).$matures"
        k.clue == HoldingKind.Clue.NO_FUND_DATA -> "No fund data yet: counted as long-term.$check"
        k.clue == HoldingKind.Clue.NAME -> "Its name says money market, but there is no fund data to check it: counted as long-term.$check"
        (k.suggestion as? HoldingKind.Suggestion.CashLike)?.clue == HoldingKind.Clue.YAHOO -> "Yahoo reads it as mostly cash, which for some funds is only what backs them: counted as long-term."
        else -> "Its fund data says stocks or a mix ($source): long-term."
    }
    val suggestion = when (val s = k.suggestion) {
        is HoldingKind.Suggestion.CashLike -> " Its name says money market, though its fund data doesn't.".takeIf { s.clue == HoldingKind.Clue.NAME && k.clue != HoldingKind.Clue.NAME }
        is HoldingKind.Suggestion.Planned -> if (s.year != null) " Its name has a year: if it matures in ${s.year}, it would fit Planned expenses."
        else " Its name says it matures: it would fit Planned expenses."
        null -> null
    }.orEmpty()
    val atCost = if (h.atCost) " No price yet: counted at what it cost." else ""
    return what + suggestion + atCost
}
