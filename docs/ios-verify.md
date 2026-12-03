# Tasca for iPhone: first day on a Mac

Status: **Built and run in the simulator, not yet on an iPhone.** Everything under `iosApp/` was written on Windows in October 2026, without Xcode. Since December 2026 the workflow `.github/workflows/ios.yml` builds it on GitHub's Mac and tries it in the iOS simulator; "Checks on GitHub's Mac" below lists what that covers. What needs a real iPhone (the camera, the microphone, notifications at 23:00, widgets on the Home Screen, Siri, the control) is still to verify.

This checklist covers the Swift side: the Xcode project, the app shell, the widgets, the control and the Siri shortcuts. The Kotlin side (`shared/src/iosMain`, the Compose UI, the database, the receipt scanner, voice and the reminder code) has its own checklist in `docs/ios-verify-kotlin.md`. Run both.

## What is in iosApp

| Path | Contents |
|---|---|
| `iosApp/project.yml` | XcodeGen spec. It generates `iosApp.xcodeproj`, which git ignores. |
| `iosApp/iosApp/` | App target. `TascaApp.swift`, `Info.plist`, entitlements, `Intents/TascaIntents.swift`, `it.lproj/AppShortcuts.strings`. |
| `iosApp/TascaWidgets/` | Widget extension. The balance widget, the recent activity widget, the quick-add widget and the Add expense control. |
| `iosApp/Common/TascaLink.swift` | Built into both targets. The `tasca://` links and the `OpenTascaIntent` that the control runs. |
| `iosApp/iosApp/Assets.xcassets`, `PrivacyInfo.xcprivacy` | The app icon by albemiglio, and the privacy manifest, both from PR #1. |
| `iosApp/TascaUITests/` | UI tests that follow the links and open the tabs in the simulator. The workflow runs them. |

Decisions:

- **XcodeGen, not a hand-written `project.pbxproj`.** A pbxproj is a long file of cross-referenced IDs that nobody could check without Xcode. One wrong ID and Xcode refuses to open it. The YAML spec is short and readable, and XcodeGen writes a valid project from it. The cost is one extra tool. Change the project in `project.yml`, not in Xcode, because each run of `xcodegen` overwrites the generated project.
- **Deployment target iOS 18.0.** The Add expense control needs iOS 18. The widgets use `containerBackground`, which needs 17. Nothing in the Swift code needs 26. The plan recommends 26 for SpeechAnalyzer and `RecognizeDocumentsRequest`. If the Kotlin side or a later Swift screen uses them, raise `deploymentTarget` in `project.yml`. Because the minimum is 18, the control needs no `@available` guard. If you ever lower the target to 17, the compiler flags `AddExpenseControl` and you wrap it in `if #available(iOS 18.0, *)` in the widget bundle.
- **No `BGAppRefreshTask`.** Posting recurring payments is idempotent and runs at launch and on foreground on the Kotlin side. iOS would not run a background task at 23:00 anyway, only some time after it. The widget does not depend on posting. A background task would add a permitted identifier, the Background fetch mode and a Swift-to-Kotlin call outside the agreed boundary, for no visible change. So `Info.plist` has no `BGTaskSchedulerPermittedIdentifiers` and no `UIBackgroundModes`.
- **Widget timelines hold one entry and never refresh on their own.** The app calls `reloadAllTimelines()` after every change to accounts, transactions, regular payments, holdings or prices, and, since December 2026, fund data too: `ledgerChanges` also watches the fund table for Android's breakdown widgets, so Update fund data rewrites `widget.json` with the same contents. Check that it does no harm. A balance changes only through one of those, so nothing is missed while the app is closed, except a regular payment that falls due: it is posted, and the widget updated, when the app next opens.
- **The balance widget is configured with an App Intent, not in the app.** Android asks what to show in `BalanceWidgetConfig` when the widget is placed and stores the pick in the app's settings. On iOS the pick lives in the widget's own configuration, `BalanceWidgetIntent`, whose `account` parameter offers Total, Net worth, then the accounts from `widget.json`. So the Kotlin side writes every figure, and the widget picks one.
- **The control and the Siri intents open the app, then pass the link to Kotlin.** `OpenURLIntent` is documented for universal links only, and Tasca has a custom scheme. So each intent opens the app (`OpenIntent` for the control, `openAppWhenRun` for Siri) and calls `IosApp.shared.open(url:)` through `TascaRouter`, which the app sets at launch.

## Prerequisites

- [ ] A Mac with Apple silicon on macOS Tahoe 26.2 or later.
- [ ] The Xcode version that Kotlin's compatibility table lists for the repo's Kotlin version. In October 2026 that was Xcode 26.4 for Kotlin 2.4.0 to 2.4.21. Check the table at https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html first. Install the iOS platform and simulator from Xcode > Settings > Components.
- [ ] A JDK 17 or later on the Mac, for Gradle.
- [ ] XcodeGen: `brew install xcodegen`.
- [ ] Your Apple Account added in Xcode > Settings > Accounts. A free account gives a "Personal Team".
- [ ] Your Team ID. In Xcode > Settings > Accounts, select the team. Or find it after the first automatic signing in the generated project's build settings under `DEVELOPMENT_TEAM`.
- [ ] An iPhone on iOS 18 or later, with Developer Mode on (Settings > Privacy & Security > Developer Mode, shown after the first install attempt from Xcode).

