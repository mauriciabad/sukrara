// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The pump stores (`databases/pump.db`; contracts/pump/README.md "The stores"): a database of their own beside
 * [SukraraDatabase], so pumps never touch the history and treatments people already have (docs/54 "A3: a database of
 * its own"). The same rule as the main one: no migrations, ever; a schema change bumps [version] and replaces the
 * exported `core/data/schemas/<this class>/<version>.json`, and a phone with another version gets an empty pump
 * database (`DataModule.pumpDatabase`: destructive replace, every table dropped). `PumpDatabaseTest` checks it.
 */
@Database(
    entities = [
        PumpStatusEntity::class,
        PumpIobEntity::class,
        AutoDoseEntity::class,
        DeliveryEntity::class,
        PumpModeEntity::class,
        PumpPartEntity::class,
        PumpAlarmEntity::class,
        PumpBolusEntity::class,
    ],
    version = PumpDatabase.VERSION,
    exportSchema = true,
)
abstract class PumpDatabase : RoomDatabase() {
    abstract fun pump(): PumpDao

    companion object {
        const val FILE = "pump.db"
        const val VERSION = 4
    }
}
