# Tasca

Tasca is a money app for Android and iPhone, written in Kotlin Multiplatform with a Compose UI that both phones share. This repository is public: never commit personal data, real amounts, email addresses or paths from your own machine.

## Layout

- `shared/`: the code both phones run. `commonMain` holds the Room database (`data`), the logic that needs no platform (`domain`), the Excel import and export and the market data (`io`) and the Compose screens (`ui`). `jvmAndAndroidMain`, `androidMain`, `iosMain` and `jvmMain` hold the platform parts. The `jvm` target exists only so the tests run on the desktop JVM, so an `expect` declaration needs an `actual` in `jvmMain` too.
- `app/`: the Android app: the activity, the home-screen widgets, quick add and the daily reminder.
- `iosApp/`: the Swift shell, the widgets, the control and the Siri shortcuts. `project.yml` generates the Xcode project with xcodegen, and the generated project is not committed: change settings in `project.yml`, never in Xcode.
- `docs/`: guides that are kept in step with the code.
- `plans/`: ignored by git. Plans and working notes go here, never in `docs/`.

## Build and test

Run these from the repository root:

- `./gradlew :shared:jvmTest`: the common tests and the screen tests, on the desktop JVM.
- `./gradlew :app:testDebugUnitTest`: the Android tests (Robolectric): the app UI, the widgets and the icons.
- `./gradlew :shared:compileKotlinIosArm64`: checks that the Kotlin code still compiles for iPhone.
- `./gradlew :app:assembleRelease`: the minified release APK.

Add `-Pscreenshots=<folder>` to either test task to save PNGs of the screens or widgets it renders.

Run one Gradle build at a time. On a machine with little memory, add `-Pkotlin.compiler.execution.strategy=in-process --max-workers=2`, and run `./gradlew --stop` afterwards so the daemons give their memory back.

The iPhone app is checked on GitHub's macOS runners by `.github/workflows/ios.yml`: one job runs the Kotlin tests in the iOS simulator, another builds the app and runs its widget and UI checks in the simulator. It runs on pull requests and on pushes to `main` that touch `shared/`, `iosApp/`, the build files or the workflow's own files, and it can be started by hand.

`.github/workflows/ios-device.yml` runs only when started by hand. It builds an unsigned `Tasca.ipa` for a real iPhone, which Sideloadly signs and installs from Windows (see `docs/ios-testing.md`). It relies on the app's product name `Tasca`, the `TascaWidgets` extension and the two `.entitlements` files.

## Code

- Amounts of money are `Long` cents (`amountCents`, `investedCents`). Write them with `Money.format` or `Money.signed`, which always use the Italian format ("1.234,56 €") whatever the phone's language. Dates and quantities follow the phone's language through `ui/Format.kt`; percents always use a decimal comma.
- Feature flags live in `shared/src/commonMain/kotlin/app/tasca/Features.kt`, one line per whole feature, and changing one means editing that line and rebuilding. A flag is a `var` only so tests can switch it; the app reads it and never assigns it. A feature turned off keeps the data it stored.
- The database is `AppDb` in `shared/src/commonMain/kotlin/app/tasca/data/Ledger.kt`. Room exports every schema version to `shared/schemas/app.tasca.data.AppDb/<version>.json`, and those files are committed. To change a table:
  1. Raise `version` in `@Database`.
  2. Add an `AutoMigration` from the previous version, with an `AutoMigrationSpec` when a column is renamed or deleted.
  3. Build once, so Room writes the new schema file, and commit it.
  4. Add a case to `shared/src/jvmTest/kotlin/app/tasca/UpgradeTest.kt` that opens a database of the previous version and checks its data survives.

  Never edit an exported schema or a migration that has shipped.
- An iOS widget cannot open the database, so `widgetSnapshot` in `shared/src/commonMain/kotlin/app/tasca/ui/WidgetSnapshot.kt` builds a `widget.json` that the app writes to the App Group and the widgets in `iosApp/TascaWidgets/` read. Its keys are a contract between the two sides: change them together, and keep `WidgetSnapshotTest` passing.
- Never rename an Android widget's provider class: widgets already placed on a home screen stop working.
- Common tests use `inMemoryLedger()`, a fresh in-memory database opened the way the app opens its own.

## Language

Everything written in the repository is in English: code, comments, docs, file names, commit messages and pull requests. Two exceptions stay in Italian on purpose. The default category names ("Altro" among them) and the keywords that typed and spoken entries match, both in `shared/src/commonMain/kotlin/app/tasca/data/Defaults.kt`, are data the app matches against, so translating them breaks the matching. Test data that copies what a user types or says stays in its own language too.

## Git

- Work on a branch and open a pull request against `main`. Do not commit to `main` directly.
- Never force-push a branch that has been pushed. To bring in `main`, merge it into the branch.
- A commit's first line is one long, plain sentence that says what changes for the person using the app, or, for a change to the repository alone, what changes in it. No prefixes such as `feat:` or `fix:`. For example: "Keep the chart sheets below the status bar, so dragging one down from inside its list closes it instead of making it shake". A body after a blank line can explain the details.
- A person's co-author trailer uses their GitHub noreply address, never a personal email. For albemiglio: `Co-authored-by: albemiglio <31324800+albemiglio@users.noreply.github.com>`.
- Keep the `Co-Authored-By: Claude … <noreply@anthropic.com>` trailer, but never add a `Claude-Session:` trailer, even when your tooling suggests one.
- A pull request description starts with "What this changes", then says how it was checked: the commands run and their results, and what a review found.
