# Investment breakdown: plan and status

Branch: `investment-breakdown`. Status: **in progress**. Update the checkboxes as each step lands.

## Goal

A toggle at the top of the Investments page switches between **Holdings** (today's list) and **Breakdown**. Breakdown shows what the portfolio is made of, with no breakdown typed by hand: regions first, then sectors, then company size (large, mid, small), plus countries, developed against emerging markets, currencies, the largest companies, the asset mix, and what the funds cost (average TER and the yearly cost in money).

## Sources (checked on 2026-11-30)

| Source | Used for | Request |
|---|---|---|
| **extraETF** (primary for funds) | A fund's asset mix and asset class, stock countries, sectors, company sizes, currencies, ten largest positions, TER and portfolio date | `GET https://extraetf.com/api-v2/detail/?isin={ISIN}`, JSON, no key, no cookie |
| **Yahoo Finance** | A single stock's country, sector and market cap; a fund's asset mix, sectors and TER as the fallback when extraETF has nothing | `quoteSummary/{symbol}?modules=quoteType,topHoldings,fundProfile,assetProfile,summaryDetail&crumb=` with the cookie and crumb below |
| **onvista** | Only to find a fund's ISIN from its Yahoo symbol or name | `GET https://api.onvista.de/api/v1/instruments/query?searchValue={text}` |
| onvista breakdowns (backup, not used) | Countries by ISIN, if extraETF ever goes away | `GET https://api.onvista.de/api/v1/funds/{entityValue}/breakdowns` |

All requests send the User-Agent `Mozilla/5.0`. Only tickers, fund names and ISINs leave the phone.

**extraETF.** `{"count":1,"results":[{...}]}`; an unknown ISIN, or a US-listed ETF, gives `{"count":0,"results":[]}`. In `results[0]`: `fondname`, `isin`, `ter` (a percent), `asset_class` (2 stocks, 3 bonds, 4 commodities, 5 money market), and `portfolio_breakdown` with `asset_allocation_exposure_list`, `country_stocks_exposure_list` (ISO alpha-2 codes), `global_stock_exposure_list` (11 sectors; `real_estate` and `consumer_defense` are spelled differently from Yahoo), `marketcap_giant|large|medium|small|micro` (percents of the stock part), `currency_allocations` (ISO 4217), `items` (the ten largest positions; `breakdown_type` is `stock` for a company) and `index_date_last_update`, the portfolio's date. Lists do not always sum to 100, values can be null, and the stock country list holds percents of the whole fund, summing to its stock share. Market caps, sectors and currencies are percents of the whole fund too; the app stores countries as fractions of the stock part. A money market fund (XEON) and a gold ETC report their asset mix as 100% `other`; swap-based equity ETFs report their index's countries and sectors like any equity fund, and a swap as their one position.

**Yahoo.** The endpoint answers `Invalid Crumb` without a session:

1. `GET https://fc.yahoo.com` returns 404 but sets the `A3` cookie.
2. `GET https://query2.finance.yahoo.com/v1/test/getcrumb` with `Cookie: A3=...` returns the crumb as plain text.
3. quoteSummary calls send the same cookie and `&crumb=`.

Yahoo has the sectors and asset mix of UCITS ETFs and the TER of most (not VWCE.DE), but no countries and no size split for any ETF. A stock's `summaryDetail.marketCap` is in `summaryDetail.currency`; a London stock says `GBp` but its market cap is in pounds (Shell: 271 bn USD).

**onvista search.** `{"list":[{entityType, isin, symbol, name}]}`; the `list` key is absent or empty when nothing matches. The bare ticker finds VWCE; the holding's name (Yahoo's long name) finds SWDA, EIMI, CSPX, AGGH, XDWD and XEON. It finds nothing for "Amundi Core Stoxx Europe 600 UCITS ETF Acc" (onvista calls it "Amundi STOXX EUROPE 600 UCITS ETF Acc."), and a name search can return sibling funds on other indexes.

## Decisions

