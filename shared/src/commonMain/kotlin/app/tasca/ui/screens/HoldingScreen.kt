package app.tasca.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import app.tasca.Features
import app.tasca.data.Fund
import app.tasca.data.Holding
import app.tasca.data.TypedDetails
import app.tasca.domain.CapSize
import app.tasca.domain.Countries
import app.tasca.domain.Isin
import app.tasca.domain.Money
import app.tasca.domain.Region
import app.tasca.domain.Trade
import app.tasca.domain.TradeSide
import app.tasca.domain.parseDecimal
import app.tasca.io.SymbolHit
import app.tasca.ui.AppViewModel
import app.tasca.ui.AmountsText
import app.tasca.ui.money
import app.tasca.ui.signedMoney
import app.tasca.ui.percent
import app.tasca.ui.plainDecimal
import app.tasca.ui.quantity
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

@Composable
fun EditHoldingScreen(vm: AppViewModel, id: Long?, onDone: () -> Unit) {
    val holdings by vm.holdings.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    val funds by vm.funds.collectAsStateWithLifecycle()
    val breakdown = Features.investmentBreakdown
    val existing = holdings.firstOrNull { it.id == id }

    var picked by remember { mutableStateOf<SymbolHit?>(null) }
    var livePrice by remember { mutableStateOf<Pair<Double, String>?>(null) }
    // What was typed survives rotation, a theme switch and Android closing the app in the background.
    var accountId by rememberSaveable { mutableStateOf<Long?>(null) }
    var quantity by rememberSaveable { mutableStateOf("") }
    var avgPrice by rememberSaveable { mutableStateOf("") }
    var filled by rememberSaveable { mutableStateOf(false) }
    var seededQuantity by rememberSaveable { mutableStateOf("") }
    var seededPrice by rememberSaveable { mutableStateOf("") }
    var isin by rememberSaveable { mutableStateOf("") }
    var ter by rememberSaveable { mutableStateOf("") }
    var seededIsin by rememberSaveable { mutableStateOf("") }
    var seededTer by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var trading by rememberSaveable { mutableStateOf<TradeSide?>(null) }

    LaunchedEffect(existing?.id) {
        val e = existing ?: return@LaunchedEffect
        if (filled) return@LaunchedEffect
        accountId = e.accountId
        quantity = plainDecimal(e.quantity)
        avgPrice = plainDecimal(e.investedCents / 100.0 / e.quantity, 2)
        seededQuantity = quantity
        seededPrice = avgPrice
        filled = true
    }
    val fund = existing?.takeIf { breakdown }?.let { e -> funds.firstOrNull { it.symbol == e.symbol } }
    // A single stock or a cryptocurrency has no ISIN or TER to ask for, unless extraETF knows it by an ISIN.
    val showFund = breakdown && existing != null && !(fund != null && fund.extraEtf.isEmpty && (fund.yahoo.isStock || fund.yahoo.isOther))
    // A field takes the stored value only while it still shows the last one it took, so typing is never overwritten.
    LaunchedEffect(fund?.isin, fund?.typed?.terPct) {
        if (fund == null) return@LaunchedEffect
        val storedIsin = fund.isin.orEmpty()
        val storedTer = fund.typed.terPct?.let { plainDecimal(it) }.orEmpty()
        if (isin == seededIsin) isin = storedIsin
        if (ter == seededTer) ter = storedTer
        seededIsin = storedIsin
        seededTer = storedTer
    }
    // Fields left as they were filled keep the stored numbers, so the rounded average price never rewrites the cost.
    fun shares(typed: Double) = if (existing != null && quantity == seededQuantity) existing.quantity else typed
    fun cost(shares: Double, avg: Double) =
        if (existing != null && avgPrice == seededPrice) existing.investedCents else Trade.cents(shares, avg)
    // A cost worked out from what is typed must stay within what Tasca reads; a stored one is kept as it is.
    fun costFits(shares: Double, avg: Double) = existing != null && avgPrice == seededPrice || Trade.fits(shares, avg)
    // While the price is left as it was filled, new shares keep what was paid, as after a split, and it shows their new average.
    fun typeShares(text: String) {
        quantity = text
        if (existing == null || avgPrice != seededPrice) return
        val n = parseDecimal(text)?.let(::shares)?.takeIf { it > 0 } ?: return
        avgPrice = plainDecimal(existing.investedCents / 100.0 / n, 2)
        seededPrice = avgPrice
    }
    val symbol = existing?.symbol ?: picked?.symbol
    LaunchedEffect(symbol) { livePrice = null; symbol?.let { livePrice = vm.livePrice(it) } }
    LaunchedEffect(balances.size) { if (accountId == null) accountId = balances.firstOrNull { !it.deleted }?.id }

    SubScreen(if (existing == null) "Add stock or ETF" else "Investment", onDone, actions = {
        if (existing != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    }) {
        val p = existing?.let { SymbolHit(it.symbol, it.name, "", "") } ?: picked
        if (p == null) {
            if (id == null) SymbolSearch(vm) { picked = it }
            return@SubScreen
        }
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        val now = livePrice?.let { (price, cur) ->
                            " · today ${money((price * 100).roundToLong())}" + if (cur != currency) " (from $cur)" else ""
                        }.orEmpty()
                        val listing = listOf(p.symbol, p.exchange).filter { it.isNotEmpty() }.joinToString(" · ") + now
                        AmountsText(listing, style = MaterialTheme.typography.bodySmall)
                        if (breakdown && existing == null) p.isin?.let { Text("ISIN $it", style = MaterialTheme.typography.bodySmall) }
                    }
                    if (existing == null) TextButton(onClick = { picked = null }) { Text("Change") }
                }
                if (existing != null) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = { trading = TradeSide.BUY }, Modifier.weight(1f)) { Text("Buy more") }
                        FilledTonalButton(onClick = { trading = TradeSide.SELL }, Modifier.weight(1f)) { Text("Sell") }
                    }
                    Text(
                        "For new trades use Buy and Sell: fees and sale profits are recorded for you. Edit the numbers below only to correct them.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Label("Account")
                ChipRow(balances.filter { !it.deleted || it.id == accountId }.map { it.id to it.name }, accountId) { accountId = it }
                // Named by their labels rather than headings above them, so a screen reader still names a field once it
                // holds text.
                OutlinedTextField(
                    quantity, ::typeShares, Modifier.fillMaxWidth().padding(top = 16.dp), singleLine = true,
                    label = { Text("Shares") }, placeholder = { Text("e.g. 12,345678") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    avgPrice, { avgPrice = it }, Modifier.fillMaxWidth().padding(top = 16.dp), singleLine = true,
                    label = { Text("Average buy price ($currency)") }, placeholder = { Text("As shown by your broker") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                val qty = parseDecimal(quantity)
                val avg = parseDecimal(avgPrice)
                if (qty != null && avg != null && costFits(shares(qty), avg)) {
                    val paid = "Total paid ${money(cost(shares(qty), avg))}"
                    AmountsText(
                        paid,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                when {
                    showFund -> FundDetails(fund, isin, { isin = it.uppercase() }, ter, { ter = it })
                    fund != null && fund.yahoo.isStock -> StockDetails(fund)
                    fund != null -> OtherDetails()
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                onClick = dropUnlessResumed {
                    val qty = parseDecimal(quantity)
                    val avg = parseDecimal(avgPrice)
                    val typed = if (showFund) typedDetails(isin, ter, fund) else null
                    error = when {
                        accountId == null -> "Pick an account"
                        qty == null || qty <= 0 -> "Enter how many shares"
                        avg == null || avg < 0 -> "Enter the average buy price"
                        !costFits(shares(qty), avg) -> tooBigTrade("average price")
                        showFund && isin.isNotBlank() && Isin.parse(isin) == null -> "The ISIN isn't valid. Correct it or clear it."
                        showFund && typed == null -> "Enter the TER as a percent between 0 and 20, such as 0,22, or clear it."
                        else -> null
                    }
                    if (error == null) {
                        val changed = existing == null || accountId != existing.accountId || quantity != seededQuantity || avgPrice != seededPrice
                        if (changed) {
                            val n = shares(qty!!)
                            vm.saveHolding(Holding(existing?.id ?: 0, accountId!!, p.symbol, p.name, n, cost(n, avg!!)))
                        }
                        if (typed != null && typed != (fund?.typed ?: TypedDetails())) vm.saveFundDetails(p.symbol, typed)
                        if (breakdown && existing == null) p.isin?.let { vm.rememberIsin(p.symbol, it) }
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(48.dp),
            ) { Text("Save") }
        }
    }

    // After Android closed the app in the background, the dialog comes back once the holding has loaded again.
    if (existing != null) trading?.let { side ->
        val once = dropUnlessResumed { trading = null; onDone() }
        TradeDialog(side, existing, livePrice?.first, vm.taxRatePct, onDismiss = { trading = null }) { shares, unit, fee, rate, tax ->
            if (trading == null) return@TradeDialog
            if (side == TradeSide.SELL) vm.taxRatePct = rate
            vm.trade(existing.id, side, shares, unit, fee, tax)
            once()
        }
    }
    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${existing.name}?") },
            text = { Text("Only removes it from Investments. Your accounts and transactions don't change.") },
            confirmButton = {
                TextButton(onClick = dropUnlessResumed { vm.deleteHolding(existing.id); confirmDelete = false; onDone() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** What Yahoo says about a single stock: its country, region, sector and size. */
@Composable
private fun StockDetails(fund: Fund) {
    Label("About this stock")
    val y = fund.yahoo
    Text(
        listOfNotNull(
            y.country.ifBlank { null },
            Countries.code(y.country)?.let(Region::of)?.label,
            y.sectors.keys.firstOrNull()?.label,
            y.marketCapUsd?.let { CapSize.ofUsd(it).label },
        ).joinToString(" · ").ifEmpty { "Yahoo Finance has no details for this stock" },
    )
}

/** A cryptocurrency, a currency or the like: all Other, with nothing to type. */
@Composable
private fun OtherDetails() {
    Label("About this investment")
    Text("Counted as Other in the asset mix. It has no TER or ISIN to add.")
}

/**
 * A fund's ISIN and TER as typed; the screen's Save stores them. Each field says what Save will do with it, as
 * clearing an ISIN found automatically drops that fund.
 */
@Composable
private fun FundDetails(fund: Fund?, isin: String, onIsin: (String) -> Unit, ter: String, onTer: (String) -> Unit) {
    val parsed = Isin.parse(isin)
    val isinBad = isin.isNotBlank() && parsed == null
    val fetched = hasFetched(fund)
    val userIsin = fund?.typed?.isin
    val matched = fund?.matchedIsin
    Label("Fund details")
    Text(
        if (fetched) "They apply to every account holding this fund." else "They apply to every account holding it. A single stock needs neither.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        isin, onIsin, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("ISIN") }, singleLine = true,
        placeholder = { Text("e.g. IE00BK5BQT80") }, isError = isinBad,
        supportingText = {
            Text(
                when {
                    isinBad -> "Not a valid ISIN. Check it on the fund's factsheet: 12 characters, like IE00BK5BQT80."
                    parsed == null && userIsin == null && matched != null ->
                        "Save to drop the fund that was found automatically. You can type the right ISIN later."
                    parsed == null && userIsin != null && matched != null && matched != userIsin ->
                        "Save to go back to $matched, the ISIN found automatically."
                    parsed == null && userIsin != null -> "Save to remove this ISIN and the data fetched with it."
                    parsed == null && !fetched -> "Update fund data tries to find it. Type it only if it can't."
                    parsed == null -> "With the ISIN, Update fund data can fetch this fund's regions, sectors and company sizes."
                    fund == null || parsed != fund.isin -> "Tap Update fund data after saving to fetch this fund."
                    fund.extraEtf.name.isBlank() ->
                        "Nothing fetched for this ISIN. Tap Update fund data; if it stays empty, extraETF doesn't list this fund." +
                            if (userIsin == null) " Found automatically." else ""
                    userIsin == null -> "Matched: ${fund.extraEtf.name}. Found automatically: correct or clear it if this is the wrong fund."
                    else -> "Matched: ${fund.extraEtf.name}"
                },
            )
        },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
    )
    val known = fund?.extraEtf?.terPct?.let { it to "extraETF" } ?: fund?.yahoo?.yahooTerPct?.let { it to "Yahoo" }
    val terBad = ter.isNotBlank() && terPct(ter) == null
    OutlinedTextField(
        ter, onTer, Modifier.fillMaxWidth().padding(top = 4.dp), label = { Text("TER") }, singleLine = true,
        suffix = { Text("%") }, isError = terBad,
        supportingText = {
            Text(
                when {
                    terBad -> "A TER is a percent between 0 and 20, such as 0,22."
                    known != null -> "Leave empty to use ${percent(known.first, 2)} from ${known.second}."
                    else -> "No TER known for this fund. Find it on its factsheet."
                },
            )
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/**
 * What the fields hold, or null when the ISIN or the TER isn't valid. An ISIN an update found, left as it is, stays
 * found rather than becoming the user's; cleared, it is rejected, so no update matches it again. Whether the fund
 * counts as cash, which this screen doesn't show, stays as stored, so an unchanged save changes nothing.
 */
private fun typedDetails(isin: String, ter: String, fund: Fund?): TypedDetails? {
    val parsedIsin = if (isin.isBlank()) null else Isin.parse(isin) ?: return null
    val pct = if (ter.isBlank()) null else terPct(ter) ?: return null
    val stored = fund?.typed ?: TypedDetails()
    val matched = fund?.matchedIsin
    return when {
        stored.isin == null && matched != null && parsedIsin == matched -> TypedDetails(pct, null, stored.rejectedIsin)
        stored.isin == null && matched != null && parsedIsin == null -> TypedDetails(pct, null, matched)
        else -> TypedDetails(pct, parsedIsin, stored.rejectedIsin.takeUnless { it == parsedIsin })
    }.copy(cashLike = stored.cashLike)
}

private fun terPct(text: String): Double? = parseDecimal(text)?.takeIf(TypedDetails::isTer)

@Composable
private fun SymbolSearch(vm: AppViewModel, onPick: (SymbolHit) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SymbolHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    fun search() {
        if (query.isBlank()) return
        searching = true; searchError = null
        scope.launch {
            runCatching { vm.searchSymbols(query) }
                .onSuccess { hits = it; if (it.isEmpty()) searchError = "Nothing found for \"$query\"" }
                .onFailure { searchError = "Couldn't reach Yahoo Finance" }
            searching = false
        }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(),
            label = { Text("ISIN, ticker or name") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            trailingIcon = {
                if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else IconButton(onClick = ::search) { Icon(Icons.Outlined.Search, "Search") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        searchError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        if (hits.isNotEmpty()) Text(
            "The same fund trades on several exchanges, euro ones first. After picking, compare today's price with yours.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        LazyColumn {
            items(hits, key = { it.symbol }) { h ->
                Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { onPick(h) }.padding(vertical = 10.dp, horizontal = 4.dp)) {
                    Text(h.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(h.symbol, h.exchange, h.type).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Said for a trade worth more than [Money.MAX_CENTS], the largest amount Tasca reads; [price] names the price's field. */
private fun tooBigTrade(price: String) =
    "That's over ${Money.format(Money.MAX_CENTS - Money.MAX_CENTS % 100, compact = true)}: check the shares and the $price"

@Composable
private fun TradeDialog(
    side: TradeSide,
    h: Holding,
    livePrice: Double?,
    defaultTaxRate: Double,
    onDismiss: () -> Unit,
    onConfirm: (shares: Double, price: Double, feeCents: Long, taxRatePct: Double, taxCents: Long) -> Unit,
) {
    var shares by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf(livePrice?.let { plainDecimal(it, 2) } ?: "") }
    var fee by rememberSaveable { mutableStateOf("1") }
    var taxRate by rememberSaveable { mutableStateOf(plainDecimal(defaultTaxRate, 2)) }
    var error by remember { mutableStateOf<String?>(null) }
    val buy = side == TradeSide.BUY
    val feeCents = Money.parseSigned(fee.ifBlank { "0" })?.takeIf { it >= 0 }
    var feeTried by rememberSaveable { mutableStateOf(false) }
    val feeError = feeCents == null && (feeTried || !Money.mayBecome(fee, signed = false))
    val tooBig = run {
        val s = parseDecimal(shares)
        val p = parseDecimal(price)
        s != null && p != null && !Trade.fits(s, p)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (buy) "Buy more" else "Sell", maxLines = 1) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    shares, { shares = it }, label = { Text("Shares") }, singleLine = true,
                    supportingText = { if (!buy) Text("You have ${plainDecimal(h.quantity)}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    price, { price = it }, label = { Text("Price per share") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                val feeField: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedTextField(
                        fee, { fee = it; feeTried = false }, modifier, label = { Text("Fee") }, singleLine = true, isError = feeError,
                        supportingText = if (feeError) { { Text("An amount, or 0") } } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                val taxField: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedTextField(
                        taxRate, { taxRate = it }, modifier, label = { Text("Tax on gain %") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                // At large text half a row is too narrow for the tax rate's label, which would wrap over the border.
                if (LocalDensity.current.fontScale >= LARGE_TEXT_FROM) {
                    feeField(Modifier.fillMaxWidth())
                    if (!buy) taxField(Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    feeField(Modifier.weight(1f))
                    if (!buy) taxField(Modifier.weight(1f))
                }
                val s = parseDecimal(shares)
                val p = parseDecimal(price)
                val outcome = when {
                    s == null || p == null || s <= 0 || tooBig -> null
                    // The shares as Tasca reads them, then what leaves the account's cash, fee included. Shares read
                    // otherwise than meant, such as "1.125" typed on a number pad with only a dot, which is 1125, show in
                    // the total, and in the shares too on a phone that writes 1125 as "1,125".
                    buy -> if (p > 0 && feeCents != null) {
                        val read = quantity(s)
                        "$read ${if (read == "1") "share" else "shares"} · Total ${money(Trade.cents(s, p) + feeCents)}"
                    } else null
                    s <= h.quantity + 1e-6 -> {
                        val o = Trade.sale(Trade.apply(side, h.quantity, h.investedCents, s, p), s, p, feeCents ?: 0, parseDecimal(taxRate) ?: 0.0)
                        "Gain ${signedMoney(o.gainCents)} · tax ${money(o.taxCents)} · you receive ${money(o.receivedCents)}"
                    }
                    else -> null
                }
                outcome?.let {
                    AmountsText(it, style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                }
                if (tooBig) Text(tooBigTrade("price"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Text(
                    if (buy) "Paid from this account's cash. If you sent new money to the broker, record that transfer first."
                    else "Goes to this account's cash. Gain, fee and tax are recorded for you. The tax applies only to a gain, after the fee.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !feeError && !tooBig, onClick = {
                val s = parseDecimal(shares)
                val p = parseDecimal(price)
                val f = feeCents ?: run {
                    feeTried = true
                    return@TextButton
                }
                error = when {
                    s == null || s <= 0 -> "Enter the shares"
                    !buy && s > h.quantity + 1e-6 -> "You only have ${plainDecimal(h.quantity)}"
                    p == null || p <= 0 -> "Enter the price"
                    !buy && (parseDecimal(taxRate) ?: -1.0) !in 0.0..100.0 -> "Enter a tax rate between 0 and 100"
                    else -> null
                }
                if (error == null) {
                    val rate = if (buy) 0.0 else parseDecimal(taxRate)!!
                    val tax = if (buy) 0 else Trade.sale(Trade.apply(side, h.quantity, h.investedCents, s!!, p!!), s, p, f, rate).taxCents
                    onConfirm(s!!, p!!, f, rate, tax)
                }
            }) { Text(if (buy) "Buy" else "Sell") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
