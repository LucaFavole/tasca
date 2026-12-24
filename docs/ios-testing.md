# Testing Tasca on iPhone

Status: **built and run in the iOS simulator, not yet on an iPhone.** The iPhone code was written on Windows in October 2026, without Xcode; Windows compiles the Kotlin side but cannot link it. Since December 2026, `.github/workflows/ios.yml` builds it on GitHub's macOS runners and tries it in the simulator. What needs a real iPhone is still to verify: the camera, the microphone, the daily notification, the widgets on the Home Screen, Siri, the control, and App Groups on a free Apple account.

This guide covers both sides of the iPhone app:
- the Swift side, under `iosApp/`: the Xcode project, the app shell, the widgets, the control and the Siri shortcuts;
- the Kotlin side, in `shared/src/iosMain`, plus the shared code it runs: the Compose screens, the database, the receipt scanner, voice entry, the reminder and `widget.json`.

To put a build on TestFlight, see `docs/release.md`. To install it on an iPhone from Windows, without a Mac, see "Install on an iPhone without a Mac".

## What runs on iPhone

### Swift, in `iosApp/`

| Path | Contents |
| --- | --- |
| `iosApp/project.yml` | The XcodeGen spec. It generates `iosApp.xcodeproj`, which git ignores. |
| `iosApp/iosApp/` | The app target: `TascaApp.swift`, `Info.plist`, the entitlements, `Intents/TascaIntents.swift` and `it.lproj/AppShortcuts.strings`. |
| `iosApp/TascaWidgets/` | The widget extension: the balance widget, the recent activity widget, the breakdown widget, the net worth widget, the quick add widget and the Add expense control. |
| `iosApp/Common/TascaLink.swift` | Built into both targets: the `tasca://` links and the `OpenTascaIntent` that the control runs. |
| `iosApp/iosApp/Assets.xcassets`, `PrivacyInfo.xcprivacy` | The app icon by albemiglio and the privacy manifest, both from PR #1. |
| `iosApp/TascaUITests/` | UI tests that follow the links and open the tabs in the simulator. The workflow runs them. |
| `iosApp/TascaFullTests/` | The full check's UI tests, which only `ios-full.yml` runs, through the scheme `iosFull`. |
| `iosApp/UITestSupport/` | What both UI test targets share: the app, SpringBoard, following a link, answering an alert, scrolling to an element, a screenshot. |

### Kotlin, in `shared/src/iosMain/kotlin/app/tasca`

Every function there that has not been tried on an iPhone carries a `// To verify on a Mac` comment. The feature checks below cover each of them.

| File | What it does |
| --- | --- |
| `ios/IosApp.kt` | The entry points Swift calls: `mainViewController()`, `open(url)` and `reloadWidgets`. It opens `tasca.db` and `settings.preferences_pb` in the app's Documents folder, keeps links that arrive before the UI exists, records due payments when the app returns to the foreground, takes the day's net worth point a few seconds after the app opens or returns, and keeps the reminder and the widget snapshot up to date. |
| `ios/IosPlatform.kt` | The iOS side of the `Platform` interface the screens use: the receipt camera with Vision, the Files pickers for import and export, and the notification permission. |
| `ios/Voice.kt` | Voice entry with `SFSpeechRecognizer` in Italian, and a "Listening…" dialog. |
| `ios/Reminder.kt` | The daily notifications, one for each of the next 60 days at the time picked in Settings, their "Add expense" action and the notification delegate. |
| `ios/WidgetSnapshot.kt` | Writes `widget.json` to the App Group `group.app.tasca`, then calls `reloadWidgets`. The shared `widgetSnapshot` in `shared/src/commonMain/kotlin/app/tasca/ui/WidgetSnapshot.kt` builds the file, and `WidgetSnapshotTest` pins its format. |
| `ui/Format.ios.kt`, `domain/Locale.ios.kt` | Dates, quantities, decimals and currency codes, through `NSDateFormatter`, `NSNumberFormatter` and `NSLocale`. |
| `ui/Ime.ios.kt` | Tells the keypad whether the keyboard is up. |
| `io/Platform.ios.kt` | `httpGet`, the GET behind every market request. It sends the Cookie header it is given and returns the cookies a response sets, without the shared cookie storage. |

### Design decisions

