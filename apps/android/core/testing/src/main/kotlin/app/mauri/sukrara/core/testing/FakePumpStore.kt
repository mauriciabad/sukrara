// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.pump.PumpUpdate

/** [PumpStore] in memory, on the hub's own merge ([PumpFeed.merge] / [PumpFeed.window]); [writes] counts stores. */
class FakePumpStore : PumpStore {
    private val feeds = LinkedHashMap<String, PumpFeed>()
    private val attachedIds = LinkedHashSet<String>()
    var writes = 0
        private set

    override suspend fun store(
        info: PumpSourceInfo,
        u: PumpUpdate,
    ) {
        val f = (feeds[info.id] ?: PumpFeed(info)).copy(info = info)
        feeds[info.id] = f.merge(f.accept(u))
        writes++
    }

    override suspend fun attach(info: PumpSourceInfo) {
        feeds[info.id] = feeds[info.id]?.copy(info = info) ?: PumpFeed(info)
        attachedIds += info.id
    }

    override suspend fun detach(id: String) {
        attachedIds -= id
    }

    override suspend fun attached(): List<PumpSourceInfo> = attachedIds.mapNotNull { feeds[it]?.info }

    override suspend fun replay(
        id: String,
        now: Long,
    ): PumpUpdate? = feeds[id]?.window(now)?.toUpdate()

    override suspend fun move(
        from: String,
        to: String,
    ) {
        attachedIds -= from
        val f = feeds.remove(from) ?: return
        val had = feeds[to]
        val moved = PumpFeed(had?.info ?: f.info.copy(id = to)).merge(f.toUpdate())
        feeds[to] = if (had == null) moved else moved.merge(had.toUpdate()).copy(status = had.status, maxBasal = had.maxBasal)
    }

    override suspend fun rows(id: String): PumpUpdate? = feeds[id]?.toUpdate()

    override suspend fun delete(id: String) {
        feeds -= id
        attachedIds -= id
    }

    override suspend fun deleteAll() {
        feeds.clear()
        attachedIds.clear()
    }
}
