package app.tasca.io

import app.tasca.data.CategoryKind
import app.tasca.data.NetWorth
import app.tasca.data.TradeRole
import app.tasca.data.TypedDetails
import app.tasca.data.TxnKind
import app.tasca.domain.Frequency
import app.tasca.domain.Isin
import app.tasca.domain.Money
import app.tasca.domain.Period
import app.tasca.domain.parseDecimal
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs
import kotlin.math.floor

/** One transaction as it appears in a spreadsheet: accounts and categories by name. */
data class SheetRow(
    val kind: TxnKind,
    val date: LocalDate,
    val account: String,
    val toAccount: String? = null,
    val category: String? = null,
    val amountCents: Long,
    val note: String = "",
    val accountCode: String? = null,
    val toAccountCode: String? = null,
)

/** An account's opening balance, which no transaction carries, its state, and where the user put its cash in the pillars ([pillar], as `Account.pillar`). */
data class AccountSheetRow(val name: String, val openingCents: Long, val deleted: Boolean, val code: String? = null, val pillar: Int? = null)

data class HoldingSheetRow(
    val account: String, val symbol: String, val name: String, val quantity: Double, val investedCents: Long, val accountCode: String? = null,
    /** Where the user put it in the pillars, as `Holding.pillar`. */
    val pillar: Int? = null,
)

/** A regular payment with accounts and category by name; [posted] keeps a restore from posting past occurrences again. */
data class RecurringSheetRow(
    val name: String,
    val kind: TxnKind,
    val amountCents: Long,
    val account: String,
    val accountCode: String?,
    val toAccount: String?,
    val toAccountCode: String?,
    val category: String?,
    val frequency: Frequency,
    val every: Int,
    val start: LocalDate,
    val end: LocalDate?,
    val posted: Int,
    val active: Boolean,
)

/** [trade]: what trades book into the category, if they do; none in a backup from before categories had it. */
data class CategorySheetRow(val name: String, val kind: CategoryKind, val color: Int, val icon: String, val trade: TradeRole? = null)

/** What the user typed or picked for an instrument; an ISIN an update matched is not backed up, it is matched again. */
data class FundSheetRow(val symbol: String, val typed: TypedDetails)

/** A monthly limit on an expense category. */
data class BudgetSheetRow(val category: String, val monthlyCents: Long)

/** One day's net worth point. */
data class PointSheetRow(val day: LocalDate, val figures: NetWorth)

/** A planned expense; [order] counts from 1, the most important first. */
data class GoalSheetRow(val name: String, val amountCents: Long, val due: YearMonth, val order: Int, val done: Boolean)

/** Everything a backup holds besides the transactions; empty in files from the previous app. */
data class Config(
    val accounts: List<AccountSheetRow> = emptyList(),
    val holdings: List<HoldingSheetRow> = emptyList(),
    val recurring: List<RecurringSheetRow> = emptyList(),
    val categories: List<CategorySheetRow> = emptyList(),
    val budgets: List<BudgetSheetRow> = emptyList(),
    /** App settings by key, e.g. "currency" to "EUR". */
    val settings: Map<String, String> = emptyMap(),
    val funds: List<FundSheetRow> = emptyList(),
    val points: List<PointSheetRow> = emptyList(),
    val goals: List<GoalSheetRow> = emptyList(),
)

data class ParsedWorkbook(val rows: List<SheetRow>, val problems: List<String>, val config: Config = Config())

/**
 * The workbook layout: one sheet each for expenses, income and transfers, with the same headers the
 * previous money manager exported, so files move both ways. Reading also accepts Italian headers and a
 * single sheet with a type column or signed amounts.
 */
object LedgerSheets {
    private val TXN_HEADER = listOf(
        "Date and time", "Category", "Account", "Amount in default currency", "Default currency",
        "Amount in account currency", "Account currency", "Transaction amount in transaction currency",
        "Transaction currency", "Tags", "Comment", "Account code",
    )
    private val TRANSFER_HEADER = listOf(
        "Date and time", "Outgoing", "Incoming", "Amount in outgoing currency", "Outgoing currency",
        "Amount in incoming currency", "Incoming currency", "Comment", "Outgoing code", "Incoming code",
    )

