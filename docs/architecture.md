# Architecture

This page describes how Tasca is put together: the modules, how data gets from the database to the screen, the widgets, the links that open a screen, the database versions, the feature flags, and how amounts, dates and numbers are formatted. It describes the code on `main`; when they disagree, the code is right and this page needs fixing.

## Modules

Tasca is one Gradle build with two modules, `:shared` and `:app`, plus an Xcode project in `iosApp/`.

| Module or folder | What it holds |
| --- | --- |
| `shared/src/commonMain` | Everything both phones run. `data`: the Room database, its DAO and `Ledger`. `domain`: logic that needs no platform, such as money, periods, recurrences, the keypad calculator, receipts, typed and spoken entries, and the investment breakdown. `io`: Excel import and export, and the Yahoo, extraETF and onvista clients. `ui`: `AppViewModel`, navigation, the screens, the theme and the widget data. `Features.kt`: the feature flags. |
| `shared/src/jvmAndAndroidMain` | Code that Android and the desktop JVM share: the Java number and date formatters, the HTTP call, and the XML and zip code that the Excel files need. |
| `shared/src/androidMain` | Android's database driver, the `Ledger.get(context)` singleton, the settings file, the wallpaper colours and the widget colours. |
| `shared/src/iosMain` | iOS's database driver and formatters, the HTTP, XML and zip code (`io/Platform.ios.kt`), and `app.tasca.ios`: the entry point Swift calls (`IosApp`), the receipt scanner, voice entry, the reminder and `widget.json`. |
| `shared/src/jvmMain` | The desktop JVM's `actual`s. The `jvm` target exists only so tests run without a phone. |
| `app/` | The Android app: `MainActivity` and the `TascaApp` application class, the home-screen widgets, quick add, the typing window, and the daily job and reminder (`Daily.kt`). |
| `iosApp/` | The Swift side: the app shell (`iosApp/iosApp`), the widget extension (`iosApp/TascaWidgets`), the files both targets build (`iosApp/Common`), and `project.yml`, from which XcodeGen generates the Xcode project. |
| `shared/schemas/` | Room's exported schema, one JSON file per database version. |

`:shared` builds as an Android library for `:app`, as a static `Shared.framework` for `iosArm64` and `iosSimulatorArm64`, and for the desktop JVM for the tests.

## From the database to the screen

Arrows show which way data moves.

```mermaid
flowchart TD
    subgraph shared["shared"]
        DB[("AppDb (Room), tasca.db")] --> DAO["LedgerDao: Flow queries"]
        DAO --> Ledger["Ledger: multi-row changes, market data"]
        Market["Yahoo, extraETF, onvista"] -->|"Http"| Ledger
        DAO -->|"Flows"| VM["AppViewModel: StateFlows"]
        Ledger --> VM
        Settings["Settings: DataStore"] --> VM
        VM --> UI["TascaUi: NavHost and screens"]
        DAO --> Snapshot["widgetSnapshot()"]
        DAO -->|"ledgerChanges()"| Watch["TascaApp and IosApp watch for changes"]
    end
    Watch -->|"redraw"| AW["Android widgets"]
    DAO --> AW
    Watch -->|"write"| Snapshot
    Snapshot -->|"widget.json in the App Group"| IW["iOS widgets"]
    Open["Android intent extras, tasca:// links"] -->|"openRoute"| UI
```

