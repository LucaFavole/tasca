package app.tasca

import app.tasca.data.AccountBalance
import app.tasca.data.AccountHabit
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.domain.AccountRole
import app.tasca.domain.AssetClass
import app.tasca.domain.CategoryMonth
import app.tasca.domain.Confidence
import app.tasca.domain.HoldingKind
import app.tasca.domain.Pillar
import app.tasca.domain.PillarSource
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarsResult
import app.tasca.domain.SourceShare
import app.tasca.domain.Spending
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The four pillars worked out from made-up accounts, habits and holdings. */
class PillarsTest {
    private val today = LocalDate(2026, 12, 12)

    private fun account(id: Long, name: String, cents: Long, deleted: Boolean = false) = AccountBalance(id, name, 0, "wallet", 0, deleted, "A$id", cents)

    /** 100 units of [symbol] bought from [account] for [cost], worth [value] at its quote. */
    private fun held(id: Long, account: Long, symbol: String, name: String, cost: Long) = Holding(id, account, symbol, name, 100.0, cost)

    private fun quote(symbol: String, value: Long) = Quote(symbol, value / 10_000.0, null, "EUR", 1.0, 1)

    private fun extraEtf(vararg mix: Pair<AssetClass, Double>) = Fund("X", extraEtf = LookThrough(assets = mapOf(*mix), fetchedAt = 1))

    private fun yahoo(vararg mix: Pair<AssetClass, Double>) = Fund("X", yahoo = FundProfile(assets = mapOf(*mix), fetchedAt = 1))

    private val moneyMarket = extraEtf(AssetClass.CASH to 1.0)
    private val equity = extraEtf(AssetClass.STOCKS to 0.99, AssetClass.CASH to 0.01)

    private fun PillarsResult.of(name: String): SourceShare = sources.single {
        when (val s = it.source) {
            is PillarSource.Cash -> s.name
            is PillarSource.Held -> s.name
        } == name
    }

    private fun PillarsResult.role(name: String) = (of(name).source as PillarSource.Cash).role

    /**
     * Works out [input]'s pillars and checks no money is lost: every source is all in pillars, idle or paying debts.
     * Account cash is never long-term.
     */
    private fun pillars(input: PillarsInput): PillarsResult {
        val r = Pillars.of(input)
        r.sources.forEach { s ->
            if (s.source.cents >= 0) assertEquals(s.source.cents, s.inPillar.values.sum() + s.idleCents + s.debtCents, s.toString())
            if (s.source is PillarSource.Cash) assertNull(s.inPillar[Pillar.LONG_TERM], "account cash in long-term: $s")
        }
        assertEquals(
            r.totalCents, Pillar.entries.sumOf { r.amount(it) } + r.idleCents + r.sources.sumOf { it.debtCents } + r.sources.sumOf { minOf(it.source.cents, 0) },
        )
        return r
    }

    private fun PillarsResult.amounts() = Pillar.entries.map { amount(it) }

    /**
     * The plan's worked example: Main pays 85% of the spending, Savings 15% with money moved in every month; a money
     * market ETF and two equity ETFs bought from Broker, whose cash is all invested; 1.950 € a month; two goals.
     */
    private fun worked(savings: Long = 14_800_00, mm: Fund? = moneyMarket, planned: Long = 21_000_00) = PillarsInput(
        accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", savings), account(3, "Broker", 25_000_00)),
        habits = listOf(AccountHabit(1, 85_000, 0), AccountHabit(2, 15_000, 6), AccountHabit(3, 0, 6)),
        holdings = listOf(
            held(10, 3, "MM", "Money market ETF", 6_000_00),
            held(11, 3, "WORLD", "World ETF", 15_000_00),
            held(12, 3, "EM", "Emerging ETF", 4_000_00),
        ),
        quotes = mapOf("MM" to quote("MM", 6_000_00), "WORLD" to quote("WORLD", 18_500_00), "EM" to quote("EM", 4_300_00)),
        funds = listOfNotNull(mm?.let { "MM" to it }, "WORLD" to equity, "EM" to equity).toMap(),
        spending = Spending(1_950_00, 6),
        today = today,
        plannedCents = planned,
    )

    // Monthly spending

    private fun row(month: String, category: Long, cents: Long, count: Int = 1) = CategoryMonth(month, category, "", 0, "other", cents, count)

    private val rent = 1L
    private val food = 2L
    private val fees = 3L