- **XcodeGen, not a hand-written `project.pbxproj`.** A pbxproj is a long file of cross-referenced IDs that nobody can check without Xcode, and one wrong ID stops Xcode from opening it. The YAML spec is short and readable, and XcodeGen writes a valid project from it. The cost is one extra tool. Change the project in `project.yml`, not in Xcode, because each run of `xcodegen` overwrites the generated project.
- **Deployment target iOS 18.0.** The Add expense control needs iOS 18, and the widgets' `containerBackground` needs 17. Nothing in the code needs iOS 26. iOS 26 adds `SpeechAnalyzer` and `RecognizeDocumentsRequest`; if the Kotlin side or a later Swift screen uses them, raise `deploymentTarget` in `project.yml`. Because the minimum is 18, the control needs no `@available` guard. If you ever lower the target to 17, the compiler flags `AddExpenseControl`, and you wrap it in `if #available(iOS 18.0, *)` in the widget bundle.
- **No `BGAppRefreshTask`.** Recording regular payments is idempotent, and the Kotlin side does it at launch and on every return to the foreground. iOS would not run a background task at 23:00 anyway, only some time after it, and the widgets do not depend on it. A background task would add a permitted identifier, the Background fetch mode and one more call from Swift into Kotlin, for no visible change. So `Info.plist` has no `BGTaskSchedulerPermittedIdentifiers` and no `UIBackgroundModes`. The daily net worth point follows the same rule: it is taken a few seconds after the app opens or comes back, and a day the app is not opened has no point, where Android's 23:00 job stores one.
- **Widget timelines never ask for more on their own.** Each holds one entry, except the recent activity widget's, which adds the next 3 midnights so that its rows' "Today" turns into "Yesterday" without the app. The app calls `reloadAllTimelines()` after every change to accounts, transactions, regular payments, holdings, prices or fund data. `ledgerChanges` watches the fund table for the breakdown widgets on both phones, so Update fund data rewrites `widget.json` with the new donuts, and the net worth points for the net worth widget, so a new day's point or an import redraws its line. A balance changes only through one of those tables, so nothing is missed while the app is closed, except a regular payment that falls due: it is recorded, and the widget updated, when the app next opens.
- **The balance widget is configured with an App Intent, not in the app.** Android asks what to show in `BalanceWidgetConfig` when the widget is placed, and stores the pick in the app's settings. On iOS the pick lives in the widget's own configuration, `BalanceWidgetIntent`, whose `account` parameter offers Total, Net worth, then the accounts from `widget.json`. So the Kotlin side writes every figure, and the widget picks one.
- **Clear and Tinted Home Screens are handled through opacity alone.** There the system draws a widget in accented mode: it removes the background and paints both the accent group and the rest white, keeping only each view's opacity. So the widgets read `widgetRenderingMode` and, in accented mode, draw a button's disc translucent and each part of the donut in its own shade of white, fading in the legend's order, so the grey merged rest and No data parts are faintest. Figures are marked `widgetAccentable()` for the platforms that colour that group. The symbols do not use `widgetAccentedRenderingMode`: on an image inside a `Link` it stops the link from reaching the app on iOS 26, as reported on Apple's developer forums, and quick add's buttons are links.
- **Figures roll, rows slide, and neither moves with Reduce Motion.** WidgetKit animates a widget from one timeline entry to the next. The balance and the donut's percents use `contentTransition(.numericText(value:))` through `rollingDigits`, and rows of the recent activity widget use `push(from: .top)`. Apple's documentation does not say that WidgetKit honours Reduce Motion, so the widgets read `accessibilityReduceMotion` and crossfade instead. A hidden amount never rolls, since the direction of a roll would tell whether it rose or fell.
- **The control and the Siri intents open the app, then pass the link to Kotlin.** `OpenURLIntent` is documented for universal links only, and Tasca has a custom scheme. So each intent opens the app (`OpenIntent` for the control, `openAppWhenRun` for Siri) and calls `IosApp.shared.open(url:)` through `TascaRouter`, which the app sets at launch.

## Checks on GitHub's Mac

The repository is public, so GitHub's macOS runners cost nothing. `.github/workflows/ios.yml` runs on every pull request and every push to `main` that changes `shared/`, `iosApp/`, the build files or the workflow's own files, and by hand from the Actions tab. It has two jobs, which run side by side. After the build, every check runs even when an earlier one failed, and any failure fails the run. The artifact `ios-results` holds what the job "app" saved.

| Job and step | What it checks |
| --- | --- |
| Kotlin tests on the iOS simulator | `commonTest` passes on Kotlin/Native: regexes, dates, `Money.format` and `widget.json`, as on the JVM. |
| Build | The app, the widgets, the control, the Siri intents and the UI tests compile with Xcode 26, signed ad hoc as the simulator allows. |
| Inspect the bundle | Both bundles are iPhone only, the app lists its icon, the Kotlin header names what Swift calls, and each bundle's `PrivacyInfo.xcprivacy` declares exactly the required-reason APIs its binaries import (`required-reason-apis.txt`). |
| Install on a fresh simulator | Home opens and iOS asks for notifications (screenshot). `Documents` holds the database. After one made-up 8,50 € expense, transaction 1, `widget.json` in the App Group lists it with Android's texts, each breakdown donut says "No investments yet", and the net worth line is either "No days recorded yet" or the days recorded since the install, ending today on a scale that holds them (`check_widget_json.py`). |
| UI tests | `tasca://add`, `open`, `txn/1`, `breakdown/…`, `networth` and `voice`, with the app open and after it was closed, land on the right screen, and each tab and Settings open. Turning Daily reminder on and refusing notifications leaves it on, Settings says "Notifications are off for Tasca in the iPhone's Settings.", and Open Settings opens the Settings app. That test, `testNotificationsRefused`, needs a simulator where Tasca's notifications were never allowed or refused, as on the workflow's fresh one, since only there does turning the reminder on ask. The last test turns Hide amounts on and sees Home and Accounts say "Amount hidden"; it leaves the setting on, so it passes only once on the same simulator. Screenshots in `ui-tests/`. In Xcode, Cmd+U runs the same tests; the ones that open `txn/1` need that transaction. |
| Check the hidden `widget.json` | The file the app wrote after Hide amounts was turned on has `hidden` true, `**** €` for the Total and the Net worth with their real cents, and Main, the default account, and the expense still with their amounts; the net worth line has no labels and its description no amount (`check_widget_json.py --hidden`). |
| Render the widgets | The widgets' own views, drawn inside the simulator from that `widget.json` and from the hidden one, in `widgets/`. The recent activity widget is also drawn from that file at the next midnight, where the expense must read "Main · Yesterday" (`recent-next-day`), and from two made-up rows, an expense and an income. The breakdown widget is drawn from that file, which has no investments, and from made-up donuts in both sizes. The net worth widget is drawn from that file and from made-up lines in both sizes: a year, five years with only the last three recorded, amounts hidden, a single day, and a long amount at the largest accessibility text, plus its messages. A long made-up balance is drawn in the small size at the default, the largest and the largest accessibility text, and at the largest in an iPhone SE's 148-point small widget; the short balance is drawn at the largest too. `widgets/accented/` has each one again as a Clear or Tinted Home Screen draws it: in accented mode, without its background, white with only each pixel's opacity kept, on grey in place of the glass. The simulator has no command to put a widget on the Home Screen, and the renders do not animate. |

### The full check

