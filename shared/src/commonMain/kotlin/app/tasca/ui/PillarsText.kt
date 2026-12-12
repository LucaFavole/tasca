package app.tasca.ui

import app.tasca.Features
import app.tasca.domain.AccountRole
import app.tasca.domain.Confidence
import app.tasca.domain.HoldingKind
import app.tasca.domain.Money
import app.tasca.domain.MonthRecap
import app.tasca.domain.Pillar
import app.tasca.domain.PillarSource
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsResult
import app.tasca.domain.SourceShare

// What the Pillars page says, apart from how it draws it. While amounts are hidden, it says no amount.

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
    val s = r.spending ?: return "Pillars need ${MonthRecap.MIN_USUAL_MONTHS} full months of expenses to set their targets. Until then your cash shows as idle."
    return when {
        hidden && s.rentCents > 0 -> "Targets use the middle of your last ${s.months} months of spending without rent, plus your rent on average."
        hidden -> "Targets use the middle of your last ${s.months} months of spending."
        s.rentCents > 0 -> "Targets use ${Money.format(s.cents, true)} a month: the middle of your last ${s.months} months without rent, " +
            "plus ${Money.format(s.rentCents, true)} of rent on average."
        else -> "Targets use ${Money.format(s.cents, true)} a month: the middle of your last ${s.months} months."
    }
}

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
        val short = listOf(Pillar.LIQUIDITY, Pillar.EMERGENCY).filter { r.short(it) > 0 }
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
    r.spending == null -> "Your cash, until the pillars have targets to fill."
    r.idleNotable -> "Cash beyond what the first pillars need: invest it, or keep it for a goal."
    else -> "Cash beyond what the first pillars need."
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

/**
 * What fills [pillar], in a line under its name: the holdings by name, then how much of it is account cash, as a
 * share of the pillar while amounts are [hidden].
 */
internal fun filledBy(r: PillarsResult, pillar: Pillar, hidden: Boolean): String? {
    val parts = r.sources.filter { (it.inPillar[pillar] ?: 0) > 0 }
    val cash = parts.filter { it.source is PillarSource.Cash }.sumOf { it.inPillar[pillar] ?: 0 }
    val inAccounts = when {
        cash <= 0 -> null
        hidden -> "${Pillars.percents(listOf(cash, r.amount(pillar) - cash)).first()}% in accounts"
        else -> "${Money.format(cash, true)} in accounts"
    }
    return (parts.mapNotNull { (it.source as? PillarSource.Held)?.name } + listOfNotNull(inAccounts)).joinToString(" · ").ifEmpty { null }
}

/**
 * What the page says about a [pending] holding, which may be a money market fund: why it might be, that it counts as
 * long-term meanwhile, and what would settle it. It asks nothing, as the page can't take an answer yet.
 */
internal fun pendingLine(h: PillarSource.Held): String {
    val update = Features.investmentBreakdown
    val settle = if (update) "If extraETF has data for it, Update fund data on Investments settles it" else "A choice for it comes in a later update"
    return when {
        (h.kind.suggestion as? HoldingKind.Suggestion.CashLike)?.clue == HoldingKind.Clue.YAHOO ->
            "Yahoo reads it as mostly cash, which can be only what backs a fund. $settle; until then it counts as long-term."
        h.kind.clue == HoldingKind.Clue.NAME -> "Its name says money market. $settle; until then it counts as long-term."
        else -> "Its name says money market, though its fund data doesn't, so it counts as long-term. A choice for it comes in a later update."
    }
}

/** Under the [PillarsResult.pending] holdings, when the warning about investing while a pillar is short waits for them. */
internal fun warningWaits(r: PillarsResult): String? {
    if (!r.investedWhileShortWaits) return null
    val (they, would) = if (r.pending.size == 1) "it" to "it" else "they" to "them"
    return "Counted as cash, $they would fill the first pillars, so the warning about investing while a pillar is short waits for $would."
}