- **`AppDb`** (`data/Ledger.kt`) is the Room database, with ten tables: `account`, `category`, `txn`, `recurring`, `budget`, `holding`, `quote`, `fund`, `net_worth_point` and `goal`. Amounts are `Long` cents.
- **`LedgerDao`** (`data/Dao.kt`) holds the queries. Reads return `Flow`s, so a screen updates whenever its tables change. `ledgerChanges()` emits on every change to accounts, transactions, regular payments, holdings, prices, fund data or net worth points; the widgets listen to it.
- **`Ledger`** owns the database. It exposes the DAO as `ledger.dao`, which the view model, the widgets and the typing window use for simple reads and single-row writes, and it adds the operations that need more: a change that touches several rows runs in one write transaction, and it records due regular payments, imports and exports Excel files, and fetches market data. Every market request goes through its `Http` function, so tests hand it a fake. `Ledger.open(builder)` opens the database the same way everywhere. Android uses the phone's own SQLite, which wrote the existing databases, and iOS and the tests use the bundled SQLite.
- **`Settings`** (`ui/Settings.kt`) is a DataStore file with the theme, the colour theme, the currency, the tax rate on gains, the reminder and its time, the default accounts, whether amounts are hidden, whether the app vibrates, whether the month recap opens by itself, the rent category it leaves out, the month whose recap was seen and the month whose confetti played, what each balance widget shows, the price fetches tried for the day's net worth point, the lines and the range of the net worth chart in Stats, the Stats page last shown, and whether the four pillars are on. On Android its keys are those of the SharedPreferences file that earlier versions wrote.
- **`AppViewModel`** turns the DAO's flows into `StateFlow`s for the screens. It also holds what the screens share, such as Home's period and filters, and starts the work that does not belong to one screen: refreshing prices and fund data, Excel import and export, and recording due regular payments when it starts.
- **`TascaUi`** (`ui/TascaUi.kt`) is the Compose UI: a `NavHost` with four tabs (Home, Accounts, Stats, Investments) and the routes `plan`, `txn`, `holding`, `category`, `recurring`, `settings`, `categories`, `recap` and `goals`. Each screen is in `ui/screens`. `goals` opens from the Pillars page's Planned expenses card, and `goals?add=true` on a new goal, from the card's Add a goal. `recap` is last month's full-screen recap: `TascaUi` opens it over Home on or after the 1st, once Home shows, while Settings' switch is on and the month isn't seen, but never beneath a link, a widget's screen or a quick add: those hold it (`AppViewModel.holdRecap`) until the app next comes back from the background on its own (`releaseRecap`, from `MainActivity` and `IosApp`). Settings › Month recap opens it whatever the date. Its pages come from `monthReview` (`domain/MonthReview.kt`), each only when it has data.
- **`Platform`** (`ui/Platform.kt`) is what the shared screens need from the phone: the receipt scanner, which says why a scan failed (`ScanFailure`), the file pickers for import and export, the notification permission with a way to open Tasca's notification settings, and the version Settings shows at its foot. `AndroidPlatform` (in `app/`) and `IosPlatform` (in `iosMain`) implement it.

### Start-up on each phone

- **Android.** `TascaApp.onCreate` loads the stored currency, books the daily job, and starts listening to `ledgerChanges()`: half a second after the last change, it redraws the balance, recent activity, breakdown and net worth widgets. A change of theme, colour theme, Hide amounts, a default account, the net worth chart's range or the currency redraws every widget (`repaintWidgetsOnChanges`). `MainActivity` creates `AppViewModel` with `Ledger.get(application)` and `Settings.get(application)`, and shows `TascaUi` with `AndroidPlatform`. Each time it comes to the front, it asks `TascaApp` to take the day's net worth point.
- **iPhone.** The Swift app calls `IosApp`, which opens the ledger at `Documents/tasca.db`, creates `AppViewModel` and shows `TascaUi` with `IosPlatform`. Half a second after the last change, it writes `widget.json`, and again when Hide amounts, a default account, the colour theme, the net worth chart's range or the currency changes. Each time the app comes to the foreground, it records due regular payments, writes `widget.json`, books the reminder again and takes the day's net worth point.

### The daily net worth point

Each day Tasca stores one point of what the top of Accounts shows (`net_worth_point`): the cash not invested, what the holdings cost and what they gained or lost. `NetWorth.of` works these out for the headline, the Net worth widget and the point alike. A point is written once, by `Ledger.storePoint`, and never changed, so a back-dated entry leaves past points as they were. Nothing is stored while Tasca holds nothing: no transaction, no holding and no opening balance.

An Excel import is the one way to change a past point: a day in the file's "Net worth by day" sheet replaces the point stored for it (`upsertPoints`), so a corrected history can be loaded. A day not in the file stays, and nothing is ever deleted. A backup exported by the app carries the points the phone recorded, so importing it again changes nothing. The import message says how many days it added, replaced and found unchanged.

