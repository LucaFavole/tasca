package app.tasca

import app.tasca.data.AccountBalance
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Goal
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.domain.AccountRole
import app.tasca.domain.AssetClass
import app.tasca.domain.CoveredGoal
import app.tasca.domain.HoldingKind
import app.tasca.domain.Money
import app.tasca.domain.Pillar
import app.tasca.domain.PillarSource
import app.tasca.domain.PillarTargets
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarsResult
import app.tasca.domain.SourceShare
import app.tasca.domain.Spending
import app.tasca.ui.coverText
import app.tasca.ui.coveredLine
import app.tasca.domain.Target
import app.tasca.ui.filledBy
import app.tasca.ui.fillers
import app.tasca.ui.name
import app.tasca.ui.goalCount
import app.tasca.ui.goalLine
import app.tasca.ui.goalsWait
import app.tasca.ui.idleLine
import app.tasca.ui.leftOutLine
import app.tasca.ui.whereEachCounts
import app.tasca.ui.nextSavings
import app.tasca.ui.pendingLine
import app.tasca.ui.name
import app.tasca.ui.pillarAlert
import app.tasca.ui.pillarWarnings
import app.tasca.ui.plannedBy
import app.tasca.ui.places
import app.tasca.ui.reason
import app.tasca.ui.sharesLine
import app.tasca.ui.sharesSpoken
import app.tasca.ui.splitLine
import app.tasca.ui.statusLine
import app.tasca.ui.targetsBasis
import app.tasca.ui.warningWaits
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import app.tasca.ui.screens.format
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the Pillars page says, on the plan's worked example and a few others, with amounts shown and hidden. Amounts are made up. */
class PillarsTextTest {
    private val today = LocalDate(2026, 12, 12)

    /** Written as [app.tasca.domain.Money.format] writes it, with the space before the euro that doesn't break. */
    private fun eur(whole: String) = "$whole €"

    private fun account(id: Long, name: String, cents: Long, deleted: Boolean = false) = AccountBalance(id, name, 0, "wallet", 0, deleted, "A$id", cents)

    private fun mix(vararg m: Pair<AssetClass, Double>) = Fund("X", extraEtf = LookThrough(assets = mapOf(*m), fetchedAt = 1))

    private fun quote(symbol: String, cents: Long) = Quote(symbol, cents / 10_000.0, null, "EUR", 1.0, 1)

    /** The worked example without goals, on 1.950 € a month: Main, then Savings, then Broker, whose cash is all invested. */
    private fun worked(
        savings: Long = 14_800_00, holdings: Boolean = true, mmName: String = "Money market ETF", mmData: Boolean = true, default: Long? = null,
    ): PillarsResult {
        val held = listOf(
            Holding(10, 3, "MM", mmName, 100.0, 6_000_00),
            Holding(11, 3, "WORLD", "World ETF", 100.0, 15_000_00),
            Holding(12, 3, "EM", "Emerging ETF", 100.0, 4_000_00),
        ).takeIf { holdings }.orEmpty()
        return Pillars.of(
            PillarsInput(
                accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", savings), account(3, "Broker", held.sumOf { it.investedCents })),
                holdings = held,
                quotes = mapOf("MM" to 6_000_00L, "WORLD" to 18_500_00L, "EM" to 4_300_00L).mapValues { (s, v) -> quote(s, v) },
                funds = mapOf("MM" to mix(AssetClass.CASH to 1.0), "WORLD" to mix(AssetClass.STOCKS to 1.0), "EM" to mix(AssetClass.STOCKS to 1.0))
                    .filterKeys { mmData || it != "MM" },
                spending = Spending(1_950_00, 6),
                today = today,
                defaultAccount = default,
            ),
        )
    }

    private fun PillarsResult.share(name: String): SourceShare = sources.single {
        when (val s = it.source) {
            is PillarSource.Cash -> s.name
            is PillarSource.Held -> s.name
        } == name
    }

    private fun PillarsResult.why(name: String) = reason(share(name).source)