`.github/workflows/ios-full.yml` runs only when started by hand, from the Actions tab, and never blocks a merge. It is meant to do in the simulator all that a simulator can of the checks a person makes on an iPhone. It is being built in steps. For now it builds the app and both UI test bundles once, then runs three jobs side by side. "Sections 1, 2, 3 and 6" checks those sections of the checklist: Tasca's first launch on an erased simulator, then everyday use and typing amounts with two made-up expenses, with the eight digits again at the largest text and Midnight's status bar again with the simulator in dark mode, and last the light check's UI tests on a fresh simulator. Its screenshots and notes are in the artifact `ios-full-everyday`. Step 1's spike tries what the simulator allows: the widget gallery and Control Center, each way into a notification, a virtual microphone, Spotlight, the Shortcuts app, Siri, Reduce Motion and the Files app. Meanwhile an Ubuntu job makes `tasca-demo.xlsx`, two years of made-up money up to the day of the run, and the job "With the demo data" imports it through the Files app twice into a Tasca that holds nothing else, then sees last month's recap open by itself. Its screenshots, its notes and Tasca's own log are in the artifact `ios-full-history`. To make the same file for a phone that must never hold real data, run `./gradlew :shared:jvmTest --tests app.tasca.DemoBackupTest -Pscreenshots=<folder>`. The workflow's input `only` takes an `-only-testing` filter to run part of it: a target, a class or a test, such as `TascaFullTests/AppSpike` or `TascaUITests/TascaUITests/testTabs`, and a job with nothing inside the filter is skipped. `HistoryTests` runs as a whole, since its recap test needs the import before it, and so does `FirstLaunchTests`, since iOS asks for notifications only once. The run's page shows a summary of every checklist item, from `.github/ios/full/items.tsv`. An item fails when one of the tests it lists fails, and a failed item turns the run red; the tests of everyday use and typing amounts get a second try first. The artifact `ios-full-spike` holds the screenshots, as JPEGs, the accessibility trees and the notes for 7 days. XCTest keeps no recordings or screenshots of its own, and the motion videos stay only when a motion test failed. Last, the summary deletes the run's hand-offs between jobs, the build and the demo file, so a run keeps only its results. A failed job can then be tried again only in a new run.

## What still needs a Mac or an iPhone

The workflow covers the build, the launch, the links, the tabs and the widgets' look, in the simulator only. Every item in "Feature checks" is still to verify on an iPhone:
- Most can be tried in the simulator first, on a Mac, to find problems early. That includes the screens and their data, the keyboard, Back, the links, Excel import and export, the reminder switch, `widget.json` after a change, and the fund data from Yahoo.
- Some can only be tried on an iPhone: the receipt camera, the microphone and voice entry, the daily notification, the widgets on the Home Screen, the control, Siri, and App Groups on a free account.

## Prerequisites

- [ ] A Mac with Apple silicon on macOS Tahoe 26.2 or later.
- [ ] The Xcode version that Kotlin's compatibility table lists for the repository's Kotlin version. In October 2026 that was Xcode 26.4 for Kotlin 2.4.0 to 2.4.21. Check the table at https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html first. Install the iOS platform and simulator from Xcode > Settings > Components.
- [ ] A JDK 17 or later, for Gradle.
- [ ] The Android SDK, because Gradle configures the Android parts of the build even when it builds for iPhone. Point to it with `ANDROID_HOME`, or with `sdk.dir` in `local.properties` at the repository root. GitHub's runners have one installed.
- [ ] XcodeGen: `brew install xcodegen`.
- [ ] Your Apple Account added in Xcode > Settings > Accounts. A free account gives a "Personal Team".
- [ ] Your Team ID. In Xcode > Settings > Accounts, select the team. Or find it after the first automatic signing in the generated project's build settings under `DEVELOPMENT_TEAM`.
- [ ] An iPhone on iOS 18 or later, with Developer Mode on (Settings > Privacy & Security > Developer Mode, shown after the first install attempt from Xcode).

## Build and run

1. Clone the repository on the Mac. From the repository root, run `./gradlew :shared:linkDebugFrameworkIosSimulatorArm64`. Expect `BUILD SUCCESSFUL` and a `Shared.framework` under `shared/build/bin/iosSimulatorArm64/debugFramework`. This confirms the Kotlin side builds before Xcode is involved.
2. Run `./gradlew :shared:iosSimulatorArm64Test`. The same tests that pass on the JVM must pass, except the JVM-only ones in `jvmTest`. `ReceiptTest`, `SpokenTest` and `DomainTest` matter most, because Kotlin/Native has its own regex engine and date code. `WidgetSnapshotTest` checks that `Money.format` and the JSON come out the same on iOS.
3. In `iosApp/project.yml`, set `DEVELOPMENT_TEAM: ""` to your Team ID. Do not commit this change: the repository is public.
4. Generate the project. From `iosApp/`, run `xcodegen`.
5. Open `iosApp/iosApp.xcodeproj` in Xcode.
6. Check signing. For each of the targets `iosApp` and `TascaWidgets`, open Signing & Capabilities. "Automatically manage signing" is on, and the team is yours. If Xcode shows no App Groups capability, click "+ Capability", add App Groups, and tick `group.app.tasca`. Do this for both targets. The entitlements files already list the group; Xcode only needs to register it with your account.
7. Simulator: pick an iPhone simulator and press Run. The first build runs Gradle and takes several minutes.
8. iPhone: connect the phone by USB, trust the Mac, pick the phone as the destination, and press Run. On the phone, allow the developer profile in Settings > General > VPN & Device Management if iOS asks.
9. With a free account, the app stops opening after 7 days. Run it again from Xcode to renew it.

Apple lists App Groups among the capabilities of a free account. If step 6 still fails to register `group.app.tasca`, another team probably holds it already. Note it, and remove the App Groups capability from both targets to get the app running; the balance, recent activity and investment breakdown widgets then show "Open Tasca once".

## Install on an iPhone without a Mac

The workflow `.github/workflows/ios-device.yml` builds Tasca for a real iPhone on GitHub's macOS runners and saves it, unsigned, as `Tasca.ipa`. On a Windows PC, [Sideloadly](https://sideloadly.io) signs it with a free Apple Account and installs it over USB. You need neither a Mac nor the paid Apple Developer Program. A free account's signature lasts 7 days, and then you sign the app again.

### What works this way

- **Expected to work:** the app and its data, the receipt camera, voice entry, the daily reminder and its Add expense action, the `tasca://` links, Excel import and export, prices and fund data.
- **Likely to work, still to try:** Siri and the Shortcuts actions; the quick add and Type an expense widgets and the Add expense and Type an expense controls, which only open Tasca.
- **Not expected to work:** the balance, recent activity and investment breakdown widgets keep showing "Open Tasca once". They read `widget.json` from the App Group `group.app.tasca`. Apple allows App Groups on a free account, but reports from other apps installed this way say Sideloadly registers none with a free account, so the app and its widgets share no folder.

### What you need

