package app.tasca.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import app.tasca.domain.AssetClass
import app.tasca.domain.CapSize
import app.tasca.domain.Frequency
import app.tasca.domain.Isin
import app.tasca.domain.Sector
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToLong
import kotlin.time.Clock

enum class TxnKind { EXPENSE, INCOME, TRANSFER }

enum class CategoryKind { EXPENSE, INCOME }

@Entity(tableName = "account")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
    val icon: String = "wallet",
    val initialCents: Long = 0,
    /** A deleted account is hidden everywhere, but its transactions stay in the history and in the Total. */
    val deleted: Boolean = false,
    /** Short id like "A3" that never changes, written to backups so two accounts with the same name never mix. */
    @ColumnInfo(defaultValue = "") val code: String = "",
    /**
     * Where the user put this account's cash in the pillars: null to sort it automatically, 0 to leave it out, or a
     * pillar's number, 1 to 3. Never 4: account cash is never long-term.
     */
    val pillar: Int? = null,
)

@Entity(tableName = "category", indices = [Index(value = ["kind", "name"], unique = true)])
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    val color: Int,
    val icon: String,
    /** What trades book into this expense category, if they do: costs of investing, not of living. At most one category has each. */
    val trade: TradeRole? = null,
)

/**
 * The expense categories a trade books into: its [FEES], the [TAX] on a sale's gain and a sale's [LOSSES]. Each is
 * made by the first trade that needs it, under its [defaultName] when no category has that name yet. Before categories
 * carried this, they were found by that name: one counts as a trade's when every transaction in it has a note a trade
 * writes, starting as [booked] or [alsoBooked] match in a SQL GLOB.
 */
enum class TradeRole(val defaultName: String, val booked: String, val alsoBooked: String = booked) {
    FEES(Defaults.FEES, "Buy *", "Sell *"),
    TAX(Defaults.TAX, "Tax on *"),
    LOSSES(Defaults.LOSSES, "Sold *"),
}

/**
 * One money movement. Amount is always positive; [kind] gives the direction.
 * A transfer has [toAccountId] and no category, any other kind has a category and no [toAccountId].
 */