`DailyPoint.take` (`ui/DailyPoint.kt`) takes it three seconds after the app opens or comes back, off the main thread, and from the Android daily job:
- When the day already has its point, it only checks that.
- Otherwise, when there are holdings, it first fetches their prices with `refreshQuotes`, the same batch of requests as Refresh. A holding with no fresh price keeps its last one, or counts at cost.
- The point is stored unless no request got any response (`NoResponse`, as with no network). Then a later take tries again: at most three tries a day, an hour apart, counted in Settings so that a restart doesn't reset them. The third try stores the point whatever happens.
- Android's daily job takes the point of the day it was booked for, even when Doze runs it after midnight. It waits for a take that is running, ignores the hour between tries, and stores the point with the prices already stored when its fetch fails or no try is left.
- On iPhone, a day the app is not opened has no point.
- Fund data is never fetched here.

### Goals

A goal (`goal`) is a planned expense: a name, an amount and the month it is needed by (`due`, stored as text such as `2027-09`). The pillars read the goals with the rest (`LedgerDao.pillars`): those not done and due within 10 years, past ones included, are Planned expenses' target while it is the goals (`Pillars.planned`), and what the pillar holds covers them in their order, the first in full before the next (`PillarsResult.goals`). A goal due later counts as long-term. The Planned expenses card lists them with how much of each it holds, and the Goals screen shows it under each goal with a bar. Goals are kept in order of importance (`position`), and `goalsFlow()` lists them in that order, done ones included. On the Goals screen (`GoalsScreen`), a goal moves by dragging its handle, or with Move up and Move down from TalkBack or VoiceOver. The order is saved once, when the goal is let go, by `Ledger.moveGoals`, which rewrites the positions in one transaction. A done goal keeps its position among the others, so marking it not done puts it back where it was. A new goal goes last. Backups find goals by name, so `Ledger.saveGoal` refuses a name another goal has in any case. Deleting a goal offers Undo, which puts it back in its place through `saveGoal`, so not while another goal has taken its name.

The backup's "Goals" sheet has a goal's name, amount, month, order and whether it is done. Its month is written as text such as `2027-09`, and a date in that month reads too, since a spreadsheet turns a retyped `2027-09` into a date; a number counts as a date only from 2000 on, so a year typed alone is reported as unreadable. Its amount reads as `parseAmount` reads text, and Done reads `yes` or `TRUE` in any case. An import finds goals by name, in any case. A goal the phone has takes the file's amount, month and done but keeps its place, so an old backup doesn't undo reordering done since. The file's other goals go after, in its order. Importing the same backup again changes nothing. The import message says how many goals it added and replaced.

### The daily job

On Android, `DailyWorker` (`app/.../Daily.kt`) runs at 23:00 and records the regular payments due that day, then takes the day's net worth point if the app hasn't. Each run is booked with its day, so a run that Doze holds past midnight still works for that day, and then records what falls due on the new one. Each run books the next one for the following 23:00. The reminder is an alarm of its own (`ReminderReceiver`), set for the time picked in Settings › Daily reminder (23:00 unless changed) on the phone's clock, and only while the reminder is on: when it rings, it books the next one, then shows the reminder. It comes in Doze too; while the phone doesn't allow Tasca exact alarms, which from Android 14 it doesn't unless the user says so, Android may hold it for up to about an hour, and Settings says so under the reminder with a button to allow them. Changing the time books the reminder again, turning the reminder off removes its alarm, and neither touches the 23:00 job. Each launch, a restart of the phone, which clears alarms, a new time zone and exact alarms being allowed book it again, which also brings back an alarm the phone dropped, as a force stop does. Through all of these, today's reminder that is due and hasn't come yet is left to come, or, after a restart, booked again so it comes at once rather than the next day; only its ring books the next day's. The time booked is kept in the app's own preferences. On iPhone, the reminder is booked as local notifications for the same time, one for each of the next 60 days (`ios/Reminder.kt`), and regular payments are recorded when the app starts or comes to the foreground.

