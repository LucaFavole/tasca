package app.tasca.domain

/** What one of the first three pillars aims at. */
sealed interface Target {
    /** [months] of the monthly spending: Liquidity's and the emergency fund's, unless an amount is typed. */
    data class Months(val months: Int) : Target

    /** An amount the user typed. */
    data class Amount(val cents: Long) : Target

    /** What the goals due within 10 years add up to: Planned expenses', unless an amount is typed. */
    data object Goals : Target

    /** As Settings keeps it: "3m" for months, the cents for an amount, or "goals". */
    fun encode(): String = when (this) {
        is Months -> "${months}m"
        is Amount -> cents.toString()
        Goals -> "goals"
    }

    companion object {
        /** [text] as [encode] writes it; null when it isn't, so that a broken value reads as the default. */
        fun decode(text: String): Target? = when {
            text == "goals" -> Goals
            text.endsWith("m") -> text.dropLast(1).toIntOrNull()?.let(::Months)
            else -> text.toLongOrNull()?.let(::Amount)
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

    fun margin(pillar: Pillar): Int = margins[pillar] ?: DEFAULT_MARGIN

    companion object {
        /** The pillars with a target, in order. */
        val TARGETED = listOf(Pillar.LIQUIDITY, Pillar.EMERGENCY, Pillar.PLANNED)

        const val DEFAULT_MARGIN = 10
        const val MAX_MARGIN = 50

        /**
         * Whether [pillar] can aim at [target]: Liquidity 1 to 12 months, the emergency fund 3 to 12 (Coletti's
         * range), Planned expenses the goals, and each an amount of zero or more.
         */
        fun allows(pillar: Pillar, target: Target): Boolean = when (target) {
            is Target.Amount -> pillar != Pillar.LONG_TERM && target.cents >= 0
            is Target.Months -> when (pillar) {
                Pillar.LIQUIDITY -> target.months in 1..12
                Pillar.EMERGENCY -> target.months in 3..12
                else -> false
            }
            Target.Goals -> pillar == Pillar.PLANNED
        }
    }
}

/**
 * Where a pillar stands against its target: [InRange] while within its margin, else [Under] or [Over] by how far it is
 * from the target itself.
 */
sealed interface PillarStatus {
    data object InRange : PillarStatus

    data class Under(val cents: Long) : PillarStatus

    data class Over(val cents: Long) : PillarStatus
}