    @Test fun theSpendingIsTheMiddleOfTheLastSixCompleteMonthsWithExpensesRentIncluded() {
        val rows = listOf(
            row("2026-04", food, 9_999_00),
            row("2026-05", rent, 700_00), row("2026-05", food, 1_180_00),
            row("2026-06", rent, 700_00), row("2026-06", food, 1_250_00),
            row("2026-07", food, 2_010_00),
            row("2026-08", fees, 40_00),
            row("2026-09", food, 1_920_00),
            row("2026-10", food, 3_400_00),
            row("2026-11", food, 1_990_00), row("2026-11", fees, 500_00),
            row("2026-12", food, 5_000_00),
        )
        assertEquals(
            Spending(1_970_00, 6), Pillars.spending(rows, setOf(fees), today),
            "1.880, 1.950, 2.010, 1.920, 3.400 and 1.990: the holiday doesn't pull it up as it would an average of 2.192; " +
                "April is older than the six, August had only a fee, December isn't over",
        )
        assertEquals(Spending(1_980_00, 6), Pillars.spending(rows, emptySet(), today), "with the fees, August counts as 40 € and April drops out")
    }

    @Test fun rentPaidEveryFewMonthsIsAveragedOverTheMonths() {
        // 1.500 € of rent in June and September, and 1.000 € of food every month.
        val rows = listOf("06", "07", "08", "09", "10", "11").flatMap { m ->
            listOf(row("2026-$m", food, 1_000_00)) + listOfNotNull(row("2026-$m", rent, 1_500_00).takeIf { m == "06" || m == "09" })
        }
        assertEquals(Spending(1_500_00, 6, rentCents = 500_00), Pillars.spending(rows, emptySet(), today, rent = rent), "1.000 € and 3.000 € of rent over 6 months")
        assertEquals(Spending(1_000_00, 6), Pillars.spending(rows, emptySet(), today), "the middle alone falls on a month without rent")
    }

    @Test fun thereIsNoSpendingBeforeThreeCompleteMonths() {
        val two = listOf(row("2026-10", food, 1_800_00), row("2026-11", food, 2_000_00), row("2026-12", food, 900_00))
        assertNull(Pillars.spending(two, emptySet(), today), "December isn't complete")
        assertEquals(Spending(1_800_00, 3), Pillars.spending(two + row("2026-01", food, 1_500_00), emptySet(), today))
        assertNull(Pillars.spending(listOf(row("2026-09", fees, 10_00)) + two, setOf(fees), today), "a month of only fees has no expenses")
    }

    @Test fun aMonthLoggedOnlyInPartDoesNotCount() {
        val full = listOf(row("2026-09", food, 1_800_00, 30), row("2026-10", food, 2_000_00, 28), row("2026-11", food, 1_900_00, 31))
        assertEquals(
            Spending(1_900_00, 3), Pillars.spending(listOf(row("2026-08", food, 300_00, 3)) + full, emptySet(), today),
            "logging began late in August: 3 expenses against a usual 30",
        )
        assertNull(Pillars.spending(listOf(row("2026-09", food, 300_00, 3)) + full.drop(1), emptySet(), today), "two full months and a thin one")
    }

    @Test fun theSpendingAndTheHabitsReadTheCompleteMonthsBeforeToday() {
        assertEquals(LocalDate(2025, 12, 1) to LocalDate(2026, 11, 30), Pillars.spendingWindow(today))
        assertEquals(LocalDate(2026, 6, 1) to LocalDate(2026, 11, 30), Pillars.habitWindow(today))
        assertEquals(LocalDate(2026, 7, 1) to LocalDate(2026, 12, 31), Pillars.habitWindow(LocalDate(2027, 1, 1)))
    }

    @Test fun aTradesFeesTaxAndLossesAreLeftOutOfTheSpendingButNotItsGains() {
        fun category(id: Long, name: String, kind: CategoryKind = CategoryKind.EXPENSE) = Category(id, name, kind, 0, "other")
        val categories = listOf(
            category(1, "Commissioni"), category(2, "Tasse "), category(3, "minusvalenze"),
            category(4, "Plusvalenze", CategoryKind.INCOME), category(5, "Tasse", CategoryKind.INCOME), category(6, "Casa"),
        )
        assertEquals(setOf(1L, 2L, 3L), Pillars.tradeCategories(categories))
    }

    // Accounts