While the four pillars and Settings › Pillars in the daily reminder are on, the reminder's text starts with up to two lines about the pillars, one for those out of their range and one for idle cash worth pointing out (`pillarAlert` in `ui/PillarsText.kt`), then its usual line (`reminderBody` in `ui/ReminderAlert.kt`). Android's `ReminderReceiver` works the line out when the alarm rings. On iPhone a notification's text is fixed when it is booked, so only the next reminder carries the line and the others have the usual one. `IosApp` books them all again whenever the line or the time changes (`reminderBookings`), and as the app comes back: the pillars are worked out only while the line is on, and again on a new day. Each day's request keeps its identifier, `reminder-0` for the next to come, so booking again replaces the ones pending and leaves one reminder a day. Left unopened for 60 days, Tasca has no reminders booked until it is opened again. Pillars that can't be worked out leave the usual line on both phones.

### Market data

`Ledger` owns three clients in `io/`, and each one makes its requests through `Http`:
- `YahooClient` gives prices and exchange rates into the app currency, a fund's asset mix, sectors and TER, a stock's country, sector and size, and the search for a new holding.
- `ExtraEtfClient` gives a fund's countries, sectors, company sizes, currencies and largest positions, by ISIN.
- `OnvistaClient` finds the ISIN of a fund that has none.

`refreshQuotes` runs the first time Investments opens after the app starts, when the user taps Refresh, after a holding is saved, and before the day's net worth point is stored. `refreshFunds` runs only when the user taps Update fund data. Each source replaces only its own part of a `fund` row, and only with data: a failed or empty answer keeps what is stored. The one exception is a fund whose ISIN Tasca matched itself: when onvista answers but no longer matches it, the fund loses that ISIN and extraETF's data, and asks the user for an ISIN.

### The four pillars

While Settings › Four pillars is on, Stats has a Pillars page. `LedgerDao.pillars(day, prefs)` (`data/PillarsData.kt`) combines every account's balance, the holdings with their prices and fund data, the goals, and the expenses of the 12 complete months before, without the categories a trade books into. `Pillars.of` (`domain/Pillars.kt`) is pure:
- the monthly spending is the middle of the months the month recap takes its usual month from, without the rent category the recap uses, plus that rent averaged over the 12 months, from the first month with an expense;
- each account's cash and each holding is a source. The everyday account is Settings' default account for expenses, else the first account in the list with money. The others follow the list's order, and an account that holds investments comes last; below zero, its own investments cover it. Each holding is sorted by its fund data, with how sure that is;
- a cascade fills Liquidity, the emergency fund and planned expenses in that order, and one source can be in several. A money market fund never counts in Liquidity, which takes account cash only: the emergency fund takes money market funds first, planned expenses take them after the account cash, and what they hold beyond both, or while the cascade waits, stays in the emergency fund and makes it over;
- the cash left is idle, never long-term, and every other holding is long-term;
- a holding that may be a money market fund, by its name or Yahoo's data alone, is pending and counts as long-term. While only the emergency fund is short, and the pending funds that fund data could still settle are enough to fill what it is short of (`investedWhileShortWaits`), the evening reminder doesn't call it under. One whose name says money market while extraETF says otherwise isn't pending, as extraETF is sure: the page doesn't ask about it, and its reason says so;
- what the user chose by hand wins. An account's or a holding's `pillar` is null to sort itself, `Pillars.LEAVE_OUT` (0) to count nowhere, not even in the total, or a pillar's number: 1 to 3 for an account, whose cash is never long-term, 1 to 4 for a holding. Leaving out an account leaves out what it holds too. A source put in a pillar goes there whole after the debts are paid, counts towards its target, and can make it over; the cascade fills only what is left. An account at or below zero keeps its pillar for when it holds money, and one with no cash at all is listed in `PillarsResult.waiting`, so Targets and choices can show and undo it. A pillar put by hand is no longer pending as may be cash. Whether a fund is cash is kept once per fund, in `TypedDetails.cashLike`: yes counts it as cash, no as its fund data says but never as cash, and either settles a pending fund.

