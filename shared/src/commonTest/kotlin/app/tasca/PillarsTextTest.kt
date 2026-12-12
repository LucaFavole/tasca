package app.tasca

import app.tasca.data.AccountBalance
import app.tasca.data.AccountHabit
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.domain.AccountRole
import app.tasca.domain.AssetClass
import app.tasca.domain.Confidence
import app.tasca.domain.HoldingKind
import app.tasca.domain.Pillar
import app.tasca.domain.PillarSource
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarsResult
import app.tasca.domain.SourceShare
import app.tasca.domain.Spending
import app.tasca.ui.filledBy
import app.tasca.ui.idleLine
import app.tasca.ui.nextSavings
import app.tasca.ui.pillarWarnings
import app.tasca.ui.places
import app.tasca.ui.reason
import app.tasca.ui.sharesLine
import app.tasca.ui.sharesSpoken
import app.tasca.ui.splitLine
import app.tasca.ui.targetsBasis
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the Pillars page says, on the plan's worked example and a few others, with amounts shown and hidden. Amounts are made up. */
class PillarsTextTest {
    private val today = LocalDate(2026, 12, 12)

    /** Written as [app.tasca.domain.Money.format] writes it, with the space before the euro that doesn't break. */
    private fun eur(whole: String) = "$whole €"

    private fun account(id: Long, name: String, cents: Long, deleted: Boolean = false) = AccountBalance(id, name, 0, "wallet", 0, deleted, "A$id", cents)

    private fun mix(vararg m: Pair<AssetClass, Double>) = Fund("X", extraEtf = LookThrough(assets = mapOf(*m), fetchedAt = 1))

    /** The worked example without goals: Main pays 85% of 1.950 € a month, Savings 15% with money moved in every month. */
    private fun worked(savings: Long = 14_800_00, holdings: Boolean = true): PillarsResult {
        val held = listOf(
            Holding(10, 3, "MM", "Money market ETF", 100.0, 6_000_00),
            Holding(11, 3, "WORLD", "World ETF", 100.0, 15_000_00),
            Holding(12, 3, "EM", "Emerging ETF", 100.0, 4_000_00),
        ).takeIf { holdings }.orEmpty()
        return Pillars.of(
            PillarsInput(
                accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", savings), account(3, "Broker", held.sumOf { it.investedCents })),
                habits = listOf(AccountHabit(1, 85_000, 0), AccountHabit(2, 15_000, 6)),
                holdings = held,
                quotes = mapOf("MM" to 6_000_00L, "WORLD" to 18_500_00L, "EM" to 4_300_00L).mapValues { (s, v) -> Quote(s, v / 10_000.0, null, "EUR", 1.0, 1) },
                funds = mapOf("MM" to mix(AssetClass.CASH to 1.0), "WORLD" to mix(AssetClass.STOCKS to 1.0), "EM" to mix(AssetClass.STOCKS to 1.0)),
                spending = Spending(1_950_00, 6),
                today = today,
            ),
        )
    }

    private fun PillarsResult.share(name: String): SourceShare = sources.single {
        when (val s = it.source) {
            is PillarSource.Cash -> s.name
            is PillarSource.Held -> s.name
        } == name
    }

    private fun PillarsResult.why(name: String) = reason(share(name).source, this)

    /** Pillars sorted by 1.000 € a month with no other source, for a source made up on its own. */
    private val alone = PillarsResult(Spending(1_000_00, 6), emptyMap(), emptyList())

    /** The pillars of [accounts] that paid [paid] (in the same order) of 1.000 € a month. */
    private fun accounts(vararg accounts: Pair<AccountBalance, Long>) = Pillars.of(
        PillarsInput(
            accounts.map { it.first }, accounts.map { (a, paid) -> AccountHabit(a.id, paid, 0) },
            emptyList(), emptyMap(), emptyMap(), Spending(1_000_00, 6), today,
        ),
    )

    @Test fun theSummarySaysWhatTheTargetsUseAndTheSharesAddUpToAHundred() {
        val r = worked()
        assertEquals("Targets use ${eur("1.950")} a month: the middle of your last 6 months, rent included.", targetsBasis(r, hidden = false))
        assertEquals("Targets use the middle of your last 6 months of spending, rent included.", targetsBasis(r, hidden = true))
        // 5.850, 11.700, 0, 22.800 and 7.450 idle of 47.800: 12,2 · 24,5 · 0 · 47,7 · 15,6.
        assertEquals("12% · 24% · 0% · 48% of what you have, and 16% is idle.", sharesLine(r))
        assertEquals("Liquidity 12%, Emergency fund 24%, Planned expenses 0%, Long-term 48%, Idle cash 16%", sharesSpoken(r))
    }

