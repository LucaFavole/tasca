# Changelog

What changed in Tasca, newest first. The layout follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

1.0 and 1.1 were never published as releases. 1.1 is the git tag `v1.1`, and 1.0 is only the version name the code carried before it. 1.2 is the first version published on GitHub. Their dates are the days that code was written.

## Unreleased

### Added
- Stats can sort your money into Paolo Coletti's four pillars by itself, on a Pillars page that Settings › Four pillars adds. It is off at first. ([#58](https://github.com/LucaFavole/tasca/pull/58), [#60](https://github.com/LucaFavole/tasca/pull/60), [#62](https://github.com/LucaFavole/tasca/pull/62), [#63](https://github.com/LucaFavole/tasca/pull/63), [#64](https://github.com/LucaFavole/tasca/pull/64), [#65](https://github.com/LucaFavole/tasca/pull/65), [#66](https://github.com/LucaFavole/tasca/pull/66), [#67](https://github.com/LucaFavole/tasca/pull/67), [#68](https://github.com/LucaFavole/tasca/pull/68))
  - **The pillars:** Liquidity and an emergency fund, 3 and 6 months of your monthly spending; planned expenses, which cover your goals; and long-term, what is left. The monthly spending is the middle of your last 6 well-logged months without rent, plus your rent averaged over the past year's months, so rent paid every few months, or once a year, counts in full. A sale's fees, tax and losses are left out.
  - **Sorted by itself:** your everyday account fills Liquidity first. That is the default account for expenses picked in Settings, else the first account in your list with money. The other accounts follow in the order of your list, and an account that holds investments comes after them. Below zero, such an account is covered by its own investments, not by the other accounts' cash. A money market fund, by its extraETF data, never counts in Liquidity: it fills the emergency fund first, then planned expenses after the cash, and what is left beyond both makes the emergency fund over rather than going anywhere else. Every other investment is long-term. One account can be in several pillars. Account cash is never long-term: beyond the first pillars it is idle.
  - **Kept short:** the summary is the total, a bar of the pillars' shares with its legend, and Targets and choices. Each pillar's card shows its amount against its target, a bar and where it stands; what fills it is a tap away. Where each one counts is one closed row at the foot of the page, which a tap opens.
  - **Account cash:** what fills a pillar says how much of it is in accounts, as a share of the pillar while amounts are hidden.
  - **May be cash:** a fund whose name, or Yahoo's data, says money market but nothing confirms shows as "… may be cash", once however many accounts hold it, with It's cash and It isn't, and counts as long-term until you answer. One whose name says money market while extraETF says it isn't isn't asked about, as extraETF is sure; Where each one counts says why.
  - **Says why:** a tap on a pillar shows what fills it, and Where each one counts, once opened, gives every account and holding its reason, saying so when a call rests only on a name or on no fund data.
  - **Idle cash:** a card of its own, which suggests investing it or keeping it for a goal once it is a month's spending or more.
  - **Goals:** a tap on Planned expenses opens your goals for known costs, such as a car or a wedding: a name, an amount and the month they are needed by. Drag a goal by its handle to put the most important first, or use Move up and Move down with TalkBack or VoiceOver, and mark it done when it is paid. Planned expenses aim at the goals due within 10 years and cover them in order, each in full before the next; the card and the goals say how much of each is covered. A goal due later counts as long-term. With no goals yet, the card offers to add one. Backups carry the goals in a Goals sheet, found by name, so importing the same file again changes nothing. ([#59](https://github.com/LucaFavole/tasca/pull/59), [#64](https://github.com/LucaFavole/tasca/pull/64))
  - **Hide amounts:** the page and what fills a pillar show shares only.
  - **In the daily reminder:** with Settings › Pillars in the daily reminder on, off at first, the reminder starts with a line while a pillar is out of its range, such as "Liquidity is 400 € under its target", and names them when more than one is. Planned expenses say they are under only while their target is an amount you typed; with goals, only when they are over. While only the emergency fund is short and a fund that may be cash could cover what it lacks, the reminder doesn't call it under, since your answer on the page may settle it. A money market fund larger than the emergency fund's target makes it over, and the line says so. Idle cash of a month's spending or more gets a line of its own, such as "7.450 € of cash is idle". With Hide amounts on, the lines have no amount. ([#62](https://github.com/LucaFavole/tasca/pull/62), [#66](https://github.com/LucaFavole/tasca/pull/66), [#67](https://github.com/LucaFavole/tasca/pull/67))
  - **Backup:** the switch, the monthly spending you typed, the targets, the margins and the alerts switch go in the Settings sheet, and come back with a backup on a phone with no data yet. Where you put each account and holding, and whether a fund is cash, go in the Accounts, Investments and Fund details sheets; a restore fills in only those the phone leaves on Auto.
  - **Targets and choices:** a screen, opened from the Pillars page and from Settings under Four pillars, sets the monthly spending the targets use, from your expenses or typed. It also sets each target: Liquidity and the emergency fund in months or an amount, planned expenses as your goals or an amount, each with a margin of 10% unless changed. A target typed as an amount counts before there are 3 months of expenses.
  - **Your choices:** Targets and choices lists where each account and holding counts. A tap puts one in a pillar of your choice, whole, or leaves it out, so it counts nowhere, not even in the total; an account left out takes its investments with it. Account cash can't go in long-term, and only cash above zero goes in a pillar: an account at zero or below keeps its pillar for when it holds money. For a holding you can also say whether its fund is cash. Each one reads Auto or Set by you, with Back to automatic, and Reset to automatic clears every choice and the typed spending, keeping the targets and margins.
  - **In range:** each pillar says whether it is full, in range, under or over its target, without amounts while they are hidden.
- A net worth widget, on Android and iPhone: today's net worth, the figure on the Accounts tab, and its line over the range picked on Stats' net worth chart, 1Y, 5Y, 10Y or All. With less history than the range, the line starts partway across. Small, it is the figure and the line; medium, it adds the range and a faint rule at the line's bottom and top with a round amount beside each. With Hide amounts on, the figure is `**** €`, the amounts beside the rules go and the line stays. Before the first day is recorded, it says so. It never fetches: a new day's record, an import, or a change of range, theme or Hide amounts redraws it. A tap opens Stats on its Net worth page. ([#54](https://github.com/LucaFavole/tasca/pull/54))
- Stats has a chart of your net worth over time, drawn from the daily record, on its Net worth page, with ranges of its own. ([#51](https://github.com/LucaFavole/tasca/pull/51))
  - **Lines:** net worth, cash, invested and gain or loss. Chips under the chart, in each line's colour, turn them on and off. Only net worth is on at first, and the last line on stays on. The colours differ from each other in every colour theme, and a zero line shows when the gain turns into a loss or back.
  - **Ranges:** the last 1, 5 or 10 years, or all of it, which is where it starts.
  - **Remembered:** the lines and the range stay the same the next time you open Tasca.
  - **Scrubbing:** a finger along the chart shows each day's date and the figures of the lines that are on, with a light tap at each new month, and a tap holds a day until the next tap. A day with no record shows the one before.
  - **Hide amounts:** the lines stay, and no amount shows or is read aloud.
  - **Motion:** on a new range or a line turned on or off, the lines ease to their new place, as Stats' bars do, and change at once with "Remove animations" on Android or Reduce Motion on iPhone.
  - **Empty:** before the first day is recorded, the card says when the chart starts.
- Tasca keeps a daily record of your net worth: the cash not invested, what your investments cost and what they gained or lost, so that a chart can later show how it moves. ([#50](https://github.com/LucaFavole/tasca/pull/50))
  - **When:** the first time you open Tasca each day. A few seconds after the app opens, with no spinner, it fetches today's prices from Yahoo, then stores the record. A holding Yahoo has no price for counts at its last price, or at cost.
  - **If there is no connection:** it stores nothing and tries again on a later open, at most three times a day and an hour apart. The third try stores the record with the last prices.
  - **Android:** if the day has no record yet, the 23:00 job tries a price update first, and uses the last prices only if that fails, so there is a record every day. On iPhone, a day you don't open Tasca has none.
  - **Never rewritten:** a record doesn't change afterwards, not even for an expense dated in the past.
  - **Nothing to record:** before there is anything in Tasca, nothing is recorded.
  - **Excel:** the backup carries the records in a new sheet, "Net worth by day". A file with only that sheet imports too, without reporting the missing transactions.
- From the 1st of each month, Home shows a card about the month just ended until you close it: how your spending, without rent and losses on sales, compared with a usual month (the middle of 6 recent months), and where most of it went. A month 15% or more under a usual one gets a short burst of confetti, once; a month that went up gets no figure and no colour. With Hide amounts on, it shows only percents and category names. A tap shows that month's categories. Settings › Month recap turns it off and picks the rent category, which starts as the one called Casa, Affitto or Rent. With "Remove animations" on Android or Reduce Motion on iPhone there is no confetti. When Tasca comes back after the month has changed, Home moves from the old month to the new one; a period picked by hand stays. ([#48](https://github.com/LucaFavole/tasca/pull/48))
- Empty screens show a small drawing in the colour theme's colours, built on the app icon's pocket and coin, instead of a grey line: Home with nothing in its period, in the categories or the list; Home's list when a search or a category picked from the donut matches nothing; Investments with nothing held; and Plan's regular payments and budgets. In the first one after Tasca starts the coin drops into place with a small bounce, then nothing moves, and later ones show it already in place; with "Remove animations" on Android or Reduce Motion on iPhone the coin is always simply there. It shows only once the data has loaded, never for a moment before it. A period with nothing in it, of any length and in either view, offers "Add an expense" ("Add income" while Home shows income), and a search or a category with no match offers "Search all time" unless the period is already All. Clearing or closing the search afterwards gives Home back the period it had before, unless another was picked meanwhile. ([#46](https://github.com/LucaFavole/tasca/pull/46))
- iPhone: an Investment breakdown widget shows the Regions, Sectors or Company size donut, as Android's breakdown widgets do: percents only, with a legend in the medium size. A tap opens Investments › Breakdown with that donut large.
- On iPhone, "Type an expense" saves a line like "3,20 caffè cornetto" without opening Tasca, from Siri ("Scrivi una spesa con Tasca"), the Shortcuts app, Spotlight or the Action button. It reads the line as Android's typing widget does and says what it saved. When it isn't sure of the category, it asks among its suggestions and Altro. It works only once the iPhone is unlocked.
- On iPhone, a "Type an expense" widget and control open Tasca on the typing sheet, with the keyboard up, the line that says what Send will save and the category suggestions, the same sheet as Android's typing widget.

### Changed
- Before you confirm, Buy more shows the shares as Tasca reads them and the total the purchase takes from the account's cash, fee included, such as "1.125 shares · Total 110.701,00 €". Shares Tasca reads otherwise than you meant, such as "1.125" typed on a number pad with only a dot, which is 1125, show at once. ([#81](https://github.com/LucaFavole/tasca/pull/81))
- At the largest text sizes, from 150 %, the keypad's keys fold away while the form above them scrolls down, so the categories get the room, on a transaction and on a regular payment. Save stays, and a tap on the amount or scrolling back to the top brings the keys back. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- The keypad's note is a field named "Note", or "Name" on a regular payment, instead of a heading above it. A new category's name, a holding's Shares and Average buy price, the symbol search and a budget's Amount are named the same way, so TalkBack and VoiceOver still name a field once it holds text. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- Stats' Net worth chart has no title of its own, which repeated the page's tab. ([#69](https://github.com/LucaFavole/tasca/pull/69))
- Stats is now two pages, Spending and Net worth, picked at its top as Investments picks Holdings or Breakdown, and it opens on the page last used. The account picker and 3M, 6M, 1Y and Custom are on Spending, the only page they apply to; Net worth shows the chart alone, of all accounts, with its own ranges. A tap changes page and a swipe doesn't, so that it never fights the chart's finger or the iPhone's swipe back. Each page stays where it was scrolled to while the other shows. ([#57](https://github.com/LucaFavole/tasca/pull/57))
- The Android APK is signed with Tasca's own key, instead of the debug key of the computer that built it. It still installs over the Tasca already on the phone and keeps its data. From Android 9, the phone moves to the new key; Android 8 keeps the old one. ([#56](https://github.com/LucaFavole/tasca/pull/56))
- The month recap is now a full-screen recap instead of a card at the top of Home. The first time Tasca opens on or after the 1st, last month's recap covers Home, and you swipe or tap through its pages, each only when it has data:
  - **"<Month> is done":** spending against a usual month, as before, rent and losses on sales left out, with confetti when it went well.
  - **Where it went:** the top 5 categories with their amounts, and the categories that went up and down the most against their own usual month.
  - **Earned, spent, saved:** the savings rate, large, a bar of spent and saved, and the three figures.
  - **Net worth:** the change over the month, the month's line, cash and invested at its end, and the gain or loss.
  - **Also in <Month>:** the biggest expense, rent left out, and the days without spending, on a small grid of the month.

  The X, Back, a swipe down or Done closes it, and it doesn't open again for that month; on iPhone, where Back is the swipe from the left edge, that swipe does nothing on it. It never opens beneath what a widget, a link or a quick add opened Tasca for, but waits until Tasca next comes back by itself. Settings › Month recap › "Show last month's recap" opens it again. A screen reader hears each page's number and title, and has "Next page" and "Previous page". ([#55](https://github.com/LucaFavole/tasca/pull/55)) With Hide amounts on it shows percents and names only. With "Remove animations" on Android or Reduce Motion on iPhone there is no confetti and the pages change at once. At large text each page scrolls.
- The net worth chart's 5Y and 10Y ranges can always be picked, also while the record is shorter: the chart spans the whole five or ten years, the line starts on the first day recorded with nothing before it, and the dates and the scale follow the range. Over two years, the dates under the chart are the years alone, evenly spaced. ([#53](https://github.com/LucaFavole/tasca/pull/53))
- Importing a "Net worth by day" sheet replaces a recorded day with the file's figures for it, so that a corrected history can be loaded. Days not in the file stay as they are, and nothing is deleted. A backup exported by Tasca carries the figures the phone recorded, so importing it again changes nothing. The import says how many days it added, replaced and found unchanged. ([#52](https://github.com/LucaFavole/tasca/pull/52))
- In the bar at the foot, the selected tab's pill slides to the tab you pick instead of fading, and that tab's screen comes in from the side its tab is on. Nothing slides with "Remove animations" on Android or Reduce Motion on iPhone. ([#43](https://github.com/LucaFavole/tasca/pull/43))
- On iPhone, the balance widget's digits roll to the new amount when the app updates it, the breakdown widget's percents do the same, and a new transaction slides in at the top of the recent activity widget. A hidden amount stays `**** €` and never rolls, and with Reduce Motion on they crossfade instead. On a Clear or Tinted Home Screen, quick add's and the typing widget's buttons keep their symbol on a translucent disc instead of turning into solid white circles, and the donut's parts are shades of white that fade in the legend's order, with the grey Other and No data parts faintest, instead of one white ring. ([#45](https://github.com/LucaFavole/tasca/pull/45))

### Fixed
- An Excel file edited by hand imports more carefully. A negative amount on the Expenses, Income or Transfers sheet is reported instead of turning positive. Shares written as text, such as "12,5", are read, and shares that can't be read are reported instead of the row vanishing. A date typed as 20261009 is 9 October 2026, and a date past 2999 is reported. A transfer whose two accounts turn out to be the same one is left out instead of stopping the whole import. ([#86](https://github.com/LucaFavole/tasca/pull/86))
- A regular expense or income in an imported file that names a To account no longer stops every regular payment from being recorded, and Tasca from opening, each time it is due. ([#86](https://github.com/LucaFavole/tasca/pull/86))
- A holding with an absurd number of shares no longer turns the net worth and the other totals negative. ([#86](https://github.com/LucaFavole/tasca/pull/86))
- On iPhone, the Recent activity widget's "Today" turns into "Yesterday" at midnight, and then into the date, without opening Tasca, instead of staying until the app is next opened. ([#85](https://github.com/LucaFavole/tasca/pull/85))
- On iPhone, the daily reminder's line about the pillars shows only on the next reminder, instead of repeating every day as it was until Tasca was opened again. The reminder is booked for the next 60 days each time Tasca opens, so it stops if Tasca isn't opened for that long. ([#85](https://github.com/LucaFavole/tasca/pull/85))
- A new currency picked in Settings shows on the widgets at once, on Android and on iPhone, instead of after the next change or, on Android, at 23:00. ([#85](https://github.com/LucaFavole/tasca/pull/85))
- On Android, the daily reminder comes at the time you picked even while the phone sleeps, instead of up to hours late, and after a change of time zone it comes at that time on the new clock. A restart of the phone books it again, and a reminder held past its time still comes that day. Unless you allow Tasca exact alarms, which Android 14 and later don't by default, Android may still hold it for up to about an hour: Settings then says so under Daily reminder, with Allow exact time. ([#83](https://github.com/LucaFavole/tasca/pull/83))
- Buy and Sell refuse a trade worth more than 999.999.999 €, the largest amount Tasca reads, and the investment editor refuses such shares and price, instead of showing a negative total or storing an amount invested that overflows. ([#82](https://github.com/LucaFavole/tasca/pull/82))
- TalkBack and VoiceOver name each colour and icon of the category and account pickers, such as "Coral" or "Shopping cart", and say which colour, icon, colour theme and keypad category is picked. ([#82](https://github.com/LucaFavole/tasca/pull/82))
- A count of one reads in the singular: the import message says "New: 1 account, 1 category" and "1 account already in use kept its current balance and investments", deleting a category with one transaction says "1 transaction uses it. Move it to:", and a pillar's one-month target says "1 month". ([#82](https://github.com/LucaFavole/tasca/pull/82))
- Voice entry reads more amounts as they are said: "3 euro e 5" is 3,05 €, "1.200 euro e 50" is 1.200,50 €, "8 e 50 euro" is 8,50 €, "3 euro 50" and "3€50" are 3,50 €, and "80 centesimi" is 0,80 €. The number said with "euro" is the amount, so "2 pizze 18 euro" is 18 € with "2 pizze" as its note, and "entrata museo 12 euro" is an expense, no longer income. ([#80](https://github.com/LucaFavole/tasca/pull/80))
- A backup now carries the rent category picked in Settings › Month recap and the default accounts for expenses and income, and restoring it on a phone with no data yet sets them again. ([#80](https://github.com/LucaFavole/tasca/pull/80))
- A receipt scan that fails says why above the keypad, instead of nothing: the receipt couldn't be read, on Android the text reader is still downloading or the scanner isn't available, or the iPhone can't scan. On Android the text reader now downloads with the app, instead of at the first scan. ([#80](https://github.com/LucaFavole/tasca/pull/80))
- Voice entry that can't listen opens the keypad with a line saying why, instead of an empty keypad or nothing. On iPhone that is a refused permission, with Settings to allow it, the microphone in use, as during a call, or voice not being available; on Android, no speech recognizer or the recognizer failing. ([#80](https://github.com/LucaFavole/tasca/pull/80))
- On iPhone, voice entry started while a call holds the microphone no longer closes Tasca. ([#80](https://github.com/LucaFavole/tasca/pull/80))
- With the keyboard up, Save sits right on it on a transaction, a regular payment and an investment, instead of leaving the navigation bar's height between them; with the keyboard closed, Save sits lower by that height. On iPhone the screen no longer moves up as a whole when a field near the keyboard is tapped, so the top bar stays below the status bar. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- On Android, turning the phone, or Android closing Tasca in the background, no longer loses what was typed in the account, goal, category, currency and budget dialogs, a regular payment, or a purchase or sale. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- A category's name that another category of its kind already has is now said in its dialog, which stays open, also when adding one from the keypad. Deleting the only category of its kind, or closing the only account that holds investments, says what to do first. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- At large text, Default accounts, Delete category and Buy and Sell scroll, so their last line can always be reached, and a sale's Fee and Tax on gain % go one under the other. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- With Hide amounts on, Accounts also hides the default account's investments. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- A transaction opened on an account far along the row of account chips shows that chip, and picking a chip cut off at the edge moves the row only as far as needed. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- Home shows all its transactions again when the category it was narrowed to is deleted or everything is erased. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- Categories of your own called Commissioni, Tasse or Minusvalenze stay part of your spending. Trades now book their fees, tax and losses into categories marked for them, made as "Commissioni investimenti" and so on when your name is taken, and the pillars and the month recap leave out only those. A category's edit dialog says what trades book into it, and backups carry the mark in a Trade column of the Categories sheet. ([#76](https://github.com/LucaFavole/tasca/pull/76))
- Restoring a backup made before a merge of accounts or a category delete no longer adds those transactions twice. ([#76](https://github.com/LucaFavole/tasca/pull/76))
- A regular payment moved to an earlier day no longer skips a payment: monthly from the 5th, paid for October and moved to the 1st, it next pays on 1 November. A new frequency starts after the last payment's period, so a yearly payment switched to monthly doesn't post the months in between. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- Saving a regular payment no longer posts again a payment Tasca posted while its screen was open. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- On Android, payments due today post when Tasca comes back to the front, not only at a fresh start or at 23:00, and that day's net worth record includes them. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- Shares, prices, a sale's tax rate and a fund's TER read numbers as amounts do, with any number of decimals: "2.150" is 2.150, no longer 2,15. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- Correcting only a holding's number of shares, as after a split, keeps what was paid and shows the new average price, instead of changing it silently on Save. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- Budgets count spending from every account, not only the one picked on Home or Stats, and move on to the new month. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- Stats moves on to the new month: a preset range such as the last 6 months, and the month picked, move on, while a range picked by hand stays. ([#74](https://github.com/LucaFavole/tasca/pull/74))
- Refusing notifications no longer turns the daily reminder off by itself, on Android and on iPhone: its switch stays as you set it. While the phone's settings block notifications, also after they were once allowed, Settings › Daily reminder says "Notifications are off for Tasca in the phone's settings." ("in the iPhone's Settings" on iPhone), with Open Settings, which opens Tasca's notification settings: on Android the reminder's own page when only it is blocked, and on iPhone the question again when iOS never had an answer. Once you allow them there and come back, the line goes, with no restart. On Android, notifications turned off for Tasca in the phone's settings, or the reminder's own channel blocked there, now count as blocked on every Android version. Before, only a refused permission did, from Android 13, and otherwise the reminder looked on but never came. ([#72](https://github.com/LucaFavole/tasca/pull/72))
- The foot of Settings shows Tasca's version, such as 1.2.4, read from the app itself, instead of "Tasca 1.0". ([#72](https://github.com/LucaFavole/tasca/pull/72))
- An amount typed with a dot for thousands, such as "5.000", is now 5.000 € in an account's balance, a budget, a goal and a trade's fee, as on the keypad, instead of 5 €. "1.234,56" and "12,5" keep their cents, a pasted "1.234,56 €" or "5 000" reads too, and a balance can be below zero, with a ± key beside it for the iPhone's keypad, which has no minus. "12,345" isn't taken for twelve thousand: like anything else that isn't an amount, it is said under the field and can't be saved. An Excel import reads amounts written as text the same way, lists a row of the Accounts, Investments or Budgets sheet whose amount it can't read among the problems, and takes a value of a billion or more for a row it can't read rather than crashing. ([#70](https://github.com/LucaFavole/tasca/pull/70))
- Restoring a backup no longer fails when it holds an account with no transactions, such as one with only an opening balance. ([#50](https://github.com/LucaFavole/tasca/pull/50))
- At large text, the keypad no longer cuts off its digits or Save's word, for a transaction and a regular payment: each digit shows whole in its key, which grows taller only if the digit needs more than its usual 44 dp, and Save grows with its word. A date or repeat chip that doesn't fit beside the others moves to the next line instead of breaking its word, as in "Pic-k" or "Ye-arly". ([#49](https://github.com/LucaFavole/tasca/pull/49))
- At very large text, the Expense, Income and Transfer buttons of a transaction or a regular payment keep their word on one line, shrinking it if they must, instead of breaking it as "Expens-e", and the selected one keeps its check mark and word inside the button. ([#44](https://github.com/LucaFavole/tasca/pull/44))
- On iPhone, at the accessibility text sizes, a long balance in the small balance widget no longer ends in "…": it shrinks to fit, also on an iPhone SE, while a short one still grows with the text. ([#45](https://github.com/LucaFavole/tasca/pull/45))

### Docs, CI and code
- The desktop screen tests keep their settings in memory, so a settings file that Windows still holds open no longer fails a test now and then. ([#84](https://github.com/LucaFavole/tasca/pull/84))
- The iPhone workflow checks New transaction with the keyboard up: the top bar stays put and Save sits just above the keyboard. Its cold voice-link step no longer fails now and then, and a failed run keeps its screenshots, which a quote in an attachment's name used to lose. ([#77](https://github.com/LucaFavole/tasca/pull/77))
- A second iPhone workflow, the full check, started by hand: it builds once, then tries in the simulator what a simulator allows of the checks made on a real iPhone, and lists every item on the run's page. Its first part is a spike of the widget gallery, Control Center, the reminder's notification, a virtual microphone, Spotlight, Siri, Reduce Motion and the Files app. The light check's UI tests now share their helpers with it. ([#71](https://github.com/LucaFavole/tasca/pull/71))
- The full check imports made-up demo data, two years of invented money up to the day of the run, through the Files app, twice, and sees last month's recap open by itself. The same file, for trying Tasca on a phone that must never hold real data, comes from `./gradlew :shared:jvmTest --tests app.tasca.DemoBackupTest -Pscreenshots=<folder>`. ([#75](https://github.com/LucaFavole/tasca/pull/75))
- The iPhone workflow also runs when any Gradle script changes, `app/build.gradle.kts` among them, or the `gradlew` script, as each of them is part of the build that compiles the iPhone's Kotlin. ([#69](https://github.com/LucaFavole/tasca/pull/69))
- The iPhone workflow waits for the app to write `widget.json`, up to 90 seconds, before checking it, instead of a fixed 12 seconds that a slow macOS runner could miss.
- A workflow started by hand, iOS .ipa, builds an unsigned `Tasca.ipa` for a real iPhone, and `docs/ios-testing.md` explains how to install it from Windows with Sideloadly and a free Apple Account, without a Mac. ([#47](https://github.com/LucaFavole/tasca/pull/47))

## 1.2.4 - 2026-12-07

### Fixed
- On the keypad, a long amount or the phone's large text no longer cuts the amount off: it gets smaller to fit, for a transaction and for a regular payment. ([#38](https://github.com/LucaFavole/tasca/pull/38))

### Changed
- The amount you type on the keypad shows its cents and the currency sign smaller than its euros, like a price tag, and pops lightly at each key. It doesn't move with "Remove animations" on Android or Reduce Motion on iPhone. ([#38](https://github.com/LucaFavole/tasca/pull/38))
- "Deleted · Undo" leaves after about 4 seconds instead of 10, and one swipe no longer shows it twice in a row now and then. ([#36](https://github.com/LucaFavole/tasca/pull/36))

### Added
- The app can be felt: a light tap under each key of the keypad, a confirmation when a transaction or a regular payment is saved, a refusal while the reason shakes once when Save can't go ahead, and a light tick when you change Expenses and Income, the period, a range or a month in Stats, or swipe a row away. Settings › Vibration turns all of it off, and the phone's own switch for touch feedback silences it too. ([#36](https://github.com/LucaFavole/tasca/pull/36))
- A transaction you just added slides into Home's list and glows once in its category's colour, so you see where it landed. ([#36](https://github.com/LucaFavole/tasca/pull/36))
- Charts move to new values instead of jumping: the slices of Home's and the investments' donuts, the bars of Stats and of a category's history, the pace bar and the share bars, in under half a second. ([#36](https://github.com/LucaFavole/tasca/pull/36))
- When a balance or a total changes, only the digits that differ roll to their new value, on Home, Accounts and Investments. A hidden amount stays `**** €` and never moves. ([#36](https://github.com/LucaFavole/tasca/pull/36))
- None of this moves while the screen is left alone, and with "Remove animations" on Android or Reduce Motion on iPhone everything changes at once. ([#36](https://github.com/LucaFavole/tasca/pull/36))

## 1.2.3 - 2026-12-07

### Added
- Settings › Daily reminder shows when the reminder arrives, and a tap on it picks another time, on Android and on iPhone. It stays at 23:00 until you change it, and its switch still turns it off. Regular payments are still recorded at 23:00 on Android, whatever time the reminder has.

## 1.2.2 - 2026-12-06

### Changed
- In the typing widget, a word in your comment that happens to name a category ("cena famiglia", "aperitivo vicino casa") no longer takes over the expense unless your history agrees, and the whole comment is kept as the note. A comment that names nothing goes to the category your history makes likeliest instead of Altro, and the suggestions learn a little more boldly from your past expenses.
- Category suggestions are more accurate: a second small model that learns from every expense you save now works alongside the old one. The suggestions update instantly after each save, edit or delete instead of being rebuilt, and an expense is pre-selected only when the guess is very likely right.

## 1.2.1 - 2026-12-05

### Changed
- With Hide amounts on, the only balance that stays visible is your default expense account's, the one picked in Settings or else Main. Home's balance at the top is `**** €` while it shows the Total or another account, Accounts shows that account's row and hides the others, and the balance widget does the same on Android and on iPhone.

## 1.2 - 2026-12-05

### Added
- Category suggestions learnt from your own expenses: up to three chips on the keypad and under the typing widget's field, with the category picked for you only when a note almost always went to it. They start after about 30 expenses, and a category you tap or name always wins. ([#24](https://github.com/LucaFavole/tasca/pull/24), [#25](https://github.com/LucaFavole/tasca/pull/25))
- Hide amounts: an eye beside Settings on Home, Accounts and Investments, and a switch in Settings, show `**** €` in place of what you have and what you earn: the Net worth and every balance on Accounts, the month's expenses and income on Home, and on Investments every value, gain and number of shares. Home's balance at the top, single transactions, budgets, regular payments and Stats stay visible. Signs, colours and percents stay, the investment breakdown shows percents only, and a screen reader says "Amount hidden". A screen you open to change something, such as the keypad or a holding, still shows its amounts. The choice is kept when the app closes. The balance widget hides its amount with the app, on Android and on iPhone.
- A home-screen widget to type an expense. A line like `3,20 caffè cornetto` becomes an amount, a category and a note, with Altro when no category fits, and it is saved at once on the default expense account. A line with two plain numbers and no € saves nothing. ([#2](https://github.com/LucaFavole/tasca/pull/2))
- The Tasca colour theme by albemiglio: brass on paper in light mode, brass on denim in dark mode. Violet stays the default. ([#5](https://github.com/LucaFavole/tasca/pull/5))

### Changed
- Stats can be explored: tapping a month in the income and expenses chart shows what was earned, spent and saved in it and what each category cost, beside what that category costs in a usual month. Tapping a category opens its history month by month and the transactions of the month picked there. At large text sizes the ranges go on a line of their own, so the account picker stays in view. ([#19](https://github.com/LucaFavole/tasca/pull/19)) The list of what each category weighs against income is gone.
- In light mode, income green, expense red, error messages and the red Delete buttons are darker, so they are easier to read on the background, on cards and on dialogs. The Android widgets use the darker colours too. Dark mode and the iPhone widgets are unchanged. ([#20](https://github.com/LucaFavole/tasca/pull/20))
- Investments has its own tab in place of Plan, and the investment charts are only there. Plan opens from Home, and Stats shows only spending. Accounts shows each account's cash beside its investments, and once you own investments its headline figure is the Net worth, with the cash and the investments under it.
- Home shows the total as large as Accounts does, and the month's expenses and income larger too. Each figure stays on one line and shrinks for a long amount or large text. ([#5](https://github.com/LucaFavole/tasca/pull/5))
- Faster screens ([#3](https://github.com/LucaFavole/tasca/pull/3)):
  - screens and tabs fade in 250 ms instead of 700 ms, including the keypad opened from a widget;
  - Home's lists do less work per row;
  - number and date formatters are built once per thread instead of for every amount;
  - a baseline profile lets the phone compile Tasca's own screens ahead of time.
- Voice entry reads amounts the way the typing widget does, and three-letter keywords such as "car" or "bar" match only whole words. ([#2](https://github.com/LucaFavole/tasca/pull/2))
- The Android icon is albemiglio's pocket and coin, with a themed layer for Android 13 and later ([#4](https://github.com/LucaFavole/tasca/pull/4)). The reminder's status-bar icon is the same pocket and coin, as one flat white shape ([#6](https://github.com/LucaFavole/tasca/pull/6)).
- The widget picker describes the regions, sectors and company size widgets as "as in Investments › Breakdown". ([#11](https://github.com/LucaFavole/tasca/pull/11))- The tab bar floats on a rounded pill clear of the screen's edges, with the selected tab on a pill of its own, and the screens scroll on behind it. Its labels stay on one line at large text sizes. ([#17](https://github.com/LucaFavole/tasca/pull/17))

### Fixed
- At large text sizes, an account's name on Investments no longer breaks one letter per line, and its total stays on one line. On Investments and Accounts, a pair of figures that doesn't fit beside the account's name goes one above the other instead of breaking a word. ([#18](https://github.com/LucaFavole/tasca/pull/18))
- A chart sheet dragged down from inside its list closes, instead of shaking. ([#3](https://github.com/LucaFavole/tasca/pull/3))
- The short day-and-month dates follow the phone's language when it changes, as the other dates already did. ([#3](https://github.com/LucaFavole/tasca/pull/3))
- iPhone: amounts kept their thousands separator, `1.234,56 €`, on iOS 18.4 and later. ([#7](https://github.com/LucaFavole/tasca/pull/7))

### iPhone app (not released yet)
- albemiglio's app icon, a privacy manifest, and the export-compliance key that says the app uses no non-exempt encryption. ([#7](https://github.com/LucaFavole/tasca/pull/7))

### Docs, CI and code
- Tasca has a license: the PolyForm Noncommercial License 1.0.0, in `LICENSE`. Anyone may use, change and share the code for noncommercial purposes; commercial use is not allowed. albemiglio's contributions are included with albemiglio's agreement. ([#16](https://github.com/LucaFavole/tasca/pull/16))
- A GitHub Actions workflow builds the iPhone app on macOS runners for every pull request and push to `main` that touches the shared code or the iPhone app. It runs the Kotlin tests in the iOS simulator, builds the app, widgets, control and Siri intents, checks the privacy manifest and `widget.json`, runs UI tests for each tab and each `tasca://` link, and draws the widgets. Xcode can now run Gradle, and the app builds with Xcode 26, with two build fixes from albemiglio. ([#7](https://github.com/LucaFavole/tasca/pull/7))
- The investment breakdown can be switched off with one line in `Features.kt`. When it is off, no fund data is fetched, and the investment widgets say "Not available".
- Plans moved out of the repository into a git-ignored `plans/` folder ([#8](https://github.com/LucaFavole/tasca/pull/8)). A README ([#10](https://github.com/LucaFavole/tasca/pull/10)), `docs/architecture.md` ([#12](https://github.com/LucaFavole/tasca/pull/12)) and `docs/release.md` ([#14](https://github.com/LucaFavole/tasca/pull/14)) were added, and the two iPhone testing guides became one, `docs/ios-testing.md` ([#15](https://github.com/LucaFavole/tasca/pull/15)).
- `CLAUDE.md` gives coding agents the project's rules: how to build and test, feature flags, database changes, the `widget.json` contract, English everywhere, and how commits and pull requests are made. ([#9](https://github.com/LucaFavole/tasca/pull/9))

## 1.1 - 2026-12-02

### Added
- **Investment breakdown:** what your investments are made of, in donut charts on Stats and on Investments.
  - Regions, countries, sectors, company sizes, currencies, largest companies, asset mix and fund costs (TER).
  - Tap a region, sector or company size to see its countries and the holdings behind it, worked out to the cent. Tap a donut to see it large, with every part named.
  - Fund data comes from Yahoo Finance and from extraETF by ISIN. It is fetched only when you tap Update fund data, and a failed or partial answer never wipes what is stored.
  - Tasca finds a fund's ISIN through onvista and checks it against extraETF's fund name. You can type an ISIN, reject a wrong match, or clear one.
  - A fund's edit screen takes its ISIN and TER.
  - Needs attention lists the funds that have no ISIN or no TER.
- Home-screen widgets with a donut for regions, sectors and company sizes. Tapping one opens that donut large.
- **Widgets and quick entry:**
  - a quick add widget, with + for the keypad and a microphone for voice entry;
  - a balance widget that shows an account picked when it is placed, the Total or the Net worth;
  - a recent activity widget, where tapping a transaction opens it.
- A daily job at 23:00 records the regular payments due that day and reminds you to log the day's expenses.
- Scan a receipt to fill in a new expense. Tasca scores every amount on the receipt instead of trusting the first total.
- Colour themes in Settings: Violet, Professional, Forest, Graphite, Wallpaper and Midnight. The widgets follow the theme.
- The Excel export also backs up regular payments, categories, budgets, settings and each fund's details.
- Deleting an account asks where its balance goes.
- The iPhone version, not released yet: the same Kotlin code and Compose screens, a Swift shell, the balance, recent activity and quick add widgets, an Add expense control and Siri shortcuts.

### Changed
- Activity merged into Home, with a switch between categories and transactions. Swipe a transaction to delete it, and Back steps out of Home's filters.
- New expenses and income start on a default account, set in Settings.
- Settings can be reached from every tab.
- Category names are shown in full.
- The code moved into a Kotlin Multiplatform module, with Room for Kotlin Multiplatform and settings in DataStore. Android keeps its own SQLite, so existing data opens as before.

### Fixed
- A new transaction's draft survives rotation and the app being closed in the background.
- Deleting a category says what it removes, and the budget hint is right.
- Johannesburg and Tel Aviv stocks are priced in rand and shekels, as London's already were in pounds.
- A holding's cost is kept when only its account or share count is corrected.

## 1.0 - 2026-10-11

The first version, for Android.

### Added
- Accounts, with transfers between them. Every account has a stable code (A1, A2, …), written to exports so that two accounts with the same name never mix on import.
- Expenses and income by category, with Home, Activity, Stats for spending insights, and Plan for regular payments and monthly budgets. A paused regular payment skips the payments it missed while paused.
- Excel import and export, compatible with the money app Tasca replaced. Importing a backup changes opening balances, deleted accounts and investments only for accounts that are still empty, so an older file never overwrites newer numbers.
- Investments, with prices from Yahoo Finance.