    private enum class Field(vararg val names: String) {
        DATE("date and time", "date", "data", "giorno"),
        TYPE("type", "tipo"),
        CATEGORY("category", "categoria"),
        ACCOUNT("account", "conto"),
        FROM("outgoing", "from account", "from", "conto origine", "da"),
        TO("incoming", "to account", "to", "conto destinazione", "a"),
        AMOUNT(
            "amount in account currency", "amount in outgoing currency", "amount in default currency",
            "amount", "importo", "valore",
        ),
        NOTE("comment", "note", "notes", "commento", "nota", "description", "descrizione"),
        ACCOUNT_CODE("account code"),
        FROM_CODE("outgoing code"),
        TO_CODE("incoming code"),
    }

    private val ACCOUNTS_HEADER = listOf("Account", "Opening balance", "Deleted", "Code", "Pillar")
    private val HOLDINGS_HEADER = listOf("Account", "Symbol", "Name", "Shares", "Total paid", "Account code", "Pillar")

    /**
     * A Pillar column's words, in English only, by the number stored: blank sorts itself, then "Leave out",
     * "Liquidity", "Emergency fund", "Planned expenses" and "Long-term", read in any case.
     */
    private val PILLAR_WORDS = listOf("Leave out", "Liquidity", "Emergency fund", "Planned expenses", "Long-term")

    private fun pillarCell(pillar: Int?): Cell = text(pillar?.let { PILLAR_WORDS.getOrNull(it) })

    /**
     * A Pillar column's [cell] as stored: null when blank, else the number of its word up to [highest] (3 for an
     * account, whose cash is never long-term), or [NOT_A_PILLAR] for anything else.
     */
    private fun pillarOf(cell: Cell?, highest: Int): Int? {
        val word = cell?.text().orEmpty()
        if (word.isEmpty()) return null
        return PILLAR_WORDS.indexOfFirst { it.equals(word, ignoreCase = true) }.takeIf { it in 0..highest } ?: NOT_A_PILLAR
    }

    private const val NOT_A_PILLAR = -1

    /** A Cash-like cell: yes or true, no or false, in any case; null when blank, and [unreadable] for anything else. */
    private fun cashLikeOf(cell: Cell?, unreadable: () -> Unit): Boolean? = when (cell?.text().orEmpty().lowercase()) {
        "" -> null
        "yes", "true" -> true
        "no", "false" -> false
        else -> null.also { unreadable() }
    }

    private val RECURRING_HEADER = listOf(
        "Name", "Type", "Amount", "Account", "Account code", "To account", "To account code", "Category",
        "Frequency", "Every", "Start", "End", "Already posted", "Active",
    )
    private val CATEGORIES_HEADER = listOf("Category", "Type", "Color", "Icon", "Trade")
    private val BUDGETS_HEADER = listOf("Category", "Monthly budget")
    private val SETTINGS_HEADER = listOf("Setting", "Value")
    /**
     * Read by header: files from before the ISIN have only Symbol and TER %, some with region columns after them,
     * which reading ignores.
     */
    private val FUNDS_HEADER = listOf("Symbol", "ISIN", "TER %", "Rejected ISIN", "Cash-like")

    /**
     * The daily net worth points, read by position. The first column is "Day", not "Date", so that versions of the
     * app from before this sheet don't read it as transactions. Net worth is written for reading only.
     */
    private val POINTS_HEADER = listOf("Day", "Cash not invested", "Invested at cost", "Gain or loss", "Net worth")

    /** Read by position. "By" is the month, written as 2027-09. */
    private val GOALS_HEADER = listOf("Name", "Amount", "By", "Order", "Done")

