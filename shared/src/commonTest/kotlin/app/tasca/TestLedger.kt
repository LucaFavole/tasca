package app.tasca

import app.tasca.data.Ledger
import app.tasca.io.YahooClient

/** A ledger in a fresh in-memory database, opened as the app opens its own; [yahoo] answers its market requests. */
expect fun inMemoryLedger(yahoo: YahooClient = YahooClient()): Ledger