/**
 * Where [share] counts, after what it is: "Account · Liquidity, Emergency fund". A source below zero is a debt; one
 * also paying other accounts' debts, or left idle, says so.
 */
internal fun places(share: SourceShare): String {
    val where = if (share.source.cents < 0) listOf("Debt")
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
    Pillar.LIQUIDITY -> "Liquidity takes the cash of the accounts that pay most of your expenses first, then money market funds."
    Pillar.EMERGENCY -> "The emergency fund takes money market funds first, then the cash of the accounts that pay the fewest of your expenses."
    Pillar.PLANNED -> "Planned expenses take the cash left, savings first, then money market funds."
    Pillar.LONG_TERM -> "Long-term holds every investment that isn't counted as cash: stocks, bonds and mixed funds."
    null -> null
}

/** Why [source], one of [r]'s, is where it is, in a sentence or two without amounts. */
internal fun reason(source: PillarSource, r: PillarsResult): String = when (source) {
    is PillarSource.Cash -> cashReason(source, r)
    is PillarSource.Held -> heldReason(source)
}

private fun cashReason(c: PillarSource.Cash, r: PillarsResult): String {
    val role = c.role
    val pays = if (role.sharePct == 0) "Under 1% of your expenses are paid from it" else "${role.sharePct}% of your expenses are paid from it"
    return when {
        role.kind == AccountRole.Kind.DEBT -> "Below zero, as a card can be: the cash of your other accounts pays it off first."
        r.spending == null -> (if (c.deleted) "Deleted, but it still holds money. " else "") +
            "There aren't enough months of expenses yet to tell what it is for."
        c.deleted -> "Deleted, but it still holds money, so it counts as savings."
        role.kind == AccountRole.Kind.EVERYDAY && role.confidence == Confidence.SURE -> "$pays, so it is your everyday account."
        role.kind == AccountRole.Kind.EVERYDAY -> closeEveryday(c, pays, r)
        role.kind == AccountRole.Kind.OTHER && role.confidence == Confidence.SURE -> "$pays, so it fills Liquidity after your everyday account."
        role.kind == AccountRole.Kind.OTHER -> "None of your accounts with money pays an expense, so what this one is for can't be told."
        role.kind == AccountRole.Kind.INVESTMENT ->
            "It holds investments, so money moved into it is for investing, not saving: its cash fills the pillars after your other accounts'."
        role.confidence == Confidence.SURE -> {
            val months = MonthRecap.USUAL_MONTHS
            val often = if (role.transferMonths >= months) "every month" else "in ${role.transferMonths} of the last $months months"
            "$pays and money is moved into it $often: savings, split as the pillars need it."
        }
        else -> "$pays: likely savings, split as the pillars need it."
    }
}

/**
 * Why [c], the everyday account with less than [Pillars.EVERYDAY_PCT] of the expenses, is: it pays the most of the
 * accounts with money (a card at zero or below can pay more), and the account paying the next most, when one does,
 * is named with its share, or as paying about as many.
 */
private fun closeEveryday(c: PillarSource.Cash, pays: String, r: PillarsResult): String {
    val next = r.sources.map { it.source }.filterIsInstance<PillarSource.Cash>()
        .filter { it.accountId != c.accountId && it.cents > 0 && it.role.sharePct > 0 }
        .maxByOrNull { it.role.sharePct }
    return when {
        next == null -> "$pays, more than from any other account with money, so it fills Liquidity first."
        next.role.sharePct >= c.role.sharePct -> "$pays, about as many as from ${next.name}: it fills Liquidity first, then ${next.name}."
        else -> "$pays, more than from any other account with money (${next.role.sharePct}% from ${next.name}), so it fills Liquidity first."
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
        k.kind == HoldingKind.Kind.CASH_LIKE -> "Its fund data says it holds cash ($source): the emergency fund takes it first."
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
