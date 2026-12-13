package app.tasca

import app.tasca.data.AccountBalance
import app.tasca.data.Category
import app.tasca.data.CategoryKind
import app.tasca.data.Fund
import app.tasca.data.FundProfile
import app.tasca.data.Goal
import app.tasca.data.Holding
import app.tasca.data.LookThrough
import app.tasca.data.Quote
import app.tasca.data.TypedDetails
import app.tasca.domain.AccountRole
import app.tasca.domain.AssetClass
import app.tasca.domain.CategoryMonth
import app.tasca.domain.Confidence
import app.tasca.domain.CoveredGoal
import app.tasca.domain.HoldingKind
import app.tasca.domain.Pillar
import app.tasca.domain.PillarStatus
import app.tasca.domain.PillarTargets
import app.tasca.domain.Target
import app.tasca.domain.PillarSource
import app.tasca.domain.Pillars
import app.tasca.domain.PillarsInput
import app.tasca.domain.PillarsResult
import app.tasca.domain.SourceShare
import app.tasca.domain.Spending
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The four pillars worked out from made-up accounts and holdings. */
class PillarsTest {
    private val today = LocalDate(2026, 12, 12)

    private fun account(id: Long, name: String, cents: Long, deleted: Boolean = false, pillar: Int? = null) =
        AccountBalance(id, name, 0, "wallet", 0, deleted, "A$id", cents, pillar)

