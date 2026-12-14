// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.pump.PumpUpdate

/** [PumpStore] in memory, on the hub's own merge ([PumpFeed.merge] / [PumpFeed.window]); [writes] counts stores. */
class FakePumpStore : PumpStore {
    private val feeds = LinkedHashMap<String, PumpFeed>()
    private val attachedIds = LinkedHashSet<String>()
    private val boluses = LinkedHashMap<String, PumpBolusDetail>()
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

    override suspend fun rows(id: String): PumpUpdate? = feeds[id]?.toUpdate()

    override suspend fun putBolus(bolus: PumpBolusDetail) {
        boluses[bolus.treatment] = bolus
    }

    override suspend fun bolus(treatment: String): PumpBolusDetail? = boluses[treatment]

    override suspend fun bolusOf(record: String): String? = boluses.values.firstOrNull { it.record == record }?.treatment

    override suspend fun deleteAll() {
        feeds.clear()
        attachedIds.clear()
        boluses.clear()
    }
}
