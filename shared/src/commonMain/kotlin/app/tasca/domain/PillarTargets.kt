package app.tasca.domain

/** What one of the first three pillars aims at. */
sealed interface Target {
    /** [months] of the monthly spending: Liquidity's and the emergency fund's, unless an amount is typed. */
    data class Months(val months: Int) : Target

    /** An amount the user typed. */
    data class Amount(val cents: Long) : Target

    /** What the goals due within 10 years add up to: Planned expenses', unless an amount is typed. */
    data object Goals : Target

    /**
     * As Settings keeps it, and as the backup's Settings sheet carries it: "3m" for months, the cents as digits for an
     * amount ("400000" for 4.000 €), or "goals". [decode] reads back exactly what this writes.
     */
    fun encode(): String = when (this) {
        is Months -> "${months}m"
        is Amount -> cents.toString()
        Goals -> "goals"
    }

    companion object {
        /** The largest amount a target can be, in cents: far beyond any savings, and far from overflowing its sums. */
        const val MAX_AMOUNT = 1_000_000_000_000L

        /**
         * [text] as [encode] writes it: digits only, no sign, no decimals. Null for anything else, or for months outside
         * 1–12 or an amount beyond [MAX_AMOUNT], so that a broken value reads as the default.
         */
        fun decode(text: String): Target? {
            fun digits(t: String) = t.takeIf { it.isNotEmpty() && it.length <= 13 && it.all(Char::isDigit) }?.toLongOrNull()
            return when {
                text == "goals" -> Goals
                text.endsWith("m") -> digits(text.dropLast(1))?.takeIf { it in 1..12 }?.let { Months(it.toInt()) }
                else -> digits(text)?.takeIf { it <= MAX_AMOUNT }?.let(::Amount)
            }
        }
    }
}

/**
 * The first three pillars' targets, and how far from each, as a percent of it either way, a pillar still counts as in
 * range ([margins]): with 4.000 € and 10%, from 3.600 € to 4.400 €.
 */
data class PillarTargets(
    val liquidity: Target = Target.Months(Pillars.LIQUIDITY_MONTHS),
    val emergency: Target = Target.Months(Pillars.EMERGENCY_MONTHS),
    val planned: Target = Target.Goals,
    val margins: Map<Pillar, Int> = TARGETED.associateWith { DEFAULT_MARGIN },
) {
    /** [pillar]'s target; null for long-term, which has none. */
    fun of(pillar: Pillar): Target? = when (pillar) {
        Pillar.LIQUIDITY -> liquidity
        Pillar.EMERGENCY -> emergency
        Pillar.PLANNED -> planned
        Pillar.LONG_TERM -> null
    }

    /** [pillar]'s margin in percent, always between 0 and [MAX_MARGIN]. */
    fun margin(pillar: Pillar): Int = (margins[pillar] ?: DEFAULT_MARGIN).coerceIn(0, MAX_MARGIN)

    /** These targets with [pillar] aiming at [target] within [margin] percent; long-term has none to set. */
    fun with(pillar: Pillar, target: Target, margin: Int): PillarTargets {
        val changed = when (pillar) {
            Pillar.LIQUIDITY -> copy(liquidity = target)
            Pillar.EMERGENCY -> copy(emergency = target)
            Pillar.PLANNED -> copy(planned = target)
            Pillar.LONG_TERM -> return this
        }
        return changed.copy(margins = margins + (pillar to margin))
    }

    /** These targets, each one [pillar] can't take replaced by its default, and each margin brought within 0–[MAX_MARGIN]. */
    fun valid(): PillarTargets {
        val d = PillarTargets()
        fun target(p: Pillar) = of(p)!!.takeIf { allows(p, it) } ?: d.of(p)!!
        return PillarTargets(target(Pillar.LIQUIDITY), target(Pillar.EMERGENCY), target(Pillar.PLANNED), TARGETED.associateWith(::margin))
    }

    companion object {
        /** The pillars with a target, in order. */
        val TARGETED = listOf(Pillar.LIQUIDITY, Pillar.EMERGENCY, Pillar.PLANNED)

        const val DEFAULT_MARGIN = 10
        const val MAX_MARGIN = 50

        /** The months [pillar] can aim at: Liquidity 1 to 12, the emergency fund 3 to 12 (Coletti's range); none for the others. */
        fun monthsRange(pillar: Pillar): IntRange? = when (pillar) {
            Pillar.LIQUIDITY -> 1..12
            Pillar.EMERGENCY -> 3..12
            else -> null
        }

        /** Whether [pillar] can aim at [target]: months within [monthsRange], the goals for Planned expenses, or an amount. */
        fun allows(pillar: Pillar, target: Target): Boolean = when (target) {
            is Target.Amount -> pillar != Pillar.LONG_TERM && target.cents in 0..Target.MAX_AMOUNT
            is Target.Months -> monthsRange(pillar)?.contains(target.months) == true
            Target.Goals -> pillar == Pillar.PLANNED
        }
    }
}

/**
 * What the pillars read from Settings, all of it in one value with nothing left to a default, so that the page, the
 * daily reminder and any later caller work them out alike: the [rent] category the spending averages, the
 * [defaultExpenseAccount] that is the everyday account, the [targets], and the monthly spending typed for them
 * ([spendingCents]), which replaces the one from the expenses.
 */
data class PillarPrefs(val rent: RentChoice, val defaultExpenseAccount: Long?, val targets: PillarTargets, val spendingCents: Long?)

/**
 * Where a pillar stands against its target: [InRange] while within its margin, else [Under] or [Over] by how far it is
 * from the target itself, not from the edge of the range: "600 € under" is what it takes to reach the target.
 */
sealed interface PillarStatus {
    data object InRange : PillarStatus

    data class Under(val cents: Long) : PillarStatus

    data class Over(val cents: Long) : PillarStatus
}