- A Windows 10 or 11 PC, the iPhone on iOS 18 or later, its USB cable and its passcode.
- iTunes and iCloud from Apple's website, not from the Microsoft Store. If you have the Microsoft Store versions, uninstall them, install the ones linked under "Before you install" on sideloadly.io, and restart the PC.
- Sideloadly, from sideloadly.io.
- An Apple Account to sign with. Use a second, free Apple Account rather than your main one: Sideloadly asks for its password, and the account's signing certificate and weekly App IDs then serve only this. Always use the same account. Another account gives Tasca another bundle ID, which installs a second Tasca with no data.
- To run the workflow, write access to the repository. On a fork, turn on Actions and run it there.

### 1. Build Tasca.ipa

1. On GitHub, open Actions › iOS .ipa, then Run workflow on `main`. The run takes about 20 minutes.
2. Open the finished run and download `Tasca.ipa` under Artifacts. It downloads as the .ipa itself, not in a zip. GitHub keeps it for 14 days. Keep a copy on the PC: you sign the same file again every 7 days.

### 2. Install it with Sideloadly

1. Connect the iPhone by USB and unlock it. When it asks, tap Trust and enter the passcode. Open iTunes once and check that it shows the iPhone.
2. Open Sideloadly, pick the iPhone, type the Apple Account's email, and drag `Tasca.ipa` onto the window. Click Start, then enter the password and the two-factor code.
3. Leave the Advanced options as they are: keep the automatic bundle ID, and don't remove the app's extensions, because the widgets and the controls are in one.

### 3. Allow it on the iPhone

1. Turn on Developer Mode in Settings › Privacy & Security › Developer Mode. If it isn't listed yet, it appears after the first install. Tap Restart, and after the restart tap Turn On and enter the passcode.
2. Trust the account in Settings › General › VPN & Device Management: under Developer App, tap the Apple Account, then Trust.
3. Open Tasca. To bring your data over from Android, use Settings › Excel › Export to Excel there, put the file in Files on the iPhone, and use Settings › Excel › Import from Excel in Tasca.

### Every 7 days

After 7 days Tasca stops opening, and its data stays on the iPhone. To renew it, sideload the same `Tasca.ipa`, or a newer one, with the same Apple Account and the same Advanced options: Sideloadly replaces the app and keeps its data. Sideloadly's automatic refresh can do it for you. Tick it when you install, and keep the PC on with the iPhone connected by USB or on the same Wi-Fi. For Wi-Fi, connect by USB once and turn on "Sync with this iPhone over Wi-Fi" in iTunes, under the iPhone's Summary.

To install a newer build, run the workflow again and sideload its `Tasca.ipa` the same way.

Use Export to Excel now and then. A different Apple Account or bundle ID installs a separate, empty Tasca, and the export is how the data moves across.

### Limits and errors

- A free Apple Account can have 3 sideloaded apps on the iPhone at once. Tasca counts as one: since iOS 13.5 its widget extension does not take a slot of its own. "This device has reached the maximum number of installed apps" means another sideloaded app has to go first.
- It can create 10 App IDs every 7 days, and Tasca needs 2: one for the app and one for its widgets. "Your maximum App ID limit has been reached" means waiting a few days.
- "An App ID with Identifier 'app.tasca' is not available" means the automatic bundle ID was turned off and another team holds `app.tasca`. Turn it back on.
- If Sideloadly doesn't see the iPhone, reinstall the web iTunes and iCloud, restart the PC, open iTunes with the iPhone connected and tap Trust on the iPhone.
- A Tasca installed from Xcode and one installed with Sideloadly are two apps with separate data, and both answer `tasca://` links. Keep only one.

## Feature checks

Each item is **to verify on an iPhone**: tick it only after you see the expected result there. Where the item allows it, try it in the simulator first.

### App and data

