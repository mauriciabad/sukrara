// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import android.database.SQLException
import android.os.SystemClock
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * SQLite's default reaction to a damaged database is to delete it (the whole history and unsent treatments, silently).
 * This factory has the damaged file moved aside by [onCorrupt], which reports it, and only closes the damaged database: the
 * file at its path may be a new one by then (several readers can run into the same damage). [onCorrupt] says false when
 * the file couldn't be moved: then the default deletes it, so the app keeps working with a fresh database.
 *
 * SQLite doesn't notice when the four bytes with the database's version are damaged, and Room drops every table of another
 * version's. So [onCorrupt] has the file of any other version too, before it is opened: every release had the version this one
 * has, and if one day a real earlier one is met ([earlier] hears of it), nothing of it is dropped without a copy either.
 */
class QuarantiningOpenHelperFactory(
    private val onCorrupt: (File) -> Boolean,
    private val earlier: () -> Unit = {},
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
                    if (db.path?.let { onCorrupt(File(it)) } == true) {
                        runCatching { if (db.isOpen) db.close() }
                    } else {
                        callback.onCorruption(db)
                    }
                }
            }
        return Patient(
            configuration.name?.let(configuration.context::getDatabasePath),
            callback.version,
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
    private inner class Patient(
        /** null = in memory. */
        private val file: File?,
        private val version: Int,
        private val opener: SupportSQLiteOpenHelper,
    ) : SupportSQLiteOpenHelper by opener {
        /** [putAside] was asked. */
        private var looked = false
        private var failure: SQLException? = null
        private var failedAt = 0L

        override val writableDatabase get() = open { opener.writableDatabase }
        override val readableDatabase get() = open { opener.readableDatabase }

        @Synchronized
        private fun open(block: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
            failure?.let { if (SystemClock.elapsedRealtime() - failedAt < WAIT_MS) throw SQLException("not opened again yet", it) }
            return try {
                if (!looked) file?.let(::putAside)
                looked = true
                block().also { failure = null }
            } catch (e: SQLException) {
                failure = e
                failedAt = SystemClock.elapsedRealtime()
                throw e
            }
        }

        /**
         * [db] isn't of this [version]: aside, before anybody has it open. 0 is none (the tables are being made): Room keeps what is there.
         * Throws when it can't be moved: opened, it would be emptied.
         */
        private fun putAside(db: File) {
            val found = versionOf(db)
            if (found == null || found == 0 || found == version) return
            if (!onCorrupt(db)) throw SQLException("${db.name} of version $found can't be put aside")
            if (found in 1 until version) earlier()
        }

        /** The version in [db]'s first page; null = no such file, or a shorter one. Throws while it can't be read: asked again, never opened. */
        private fun versionOf(db: File): Int? =
            try {
                if (!db.exists()) {
                    null
                } else {
                    RandomAccessFile(db, "r").use {
                        it.seek(VERSION_AT)
                        it.readInt()
                    }
                }
            } catch (_: EOFException) {
                null
            } catch (e: IOException) {
                throw SQLException("the version of ${db.name} can't be read", e)
            }
    }

    private companion object {
        const val WAIT_MS = 10_000L

        /** Where SQLite's file format has `user_version`. */
        const val VERSION_AT = 60L
    }
}
