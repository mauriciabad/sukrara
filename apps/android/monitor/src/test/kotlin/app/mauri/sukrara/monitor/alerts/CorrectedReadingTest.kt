// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.minimed.MiniMedSlots
import app.mauri.sukrara.core.model.minimed.MiniMedState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * From MiniMed Mobile's post to the ringing alert: after a reconnect it posts the value from before and the new one seconds
 * later, for one time of the pump's. The alert can't wait for the next reading (contracts/alerts/scenarios online.txt).
 */
class CorrectedReadingTest {
    private val rig = AlertRig()
    private val slots = MiniMedSlots()
    private val start = rig.clock.now().epochSecond / 300 * 300 + 300
    private var held = emptyList<Reading>()

    /** One post [s] seconds after [start], settled, stored by THE rank rule and given to the alerts as the hub does. */
    private suspend fun AlertRuntime.post(
        s: Long,
        mgdl: Int,
    ) {
        rig.clock.instant = Instant.ofEpochSecond(start + s)
        val found = slots.offer(MiniMedSlots.Post(start + s, MiniMedState.Value, mgdl, 0)).toMutableList()
        rig.clock.advance(Duration.ofSeconds(6))
        found += slots.flush(rig.clock.now().epochSecond)
        if (found.isEmpty()) return
        val plan = ReadingRank.plan(held, found.map { Reading(Instant.ofEpochSecond(it.t), it.mgdl, it.rate, SourceId.MiniMed) })
        held = (held.filter { h -> h !in plan.remove && plan.upsert.none { it.t == h.t } } + plan.upsert).sortedBy { it.t }
        onState(rig.wearerState(latest = TrendRate.annotate(held, app.mauri.sukrara.core.model.TrendSetting.DEFAULT, false).last()))
    }

    private suspend fun AlertRuntime.before(vararg values: Int) = values.forEachIndexed { i, v -> post(300L * i + 65, v) }

    @Test
    fun `the 52 posted seconds after the 72 rings at once`() =
        runTest {
            val runtime = rig.runtime()
            runtime.before(90, 88, 86, 84, 82)
            runtime.post(1565, 72)
            assertEquals(null, rig.presenter.slots[AlertGroup.LEVEL])
            runtime.post(1589, 52)
            assertEquals("the card's value", 52, held.last().mgdl)
            assertEquals(AlertKind.VERY_LOW.wire, rig.presenter.slots[AlertGroup.LEVEL])
            assertEquals(listOf("show very_low"), rig.presenter.log.filter { "very_low" in it })
            // the same state again (a treatment, a widget), and a correction within the range: no second ring
            runtime.onState(rig.wearerState(latest = held.last()))
            runtime.onState(rig.wearerState(latest = held.last().copy(mgdl = 50)))
            assertEquals(1, rig.presenter.log.count { it == "show very_low" })
        }

    @Test
    fun `restarted between the two posts it rings all the same`() =
        runTest {
            val first = rig.runtime()
            first.before(90, 88, 86, 84, 82)
            first.post(1565, 72)
            rig.runtime().post(1589, 52)
            assertEquals(AlertKind.VERY_LOW.wire, rig.presenter.slots[AlertGroup.LEVEL])
        }
}
