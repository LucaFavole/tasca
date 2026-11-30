package app.tasca

import app.tasca.data.Ledger
import app.tasca.io.Http
import app.tasca.io.httpGet

/** A ledger in a fresh in-memory database, opened as the app opens its own; [http] answers its market requests. */
expect fun inMemoryLedger(http: Http = ::httpGet): Ledger