    /** Sheets that hold configuration, never transactions, whatever their cells say. */
    private val CONFIG_SHEETS = setOf(
        "accounts", "investments", "regular payments", "categories", "budgets", "settings", "fund details", "net worth by day", "goals",
    )

    private fun table(name: String, header: List<String>, rows: List<List<Cell>>) =
        Sheet(name, listOf(listOf(Cell.Text(name.lowercase())), header.map { Cell.Text(it) }) + rows)

    private fun text(s: String?) = Cell.Text(s.orEmpty())
    private fun yes(b: Boolean) = Cell.Text(if (b) "yes" else "")
    private fun money(cents: Long) = Cell.Num(Money.toDouble(cents))
    private fun Double?.cell() = if (this == null) Cell.Empty else Cell.Num(this)

    fun write(rows: List<SheetRow>, currency: String, config: Config = Config()): List<Sheet> {
        fun txnSheet(name: String, title: String, kind: TxnKind) = Sheet(
            name,
            listOf(listOf(Cell.Text(title)), TXN_HEADER.map { Cell.Text(it) }) +
                rows.filter { it.kind == kind }.map {
                    val amount = Cell.Num(Money.toDouble(it.amountCents))
                    listOf(
                        Cell.Date(it.date), Cell.Text(it.category.orEmpty()), Cell.Text(it.account),
                        amount, Cell.Text(currency), amount, Cell.Text(currency),
                        Cell.Empty, Cell.Empty, Cell.Empty, Cell.Text(it.note), Cell.Text(it.accountCode.orEmpty()),
                    )
                },
        )
        val transfers = Sheet(
            "Transfers",
            listOf(listOf(Cell.Text("transfers list")), TRANSFER_HEADER.map { Cell.Text(it) }) +
                rows.filter { it.kind == TxnKind.TRANSFER }.map {
                    listOf(
                        Cell.Date(it.date), Cell.Text(it.account), Cell.Text(it.toAccount.orEmpty()),
                        Cell.Num(Money.toDouble(it.amountCents)), Cell.Text(currency), Cell.Empty, Cell.Empty, Cell.Text(it.note),
                        Cell.Text(it.accountCode.orEmpty()), Cell.Text(it.toAccountCode.orEmpty()),
                    )
                },
        )
        return listOf(
            txnSheet("Expenses", "expenses list", TxnKind.EXPENSE),
            txnSheet("Income", "income list", TxnKind.INCOME),
            transfers,
            table("Accounts", ACCOUNTS_HEADER, config.accounts.map {
                listOf(text(it.name), money(it.openingCents), yes(it.deleted), text(it.code), pillarCell(it.pillar))
            }),
            table("Investments", HOLDINGS_HEADER, config.holdings.map {
                listOf(
                    text(it.account), text(it.symbol), text(it.name), Cell.Num(it.quantity), money(it.investedCents), text(it.accountCode),
                    pillarCell(it.pillar),
                )
            }),
            table("Regular payments", RECURRING_HEADER, config.recurring.map {
                listOf(
                    text(it.name), text(it.kind.name), money(it.amountCents), text(it.account), text(it.accountCode),
                    text(it.toAccount), text(it.toAccountCode), text(it.category), text(it.frequency.name), Cell.Num(it.every.toDouble()),
                    Cell.Date(it.start), it.end?.let { e -> Cell.Date(e) } ?: Cell.Empty, Cell.Num(it.posted.toDouble()), yes(it.active),
                )
            }),
            table("Categories", CATEGORIES_HEADER, config.categories.map {
                listOf(text(it.name), text(it.kind.name), text("#" + it.color.toUInt().toString(16).uppercase().padStart(8, '0')), text(it.icon), text(it.trade?.name))
            }),
            table("Budgets", BUDGETS_HEADER, config.budgets.map { listOf(text(it.category), money(it.monthlyCents)) }),
            table("Settings", SETTINGS_HEADER, config.settings.map { (k, v) -> listOf(text(k), text(v)) }),
            table("Fund details", FUNDS_HEADER, config.funds.map { f ->
                listOf(text(f.symbol), text(f.typed.isin), f.typed.terPct.cell(), text(f.typed.rejectedIsin), text(f.typed.cashLike?.let { if (it) "yes" else "no" }))
            }),
            table("Net worth by day", POINTS_HEADER, config.points.map {
                val f = it.figures
                listOf(Cell.Date(it.day), money(f.cashCents), money(f.investedCents), money(f.gainCents), money(f.netWorthCents))
            }),
            table("Goals", GOALS_HEADER, config.goals.map {
                listOf(text(it.name), money(it.amountCents), text(it.due.toString()), Cell.Num(it.order.toDouble()), yes(it.done))
            }),
        )
    }

