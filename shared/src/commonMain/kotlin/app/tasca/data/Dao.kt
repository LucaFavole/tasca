package app.tasca.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

private const val ACCOUNT_FILTER = "(:accountId IS NULL OR t.accountId = :accountId)"

/** The balance of account `a`: its opening balance plus every transaction in or out of it. */
private const val BALANCE = """
    a.initialCents + COALESCE((
      SELECT SUM(CASE
        WHEN t.kind = 'INCOME' THEN t.amountCents
        WHEN t.kind = 'EXPENSE' THEN -t.amountCents
        WHEN t.accountId = a.id THEN -t.amountCents
        ELSE t.amountCents END)
      FROM txn t WHERE t.accountId = a.id OR t.toAccountId = a.id), 0)
"""

/**
 * [LedgerDao.flagTradeCategory]. The migration to version 9 runs it too, binding its parameters by position: role, name,
 * booked, alsoBooked.
 */
internal const val FLAG_TRADE_CATEGORY = "UPDATE category SET trade = :role WHERE id = (SELECT c.id FROM category c " +
    "WHERE c.kind = 'EXPENSE' AND lower(trim(c.name)) = :name AND EXISTS (SELECT 1 FROM txn WHERE categoryId = c.id) " +
    "AND NOT EXISTS (SELECT 1 FROM txn WHERE categoryId = c.id AND NOT (note GLOB :booked OR note GLOB :alsoBooked)) " +
    "AND NOT EXISTS (SELECT 1 FROM recurring WHERE categoryId = c.id) ORDER BY c.id LIMIT 1)"

private const val BALANCES = "SELECT a.id, a.name, a.color, a.icon, a.initialCents, a.deleted, a.code, $BALANCE AS balance, a.pillar FROM account a ORDER BY a.deleted, a.id"

@Dao
interface LedgerDao {
    @Query(BALANCES)
    fun balances(): Flow<List<AccountBalance>>

    @Query(BALANCES)
    suspend fun balanceList(): List<AccountBalance>

    @Query("SELECT $BALANCE FROM account a WHERE a.id = :id")
    suspend fun balance(id: Long): Long

    @Query("SELECT * FROM account ORDER BY deleted, id")
    suspend fun accounts(): List<Account>

    @Upsert suspend fun upsertAccount(a: Account): Long
    @Query("DELETE FROM account WHERE id = :id") suspend fun removeAccount(id: Long)
    @Query("UPDATE account SET deleted = 1 WHERE id = :id") suspend fun hideAccount(id: Long)
    @Query("SELECT COUNT(*) FROM txn WHERE accountId = :id OR toAccountId = :id") suspend fun accountUsage(id: Long): Int
    @Query("UPDATE recurring SET active = 0 WHERE accountId = :id OR toAccountId = :id") suspend fun pauseRecurringOf(id: Long)
    @Query("UPDATE account SET initialCents = initialCents + :cents WHERE id = :id") suspend fun addToOpening(id: Long, cents: Long)

    /** Transfers between [a] and [b], both ways: merging the two accounts would turn each into a transfer to itself. */
    @Query("DELETE FROM txn WHERE kind = 'TRANSFER' AND ((accountId = :a AND toAccountId = :b) OR (accountId = :b AND toAccountId = :a))")
    suspend fun deleteTransfersBetween(a: Long, b: Long)
    @Query("DELETE FROM recurring WHERE kind = 'TRANSFER' AND ((accountId = :a AND toAccountId = :b) OR (accountId = :b AND toAccountId = :a))")
    suspend fun deleteRecurringTransfersBetween(a: Long, b: Long)
    @Query(
        """
        UPDATE txn SET accountId = CASE accountId WHEN :from THEN :to ELSE accountId END,
          toAccountId = CASE toAccountId WHEN :from THEN :to ELSE toAccountId END
        WHERE accountId = :from OR toAccountId = :from
        """
    )
    suspend fun moveTxns(from: Long, to: Long)
    @Query(
        """
        UPDATE recurring SET accountId = CASE accountId WHEN :from THEN :to ELSE accountId END,
          toAccountId = CASE toAccountId WHEN :from THEN :to ELSE toAccountId END
        WHERE accountId = :from OR toAccountId = :from
        """
    )
    suspend fun moveRecurring(from: Long, to: Long)
    @Query("UPDATE holding SET accountId = :to WHERE accountId = :from") suspend fun moveHoldings(from: Long, to: Long)