## Build and run

1. Clone the repository on the Mac. Run `./gradlew :shared:compileKotlinIosSimulatorArm64` from the repo root once, to confirm the Kotlin side builds before Xcode is involved.
2. Open `iosApp/project.yml`. Set `DEVELOPMENT_TEAM: ""` to your Team ID.
3. Generate the project. From `iosApp/`, run `xcodegen`.
4. Open `iosApp/iosApp.xcodeproj` in Xcode.
5. Check signing. For each of the targets `iosApp` and `TascaWidgets`, open Signing & Capabilities. "Automatically manage signing" is on and the team is yours. If Xcode shows no App Groups capability, click "+ Capability", add App Groups, and tick `group.app.tasca`. Do this for both targets. The entitlements files already list the group. Xcode only needs to register it with your account.
6. Simulator. Pick an iPhone simulator and press Run. The first build runs Gradle and takes several minutes.
7. iPhone. Connect the phone by USB, trust the Mac, pick the phone as the destination, and press Run. On the phone, allow the developer profile in Settings > General > VPN & Device Management if iOS asks.
8. With a free account the app stops opening after 7 days. Run it again from Xcode to renew it.

If step 5 fails with an error that App Groups need a paid team, the widgets cannot read the snapshot on a free account. Note it, remove the App Groups capability from both targets to get the app running, and keep the widget checks for the Developer Program.

## Checks on GitHub's Mac

The repository is public, so GitHub's macOS runners cost nothing. `.github/workflows/ios.yml` runs on every push to `ios-verification`, or by hand from the Actions tab. The artifact `ios-results` of a run holds everything it saved.

| Step | What it proves |
|---|---|
| Kotlin tests on the iOS simulator | `commonTest` passes on Kotlin/Native: regexes, dates, `Money.format` and `widget.json` as on the JVM. |
| Build | The app, the widgets, the control, the Siri intents and the UI tests compile with Xcode 26, signed ad hoc as the simulator allows. |
| Inspect the bundle | Both bundles are iPhone only, the icon is in the app, the Kotlin header names what Swift calls, and `PrivacyInfo.xcprivacy` declares exactly the required-reason APIs the binaries import (`required-reason-apis.txt`). |
| Simulator checks | A fresh install opens on Home and asks for notifications; `Documents` holds the database; after one made-up 8,50 € expense, `widget.json` in the App Group lists it with Android's texts. |
| UI tests | `tasca://add`, `open`, `txn/<id>` and `voice`, with the app open and after it was closed, then each tab and Settings. Screenshots in `ui-tests/`. |
| Render the widgets | The widgets' own views, drawn inside the simulator from that `widget.json`, in `widgets/`. The simulator has no command to put a widget on the Home Screen. |

## Feature checks

Each item is **To verify on a Mac**. Tick it only after you see the expected result on the iPhone. Use the simulator first where it says so.

- [ ] **App launch.** The app opens full screen on the Compose Home screen, with no white bars at the top or bottom. Scrolling is smooth. On the simulator first, then the iPhone.
- [ ] **Data import from the Android Excel export.** Put the latest Android export in Files. Import it in the app. The account balances, the last 12 month totals and the holdings match the Android app. Importing the same file again adds nothing.
- [ ] **`tasca://open`.** In Safari on the iPhone, type `tasca://open` in the address bar and confirm. Tasca opens on Home. In the simulator, `xcrun simctl openurl booted tasca://open` does the same.
- [ ] **`tasca://add`.** Same test. Tasca opens on the keypad for a new expense. Try it with the app closed and with it in the background.
- [ ] **`tasca://voice`.** Same test. Tasca opens and starts voice entry. The first time, iOS asks for microphone and speech permission with the texts from `Info.plist`.
- [ ] **Balance widget.** Add "Account balance" from the widget gallery in the small and the medium size. Before the app has run, it shows "Open Tasca once". After opening the app, it shows the name and the balance of the account a new expense starts on, the same as an Android widget with no pick. The amount is green when zero or more, red when negative. The background is dark purple with rounded corners. A tap opens Home.
- [ ] **Balance widget pick.** Long-press the widget and choose Edit Widget. "Show" lists Total, Net worth, then every account not deleted, in the order of the Android picker. Pick Total: the widget shows "Total", the accounts' cash plus what was invested at cost (the Total on the Accounts tab when there are no investments). Pick Net worth: it shows "Net worth" and the same amount as the Net worth on the Accounts tab. Pick an account: it shows that account. Delete that account in the app: the widget goes back to the default account, as on Android.
- [ ] **Recent activity widget.** Add "Recent activity" in the medium and the large size. Before the app has run, it shows "Open Tasca once"; with no transactions, "No transactions yet". Otherwise the large size lists the 6 latest transactions and the medium one the first 3, newest first, with the same name, detail and amount as Android's widget. Expenses are red, income green and transfers white. A tap on a row opens that transaction in Tasca. A tap on "Recent activity" opens Home.
- [ ] **Quick-add widget.** Add it in the small size. The orange + opens the keypad. The purple microphone opens voice entry. A tap between them opens the keypad.
- [ ] **Add expense control.** Long-press Control Center, add a control, find Tasca's "Add expense". Tapping it opens Tasca on the keypad. Also assign it to the Lock Screen and, on an iPhone 15 Pro or later, the Action button.
- [ ] **Siri shortcuts.** Open the Shortcuts app. Tasca's "Add expense" and "Add by voice" appear without any setup. With Siri in English, "Add an expense in Tasca" opens the keypad and "Dictate an expense in Tasca" opens voice entry. With Siri in Italian, "Aggiungi una spesa con Tasca", "Aggiungi spesa con Tasca" and "Detta una spesa a Tasca" do the same.
- [ ] **Receipt scan.** On a new expense, start the scanner. iOS asks for camera permission with the receipt text. A scanned receipt fills amount, date and shop as on Android. Details in `docs/ios-verify-kotlin.md`.
- [ ] **Voice.** Say "3 euro e 50 caffè". The keypad shows 3,50 euro in Caffè.
- [ ] **23:00 reminder.** Turn the reminder on in Settings and allow notifications. For a quick test, ask the Kotlin side for a debug trigger two minutes ahead, see `docs/ios-verify-kotlin.md`. The notification "Have you recorded all of today's expenses?" arrives. Tapping it opens Home. Its "Add expense" action opens the keypad.
- [ ] **Widget refresh after adding an expense.** With the balance widget on the Home Screen, add an expense in the app and go back to the Home Screen. The amount changes within a few seconds.

