// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * CareLink's pump updates the hub hasn't taken come as one ([coalesce]), never dropped: the hub ends up as if it took
 * each in turn, so a pause or alarm an untaken answer ended never stays open (the mapping says an end once).
 */
class CareLinkPumpCoalesceTest {
    private val hub = PumpFeed(CareLinkPumpMap.INFO)

    private fun answer(
        t: Long,
        modes: List<PumpMode> = emptyList(),
        alarms: List<PumpAlarm> = emptyList(),
        doses: List<Long> = emptyList(),
        covers: PumpSpan? = PumpSpan(t - 86_400, t),
    ) = PumpUpdate(
        status = PumpStatus(t),
        doses = doses.map { AutoDose(it, 0.1, bolus = false) },
        modes = modes,
        alarms = alarms,
        covers = covers,
    )

    private fun pause(end: Long?) = PumpMode("minimed-pause-1000", ModeKind.Pause, start = 1_000, end = end)

    private fun alarm(cleared: Long?) = PumpAlarm(AlarmKind.BgRequired, t = 1_000, cleared = cleared)

    private fun inTurn(
        from: PumpFeed,
        us: List<PumpUpdate>,
    ) = us.fold(from) { f, u -> f.merge(u) }

    @Test
    fun `an end said by an untaken answer still ends the pause and the alarm`() {
        val taken = hub.merge(answer(1_000, listOf(pause(null)), listOf(alarm(null))))
        // the next answer ends both; 70 more (about 6 h) say nothing of them and go untaken too
        val untaken =
            listOf(answer(1_300, listOf(pause(1_300)), listOf(alarm(1_300)))) +
                (1..70).map { answer(1_300 + it * 300L) }
        val one = untaken.reduce(::coalesce)
        val after = taken.merge(one)
        assertEquals(listOf(pause(1_300)), after.modes)
        assertEquals(listOf(alarm(1_300)), after.alarms)
        assertEquals(inTurn(taken, untaken), after)
    }

    @Test
    fun `the span rows come out as taking each answer in turn`() {
        val taken = hub.merge(answer(10_000, doses = listOf(100, 200, 300, 9_000), covers = PumpSpan(0, 10_000)))
        val cases =
            listOf(
                // the next answer drops 300 and adds 400; the one after drops 200
                listOf(
                    answer(10_300, doses = listOf(100, 200, 400), covers = PumpSpan(50, 10_300)),
                    answer(10_600, doses = listOf(100, 400, 10_500), covers = PumpSpan(80, 10_600)),
                ),
                // one without a span between two with one
                listOf(
                    answer(10_300, doses = listOf(100, 400), covers = PumpSpan(50, 10_300)),
                    answer(10_600, doses = listOf(10_500), covers = null),
                    answer(10_900, doses = listOf(400, 10_500), covers = PumpSpan(300, 10_900)),
                ),
            )
        for (us in cases) assertEquals(inTurn(taken, us), taken.merge(us.reduce(::coalesce)))
    }
}
