// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.share.pump.PumpWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What Swift's `SharedPump` writes, as the engine takes it. */
class PumpFromSwiftTest {
    private val t = 1_800_000_000L
    private val info =
        """{"algorithm":"pump","caps":{"liveBolus":false,"liveRate":false,"sendsIob":true,"sendsMax":false,"sendsMinus":false,""" +
            """"separatesAutoBoluses":true},"delayS":45,"everyS":300,"id":"minimed","rank":"online"}"""

    private fun state(data: String) = PumpFromSwift.state("""{"data":$data,"info":$info}""")

    @Test
    fun whatThePumpDoesNow() {
        val s =
            state(
                """{"alarms":[{"kind":"${AlarmKind.entries.first().id}","t":$t}],"doses":[{"bolus":true,"t":${t - 300},"units":0.3},{"bolus":false,"units":1}],""" +
                    """"intervals":[],"iob":[{"t":$t,"units":2}],"modes":[],"parts":[{"by":"pump","kind":"site","lifeDays":7,"look":"set","start":${t - 86_400},""" +
                    """"type":"minimed-extended"}],"boluses":[],"status":{"algorithm":"pump","automation":{"state":"automatic","t":$t},"iob":{"counts":"bolus","t":$t,"units":2.4},""" +
                    """"delivery":{"kind":"automated","rate":0.9,"t":$t},"model":"minimed_780g","t":$t,"uncertain":false,"usual":0.8,"peak":4}}""",
            )
        assertEquals("minimed" to PumpRank.Online, s.source?.id to s.source?.rank)
        val status = assertNotNull(s.status)
        assertEquals(Automation.Automatic, status.automation?.state)
        assertEquals(2.4 to IobCounts.Bolus, status.iob?.units to status.iob?.counts)
        assertEquals(DeliveryKind.Automated to 0.9, status.delivery?.kind to status.delivery?.rate)
        // a dose without its time is left out, a whole number is one all the same
        assertEquals(listOf(AutoDose(t - 300, 0.3, bolus = true)), s.doses)
        assertEquals(listOf(2.0), s.iob.map { it.units })
        assertEquals(PumpPart(PartKind.Site, s.parts.single().look, "minimed-extended", 7, t - 86_400, PartBy.Pump), s.parts.single())
        assertEquals(listOf(PumpAlarm(AlarmKind.entries.first(), null, t, null)), s.alarms)
        // and as the followers get it: their usual and peak are the wearer's own
        val told = assertNotNull(PumpWire.payload(s, t + 30, PumpParams()))
        assertEquals(0.8 to 4.0, told.usual to told.peak)
        assertEquals("minimed_780g", told.status?.model)
    }

    @Test
    fun withoutAWordThereIsNothingToSay() {
        val s = state("""{"alarms":[],"boluses":[],"doses":[],"intervals":[],"iob":[],"modes":[],"parts":[]}""")
        assertNotNull(s.source)
        assertEquals(null, PumpWire.payload(s, t, PumpParams()))
        assertTrue(PumpWire.payload(PumpState.None, t, PumpParams())!!.none)
    }
}