## Likely first fixes

Ordered from most to least likely to need a change.

1. **Done: the Kotlin closure type for `reloadWidgets`.** The first real Xcode build, in December 2026, showed that Swift sees `(() -> Void)?`, as the contract says, so the closure in `TascaApp.swift` returns nothing. The same build needed `gradlew` to be executable in git, and `TARGETED_DEVICE_FAMILY` set on each target, because XcodeGen's iOS defaults set "1,2" there.
2. **Framework linking.** `project.yml` sets `FRAMEWORK_SEARCH_PATHS` to `$(SRCROOT)/../shared/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)` and `OTHER_LDFLAGS` to `-framework Shared`, as JetBrains' template does. If the build says "No such module 'Shared'", check that the Run Script phase ran before Compile Sources and that the folder exists after it. If Gradle fails inside Xcode with a sandbox error, confirm `ENABLE_USER_SCRIPT_SANDBOXING` is No and run `./gradlew --stop`.
3. **`IosApp.open` before the Compose UI exists.** On a cold launch from the control or Siri, `perform()` can call `IosApp.shared.open(url:)` before `mainViewController()` has run. The Kotlin side must keep the link and apply it once the UI is up. If a cold launch lands on Home instead of the keypad, this is why.
4. **Italian App Shortcut phrases.** They are in `iosApp/iosApp/it.lproj/AppShortcuts.strings`, keyed by the English phrases with `${applicationName}`. If Xcode reports a phrase mismatch, or Italian Siri does not respond, convert the file to a String Catalog: in Xcode, right-click it and choose "Migrate to String Catalog". Check that `it` appears under Project > Info > Localizations.
5. **Two links in the small quick-add widget.** Apple's documentation says `systemSmall` supports several `Link` views next to one `widgetURL`. If both buttons open the keypad, the links were ignored. Then make the widget medium-only or move the microphone to the control.
6. **The control opening the app.** Apple requires the `OpenIntent` to be built into both the app and the extension. `Common/` is in both target source lists. If the control does nothing, check that `TascaLink.swift` shows both targets under Target Membership in Xcode.
7. **`openAppWhenRun` is deprecated on the iOS 26 SDK.** Expect a warning, not an error. If the target is raised to 26, replace it with `supportedModes`.
8. **App Groups on a free account.** Not confirmed by Apple's documentation, see the plan's risks. If signing refuses it, the balance widget shows "Open Tasca once" forever until the Developer Program.
9. **Done: the app icon.** `iosApp/iosApp/Assets.xcassets/AppIcon.appiconset` holds the pocket with the gold coin, by albemiglio, from PR #1. `icon-1024.png` is the source for every other size, Android's included.
10. **The balance widget's picker.** `BalanceFigureQuery` reads `widget.json` each time the picker opens. If "Show" lists only Total and Net worth, the extension cannot read the App Group, or the app has not written the file yet. If the widget keeps an old pick after the app deletes that account, check that `BalanceSnapshot.shown` gets the stored id and falls back to `defaultId`.
11. **Swift concurrency warnings.** The project uses Swift 5 language mode to keep the static properties and the `TascaRouter` closure free of Swift 6 isolation errors. Warnings about `Sendable` or main-actor isolation are expected and harmless for now.
