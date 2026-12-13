# Tasca

Tasca is an ad-free money app for Android, with an iPhone version on the way. It keeps your accounts, expenses, income, regular payments, budgets and investments in a database on your phone. There is no Tasca account or server, and the app goes online only for prices, exchange rates and fund data.

Tasca is written in Kotlin Multiplatform. Android and iPhone share the data, the logic and the Compose screens. The iPhone app adds a thin Swift shell for its widgets and Siri.

## Screenshots

<!-- Add the release screenshots here, as PNGs in docs/screenshots/. -->

| Home | Accounts | Stats | Investments |
| --- | --- | --- | --- |
| *coming with the release* | *coming with the release* | *coming with the release* | *coming with the release* |

## Features

**Money in and out**
- Accounts with their balances, the Total and the Net worth, and transfers between them. Deleting an account asks where its balance goes.
- Expenses and income with a category and a note. The keypad also works as a calculator, so it takes `12,50+3×2`.
- Home shows the expenses and income of a month, or of a week, a year or all time, by category or as a list of transactions. You can search notes, categories and accounts. Swipe a transaction away to delete it, and Undo brings it back.
- Plan holds your regular payments and monthly budgets. A regular payment is recorded when it falls due: when you open the app, and on Android also at 23:00.
- Stats has two pages, picked at its top, and opens on the one you used last. A third, Pillars, comes with Settings › Four pillars.
- Spending covers a range of months, for all accounts or one: income and expenses, saving rate, how long your cash would last, what each category cost in the month you tap, and a category's history month by month.
- Net worth is a chart of your net worth over time from the daily record: net worth, cash, invested and gain or loss, each turned on or off, over the last year, 5 or 10 years or all of it. A finger along the chart shows each day's figures.
- Pillars sorts your money into Paolo Coletti's four pillars by itself: liquidity, an emergency fund, planned expenses and long-term investments. It starts from your default account for expenses, keeps investment accounts' cash for last, reads what each fund holds, and says why for each one.

**Quick entry**
- Voice entry in Italian, through the phone's speech recognizer.
- Scan a receipt to fill in a new expense.
- A daily reminder asks whether you have recorded the day's expenses, at 23:00 or at the time you pick.

**Investments**
- Stocks and ETFs, found by ISIN, ticker or name. Buy more and Sell record the fee, the gain and the tax on it for you.
- Prices and exchange rates come from Yahoo Finance. They refresh when you open Investments or tap Refresh, and once a day for the net worth record.
- Once a day Tasca records your net worth: the cash not invested, what your investments cost and what they gained or lost. It is stored a few seconds after you first open Tasca that day, or on Android at 23:00 at the latest. A record is never changed later.
- The breakdown shows what your investments are made of: regions, countries, sectors, company sizes, currencies, largest companies, asset mix and fund costs (TER). This data is fetched only when you tap Update fund data. Yahoo gives a fund's asset mix, sectors and TER and a stock's country, sector and size. extraETF gives a fund's countries, sectors, company sizes, currencies and largest companies by its ISIN, and onvista helps find that ISIN.

**Widgets**
- Android: quick add (keypad or voice), type an expense (a line like `3,20 caffè cornetto` becomes an amount, a category and a note), an account's balance (or the Total, or the Net worth), recent activity, donuts for regions, sectors and company sizes, and your net worth with its line over time.
- iPhone: quick add, balance, recent activity, investment breakdown and net worth widgets, an Add expense control, and Siri shortcuts for a new expense and for voice entry.

**Your data**
- Export everything to Excel as a backup: transactions, accounts with their opening balances, categories, regular payments, budgets, goals, investments, the daily net worth record and settings. Import brings back a Tasca backup, or reads expenses, income and transfers from another spreadsheet.
- Edit categories: names, icons and colours.
- Colour themes: Violet, Tasca, Professional, Forest, Graphite, Wallpaper (Android only) and Midnight.
- The app currency sets how amounts are shown. Holdings priced in another currency are converted into it at Yahoo's exchange rate.
- On Android, the phone's backup to Google includes Tasca's data when backup is turned on.

## Install

Tasca is not on Google Play and has no published release yet. To try it, build the APK (see below) and install it:

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

Or copy the APK to the phone, open it there, and allow your file manager to install apps.

On an iPhone without a Mac, a workflow builds an unsigned `Tasca.ipa` on GitHub, and Sideloadly installs it from Windows with a free Apple Account. See "Install on an iPhone without a Mac" in `docs/ios-testing.md`.

## Build

You need JDK 17 or newer and the Android SDK with platform 37. Point Gradle at the SDK with `ANDROID_HOME`, or with `sdk.dir` in a `local.properties` file at the repository root.

```sh
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk, minified
```

Release builds are signed with Tasca's own key, which only the project owner holds. Without it, they are signed with your machine's debug key, and the build warns. "The signing key" in `docs/release.md` explains the key and its rotation from the debug key.

Once a phone runs a release signed with Tasca's key, a debug build no longer installs over it on Android 9 and later: the install fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. It installs only after Tasca is uninstalled, and uninstalling deletes Tasca's data, so export to Excel before any uninstall.

To run the tests:

```sh
./gradlew :shared:jvmTest              # common and screen tests, on the desktop JVM
./gradlew :app:testDebugUnitTest       # Android tests with Robolectric
./gradlew :shared:compileKotlinIosArm64   # the Kotlin code still compiles for iPhone
```

Add `-Pscreenshots=<folder>` to a test task to save PNGs of the screens and widgets it renders.

### iPhone

Building the iPhone app needs a Mac with Xcode. Without one, the iOS workflow (`.github/workflows/ios.yml`) builds it on GitHub's macOS runners. It runs the Kotlin tests in the iOS simulator, builds the app and its widgets, and runs their checks in the simulator. It runs on every pull request that changes the shared code or the iPhone app.

On a Mac, generate the Xcode project from `iosApp/project.yml` with [XcodeGen](https://github.com/yonaskolb/XcodeGen), then follow `docs/ios-testing.md`.

## Project layout

| Path | What it holds |
| --- | --- |
| `shared/` | The code both phones run. `commonMain` holds the Room database (`data`), the logic that needs no platform (`domain`), Excel import and export and market data (`io`), and the Compose screens (`ui`). The platform parts are in `androidMain`, `iosMain`, `jvmAndAndroidMain` and `jvmMain`. |
| `shared/schemas/` | Room's exported database schema, one JSON file per version. |
| `app/` | The Android app: the activity, the home-screen widgets, quick add and the daily reminder. |
| `iosApp/` | The iPhone app: the Swift shell, the widgets, the Add expense control and the Siri shortcuts. `project.yml` generates the Xcode project. |
| `docs/` | `architecture.md` on how the code fits together, `ios-testing.md` on testing the iPhone app, and `release.md` on releasing a version. |

## Credits

The app and notification icons and the Tasca colour theme are by [albemiglio](https://github.com/albemiglio).

## License

Tasca is source-available under the [PolyForm Noncommercial License 1.0.0](LICENSE). You may use, change and share the code for any noncommercial purpose: personal use, study, hobby projects, and use by noncommercial organizations such as charities, schools, public research bodies and government institutions. The license does not allow commercial use. This is not an open-source license, because it limits what the code may be used for.

Anyone you share the code with must also get the license terms, or their URL, and the `Required Notice:` line at the top of [LICENSE](LICENSE).

albemiglio's contributions, which are the app icons, the notification icon, the Tasca colour theme and fixes to the iPhone project, are included under the same license with albemiglio's agreement.