`AppViewModel.pillars` works them out only while the Pillars page, its Targets and choices screen or the goals show, and again when what they read changes. Targets and choices also lists where each account and holding counts, Auto or set by you, with Back to automatic and Reset to automatic, which clears every choice and the typed spending but keeps the targets and margins. A backup carries the choices in a Pillar column at the end of Accounts and Investments ("Leave out", "Liquidity", "Emergency fund", "Planned expenses", "Long-term") and a Cash-like column on Fund details ("yes" or "no", "true" and "false" read too). The words are English only, read in any case, and one that can't be read is reported and sorts itself. A restore fills in only what the phone leaves on Auto, so a fresh phone gets them all. The typed spending, the targets, the margins and the alerts switch go in the Settings sheet, restored like the other settings only onto a phone with no data yet. Everything they read from Settings comes as one `PillarPrefs`, built by `Prefs.pillarPrefs()`: the rent, the default account for expenses, the targets with their margins (`PillarTargets`) and a typed monthly spending. Each target is months of spending, a typed amount, or the goals. `PillarsResult.status` says whether a pillar is in range, under or over, measured from the target. The page is kept short: the summary (total, the shares' bar and its legend, Targets and choices), each fund that may be cash in a line with its answer, a card per pillar with its figures, bar and status, idle cash, and Where each one counts folded into one row until tapped. What fills a pillar, account cash included, is in the sheet a card opens (`fillers`). The page's words are in `ui/PillarsText.kt`, apart from how it draws them. Nothing runs in the background, and `widget.json` doesn't change.

## Widgets

### Android

The widgets are `AppWidgetProvider`s in `app/`, drawn with `RemoteViews` in the app's colour theme (`WidgetPaint.kt`). They read `Ledger` directly and never fetch from the network.

| Widget | Class | What it shows |
| --- | --- | --- |
| Quick add | `QuickAddWidget` (`QuickAdd.kt`) | + opens the keypad, the microphone starts voice entry. |
| Type an expense | `TypingWidget` | Opens `TypingActivity`, which saves a typed line as an expense on the default account. |
| Account balance | `LeftWidget`, set up by `BalanceWidgetConfig` | One account's balance, the Total or the Net worth. |
| Recent activity | `RecentWidget` | The latest transactions. Tapping one opens it. |
| Regions, Sectors, Sizes | `RegionsWidget`, `SectorsWidget`, `SizesWidget` (`BreakdownWidget.kt`) | One donut of the investment breakdown, with percents only. Tapping it opens Investments on Breakdown, with that donut large. |
| Net worth | `NetWorthWidget` | Today's net worth and its line over the range picked on Stats' net worth chart. From 250 dp wide, the range and a faint rule at the line's bottom and top with its round amount, when the two amounts fit one above the other at the phone's font size. The line is drawn at the widget's size, as a mask tinted with the theme's accent. Tapping it opens Stats on its Net worth page. |

What the balance, recent activity, breakdown and net worth widgets show is worked out in `shared`, in `data/WidgetFigure.kt`, `ui/RecentRow.kt`, `ui/BreakdownChart.kt` and `ui/WidgetNetWorth.kt`, so the iOS widgets show the same figures and texts.

Never rename a provider class: widgets already placed on a home screen point at it by name.

### iPhone and `widget.json`

A widget extension cannot open the app's database. Instead, `widgetSnapshot()` (`ui/WidgetSnapshot.kt`) builds a JSON file, and `WidgetSnapshot.write` (`ios/WidgetSnapshot.kt`) saves it as `widget.json` in the App Group `group.app.tasca` and asks WidgetKit to reload. The widgets in `iosApp/TascaWidgets` decode it (`WidgetFile` in `TascaWidgets.swift`).

```json
{
  "defaultId": 1,
  "accounts": [{ "id": 1, "name": "Main", "amount": "1.234,56 €", "amountCents": 123456 }],
  "total": { "amount": "1.234,56 €", "amountCents": 123456 },
  "netWorth": { "amount": "1.234,56 €", "amountCents": 123456 },
  "recent": [{ "id": 7, "name": "Groceries", "detail": "Main · Today", "amount": "−12,50 €", "kind": "EXPENSE" }],
  "netWorthChart": {
    "range": "1Y", "message": null, "x": [0, 0.5, 1], "values": [3200000, 3900000, 4590070],
    "low": 3000000, "high": 5000000, "lowLabel": "30.000 €", "highLabel": "50.000 €",
    "description": "Net worth chart from …", "color": "#8B7CFF"
  },
  "hidden": false,
  "updated": "2026-12-03T10:00:00Z"
}
```

