# Investment breakdown: plan and status

Branch: `investment-breakdown`. Status: **in progress**. Update the checkboxes as each step lands.

## Goal

A toggle at the top of the Investments page switches between **Holdings** (today's list) and **Breakdown**. Breakdown shows how the portfolio splits by asset class, region and sector, and what it costs: the average TER and the yearly cost in money.

## What Yahoo Finance has (checked on 2026-11-30)

The fund data comes from `https://query2.finance.yahoo.com/v10/finance/quoteSummary/{symbol}?modules=quoteType,topHoldings,fundProfile,assetProfile&crumb={crumb}`.

| Data | Where | Coverage |
|---|---|---|
| Sectors of an ETF | `topHoldings.sectorWeightings`: a list of one-key objects, for example `{"technology": {"raw": 0.3149}}` | All equity ETFs tried, UCITS ones included (VWCE.DE, SWDA.MI, CSPX.L, EIMI.MI, XDWD.DE). Bond ETFs have an empty list. |
| Asset mix | `topHoldings.stockPosition`, `bondPosition`, `cashPosition`, `otherPosition` (`raw` fractions) | All ETFs tried. |
| TER | `fundProfile.feesExpensesInvestment.annualReportExpenseRatio.raw` (a fraction: 0.002 is 0.20%) | Most ETFs. **Missing for VWCE.DE**, so the user can type it. |
| Type | `quoteType.quoteType`: `ETF`, `EQUITY`, `MUTUALFUND`, ... | All. |
| Country and sector of a single stock | `assetProfile.country` ("Italy"), `assetProfile.sectorKey` ("utilities") | All stocks tried. |
| **Regions or countries of an ETF** | **Not available** in any quoteSummary module. | None. |

**Access.** The endpoint answers `Invalid Crumb` without a session. The session works this way:

1. `GET https://fc.yahoo.com` returns 404 but sets the `A3` cookie.
2. `GET https://query2.finance.yahoo.com/v1/test/getcrumb` with `Cookie: A3=...` returns the crumb as plain text.
3. quoteSummary calls send the same cookie and `&crumb=`.

The User-Agent `Mozilla/5.0` that the app sends today works for all three.

**Regions.** justETF has a country table, but its page shows only the top 4 countries plus "Other" (about 27% for VWCE). The full list loads through a Wicket AJAX call, which is fragile, and the lookup needs an ISIN, which holdings do not store. Decision: regions are **typed once per ETF** by the user, copied from the fund's factsheet. A single stock gets its region automatically from its country.

## Decisions

- **Per instrument, not per holding.** Fund data and the typed values are keyed by symbol. The same ETF in two accounts shares them.
- **Weights** are market value in the app currency, falling back to the cost when there is no price yet, as `Portfolio.of` does.
- **Regions.** Five buckets, following MSCI's split: North America, Europe (developed Europe and Israel), Japan, Asia-Pacific developed (Australia, Hong Kong, Singapore, New Zealand), Emerging markets (everything else). A stock maps its `assetProfile.country` through a fixed table. An ETF uses the split the user typed. Holdings without a split go to a "Not set" row.
- **Sectors** are a share of the stock part. A holding adds `weight × stockPosition × sector fraction` (sector fractions normalised to sum to 1). Stock value without sector data goes to a "No data" row. A single stock is 100% of its `sectorKey`.
- **Asset mix** is a share of the whole portfolio. A stock is 100% stocks. A holding without data goes to an "Unknown" row.
- **TER.** The user's value wins over Yahoo's. The average is weighted by value over funds only. Single stocks have no TER and are left out of the average. Yearly cost = Σ value × TER. Funds without a TER are listed so the user can add it.
- **Refresh.** Prices refresh as today and never fetch fund data. Fund data is fetched only when the user taps "Update fund data", for every held symbol. Only a fetch that brings data replaces Yahoo's part of a fund row; a failed or empty fetch (an error, "Quote not found", or an answer with no type, asset mix or sectors) keeps the previous data. The values the user typed are never touched.
- **Source.** Yahoo's JSON quoteSummary endpoint. It is unofficial and can change: Yahoo added the crumb in 2023. There is no HTML scraping anywhere.
- **Backup.** The values the user typed (TER, regions) go into a new optional "Fund details" sheet of the Excel export. Older files without that sheet import as before. Yahoo data is not exported; it is fetched again.
- **Money** stays `Long` cents. Fractions and percents are `Double`.

## Types (as built in step 2)

```kotlin
// data/Entities.kt — Room table "fund", DB version 4 -> 5 by AutoMigration. Maps are stored as "KEY=value;KEY=value".
@Entity(tableName = "fund")
data class Fund(
    @PrimaryKey val symbol: String,
    val type: String = "",                              // Yahoo quoteType; "" when Yahoo has no data
    val assets: Map<AssetClass, Double> = emptyMap(),   // Yahoo, fractions
    val sectors: Map<Sector, Double> = emptyMap(),      // Yahoo, fractions; a stock has its own sector at 1
    val country: String = "",                           // Yahoo, single stocks only
    val yahooTerPct: Double? = null,
    val terPct: Double? = null,                         // typed by the user, wins over yahooTerPct
    val regions: Map<Region, Double> = emptyMap(),      // typed by the user, percents
    val fetchedAt: Long = 0,
)
fun Holding.valueCents(quote: Quote?): Long            // market value in the app currency, or the cost

// io/Yahoo.kt
data class FundProfile(val type: String, val assets: Map<AssetClass, Double>, val sectors: Map<Sector, Double>,
                       val country: String, val terPct: Double?)
fun Yahoo.fundProfile(symbol: String): FundProfile?    // null when Yahoo has no such quote
fun Yahoo.parseFundProfile(json: String): FundProfile?

// domain/Allocation.kt — pure
enum class AssetClass(val label: String) { STOCKS, BONDS, CASH, OTHER }
enum class Sector(val label: String) { TECHNOLOGY, ..., UTILITIES; companion object { fun ofYahoo(key: String): Sector? } }
enum class Region(val label: String) { NORTH_AMERICA, EUROPE, JAPAN, PACIFIC, EMERGING
    companion object { fun ofCountry(country: String): Region?; fun isValidSplit(percents: Map<Region, Double>): Boolean } }

data class Exposure(val assets: Map<AssetClass, Double>, val sectors: Map<Sector, Double>,
                    val regions: Map<Region, Double>, val terPct: Double?, val isFund: Boolean)  // maps normalised to 1
fun Fund.exposure(): Exposure                           // applies the stock rules and "user TER wins"
data class Slice<K>(val key: K?, val cents: Long, val pct: Double)   // key == null: Unknown / No data / Not set
data class Breakdown(val assets: List<Slice<AssetClass>>, val sectors: List<Slice<Sector>>,
                     val regions: List<Slice<Region>>, val averageTerPct: Double?, val yearlyCostCents: Long,
                     val missingTer: List<String>, val missingRegion: List<String>)
object Allocation { fun of(positions: List<Pair<String, Long>>, exposures: Map<String, Exposure>): Breakdown }

// data/Dao.kt and data/Ledger.kt
fun LedgerDao.fundsFlow(): Flow<List<Fund>>
suspend fun Ledger.saveFundDetails(symbol: String, terPct: Double?, regions: Map<Region, Double>)
```

The slices of one breakdown add up to its total in cents exactly (largest remainder). Each list is sorted largest first with the null row last. `missingTer` and `missingRegion` hold symbols, largest first.

Details settled while building:

- **Unknown instruments.** A symbol with no fund row, or a row with no Yahoo data, counts as a fund with nothing known: Unknown asset mix, Not set region, and it is listed as missing a TER and a region split. Its whole value goes to the sectors' No data row, because its stock part is not known.
- **Asset mix.** Yahoo's `preferredPosition` is added to Other; `convertiblePosition` is ignored, as it overlaps the bonds. Each mix is normalised to sum to 1.
- **Not found.** When Yahoo answers "Quote not found", nothing is stored; a symbol with no row shows as having no data.
- **Session.** The cookie and crumb are kept in memory for the life of the process. On "Invalid Crumb" a new session is fetched once and the call retried. When Yahoo gives no session, or refuses the fresh one, the update stops and the symbols left keep their data.
- **Import of fund details.** They are keyed by symbol, so the "fresh account" rule does not apply. The file's TER fills in only a symbol with no TER typed on the phone, and its regions only a symbol with no regions typed. Rows whose split does not add up to 100 ± 0.5 are reported and skipped.
- **Erase all** also deletes the fund table, since it holds what the user typed.

## Screens

- **Investments page.** A `SingleChoiceSegmentedButtonRow` with **Holdings | Breakdown** at the top, saved with `rememberSaveable`. The totals header stays in both views.
- **Breakdown.** Cards for Asset mix, Regions, Sectors and Costs. Each row has a label, a bar, the percent and the amount. Rows are sorted largest first, with Unknown, Not set and No data last. Under Regions and Costs, the holdings that are missing data are listed. Tapping one opens its edit screen.
- **Edit holding.** A "Fund details" section. For a fund: a TER field showing Yahoo's value as its hint, and five region percent fields with their running total. Saving needs all fields blank or a total between 99.5 and 100.5. The copy says that the values apply to every account holding this symbol. For a stock: a read-only line such as "Italy · Europe · Utilities".

## Steps

- [x] 1. Data check against the live Yahoo endpoints (this document)
- [x] 2. Agent A, data and domain: cookie-aware HTTP, `Yahoo.fundProfile` and its parser, the `fund` table and migration, `Allocation`, refresh in `Ledger`, the Excel sheet, tests
- [x] 3. Agent B, UI: the toggle, the Breakdown view, the Fund details section, Robolectric screen tests
  - The Breakdown view is `ui/screens/BreakdownView.kt`; the Fund details section is `FundDetails` in `ui/screens/HoldingScreen.kt`, with its own "Save fund details" button so that saving a fund's details never rewrites the holding.
  - `InvestmentScreensTest` in `shared/src/jvmTest` renders both on the desktop JVM and writes PNGs to `shared/build/screenshots`. The Robolectric tests `InvestmentBreakdownTest` and `FundDetailsTest` in `AppUiTest.kt` were written without the Android SDK and have not run yet.
- [ ] 4. Audit: thermo-nuclear bug and security review plus code quality review of `main...investment-breakdown`
- [ ] 5. Fix the accepted findings
- [ ] 6. Agent C, check: every test suite, `assembleDebug`, iOS compile, the live Yahoo flow through the app's own Kotlin HTTP code, emulator screenshots if an emulator exists
- [ ] 7. Report to Luca. No push or PR until he asks.

## Rules for every agent

- Everything written is in English: code, comments, UI text, commits, docs.
- Never read, copy or commit the personal files at the repo root (`*.jpg`, `Resources/`, any Excel export). Tests use made-up amounts only.
- Stage files by name; never `git add -A` or `git add .`.
- Small commits in the repo's style: an imperative sentence that says what the user gets, for example "Show the portfolio's split by sector and region". End each with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- No push, no PR.
- iOS code cannot run on Windows. Mark new iOS code `// To verify on a Mac` and add it to `docs/ios-verify-kotlin.md`.

## Follow-ups (not in this branch)

- Look-through of the largest companies across funds (`topHoldings.holdings` gives each fund's top 10).
- Storing the ISIN to offer a link to the fund's justETF page for copying the regions.