    /** Rows of a sheet after the header row whose first cell is [firstHeader]; empty when the sheet is absent. */
    private fun body(sheets: List<Sheet>, name: String, firstHeader: String): List<List<Cell>> =
        header(sheets, name, firstHeader)?.let { (sheet, h) -> sheet.rows.drop(h + 1).filter { r -> r.any { it != Cell.Empty } } }.orEmpty()

    /** The sheet called [name] and the index of its header row, whose first cell is [firstHeader] in any case. */
    private fun header(sheets: List<Sheet>, name: String, firstHeader: String): Pair<Sheet, Int>? {
        val sheet = sheets.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        val h = sheet.rows.indexOfFirst { (it.firstOrNull() as? Cell.Text)?.value?.trim().equals(firstHeader, ignoreCase = true) }
        return if (h < 0) null else sheet to h
    }

    private fun Cell.text() = when (this) { is Cell.Text -> value.trim(); is Cell.Num -> value.toString(); else -> "" }
    private fun Cell.num(): Double? = when (this) { is Cell.Num -> value; is Cell.Text -> value.replace(',', '.').toDoubleOrNull(); else -> null }

    fun read(sheets: List<Sheet>): ParsedWorkbook {
        val rows = mutableListOf<SheetRow>()
        val problems = mutableListOf<String>()
        for (sheet in sheets) {
            if (sheet.name.lowercase() in CONFIG_SHEETS) continue
            val headerIndex = sheet.rows.indexOfFirst { r -> r.any { c -> c is Cell.Text && Field.DATE.matches(c.value) } }
            if (headerIndex < 0) continue
            val header = sheet.rows[headerIndex].map { (it as? Cell.Text)?.value?.trim()?.lowercase().orEmpty() }
            val cols = Field.entries.associateWith { f -> f.names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } } }
            val sheetKind = kindOf(sheet.name)
                ?: if (cols[Field.FROM] != null && cols[Field.TO] != null) TxnKind.TRANSFER else null

