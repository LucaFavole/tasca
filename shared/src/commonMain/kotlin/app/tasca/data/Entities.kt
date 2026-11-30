package app.tasca.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import app.tasca.domain.AssetClass
import app.tasca.domain.Frequency
import app.tasca.domain.Region
import app.tasca.domain.Sector
import kotlinx.datetime.LocalDate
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
)

@Entity(tableName = "category", indices = [Index(value = ["kind", "name"], unique = true)])
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    val color: Int,
    val icon: String,
)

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
    fun valueCents(quantity: Double): Long = (quantity * price * rateToApp * 100).roundToLong()
}

/**
 * What one instrument is made of, shared by every account holding it. [yahoo] comes with the price refresh every
 * 30 days; [typed] is what the user typed, and no refresh touches it.
 */
@Entity(tableName = "fund")
data class Fund(
    @PrimaryKey val symbol: String,
    @Embedded val yahoo: FundProfile = FundProfile(),
    @Embedded val typed: TypedDetails = TypedDetails(),
    val fetchedAt: Long = 0,
)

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
    val yahooTerPct: Double? = null,
) {
    val isStock: Boolean get() = type == "EQUITY"

    /** Yahoo said nothing about it: no type, no asset mix and no sectors. */
    val isEmpty: Boolean get() = type.isEmpty() && assets.isEmpty() && sectors.isEmpty()
}

/** The TER and the split by region, in percents, that the user typed from a fund's factsheet. */
data class TypedDetails(val terPct: Double? = null, val regions: Map<Region, Double> = emptyMap()) {
    /** No TER or one that isn't negative, and a split that is blank or adds up to 100. */
    val isValid: Boolean get() = (terPct == null || terPct >= 0) && Region.isValidSplit(regions)

    val isEmpty: Boolean get() = terPct == null && regions.isEmpty()

    /** These details, with each one left blank here taken from [other]. */
    fun orElse(other: TypedDetails) = TypedDetails(terPct ?: other.terPct, regions.ifEmpty { other.regions })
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
) {
    fun toAccount() = Account(id, name, color, icon, initialCents, deleted, code)
}

data class CategoryTotal(
    val categoryId: Long,
    val name: String,
    val color: Int,
    val icon: String,
    val totalCents: Long,
)

data class MonthTotal(val month: String, val kind: TxnKind, val totalCents: Long)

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
    @TypeConverter fun freqToString(f: Frequency): String = f.name
    @TypeConverter fun stringToFreq(s: String): Frequency = Frequency.valueOf(s)
    @TypeConverter fun assetsToString(m: Map<AssetClass, Double>): String = encode(m)
    @TypeConverter fun stringToAssets(s: String): Map<AssetClass, Double> = decode(s)
    @TypeConverter fun sectorsToString(m: Map<Sector, Double>): String = encode(m)
    @TypeConverter fun stringToSectors(s: String): Map<Sector, Double> = decode(s)
    @TypeConverter fun regionsToString(m: Map<Region, Double>): String = encode(m)
    @TypeConverter fun stringToRegions(s: String): Map<Region, Double> = decode(s)

    /** "STOCKS=0.995;CASH=0.005"; a name that is no longer an entry is dropped on reading. */
    private fun encode(m: Map<out Enum<*>, Double>) = m.entries.joinToString(";") { "${it.key.name}=${it.value}" }

    private inline fun <reified E : Enum<E>> decode(s: String): Map<E, Double> = s.split(';').mapNotNull { part ->
        val key = enumValues<E>().firstOrNull { it.name == part.substringBefore('=') }
        val value = part.substringAfter('=', "").toDoubleOrNull()
        if (key == null || value == null) null else key to value
    }.toMap()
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