- [ ] **Launch.** The app opens full screen on Home, with no white bars at the top or bottom, and scrolls smoothly. The tab bar floats on a rounded pill above the home indicator, clear of the screen's sides, and shows Home, Accounts, Stats and Investments; the orange + button sits above it. In landscape the pill stays clear of the notch and of the home indicator. Plan opens from Home. A fresh install shows the account "Main" under Accounts, and the default categories on the keypad.
- [ ] **Data location.** In the simulator, run `xcrun simctl get_app_container booted app.tasca data`. The folder `Documents` holds `tasca.db` and `settings.preferences_pb`.
- [ ] **Stats pages.** Stats has Spending and Net worth at its top, with the gear beside them. Spending is selected the first time, and the account picker and 3M, 6M, 1Y and Custom show on Spending only. A tap on Net worth shows the chart alone, with a light tap; a sideways swipe doesn't change page, and the swipe from the left edge goes back, as on the other tabs. Scroll Spending down, open Net worth and come back: Spending is where it was. Leave Stats for another tab, then force-quit and reopen the app: Stats opens on the page last used. At the largest text, Spending and Net worth stay whole, smaller if they must. VoiceOver reads each with its selected state.
- [ ] **Net worth chart.** With a few days of points (or a "Net worth by day" sheet imported), Stats' Net worth page shows the chart, on a card with no title. Only the Net worth line is on; the chips under the chart turn Cash, Invested and Gain or loss on and off, and the last one on stays on. A finger dragged sideways along the chart shows each day's date and figures with a light tap at each new month, and lifting it goes back to today; a tap holds a day until the next tap; a vertical drag still scrolls Stats. Close and reopen the app: the same lines and range are on. 1Y, 5Y, 10Y and All are always there; with less history than the range, the line starts partway across, with nothing before it. Over two years, the dates under the chart are years alone, evenly spaced and never crowded, also at the largest text. With Hide amounts on, the lines stay and the figures are `**** €`; VoiceOver reads the chart's dates and a percent, never an amount. Turning a line on eases it in; with Reduce Motion on, it appears at once. At the largest text, the chips wrap whole. Import a "Net worth by day" sheet with a different figure for a day already recorded: the chart shows the file's figure, the other days stay, and the message ends with "Net worth: … replaced". Importing the app's own export again says "… unchanged".
- [ ] **Pillars.** Settings > Pillars > Four pillars is off at first, and Stats has two pages. Turn it on: Stats has Spending, Net worth and Pillars, and at the largest text the three names stay whole, smaller if they must. With 3 months of expenses, an account with money and a holding, the Pillars page shows the total split into the four pillars with a legend and a Targets and choices button, a card per pillar with its amount, its target, a bar and where it stands, and Where each one counts as one closed row at the bottom. VoiceOver reads that row as a button that is collapsed; a double tap opens it, VoiceOver says expanded, and the list says why each account and holding is where it is. A holding called "… Overnight Rate Swap" with no fund data shows as "… Overnight Rate Swap may be cash" with It's cash and It isn't, and VoiceOver names the fund on each button. Pick a default account for expenses in Settings: Where each one counts names it as your everyday account, and Liquidity takes its cash first. A tap on a pillar opens what fills it from the bottom, and a swipe down closes it. VoiceOver reads each pillar card as one element, and the bar as the four shares. With Hide amounts on, the page and what fills a pillar show percents and no amount, and VoiceOver reads none. Turn the switch off: Stats is back to two pages, and if Pillars was showing, Stats shows Spending. "Targets and choices", from the page's summary and from Settings under Four pillars, lists the monthly spending and each target, its months with what they come to in euros. Set Liquidity to an amount such as "4.000": its card reads "of 4.000 €". VoiceOver reads the margin slider as "Margin" with its value in percent, and says the new number of months on − and +. Each pillar reads Full, In range, or how much under or over it is; with Hide amounts on, Under or Over with no amount.
- [ ] **Goals.** On the Pillars page with no goals, Planned expenses says what it is for and offers Add a goal, which opens Planned expenses on a new goal. Add two goals: the card lists them in order with how much of each it holds, and a tap on the card opens the goals with the same amounts under each, on a bar. Drag the second goal above the first by its handle: it follows the finger, the first slides down, a light tap marks the swap, and the order is kept after reopening the app. With VoiceOver, a goal offers Move up or Move down in the Actions rotor, and either one moves it. A goal due more than 10 years ahead says it counts as long-term. Mark a goal done: it moves under Done, and Not done yet puts it back in its place. Delete one, then tap Undo: it is back in its place.
- [ ] **Daily net worth point.** With an account that has money and a holding, open the app and wait five seconds. Export to Excel: the sheet "Net worth by day" has one row for today, and its Net worth is the figure on top of Accounts. Change the price by tapping Refresh, send the app to the background, open it again and export once more: today's row has not changed. In Airplane mode on a new day, no row is added; turn Airplane mode off and come back more than an hour later: the row appears. With Airplane mode on all day, the third open at least an hour after the second adds the row with the last prices.
- [ ] **Theme and currency.** Settings > Appearance switches between system, light and dark at once. Close the app and open it again: the choice stays. Setting the currency to `usd` shows `USD`, and `XYZ` shows "Unknown currency XYZ".
- [ ] **Colour themes.** Settings > Appearance lists Violet, Tasca, Professional, Forest, Graphite and Midnight, with no Wallpaper. Each one recolours the app at once and is still set after a restart. With Midnight, the Light, Dark and System buttons are greyed out. Set the phone to light mode and pick Midnight, then set the phone to dark mode and pick Light: in both cases the clock and battery at the top stay readable. If they don't, set the status bar style from the app's theme in `SystemBarIcons` in `Theme.ios.kt`.
- [ ] **Dates and numbers.** With the iPhone in Italian, a transaction from five days ago shows a day header such as "lun 5 ott". Stats shows months as "ott 2026". Investments shows quantities as "1.234,5679" and percentages as "+1,25%". These must read the same as on Android for the same data.
- [ ] **Keyboard.** On the keypad, tap the note field. The keyboard appears and the number keys hide, as on Android. Close the keyboard and the keys come back.
- [ ] **Back.** Every screen below the tabs has a back arrow that returns to the screen before it. Try the edge swipe too, and note whether it works. On Home, open the search, then pick Transactions and Income. If the edge swipe works, each swipe undoes one of them, as Back does on Android: first the search closes, then Income, then the list goes back to categories.
- [ ] **Swipe to delete.** On Home, show Transactions and swipe a row to the left. It goes, and the snackbar shows "Deleted" with Undo for about 4 seconds. Undo puts it back. A swipe to the right does nothing.
- [ ] **Typed amount.** On the keypad the cents and the € are smaller than the euros and sit on the same baseline. Each key makes the amount pop once, together with its tap. Type eight digits, also with the largest text size in the iPhone's Settings: the amount gets smaller and is never cut off. At that size every key shows its digit whole, Save shows its word whole, the whole keypad stays on screen, and the date chips and the Repeat chips, here and on a new regular payment, keep each word on one line, a chip that doesn't fit moving to the next line.
- [ ] **Tabs.** A tap on another tab slides the selected tab's pill there, and the tab's screen comes in from that side. It stays smooth, and the swipe from the screen's edge that goes back still works on the screens below the tabs. With Reduce Motion on, the tab changes at once.
- [ ] **Vibration.** On the keypad each key gives a light tap, Save gives a confirmation, and Save with no category gives a different, refusing one while the red line shakes once. Changing Expenses and Income on Home, the period arrows, a range or a month in Stats, and a swipe that deletes a row each give a light tick. Note whether the key tap feels too strong. With Settings > Vibration off in Tasca, or System Haptics off in the iPhone's Settings, nothing vibrates.
- [ ] **Motion.** After Save, the new row slides into Home's list and glows once in its category's colour. Changing the month moves the donut's slices and rolls only the digits that differ in the balance and the totals, which keep their columns; Stats' bars rise and sink when the range changes. An empty Home, Plan or Investments shows a small drawing. In the first one after Tasca starts the coin drops in once, then nothing moves; later ones, on another tab or in another empty month, show the coin already in place until Tasca is closed and opened again. The drawing never flashes before the data appears. Nothing moves while the screen is left alone. With Settings > Accessibility > Motion > Reduce Motion on, none of this moves: the row is there with a still tint for a second, figures and charts change at once, and an empty screen's coin is already in place.
- [ ] **Month recap.** Import a backup with expenses in at least the 4 months before this one, and some daily net worth points in last month. Opening the app, the recap of last month covers Home, with the month in the iPhone's language:
  - Its pages: "<last month> is done", "Where it went", "Earned, spent, saved", "Net worth" and "Also in <last month>", each only when it has data. The progress bar has a segment per page.
  - A swipe sideways and a tap on the left or right third change the page; a tap in the middle does nothing.
  - If that month was 15% or more under a usual one, light confetti falls once over the first page, smoothly also on a ProMotion iPhone, and not again after a force-quit. With Reduce Motion on there is no confetti, and the pages change at once.
  - With Hide amounts on, no page shows an amount: percents and names only, and the net worth line stays.
  - The X, a swipe down and Done on the last page each close it, and it doesn't open again, also after a force-quit. Settings › Month recap › "Show last month's recap" opens it again.
  - Send Tasca to the background, set the date to the 1st of next month in Settings > General > Date & Time, and come back: Home is on the new month, and the recap of the month that just ended opens.
  - At the largest accessibility text every page scrolls and no word breaks. VoiceOver reads each part, says the page number and title as the page changes, and offers "Next page" and "Previous page" as actions; "Close recap" closes it.
  - A swipe from the left edge, which is Back elsewhere, does nothing on the recap: it closes only by the X, a swipe down or Done. Try a sideways swipe between pages that starts at the left edge: it must not leave the recap.
  - Opening Tasca from a widget, a control, a shortcut or a `tasca://` link other than `open` doesn't bring up the recap beneath what you came to do, even after saving and going back to Home; it opens the next time Tasca comes back from the background by itself.