| Key | Meaning | Read by |
| --- | --- | --- |
| `defaultId` | The default expense account, which a balance widget with no pick shows. | `BalanceWidget.swift` |
| `accounts` | Every account that is not deleted, with its balance as text and in cents. | `BalanceWidget.swift` |
| `total`, `netWorth` | The Total and the Net worth. Both are always written, and the Swift decoder requires them. | `BalanceWidget.swift` |
| `recent` | The latest six transactions, newest first, with the texts of Android's recent activity widget. `detail` is the line under the name on the day written, "Main · Today", and `details` that line on each of `days`. `kind` is `EXPENSE`, `INCOME` or `TRANSFER`. | `RecentWidget.swift` |
| `days` | The day written and the 3 after, as yyyy-MM-dd. The recent activity widget's timeline has an entry at each of the next 3 midnights and shows the rows' `details` for its day, so "Today" turns into "Yesterday" without the app; after the last day it keeps the last texts. A file without `days` shows `detail`. | `RecentWidget.swift` |
| `breakdown` | `regions`, `sectors` and `sizes`: each donut of Android's breakdown widgets, with its `title`, the `message` it shows instead of a donut (null when there is one) and its `parts`. A part has `label`, `shortLabel`, `percent`, the arc's `start` and `sweep` in degrees clockwise from 3 o'clock, and `color` as `#RRGGBB` from the colour theme in dark mode. There are no amounts, so Hide amounts changes nothing here. A file written before the app had this widget has no such key, and the widget then says "Open Tasca once". | `BreakdownWidget.swift` |
| `netWorthChart` | The net worth widget's line over the `range` picked on Stats' net worth chart ("1Y", "5Y", "10Y" or "All"), as `WidgetNetWorth` has it for both phones: at most 90 `values` in cents, each at its place `x` across the range, from 0 on the range's first day to 1 today, so that the line starts partway when the history is shorter than the range. `low` and `high` are the scale's bottom and top, both round amounts, with `lowLabel` and `highLabel` to write beside them, null while amounts are hidden. As in the other keys, the values stay real while amounts are hidden, since the file never leaves the App Group. `message` says why there is no line ("No days recorded yet", or "Not available" with the chart off), and then the lists are empty and the scale null. `description` is what VoiceOver reads, with no amount while amounts are hidden, and `color` is the Stats card's net worth line, from the colour theme in dark mode. The figure is `netWorth`. A file written before the app had this widget has no such key, and the widget then says "Open Tasca once". | `NetWorthWidget.swift` |
| `hidden` | True while Hide amounts is on. The `amount` of `total`, of `netWorth` and of every account but the one in `defaultId` is then `**** €`, and `amountCents` stays real; the default account and `recent` are unchanged, since that account and single transactions always show. The balance widget then draws a hidden figure in white, not green or red, and VoiceOver says "Amount hidden". A file written by an older app has no such key, and the widget reads that as false. | `BalanceWidget.swift` |
| `updated` | When the file was written. The widgets do not read it. | none |

Amounts are text as `Money.format` writes them, with a non-breaking space before €. The keys are a contract between Kotlin and Swift: change both sides in the same pull request. `WidgetSnapshotTest` pins the output, and the iOS workflow checks the file the app writes in the simulator.

The quick add widget and the Add expense control need no data: they only open the app with a link.

## Opening a screen from outside the app

Both phones open a screen the same way: they set `openRoute`, a route for `TascaUi`, which navigates to it and clears it. Only the way the request arrives differs.

**Android** sends extras to `MainActivity`:

| Extra | Sent by | Opens |
| --- | --- | --- |
| `quickAdd` = `OPEN` | The reminder notification, the balance widget, the recent activity widget's title | The app as it was. |
| `quickAdd` = `KEYPAD` | Quick add's +, the reminder's Add expense action | The keypad for a new expense. |
| `quickAdd` = `VOICE` | Quick add's microphone | Voice recognition in Italian, then the keypad filled in. Without a recognizer, or when it fails, the empty keypad, with "Voice isn't available right now: type it in". |
| `txn` = id | A row of the recent activity widget | That transaction. |
| `investments`, with `chart` | A breakdown widget | Investments on Breakdown, with that donut large. |
| `netWorth` | The net worth widget | Stats, on its Net worth page. |