- **Per instrument, not per holding.** Fund data and what the user typed are keyed by symbol. The same ETF in two accounts shares them.
- **Each source replaces only its own data.** The `fund` row embeds `FundProfile` (Yahoo's part, columns `yahoo_*`) and `LookThrough` (extraETF's part, `etf_*`), each with its own `fetchedAt`, plus `TypedDetails` (the user's TER, ISIN and rejected ISIN, `user_*`) and `matchedIsin`. A failed or empty extraETF fetch keeps the stored extraETF data even when Yahoo succeeded, and the other way round; a new answer replaces only the parts it has. DB version stays 5 (unshipped).
- **ISIN.** Stored per symbol, from, in order: what the user typed (`TypedDetails.isin`), what was picked when the holding was added through an ISIN search (`Ledger.rememberIsin`, which fills in only an empty `TypedDetails.isin`), or a strict onvista match during an update (`Fund.matchedIsin`). `Fund.isin` is the user's, else the matched one; no update ever writes the user's. Saving another ISIN drops the stored extraETF data, which described the old fund. Validation is in one place, `Isin`: the format `^[A-Z]{2}[A-Z0-9]{9}[0-9]$` and the ISO 6166 check digit.
- **Strict onvista match.** A matched ISIN is worked out again on every update. It is stored only when onvista finds exactly one FUND with the holding's name, among the ticker's hits (the Yahoo symbol before the dot) and then the name's (an answer of 10 hits, onvista's page size, is never taken as unique), and extraETF's `fondname` for that ISIN is the same name. Otherwise it is cleared with its extraETF data and the fund asks for its ISIN. In doubt, no match: a wrong match would silently show another fund's regions.
- **Fund names** (`FundName.same`) are compared ignoring case, punctuation, word order, the share-class words (UCITS, ETF, Acc, Accumulating, Accumulation, Dis, Dist, Distributing, Distribution, 1C, 1D) and umbrella numbers (II to VII). The currencies USD, EUR, GBP, CHF and JPY are ignored too, except in a hedged name: "Hedged" always counts, and in a hedged name so does the currency.
- **Rejected ISIN.** The user can reject a matched ISIN by clearing it on the edit screen (`TypedDetails.rejectedIsin`, column `user_rejectedIsin`). That drops the match and its extraETF data, and no update matches it again.
- **Update fund data** is manual only: `Ledger.refreshFunds`, triggered by the user. `refreshQuotes` makes no fund request. For each held symbol: Yahoo; then extraETF by the user's ISIN, always; otherwise onvista and extraETF to match one. Stocks and the other Yahoo types (cryptocurrency, currency, future, index) are not looked up, and neither is a symbol Yahoo never answered for. A failed, unknown or empty answer never replaces stored data. No answer, a non-2xx status or a body that isn't JSON (a rate limit, an error page) makes that source unavailable for the rest of the update, except Yahoo's 404 "not found" and 401 "Invalid Crumb"; one unknown fund does not stop the others. A stock's market cap is converted into USD with `YahooClient.rate`, once per currency per update.
- **Stocks only, except the asset mix and costs.** Regions, countries, developed against emerging, sectors, sizes, currencies and the top companies are shares of the **stock part**: each holding adds `value × its stock share` (a single stock is 100% stocks; preferred shares count as Other, as in Yahoo's data). So bond funds, money market funds and commodity ETCs stay out of them, and each list sums exactly to the stock total in cents. A single stock is Yahoo's EQUITY with a country or a sector; an EQUITY with neither (Xetra-Gold, a bitcoin ETC) is an unknown instrument that asks for an ISIN, and extraETF data, once an ISIN brings it, overrides Yahoo's type. The other Yahoo types count 100% as Other. `Breakdown.stockCents` and `leftOutCents` let the screen say "Based on your stocks: X of Y". A holding whose asset mix is unknown counts in full as stocks, in the No data rows.
- **Asset mix** splits the whole portfolio. extraETF's mix wins over Yahoo's. extraETF's `other` share becomes **Commodities** in a commodity fund and **Cash and money market** in a money market fund (by `asset_class`); otherwise it stays Other. When the mix sums above 110% (currency-hedged funds count their forwards as cash), cash is what the other parts leave of 100%. Convertibles are left out, as they overlap the bonds.
- **Countries** are ISO alpha-2 codes, as fractions of a fund's stock part, from `country_stocks_exposure_list` only. A list summing to more than the stock share is read as percents of the stock part. The unclassified rest goes to the Other row. A single stock takes Yahoo's English country name, mapped to its code by `Countries`.
- **Regions** are derived from the countries at computation time by one table (`Region.of`), so the bucketing can change without fetching again:

  | Region | Countries |
  |---|---|
  | North America | US, CA (and PR, GU, VI, which are the US) |
  | Europe | AT BE CH DE DK ES FI FR GB IE IT LU NL NO PT SE, IS LI MC AD SM VA FO GL, the French overseas departments, and IL (MSCI groups Israel with developed Europe) |
  | Japan | JP |
  | Asia-Pacific developed | AU NZ HK SG, and MO (Macau's companies list in Hong Kong and sit in MSCI World) |
  | Emerging markets | Every other real country in the table, Korea included (MSCI: emerging). Greece, Poland, Czechia, Hungary and the euro members MSCI calls frontier or leaves out (the Baltics, Slovenia, Slovakia, Croatia, Cyprus, Malta) are here too. |
  | Other (null) | Offshore domiciles (KY BM JE GG IM VG PA BS MU LR MH CW GI and similar), codes not in the table, and the unclassified rest. Never Emerging. |

  Developed markets are the four developed regions. `Countries.name(code)` gives the English name, or the code when unknown.
- **Company size** (`CapSize`) is a share of the stock part. extraETF: giant + large is Large, medium is Mid, small + micro is Small. A single stock: its market cap in USD, Large from 10 bn, Mid from 2 bn, Small below. Stock value without size data goes to No data.
- **Sectors** are a share of the stock part; extraETF's win over Yahoo's. A single stock is 100% its `sectorKey`.
- **Prices** quoted in GBp/GBX, ZAc or ILA are divided by 100 and labelled GBP, ZAR and ILS; market caps are in whole units.
- **Currencies** are a share of the stock part. A fund's `currency_allocations` (of the whole fund) is normalised and applied to its stock part; a single stock is 100% its trading currency (from its quote). extraETF sends "Unbekannt" for swap ETFs and ETCs, which reads as No data.
- **Top companies** are a look-through of each fund's ten largest stock positions (value × weight), merged by ISIN across funds. A directly held stock merges in when its ISIN is known, otherwise it is its own row. Since only each fund's top ten are known, the list is a lower bound; the ten largest are shown, as percents of the stock part.
- **TER.** Valid when finite and between 0 and 20%. The user's TER wins over extraETF's, which wins over Yahoo's. The average is weighted by value over all funds (bond and money market funds cost too); single stocks are left out. Yearly cost = Σ value × TER.
- **As of.** `Breakdown.asOf` spans the portfolio dates of the funds whose stock data is shown.
- **Attention lists** (symbols, largest first): `missingTer`, funds without a TER; `missingIsin`, funds without an ISIN unless their data says they hold no stocks (a fund nothing is known about is listed); `missingCountries`, holdings with a stock part whose countries are unknown.
- **Weights** are market value in the app currency, falling back to the cost when there is no price yet, as `Portfolio.of` does. **Money** stays `Long` cents; fractions and percents are `Double`. Every slice list adds up to its total to the cent (largest remainder), sorted largest first with the null row last.
- **Backup.** The optional "Fund details" sheet has the header Symbol, ISIN, TER %, Rejected ISIN; it holds only the user's ISIN, never a matched one. Headers are read by name in any case and spacing, so older files (Symbol, TER %, some with region columns after) still import, and files without the sheet import as before. On import, the file's TER and ISIN each fill in only a symbol with none set on the phone; a row with an unreadable cell, a TER outside 0 to 20 or a wrong ISIN is reported and skipped. Fetched data is not exported; it is fetched again.
- **Erase all** also deletes the fund table, since it holds what the user typed.

## Types

Read the code for the signatures:

- `data/Entities.kt`: `Fund` (`yahoo: FundProfile`, `extraEtf: LookThrough`, `typed: TypedDetails`, `matchedIsin`, `isin`, `withTyped`), `TopHolding`. Maps are stored as "KEY=value;KEY=value", the top positions as a JSON array.
- `domain/Allocation.kt`: `AssetClass`, `Sector`, `CapSize`, `Slice`, `Company`, `Breakdown`, `Allocation.of(holdings, quotes, funds)`, the single entry point. `Allocation.regionDetail`, `sectorDetail` and `sizeDetail(holdings, quotes, funds, key)` give the `SliceDetail` of one slice (a null key is the Other or No data one): each held symbol's `Contribution` in cents, once across accounts, from its stock part only, split the way `of` splits it and scaled by largest remainder so they add up to the slice's cents exactly; and for a region its countries, as `Breakdown.countries` has them. `domain/Exposure.kt`: what one instrument is made of. `domain/Geography.kt`: `Region`, `Market`, `Countries`. `domain/Isin.kt`.
- `io/Http.kt`: the `Http` seam, `SourceUnavailable`. `io/Yahoo.kt`, `io/YahooClient.kt`, `io/ExtraEtf.kt` (`ExtraEtf.parse`, `ExtraEtfClient`), `io/Onvista.kt` (`Onvista.matchTicker`, `matchName`, `OnvistaClient.findIsin`).
- `data/Ledger.kt`: `Ledger(db, http)` builds the three clients from one `Http`, so tests pass one fake. `refreshFunds(): FundRefresh` (`updated`, `held`, `needIsin`, `unknownIsin`, `unavailable: Set<FundSource>`, `lastFetchedAt`), `saveFundDetails(symbol, TypedDetails)`, `rememberIsin(symbol, isin)`.

## Screens

- **Investments dashboard** (`ui/screens/InvestmentDashboard.kt`), one composable, `InvestmentDashboard(vm, onEdit)`, reached one way: the **Holdings | Breakdown** toggle on the Investments tab (saved with `rememberSaveable`), under the tab's header of value now, gain and invested. Stats is spending only. See App layout below. Built so the three charts fit in about one and a half phone screens. Top to bottom:
  - **Header**, one short line that stays on one line at a 1.3 font scale: "Stocks 74% · data 26 Nov", the newest fund data's date ("All stocks" when the rest is under 1%, "No stocks" when nothing holds stocks; the year only when it isn't this year's), then a **% | €** switch (48 dp a segment) and **Update fund data** as a cloud icon button (labelled for screen readers, a spinner while updating). Captions under it only when they apply: "None of your investments hold stocks, ...", "Fund data from 31 Oct to 26 Nov." when the funds' dates differ, "N investments with no data count as stocks.", "N investments have no fund data yet: tap the cloud icon." for held symbols with no fund row or nothing ever fetched, and "Last update: ..." with the last update's result.
  - **Needs attention**, when not empty, since the charts are wrong until it is dealt with: funds without an ISIN or a TER, and holdings whose countries are unknown, each with its ticker and opening its edit screen; symbols nothing was fetched for are left out.
  - **Regions**, **Sectors** and **Company size** (`ui/screens/ChartCard.kt`): a donut on the left (34% of the card) with the largest part's percent and full name in its hole, at a fixed text size since the hole does not grow with the font, and the legend on the right, one line per part (dot, short name, value) in `bodySmall`, cut with an ellipsis only as a last resort. The short names are `DonutPart.shortLabel` in `ui/BreakdownChart.kt`, the same as the widgets': "N. America", "Asia-Pac. dev.", "Emerging", "Other", "Financials", "Comm. services", "Cons. cyclical", "Cons. defensive", "Materials", "Others"; every other name is already short. When the card is under 260 dp at the font scale, the legend goes under the donut, so on a 411 dp phone it stays beside it up to a 1.3 font scale.
  - **Tap for detail.** Each legend line is a touch target of its own, at least 48 dp high, with a ripple and the "Show details" action label; the arcs are not tappable. It opens a modal bottom sheet (`ui/screens/SliceSheet.kt`) titled with the part's full name and "X of your stocks", following the **% | €** switch like every value on it: for a region its **Countries**, largest first, then for every part **Held through**, the holdings that bring it, largest first, each with what it brings (`BreakdownChart.detail`, which calls the `Allocation` detail functions). On the Other or no data and No data sheets the holdings are tappable ("Tap one to open it.") and open the holding's edit screen once the sheet has closed. The "N more sectors" line opens no sheet; it lists the sectors one by one, as Show all does. Sectors colour the seven largest (`BreakdownChart.parts(b, sectors = 7)`); the rest, when at least two are left, is one grey arc listed as "N more sectors" until **Show all 11** lists them one by one (**Show fewer** folds them again). The widgets keep five.
  - **More details**, folded by default (open when nothing holds stocks), remembered with `rememberSaveable`: **Top countries** (five, then "N more countries", or the sixth itself when only one is left, with developed against emerging above), **Largest companies** (a lower bound, as its caption says), **Currencies** (five), **Asset mix** (everything) and **Costs** ("Your funds cost X% a year on average, about Y.", and how many funds have no TER).
  - Until anything is fetched it only says to tap Update fund data, with a labelled button, since an icon alone would not say what it does.
  - **Values.** The **% | €** switch (`rememberSaveable`, percent by default) makes every row show either its share or its amount (`Money.format(cents, compact = true)`), never both. The donut holes and the developed/emerging line stay in percent.
  - **Rules.** A row under 0,1% is left out, the Other or No data rows included, unless it is the only row. Unclassified countries read "Other or no data". Slice colours come from `chartColors()` in `ui/components/Components.kt`, the same eight in every theme with light and dark steps; Other and No data take a grey halfway between `outline` and `onSurfaceVariant`, readable on dark cards, and the merged sectors `onSurfaceVariant`. A donut gives every part at least a thin arc. Every percent goes through `percent()` or `share()` in `ui/Format.kt`, with a decimal comma like the amounts.
- **Edit holding.** The main Save stores the holding only when its fields changed, and the fund's ISIN and TER only when they changed; an invalid ISIN or TER blocks it with the reason above the button. Shares or price left as they were filled keep the stored quantity and cost, so moving a holding to another account never rewrites its cost; Total paid shows what Save will store. Every field survives rotation and Android closing the app (`rememberSaveable`) and is filled from the stored holding once. For a fund: the ISIN field names the fund extraETF matched, and says when the ISIN was found automatically; cleared, it says before Save that the automatic match will be dropped (saved as `rejectedIsin`), or, over the user's own ISIN, that the match comes back. The TER field says which TER applies when left empty. For a stock (`StockDetails`): a read-only line such as "Italy · Europe · Utilities · Large cap"; for a cryptocurrency or the like, a line saying it counts as Other. Neither shows or checks the fund fields. A holding added through an ISIN search remembers that ISIN only when the picked listing came from the ISIN query itself (`SymbolHit.isin`), and shows "ISIN ..." under it.
- **Update fund data** ends with one long snackbar of short sentences (`fundRefreshMessage` in `ui/AppViewModel.kt`), also kept as "Last update" in the dashboard's header. "Kept X's data from <date>" appears only for a source with data from an earlier update; when a source didn't answer it says "Try again later." instead of counting funds that need an ISIN; it points at Needs attention only when they are listed there, otherwise it names them. On the edit screen the snackbar sits above Save.

## Home-screen widgets

Android only. iOS has no breakdown widgets.

- **Three entries** in the widget picker, **Tasca regions**, **Tasca sectors** and **Tasca company size**, share `BreakdownWidget` (`app/src/main/java/app/tasca/BreakdownWidget.kt`, layouts `widget_breakdown.xml` and `widget_breakdown_row.xml`). Default size 2x2 cells: the donut alone, with the largest part's percent and short name in its hole. Tapping it opens Stats on Investments with that donut large and every part named. Made at least 250 dp wide, it adds the legend, with as many rows as the height fits, largest first.
- **What they show.** The dashboard's donut for that chart, the largest part's percent in the centre and a legend of label and percent. No amounts, since the home screen is visible to anyone nearby.
- **Same as the dashboard by construction.** `BreakdownChart.parts` (`ui/BreakdownChart.kt`) turns a `Breakdown` into the ordered parts, percents and colour slots, and the dashboard's donuts use it too. `BreakdownChart.widget` adds the empty states: "No investments yet", "Open Tasca and tap Update fund data", "None of your investments hold stocks".
- **Colours.** `chartColors()` and the dashboard's grey for Other and No data, in the app's theme for light and dark mode (`WidgetColors.chart`, `noData`). Each part is a white arc bitmap on its own layer, tinted the way the other widgets tint their shapes, so the donut switches with the phone's dark mode.
- **Tap** opens the Investments tab on Breakdown (`INVESTMENTS_ROUTE`).
- **Refresh.** They never fetch; they redraw from the database. `ledgerChanges` now also watches the fund table, so they redraw after Update fund data, a price refresh or any edit, as the other widgets do; also on a theme or wallpaper change, on an app update, and every 30 minutes.

## App layout

The bottom bar is **Home, Accounts, Stats, Investments**.

- **Investments** (`StocksScreen`) is a tab of its own, with everything about investments: value now, gain and invested on top, then Holdings | Breakdown. It was a page under Accounts.
- **Stats** shows spending only. The dashboard was once also there, under a Spending | Investments switch; one place is enough.
- **Plan** (regular payments and budgets) is no longer a tab: the icon beside Settings on Home opens it.
- **Accounts** shows each account's cash and, after a `|`, what its investments are worth now. On top is the net worth (cash plus investments at today's value) over the Cash and Investments totals; the Investments figure opens the tab. An account's stored balance still includes what was invested from it, at cost; only the display splits it. With no holdings the page is as before, a Total over the accounts.
- The tags `before-investments-tab` and `after-investments-tab` mark the two layouts for comparison.

## Feature flag

The whole feature sits behind one code-only switch: `Features.investmentBreakdown` in `shared/src/commonMain/kotlin/app/tasca/Features.kt`, `true` by default. There is no setting on the phone. To turn the feature off, set that line to `false` and build and install the app again; installing the update redraws placed widgets.

Off, it gates:

- **Investments tab** (`StocksScreen`): no Holdings | Breakdown switch; the holdings list only.
- **Edit holding** (`EditHoldingScreen`): no Fund details (ISIN, TER), no "About this stock" or "About this investment" line, Save stores no fund details, and adding through an ISIN search neither shows nor remembers the ISIN.
- **Update fund data** (`AppViewModel.refreshFunds`): returns at once, so no request goes to extraETF, onvista or Yahoo's quoteSummary. Prices and symbol search work as before.
- **Widget link** (`INVESTMENTS_ROUTE` in `TascaUi`): just opens the app.
- **Widgets** (`BreakdownWidget`): a placed widget shows "Not available" instead of its donut. The widgets stay in the manifest and the picker.

It leaves alone: the `fund` table and DB version 5, the "Fund details" sheet on Excel export and import, Erase all, and the stored fund data, so turning the flag back on shows the data that was there.

## Steps

- [x] 1. Data check against the live Yahoo endpoints (this document)
- [x] 2. Agent A, data and domain: cookie-aware HTTP, `Yahoo.fundProfile` and its parser, the `fund` table and migration, `Allocation`, refresh in `Ledger`, the Excel sheet, tests
- [x] 3. Agent B, UI: the toggle, the Breakdown view, the Fund details section, Robolectric screen tests
  - Replaced in step 7: `BreakdownView.kt` by `InvestmentDashboard.kt`, and the "Save fund details" button by the screen's own Save.
- [ ] 4. Audit: thermo-nuclear bug and security review plus code quality review of `main...investment-breakdown`
- [ ] 5. Fix the accepted findings
  - Data, domain and io done: the fund row split into Yahoo's and the user's parts, the injected HTTP seam, `Allocation.of(holdings, quotes, funds)`, the literal Fund details header, fund data fetched only on the user's request. Typed regions are gone.
- [x] 6. Look-through data and domain: extraETF by ISIN, the strict onvista ISIN match, stock-only regions, countries, markets, sectors, sizes, currencies and top companies, the ISIN in the Fund details sheet, tests. Checked live through the app's JVM HTTP code on 2026-11-30 (VWCE.DE, SWDA.MI, AGGH.MI, XEON.DE, ENEL.MI, SHEL.L).
- [x] 7. UI for step 6: the new cards, the "based on your stocks" line, the ISIN field and the lists needing attention, the "Update fund data" button and its result message, the empty hint, and `rememberIsin` when a holding is added through an ISIN search.
  - Desktop tests in `InvestmentScreensTest` cover the numbers on the dashboard and the edit screen's Save; Robolectric tests in `AppUiTest` cover only the wiring. PNGs are written only with `./gradlew :shared:jvmTest -Pscreenshots=<folder>`.
- [ ] 8. Check: every test suite, `assembleDebug`, iOS compile, the live flow through the app's own Kotlin HTTP code, emulator screenshots if an emulator exists
- [ ] 9. Report to Luca. No push or PR until he asks.

## Rules for every agent

- Everything written is in English: code, comments, UI text, commits, docs.
- Never read, copy or commit the personal files at the repo root (`*.jpg`, `Resources/`, any Excel export). Tests use made-up amounts only.
- Stage files by name; never `git add -A` or `git add .`.
- Small commits in the repo's style: an imperative sentence that says what the user gets, for example "Show the portfolio's split by sector and region".
- No push, no PR.
- iOS code cannot run on Windows. Mark new iOS code `// To verify on a Mac` and add it to `docs/ios-verify-kotlin.md`.

## Risks

- extraETF, onvista and Yahoo are unofficial JSON endpoints and can change or block clients. Each failure keeps the stored data; the onvista breakdowns endpoint is the backup for countries.
- extraETF lists no US-listed ETFs; their countries stay unknown and they show in `missingCountries`.
- Top companies are a lower bound, from each fund's ten largest positions only.