    @Query("SELECT * FROM category ORDER BY kind, name COLLATE NOCASE")
    fun categoriesFlow(): Flow<List<Category>>

    @Query("SELECT * FROM category")
    suspend fun categories(): List<Category>

    @Query("SELECT * FROM category WHERE kind = :kind AND name = :name COLLATE NOCASE")
    suspend fun category(kind: CategoryKind, name: String): Category?

    @Query("SELECT * FROM holding WHERE id = :id") suspend fun holding(id: Long): Holding?
    @Query("SELECT * FROM holding") suspend fun holdings(): List<Holding>

    @Upsert suspend fun upsertCategory(c: Category): Long
    @Query("DELETE FROM category WHERE id = :id") suspend fun deleteCategory(id: Long)
    @Query("SELECT COUNT(*) FROM txn WHERE categoryId = :id") suspend fun categoryUsage(id: Long): Int
    @Query("SELECT COUNT(*) FROM recurring WHERE categoryId = :id") suspend fun categoryRecurring(id: Long): Int

    /**
     * Gives [role] to the first expense category called [name], lowercase, with spaces at its ends ignored, when it has
     * transactions, each with a note a trade writes ([booked] or [alsoBooked] match it in a GLOB), and no regular
     * payment: a category the user filled with their own spending under that name stays theirs.
     */
    @Query(FLAG_TRADE_CATEGORY) suspend fun flagTradeCategory(role: String, name: String, booked: String, alsoBooked: String): Int
    @Query("UPDATE txn SET categoryId = :to WHERE categoryId = :from") suspend fun moveCategory(from: Long, to: Long)

    @Upsert suspend fun upsertTxn(t: Txn): Long
    @Insert suspend fun insertTxns(t: List<Txn>)
    @Query("DELETE FROM txn WHERE id = :id") suspend fun deleteTxn(id: Long)
    @Query("SELECT * FROM txn WHERE id = :id") suspend fun txn(id: Long): Txn?
    @Query("SELECT * FROM txn") suspend fun allTxns(): List<Txn>

    /** Expenses and income in the order the category guess learns them. */
    @Query("SELECT * FROM txn WHERE kind != 'TRANSFER' AND categoryId IS NOT NULL ORDER BY date, id")
    fun categorizedFlow(): Flow<List<Txn>>

    @Query(
        """
        SELECT t.id, t.kind, t.amountCents, t.date, t.note, t.accountId, a.name AS accountName,
          t.toAccountId, b.name AS toAccountName, t.categoryId, c.name AS categoryName,
          c.color AS categoryColor, c.icon AS categoryIcon, t.recurringId
        FROM txn t JOIN account a ON a.id = t.accountId
          LEFT JOIN account b ON b.id = t.toAccountId
          LEFT JOIN category c ON c.id = t.categoryId
        WHERE t.date BETWEEN :from AND :to
          AND (:accountId IS NULL OR t.accountId = :accountId OR t.toAccountId = :accountId)
          AND (:categoryId IS NULL OR t.categoryId = :categoryId)
          AND (:query = '' OR t.note LIKE '%' || :query || '%' OR c.name LIKE '%' || :query || '%'
               OR a.name LIKE '%' || :query || '%' OR b.name LIKE '%' || :query || '%')
        ORDER BY t.date DESC, t.id DESC
        LIMIT :limit
        """
    )
    fun txnRows(
        from: LocalDate, to: LocalDate, accountId: Long?, categoryId: Long?, query: String, limit: Int,
    ): Flow<List<TxnRow>>