    /** 100 units of [symbol] bought from [account] for [cost], worth [value] at its quote. */
    private fun held(id: Long, account: Long, symbol: String, name: String, cost: Long, pillar: Int? = null) = Holding(id, account, symbol, name, 100.0, cost, pillar)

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
     * Works out [input]'s pillars and checks no money is lost: every source is all in pillars, idle or paying debts,
     * and what is counted and what is left out make the net worth. Account cash is never long-term.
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
        val netWorth = input.accounts.sumOf { it.balanceCents } - input.holdings.sumOf { it.investedCents } +
            input.holdings.sumOf { it.valueCents(input.quotes[it.symbol]) }
        assertEquals(netWorth, r.totalCents + r.leftOut.sumOf { it.cents }, "counted and left out make the net worth")
        return r
    }

    private fun PillarsResult.amounts() = Pillar.entries.map { amount(it) }

    /** The worked example's goals: the Wedding, 12.000 € by September 2027, then a new car, 9.000 € by June 2028. */
    private val weddingAndCar = listOf(
        Goal(1, "Wedding", 12_000_00, YearMonth(2027, 9), position = 0),
        Goal(2, "New car", 9_000_00, YearMonth(2028, 6), position = 1),
    )

    /** One goal of [cents], due in a year. */
    private fun goal(cents: Long) = listOf(Goal(1, "Goal", cents, YearMonth(2027, 12)))

    /**
     * The plan's worked example: Main pays 85% of the spending, Savings 15% with money moved in every month; a money
     * market ETF and two equity ETFs bought from Broker, whose cash is all invested; 1.950 € a month; two goals.
     */
    private fun worked(savings: Long = 14_800_00, mm: Fund? = moneyMarket, goals: List<Goal> = weddingAndCar) = PillarsInput(
        accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", savings), account(3, "Broker", 25_000_00)),
        holdings = listOf(
            held(10, 3, "MM", "Money market ETF", 6_000_00),
            held(11, 3, "WORLD", "World ETF", 15_000_00),
            held(12, 3, "EM", "Emerging ETF", 4_000_00),
        ),
        quotes = mapOf("MM" to quote("MM", 6_000_00), "WORLD" to quote("WORLD", 18_500_00), "EM" to quote("EM", 4_300_00)),
        funds = listOfNotNull(mm?.let { "MM" to it }, "WORLD" to equity, "EM" to equity).toMap(),
        spending = Spending(1_950_00, 6),
        today = today,
        goals = goals,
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
            Spending(1_970_00, 6), Pillars.spending(rows, setOf(fees), today, rent = null),
            "1.880, 1.950, 2.010, 1.920, 3.400 and 1.990: the holiday doesn't pull it up as it would an average of 2.192; " +
                "April is older than the six, August had only a fee, December isn't over",
        )
        assertEquals(Spending(1_980_00, 6), Pillars.spending(rows, emptySet(), today, rent = null), "with the fees, August counts as 40 € and April drops out")
    }

    @Test fun rentPaidEveryFewMonthsIsAveragedOverTheMonths() {
        // 1.500 € of rent in June and September, and 1.000 € of food every month.
        val rows = listOf("06", "07", "08", "09", "10", "11").flatMap { m ->
            listOf(row("2026-$m", food, 1_000_00)) + listOfNotNull(row("2026-$m", rent, 1_500_00).takeIf { m == "06" || m == "09" })
        }
        assertEquals(Spending(1_500_00, 6, rentCents = 500_00), Pillars.spending(rows, emptySet(), today, rent = rent), "1.000 € and 3.000 € of rent over 6 months")
        assertEquals(Spending(1_000_00, 6), Pillars.spending(rows, emptySet(), today, rent = null), "the middle alone falls on a month without rent")
    }

    @Test fun thereIsNoSpendingBeforeThreeCompleteMonths() {
        val two = listOf(row("2026-10", food, 1_800_00), row("2026-11", food, 2_000_00), row("2026-12", food, 900_00))
        assertNull(Pillars.spending(two, emptySet(), today, rent = null), "December isn't complete")
        assertEquals(Spending(1_800_00, 3), Pillars.spending(two + row("2026-01", food, 1_500_00), emptySet(), today, rent = null))
        assertNull(Pillars.spending(listOf(row("2026-09", fees, 10_00)) + two, setOf(fees), today, rent = null), "a month of only fees has no expenses")
    }

    @Test fun aMonthLoggedOnlyInPartDoesNotCount() {
        val full = listOf(row("2026-09", food, 1_800_00, 30), row("2026-10", food, 2_000_00, 28), row("2026-11", food, 1_900_00, 31))
        assertEquals(
            Spending(1_900_00, 3), Pillars.spending(listOf(row("2026-08", food, 300_00, 3)) + full, emptySet(), today, rent = null),
            "logging began late in August: 3 expenses against a usual 30",
        )
        assertNull(Pillars.spending(listOf(row("2026-09", food, 300_00, 3)) + full.drop(1), emptySet(), today, rent = null), "two full months and a thin one")
    }

    @Test fun theSpendingReadsTheTwelveCompleteMonthsBeforeToday() {
        assertEquals(LocalDate(2025, 12, 1) to LocalDate(2026, 11, 30), Pillars.spendingWindow(today))
        assertEquals(LocalDate(2026, 1, 1) to LocalDate(2026, 12, 31), Pillars.spendingWindow(LocalDate(2027, 1, 1)))
    }

    @Test fun rentPaidOnceAYearIsAveragedOverTheYear() {
        // 1.000 € of food every month of the year, and 6.000 € of rent paid in March, outside the last 6 months.
        val rows = (1..12).map { today.yearMonth.minus(it, DateTimeUnit.MONTH).toString() }.flatMap { m ->
            listOf(row(m, food, 1_000_00)) + listOfNotNull(row(m, rent, 6_000_00).takeIf { m == "2026-03" })
        }
        assertEquals(Spending(1_500_00, 6, rentCents = 500_00), Pillars.spending(rows, emptySet(), today, rent = rent))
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

    @Test fun withoutADefaultAccountTheFirstWithMoneyIsTheEverydayOne() {
        val r = pillars(worked())
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), r.role("Main"))
        assertEquals(AccountRole(AccountRole.Kind.OTHER), r.role("Savings"))
    }

    @Test fun theDefaultAccountForExpensesIsTheEverydayOneAndFillsLiquidityFirst() {
        val r = pillars(worked(goals = emptyList()).copy(defaultAccount = 2))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY, fromSettings = true), r.role("Savings"))
        assertEquals(AccountRole(AccountRole.Kind.OTHER), r.role("Main"))
        // Savings fills Liquidity; the emergency fund takes the money market ETF, then Main, then what Savings has left.
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_850_00L, Pillar.EMERGENCY to 1_500_00L), r.of("Savings").inPillar)
        assertEquals(7_450_00, r.of("Savings").idleCents)
        assertEquals(mapOf(Pillar.EMERGENCY to 4_200_00L), r.of("Main").inPillar)
    }

    @Test fun aDefaultAccountDeletedGoneOrWithoutMoneyGivesWayToTheFirstWithMoney() {
        val deleted = pillars(worked().copy(accounts = worked().accounts + account(5, "Old", 1_000_00, deleted = true), defaultAccount = 5))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), deleted.role("Main"))
        assertEquals(AccountRole(AccountRole.Kind.OTHER), deleted.role("Old"))
        val empty = pillars(worked().copy(accounts = worked().accounts + account(5, "Card", 0), defaultAccount = 5))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), empty.role("Main"), "a card paid off every month, at zero")
        val below = pillars(worked().copy(accounts = worked().accounts + account(5, "Card", -300_00), defaultAccount = 5))
        assertEquals(AccountRole(AccountRole.Kind.DEBT), below.role("Card"))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), below.role("Main"))
        assertEquals(300_00, below.of("Main").debtCents, "the everyday account pays the debt first")
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), pillars(worked().copy(defaultAccount = 9)).role("Main"), "an account that is gone")
    }

    @Test fun anInvestmentAccountComesAfterTheOthersThoughListedFirst() {
        // Broker, first in the list, keeps 1.000 € in cash beside its ETF.
        val input = worked(goals = emptyList()).copy(
            accounts = listOf(account(3, "Broker", 6_000_00), account(1, "Main", 4_200_00), account(2, "Savings", 3_000_00)),
            holdings = listOf(held(11, 3, "WORLD", "World ETF", 5_000_00)),
            quotes = mapOf("WORLD" to quote("WORLD", 5_000_00)),
            spending = Spending(800_00, 6),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.INVESTMENT), r.role("Broker"))
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), r.role("Main"), "the first with money that isn't an investment account")
        // Liquidity's 2.400 € from Main; the emergency fund's 4.800 € from Savings, then Main, before Broker's cash.
        assertEquals(mapOf(Pillar.LIQUIDITY to 2_400_00L, Pillar.EMERGENCY to 1_800_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.EMERGENCY to 3_000_00L), r.of("Savings").inPillar)
        assertEquals(SourceShare(r.of("Broker").source, emptyMap(), idleCents = 1_000_00), r.of("Broker"), "idle, never long-term")
        assertEquals(mapOf(Pillar.LONG_TERM to 5_000_00L), r.of("World ETF").inPillar)
    }

    @Test fun anInvestmentAccountBelowZeroIsCoveredByItsOwnInvestmentsFirst() {
        // Broker's balance is 0, and it bought an ETF for 10.000 €: its cash is -10.000 €.
        val input = worked(goals = emptyList()).copy(
            accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", 14_800_00), account(3, "Broker", 0)),
            holdings = listOf(held(11, 3, "WORLD", "World ETF", 10_000_00)),
            quotes = mapOf("WORLD" to quote("WORLD", 10_000_00)),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.INVESTMENT), r.role("Broker"), "not a debt")
        assertEquals(SourceShare(r.of("World ETF").source, emptyMap(), debtCents = 10_000_00), r.of("World ETF"))
        assertEquals(0, r.of("Main").debtCents, "the other accounts' cash stays theirs")
        assertEquals(listOf(5_850_00L, 11_700_00L, 0L, 0L), r.amounts())
        assertEquals(1_450_00, r.idleCents)
        assertFalse(r.investedWhileShort)
        assertEquals(19_000_00, r.totalCents, "the net worth")

        // Worth 8.000 € after a loss: the other 2.000 € come out of the other accounts' cash, the everyday one first.
        val loss = pillars(input.copy(quotes = mapOf("WORLD" to quote("WORLD", 8_000_00))))
        assertEquals(8_000_00, loss.of("World ETF").debtCents)
        assertEquals(2_000_00, loss.of("Main").debtCents)
        assertEquals(17_000_00, loss.totalCents)
    }

    @Test fun accountCashIsNeverLongTerm() {
        val inputs = mapOf(
            "the worked example" to worked(),
            "cash beyond the targets" to worked(goals = emptyList(), savings = 90_000_00),
            "no spending" to worked().copy(spending = null),
            "a debt beyond the cash" to worked(goals = emptyList()).copy(
                accounts = listOf(account(1, "Main", 100_00), account(4, "Card", -500_00), account(3, "Broker", 25_000_00)),
            ),
            "a deleted account" to worked(goals = emptyList()).copy(accounts = worked().accounts + account(5, "Old", 20_000_00, deleted = true)),
            "an investment account's cash" to worked(goals = emptyList()).copy(accounts = listOf(account(1, "Main", 4_200_00), account(3, "Broker", 40_000_00))),
            "an investment account below zero" to worked(goals = emptyList()).copy(accounts = listOf(account(1, "Main", 4_200_00), account(3, "Broker", 0))),
            "a default account for expenses" to worked(goals = emptyList()).copy(defaultAccount = 2),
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
            holdings = emptyList(),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.EVERYDAY), r.role("Main"), "though Old comes first")
        assertEquals(4_700_00, r.totalCents)
        assertTrue((r.of("Old").source as PillarSource.Cash).deleted, "so the page can say it is deleted and still holds money")
        assertFalse((r.of("Main").source as PillarSource.Cash).deleted)
        assertEquals(listOf("Main", "Old"), r.sources.map { (it.source as PillarSource.Cash).name }, "deleted accounts after the open ones")
    }

    @Test fun aHoldingWithoutAPriceCountsAtCostAndSaysSo() {
        val r = pillars(worked().copy(quotes = worked().quotes - "EM"))
        val em = r.of("Emerging ETF").source as PillarSource.Held
        assertEquals(4_000_00, em.cents, "what it cost")
        assertTrue(em.atCost)
        assertFalse((r.of("World ETF").source as PillarSource.Held).atCost)
    }

    @Test fun withoutSpendingNothingInMonthsIsSorted() {
        val r = pillars(worked(goals = emptyList()).copy(spending = null))
        assertEquals(mapOf(Pillar.PLANNED to 0L), r.targets, "months have nothing to count")
        assertEquals(listOf(0L, 6_000_00L, 0L, 22_800_00L), r.amounts(), "the money market fund in the emergency fund, the rest long-term still")
        assertEquals(19_000_00, r.idleCents, "account cash")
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
        val r = pillars(mmCalled(worked(savings = 6_300_00, mm = equity, goals = emptyList()), "Dividend ETF"))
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

    @Test fun aHoldingThatMayBeCashHoldsTheWarningOnlyWhenItWouldFillTheShortfall() {
        // Savings at 7.500 €: the emergency fund is 5.850 € short, and the 6.000 € money market fund has no fund data.
        val r = pillars(mmCalled(worked(savings = 7_500_00, mm = null, goals = emptyList()), "EUR Overnight Rate Swap"))
        assertEquals(5_850_00, r.short(Pillar.EMERGENCY))
        assertFalse(r.investedWhileShort, "counted as cash, it would fill the emergency fund")
        assertTrue(r.investedWhileShortWaits)
        // Savings at 6.300 €: 7.050 € short of the target but 5.880 € under the range's 10.530 €, which the 6.000 € covers.
        val edge = pillars(mmCalled(worked(savings = 6_300_00, mm = null, goals = emptyList()), "EUR Overnight Rate Swap"))
        assertEquals(PillarStatus.Under(7_050_00), edge.status(Pillar.EMERGENCY))
        assertTrue(edge.investedWhileShortWaits, "what the range needs, not the target")
        // Savings at 6.000 €: 6.180 € under the range, which the 6.000 € wouldn't fill.
        val more = pillars(mmCalled(worked(savings = 6_000_00, mm = null, goals = emptyList()), "EUR Overnight Rate Swap"))
        assertEquals(1, more.pending.size)
        assertTrue(more.investedWhileShort)
        assertFalse(more.investedWhileShortWaits)
        // extraETF says it holds stocks: listed, as its name says money market, but extraETF is sure, so nothing waits.
        val against = pillars(worked(savings = 7_500_00, mm = equity, goals = emptyList()))
        assertEquals(1, against.pending.size)
        assertTrue(against.investedWhileShort)
        val equity = pillars(mmCalled(worked(savings = 6_300_00, mm = equity, goals = emptyList()), "Dividend ETF"))
        assertTrue(equity.pending.isEmpty())
        assertTrue(equity.investedWhileShort, "nothing to wait for")
        assertFalse(equity.investedWhileShortWaits)
    }

    @Test fun cashLeftAfterTheFirstThreeIsIdleAndPointedOutFromAMonthOfSpending() {
        val r = pillars(worked(goals = emptyList()))
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.EMERGENCY to 5_700_00L), r.of("Savings").inPillar)
        assertEquals(7_450_00, r.of("Savings").idleCents)
        assertTrue(r.idleNotable)
        assertEquals(Pillar.LONG_TERM, r.next, "nothing is short")
        assertEquals(listOf(12, 24, 0, 48, 16), r.percents())

        val month = pillars(worked(savings = 9_300_00, goals = emptyList()))
        assertEquals(1_950_00, month.idleCents)
        assertTrue(month.idleNotable, "a month of spending")
        assertFalse(pillars(worked(savings = 9_000_00, goals = emptyList())).idleNotable, "1.650 € is under a month")
    }

    @Test fun theEmergencyFundTakesAccountCashBeforePlannedExpensesDo() {
        val input = worked(goals = goal(500_00)).copy(accounts = listOf(account(1, "Main", 6_000_00), account(3, "Broker", 25_000_00)))
        val r = pillars(input)
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_850_00L, Pillar.EMERGENCY to 150_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("Money market ETF").inPillar)
        assertEquals(5_550_00, r.short(Pillar.EMERGENCY))
        assertEquals(500_00, r.short(Pillar.PLANNED))
    }

    @Test fun aCashLikeHoldingLeftAfterTheAccountsFillsPlannedExpensesAndTheRestStaysInTheEmergencyFund() {
        val input = worked(goals = goal(500_00)).copy(
            accounts = listOf(account(1, "Main", 1_500_00), account(3, "Broker", 25_000_00)),
            spending = Spending(500_00, 6),
        )
        val r = pillars(input)
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_500_00L), r.of("Main").inPillar)
        // 3.000 € fill the emergency fund, 500 € the goal; the last 2.500 € make the emergency fund over, never idle.
        assertEquals(mapOf(Pillar.EMERGENCY to 5_500_00L, Pillar.PLANNED to 500_00L), r.of("Money market ETF").inPillar)
        assertEquals(PillarStatus.Over(2_500_00), r.status(Pillar.EMERGENCY))
        assertEquals(0, r.idleCents)
    }

    @Test fun debtsAreTakenFromTheEverydayAccountFirst() {
        val input = worked(goals = emptyList()).copy(
            accounts = listOf(account(1, "Main", 4_200_00), account(2, "Savings", 14_800_00), account(4, "Credit card", -700_00)),
            holdings = emptyList(),
        )
        val r = pillars(input)
        assertEquals(AccountRole(AccountRole.Kind.DEBT), r.role("Credit card"))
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
        val input = worked(goals = emptyList()).copy(
            accounts = listOf(account(1, "Main", 100_00), account(4, "Credit card", -500_00), account(3, "Broker", 25_000_00)),
        )
        val r = pillars(input)
        assertEquals(100_00, r.of("Main").debtCents)
        assertEquals(400_00, r.of("Money market ETF").debtCents, "cash-like holdings before the others")
        assertEquals(mapOf(Pillar.EMERGENCY to 5_600_00L), r.of("Money market ETF").inPillar, "what is left of it, in the emergency fund only")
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

    @Test fun liquidityNeverTakesAMoneyMarketFundWhenTheAccountsFallShort() {
        val input = worked(goals = emptyList()).copy(
            accounts = listOf(account(1, "Main", 1_000_00), account(3, "Broker", 25_000_00)),
            spending = Spending(500_00, 6),
        )
        val r = pillars(input)
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("Money market ETF").inPillar, "all of it, 3.000 € beyond the target")
        assertEquals(500_00, r.short(Pillar.LIQUIDITY))
        assertEquals(PillarStatus.Over(3_000_00), r.status(Pillar.EMERGENCY))
        assertEquals(0, r.idleCents)
        assertEquals(Pillar.LIQUIDITY, r.next)
    }

    @Test fun targetsBeyondEverythingCountedAreCalledOut() {
        val input = worked(goals = emptyList()).copy(accounts = listOf(account(1, "Main", 3_000_00)), holdings = emptyList())
        val r = pillars(input)
        assertEquals(14_550_00, r.beyondCents, "the first three need 17.550 €")
        assertEquals(2_850_00, r.short(Pillar.LIQUIDITY))
        assertEquals(Pillar.LIQUIDITY, r.next)
        assertFalse(r.investedWhileShort, "nothing invested")
    }

    @Test fun withoutSpendingATypedAmountAndTheGoalsStillHaveTargets() {
        val r = pillars(worked(goals = goal(5_000_00)).copy(spending = null, targets = PillarTargets(liquidity = Target.Amount(4_000_00))))
        assertEquals(mapOf(Pillar.LIQUIDITY to 4_000_00L, Pillar.PLANNED to 5_000_00L), r.targets, "the emergency fund's months need the spending")
        assertEquals(listOf(4_000_00L, 6_000_00L, 0L, 22_800_00L), r.amounts(), "planned expenses wait for the emergency fund's target; the money market fund is there all the same")
        assertEquals(listOf(Pillar.LIQUIDITY), r.filling)
        assertNull(r.status(Pillar.EMERGENCY))
        assertEquals(PillarStatus.InRange, r.status(Pillar.LIQUIDITY))
    }

    @Test fun oneTargetCanBeChangedWithItsMarginLeavingTheOthers() {
        val t = PillarTargets().with(Pillar.EMERGENCY, Target.Amount(9_000_00), 20)
        assertEquals(PillarTargets(emergency = Target.Amount(9_000_00), margins = mapOf(Pillar.LIQUIDITY to 10, Pillar.EMERGENCY to 20, Pillar.PLANNED to 10)), t)
        assertEquals(Target.Goals, t.with(Pillar.PLANNED, Target.Goals, 10).planned)
        assertEquals(t, t.with(Pillar.LONG_TERM, Target.Amount(1), 30), "long-term has no target")
        assertEquals(1..12, PillarTargets.monthsRange(Pillar.LIQUIDITY))
        assertEquals(3..12, PillarTargets.monthsRange(Pillar.EMERGENCY))
        assertNull(PillarTargets.monthsRange(Pillar.PLANNED))
    }

    @Test fun targetsAreMonthsOfSpendingATypedAmountOrTheGoals() {
        val months = pillars(worked().copy(targets = PillarTargets(Target.Months(2), Target.Months(12), Target.Goals)))
        assertEquals(mapOf(Pillar.LIQUIDITY to 3_900_00L, Pillar.EMERGENCY to 23_400_00L, Pillar.PLANNED to 21_000_00L), months.targets)
        assertEquals(mapOf(Pillar.LIQUIDITY to 2, Pillar.EMERGENCY to 12), months.months)
        val typed = pillars(worked().copy(targets = PillarTargets(Target.Amount(4_000_00), Target.Months(6), Target.Amount(5_000_00))))
        assertEquals(mapOf(Pillar.LIQUIDITY to 4_000_00L, Pillar.EMERGENCY to 11_700_00L, Pillar.PLANNED to 5_000_00L), typed.targets)
        assertEquals(mapOf(Pillar.EMERGENCY to 6), typed.months, "a typed amount is no number of months")
        assertEquals(mapOf(Pillar.LIQUIDITY to 4_000_00L), typed.of("Main").inPillar)
        assertEquals(Target.Amount(5_000_00), typed.chosen.planned, "the kind of each target, for the page and the reminder")
        assertEquals(Target.Goals, months.chosen.planned)
    }

    @Test fun aPillarIsInRangeWithinItsMarginElseUnderOrOverByHowFarItIsFromItsTarget() {
        // Liquidity aims at 4.000 € with 10%: in range from 3.600 € to 4.400 €.
        fun liquidity(cents: Long, margin: Int = 10) = PillarsResult(
            Spending(1_000_00, 6), mapOf(Pillar.LIQUIDITY to 4_000_00L),
            listOf(SourceShare(PillarSource.Cash(1, "Main", cents, AccountRole(AccountRole.Kind.EVERYDAY)), mapOf(Pillar.LIQUIDITY to cents))),
            margins = mapOf(Pillar.LIQUIDITY to margin),
        ).status(Pillar.LIQUIDITY)
        assertEquals(PillarStatus.InRange, liquidity(4_000_00))
        assertEquals(PillarStatus.InRange, liquidity(3_600_00))
        assertEquals(PillarStatus.InRange, liquidity(4_400_00))
        assertEquals(PillarStatus.Under(400_01), liquidity(3_599_99), "how far from the target, not from the range")
        assertEquals(PillarStatus.Over(500_00), liquidity(4_500_00))
        assertEquals(PillarStatus.Under(1), liquidity(3_999_99, margin = 0))
        assertEquals(PillarStatus.Under(400_00), liquidity(3_600_00, margin = -20), "a margin below zero counts as none")

        val r = pillars(worked())
        assertEquals(PillarStatus.InRange, r.status(Pillar.LIQUIDITY))
        assertEquals(PillarStatus.Under(13_550_00), r.status(Pillar.PLANNED), "7.450 € of the goals' 21.000 €")
        assertNull(r.status(Pillar.LONG_TERM))
        assertNull(pillars(worked().copy(spending = null)).status(Pillar.LIQUIDITY), "no targets")
    }

    @Test fun theRangeRoundsItsSlackDownSoItsEdgeIsInIt() {
        // 10% of 3.333,33 € is 333,333 €: 333,33 € of slack, so the range starts at 3.000,00 €.
        fun status(cents: Long) = PillarsResult(
            Spending(1_000_00, 6), mapOf(Pillar.LIQUIDITY to 3_333_33L),
            listOf(SourceShare(PillarSource.Cash(1, "Main", cents, AccountRole(AccountRole.Kind.EVERYDAY)), mapOf(Pillar.LIQUIDITY to cents))),
        ).status(Pillar.LIQUIDITY)
        assertEquals(PillarStatus.InRange, status(3_000_00), "the default margin, 10%")
        assertEquals(PillarStatus.Under(333_34), status(2_999_99))
    }

    @Test fun marginsStayBetweenNoneAndHalfAndTargetsAPillarCantTakeGoBackToTheirDefaults() {
        val odd = PillarTargets(Target.Goals, Target.Months(2), Target.Months(3), mapOf(Pillar.LIQUIDITY to -5, Pillar.EMERGENCY to 80))
        assertEquals(listOf(0, 50, 10), PillarTargets.TARGETED.map { odd.margin(it) })
        assertEquals(PillarTargets(margins = mapOf(Pillar.LIQUIDITY to 0, Pillar.EMERGENCY to 50, Pillar.PLANNED to 10)), odd.valid())
        assertEquals(PillarTargets(), PillarTargets().valid())
    }

    @Test fun aPillarShortByLessThanItsMarginIsNoReasonToWarn() {
        // Savings at 12.650 €: the emergency fund holds 11.000 € of 11.700 €, 700 € short, within its 10%.
        val input = mmCalled(worked(savings = 12_650_00, mm = equity, goals = emptyList()), "Dividend ETF")
        val r = pillars(input)
        assertEquals(700_00, r.short(Pillar.EMERGENCY))
        assertEquals(PillarStatus.InRange, r.status(Pillar.EMERGENCY))
        assertFalse(r.investedWhileShort)
        assertEquals(Pillar.EMERGENCY, r.next, "the next savings still go where the target isn't reached")
        assertTrue(pillars(input.copy(targets = PillarTargets(margins = PillarTargets.TARGETED.associateWith { 0 }))).investedWhileShort, "with no margin")
    }

    @Test fun aTargetIsKeptAsShortTextAndEachPillarAllowsItsOwnKinds() {
        for (t in listOf(Target.Months(3), Target.Amount(4_000_00), Target.Amount(0), Target.Goals)) assertEquals(t, Target.decode(t.encode()))
        assertEquals(listOf("3m", "400000", "goals"), listOf(Target.Months(3), Target.Amount(4_000_00), Target.Goals).map { it.encode() })
        for (broken in listOf("three months", "m", "", "-3m", "-100", "+100", "99999999999999999999", "3.5m", "4000.00", "0m", "13m", "1000000000001")) {
            assertNull(Target.decode(broken), "\"$broken\"")
        }
        assertEquals(Target.Amount(Target.MAX_AMOUNT), Target.decode("1000000000000"))
        assertFalse(PillarTargets.allows(Pillar.PLANNED, Target.Amount(Target.MAX_AMOUNT + 1)))
        assertTrue(PillarTargets.allows(Pillar.LIQUIDITY, Target.Months(1)))
        assertFalse(PillarTargets.allows(Pillar.EMERGENCY, Target.Months(2)), "Coletti's range starts at 3")
        assertFalse(PillarTargets.allows(Pillar.LIQUIDITY, Target.Months(13)))
        assertFalse(PillarTargets.allows(Pillar.LIQUIDITY, Target.Goals))
        assertFalse(PillarTargets.allows(Pillar.PLANNED, Target.Months(3)))
        assertTrue(PillarTargets.allows(Pillar.PLANNED, Target.Amount(0)))
        assertFalse(PillarTargets.allows(Pillar.LIQUIDITY, Target.Amount(-1)))
        assertFalse(PillarTargets.allows(Pillar.LONG_TERM, Target.Amount(1)), "long-term has no target")
    }

    // Choices made by hand

    private fun PillarSource.label() = when (this) {
        is PillarSource.Cash -> name
        is PillarSource.Held -> name
    }

    /** The worked example with [name]'s account or holding set to [pillar] as stored: 0 leaves it out, 1 to 4 a pillar. */
    private fun set(name: String, pillar: Int, input: PillarsInput = worked(goals = emptyList())) = input.copy(
        accounts = input.accounts.map { if (it.name == name) it.copy(pillar = pillar) else it },
        holdings = input.holdings.map { if (it.name == name) it.copy(pillar = pillar) else it },
    )

    @Test fun anAccountPutInAPillarGoesThereWholeAndTheCascadeFillsTheRest() {
        // Main in the emergency fund: Liquidity comes from Savings, and the emergency fund still takes the money market ETF first.
        val r = pillars(set("Main", 2))
        assertEquals(Pillar.EMERGENCY, r.of("Main").source.pinned)
        assertEquals(mapOf(Pillar.EMERGENCY to 4_200_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 5_850_00L, Pillar.EMERGENCY to 1_500_00L), r.of("Savings").inPillar)
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("Money market ETF").inPillar)
        assertEquals(listOf(5_850_00L, 11_700_00L, 0L, 22_800_00L), r.amounts())
    }

    @Test fun moneyPutInAPillarBeyondItsTargetStaysThereAndReadsOver() {
        val r = pillars(set("Savings", 1))
        assertEquals(mapOf(Pillar.LIQUIDITY to 14_800_00L), r.of("Savings").inPillar, "not moved elsewhere behind the user's back")
        assertEquals(PillarStatus.Over(8_950_00), r.status(Pillar.LIQUIDITY))
        assertEquals(mapOf(Pillar.EMERGENCY to 4_200_00L), r.of("Main").inPillar, "Liquidity needs no more")
    }

    @Test fun whatIsLeftOutCountsNowhere() {
        val r = pillars(set("Savings", 0))
        assertTrue(r.sources.none { it.source.label() == "Savings" })
        assertEquals(listOf("Savings"), r.leftOut.map { it.label() })
        assertEquals(47_800_00 - 14_800_00, r.totalCents, "nor in the total")
        val out = pillars(set("Money market ETF", 0))
        assertEquals(listOf("Money market ETF"), out.leftOut.map { it.label() })
        assertEquals(47_800_00 - 6_000_00, out.totalCents)
        assertEquals(PillarStatus.InRange, out.status(Pillar.EMERGENCY), "Savings' 13.150 € fill it alone")
    }

    @Test fun aHoldingCanBePutInLongTermButAnAccountsCashNever() {
        val mm = pillars(set("Money market ETF", 4))
        assertEquals(mapOf(Pillar.LONG_TERM to 6_000_00L), mm.of("Money market ETF").inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.EMERGENCY to 11_700_00L), mm.of("Savings").inPillar, "the emergency fund from Savings instead")
        // A 4 stored on an account, as an old or hand-made backup could carry, sorts itself.
        val main = pillars(set("Main", 4))
        assertNull(main.of("Main").source.pinned)
        assertEquals(mapOf(Pillar.LIQUIDITY to 4_200_00L), main.of("Main").inPillar)
    }

    @Test fun aFundPutInAPillarByHandIsNoLongerAskedAbout() {
        val swap = mmCalled(worked(goals = emptyList(), mm = null), "EUR Overnight Rate Swap")
        assertEquals(listOf("EUR Overnight Rate Swap"), pillars(swap).pending.map { it.name })
        val r = pillars(set("EUR Overnight Rate Swap", 2, swap))
        assertTrue(r.pending.isEmpty(), "being cash changes nothing where the user put it")
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("EUR Overnight Rate Swap").inPillar)
        assertFalse(r.investedWhileShortWaits)
    }

    @Test fun leavingOutAnAccountLeavesOutWhatItHoldsWhateverTheirOwnChoices() {
        // Broker 3.000 € below zero, its investments covering it; the World ETF put in long-term by hand.
        val worked = set("World ETF", 4)
        val input = worked.copy(accounts = worked.accounts.map { if (it.name == "Broker") it.copy(balanceCents = 22_000_00, pillar = 0) else it })
        val r = pillars(input)
        assertEquals(listOf("Main", "Savings"), r.sources.map { it.source.label() })
        assertEquals(listOf("Broker", "Money market ETF", "World ETF", "Emerging ETF"), r.leftOut.map { it.label() })
        assertEquals(-3_000_00 + 6_000_00 + 18_500_00 + 4_300_00L, r.leftOut.sumOf { it.cents }, "the debt goes with its investments")
        assertEquals(19_000_00L, r.totalCents)
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.EMERGENCY to 11_700_00L), r.of("Savings").inPillar, "no money market ETF to take first")
    }

    @Test fun moneyPutInAPillarByHandCountsThereEvenWhileTheCascadeWaits() {
        // No spending, so the emergency fund's months have no target and the cascade doesn't reach planned expenses;
        // Savings, put there by hand, counts there all the same.
        val waiting = worked(goals = goal(5_000_00)).copy(spending = null, targets = PillarTargets(liquidity = Target.Amount(4_000_00)))
        val r = pillars(set("Savings", 3, waiting))
        assertEquals(mapOf(Pillar.PLANNED to 14_800_00L), r.of("Savings").inPillar)
        assertEquals(PillarStatus.Over(14_800_00 - 5_000_00), r.status(Pillar.PLANNED))
        assertEquals(mapOf(Pillar.LIQUIDITY to 4_000_00L), r.of("Main").inPillar)
    }

    @Test fun aMoneyMarketFundBeyondTheEmergencyFundsTargetStaysThereAndReadsOver() {
        val worked = worked(goals = emptyList())
        val r = pillars(worked.copy(quotes = worked.quotes + ("MM" to quote("MM", 15_000_00))))
        assertEquals(mapOf(Pillar.EMERGENCY to 15_000_00L), r.of("Money market ETF").inPillar, "not long-term, not Liquidity")
        assertEquals(PillarStatus.Over(15_000_00 - 11_700_00), r.status(Pillar.EMERGENCY))
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L), r.of("Savings").inPillar, "the emergency fund needs no account cash")
    }

    @Test fun aMoneyMarketFundNeverFillsLiquidity() {
        // Main alone holds 2.000 €: Liquidity stays short, though the 6.000 € money market ETF could cover it.
        val short = worked(goals = emptyList()).copy(accounts = listOf(account(1, "Main", 2_000_00), account(3, "Broker", 25_000_00)))
        val r = pillars(short)
        assertEquals(PillarStatus.Under(5_850_00 - 2_000_00), r.status(Pillar.LIQUIDITY))
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("Money market ETF").inPillar)
        assertTrue(r.investedWhileShort)
        // A fund that may be cash, worth 15.000 €, would cover the emergency fund's 10.530 € gap, but never Liquidity's:
        // only Liquidity being short keeps the warning from waiting.
        val big = short.copy(funds = short.funds - "MM", quotes = short.quotes + ("MM" to quote("MM", 15_000_00)))
        val pending = pillars(mmCalled(big, "EUR Overnight Rate Swap"))
        assertEquals(1, pending.pending.size)
        assertFalse(pending.investedWhileShortWaits)
        assertTrue(pending.investedWhileShort)
    }

    @Test fun aMoneyMarketFundFillsTheEmergencyFundThenPlannedExpensesAfterTheCash() {
        // 15.000 €: 11.700 € fill the emergency fund; planned expenses take Savings' last 13.150 €, then 3.300 € of the fund.
        val r = pillars(worked().copy(quotes = worked().quotes + ("MM" to quote("MM", 15_000_00))))
        assertEquals(mapOf(Pillar.EMERGENCY to 11_700_00L, Pillar.PLANNED to 3_300_00L), r.of("Money market ETF").inPillar)
        assertEquals(16_450_00L, r.amount(Pillar.PLANNED))
        assertEquals(PillarStatus.InRange, r.status(Pillar.EMERGENCY))
        assertEquals(mapOf(Pillar.LIQUIDITY to 1_650_00L, Pillar.PLANNED to 13_150_00L), r.of("Savings").inPillar)
    }

    @Test fun moneyPutInAPillarStillPaysTheDebtsFirst() {
        val worked = set("Main", 1)
        val r = pillars(worked.copy(accounts = worked.accounts + account(4, "Card", -1_000_00)))
        assertEquals(1_000_00L, r.of("Main").debtCents)
        assertEquals(mapOf(Pillar.LIQUIDITY to 3_200_00L), r.of("Main").inPillar)
        assertEquals(mapOf(Pillar.LIQUIDITY to 2_650_00L, Pillar.EMERGENCY to 5_700_00L), r.of("Savings").inPillar)
    }

    @Test fun anAccountAtOrBelowZeroKeepsItsPillarForWhenItHoldsMoney() {
        val worked = set("Broker", 1)
        val card = pillars(worked.copy(accounts = worked.accounts + account(4, "Card", -1_000_00, pillar = 2)))
        assertEquals(2, card.of("Card").source.choice)
        assertNull(card.of("Card").source.pinned, "a debt goes in no pillar")
        assertEquals(listOf("Broker"), card.waiting.map { it.name }, "no cash at all, so listed apart")
        assertTrue(card.sources.none { it.source.label() == "Broker" })
        assertTrue(pillars(worked(goals = emptyList())).waiting.isEmpty())
    }

    @Test fun plannedExpensesWithNoGoalsHaveNoStatusWhateverIsPutThere() {
        val r = pillars(set("Emerging ETF", 3))
        assertEquals(4_300_00L, r.amount(Pillar.PLANNED))
        assertNull(r.status(Pillar.PLANNED), "a target of nothing has no range to be over")
        // With the goals' 21.000 €, Savings' last 7.450 € join the Emerging ETF there.
        assertEquals(PillarStatus.Under(21_000_00 - 4_300_00 - 7_450_00), pillars(set("Emerging ETF", 3, worked())).status(Pillar.PLANNED))
    }

    @Test fun theUsersAnswerOnAFundWinsOverItsDataAndSettlesTheQuestion() {
        val noData = Fund("MM", typed = TypedDetails(cashLike = true))
        val yes = Pillars.holdingKind("EUR Overnight Rate Swap", noData, today)
        assertEquals(HoldingKind.Kind.CASH_LIKE, yes.kind)
        assertTrue(yes.chosen)
        assertEquals(HoldingKind.Kind.LONG_TERM, yes.dataKind)
        assertNull(yes.suggestion, "nothing left to ask")
        val no = Pillars.holdingKind("Money market ETF", moneyMarket.copy(typed = TypedDetails(cashLike = false)), today)
        assertEquals(HoldingKind.Kind.LONG_TERM, no.kind, "though extraETF says cash")
        assertEquals(HoldingKind.Kind.CASH_LIKE, no.dataKind)
        val r = pillars(mmCalled(worked(goals = emptyList(), mm = noData), "EUR Overnight Rate Swap"))
        assertTrue(r.pending.isEmpty())
        assertEquals(mapOf(Pillar.EMERGENCY to 6_000_00L), r.of("EUR Overnight Rate Swap").inPillar)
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

    // Goals

    @Test fun plannedExpensesCoverTheGoalsInOrderTheFirstInFullBeforeTheNext() {
        val r = pillars(worked())
        assertEquals(21_000_00, r.targets[Pillar.PLANNED])
        assertEquals(listOf(CoveredGoal(weddingAndCar[0], 7_450_00), CoveredGoal(weddingAndCar[1], 0)), r.goals)
        // With the car first, the 7.450 € go to it, and the wedding waits.
        val carFirst = pillars(worked(goals = listOf(weddingAndCar[0].copy(position = 1), weddingAndCar[1].copy(position = 0))))
        assertEquals(listOf("New car" to 7_450_00L, "Wedding" to 0L), carFirst.goals.map { it.goal.name to it.coveredCents })
        // A wedding covered in full leaves the rest to the car.
        val more = pillars(worked(savings = 23_800_00))
        assertEquals(listOf(12_000_00L, 4_450_00L), more.goals.map { it.coveredCents })
    }

    @Test fun onlyGoalsNotDoneAndDueWithinTenYearsCountPastOnesToo() {
        val goals = listOf(
            Goal(1, "Done", 1_000_00, YearMonth(2027, 1), position = 0, done = true),
            Goal(2, "Late", 2_000_00, YearMonth(2026, 6), position = 1),
            Goal(3, "Far", 3_000_00, YearMonth(2037, 1), position = 2),
            Goal(4, "Last month in", 4_000_00, YearMonth(2036, 12), position = 3),
        )
        assertEquals(listOf("Late", "Last month in"), Pillars.planned(goals, today).map { it.name })
        val r = pillars(worked(goals = goals))
        assertEquals(6_000_00, r.targets[Pillar.PLANNED], "the far goal is long-term, and the done one is done")
        assertEquals(listOf("Late", "Last month in"), r.goals.map { it.goal.name })
    }

    @Test fun aTypedTargetHoldsWhatItHoldsForTheGoalsAndWithoutTargetsNoneIsCovered() {
        val typed = pillars(worked().copy(targets = PillarTargets(planned = Target.Amount(5_000_00))))
        assertEquals(5_000_00, typed.targets[Pillar.PLANNED])
        assertEquals(listOf(5_000_00L, 0L), typed.goals.map { it.coveredCents })
        val none = pillars(worked().copy(spending = null))
        assertEquals(listOf(0L, 0L), none.goals.map { it.coveredCents }, "the goals are listed, and wait for a monthly spending")
    }

    @Test fun withGoalsButNoSpendingPlannedExpensesWaitAndTheCashStaysIdle() {
        val r = pillars(worked().copy(spending = null))
        assertEquals(21_000_00, r.targets[Pillar.PLANNED], "the goals are its target")
        assertEquals(emptyList(), r.filling)
        assertEquals(0, r.amount(Pillar.PLANNED))
        assertEquals(19_000_00, r.idleCents, "account cash, as with no goals; the money market fund stays in the emergency fund")
        assertEquals(listOf(0L, 0L), r.goals.map { it.coveredCents })
    }

    @Test fun typedAmountsForLiquidityAndTheEmergencyFundLetPlannedExpensesFillWithoutSpending() {
        val typed = PillarTargets(liquidity = Target.Amount(5_850_00), emergency = Target.Amount(11_700_00))
        val r = pillars(worked().copy(spending = null, targets = typed))
        assertEquals(PillarTargets.TARGETED, r.filling)
        assertEquals(listOf(5_850_00L, 11_700_00L, 7_450_00L, 22_800_00L), r.amounts(), "as with the spending's months, the same amounts")
        assertEquals(listOf(7_450_00L, 0L), r.goals.map { it.coveredCents })
    }
}