    @Test fun withoutSpendingTheSummarySaysWhyThereAreNoTargets() {
        val r = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 4_200_00), account(2, "Old", 500_00, deleted = true)),
                emptyList(), emptyList(), emptyMap(), emptyMap(), null, today,
            ),
        )
        assertEquals("Pillars need 3 full months of expenses to set their targets. Until then your cash shows as idle.", targetsBasis(r, hidden = false))
        assertNull(nextSavings(r, hidden = false))
        assertEquals(emptyList(), pillarWarnings(r, hidden = false))
        assertEquals("Your cash, until the pillars have targets to fill.", idleLine(r))
        assertEquals("There aren't enough months of expenses yet to tell what it is for.", r.why("Main"))
        assertEquals("Deleted, but it still holds money. There aren't enough months of expenses yet to tell what it is for.", r.why("Old"))
    }

    @Test fun idleCashOfAMonthOrMoreGetsAdviceOnItsCardAndNoBanner() {
        val r = worked()
        assertEquals(emptyList(), pillarWarnings(r, hidden = false), "the idle cash card says it")
        assertEquals("Cash beyond what the first pillars need: invest it, or keep it for a goal.", idleLine(r))
        assertEquals("The first pillars are full: your next savings can go to long-term investing.", nextSavings(r, hidden = false))
        // Savings at 9.000 € leaves 1.650 € idle, less than a month's 1.950 €.
        assertEquals("Cash beyond what the first pillars need.", idleLine(worked(savings = 9_000_00)))
    }

    @Test fun aShortEmergencyFundWhileMoneyIsInvestedIsCalledOutAndGetsTheNextSavings() {
        // Savings 6.000: 1.650 tops up Liquidity and 4.350 joins the money market ETF's 6.000, 1.350 short of 11.700.
        val r = worked(savings = 6_000_00)
        val inOrder = "The pillars fill in order: the first two come before long-term investing."
        assertEquals(listOf("Your emergency fund is ${eur("1.350")} short while ${eur("22.800")} is invested. $inOrder"), pillarWarnings(r, hidden = false))
        assertEquals(listOf("Your emergency fund is short while money is invested. $inOrder"), pillarWarnings(r, hidden = true))
        assertEquals("Your next savings go to your emergency fund, ${eur("1.350")} short.", nextSavings(r, hidden = false))
        assertEquals("Your next savings go to your emergency fund.", nextSavings(r, hidden = true))
    }

    @Test fun targetsBeyondTheMoneyAreCalledOut() {
        // 10.200 € in two accounts against 17.550 € of targets.
        val r = worked(savings = 6_000_00, holdings = false)
        assertEquals(
            listOf("The first three pillars need ${eur("7.350")} more than you have."), pillarWarnings(r, hidden = false),
        )
        assertEquals(listOf("The first three pillars need more than you have."), pillarWarnings(r, hidden = true))
        assertEquals("Your next savings go to your emergency fund, ${eur("7.350")} short.", nextSavings(r, hidden = false))
    }

    @Test fun eachPillarSaysWhatFillsItAndASplitAccountSaysWhereTheRestIs() {
        val r = worked()
        assertEquals("Account cash", filledBy(r, Pillar.LIQUIDITY))
        assertEquals("Money market ETF · account cash", filledBy(r, Pillar.EMERGENCY))
        assertEquals("World ETF · Emerging ETF", filledBy(r, Pillar.LONG_TERM))
        assertNull(filledBy(r, Pillar.PLANNED))

        val savings = r.share("Savings")
        assertEquals("Account · Liquidity, Emergency fund, Idle", places(savings))
        assertEquals("${eur("5.700")} of its ${eur("14.800")}: ${eur("1.650")} is in Liquidity and ${eur("7.450")} is idle.", splitLine(savings, Pillar.EMERGENCY, hidden = false))
        assertEquals("39% of it; the rest is in Liquidity and idle.", splitLine(savings, Pillar.EMERGENCY, hidden = true))
        assertEquals(
            "${eur("7.450")} of its ${eur("14.800")}: ${eur("1.650")} is in Liquidity and ${eur("5.700")} is in Emergency fund.",
            splitLine(savings, null, hidden = false), "idle cash",
        )
        assertNull(splitLine(r.share("Main"), Pillar.LIQUIDITY, hidden = false), "all of it is there")
        assertEquals("Holding counted as cash · Emergency fund", places(r.share("Money market ETF")))
    }

    @Test fun everyAccountSaysWhyItIsWhereItIs() {
        val r = worked()
        assertEquals("Pays 85% of your spending, so it is your everyday account.", r.why("Main"))
        assertEquals("Pays 15% of your spending and money is moved into it every month: savings, split as the pillars need it.", r.why("Savings"))

        fun cash(kind: AccountRole.Kind, confidence: Confidence, share: Int, months: Int = 0, deleted: Boolean = false) =
            reason(PillarSource.Cash(1, "A", 100_00, AccountRole(kind, confidence, share, months), deleted), alone)
        assertEquals(
            "Pays 45% of your spending, more than any other account with money, so it fills Liquidity first.",
            cash(AccountRole.Kind.EVERYDAY, Confidence.LIKELY, 45),
        )
        assertEquals("Pays 30% of your spending, so it fills Liquidity after your everyday account.", cash(AccountRole.Kind.OTHER, Confidence.SURE, 30))
        assertEquals(
            "Pays 2% of your spending and money is moved into it in 4 of the last 6 months: savings, split as the pillars need it.",
            cash(AccountRole.Kind.SAVINGS, Confidence.SURE, 2, months = 4),
        )
        assertEquals("Pays under 1% of your spending: likely savings, split as the pillars need it.", cash(AccountRole.Kind.SAVINGS, Confidence.LIKELY, 0))
        assertEquals("Deleted, but it still holds money, so it counts as savings.", cash(AccountRole.Kind.SAVINGS, Confidence.LIKELY, 0, deleted = true))
        assertEquals("Below zero, as a card can be: the cash of your other accounts pays it off first.", cash(AccountRole.Kind.DEBT, Confidence.SURE, 0))
        assertEquals(
            "None of your accounts with money pays your spending, so what this one is for can't be told.",
            cash(AccountRole.Kind.OTHER, Confidence.GUESS, 0),
        )
    }

    @Test fun everyHoldingSaysWhatItsCallRestsOn() {
        val r = worked()
        assertEquals("Its fund data says it holds cash (extraETF): the emergency fund takes it first.", r.why("Money market ETF"))
        assertEquals("Its fund data says stocks or a mix (extraETF): long-term.", r.why("World ETF"))

        fun held(name: String, fund: Fund?, atCost: Boolean = false) =
            reason(PillarSource.Held(1, "X", name, 100_00, Pillars.holdingKind(name, fund, today), atCost), alone)
        val check = " Update fund data on Investments to check."
        assertEquals("No fund data yet: counted as long-term.$check No price yet: counted at what it cost.", held("World", null, atCost = true))
        assertEquals("Its name says money market, but there is no fund data to check it: counted as long-term.$check", held("Overnight rate swap", null))
        assertEquals(
            "Its fund data says stocks or a mix (extraETF): long-term. Its name says money market, though its fund data doesn't.",
            held("Overnight rate swap", mix(AssetClass.STOCKS to 1.0)),
        )
        assertEquals(
            "A bond fund (extraETF). Long-term, as nothing says when it matures. Its name has a year: if it matures in 2028, it would fit Planned expenses.",
            held("Bond 2028", mix(AssetClass.BONDS to 1.0)),
        )
        assertEquals(
            "Yahoo reads it as mostly cash, which for some funds is only what backs them: counted as long-term.",
            held("Fund", Fund("X", yahoo = app.tasca.data.FundProfile(assets = mapOf(AssetClass.CASH to 1.0), fetchedAt = 1))),
        )
        assertEquals(HoldingKind.Kind.BOND, Pillars.holdingKind("Govt bond", null, today).kind)
        assertEquals("Its name reads like a bond fund. Long-term, as nothing says when it matures.$check", held("Govt bond", null))
    }

    @Test fun aCloseEverydayAccountSaysWhoComesNext() {
        // A card that pays 70% but is below zero: Main pays the most of the accounts with money.
        assertEquals(
            "Pays 30% of your spending, more than any other account with money, so it fills Liquidity first.",
            accounts(account(1, "Main", 1_000_00) to 30_000L, account(2, "Card", -200_00) to 70_000L).why("Main"),
        )
        assertEquals(
            "Pays 50% of your spending, about as much as Card: it fills Liquidity first, then Card.",
            accounts(account(1, "Main", 3_000_00) to 50_000L, account(2, "Card", 2_000_00) to 50_000L).why("Main"),
        )
        assertEquals(
            "Pays 45% of your spending, more than any other account with money (Card pays 35%), so it fills Liquidity first.",
            accounts(account(1, "Main", 3_000_00) to 45_000L, account(2, "Card", 2_000_00) to 35_000L, account(3, "Savings", 9_000_00) to 20_000L).why("Main"),
        )
    }

    @Test fun aDebtIsPlacedAsADebt() {
        val r = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 4_200_00), account(2, "Card", -300_00)),
                listOf(AccountHabit(1, 80_000, 0), AccountHabit(2, 20_000, 0)), emptyList(), emptyMap(), emptyMap(), Spending(1_000_00, 6), today,
            ),
        )
        assertEquals("Account · Debt", places(r.share("Card")))
        // Main pays the card's 300 €, fills Liquidity's 3.000 € and puts its last 900 € in the emergency fund.
        assertEquals("Account · Liquidity, Emergency fund, Pays debts", places(r.share("Main")))
    }
}
