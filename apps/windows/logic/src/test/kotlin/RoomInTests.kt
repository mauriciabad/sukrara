// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UnusedReceiverParameter")

package app.mauri.sukrara.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.SukraraDatabase

/** Android's store tests ask Room for a database in memory by a context: here the bundled SQLite gives it. */
@Suppress("UNCHECKED_CAST")
fun <T : RoomDatabase> Room.inMemoryDatabaseBuilder(context: Context, type: Class<T>): RoomDatabase.Builder<T> =
    when (type) {
        SukraraDatabase::class.java -> inMemoryDatabaseBuilder<SukraraDatabase>()
        PumpDatabase::class.java -> inMemoryDatabaseBuilder<PumpDatabase>()
        else -> error("no database $type")
    }.setDriver(BundledSQLiteDriver()) as RoomDatabase.Builder<T>

fun <T : RoomDatabase> RoomDatabase.Builder<T>.allowMainThreadQueries() = this