- [ ] **Settings from every tab.** Home, Accounts, Stats and Investments each show a gear that opens Settings. Back returns to the tab.
- [ ] **Default accounts.** With accounts named Main and Risparmi, a new expense starts on Main and a new income on Risparmi. Pick another account by hand, then switch between Expense and Income: the account stays. Settings > Default accounts shows Main for Expenses and Risparmi for Income. Pick another account for Expenses, close the app and open it again: Settings still shows it, and a new expense starts on it.
- [ ] **Recurring payments on foreground.** Create a monthly payment starting tomorrow. Send Tasca to the background, set the date to tomorrow in Settings > General > Date & Time, and return to Tasca. The payment appears on Home, and the widget amount changes. On Android this happens at 23:00 instead.

### Links

The workflow's UI tests already follow these links in the simulator, with the app open and after it was closed. In the simulator, open a link with `xcrun simctl openurl booted <link>`. On the iPhone, try each one once from Safari: type it in the address bar and confirm.

- [ ] **`tasca://open`.** Tasca comes to the front on the screen it was showing, or on Home after a cold launch. This matches `QuickAdd.OPEN` on Android, which also does not change the screen. If Home is wanted every time, change the `when` in `IosApp.follow` to navigate there.
- [ ] **`tasca://add`.** The keypad for a new expense opens. Try it with the app in the background, and after a force-quit: then the keypad opens after Home appears for a moment.
- [ ] **`tasca://voice`.** Voice entry starts; see "Voice" below. The first time, iOS asks for speech recognition and microphone permission, with the texts from `Info.plist`.
- [ ] **`tasca://txn/<id>`.** Find a transaction id in `widget.json` under `recent`, then open `tasca://txn/<id>`. The keypad opens on that transaction, titled "Edit transaction", as a row of Android's recent activity widget opens it. Try it after a force-quit too.
- [ ] **`tasca://networth`.** Stats opens on its Net worth page, as Android's net worth widget opens it, also when Spending was the page last used. Try it after a force-quit too.
- [ ] **Several links before launch.** Force-quit, then open `tasca://voice` and at once `tasca://add`. Only the last one is followed: the keypad opens and no voice entry starts.

### Widgets, control and Siri

- [ ] **Snapshot.** Run `xcrun simctl get_app_container booted app.tasca group.app.tasca` and open `widget.json` there.
  - It holds `defaultId`, `accounts`, `total`, `netWorth`, `recent` and `updated`.
  - `accounts` lists every account not deleted, in the order of the Android widget picker, each with `id`, `name`, `amount` and `amountCents`.
  - `total` adds up every account, deleted ones included, as the Total on the Accounts tab. `netWorth` is the Total plus the investments' gain at the last prices.
  - Each `amount` reads exactly as the Android widget shows it for the same data, for example "1.234,56 €". `defaultId` is the account a new expense starts on.
  - `recent` lists the 6 latest transactions, newest first, each with `id`, `name`, `detail`, `details`, `amount` and `kind`. Their texts read exactly as the rows of Android's recent activity widget, for example "Pizza", "Main · Today" and "−8,50 €". `details` has the line under the name for each of `days`, the day written and the 3 after: for an expense of today, "Main · Today", "Main · Yesterday", then its date twice.