    @Query(
        """
        SELECT c.id AS categoryId, c.name, c.color, c.icon, SUM(t.amountCents) AS totalCents
        FROM txn t JOIN category c ON c.id = t.categoryId
        WHERE t.kind = :kind AND t.date BETWEEN :from AND :to AND $ACCOUNT_FILTER
        GROUP BY c.id ORDER BY totalCents DESC
        """
    )
    fun categoryTotals(kind: TxnKind, from: LocalDate, to: LocalDate, accountId: Long?): Flow<List<CategoryTotal>>

    @Query(
        """
        SELECT strftime('%Y-%m', t.date * 86400, 'unixepoch') AS month, t.kind, SUM(t.amountCents) AS totalCents
        FROM txn t
        WHERE t.kind != 'TRANSFER' AND t.date BETWEEN :from AND :to AND $ACCOUNT_FILTER
        GROUP BY month, t.kind
        """
    )
    fun monthTotals(from: LocalDate, to: LocalDate, accountId: Long?): Flow<List<MonthTotal>>

    /** The largest expense from [from] to [to] in all accounts, outside the [excluded] categories; ties go to the earliest. */
    @Query(
        """
        SELECT t.note, t.date, t.amountCents, c.name AS categoryName, c.color, c.icon
        FROM txn t JOIN category c ON c.id = t.categoryId
        WHERE t.kind = 'EXPENSE' AND t.date BETWEEN :from AND :to AND t.categoryId NOT IN (:excluded)
        ORDER BY t.amountCents DESC, t.date, t.id LIMIT 1
        """
    )
    fun biggestExpense(from: LocalDate, to: LocalDate, excluded: List<Long>): Flow<ExpenseRow?>

    /** The days from [from] to [to] with an expense in any account, outside the [excluded] categories. */
    @Query("SELECT DISTINCT date FROM txn WHERE kind = 'EXPENSE' AND date BETWEEN :from AND :to AND categoryId NOT IN (:excluded) ORDER BY date")
    fun spendingDays(from: LocalDate, to: LocalDate, excluded: List<Long>): Flow<List<LocalDate>>

    @Query(
        """
        SELECT strftime('%Y-%m', t.date * 86400, 'unixepoch') AS month, c.id AS categoryId, c.name, c.color, c.icon,
          SUM(t.amountCents) AS totalCents, COUNT(*) AS count
        FROM txn t JOIN category c ON c.id = t.categoryId
        WHERE t.kind = 'EXPENSE' AND t.date BETWEEN :from AND :to AND $ACCOUNT_FILTER
        GROUP BY month, c.id
        """
    )
    fun categoryMonths(from: LocalDate, to: LocalDate, accountId: Long?): Flow<List<app.tasca.domain.CategoryMonth>>

    /** Emits on every change to accounts, transactions, regular payments, holdings, prices, fund data or net worth points; the value itself means nothing. */
    @Query("SELECT (SELECT COUNT(*) FROM account) + (SELECT COUNT(*) FROM txn) + (SELECT COUNT(*) FROM recurring) + (SELECT COUNT(*) FROM holding) + (SELECT COUNT(*) FROM quote) + (SELECT COUNT(*) FROM fund) + (SELECT COUNT(*) FROM net_worth_point)")
    fun ledgerChanges(): Flow<Int>

    @Query("SELECT * FROM recurring ORDER BY active DESC, name COLLATE NOCASE")
    fun recurringFlow(): Flow<List<Recurring>>

    @Query("SELECT * FROM recurring WHERE active = 1")
    suspend fun activeRecurring(): List<Recurring>

    @Query("SELECT * FROM recurring") suspend fun allRecurring(): List<Recurring>
    @Query("SELECT * FROM recurring WHERE id = :id") suspend fun recurring(id: Long): Recurring?
    @Upsert suspend fun upsertRecurring(r: Recurring): Long
    @Query("DELETE FROM recurring WHERE id = :id") suspend fun deleteRecurring(id: Long)

    @Query("SELECT * FROM budget") fun budgetsFlow(): Flow<List<Budget>>
    @Query("SELECT * FROM budget") suspend fun budgets(): List<Budget>
    @Upsert suspend fun upsertBudget(b: Budget)
    @Query("DELETE FROM budget WHERE categoryId = :categoryId") suspend fun deleteBudget(categoryId: Long)