**iPhone** uses `tasca://` links. `TascaLink.swift` defines `open`, `add` and `voice` for the widgets, the control and the Siri shortcuts, `RecentWidget.swift` builds `txn/<id>`, `BreakdownWidget.swift` builds `breakdown/<chart>`, `NetWorthWidget.swift` builds `networth`, and `IosApp.follow` handles them all. On Android, any `quickAdd` extra also clears the reminder notification.

| Link | Sent by | Opens |
| --- | --- | --- |
| `tasca://open` | The balance widget, the recent activity widget's title, the reminder notification | The app as it was. |
| `tasca://add` | The Add expense control, the quick add widget's + and background, the "Add expense" shortcut, the reminder's Add expense action | The keypad for a new expense. |
| `tasca://voice` | The quick add widget's microphone, the "Add expense by voice" shortcut | Voice entry, then the keypad filled in. |
| `tasca://txn/<id>` | A row of the recent activity widget | That transaction. |
| `tasca://breakdown/<regions, sectors or sizes>` | The breakdown widget | Investments on Breakdown, with that donut large. |
| `tasca://networth` | The net worth widget | Stats, on its Net worth page. |

## Database versions

`AppDb` is at version 8. Room exports each version's schema to `shared/schemas/app.tasca.data.AppDb/<version>.json`, and every step from one version to the next is an `AutoMigration`.

| Version | Change | Migration |
| --- | --- | --- |
| 1 | `account`, `category`, `txn`, `recurring`, `budget`. | |
| 2 | `account` loses `includeInTotal`, since every account counts in the Total, and `archived` becomes `deleted`. | `AutoMigration(1, 2)` with `TotalIsEverything` |
| 3 | New tables `holding` and `quote`. | `AutoMigration(2, 3)` |
| 4 | `account` gets `code`, filled with `A` and the account id. | `AutoMigration(3, 4)` with `AccountCodes` |
| 5 | New table `fund`, for the investment breakdown, with separate columns for Yahoo's data, extraETF's data and what the user typed. App version 1.1. | `AutoMigration(4, 5)` |
| 6 | New table `net_worth_point`, for the daily net worth point. | `AutoMigration(5, 6)` |
| 7 | New table `goal`, for planned expenses. | `AutoMigration(6, 7)` |
| 8 | `account` and `holding` get `pillar`, and `fund` gets `user_cashLike`: where the user put each one in the pillars, and whether a fund counts as cash. | `AutoMigration(7, 8)` |

`UpgradeTest` (`shared/src/jvmTest`) builds version 3 to 7 databases from their exported schemas, with rows left in the WAL file as when an update kills the app, and checks that the current app opens them with their data intact.

To change a table, raise `version`, add an `AutoMigration` (with an `AutoMigrationSpec` for a renamed or deleted column), build once so Room exports the new schema, commit that file, and extend `UpgradeTest`. Never edit an exported schema or a migration that has shipped.

## Feature flags

`Features` (`shared/src/commonMain/kotlin/app/tasca/Features.kt`) switches whole features in the code. Changing one means editing its line and building the app again. A flag is a `var` only so tests can switch it; the app never assigns it.

There are three flags today, all on.

`investmentBreakdown`. Turned off:
- the Breakdown on Investments, a holding's fund details and Update fund data are hidden, and no fund data is fetched;
- the breakdown widgets say "Not available" on both phones, and a tap opens the app without going to Breakdown;
- stored fund data is not deleted, so turning the flag back on shows it again. An Excel import still brings in the TER and ISIN a backup holds.

`netWorthChart`. Turned off, Stats is one page, without the Net worth page and its chart, and the net worth widget shows its figure with "Not available" in place of the line on both phones; a tap opens the app without going to Stats. The daily points are still taken, exported and imported.

`pillars`. Turned off, Settings has no Four pillars switch and Stats has no Pillars page, whatever the switch says, and nothing is worked out. The switch keeps its stored choice, and a backup still carries it.

## Formatting and locale

