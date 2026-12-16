// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import android.database.SQLException
import android.os.SystemClock
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File

/**
 * SQLite's default reaction to a damaged database is to delete it (the whole history and unsent treatments, silently).
 * This factory first has the damaged file (and its WAL) moved aside by [onCorrupt], which reports it, then lets the
 * default handling continue so the app keeps working with a fresh database.
 */
class QuarantiningOpenHelperFactory(
    private val onCorrupt: (File) -> Unit,
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val callback = configuration.callback
        val guarded =
            object : SupportSQLiteOpenHelper.Callback(callback.version) {
                override fun onConfigure(db: SupportSQLiteDatabase) = callback.onConfigure(db)

                override fun onCreate(db: SupportSQLiteDatabase) = callback.onCreate(db)

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int,
                ) = callback.onUpgrade(db, oldVersion, newVersion)

                override fun onDowngrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int,
                ) = callback.onDowngrade(db, oldVersion, newVersion)

                override fun onOpen(db: SupportSQLiteDatabase) = callback.onOpen(db)

                override fun onCorruption(db: SupportSQLiteDatabase) {
                    db.path?.let { onCorrupt(File(it)) }
                    callback.onCorruption(db)
                }
            }
        return Patient(
            delegate.create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(configuration.context)
                    .name(configuration.name)
                    .callback(guarded)
                    .noBackupDirectory(configuration.useNoBackupDirectory)
                    .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery)
                    .build(),
            ),
        )
    }

    /**
     * Opening a database that can't be opened takes half a second (the delegate waits and tries twice), one caller after the
     * other: on a full phone every reader together held up the start, the alerts' part of it too (#315). After a failure the
     * next [WAIT_MS] answer at once with the same failure.
     */
    private class Patient(
        private val opener: SupportSQLiteOpenHelper,
    ) : SupportSQLiteOpenHelper by opener {
        private var failure: SQLException? = null
        private var failedAt = 0L

        override val writableDatabase get() = open { opener.writableDatabase }
        override val readableDatabase get() = open { opener.readableDatabase }

        @Synchronized
        private fun open(block: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
            failure?.let { if (SystemClock.elapsedRealtime() - failedAt < WAIT_MS) throw SQLException("not opened again yet", it) }
            return try {
                block().also { failure = null }
            } catch (e: SQLException) {
                failure = e
                failedAt = SystemClock.elapsedRealtime()
                throw e
            }
        }
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
