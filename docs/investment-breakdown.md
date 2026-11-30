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

**Regions.** justETF has a country table, but its page shows only the top 4 countries plus "Other" (about 27% for VWCE). The full list loads through a Wicket AJAX call, which is fragile, and the lookup needs an ISIN, which holdings do not store. Decision (revised): the user does not type regions. An ETF's regions will come from onvista's JSON API, keyed by ISIN, in a later step. A single stock gets its region automatically from its country.

## Decisions

- **Per instrument, not per holding.** Fund data and the typed values are keyed by symbol. The same ETF in two accounts shares them.
- **Weights** are market value in the app currency, falling back to the cost when there is no price yet, as `Portfolio.of` does.
- **Regions.** Five buckets, following MSCI's split: North America, Europe (developed Europe and Israel), Japan, Asia-Pacific developed (Australia, Hong Kong, Singapore, New Zealand), Emerging markets (everything else). A stock maps its `assetProfile.country` through a fixed table. An ETF has no regions until the onvista step lands, so it goes to the "Not set" row.
- **Sectors** are a share of the stock part. A holding adds `weight × stockPosition × sector fraction` (sector fractions normalised to sum to 1). Stock value without sector data goes to a "No data" row. A single stock is 100% of its `sectorKey`.
- **Asset mix** is a share of the whole portfolio. A stock is 100% stocks. A holding without data goes to an "Unknown" row.
- **TER.** The user's value wins over Yahoo's. The average is weighted by value over funds only. Single stocks have no TER and are left out of the average. Yearly cost = Σ value × TER. Funds without a TER are listed so the user can add it.
- **Refresh.** Prices refresh as today and never fetch fund data. Fund data is fetched only when the user taps "Update fund data", for every held symbol. Only a fetch that brings data replaces Yahoo's part of a fund row; a failed or empty fetch (an error, "Quote not found", or an answer with no type, asset mix or sectors) keeps the previous data. The values the user typed are never touched.
- **Source.** Yahoo's JSON quoteSummary endpoint. It is unofficial and can change: Yahoo added the crumb in 2023. There is no HTML scraping anywhere.
- **Backup.** The TER the user typed goes into a new optional "Fund details" sheet (Symbol, TER %) of the Excel export. Files written while regions were typed have region columns after those two; they are ignored. Older files without that sheet import as before. Yahoo data is not exported; it is fetched again.
- **Money** stays `Long` cents. Fractions and percents are `Double`.

## Types

Read the code for the signatures:

- `data/Entities.kt`: `Fund` (Room table `fund`, DB 4 -> 5 by AutoMigration) embeds `FundProfile` (what Yahoo says, with `isStock` and `isEmpty`) and `TypedDetails` (the TER the user typed, with `isValid` and `orElse`). Maps are stored as "KEY=value;KEY=value". `Holding.valueCents(quote)` is the market value or the cost.
- `io/Yahoo.kt`: the parsers. `io/YahooClient.kt`: the requests and the session; `SessionRefused` when Yahoo gives no session.
- `domain/Allocation.kt`: `AssetClass`, `Sector`, `Region`, `Slice`, `Breakdown` and `Allocation.of(holdings, quotes, funds)`.
- `data/Ledger.kt`: `refreshFunds` (on the user's request only), `saveFundDetails(symbol, TypedDetails)`; `Ledger` takes the `YahooClient`.

The slices of one breakdown add up to its total in cents exactly (largest remainder). Each list is sorted largest first with the null row last. `missingTer` holds symbols, largest first.

Details settled while building:

- **Unknown instruments.** A symbol with no fund row, or a row with no Yahoo data, counts as a fund with nothing known: Unknown asset mix, Not set region, and it is listed as missing a TER. Its whole value goes to the sectors' No data row, because its stock part is not known.
- **Asset mix.** Yahoo's `preferredPosition` is added to Other; `convertiblePosition` is ignored, as it overlaps the bonds. Each mix is normalised to sum to 1.
- **Not found.** When Yahoo answers "Quote not found", nothing is stored; a symbol with no row shows as having no data.
- **Session.** The cookie and crumb are kept in memory for the life of the process. On "Invalid Crumb" a new session is fetched once and the call retried. When Yahoo gives no session, or refuses the fresh one, the update stops and the symbols left keep their data.
- **Import of fund details.** They are keyed by symbol, so the "fresh account" rule does not apply. The file's TER fills in only a symbol with no TER typed on the phone. Rows with a negative TER are reported and skipped.
- **Erase all** also deletes the fund table, since it holds what the user typed.

## Screens

- **Investments page.** A `SingleChoiceSegmentedButtonRow` with **Holdings | Breakdown** at the top, saved with `rememberSaveable`. The totals header stays in both views.
- **Breakdown.** Cards for Asset mix, Regions, Sectors and Costs. Each row has a label, a bar, the percent and the amount. Rows are sorted largest first, with Unknown, Not set and No data last. Under Costs, the funds missing a TER are listed. Tapping one opens its edit screen.
- **Edit holding.** A "Fund details" section. For a fund: a TER field showing Yahoo's value as its hint. Saving needs it blank or not negative. The copy says that the values apply to every account holding this symbol. For a stock: a read-only line such as "Italy · Europe · Utilities".

## Steps

- [x] 1. Data check against the live Yahoo endpoints (this document)
- [x] 2. Agent A, data and domain: cookie-aware HTTP, `Yahoo.fundProfile` and its parser, the `fund` table and migration, `Allocation`, refresh in `Ledger`, the Excel sheet, tests
- [x] 3. Agent B, UI: the toggle, the Breakdown view, the Fund details section, Robolectric screen tests
  - The Breakdown view is `ui/screens/BreakdownView.kt`; the Fund details section is `FundDetails` in `ui/screens/HoldingScreen.kt`, with its own "Save fund details" button so that saving a fund's details never rewrites the holding.
  - `InvestmentScreensTest` in `shared/src/jvmTest` renders both on the desktop JVM and writes PNGs to `shared/build/screenshots`. The Robolectric tests `InvestmentBreakdownTest` and `FundDetailsTest` in `AppUiTest.kt` were written without the Android SDK and have not run yet.
- [ ] 4. Audit: thermo-nuclear bug and security review plus code quality review of `main...investment-breakdown`
- [ ] 5. Fix the accepted findings
  - Data, domain and io done: the fund row split into Yahoo's and the user's parts, `YahooClient` injected into `Ledger`, `Allocation.of(holdings, quotes, funds)`, the literal Fund details header, the tests split into `InvestmentsTest` (parsers), `YahooClientTest` and `FundRefreshTest`. Fund data is now fetched only on the user's request (`AppViewModel.refreshFunds`, `updatingFunds`). Typed regions are gone: `TypedDetails` holds only the TER, and ETFs show as Not set until the onvista step.
  - Left for the UI fix: the "Update fund data" button on the Breakdown view, the Breakdown's empty hint (it still says fund data comes with the prices), and the rest of the Fund details section now that it has only the TER.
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
- Regions of an ETF from onvista's JSON API by ISIN (needs the ISIN stored per holding).
