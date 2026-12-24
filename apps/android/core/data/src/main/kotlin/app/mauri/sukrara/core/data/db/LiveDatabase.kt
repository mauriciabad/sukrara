// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.RoomDatabase
import app.mauri.sukrara.core.model.keptReading
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update

/** A DAO of the database in use now: ask for it at each use ([now]), follow its queries through [flow]. */
interface LiveDao<D> {
    val now: D

    /**
     * [query]'s values, from the new database too once a damaged one was replaced. It never fails its collectors, nor
     * keeps them waiting: while the database can't be read (a full phone, a damaged page) they have the last value, else
     * [none], and it is read again later (#315).
     */
    fun <R> flow(
        none: R,
        query: (D) -> Flow<R>,
    ): Flow<R>

    companion object {
        /** Always [dao]: one database for good (tests). */
        fun <D> of(dao: D): LiveDao<D> =
            object : LiveDao<D> {
                override val now = dao

                override fun <R> flow(
                    none: R,
                    query: (D) -> Flow<R>,
                ) = query(dao)
            }
    }
}

/**
 * The one Room database of [name] in this process, opened at its first use. Room can't go on with a file that was found
 * damaged and replaced while it was open, so it is built again then ([replaced]): the readers follow, the process and the
 * alarms in it stay up.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveDatabase<T : RoomDatabase>(
    private val name: String,
    private val build: () -> T,
) {
    private val generation = MutableStateFlow(0)

    @Volatile private var open: T? = null

    val now: T get() = open ?: synchronized(this) { open ?: build().also { open = it } }

    /** The file [now] had open is gone: the next use opens a new one. */
    fun replaced() {
        synchronized(this) { open = null }
        generation.update { it + 1 }
    }

    /** Another file has the name from here on: the readers follow. What was open until now, for the caller to close; null = nothing was. */
    fun another(): T? = synchronized(this) { open.also { open = null } }.also { generation.update { it + 1 } }

    fun <D> dao(of: (T) -> D): LiveDao<D> =
        object : LiveDao<D> {
            override val now get() = of(this@LiveDatabase.now)

            override fun <R> flow(
                none: R,
                query: (D) -> Flow<R>,
            ): Flow<R> = generation.flatMapLatest { query(now) }.keptReading("database $name") { none }
        }
}
