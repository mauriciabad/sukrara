// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol

import app.mauri.sukrara.protocol.event.InvalidPayload
import app.mauri.sukrara.protocol.event.OtherVersion
import app.mauri.sukrara.protocol.event.PumpCodec
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.protocol.event.PumpSrc
import app.mauri.sukrara.protocol.event.ReadingsCodec
import app.mauri.sukrara.protocol.event.WireAlarm
import app.mauri.sukrara.protocol.event.WireAuto
import app.mauri.sukrara.protocol.event.WireBattery
import app.mauri.sukrara.protocol.event.WireBolus
import app.mauri.sukrara.protocol.event.WireDelivery
import app.mauri.sukrara.protocol.event.WireDose
import app.mauri.sukrara.protocol.event.WireInsulin
import app.mauri.sukrara.protocol.event.WireInterval
import app.mauri.sukrara.protocol.event.WireIob
import app.mauri.sukrara.protocol.event.WireIobPoint
import app.mauri.sukrara.protocol.event.WireMode
import app.mauri.sukrara.protocol.event.WirePart
import app.mauri.sukrara.protocol.event.WirePumpStatus
import app.mauri.sukrara.protocol.event.WireReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pump event and the chunk's `p` rows (PROTOCOL-v2 "Pump"): every field round-trips, a broken one is refused. */
class PumpCodecTest {
    private val t = 1_792_086_000L
    private val full =
        PumpPayload(
            src = PumpSrc("nightscout", "online", 300, 60, 60, listOf("rate", "split", "iob", "minus", "max", "bolus")),
            status =
                WirePumpStatus(
                    model = "tslim_x2",
                    algo = "pump",
                    t = t,
                    auto = WireAuto("limited", "Control-IQ", t - 600, t),
                    dlv = WireDelivery("suspended", "low", 0.0, t + 900, t),
                    iob = WireIob(-0.25, "net", t),
                    ins = WireInsulin(null, 50.0, t),
                    bat = WireBattery(64.0, true, t),
                    ctl = WireBattery(12.0, null, t),
                    bolus = WireBolus("extended", 1.0, 4.0, 2.0, 120, true, t + 3600, null, "usual", t),
                    unc = true,
                    alarm = WireAlarm("occlusion", "A7", t, null),
                ),
            max = 3.0,
            usual = 0.85,
            peak = 4.2,
            rows =
                PumpRows(
                    dose = listOf(WireDose(t - 300, 0.15, true)),
                    ivl = listOf(WireInterval("temp", t - 1200, null, t + 600, 0.0, 70.0, null, "controller")),
                    mode = listOf(WireMode("m", "sleep", "Sleep", 112.5, null, t - 7200, t + 3600, null, "automation")),
                    part = listOf(WirePart("site", "set", "mio", 3, t - 86_400, "follower")),
                ),
        )

    @Test fun everyFieldRoundTrips() {
        assertEquals(full, PumpCodec.decode(PumpCodec.encode(full)))
    }

    @Test fun noPumpIsTheTypeAlone() {
        assertEquals("{\"v\":${Wire.V},\"type\":\"pump\"}", PumpCodec.encode(PumpPayload()))
        assertTrue(PumpCodec.decode(PumpCodec.encode(PumpPayload())).none)
    }

    @Test fun amountsLoseTheirFloatNoise() {
        val p = full.copy(usual = 0.1 + 0.2)
        assertEquals("0.3", Regex("\"usual\":([0-9.]+)").find(PumpCodec.encode(p))!!.groupValues[1])
    }

    @Test fun anotherVersionOrBrokenFieldsAreRefused() {
        val json = PumpCodec.encode(full)
        assertThrows(OtherVersion::class.java) { PumpCodec.decode(json.replace("\"v\":${Wire.V}", "\"v\":${Wire.V + 1}")) }
        assertThrows(InvalidPayload::class.java) { PumpCodec.decode(json.replace("\"type\":\"pump\"", "\"type\":\"status\"")) }
        assertThrows(InvalidPayload::class.java) { PumpCodec.decode(json.replace("\"usual\":0.85", "\"usual\":-1")) }
        assertThrows(InvalidPayload::class.java) { PumpCodec.decode(json.replace("\"t\":$t,\"auto\"", "\"t\":\"x\",\"auto\"")) }
    }

    @Test fun aChunkCarriesItsHoursRows() {
        val h = t - t % 3600
        val rows =
            PumpRows(
                iob = listOf(WireIobPoint(h + 60, 1.5)),
                dose = listOf(WireDose(h + 60, 0.025, false)),
                alarm = listOf(WireAlarm("insulin_low", null, h + 120, h + 400)),
            )
        val back = ReadingsCodec.decodeChunk(ReadingsCodec.encodeChunk(h, listOf(WireReading(h + 30, 120, null)), rows))
        assertEquals(rows, back.pump)
        assertEquals(1, back.readings.size)
        assertNull(ReadingsCodec.decodeChunk(ReadingsCodec.encodeChunk(h, emptyList())).pump)
        assertEquals(PumpRows(), ReadingsCodec.decodeChunk(ReadingsCodec.encodeChunk(h, emptyList(), PumpRows())).pump)
    }
}