    /** Every goal, done ones too, the most important first. */
    @Query("SELECT * FROM goal ORDER BY position, id") fun goalsFlow(): Flow<List<Goal>>
    @Query("SELECT * FROM goal ORDER BY position, id") suspend fun goals(): List<Goal>
    @Upsert suspend fun upsertGoal(g: Goal): Long
    @Query("UPDATE goal SET position = :position WHERE id = :id") suspend fun setGoalPosition(id: Long, position: Int)
    @Query("DELETE FROM goal WHERE id = :id") suspend fun deleteGoal(id: Long)

    @Query("SELECT * FROM holding ORDER BY accountId, name COLLATE NOCASE") fun holdingsFlow(): Flow<List<Holding>>

    /** Where the user put an account's cash in the pillars, or null to sort it automatically. */
    @Query("UPDATE account SET pillar = :pillar WHERE id = :id") suspend fun setAccountPillar(id: Long, pillar: Int?)
    /** Where the user put a holding in the pillars, or null to sort it automatically. */
    @Query("UPDATE holding SET pillar = :pillar WHERE id = :id") suspend fun setHoldingPillar(id: Long, pillar: Int?)
    @Query("UPDATE account SET pillar = NULL") suspend fun clearAccountPillars()
    @Query("UPDATE holding SET pillar = NULL") suspend fun clearHoldingPillars()
    @Query("UPDATE fund SET user_cashLike = NULL") suspend fun clearCashLike()
    @Query("SELECT DISTINCT symbol FROM holding") suspend fun heldSymbols(): List<String>
    @Query("SELECT COUNT(*) FROM holding WHERE accountId = :id") suspend fun holdingCount(id: Long): Int
    @Upsert suspend fun upsertHolding(h: Holding)
    @Query("DELETE FROM holding WHERE id = :id") suspend fun deleteHolding(id: Long)

    @Query("SELECT * FROM quote") fun quotesFlow(): Flow<List<Quote>>
    @Query("SELECT * FROM quote") suspend fun quotes(): List<Quote>
    @Upsert suspend fun upsertQuotes(q: List<Quote>)

    @Query("SELECT * FROM fund ORDER BY symbol") fun fundsFlow(): Flow<List<Fund>>
    @Query("SELECT * FROM fund ORDER BY symbol") suspend fun funds(): List<Fund>
    @Query("SELECT * FROM fund WHERE symbol = :symbol") suspend fun fund(symbol: String): Fund?
    @Upsert suspend fun upsertFund(f: Fund)

    @Query("SELECT EXISTS(SELECT 1 FROM net_worth_point WHERE date = :date)") suspend fun hasPoint(date: LocalDate): Boolean
    @Query("SELECT * FROM net_worth_point ORDER BY date") fun pointsFlow(): Flow<List<NetWorthPoint>>
    @Query("SELECT * FROM net_worth_point ORDER BY date") suspend fun points(): List<NetWorthPoint>
    /** A point already stored for its day stays as it is: the day's point, taken once. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPoints(p: List<NetWorthPoint>)
    /** Each point replaces the one stored for its day: an import, which can correct the past. */
    @Upsert suspend fun upsertPoints(p: List<NetWorthPoint>)

    /** Whether there is anything to show: a transaction, a holding or an opening balance. */
    @Query("SELECT EXISTS(SELECT 1 FROM txn) OR EXISTS(SELECT 1 FROM holding) OR EXISTS(SELECT 1 FROM account WHERE initialCents != 0)")
    suspend fun holdsAnything(): Boolean

    @Query("DELETE FROM holding") suspend fun clearHoldings()
    @Query("DELETE FROM txn") suspend fun clearTxns()
    @Query("DELETE FROM recurring") suspend fun clearRecurring()
    @Query("DELETE FROM budget") suspend fun clearBudgets()
    @Query("DELETE FROM account") suspend fun clearAccounts()
    @Query("DELETE FROM category") suspend fun clearCategories()
    @Query("DELETE FROM fund") suspend fun clearFunds()
    @Query("DELETE FROM net_worth_point") suspend fun clearPoints()
    @Query("DELETE FROM goal") suspend fun clearGoals()
}
