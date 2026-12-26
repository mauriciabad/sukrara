// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.room.RoomDatabase
import app.mauri.sukrara.core.data.db.DamagedDatabase
import java.io.File
import kotlin.reflect.KClass

/** Where a system keeps [DataModule]'s files and how it opens the databases: Android ([AndroidStorage]) or a desktop JVM. */
interface StoragePlace {
    /** `files/`; on Android credential-encrypted storage, readable from the first unlock on. */
    val files: File

    /** `files/` that is readable before the first unlock ([DeviceProtected]); the same as [files] where there is no such thing. */
    val deviceFiles: File

    /** The file of the database called [name]. */
    fun database(name: String): File

    /** A builder of the database [name]: [damaged] takes a damaged file away, [replaced] hears that it was of another version and a new one begins. */
    fun <T : RoomDatabase> builder(
        type: KClass<T>,
        name: String,
        damaged: DamagedDatabase<T>,
        replaced: () -> Unit,
    ): RoomDatabase.Builder<T>

    /** Opens [db]'s file now, so damage shows at the start. */
    suspend fun open(db: RoomDatabase)

    /**
     * Brings the rows of the [damaged] copy back [into] a new database ([DamagedDatabase]); returns how many, once it really went
     * through the copy. What may only fail for now (it can't be opened, somebody holds it, a full disk) is thrown, and tried again.
     * [without]: the sources whose rows are left out, and what else is known of the copy ([DamagedDatabase.LINK_LEFT],
     * [DamagedDatabase.LINK_UNKNOWN]); null = none of it is wanted any more.
     */
    suspend fun salvage(
        damaged: File,
        into: RoomDatabase,
        tables: List<String>,
        without: () -> Set<String>?,
    ): Int

    /** Ms since the system started, sleep included. */
    fun elapsedMs(): Long
}
