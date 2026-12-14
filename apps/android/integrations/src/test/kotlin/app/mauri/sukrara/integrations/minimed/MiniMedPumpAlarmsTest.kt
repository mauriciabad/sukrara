// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** CareLink's updates and MiniMed Mobile's alert alarms as one pump source (#288). */
class MiniMedPumpAlarmsTest {
    private fun status(
        t: Long,
        alarm: PumpAlarm? = null,
    ) = PumpStatus(t = t, model = null, algorithm = PumpAlgorithm.Pump, alarm = alarm)

    @Test
    fun `the status's alarm is the newest open of CareLink's and the notification's, a generic one only alone`() {
        val m = MiniMedPumpAlarms()
        val bg = PumpAlarm(AlarmKind.BgRequired, null, 100)
        assertEquals(bg, m.careLink(PumpUpdate(status = status(110, bg))).status?.alarm)
        val other = PumpAlarm(AlarmKind.Other, "Something", 120)
        val low = PumpAlarm(AlarmKind.InsulinLow, "Low reservoir", 105)
        val u = m.alerts(listOf(low, other))!!
        assertEquals(listOf(low, other), u.alarms)
        assertEquals(110L, u.status?.t)
        // a generic alarm never hides a known one
        assertEquals(low, u.status?.alarm)
        // cleared: back to CareLink's own
        val back = m.alerts(listOf(low.copy(cleared = 130), other))!!
        assertEquals(bg, back.status?.alarm)
        // alone, the generic one is the status's alarm
        assertEquals(other, m.careLink(PumpUpdate(status = status(140))).status?.alarm)
    }

    @Test
    fun `no notification alarms and none before send nothing, without CareLink's status only rows go`() {
        val m = MiniMedPumpAlarms()
        assertNull(m.alerts(emptyList()))
        val a = PumpAlarm(AlarmKind.Occlusion, "x", 10)
        val u = m.alerts(listOf(a))!!
        assertNull(u.status)
        assertEquals(listOf(a), u.alarms)
        assertEquals(emptyList<PumpAlarm>(), m.alerts(emptyList())!!.alarms)
    }

    @Test
    fun `the source sends both streams`() =
        runTest {
            val a = PumpAlarm(AlarmKind.BatteryLow, "x", 10)
            val src = MiniMedPumpSource(flowOf(PumpUpdate(status = status(5))), flowOf(listOf(a)))
            val got = src.updates.toList()
            assertEquals(2, got.size)
            assertEquals(a, got.last { it.alarms.isNotEmpty() }.alarms.single())
        }
}