    @Test fun theSummarySaysWhatTheTargetsUseAndTheSharesAddUpToAHundred() {
        val r = worked()
        assertEquals("Targets use ${eur("1.950")} a month: the middle of your last 6 months.", targetsBasis(r, hidden = false))
        assertEquals("Targets use the middle of your last 6 months of spending.", targetsBasis(r, hidden = true))
        val rent = r.copy(spending = Spending(1_950_00, 6, rentCents = 700_00))
        assertEquals(
            "Targets use ${eur("1.950")} a month: the middle of your last 6 months without rent, plus ${Money.format(700_00, true)} of rent on average.",
            targetsBasis(rent, hidden = false),
        )
        assertEquals("Targets use the middle of your last 6 months of spending without rent, plus your rent on average.", targetsBasis(rent, hidden = true))
        // Worked out from the expenses, both are whole euros, so a rent of 647,08 € doesn't stand out beside them.
        assertEquals(
            "Targets use ${eur("1.373")} a month: the middle of your last 6 months without rent, plus ${eur("647")} of rent on average.",
            targetsBasis(r.copy(spending = Spending(1_373_40, 6, rentCents = 647_08)), hidden = false),
        )
        assertEquals("Targets use ${eur("648")} a month: the middle of your last 6 months.", targetsBasis(r.copy(spending = Spending(647_50, 6)), hidden = false))
        val typed = r.copy(spending = Spending(2_000_00, 0, typed = true))
        assertEquals("Targets use ${eur("2.000")} a month, as you typed it.", targetsBasis(typed, hidden = false))
        assertEquals("Targets use the monthly spending you typed.", targetsBasis(typed, hidden = true))
        // 5.850, 11.700, 0, 22.800 and 7.450 idle of 47.800: 12,2 · 24,5 · 0 · 47,7 · 15,6.
        assertEquals("12% · 24% · 0% · 48% of what you have, and 16% is idle.", sharesLine(r))
        assertEquals("Liquidity 12%, Emergency fund 24%, Planned expenses 0%, Long-term 48%, Idle cash 16%", sharesSpoken(r))
    }

    @Test fun withoutSpendingTheSummarySaysWhyThereAreNoTargets() {
        val r = Pillars.of(
            PillarsInput(listOf(account(1, "Main", 4_200_00), account(2, "Old", 500_00, deleted = true)), emptyList(), emptyMap(), emptyMap(), null, today),
        )
        assertEquals(
            "Targets in months need 3 full months of expenses, or a monthly spending typed in Targets and choices. Until then your account cash shows as idle.",
            targetsBasis(r, hidden = false),
        )
        assertNull(nextSavings(r, hidden = false))
        assertEquals(emptyList(), pillarWarnings(r, hidden = false))
        assertEquals("Your cash, until the pillars have targets to fill.", idleLine(r))
        assertEquals("Deleted, but it still holds money, so its cash is used after your open accounts' cash.", r.why("Old"))
    }

