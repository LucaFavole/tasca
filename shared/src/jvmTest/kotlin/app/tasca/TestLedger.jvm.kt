package app.tasca

import androidx.room.Room
import app.tasca.data.AppDb
import app.tasca.data.Ledger
import app.tasca.io.Http

actual fun inMemoryLedger(http: Http): Ledger = Ledger.open(Room.inMemoryDatabaseBuilder<AppDb>(), http)