            sheet.rows.drop(headerIndex + 1).forEachIndexed { i, cells ->
                if (cells.all { it == Cell.Empty || (it is Cell.Text && it.value.isBlank()) }) return@forEachIndexed
                fun cell(f: Field): Cell = cols[f]?.let { cells.getOrNull(it) } ?: Cell.Empty
                fun text(f: Field): String = when (val c = cell(f)) {
                    is Cell.Text -> c.value.trim()
                    is Cell.Num -> c.value.toString()
                    else -> ""
                }
                val where = "${sheet.name} row ${headerIndex + i + 2}"
                val date = dateOf(cell(Field.DATE)) ?: return@forEachIndexed problems.plusAssign("$where: unreadable date")
                val signed = amountOf(cell(Field.AMOUNT)) ?: return@forEachIndexed problems.plusAssign("$where: unreadable amount")
                if (signed == 0L) return@forEachIndexed problems.plusAssign("$where: zero amount skipped")
                // A sheet named for its kind holds positive amounts, as Tasca and the old app write them.
                if (signed < 0 && kindOf(sheet.name) != null) return@forEachIndexed problems.plusAssign("$where: negative amount skipped")
                val kind = sheetKind ?: kindOf(text(Field.TYPE)) ?: if (signed < 0) TxnKind.EXPENSE else TxnKind.INCOME
                val note = text(Field.NOTE)
                val row = if (kind == TxnKind.TRANSFER) {
                    val from = text(Field.FROM).ifEmpty { text(Field.ACCOUNT) }
                    val to = text(Field.TO)
                    val fromCode = text(Field.FROM_CODE).ifEmpty { text(Field.ACCOUNT_CODE) }
                    val toCode = text(Field.TO_CODE)
                    if (from.isEmpty() || to.isEmpty() || (from.equals(to, ignoreCase = true) && fromCode == toCode)) {
                        return@forEachIndexed problems.plusAssign("$where: transfer needs two different accounts")
                    }
                    SheetRow(kind, date, from, to, null, abs(signed), note, fromCode.ifEmpty { null }, toCode.ifEmpty { null })
                } else {
                    val account = text(Field.ACCOUNT).ifEmpty { "Main" }
                    SheetRow(
                        kind, date, account, null, text(Field.CATEGORY).ifEmpty { "Altro" }, abs(signed), note,
                        text(Field.ACCOUNT_CODE).ifEmpty { null },
                    )
                }
                rows += row
            }
        }
        // A file of net worth days or goals alone has nothing missing.
        val configOnly = body(sheets, "Net worth by day", "Day").isNotEmpty() || body(sheets, "Goals", "Name").isNotEmpty()
        if (rows.isEmpty() && problems.isEmpty() && !configOnly) problems += "No sheet with a Date column was found"
        // A Pillar word that can't be read is reported, and the row is kept, sorting itself.
        fun pillarAt(sheet: String, i: Int, cell: Cell?, highest: Int): Int? {
            val pillar = pillarOf(cell, highest)
            if (pillar == NOT_A_PILLAR) problems += "$sheet row ${i + 3}: pillar unreadable"
            return pillar.takeUnless { it == NOT_A_PILLAR }
        }
        val accounts = body(sheets, "Accounts", "Account").mapIndexedNotNull { i, r ->
            val name = r.getOrNull(0)?.text().orEmpty()
            val opening = r.getOrNull(1)?.let(::amountOf)
            if (name.isNotEmpty() && opening == null) problems += "Accounts row ${i + 3}: unreadable amount"
            if (name.isEmpty() || opening == null) null
            else AccountSheetRow(
                name, opening, r.getOrNull(2)?.text() == "yes", r.getOrNull(3)?.text()?.ifEmpty { null },
                pillarAt("Accounts", i, r.getOrNull(4), 3),
            )
        }
        val holdings = body(sheets, "Investments", "Account").mapIndexedNotNull { i, r ->
            val qty = r.getOrNull(3)?.let(::sharesOf)
            val paid = r.getOrNull(4)?.let(::amountOf)
            val account = r.getOrNull(0)?.text().orEmpty()
            val symbol = r.getOrNull(1)?.text().orEmpty()
            if (account.isNotEmpty() && symbol.isNotEmpty()) when {
                qty == null -> problems += "Investments row ${i + 3}: unreadable shares"
                paid == null -> problems += "Investments row ${i + 3}: unreadable amount"
            }
            if (account.isEmpty() || symbol.isEmpty() || qty == null || paid == null) null
            else HoldingSheetRow(
                account, symbol, r.getOrNull(2)?.text().orEmpty().ifEmpty { symbol }, qty, paid,
                r.getOrNull(5)?.text()?.ifEmpty { null }, pillarAt("Investments", i, r.getOrNull(6), 4),
            )
        }
        val recurring = body(sheets, "Regular payments", "Name").mapIndexedNotNull { i, r ->
            fun at(c: Int) = r.getOrNull(c) ?: Cell.Empty
            fun opt(c: Int) = at(c).text().ifEmpty { null }
            val row = runCatching {
                RecurringSheetRow(
                    name = at(0).text(),
                    kind = TxnKind.valueOf(at(1).text()),
                    amountCents = amountOf(at(2))!!,
                    account = opt(3)!!,
                    accountCode = opt(4), toAccount = opt(5), toAccountCode = opt(6), category = opt(7),
                    frequency = Frequency.valueOf(at(8).text()),
                    every = at(9).num()!!.toInt(),
                    start = dateOf(at(10))!!,
                    end = dateOf(at(11)),
                    posted = at(12).num()!!.toInt(),
                    active = at(13).text() == "yes",
                )
            }.getOrNull()
            val valid = row != null && row.amountCents > 0 && row.every > 0 && row.posted >= 0 &&
                if (row.kind == TxnKind.TRANSFER) row.toAccount != null else row.category != null
            if (!valid) problems += "Regular payments row ${i + 3}: unreadable"
            row.takeIf { valid }
        }
        val categories = body(sheets, "Categories", "Category").mapNotNull { r ->
            val name = r.getOrNull(0)?.text().orEmpty()
            val kind = runCatching { CategoryKind.valueOf(r.getOrNull(1)?.text().orEmpty()) }.getOrNull()
            val color = r.getOrNull(2)?.text()?.removePrefix("#")?.toLongOrNull(16)?.toInt()
            val icon = r.getOrNull(3)?.text().orEmpty()
            val trade = r.getOrNull(4)?.text()?.let { t -> TradeRole.entries.firstOrNull { it.name == t } }
            if (name.isEmpty() || kind == null || color == null || icon.isEmpty()) null else CategorySheetRow(name, kind, color, icon, trade)
        }
        val budgets = body(sheets, "Budgets", "Category").mapIndexedNotNull { i, r ->
            val name = r.getOrNull(0)?.text().orEmpty()
            val limit = r.getOrNull(1)?.let(::amountOf)
            if (name.isNotEmpty() && limit == null) problems += "Budgets row ${i + 3}: unreadable amount"
            if (name.isEmpty() || limit == null || limit <= 0) null else BudgetSheetRow(name, limit)
        }
        val settings = body(sheets, "Settings", "Setting").mapNotNull { r ->
            r.getOrNull(0)?.text()?.ifEmpty { null }?.let { it to r.getOrNull(1)?.text().orEmpty() }
        }.toMap()
        // "ISIN", "isin", "TER %" and "TER%" alike. Files from before "Rejected ISIN" have no such column.
        val fundColumns = header(sheets, "Fund details", "Symbol")
            ?.let { (sheet, h) -> sheet.rows[h].map { c -> c.text().lowercase().filterNot(Char::isWhitespace) } }.orEmpty()
        val isinColumn = fundColumns.indexOf("isin")
        val terColumn = fundColumns.indexOf("ter%")
        val rejectedColumn = fundColumns.indexOf("rejectedisin")
        // Files from before the pillars have no Cash-like column.
        val cashLikeColumn = fundColumns.indexOfFirst { it == "cash-like" || it == "cashlike" }
        val funds = body(sheets, "Fund details", "Symbol").mapIndexedNotNull { i, r ->
            val symbol = r.getOrNull(0)?.text().orEmpty()
            fun isinAt(column: Int) = r.getOrNull(column)?.text().orEmpty().ifEmpty { null }?.let { Isin.parse(it) ?: it }
            val terCell = r.getOrNull(terColumn) ?: Cell.Empty
            // An answer that can't be read is reported, and the fund's other details kept.
            val cashLike = cashLikeOf(r.getOrNull(cashLikeColumn)) { problems += "Fund details row ${i + 3}: cash-like unreadable" }
            val typed = TypedDetails(terCell.num(), isinAt(isinColumn), isinAt(rejectedColumn), cashLike)
            val valid = symbol.isNotEmpty() && typed.isValid && (typed.terPct != null || terCell.text().isEmpty())
            if (!valid) problems += "Fund details row ${i + 3}: unreadable"
            FundSheetRow(symbol, typed).takeIf { valid }
        }
        val points = body(sheets, "Net worth by day", "Day").mapIndexedNotNull { i, r ->
            val day = dateOf(r.getOrNull(0) ?: Cell.Empty)
            val (cash, invested, gain) = (1..3).map { r.getOrNull(it)?.let(::amountOf) }
            if (day == null || cash == null || invested == null || gain == null) {
                problems += "Net worth by day row ${i + 3}: unreadable"
                return@mapIndexedNotNull null
            }
            PointSheetRow(day, NetWorth(cash, invested, gain))
        }
        // A row without an order goes where it is in the sheet.
        val goals = body(sheets, "Goals", "Name").mapIndexedNotNull { i, r ->
            val name = r.getOrNull(0)?.text().orEmpty()
            // Read as parseAmount reads text: "1.200,50" and "€ 6000" too.
            val amount = r.getOrNull(1)?.let(::amountOf)
            val due = monthOf(r.getOrNull(2) ?: Cell.Empty)
            if (name.isEmpty() || amount == null || amount <= 0 || due == null) {
                problems += "Goals row ${i + 3}: unreadable"
                return@mapIndexedNotNull null
            }
            val done = r.getOrNull(4)?.text().orEmpty().let { it.equals("yes", ignoreCase = true) || it.equals("true", ignoreCase = true) }
            GoalSheetRow(name, amount, due, r.getOrNull(3)?.num()?.toInt() ?: (i + 1), done)
        }
        return ParsedWorkbook(rows, problems, Config(accounts, holdings, recurring, categories, budgets, settings, funds, points, goals))
    }

    private fun Field.matches(s: String) = names.contains(s.trim().lowercase())

    private fun kindOf(name: String): TxnKind? = name.trim().lowercase().let { n ->
        when {
            n.startsWith("expense") || n.startsWith("spes") || n.startsWith("uscit") -> TxnKind.EXPENSE
            n.startsWith("income") || n.startsWith("entrat") -> TxnKind.INCOME
            n.startsWith("transfer") || n.startsWith("trasferim") || n.startsWith("giroconto") -> TxnKind.TRANSFER
            else -> null
        }
    }

    /**
     * A date in a cell, up to 31 December 2999 ([Period.FAR]), so that any date read comes back from the backup that
     * writes it as a serial. A number is a date serial, except eight digits that make a date read as yyyyMMdd, such as
     * 20261009, which is how a date typed without separators stays in a spreadsheet.
     */
    private fun dateOf(c: Cell): LocalDate? = when (c) {
        is Cell.Date -> c.value
        is Cell.Num -> compactDate(c.value) ?: c.value.takeIf { it >= FIRST_SERIAL_DAY && it < LAST_SERIAL }?.let(Xlsx::serialToDate)
        is Cell.Text -> parseDate(c.value.trim().split(' ', 'T').first())
        Cell.Empty -> null
    }?.takeIf { it <= Period.FAR }

    /**
     * "2027-09" as written, or any date in the month: a spreadsheet turns a retyped "2027-09" into a date. A number is
     * a date serial only from 2000 on ([FIRST_SERIAL]), so that a year typed alone, such as 2027, is unreadable rather
     * than a month of 1905.
     */
    private fun monthOf(c: Cell): YearMonth? = when (c) {
        is Cell.Text -> runCatching { YearMonth.parse(c.value.trim()) }.getOrNull() ?: dateOf(c)?.yearMonth
        is Cell.Num -> c.takeIf { it.value >= FIRST_SERIAL }?.let(::dateOf)?.yearMonth
        else -> dateOf(c)?.yearMonth
    }

    /** 1 January 2000 as a spreadsheet's date serial. */
    private const val FIRST_SERIAL = 36_526.0

    /** 1 January of the year 1, the first day a text date can be, as a spreadsheet's date serial. */
    private val FIRST_SERIAL_DAY = Xlsx.dateToSerial(LocalDate(1, 1, 1)).toDouble()

    /** The day after [Period.FAR] as a spreadsheet's date serial: no date of Tasca's is that late. */
    private val LAST_SERIAL = Xlsx.dateToSerial(Period.FAR) + 1.0

    /** [n] written as yyyyMMdd, such as 20261009, when it is a whole number that makes a real date between 1900 and 2999. */
    private fun compactDate(n: Double): LocalDate? {
        if (n != floor(n) || n < 19_000_101 || n > 29_991_231) return null
        val digits = n.toLong()
        return runCatching { LocalDate((digits / 10_000).toInt(), (digits / 100 % 100).toInt(), (digits % 100).toInt()) }.getOrNull()
    }

    /** A number of shares above zero: a number, or text read as the Shares field reads it, such as "12,5" or "1.234,5". */
    private fun sharesOf(c: Cell): Double? = when (c) {
        is Cell.Num -> c.value
        is Cell.Text -> parseDecimal(c.value)
        else -> null
    }?.takeIf { it.isFinite() && it > 0 }

    /** A money amount in a cell, under a billion either way, as [parseAmount] reads text; null for anything else. */
    private fun amountOf(c: Cell): Long? = when (c) {
        is Cell.Num -> c.value.takeIf { it.isFinite() && abs(it) < 1e9 }?.let(Money::fromDouble)
        is Cell.Text -> parseAmount(c.value)
        else -> null
    }

    /**
     * A money amount written in a text cell: "1.234,56", "1,234.56", "1.200", "12,5" and "-7", with a currency sign or
     * spaces around it, read as [Money.parseSigned] reads them. Null for anything else.
     */
    fun parseAmount(raw: String): Long? = Money.parseSigned(raw.filter { it.isDigit() || it == ',' || it == '.' || it == '-' || it == '−' })
}