    @Test fun withoutSpendingATypedAmountStillFillsItsPillar() {
        val r = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 6_000_00)), emptyList(), emptyMap(), emptyMap(), null, today,
                targets = PillarTargets(liquidity = Target.Amount(4_000_00)),
            ),
        )
        assertEquals("Targets in months need 3 full months of expenses, or a monthly spending typed in Targets and choices.", targetsBasis(r, hidden = false))
        assertEquals("Full", statusLine(r, Pillar.LIQUIDITY, hidden = false))
        assertNull(statusLine(r, Pillar.EMERGENCY, hidden = false), "its months need the spending")
        assertEquals("Cash beyond what the first pillars need.", idleLine(r))
    }

    @Test fun eachPillarSaysWhetherItIsFullInRangeUnderOrOver() {
        fun liquidity(cents: Long) = PillarsResult(
            Spending(1_000_00, 6), mapOf(Pillar.LIQUIDITY to 4_000_00L),
            listOf(SourceShare(PillarSource.Cash(1, "Main", cents, AccountRole(AccountRole.Kind.EVERYDAY)), mapOf(Pillar.LIQUIDITY to cents))),
        )
        assertEquals("Full", statusLine(liquidity(4_000_00), Pillar.LIQUIDITY, hidden = false))
        assertEquals("In range", statusLine(liquidity(3_700_00), Pillar.LIQUIDITY, hidden = false))
        assertEquals("In range", statusLine(liquidity(3_700_00), Pillar.LIQUIDITY, hidden = true))
        assertEquals("${eur("1.000")} under", statusLine(liquidity(3_000_00), Pillar.LIQUIDITY, hidden = false))
        assertEquals("Under", statusLine(liquidity(3_000_00), Pillar.LIQUIDITY, hidden = true))
        assertEquals("${eur("1.000")} over", statusLine(liquidity(5_000_00), Pillar.LIQUIDITY, hidden = false))
        assertEquals("Over", statusLine(liquidity(5_000_00), Pillar.LIQUIDITY, hidden = true))
        assertNull(statusLine(liquidity(5_000_00), Pillar.LONG_TERM, hidden = false))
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
        assertEquals(listOf("The first three pillars need ${eur("7.350")} more than you have."), pillarWarnings(r, hidden = false))
        assertEquals(listOf("The first three pillars need more than you have."), pillarWarnings(r, hidden = true))
        assertEquals("Your next savings go to your emergency fund, ${eur("7.350")} short.", nextSavings(r, hidden = false))
    }

    @Test fun eachPillarSaysWhatFillsItAndASplitAccountSaysWhereTheRestIs() {
        val r = worked()
        assertEquals("${eur("5.850")} in accounts", filledBy(r, Pillar.LIQUIDITY, hidden = false))
        assertEquals("Money market ETF · ${eur("5.700")} in accounts", filledBy(r, Pillar.EMERGENCY, hidden = false))
        assertEquals("World ETF · Emerging ETF", filledBy(r, Pillar.LONG_TERM, hidden = false), "never account cash")
        assertNull(filledBy(r, Pillar.PLANNED, hidden = false))
        // 5.700 € of the emergency fund's 11.700 €: 48,7%, which the shares that add up to 100 round to 49.
        assertEquals("100% in accounts", filledBy(r, Pillar.LIQUIDITY, hidden = true))
        assertEquals("Money market ETF · 49% in accounts", filledBy(r, Pillar.EMERGENCY, hidden = true))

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

    @Test fun besideAHoldingTheCashShareIsNeverNoneOrAll() {
        // Savings at 1.670 € leaves 20 € for the emergency fund beside the money market ETF's 6.000 €: 0,3%.
        assertEquals("Money market ETF · 1% in accounts", filledBy(worked(savings = 1_670_00), Pillar.EMERGENCY, hidden = true))
        // The money market ETF now worth 1 €, then Savings' 11.699 €: 99,99%.
        val almost = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 5_850_00), account(2, "Savings", 11_699_00), account(3, "Broker", 6_000_00)),
                listOf(Holding(10, 3, "MM", "Money market ETF", 100.0, 6_000_00)),
                mapOf("MM" to quote("MM", 1_00)), mapOf("MM" to mix(AssetClass.CASH to 1.0)), Spending(1_950_00, 6), today,
            ),
        )
        assertEquals("Money market ETF · 99% in accounts", filledBy(almost, Pillar.EMERGENCY, hidden = true))
    }

    @Test fun everyAccountSaysWhyItIsWhereItIs() {
        val r = worked()
        assertEquals(
            "The first account in your list with money, so it is your everyday account: it fills Liquidity first. " +
                "Pick a default account for expenses in Settings to choose another.",
            r.why("Main"),
        )
        assertEquals("Its cash fills the pillars after your everyday account's, in the order of your list.", r.why("Savings"))
        assertEquals(
            "Your default account for expenses in Settings, so it is your everyday account: it fills Liquidity first.",
            worked(default = 2).why("Savings"),
        )

        fun cash(kind: AccountRole.Kind, cents: Long = 100_00, deleted: Boolean = false) =
            PillarSource.Cash(1, "A", cents, AccountRole(kind), deleted)
        assertEquals("It holds investments, so its cash is used after your other accounts' cash.", reason(cash(AccountRole.Kind.INVESTMENT)))
        assertEquals(
            "Deleted, but it still holds money and investments, so its cash is used after your other accounts' cash.",
            reason(cash(AccountRole.Kind.INVESTMENT, deleted = true)),
        )
        assertEquals("Deleted, but it still holds money, so its cash is used after your open accounts' cash.", reason(cash(AccountRole.Kind.OTHER, deleted = true)))
        assertEquals("Below zero, as a card can be: the cash of your other accounts pays it off first.", reason(cash(AccountRole.Kind.DEBT, cents = -300_00)))
        val below = cash(AccountRole.Kind.INVESTMENT, cents = -10_000_00)
        assertEquals("Its balance is below what its investments cost, so its investments cover the difference first.", reason(below))
        assertEquals("Account · Below zero, covered by its investments", places(SourceShare(below, emptyMap())))
    }

    @Test fun everyHoldingSaysWhatItsCallRestsOn() {
        val r = worked()
        assertEquals("Its fund data says it holds cash (extraETF): it counts in the emergency fund and, once that's full, in planned expenses, never in Liquidity.", r.why("Money market ETF"))
        assertEquals("Its fund data says stocks or a mix (extraETF): long-term.", r.why("World ETF"))

        fun held(name: String, fund: Fund?, atCost: Boolean = false) = reason(PillarSource.Held(1, "X", name, 100_00, Pillars.holdingKind(name, fund, today), atCost))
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
            held("Fund", Fund("X", yahoo = FundProfile(assets = mapOf(AssetClass.CASH to 1.0), fetchedAt = 1))),
        )
        assertEquals(HoldingKind.Kind.BOND, Pillars.holdingKind("Govt bond", null, today).kind)
        assertEquals("Its name reads like a bond fund. Long-term, as nothing says when it matures.$check", held("Govt bond", null))
    }

    private fun pending(name: String, fund: Fund?) = PillarSource.Held(1, "X", name, 100_00, Pillars.holdingKind(name, fund, today))

    @Test fun aHoldingThatMayBeCashSaysWhatWouldSettleIt() {
        val settle = "Update fund data on Investments may settle it, or answer below. Until then it counts as long-term."
        assertEquals("Its name says money market, so it may be cash. $settle", pendingLine(pending("EUR Overnight Rate Swap", null)))
        assertEquals(
            "Its name says money market, so it may be cash. $settle", pendingLine(pending("EUR Overnight Rate Swap", Fund("X", yahoo = FundProfile(assets = mapOf(AssetClass.STOCKS to 1.0), fetchedAt = 1)))),
            "Yahoo's data says otherwise, but extraETF's could still settle it",
        )
        assertEquals(
            "Yahoo lists it as mostly cash, but for some funds that cash only backs other assets. $settle",
            pendingLine(pending("Fund", Fund("X", yahoo = FundProfile(assets = mapOf(AssetClass.CASH to 1.0), fetchedAt = 1)))),
        )
        assertEquals(
            "Its name says money market, but extraETF says it isn't, so it counts as long-term unless you answer that it's cash.",
            pendingLine(pending("EUR Overnight Rate Swap", mix(AssetClass.STOCKS to 1.0))),
        )
    }

    @Test fun withTheBreakdownOffAPendingHoldingWaitsForAChoiceByHand() {
        Features.investmentBreakdown = false
        try {
            assertEquals(
                "Its name says money market, so it may be cash. Answer below; until then it counts as long-term.",
                pendingLine(pending("EUR Overnight Rate Swap", null)),
            )
        } finally {
            Features.investmentBreakdown = true
        }
    }

    @Test fun aChoiceByHandSaysSoAndWhetherTheFundDataAgrees() {
        assertEquals("You put it in Emergency fund.", reason(PillarSource.Cash(1, "Main", 100_00, AccountRole(AccountRole.Kind.EVERYDAY), choice = 2)))
        assertEquals("You put it in Long-term.", reason(pending("Fund", null).copy(choice = 4)), "before whether it's cash")
        for (cents in listOf(0L, -100_00L)) assertEquals(
            "You put it in Emergency fund, where it counts once it holds money.",
            reason(PillarSource.Cash(1, "Card", cents, AccountRole(AccountRole.Kind.OTHER), choice = 2)),
            "an account at $cents keeps its pillar for later",
        )
        fun answered(cash: Boolean, fund: Fund?) = reason(pending("Fund", (fund ?: Fund("X")).let { it.copy(typed = it.typed.copy(cashLike = cash)) }))
        assertEquals("You count it as cash, as its fund data does.", answered(true, mix(AssetClass.CASH to 1.0)))
        assertEquals("You count it as cash, though its fund data doesn't.", answered(true, mix(AssetClass.STOCKS to 1.0)))
        assertEquals("You count it as cash.", answered(true, null), "no fund data to disagree")
        assertEquals("You don't count it as cash, though its fund data does, so it is long-term.", answered(false, mix(AssetClass.CASH to 1.0)))
        assertEquals("You don't count it as cash, so it is long-term.", answered(false, null))
    }

    @Test fun whatIsLeftOutIsSaidUnderTheSummaryWithItsAmountOrWithout() {
        fun cash(name: String, cents: Long, choice: Int? = 0, kind: AccountRole.Kind = AccountRole.Kind.OTHER) =
            PillarSource.Cash(1, name, cents, AccountRole(kind), choice = choice)
        val none = PillarsResult(null, emptyMap(), emptyList())
        assertNull(leftOutLine(none, hidden = false))
        assertNull(leftOutLine(none.copy(leftOut = listOf(cash("Empty", 0))), hidden = false), "an empty account left out holds nothing to say")
        val out = none.copy(leftOut = listOf(cash("Card", 1_234_00)))
        assertEquals("1.234\u00A0€ is left out, as you chose.", leftOutLine(out, hidden = false))
        assertEquals("Some of your money is left out, as you chose.", leftOutLine(out, hidden = true))
        assertEquals("3.000\u00A0€ of debt is left out, as you chose.", leftOutLine(none.copy(leftOut = listOf(cash("Card", -3_000_00))), hidden = false), "never a negative amount")
        assertEquals(
            listOf("Account · Left out" to "You left it out, so it counts in no pillar and not in the total."),
            whereEachCounts(out, withWaiting = true).map { it.place to it.why },
        )
        val broker = none.copy(
            leftOut = listOf(cash("Broker", -3_000_00, kind = AccountRole.Kind.INVESTMENT), pending("World ETF", null).copy(choice = 4)),
            waiting = listOf(cash("Spare", 0, choice = 1)),
        )
        assertEquals(
            listOf(
                "Account · No cash now" to "You put it in Liquidity, where it counts once it holds money.",
                "Account · Left out" to "You left it out, with its investments: none of it counts.",
                "Holding · Left out" to "Its account is left out, so it is too.",
            ),
            whereEachCounts(broker, withWaiting = true).map { it.place to it.why },
        )
        assertEquals(2, whereEachCounts(broker, withWaiting = false).size, "the page lists only where money is")
    }

    @Test fun theWarningWaitsOnlyWhileThePendingHoldingsCouldFillTheShortfall() {
        // Savings at 7.500 €: the emergency fund is 5.850 € short, and the 6.000 € money market ETF is known only by its name.
        val waits = worked(savings = 7_500_00, mmName = "EUR Overnight Rate Swap", mmData = false)
        assertEquals(emptyList(), pillarWarnings(waits, hidden = false))
        assertEquals("If it is cash, it may fill your emergency fund, so the warning about investing while it is short waits.", warningWaits(waits))
        // Savings at 6.000 €: 7.350 € short, more than the 6.000 € could fill.
        val said = worked(savings = 6_000_00, mmName = "EUR Overnight Rate Swap", mmData = false)
        assertEquals(1, said.pending.size)
        assertNull(warningWaits(said))
        assertEquals(1, pillarWarnings(said, hidden = false).size)
        assertNull(warningWaits(worked(savings = 6_000_00)), "nothing pending")

        // Two of them, 3.000 € each, against 5.850 € short.
        val two = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 4_200_00), account(2, "Savings", 7_500_00), account(3, "Broker", 6_000_00)),
                listOf(Holding(10, 3, "SWAP", "EUR Overnight Rate Swap", 10.0, 3_000_00), Holding(11, 3, "MMF", "Euro Money Market", 10.0, 3_000_00)),
                emptyMap(), emptyMap(), Spending(1_950_00, 6), today,
            ),
        )
        assertEquals("If they are cash, they may fill your emergency fund, so the warning about investing while it is short waits.", warningWaits(two))
    }

    @Test fun aFundHeldInTwoAccountsIsNamedAndAskedAboutOnce() {
        // Main's 10.000 € leave the emergency fund 6.380 € under its range; the two holdings' 8.000 € could cover it.
        val r = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 10_000_00), account(3, "Broker", 4_000_00), account(4, "Bank", 4_000_00)),
                listOf(Holding(10, 3, "SWAP", "EUR Overnight Rate Swap", 10.0, 4_000_00), Holding(11, 4, "SWAP", "EUR Overnight Rate Swap", 10.0, 4_000_00)),
                emptyMap(), emptyMap(), Spending(1_950_00, 6), today,
            ),
        )
        assertEquals(2, r.pending.size, "both count towards what could fill the emergency fund")
        assertEquals(listOf("EUR Overnight Rate Swap"), r.pendingFunds.map { it.name })
        assertEquals("EUR Overnight Rate Swap", filledBy(r, Pillar.LONG_TERM, hidden = false))
        assertEquals("If it is cash, it may fill your emergency fund, so the warning about investing while it is short waits.", warningWaits(r), "one fund")
    }

    @Test fun pastThreeFundsTheLineNamesTheLargestTwoAndTheSheetListsThemAll() {
        // 1.000, 2.000, 3.000 and 4.000 €, in that order.
        val names = listOf("World ETF", "Emerging ETF", "Europe ETF", "Japan ETF")
        val r = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 4_200_00), account(3, "Broker", 10_000_00)),
                names.mapIndexed { i, n -> Holding(10L + i, 3, "S$i", n, 10.0, (i + 1) * 1_000_00L) },
                emptyMap(), names.indices.associate { "S$it" to mix(AssetClass.STOCKS to 1.0) }, Spending(1_950_00, 6), today,
            ),
        )
        assertEquals("Japan ETF, Europe ETF and 2 more", filledBy(r, Pillar.LONG_TERM, hidden = false))
        assertEquals(names.reversed(), fillers(r, Pillar.LONG_TERM).map { it.source.name }, "the sheet lists every one, largest first")
        val three = r.copy(sources = r.sources.filter { it.source.name != "World ETF" })
        assertEquals("Japan ETF · Europe ETF · Emerging ETF", filledBy(three, Pillar.LONG_TERM, hidden = false), "and 1 more would save nothing")
        val two = r.copy(sources = r.sources.filter { it.source.name in names.take(2) })
        assertEquals("Emerging ETF · World ETF", filledBy(two, Pillar.LONG_TERM, hidden = false))
    }

    @Test fun aDebtIsPlacedAsADebt() {
        val r = Pillars.of(
            PillarsInput(listOf(account(1, "Main", 4_200_00), account(2, "Card", -300_00)), emptyList(), emptyMap(), emptyMap(), Spending(1_000_00, 6), today),
        )
        assertEquals("Account · Debt", places(r.share("Card")))
        // Main pays the card's 300 €, fills Liquidity's 3.000 € and puts its last 900 € in the emergency fund.
        assertEquals("Account · Liquidity, Emergency fund, Pays debts", places(r.share("Main")))
    }

    @Test fun theGoalsAreListedWithHowMuchOfEachIsCovered() {
        val wedding = Goal(1, "Wedding", 12_000_00, YearMonth(2027, 9))
        val r = worked().copy(goals = listOf(CoveredGoal(wedding, 7_450_00), CoveredGoal(wedding.copy(id = 2, name = "New car", amountCents = 9_000_00), 0)))
        assertEquals("2 goals", goalCount(r))
        assertEquals("1 goal", goalCount(r.copy(goals = r.goals.take(1))))
        assertNull(goalCount(r.copy(goals = emptyList())))
        assertEquals("1. Wedding · ${YearMonth(2027, 9).format("MMM yyyy").replace(' ', '\u00A0')}", goalLine(1, wedding))
        assertEquals("${eur("7.450")} of ${eur("12.000")}", coveredLine(r.goals[0], hidden = false))
        assertEquals("62%", coveredLine(r.goals[0], hidden = true))
        assertEquals("0%", coveredLine(r.goals[1], hidden = true))
        assertEquals("${eur("7.450")} covered", coverText(r.goals[0]))
        assertEquals("Not covered yet", coverText(r.goals[1]))
        assertEquals("Covered", coverText(CoveredGoal(wedding, 12_000_00)))
    }

    @Test fun plannedExpensesSayWhatTheyCoverOrWhyTheyCoverNothing() {
        val r = worked()
        val house = Goal(3, "House", 50_000_00, YearMonth(2040, 1))
        assertEquals("No goals yet", plannedBy(r, hidden = false))
        assertEquals("No goals within 10 years", plannedBy(r.copy(otherGoals = listOf(house)), hidden = false))
        assertEquals("No goals yet", plannedBy(r.copy(otherGoals = listOf(house.copy(done = true))), hidden = false), "a goal done is no goal to come")
        val wedding = CoveredGoal(Goal(1, "Wedding", 12_000_00, YearMonth(2027, 9)), 0)
        assertEquals("1 goal", plannedBy(r.copy(goals = listOf(wedding)), hidden = false))
    }

    @Test fun plannedExpensesUnderTheirGoalsHaveSomeToGoAndUnderATypedAmountAreUnder() {
        // The worked example with goals of 21.000 €, its 7.450 € of idle cash in them.
        val goals = worked().let { it.copy(targets = it.targets + (Pillar.PLANNED to 21_000_00L)) }
        val holding = goals.copy(sources = goals.sources.map { s ->
            if (s.idleCents > 0) s.copy(inPillar = s.inPillar + (Pillar.PLANNED to s.idleCents), idleCents = 0) else s
        })
        assertEquals("${eur("13.550")} to go", statusLine(holding, Pillar.PLANNED, hidden = false))
        assertEquals("To go", statusLine(holding, Pillar.PLANNED, hidden = true))
        val typed = holding.copy(chosen = PillarTargets(planned = Target.Amount(21_000_00)))
        assertEquals("${eur("13.550")} under", statusLine(typed, Pillar.PLANNED, hidden = false))
        assertEquals("Under", statusLine(typed, Pillar.PLANNED, hidden = true))
    }

    @Test fun withGoalsButNoTargetsBeforeThemTheGoalsSayWhatTheyWaitFor() {
        val waiting = Pillars.of(
            PillarsInput(
                listOf(account(1, "Main", 4_200_00)), emptyList(), emptyMap(), emptyMap(), null, today,
                goals = listOf(Goal(1, "Wedding", 12_000_00, YearMonth(2027, 9))),
            ),
        )
        assertEquals(
            "Covered once Liquidity and the emergency fund have targets: 3 months of expenses, or amounts you type in Targets and choices.",
            goalsWait(waiting),
        )
        assertEquals("Your cash, until the pillars have targets to fill.", idleLine(waiting))
        assertNull(goalsWait(worked()))
    }

    /**
     * Pillars on 1.000 € a month that hold [amounts] and leave [idle] cash, against targets of 3.000 €, 6.000 € and
     * [planned] € with the usual 10% margins, Planned expenses' target being the goals or, with [typed], an amount typed
     * in the settings.
     */
    private fun standing(vararg amounts: Pair<Pillar, Long>, planned: Long = 2_000_00, typed: Boolean = false, idle: Long = 0) = PillarsResult(
        spending = Spending(1_000_00, 6),
        targets = mapOf(Pillar.LIQUIDITY to 3_000_00L, Pillar.EMERGENCY to 6_000_00L, Pillar.PLANNED to planned),
        sources = listOf(
            SourceShare(PillarSource.Cash(1, "Main", amounts.sumOf { it.second } + idle, AccountRole(AccountRole.Kind.EVERYDAY)), mapOf(*amounts), idleCents = idle),
        ),
        chosen = PillarTargets(planned = if (typed) Target.Amount(planned) else Target.Goals),
    )

    @Test fun theReminderSaysWhichPillarIsOutOfRangeAndByHowMuch() {
        val full = arrayOf(Pillar.LIQUIDITY to 3_000_00L, Pillar.EMERGENCY to 6_000_00L, Pillar.PLANNED to 2_000_00L)
        assertNull(pillarAlert(standing(*full), hidden = false))
        // 2.800 € is 200 € short, inside the 10% margin.
        assertNull(pillarAlert(standing(Pillar.LIQUIDITY to 2_800_00L, *full.drop(1).toTypedArray()), hidden = false))

        val under = standing(Pillar.LIQUIDITY to 2_600_00L, *full.drop(1).toTypedArray())
        assertEquals("Liquidity is ${Money.format(400_00, true)} under its target", pillarAlert(under, hidden = false))
        assertEquals("Liquidity is under its target", pillarAlert(under, hidden = true))
        val over = standing(Pillar.LIQUIDITY to 3_600_00L, *full.drop(1).toTypedArray())
        assertEquals("Liquidity is ${Money.format(600_00, true)} over its target", pillarAlert(over, hidden = false))
        assertEquals("Liquidity is over its target", pillarAlert(over, hidden = true))
        val emergency = standing(full[0], Pillar.EMERGENCY to 4_800_00L, full[2])
        assertEquals("Your emergency fund is ${Money.format(1_200_00, true)} under its target", pillarAlert(emergency, hidden = false))
    }

    @Test fun plannedExpensesSayTheyAreUnderOnlyWhileTheirTargetIsTyped() {
        val saving = arrayOf(Pillar.LIQUIDITY to 3_000_00L, Pillar.EMERGENCY to 6_000_00L, Pillar.PLANNED to 500_00L)
        assertNull(pillarAlert(standing(*saving), hidden = false), "saving towards the goals is how it is meant to be")
        assertEquals(
            "Planned expenses are ${Money.format(1_500_00, true)} under their target",
            pillarAlert(standing(*saving, typed = true), hidden = false),
        )
        val beyond = arrayOf(Pillar.LIQUIDITY to 3_000_00L, Pillar.EMERGENCY to 6_000_00L, Pillar.PLANNED to 2_500_00L)
        assertEquals("Planned expenses are ${Money.format(500_00, true)} over their target", pillarAlert(standing(*beyond), hidden = false))
        assertEquals("Planned expenses are over their target", pillarAlert(standing(*beyond, typed = true), hidden = true))
    }

    @Test fun severalPillarsOutOfRangeAreNamedTogetherWithoutAmounts() {
        val two = standing(Pillar.LIQUIDITY to 1_000_00L, Pillar.PLANNED to 2_000_00L)
        assertEquals("Liquidity and your emergency fund are out of range", pillarAlert(two, hidden = false))
        assertEquals("Liquidity and your emergency fund are out of range", pillarAlert(two, hidden = true))
        val three = standing(Pillar.LIQUIDITY to 1_000_00L, Pillar.PLANNED to 3_000_00L)
        assertEquals("Liquidity, your emergency fund and planned expenses are out of range", pillarAlert(three, hidden = false))
    }

    @Test fun idleCashOfAMonthOrMoreIsALineOfItsOwn() {
        val r = worked()
        assertEquals("${eur("7.450")} of cash is idle", pillarAlert(r, hidden = false))
        assertEquals("Some of your cash is idle", pillarAlert(r, hidden = true))
        val full = arrayOf(Pillar.LIQUIDITY to 3_000_00L, Pillar.EMERGENCY to 6_000_00L, Pillar.PLANNED to 2_000_00L)
        assertNull(pillarAlert(standing(*full, idle = 500_00), hidden = false), "less than a month's spending, as on the page")

        val over = standing(Pillar.LIQUIDITY to 3_600_00L, *full.drop(1).toTypedArray(), idle = 2_000_00)
        assertEquals("Liquidity is ${Money.format(600_00, true)} over its target\n${Money.format(2_000_00, true)} of cash is idle", pillarAlert(over, hidden = false))
        assertEquals("Liquidity is over its target\nSome of your cash is idle", pillarAlert(over, hidden = true))
    }

    @Test fun withoutTargetsTheReminderSaysNothingOfThePillars() {
        val r = Pillars.of(PillarsInput(listOf(account(1, "Main", 4_200_00)), emptyList(), emptyMap(), emptyMap(), null, today))
        assertNull(pillarAlert(r, hidden = false))
    }

    /**
     * The shape of a real check, with made-up amounts: 1.000 € a month; Main 1.000 € and Savings 2.000 € fill
     * Liquidity's 3.000 €, the broker's 3.000 € of cash half of the emergency fund's 6.000 €. The broker also holds a
     * World ETF of 10.000 € and an overnight-rate swap fund of [swap], which may be cash; with no fund data, both are
     * long-term.
     */
    private fun mayBeCash(swap: Long) = Pillars.of(
        PillarsInput(
            accounts = listOf(account(1, "Main", 1_000_00), account(2, "Savings", 2_000_00), account(3, "Broker", 3_000_00 + 10_000_00 + swap)),
            holdings = listOf(Holding(10, 3, "WORLD", "World ETF", 100.0, 10_000_00), Holding(11, 3, "XEON", "EUR Overnight Rate Swap", 100.0, swap)),
            quotes = emptyMap(), funds = emptyMap(), spending = Spending(1_000_00, 6), today = today,
        ),
    )

    @Test fun theEveningLineWaitsAsThePageDoesWhileAFundThatMayBeCashCouldFillTheShortfall() {
        // 3.000 € short, 2.400 € to come back into range: a swap fund of 5.000 € could do it, one of 2.000 € couldn't.
        val covered = mayBeCash(5_000_00)
        assertTrue(covered.investedWhileShortWaits)
        assertNull(pillarAlert(covered, hidden = false), "the page holds back its warning, and so does the evening")
        val short = mayBeCash(2_000_00)
        assertFalse(short.investedWhileShortWaits)
        assertEquals("Your emergency fund is ${eur("3.000")} under its target", pillarAlert(short, hidden = false))

        // Idle cash is still said while the shortfall waits.
        val idle = covered.copy(sources = covered.sources.map { if (it.source.name == "Main") it.copy(idleCents = 1_500_00) else it })
        assertEquals("${eur("1.500")} of cash is idle", pillarAlert(idle, hidden = false))
    }
}