- [ ] **After a change.** Add an expense in the app. Within a second `widget.json` changes, and the balance and recent activity widgets on the Home Screen update within a few seconds. Refresh the prices on Investments: `netWorth` changes too.
- [ ] **Balance widget.** Add "Account balance" from the widget gallery in the small and the medium size. Before the app has run, it shows "Open Tasca once". After opening the app, it shows the name and the balance of the account a new expense starts on, the same as an Android widget with no pick. The amount is green when zero or more, red when negative. The background is dark purple with rounded corners. A tap opens Home. With the largest accessibility text (Settings › Accessibility › Display & Text Size › Larger Text), a short amount grows with the text, and a long one shrinks to fit instead of ending in "…", also on an iPhone SE.
- [ ] **Balance widget pick.** Long-press the widget and choose Edit Widget. "Show" lists Total, Net worth, then every account not deleted, in the order of the Android picker. Pick Total: the widget shows "Total", the accounts' cash plus what was invested at cost (the Total on the Accounts tab when there are no investments). Pick Net worth: it shows "Net worth" and the same amount as the Net worth on the Accounts tab. Pick an account: it shows that account. Delete that account in the app: the widget goes back to the default account, as on Android.
- [ ] **Recent activity widget.** Add "Recent activity" in the medium and the large size. Before the app has run, it shows "Open Tasca once"; with no transactions, "No transactions yet". Otherwise the large size lists the 6 latest transactions and the medium one the first 3, newest first, with the same name, detail and amount as Android's widget. Left until after midnight without opening Tasca, a row of the day before reads "Yesterday". Expenses are red, income green and transfers white. A tap on a row opens that transaction in Tasca. A tap on "Recent activity" opens Home.
- [ ] **Breakdown widget.** With investments and their fund data in the app, add "Investment breakdown" in the small and the medium size. The small one shows the Regions donut with the largest part's percent and short name in its hole; the medium one adds a legend with each part's name and percent. The parts, percents and colours are those of Investments › Breakdown, and no amount shows, with Hide amounts on too. Long-press, Edit Widget, "Chart": Sectors and Company size show their donuts. A tap opens Investments › Breakdown with that donut large, also after a force-quit. With no investments it says "No investments yet"; before Update fund data, "Open Tasca and tap Update fund data". Change the colour theme in Settings: the greys of the rest parts follow it.
- [ ] **Net worth widget.** With a few days of points, add "Net worth" in the small and the medium size. Both show "Net worth", the same amount as the Net worth on the Accounts tab, and its line in the colour theme's accent, with the area under it lightly filled. The medium one adds the chart's range on Stats at the top right and a faint rule at the line's bottom and top with a round amount beside each. At the largest accessibility text the figure grows, and where the two amounts no longer fit one above the other they go and the line stays, never upside down or over the figure. Pick 5Y on Stats' Net worth page: the widget shows "5Y", and with less history the line starts partway across. With Hide amounts on, the figure is `**** €`, the amounts beside the rules go, and the line stays. Before the first day is recorded it says "No days recorded yet". A tap opens Stats on its Net worth page, also after a force-quit. On Clear and Tinted Home Screens the line is white.
- [ ] **Quick add widget.** Add it in the small size. The orange + opens the keypad. The purple microphone opens voice entry. A tap between them opens the keypad.
- [ ] **Rolling figures.** With the balance and recent activity widgets on the Home Screen, add an expense in Tasca and go back to the Home Screen. The balance's digits roll to the new amount, and the new transaction slides in at the top of the recent activity widget while the bottom row leaves downwards. After Update fund data with a changed breakdown, the donut's percents roll. With Hide amounts on, a hidden balance stays `**** €` and nothing rolls. With Reduce Motion on (Settings › Accessibility › Motion), the figures and the rows crossfade without moving.
- [ ] **Clear and Tinted Home Screens.** Long-press the Home Screen, Edit › Customize, and pick Clear, then Tinted. Every widget keeps readable figures on glass: the amounts and the donut's percent bright, the labels dimmer. Quick add's + and microphone and the typing widget's paper plane show their symbol on a translucent disc, not a solid white circle. The donut's parts are shades of white that fade in the legend's order, with the grey Other and No data parts faintest, and the legend's dots match them. In both modes, the + and the microphone still open the keypad and voice entry, and a tap on a recent row still opens that transaction.
- [ ] **Type an expense widget and control.** Add "Type an expense" in the medium size, and the control of the same name. A tap on either opens Tasca with the typing sheet up, the field focused and the keyboard showing, also after a force-quit. Typing "3,20 caffè cornetto" shows "3,20 € · Caffè · cornetto" under the field and the category chips. Send closes the sheet, the snackbar says "Saved …", and the widgets update. A tap above the sheet closes it and saves nothing.
- [ ] **Add expense control.** Long-press Control Center, add a control, and find Tasca's "Add expense". Tapping it opens Tasca on the keypad. Also assign it to the Lock Screen and, on an iPhone 15 Pro or later, to the Action button.
- [ ] **Siri shortcuts.** Open the Shortcuts app. Tasca's "Add expense" and "Add by voice" appear without any setup. With Siri in English, "Add an expense in Tasca" opens the keypad and "Dictate an expense in Tasca" opens voice entry. With Siri in Italian, "Aggiungi una spesa con Tasca", "Aggiungi spesa con Tasca" and "Detta una spesa a Tasca" do the same.

### Receipt scanner

The document camera does not work in the simulator; there the scan button says "This iPhone can't scan receipts: type it in" on the keypad.

- [ ] **Camera.** On the iPhone, tap the scan icon on a new expense. iOS asks for the camera with the text "Tasca uses the camera to scan receipts.", then the document camera opens.
- [ ] **Reading.** Scan a supermarket receipt. A spinner shows while the text is read, then the amount, date and shop fill in, and the category when the shop is known. Scan the same receipt on Android: both give the same amount, date and shop.
- [ ] **Cancel.** Open the camera and tap Cancel. The keypad shows again, with nothing changed.

If the total is wrong on every receipt, print the rows from `receiptRows` in `ReceiptCamera.read`. Rows in the wrong order mean the Y flip in `line()` is wrong. Rows split in two mean the heights are not in pixels.

### Voice

- [ ] **Permissions.** The first `tasca://voice` asks for speech recognition, then for the microphone, with the texts from `Info.plist`.
- [ ] **Listening.** A dialog "Listening…" shows `Es. "15 euro pranzo"`, then the words as you speak. Say "3 euro e 50 caffè" and stop talking. After about a second and a half the dialog closes, and the keypad shows 3,50 € in Caffè.
- [ ] **Done and Cancel.** Done uses what was heard so far. Cancel closes the dialog and changes nothing. Saying nothing for 8 seconds closes the dialog and changes nothing.
- [ ] **Refused.** Refuse the speech permission in Settings > Tasca. `tasca://voice` then opens the empty keypad with "Voice needs the microphone and speech recognition: allow them in Settings" over it, and its Settings opens Tasca's page in the Settings app. Do the same with the microphone permission.
- [ ] **Microphone in use.** During a phone or FaceTime call, `tasca://voice` opens the empty keypad with "The microphone is in use, as during a call: try again later", and Tasca stays open.
- [ ] **Recognition fails.** If recognition fails before a word is heard, as it can in Airplane mode on an iPhone that doesn't recognize Italian on its own, the dialog closes and the empty keypad opens with "Voice isn't available right now: type it in".

### Excel import and export

- [ ] **Import.** Put the latest Android export in Files. Settings > Import from Excel opens the Files picker, showing `.xlsx` files. Pick the export. The message reads "Imported … (… already present)". The account balances, the last 12 months' totals and the holdings match the Android app. Importing the same file again adds nothing.
- [ ] **Export.** Settings > Export to Excel prepares the file, then opens the picker to choose a folder. The saved file is named `tasca_<date>.xlsx` and opens in Numbers with every sheet filled, including "Net worth by day" once a point has been taken. The message "Exported … transactions, …" shows only after the file is saved. Tap Cancel in the picker: no message shows.