    @Test fun theAccountThatPaysMostIsTheEverydayOneAndOneThatPaysLittleIsSavings() {
        val r = pillars(worked())
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.SURE, 85, 0), r.role("Main"))
        assertEquals(AccountRole(AccountRole.Kind.SAVINGS, Confidence.SURE, 15, 6), r.role("Savings"), "money moves in every month")
    }

    @Test fun theShareShownIsTheOneTheThresholdsRead() {
        val close = worked().copy(habits = listOf(AccountHabit(1, 596, 0), AccountHabit(2, 404, 6)))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.LIKELY, 59, 0), pillars(close).role("Main"), "59,6% isn't 60%")
        val under = worked().copy(habits = listOf(AccountHabit(1, 804, 0), AccountHabit(2, 196, 0)))
        assertEquals(AccountRole(AccountRole.Kind.SAVINGS, Confidence.LIKELY, 19, 0), pillars(under).role("Savings"), "19,6% is under 20%")
    }

    @Test fun aCardPaidOffEveryMonthIsNotTheEverydayAccount() {
        val input = worked().copy(
            accounts = listOf(account(1, "Card", 0), account(2, "Main", 2_000_00)),
            habits = listOf(AccountHabit(1, 70_000, 0), AccountHabit(2, 30_000, 0)),
            holdings = emptyList(),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.LIKELY, 30, 0), r.role("Main"))
        assertTrue(r.sources.none { (it.source as? PillarSource.Cash)?.name == "Card" }, "nothing in it")
    }

    @Test fun anAccountThatPaysLittleWithoutMoneyMovedInIsLikelySavings() {
        val r = pillars(worked().copy(habits = listOf(AccountHabit(1, 85_000, 0), AccountHabit(2, 15_000, 3))))
        assertEquals(AccountRole(AccountRole.Kind.SAVINGS, Confidence.LIKELY, 15, 3), r.role("Savings"))
    }

    @Test fun aCardToppedUpEveryMonthThatPaysAFairPartIsNotSavings() {
        val input = worked().copy(
            accounts = listOf(account(1, "Main", 4_200_00), account(2, "Card", 300_00)),
            habits = listOf(AccountHabit(1, 55_000, 0), AccountHabit(2, 45_000, 6)),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.LIKELY, 55, 0), r.role("Main"), "no account pays 60%")
        assertEquals(AccountRole(AccountRole.Kind.OTHER, Confidence.SURE, 45, 6), r.role("Card"))
    }

    @Test fun onATieTheAccountAddedFirstIsTheEverydayOneAndFillsLiquidityFirst() {
        val input = worked().copy(
            accounts = listOf(account(1, "First", 3_000_00), account(2, "Second", 3_000_00)),
            habits = listOf(AccountHabit(2, 50_000, 0), AccountHabit(1, 50_000, 0)),
            holdings = emptyList(),
            plannedCents = 0,
        )
        val r = pillars(input)
        assertEquals(AccountRole.Kind.EVERYDAY, r.role("First").kind)
        assertEquals(Confidence.LIKELY, r.role("First").confidence)
        assertEquals(AccountRole.Kind.OTHER, r.role("Second").kind)
        assertEquals(mapOf(Pillar.LIQUIDITY to 3_000_00L), r.of("First").inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 2_850_00L, Pillar.EMERGENCY to 150_00L), r.of("Second").inPillar)
    }

    @Test fun theEverydayAccountPaysTheMostExpensesNotTheBiggest() {
        // Savings pays the rent, three big expenses; Main pays everything else.
        val r = pillars(worked().copy(habits = listOf(AccountHabit(1, 117, 0), AccountHabit(2, 3, 0))))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.SURE, 97, 0), r.role("Main"))
        assertEquals(AccountRole(AccountRole.Kind.SAVINGS, Confidence.LIKELY, 2, 0), r.role("Savings"))
    }

    @Test fun anAccountHoldingInvestmentsIsAnInvestmentAccountWhoseCashComesLast() {
        // Broker gets money moved in every month to invest, pays few expenses and keeps 1.000 € in cash.
        val input = worked(planned = 0).copy(
            accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", 3_000_00), account(3, "Broker", 6_000_00)),
            habits = listOf(AccountHabit(1, 85, 0), AccountHabit(2, 10, 6), AccountHabit(3, 5, 6)),
            holdings = listOf(held(11, 3, "WORLD", "World ETF", 5_000_00)),
            quotes = mapOf("WORLD" to quote("WORLD", 5_000_00)),
            spending = Spending(800_00, 6),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.INVESTMENT, Confidence.SURE, 5, 6), r.role("Broker"), "not savings, though money moves in")
        assertEquals(AccountRole.Kind.SAVINGS, r.role("Savings").kind)
        // The emergency fund's 4.800 € come from Savings and what Liquidity left in Main, before Broker's cash.
        assertEquals(mapOf(Pillar.EMERGENCY to 3_000_00L), r.of("Savings").inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 2_400_00L, Pillar.EMERGENCY to 1_800_00L), r.of("Main").inPillar)
        assertEquals(SourceShare(r.of("Broker").source, emptyMap(), idleCents = 1_000_00), r.of("Broker"), "idle, never long-term")
        assertEquals(mapOf(Pillar.LONG_TERM to 5_000_00L), r.of("World ETF").inPillar)
    }

    @Test fun accountCashIsNeverLongTerm() {
        val inputs = mapOf(
            "the worked example" to worked(),
            "cash beyond the targets" to worked(planned = 0, savings = 90_000_00),
            "no spending" to worked().copy(spending = null),
            "a debt beyond the cash" to worked(planned = 0).copy(
                accounts = listOf(account(1, "Main", 100_00), account(4, "Card", -500_00), account(3, "Broker", 25_000_00)),
            ),
            "a deleted account" to worked(planned = 0).copy(accounts = worked().accounts + account(5, "Old", 20_000_00, deleted = true)),
            "an investment account's cash" to worked(planned = 0).copy(accounts = listOf(account(1, "Main", 4_200_00), account(3, "Broker", 40_000_00))),
        )
        for ((what, input) in inputs) {
            val cash = Pillars.of(input).sources.filter { it.source is PillarSource.Cash && it.source.cents > 0 }
            val inPillars = Pillar.entries.associateWith { p -> cash.sumOf { it.inPillar[p] ?: 0 } }
            assertEquals(0L, inPillars.getValue(Pillar.LONG_TERM), what)
            assertEquals(cash.sumOf { it.source.cents }, inPillars.values.sum() + cash.sumOf { it.idleCents + it.debtCents }, "$what: all of it is somewhere")
        }
    }

    @Test fun aDeletedAccountCountsInTheTotalButIsNeverTheEverydayOne() {
        val input = worked().copy(
            accounts = listOf(account(1, "Old", 500_00, deleted = true), account(2, "Main", 4_200_00)),
            habits = listOf(AccountHabit(1, 90_000, 0), AccountHabit(2, 10_000, 0)),
            holdings = emptyList(),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, Confidence.SURE, 100, 0), r.role("Main"), "of what the accounts still open paid")
        assertEquals(4_700_00, r.totalCents)
        assertTrue((r.of("Old").source as PillarSource.Cash).deleted, "so the page can say it is deleted and still holds money")
        assertFalse((r.of("Main").source as PillarSource.Cash).deleted)
    }

    @Test fun aHoldingWithoutAPriceCountsAtCostAndSaysSo() {
        val r = pillars(worked().copy(quotes = worked().quotes - "EM"))
        val em = r.of("Emerging ETF").source as PillarSource.Held
        assertEquals(4_000_00, em.cents, "what it cost")
        assertTrue(em.atCost)
        assertFalse((r.of("World ETF").source as PillarSource.Held).atCost)
    }

    @Test fun withoutSpendingNothingIsSortedAndEveryRoleIsAGuess() {
        val r = pillars(worked().copy(spending = null))
        assertTrue(r.targets.isEmpty())
        assertEquals(Confidence.GUESS, r.role("Main").confidence)
        assertEquals(AccountRole.Kind.OTHER, r.role("Savings").kind)
        assertEquals(listOf(0L, 0L, 0L, 22_800_00L), r.amounts(), "holdings other than cash are long-term still")
        assertEquals(25_000_00, r.idleCents, "account cash and the money market fund")
        assertNull(r.next)
        assertFalse(r.idleNotable)
        assertFalse(r.investedWhileShort)
        assertEquals(0, r.beyondCents)
    }

    // Holdings

    private fun kind(name: String, fund: Fund?) = Pillars.holdingKind(name, fund, today)

    @Test fun extraEtfSaysSurelyWhatAFundIs() {
        assertEquals(HoldingKind(HoldingKind.Kind.CASH_LIKE, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF), kind("Some fund", extraEtf(AssetClass.CASH to 0.95)))
        assertEquals(HoldingKind(HoldingKind.Kind.BOND, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF), kind("Some fund", extraEtf(AssetClass.BONDS to 0.98)))
        assertEquals(HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF), kind("World", equity))
        assertEquals(
            HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF, HoldingKind.Suggestion.CashLike(HoldingKind.Clue.NAME)),
            kind("Overnight Equity Tilt", equity), "a money market word in the name stays a suggestion, against extraETF",
        )
        assertEquals(HoldingKind.Kind.LONG_TERM, kind("Mix", extraEtf(AssetClass.CASH to 0.89, AssetClass.BONDS to 0.11)).kind, "just short of 90% cash")
        assertEquals(HoldingKind.Kind.CASH_LIKE, kind("Mix", extraEtf(AssetClass.CASH to 0.6 + 0.3)).kind, "0,6 + 0,3 is 0,8999… yet 90%")
    }

    @Test fun yahooAloneIsOnlyLikelyAndItsCashOnlyASuggestion() {
        assertEquals(HoldingKind(HoldingKind.Kind.BOND, Confidence.LIKELY, HoldingKind.Clue.YAHOO), kind("Aggregate", yahoo(AssetClass.BONDS to 0.9)))
        assertEquals(
            HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.LIKELY, HoldingKind.Clue.YAHOO, HoldingKind.Suggestion.CashLike(HoldingKind.Clue.YAHOO)),
            kind("Liquidity fund", yahoo(AssetClass.CASH to 0.97)),
        )
        assertEquals(HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.SURE, HoldingKind.Clue.YAHOO), kind("World", yahoo(AssetClass.STOCKS to 1.0)))
    }

    @Test fun aSwapMoneyMarketEtfThatYahooReadsAsStocksIsSuggestedByItsName() {
        assertEquals(
            HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.SURE, HoldingKind.Clue.YAHOO, HoldingKind.Suggestion.CashLike(HoldingKind.Clue.NAME)),
            kind("Xtrackers II EUR Overnight Rate Swap", yahoo(AssetClass.STOCKS to 0.95, AssetClass.OTHER to 0.05)),
        )
        assertEquals(
            HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.LIKELY, HoldingKind.Clue.NAME, HoldingKind.Suggestion.CashLike(HoldingKind.Clue.NAME)),
            kind("Xtrackers II EUR Overnight Rate Swap", null), "with no fund data, by its name alone",
        )
        for (name in listOf("Fondo monetario", "Amundi €STR", "Geldmarkt Fonds", "Money Market Fund")) {
            assertEquals(HoldingKind.Suggestion.CashLike(HoldingKind.Clue.NAME), kind(name, null).suggestion, name)
        }
    }

    @Test fun withoutFundDataAHoldingIsLongTermAsAGuess() {
        assertEquals(HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.GUESS, HoldingKind.Clue.NO_FUND_DATA), kind("World", null))
        assertEquals(
            HoldingKind(HoldingKind.Kind.LONG_TERM, Confidence.GUESS, HoldingKind.Clue.NO_FUND_DATA), kind("World", Fund("X")),
            "a fund never updated has empty mixes",
        )
        assertEquals(
            HoldingKind.Kind.LONG_TERM, kind("Fund", Fund("X", extraEtf = LookThrough(assets = mapOf(AssetClass.CASH to 1.0)))).kind,
            "a mix without a fetch time isn't fund data",
        )
    }

    @Test fun aBondFundThatSaysItMaturesWithinTenYearsIsSuggestedForPlannedExpenses() {
        assertEquals(
            HoldingKind(HoldingKind.Kind.BOND, Confidence.SURE, HoldingKind.Clue.EXTRA_ETF, HoldingKind.Suggestion.Planned(2028)),
            kind("iShares iBonds Dec 2028 Term EUR Corp", extraEtf(AssetClass.BONDS to 0.99)),
        )
        assertEquals(
            HoldingKind(HoldingKind.Kind.BOND, Confidence.LIKELY, HoldingKind.Clue.NAME, HoldingKind.Suggestion.Planned(2031)),
            kind("BTP 2031", null), "with no fund data, by its name",
        )
        assertEquals(HoldingKind.Suggestion.Planned(null), kind("Target Maturity Bond", yahoo(AssetClass.BONDS to 1.0)).suggestion)
        assertNull(kind("Bond 2040", extraEtf(AssetClass.BONDS to 1.0)).suggestion, "beyond ten years, long-term")
        assertNull(kind("Bond 2025", extraEtf(AssetClass.BONDS to 1.0)).suggestion, "already matured")
        assertNull(kind("Aggregate Bond", extraEtf(AssetClass.BONDS to 1.0)).suggestion, "no maturity: long-term")
        assertNull(kind("Target Date 2030", equity).suggestion, "only a bond fund matures")
        assertNull(kind("Fund 20300", extraEtf(AssetClass.BONDS to 1.0)).suggestion, "no year in a longer number")
    }

    // The cascade

    @Test fun theWorkedExampleSplitsSavingsAcrossThreePillars() {
        val r = pillars(worked())
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_850_00L, Pillar.EMERGENCY to 11_700_00L, Pillar.PLANNED to 21_000_00L), r.targets)
        assertEquals(mapOf(Pillar.LIQUIDITY to 4_200_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.EMERGENCY to 5_700_00L, Pillar.PLANNED to 7_450_00L), r.of("Savings").inPillar)
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("Money market ETF").inPillar, "the emergency fund takes cash-like holdings first")
        assertEquals(mapOf(Pillar.LONG_TERM to 18_500_00L), r.of("World ETF").inPillar)
        assertEquals(mapOf(Pillar.LONG_TERM to 4_300_00L), r.of("Emerging ETF").inPillar)
        assertTrue(r.sources.none { it.source is PillarSource.Cash && (it.source as PillarSource.Cash).name == "Broker" }, "all its cash is invested")

        assertEquals(listOf(5_850_00L, 11_700_00L, 7_450_00L, 22_800_00L), r.amounts())
        assertEquals(0, r.idleCents)
        assertEquals(47_800_00, r.totalCents, "the net worth")
        assertEquals(listOf(0L, 0L, 13_550_00L, 0L), Pillar.entries.map { r.short(it) })
        assertEquals(Pillar.PLANNED, r.next)
        assertFalse(r.investedWhileShort)
        assertEquals(0, r.beyondCents)
        assertEquals(listOf(12, 24, 16, 48, 0), r.percents())
    }

    /** [input] with the money market ETF called [name]. */
    private fun mmCalled(input: PillarsInput, name: String) = input.copy(holdings = input.holdings.map { if (it.symbol == "MM") it.copy(name = name) else it })

    @Test fun aShortEmergencyFundWhileMoneyIsInvestedIsCalledOut() {
        // The money market ETF is an equity fund by name and by its fund data.
        val r = pillars(mmCalled(worked(savings = 6_300_00, mm = equity, planned = 0), "Dividend ETF"))
        assertEquals(listOf(5_850_00L, 4_650_00L, 0L, 28_800_00L), r.amounts())
        assertEquals(7_050_00, r.short(Pillar.EMERGENCY))
        assertTrue(r.investedWhileShort)
        assertEquals(Pillar.EMERGENCY, r.next)
    }

    @Test fun aMoneyMarketFundWithoutFundDataIsLongTermUntilTheSuggestionIsAnswered() {
        val r = pillars(worked(mm = null).copy(holdings = worked().holdings.map { if (it.symbol == "MM") it.copy(name = "EUR Overnight Rate Swap") else it }))
        val mm = r.of("EUR Overnight Rate Swap")
        assertEquals(HoldingKind.Suggestion.CashLike(HoldingKind.Clue.NAME), (mm.source as PillarSource.Held).kind.suggestion)
        assertEquals(mapOf(Pillar.LONG_TERM to 6_000_00L), mm.inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.EMERGENCY to 11_700_00L, Pillar.PLANNED to 1_450_00L), r.of("Savings").inPillar)
        assertEquals(listOf(5_850_00L, 11_700_00L, 1_450_00L, 28_800_00L), r.amounts())
        assertEquals(listOf(mm.source), r.pending)
    }

    @Test fun aHoldingThatMayBeCashHoldsTheWarningAboutInvestingWhileShort() {
        // Savings at 6.300 €: the emergency fund is 7.050 € short, and the money market fund has no fund data.
        val r = pillars(mmCalled(worked(savings = 6_300_00, mm = null, planned = 0), "EUR Overnight Rate Swap"))
        assertTrue(r.short(Pillar.EMERGENCY) > 0)
        assertFalse(r.investedWhileShort, "counted as cash, it would fill the emergency fund")
        assertTrue(r.investedWhileShortWaits)
        val against = pillars(worked(savings = 6_300_00, mm = equity, planned = 0))
        assertEquals(1, against.pending.size, "its name says money market, though its fund data doesn't")
        assertFalse(against.investedWhileShort)
        val equity = pillars(mmCalled(worked(savings = 6_300_00, mm = equity, planned = 0), "Dividend ETF"))
        assertTrue(equity.pending.isEmpty())
        assertTrue(equity.investedWhileShort, "nothing to wait for")
        assertFalse(equity.investedWhileShortWaits)
    }

    @Test fun cashLeftAfterTheFirstThreeIsIdleAndPointedOutFromAMonthOfSpending() {
        val r = pillars(worked(planned = 0))
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.EMERGENCY to 5_700_00L), r.of("Savings").inPillar)
        assertEquals(7_450_00, r.of("Savings").idleCents)
        assertTrue(r.idleNotable)
        assertEquals(Pillar.LONG_TERM, r.next, "nothing is short")
        assertEquals(listOf(12, 24, 0, 48, 16), r.percents())

        val month = pillars(worked(savings = 9_300_00, planned = 0))
        assertEquals(1_950_00, month.idleCents)
        assertTrue(month.idleNotable, "a month of spending")
        assertFalse(pillars(worked(savings = 9_000_00, planned = 0)).idleNotable, "1.650 € is under a month")
    }

    @Test fun theEmergencyFundTakesAccountCashBeforePlannedExpensesDo() {
        val input = worked(planned = 500_00).copy(accounts = listOf(account(1, "Main", 6_000_00), account(3, "Broker", 25_000_00)))
        val r = pillars(input)
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_850_00L, Pillar.EMERGENCY to 150_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("Money market ETF").inPillar)
        assertEquals(5_550_00, r.short(Pillar.EMERGENCY))
        assertEquals(500_00, r.short(Pillar.PLANNED))
    }

    @Test fun aCashLikeHoldingLeftAfterTheAccountsGoesToPlannedExpensesThenIdle() {
        val input = worked(planned = 500_00).copy(
            accounts = listOf(account(1, "Main", 1_500_00), account(3, "Broker", 25_000_00)),
            spending = Spending(500_00, 6),
        )
        val r = pillars(input)
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_500_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.EMERGENCY to 3_000_00L, Pillar.PLANNED to 500_00L), r.of("Money market ETF").inPillar)
        assertEquals(2_500_00, r.of("Money market ETF").idleCents)
        assertEquals(2_500_00, r.idleCents)
    }

    @Test fun debtsAreTakenFromTheEverydayAccountFirst() {
        val input = worked(planned = 0).copy(
            accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", 14_800_00), account(4, "Credit card", -700_00)),
            habits = listOf(AccountHabit(1, 50_000, 0), AccountHabit(2, 10_000, 6), AccountHabit(4, 40_000, 0)),
            holdings = emptyList(),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.DEBT, Confidence.SURE, 40, 0), r.role("Credit card"))
        assertEquals(AccountRole.Kind.EVERYDAY, r.role("Main").kind)
        assertEquals(SourceShare(r.of("Main").source, mapOf(Pillar.LIQUIDITY to 3_500_00L), debtCents = 700_00), r.of("Main"))
        assertEquals(mapOf(Pillar.LIQUIDITY to 2_350_00L, Pillar.EMERGENCY to 11_700_00L), r.of("Savings").inPillar)
        assertEquals(750_00, r.idleCents)
        assertTrue(r.of("Credit card").inPillar.isEmpty())
        assertEquals(18_300_00, r.totalCents)
    }

    @Test fun debtsBeyondTheCashLeaveNothingToSort() {
        val input = worked().copy(
            accounts = listOf(account(1, "Main", 100_00), account(4, "Credit card", -500_00)),
            habits = listOf(AccountHabit(1, 50_000, 0), AccountHabit(4, 50_000, 0)),
            holdings = emptyList(),
        )
        val r = pillars(input)
        assertEquals(100_00, r.of("Main").debtCents)
        assertEquals(listOf(0L, 0L, 0L, 0L), r.amounts())
        assertEquals(-400_00, r.totalCents)
        assertEquals(listOf(0, 0, 0, 0, 0), r.percents())
        assertEquals(5_850_00 + 11_700_00 + 21_000_00 + 400_00L, r.beyondCents)
    }

    @Test fun debtsBeyondTheAccountCashComeOutOfTheHoldings() {
        val input = worked(planned = 0).copy(
            accounts = listOf(account(1, "Main", 100_00), account(4, "Credit card", -500_00), account(3, "Broker", 25_000_00)),
            habits = listOf(AccountHabit(1, 50_000, 0), AccountHabit(4, 50_000, 0)),
        )
        val r = pillars(input)
        assertEquals(100_00, r.of("Main").debtCents)
        assertEquals(400_00, r.of("Money market ETF").debtCents, "cash-like holdings before the others")
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_600_00L), r.of("Money market ETF").inPillar)
        assertEquals(mapOf(Pillar.LONG_TERM to 18_500_00L), r.of("World ETF").inPillar)
        assertEquals(r.totalCents, Pillar.entries.sumOf { r.amount(it) } + r.idleCents, "the pillars add up to the net worth")
        assertEquals(28_400_00, r.totalCents)

        val world = pillars(
            input.copy(
                accounts = listOf(account(1, "Main", 100_00), account(4, "Credit card", -500_00), account(3, "Broker", 10_000_00)),
                holdings = listOf(held(11, 3, "WORLD", "World ETF", 10_000_00)),
                quotes = mapOf("WORLD" to quote("WORLD", 10_000_00)),
            ),
        )
        assertEquals(SourceShare(world.of("World ETF").source, mapOf(Pillar.LONG_TERM to 9_600_00L), debtCents = 400_00), world.of("World ETF"))
        assertEquals(listOf(0L, 0L, 0L, 9_600_00L), world.amounts(), "not 10.000 € above a net worth of 9.600 €")
        assertEquals(9_600_00, world.totalCents)
        assertEquals(listOf(0, 0, 0, 100, 0), world.percents())
    }

    @Test fun liquidityTakesCashLikeMoneyLeftWhenTheAccountsFallShort() {
        val input = worked(planned = 0).copy(
            accounts = listOf(account(1, "Main", 1_000_00), account(3, "Broker", 25_000_00)),
            spending = Spending(500_00, 6),
        )
        val r = pillars(input)
        assertEquals(mapOf(Pillar.LIQUIDITY to 500_00L, Pillar.EMERGENCY to 3_000_00L), r.of("Money market ETF").inPillar)
        assertEquals(0, r.short(Pillar.LIQUIDITY))
        assertEquals(2_500_00, r.idleCents)
        assertEquals(Pillar.LONG_TERM, r.next)
    }

    @Test fun targetsBeyondEverythingCountedAreCalledOut() {
        val input = worked(planned = 0).copy(accounts = listOf(account(1, "Main", 3_000_00)), holdings = emptyList())
        val r = pillars(input)
        assertEquals(14_550_00, r.beyondCents, "the first three need 17.550 €")
        assertEquals(2_850_00, r.short(Pillar.LIQUIDITY))
        assertEquals(Pillar.LIQUIDITY, r.next)
        assertFalse(r.investedWhileShort, "nothing invested")
    }

    @Test fun moreMonthsRaiseTheTargets() {
        val r = pillars(worked().copy(liquidityMonths = 2, emergencyMonths = 12))
        assertEquals(3_900_00, r.targets[Pillar.LIQUIDITY])
        assertEquals(23_400_00, r.targets[Pillar.EMERGENCY])
    }

    // Shares

    @Test fun sharesAreWholePercentsThatAddUpToAHundred() {
        assertEquals(listOf(34, 33, 33), Pillars.percents(listOf(1, 1, 1)), "the earlier part gets the point on a tie")
        assertEquals(listOf(12, 24, 16, 48, 0), Pillars.percents(listOf(5_850_00, 11_700_00, 7_450_00, 22_800_00, 0)), "not 12, 25, 16, 48")
        assertEquals(listOf(0, 100), Pillars.percents(listOf(-50, 20)), "a part below zero counts as none")
        assertEquals(listOf(0, 0), Pillars.percents(listOf(0, 0)))
        assertEquals(listOf(100), Pillars.percents(listOf(7)))
        for (parts in listOf(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L), listOf(999_999_99L, 1L, 1L), listOf(333L, 333L, 334L))) {
            assertEquals(100, Pillars.percents(parts).sum(), parts.toString())
        }
    }
}
