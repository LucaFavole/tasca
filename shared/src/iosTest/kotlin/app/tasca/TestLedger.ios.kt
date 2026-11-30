package app.tasca

import androidx.room.Room
import app.tasca.data.AppDb
import app.tasca.data.Ledger
import app.tasca.io.YahooClient

actual fun inMemoryLedger(yahoo: YahooClient): Ledger = Ledger.open(Room.inMemoryDatabaseBuilder<AppDb>(), yahoo)