- **Amounts.** Money is stored and passed around as `Long` cents. `Money.format` and `Money.signed` (`domain/Money.kt`) write it in the Italian format, `1.234,56 €` with a non-breaking space before the symbol, on every phone and in every language. The currency is `Money.currency`, one shared value: every entry point sets it from Settings before anything is formatted (`useStoredCurrency` on Android, `IosApp` on iPhone, and `AppViewModel` when the user changes it). `Money.signed` uses a true minus sign (−). `Money.parse` reads both `1.234,56` and `1,234.56`, takes a lone `.` or `,` followed by three digits as grouping thousands (`1.200` is 1.200 €), and accepts only an amount above zero and under a billion; `Money.parseSigned` reads the same way with a sign and zero, for a balance or a fee. Both drop spaces, the currency's symbol and a leading `+`, so a pasted `1.234,56 €` or `5 000` reads, and a comma groups thousands only beside a point for the cents (`1,234.56`): `12,345` alone is unreadable rather than twelve thousand. Every field where an amount of money is typed uses one of the two, and an Excel import reads text cells through `LedgerSheets.parseAmount`, which keeps only digits, separators and a sign, then calls `parseSigned`. Average buy price and Price per share on a holding, like its shares, still go through `HoldingScreen`'s `number()`, on purpose: a price or a quantity can have more than two decimals. A holding's value at its last price (`Quote.valueCents`) stops at `Quote.MAX_VALUE_CENTS`, 10 trillion, far beyond any real holding, so totals over holdings can't overflow, whatever number of shares is stored.
- **Hidden amounts.** Hide amounts, the eye in a tab's top bar and a switch in Settings, hides what you have and what you earn: the Net worth, the Total and every balance but the default expense account's, the month's expenses and income with their donut and categories on Home, and on Investments every value, gain, cost and number of shares. The full-screen month recap shows only percents and category names while amounts are hidden; it drops an amount instead of showing `**** €`, and its net worth line stays. The default expense account, the one picked in Settings or else Main (`defaultAccount`), always shows its balance: at the top of Home once it is picked there, on its row on Accounts and on a balance widget. A single transaction, a day's total, a budget, a regular payment and Stats always show, except the net worth chart on Stats' Net worth page and the Pillars page. The chart's lines stay, its figures are `**** €`, it drops the amounts on its axis, and a screen reader hears only its dates and how much it moved in percent. The Pillars page shows each pillar's share of the total and how full it is, and drops every amount, also from what fills a pillar. A hidden amount is `**** €`: always four asterisks, so the length never hints at the size. A signed amount keeps its sign, a balance does not, and a number of shares is `****`. A screen writes a figure that can be hidden with `money()`, `signedMoney()` or `quantity()` and shows it with `AmountsText` or `MoneyText` (`ui/Amounts.kt`), so that a screen reader hears "Amount hidden", not the asterisks; a figure that always shows uses `Money.format`. They read `LocalAmountsHidden`, which `TascaUi` provides from Settings. The screens and dialogs opened to change something are wrapped in `ShowAmounts`, so they show real amounts. The investment breakdown shows percents only while amounts are hidden. `PrivacyModeTest` visits the screens and fails if one shows or reads a figure it should hide, so a new screen with such figures must be added to it. The month recap needs history in earlier months, so `RecapTest` covers it instead, and `NetWorthChartTest` covers the net worth chart. The balance widget follows the same setting on both phones: it shows `**** €` in a plain colour for every figure but the default expense account: the Android widget and its picker read the setting and are redrawn when it changes, and the iPhone app writes `widget.json` again. The recent activity widget lists single transactions, so it always shows their amounts.
- **Dates and quantities** follow the phone's language: `formatDate`, `formatQuantity` and `formatTwoDecimals` in `ui/Format.kt`. They are `expect` functions, with Java's formatters on Android and the JVM, and Foundation's on iPhone.
- **Percents** always use a decimal comma (`percent` and `share` in `ui/Format.kt`).
- **Speed.** On Android and the JVM, building a Java formatter costs more than using it, so `PerThread` keeps one per thread and key, such as a date pattern. The widgets format on background threads, so formatters are not shared between threads.
- **Language.** The UI text is English and lives in the Compose code. Voice entry listens in Italian. Typed and spoken entries match Italian and English keywords, and the default categories have Italian names (`data/Defaults.kt`).
