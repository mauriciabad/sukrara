// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import android.os.SystemClock
import android.os.UserManager
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.mauri.sukrara.core.data.db.DamagedDatabase
import app.mauri.sukrara.core.data.db.DatabaseSalvage
import app.mauri.sukrara.core.data.db.QuarantiningOpenHelperFactory
import app.mauri.sukrara.core.data.secure.KeystoreSecretBox
import app.mauri.sukrara.core.data.secure.SecretBox
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import java.io.File
import kotlin.reflect.KClass

/** Android's storage for [DataModule]. */
class AndroidStorage(
    private val context: Context,
) : StoragePlace {
    private val salvage = DatabaseSalvage()

    override val files: File get() = context.filesDir
    override val deviceFiles: File get() = context.createDeviceProtectedStorageContext().filesDir

    override fun database(name: String): File = context.getDatabasePath(name)

    override fun <T : RoomDatabase> builder(
        type: KClass<T>,
        name: String,
        damaged: DamagedDatabase<T>,
        replaced: () -> Unit,
    ): RoomDatabase.Builder<T> =
        Room
            .databaseBuilder(context, type.java, name)
            .openHelperFactory(QuarantiningOpenHelperFactory(damaged.opener(), replaced))
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onDestructiveMigration(db: SupportSQLiteDatabase) = replaced()
                },
            )

    override suspend fun open(db: RoomDatabase) {
        db.openHelper.writableDatabase
    }

    override suspend fun salvage(
        damaged: File,
        into: RoomDatabase,
        tables: List<String>,
        without: () -> Set<String>?,
    ): Int = salvage.into(damaged, into, tables, without)

    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
}

/** THE [DataModule] of an Android app. */
fun DataModule(
    context: Context,
    appVersion: String,
    dispatchers: DispatcherProvider,
    clock: Clock,
    retention: Retention = Retention(),
    secretBox: SecretBox = KeystoreSecretBox(),
    /** The phone was unlocked since it started (credential-encrypted storage is readable). */
    userUnlocked: () -> Boolean = { context.userUnlocked },
) = DataModule(AndroidStorage(context), appVersion, dispatchers, clock, retention, secretBox, userUnlocked)

/**
 * Whether the person has unlocked the phone since it started (credential-encrypted storage is readable). False only
 * before the first unlock after a restart.
 */
val Context.userUnlocked: Boolean
    get() = getSystemService(UserManager::class.java)?.isUserUnlocked ?: true