### Reminder and notifications

- [ ] **Launch prompt.** On a fresh install the reminder is on, so the first launch asks for notifications, once. Refuse: Settings shows Daily reminder still on, with "Notifications are off for Tasca in the iPhone's Settings." and Open Settings under it. Launch again: no second prompt.
- [ ] **Switch.** Turn Daily reminder on in Settings. If notifications are not allowed yet, iOS asks. Refusing leaves the switch on, with the line and Open Settings under it. While it is on, the row shows the time and a tap on it opens the time; while it is off, the row reads "Off", a tap on it does nothing, and the line doesn't show.
- [ ] **Blocked.** With the reminder on, Open Settings opens Tasca's page in Settings › Notifications. If iOS has never had an answer, as when the app was closed while it asked, Open Settings asks again instead, since that page has no switch for notifications until then. Allow notifications there and go back to Tasca: the line has gone, with no restart, and the reminder arrives at its time. Turn them off there again and go back: the line is back, and the switch is still on.
- [ ] **The notification.** For a quick test, tap Settings › Daily reminder and set the time to two minutes from now and lock the phone. The notification "Have you recorded all of today's expenses?" with "Tap to check your day" arrives. Put the time back afterwards.
- [ ] **Tap and action.** A tap on the notification opens Tasca. Long-press it and pick "Add expense": the keypad opens. Repeat both with the app force-quit first: the same screens open.
- [ ] **Pillars in the reminder.** With the four pillars on, Settings › Pillars in the daily reminder on and a pillar out of its range, set the reminder two minutes ahead and lock the phone. One notification arrives at that time. Its text starts with the pillar's line, such as "Liquidity is 400 € under its target", then "Tap to check your day"; with two pillars out, it names both. With at least a month's spending idle, a line such as "7.450 € of cash is idle" comes before "Tap to check your day". Bring the pillar into range, open the app, and set the time two minutes ahead again: one notification, with "Tap to check your day" alone. With Hide amounts on, the line has no amount. In the debugger, `getPendingNotificationRequests` lists `reminder-0` once, at the time picked, whatever the line.
- [ ] **In the foreground.** With Tasca open when the reminder fires, it still shows as a banner, as on Android.
- [ ] **Booked ahead.** With the reminder on, in the debugger, `UNUserNotificationCenter.current().getPendingNotificationRequests` lists `reminder-0` to `reminder-59`, one a day at the reminder's time, from the next to come, and no `reminder`. Only `reminder-0` carries the pillars' line. Leave Tasca unopened past the next reminder: the one after has the usual text. Note whether the unopened reminders pile up in Notification Center, one a day, or replace each other.
- [ ] **Off.** Turn the reminder off. In the debugger, `UNUserNotificationCenter.current().getPendingNotificationRequests` no longer lists any `reminder-` request.

### Fund data from Yahoo

- [ ] **Cookie and crumb.** Hold an ETF, for example `SWDA.MI`. On Investments, tap the Refresh prices icon: the prices update. Then open Breakdown and tap Update fund data: the ETF's sectors and asset mix appear, with its TER of 0.20%. If the prices update but the fund data never comes, put a breakpoint in `httpGet` in `Platform.ios.kt`. The call to `https://fc.yahoo.com` must return a cookie starting with `A3=`, and the next call must send it in its Cookie header. An empty cookie list means `NSHTTPCookie.cookiesWithResponseHeaderFields` did not read the 404 response's headers.

## Likely fixes on an iPhone

The first runs on GitHub's Mac settled the build itself. The `reloadWidgets` closure returns nothing, the framework links, the header names what Swift calls, links that arrive before the Compose UI are followed, the icon is in, and Swift builds without warnings. What is left, from most to least likely to need a change on each side:

### Swift

1. **Italian App Shortcut phrases.** They are in `iosApp/iosApp/it.lproj/AppShortcuts.strings`, keyed by the English phrases with `${applicationName}`. If Xcode reports a phrase mismatch, or Italian Siri does not respond, convert the file to a String Catalog: in Xcode, right-click it and choose "Migrate to String Catalog". Check that `it` appears under Project > Info > Localizations.
2. **Two links in the small quick add widget.** Apple's documentation says `systemSmall` supports several `Link` views next to one `widgetURL`. If both buttons open the keypad, the links were ignored. Then make the widget medium-only, or move the microphone to the control.
3. **The control opening the app.** Apple requires the `OpenIntent` to be built into both the app and the extension. `Common/` is in both targets' source lists. If the control does nothing, check that `TascaLink.swift` shows both targets under Target Membership in Xcode.
4. **App Groups on a free account.** Apple lists App Groups among the capabilities of a free account. If Xcode still refuses `group.app.tasca`, another team probably holds it, and the balance widget shows "Open Tasca once". For an app installed with Sideloadly, see "Install on an iPhone without a Mac".
5. **The balance widget's picker.** `BalanceFigureQuery` reads `widget.json` each time the picker opens. If "Show" lists only Total and Net worth, the extension cannot read the App Group, or the app has not written the file yet. If the widget keeps an old pick after the app deletes that account, check that `BalanceSnapshot.shown` gets the stored id and falls back to `defaultId`.

### Kotlin

1. **Interop names.** The calls to `VNDocumentCameraViewController.supported`, `SFSpeechRecognizer.isAvailable()`, `SFSpeechRecognitionResult.isFinal()` and `AVAudioApplication.requestRecordPermissionWithCompletionHandler` compile against the Kotlin/Native platform libraries, but their behaviour is untested.
2. **Image orientation.** `ReceiptCamera.read` assumes the scanned page comes upright, which the document camera normally does. If the rows come out sideways, pass the image orientation to `VNImageRequestHandler`.
3. **Minimum iOS version.** The framework keeps Kotlin's default minimum iOS version, below the app's 18.0. `AVAudioApplication` needs iOS 17, so the app must stay at 17 or later.
4. **Audio session.** After voice entry the audio session is deactivated. If music from another app does not resume, check the options passed to `setActive` in `Voice`.