/**
 * A date written as yyyy-MM-dd, d/M/yyyy, d.M.yyyy, d-M-yyyy, M/d/yyyy or yyyy/M/d, tried in that order.
 * Reads each layout as java.time's DateTimeFormatter.ofPattern does by default: a year has exactly four digits,
 * or a plus sign and more, and a day past the end of the month moves back to its last day (31/2 is 28/2).
 */
internal fun parseDate(text: String): LocalDate? = DATE_LAYOUTS.firstNotNullOfOrNull { it.parse(text) }

/** [fields] in order: Y year, M month, D day, separated by [separator]; [padded] month and day take exactly two digits. */
private class DateLayout(val fields: String, val separator: Char, val padded: Boolean = false) {
    fun parse(text: String): LocalDate? {
        val values = HashMap<Char, Long>()
        var pos = 0
        for ((i, field) in fields.withIndex()) {
            if (i > 0) {
                if (text.getOrNull(pos) != separator) return null
                pos++
            }
            val plus = field == 'Y' && text.getOrNull(pos) == '+'
            if (plus) pos++
            val from = pos
            while (pos < text.length && text[pos] in '0'..'9' && pos - from < 19) pos++
            val width = pos - from
            val valid = when {
                field == 'Y' -> if (plus) width > 4 else width == 4
                padded -> width == 2
                else -> width >= 1
            }
            if (!valid) return null
            values[field] = text.substring(from, pos).toLongOrNull() ?: return null
        }
        if (pos != text.length) return null
        val year = values.getValue('Y')
        val month = values.getValue('M')
        val day = values.getValue('D')
        if (year !in 1..999_999_999 || month !in 1..12 || day !in 1..31) return null
        val days = YearMonth(year.toInt(), month.toInt()).numberOfDays
        return LocalDate(year.toInt(), month.toInt(), minOf(day.toInt(), days))
    }
}

private val DATE_LAYOUTS = listOf(
    DateLayout("YMD", '-', padded = true), DateLayout("DMY", '/'), DateLayout("DMY", '.'),
    DateLayout("DMY", '-'), DateLayout("MDY", '/'), DateLayout("YMD", '/'),
)
