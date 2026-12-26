// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.SourceStore
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The source's record, one change at a time. [SourceStore] reads it and writes what came of it into two files, so of two changes at once
 * one is undone: whom the person has just chosen, by a source that notes something of the one before.
 */
class OneWriter(
    private val store: SourceStore,
) : StateStore<SourceRecord> by store {
    private val turn = Mutex()

    override suspend fun update(transform: (SourceRecord) -> SourceRecord) = turn.withLock { store.update(transform) }

    suspend fun heal() = turn.withLock { store.heal() }
}