@Entity(
    tableName = "txn",
    foreignKeys = [
        ForeignKey(Account::class, ["id"], ["accountId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Account::class, ["id"], ["toAccountId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("accountId"), Index("toAccountId"), Index("categoryId"), Index("date")],
)
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: TxnKind,
    val amountCents: Long,
    val date: LocalDate,
    val accountId: Long,
    val toAccountId: Long? = null,
    val categoryId: Long? = null,
    val note: String = "",
    val recurringId: Long? = null,
    val createdAt: Long = Clock.System.now().toEpochMilliseconds(),
) {
    init {
        require(amountCents > 0) { "amount must be positive" }
        if (kind == TxnKind.TRANSFER) {
            require(toAccountId != null && categoryId == null && toAccountId != accountId) { "invalid transfer" }
        } else {
            require(categoryId != null && toAccountId == null) { "invalid $kind" }
        }
    }
}

@Entity(
    tableName = "recurring",
    foreignKeys = [
        ForeignKey(Account::class, ["id"], ["accountId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Account::class, ["id"], ["toAccountId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("accountId"), Index("toAccountId"), Index("categoryId")],
)
data class Recurring(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: TxnKind,
    val amountCents: Long,
    val accountId: Long,
    val toAccountId: Long? = null,
    val categoryId: Long? = null,
    val frequency: Frequency,
    val every: Int = 1,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    /** How many occurrences were already posted as transactions. */
    val posted: Int = 0,
    val active: Boolean = true,
) {
    val nextDate: LocalDate get() = frequency.occurrence(startDate, every, posted)
    val finished: Boolean get() = endDate != null && nextDate > endDate

    fun toTxn(): Txn = Txn(
        kind = kind, amountCents = amountCents, date = nextDate, accountId = accountId,
        toAccountId = toAccountId, categoryId = categoryId, note = name, recurringId = id,
    )
}

@Entity(
    tableName = "budget",
    foreignKeys = [ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.CASCADE)],
)
data class Budget(
    @PrimaryKey val categoryId: Long,
    val monthlyCents: Long,
)

/**
 * A planned expense: [amountCents] to have by [due]. Goals come in [position] order, the most important first. A [done]
 * goal keeps its position, so marking it not done puts it back where it was. Backups find a goal by its name, so no two
 * goals share one in any case.
 */
@Entity(tableName = "goal")
data class Goal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountCents: Long,
    val due: YearMonth,
    val position: Int = 0,
    val done: Boolean = false,
)

/** Shares of one instrument held in an account. [investedCents] is what was paid in total, in the app currency. */
@Entity(
    tableName = "holding",
    foreignKeys = [ForeignKey(Account::class, ["id"], ["accountId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("accountId")],
)
data class Holding(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val symbol: String,
    val name: String,
    val quantity: Double,
    val investedCents: Long,
    /** Where the user put this holding in the pillars: null to sort it automatically, 0 to leave it out, or 1 to 4. */
    val pillar: Int? = null,
) {
    /** The market value in the app currency at [quote], or the cost while there is no price. */
    fun valueCents(quote: Quote?): Long = quote?.valueCents(quantity) ?: investedCents
}

/** Last fetched price of a symbol, with the rate that converts it into the app currency. */
@Entity(tableName = "quote")
data class Quote(
    @PrimaryKey val symbol: String,
    val price: Double,
    val previousClose: Double?,
    val currency: String,
    val rateToApp: Double,
    val fetchedAt: Long,
) {
    /**
     * What [quantity] shares are worth in the app currency, at most [MAX_VALUE_CENTS] either way, so that adding up
     * holdings can't overflow, whatever number of shares a hand-edited file or a typing slip stored.
     */
    fun valueCents(quantity: Double): Long =
        (quantity * price * rateToApp * 100).roundToLong().coerceIn(-MAX_VALUE_CENTS, MAX_VALUE_CENTS)

    companion object {
        /** 10 trillion, far beyond any real holding: some 9,000 holdings worth that still add up within a Long. */
        const val MAX_VALUE_CENTS = 1_000_000_000_000_000L
    }
}

/**
 * What one instrument is made of, shared by every account holding it. Each source has its own part, so a refresh of
 * one source never touches the other's: [yahoo] and [extraEtf] come with "Update fund data"; [typed] is what the user
 * typed or picked, and no refresh touches it. [matchedIsin] is the ISIN found by name or ticker during an update.
 */
@Entity(tableName = "fund")
data class Fund(
    @PrimaryKey val symbol: String,
    @Embedded(prefix = "yahoo_") val yahoo: FundProfile = FundProfile(),
    @Embedded(prefix = "etf_") val extraEtf: LookThrough = LookThrough(),
    @Embedded(prefix = "user_") val typed: TypedDetails = TypedDetails(),
    val matchedIsin: String? = null,
) {
    /** The ISIN the user set, else the one an update matched. */
    val isin: String? get() = typed.isin ?: matchedIsin

    /**
     * This fund with [typed]. A matched ISIN the user rejected goes, and extraETF's data goes when the ISIN changes,
     * since it described another fund.
     */
    fun withTyped(typed: TypedDetails): Fund {
        val changed = copy(typed = typed, matchedIsin = matchedIsin?.takeUnless { it == typed.rejectedIsin })
        return if (changed.isin == isin) changed else changed.copy(extraEtf = LookThrough())
    }
}

/** What Yahoo says about an instrument; everything is empty when Yahoo has no data. */
data class FundProfile(
    /** Yahoo's quoteType, such as ETF, EQUITY or MUTUALFUND. */
    val type: String = "",
    /** Fractions of the fund in each asset class. */
    val assets: Map<AssetClass, Double> = emptyMap(),
    /** Fractions of the stock part in each sector; a single stock has its own sector at 1. */
    val sectors: Map<Sector, Double> = emptyMap(),
    /** A single stock's home country, such as "Italy". */
    val country: String = "",
    @ColumnInfo(name = "terPct") val yahooTerPct: Double? = null,
    /** A single stock's market value in [marketCapCurrency]; an update converts it into USD. */
    val marketCap: Double? = null,
    val marketCapCurrency: String = "",
    val fetchedAt: Long = 0,
) {
    /**
     * A company's shares: Yahoo calls it EQUITY and says where the company is or what it does. Yahoo calls some gold
     * and bitcoin notes EQUITY too, with neither; those are unknown instruments, which need an ISIN like a fund.
     */
    val isStock: Boolean get() = type == "EQUITY" && (country.isNotEmpty() || sectors.isNotEmpty())

    /** Neither a fund nor a company by Yahoo's type: a cryptocurrency, a currency, a future or an index. */
    val isOther: Boolean get() = type.isNotEmpty() && type != "EQUITY" && type !in FUND_TYPES

    /** Yahoo said nothing about it: no type, no asset mix and no sectors. */
    val isEmpty: Boolean get() = type.isEmpty() && assets.isEmpty() && sectors.isEmpty()

    /** The market cap in USD, which company sizes are measured in; null when unknown or not converted. */
    val marketCapUsd: Double? get() = marketCap?.takeIf { marketCapCurrency == "USD" }

    /** This answer over [stored], keeping each part of it this answer lacks, so a partial answer wipes nothing. */
    fun over(stored: FundProfile) = FundProfile(
        type = type.ifEmpty { stored.type },
        assets = assets.ifEmpty { stored.assets },
        sectors = sectors.ifEmpty { stored.sectors },
        country = country.ifEmpty { stored.country },
        yahooTerPct = yahooTerPct ?: stored.yahooTerPct,
        marketCap = marketCap ?: stored.marketCap,
        marketCapCurrency = if (marketCap != null) marketCapCurrency else stored.marketCapCurrency,
        fetchedAt = fetchedAt,
    )
}

/** Yahoo's quoteTypes of funds. */
private val FUND_TYPES = setOf("ETF", "MUTUALFUND", "MONEYMARKET")

/**
 * What extraETF says a fund holds, by its ISIN; everything is empty when extraETF has no data. Every fraction is of
 * the whole fund, except [countries], which are of its stock part. A list that leaves part of the fund unclassified
 * sums to less than 1.
 */
data class LookThrough(
    /** extraETF's name for the fund, to show which fund the ISIN found. */
    val name: String = "",
    val assets: Map<AssetClass, Double> = emptyMap(),
    /** Where its stocks' companies are, by ISO 3166 alpha-2 code. */
    val countries: Map<String, Double> = emptyMap(),
    val sectors: Map<Sector, Double> = emptyMap(),
    val sizes: Map<CapSize, Double> = emptyMap(),
    /** By ISO 4217 code. */
    val currencies: Map<String, Double> = emptyMap(),
    /** The fund's largest stock positions, ten at most. */
    val top: List<TopHolding> = emptyList(),
    val terPct: Double? = null,
    /** The date of the portfolio the data describes. */
    val asOf: LocalDate? = null,
    val fetchedAt: Long = 0,
) {
    /** extraETF said nothing useful: no asset mix, no countries and no sectors. */
    val isEmpty: Boolean get() = assets.isEmpty() && countries.isEmpty() && sectors.isEmpty()

    /**
     * This answer over [stored], an earlier answer for the same ISIN, keeping each part of it this answer lacks, so a
     * partial answer wipes nothing.
     */
    fun over(stored: LookThrough) = LookThrough(
        name = name.ifEmpty { stored.name },
        assets = assets.ifEmpty { stored.assets },
        countries = countries.ifEmpty { stored.countries },
        sectors = sectors.ifEmpty { stored.sectors },
        sizes = sizes.ifEmpty { stored.sizes },
        currencies = currencies.ifEmpty { stored.currencies },
        top = top.ifEmpty { stored.top },
        terPct = terPct ?: stored.terPct,
        asOf = asOf ?: stored.asOf,
        fetchedAt = fetchedAt,
    )
}

/** One position of a fund, [weight] being the fraction of the fund it is. */
data class TopHolding(val name: String, val isin: String?, val weight: Double)

/**
 * What the user typed or picked for an instrument: the TER from its factsheet and its ISIN. [rejectedIsin] is a
 * matched ISIN the user said is another fund; no update matches it again.
 */
data class TypedDetails(
    val terPct: Double? = null,
    val isin: String? = null,
    val rejectedIsin: String? = null,
    /** Whether the user counts this fund as cash for the pillars: null to go by its fund data. Once per fund. */
    val cashLike: Boolean? = null,
) {
    /** No TER, or a [isTer] one; each ISIN absent or valid in capitals. */
    val isValid: Boolean get() =
        (terPct == null || isTer(terPct)) && (isin == null || Isin.isValid(isin)) && (rejectedIsin == null || Isin.isValid(rejectedIsin))

    val isEmpty: Boolean get() = terPct == null && isin == null && rejectedIsin == null && cashLike == null

    /** These details, with each one left blank here taken from [other]. */
    fun orElse(other: TypedDetails) =
        TypedDetails(terPct ?: other.terPct, isin ?: other.isin, rejectedIsin ?: other.rejectedIsin, cashLike ?: other.cashLike)

    companion object {
        /** A yearly cost in percent a fund can have: 0 to 20. Anything else is a typo or a broken answer. */
        fun isTer(pct: Double): Boolean = pct.isFinite() && pct in 0.0..20.0
    }
}

data class AccountBalance(
    val id: Long,
    val name: String,
    val color: Int,
    val icon: String,
    val initialCents: Long,
    val deleted: Boolean,
    val code: String,
    @ColumnInfo(name = "balance") val balanceCents: Long,
    /** As [Account.pillar]. */
    val pillar: Int? = null,
) {
    fun toAccount() = Account(id, name, color, icon, initialCents, deleted, code, pillar)
}

data class CategoryTotal(
    val categoryId: Long,
    val name: String,
    val color: Int,
    val icon: String,
    val totalCents: Long,
)

data class MonthTotal(val month: String, val kind: TxnKind, val totalCents: Long)

/** An expense with its category's name, colour and icon: the month recap's biggest expense. */
data class ExpenseRow(val note: String, val date: LocalDate, val amountCents: Long, val categoryName: String, val color: Int, val icon: String)

/** A transaction joined with the names it shows in lists. */
data class TxnRow(
    val id: Long,
    val kind: TxnKind,
    val amountCents: Long,
    val date: LocalDate,
    val note: String,
    val accountId: Long,
    val accountName: String,
    val toAccountId: Long?,
    val toAccountName: String?,
    val categoryId: Long?,
    val categoryName: String?,
    val categoryColor: Int?,
    val categoryIcon: String?,
    val recurringId: Long?,
)

class Converters {
    @TypeConverter fun dateToLong(d: LocalDate?): Long? = d?.toEpochDays()
    @TypeConverter fun longToDate(v: Long?): LocalDate? = v?.let { LocalDate.fromEpochDays(it) }
    /** "2027-09", which sorts as the months do. */
    @TypeConverter fun monthToString(m: YearMonth): String = m.toString()
    @TypeConverter fun stringToMonth(s: String): YearMonth = YearMonth.parse(s)
    @TypeConverter fun freqToString(f: Frequency): String = f.name
    @TypeConverter fun stringToFreq(s: String): Frequency = Frequency.valueOf(s)
    @TypeConverter fun assetsToString(m: Map<AssetClass, Double>): String = encode(m)
    @TypeConverter fun stringToAssets(s: String): Map<AssetClass, Double> = decode(s)
    @TypeConverter fun sectorsToString(m: Map<Sector, Double>): String = encode(m)
    @TypeConverter fun stringToSectors(s: String): Map<Sector, Double> = decode(s)
    @TypeConverter fun sizesToString(m: Map<CapSize, Double>): String = encode(m)
    @TypeConverter fun stringToSizes(s: String): Map<CapSize, Double> = decode(s)
    @TypeConverter fun codesToString(m: Map<String, Double>): String = m.entries.joinToString(";") { "${it.key}=${it.value}" }
    @TypeConverter fun stringToCodes(s: String): Map<String, Double> = pairs(s).toMap()

    /** A JSON array of [name, isin, weight] arrays; unreadable entries are dropped on reading. */
    @TypeConverter fun topToString(top: List<TopHolding>): String =
        JsonArray(top.map { JsonArray(listOf(JsonPrimitive(it.name), JsonPrimitive(it.isin), JsonPrimitive(it.weight))) }).toString()

    @TypeConverter fun stringToTop(s: String): List<TopHolding> {
        val rows = runCatching { Json.parseToJsonElement(s) as? JsonArray }.getOrNull().orEmpty()
        return rows.mapNotNull { row ->
            val cells = (row as? JsonArray)?.map { it as? JsonPrimitive } ?: return@mapNotNull null
            val name = cells.getOrNull(0)?.takeIf { it.isString }?.content
            val weight = cells.getOrNull(2)?.content?.toDoubleOrNull()
            if (name == null || weight == null) null else TopHolding(name, cells.getOrNull(1)?.takeIf { it.isString }?.content, weight)
        }
    }

    /** "STOCKS=0.995;CASH=0.005"; a name that is no longer an entry is dropped on reading. */
    private fun encode(m: Map<out Enum<*>, Double>) = m.entries.joinToString(";") { "${it.key.name}=${it.value}" }

    private inline fun <reified E : Enum<E>> decode(s: String): Map<E, Double> =
        pairs(s).mapNotNull { (name, value) -> enumValues<E>().firstOrNull { it.name == name }?.let { it to value } }.toMap()

    private fun pairs(s: String): List<Pair<String, Double>> = s.split(';').mapNotNull { part ->
        val value = part.substringAfter('=', "").toDoubleOrNull()
        if (value == null) null else part.substringBefore('=') to value
    }
}

/** Market value against cost for a set of holdings; holdings without a price yet count at cost. */
data class Portfolio(val valueCents: Long, val investedCents: Long, val unpriced: Int) {
    val gainCents: Long get() = valueCents - investedCents
    val gainPct: Double? get() = if (investedCents > 0) gainCents * 100.0 / investedCents else null

    companion object {
        fun of(holdings: List<Holding>, quotes: Map<String, Quote>): Portfolio {
            var value = 0L
            var unpriced = 0
            for (h in holdings) {
                val q = quotes[h.symbol]
                if (q == null) unpriced++
                value += h.valueCents(q)
            }
            return Portfolio(value, holdings.sumOf { it.investedCents }, unpriced)
        }
    }
}

/**
 * The figure on top of Accounts in its three parts: [cashCents] is the money in the accounts that is not invested,
 * [investedCents] what the holdings cost, and [gainCents] what they gained or lost at the last fetched prices.
 */
data class NetWorth(val cashCents: Long, val investedCents: Long, val gainCents: Long) {
    /** What the investments are worth at the last prices, counting a holding with no price at cost. */
    val valueCents: Long get() = investedCents + gainCents
    val netWorthCents: Long get() = cashCents + investedCents + gainCents

    companion object {
        /** [balances] are every account's, deleted ones too, as the Total counts them. */
        fun of(balances: List<AccountBalance>, portfolio: Portfolio): NetWorth {
            val total = balances.sumOf { it.balanceCents }
            return NetWorth(total - portfolio.investedCents, portfolio.investedCents, portfolio.gainCents)
        }
    }
}

/** What the top of Accounts showed on [date]. It is taken once a day and never changed, so a back-dated entry leaves it as it was. */
@Entity(tableName = "net_worth_point")
data class NetWorthPoint(@PrimaryKey val date: LocalDate, @Embedded val figures: NetWorth)
