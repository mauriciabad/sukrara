// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner

import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.PumpCodec
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.protocol.event.PumpSrc
import app.mauri.sukrara.protocol.event.ReadingsCodec
import app.mauri.sukrara.protocol.event.WireDose
import app.mauri.sukrara.protocol.event.WirePumpStatus
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.PublishPump
import app.mauri.sukrara.share.owner.usecase.PublishReadings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wearer's pump to followers (PROTOCOL-v2 "Pump"): the replaceable event and the chunks' pump rows. Synthetic data. */
class PublishPumpTest {
    private val ctx = OwnerFixtures.context()
    private val now = Wire.hourOf(OwnerFixtures.NOW) + 1800
    private val s = CreateIdentity(ctx)(null, now).state

    private fun decrypt(content: String) = crypto.decrypt(s.readKey(crypto).secret, s.device(crypto).public, content)!!

    private val pump =
        PumpPayload(
            PumpSrc("minimed", "online", 300, 90, caps = listOf("iob")),
            WirePumpStatus(model = "minimed_780g", algo = "pump", t = now - 60),
            usual = 0.8,
            peak = 4.0,
        )

    @Test fun theEventGoesOnChangeWithAStrictlyNewerCreatedAt() {
        val p = PublishPump(ctx)
        assertTrue(p.republish(s, now).isEmpty())
        val first = p.onPump(s, pump, now).single()
        assertEquals(Wire.pumpD(s.sid), first.tag("d"))
        assertEquals(pump, PumpCodec.decode(decrypt(first.content)))
        assertTrue(p.onPump(s, pump, now).isEmpty())
        assertTrue(p.onPump(s, null, now).isEmpty())
        assertEquals(now + 1, p.republish(s, now).single().createdAt)
    }

    @Test fun noPumpOnlyOnceThisRunKnewOne() {
        val p = PublishPump(ctx)
        assertTrue(p.onPump(s, PumpPayload(), now).isEmpty())
        p.onPump(s, pump, now)
        assertTrue(PumpCodec.decode(decrypt(p.onPump(s, PumpPayload(), now + 5).single().content)).none)
    }

    /** #402: another person's glucose showed in between: the pump of before is ended or said anew, never repeated. */
    @Test fun aPumpFromBeforeSharingStoppedIsOnlyEndedOrReplaced() {
        for (next in listOf(PumpPayload(), pump, pump.copy(usual = 0.5))) {
            val p = PublishPump(ctx)
            p.onPump(s, pump, now)
            p.forget()
            assertTrue(p.republish(s, now + 1).isEmpty())
            val said = PumpCodec.decode(decrypt(p.onPump(s, next, now + 5).single().content))
            assertEquals(next.none to next.usual, said.none to said.usual)
            assertEquals(1, p.republish(s, now + 6).size)
        }
    }

    @Test fun chunksCarryTheHoursPumpRowsEvenWithoutReadings() {
        val r = PublishReadings(ctx)
        val earlier = Wire.hourOf(now) - Wire.HOUR
        val rows = PumpRows(dose = listOf(WireDose(earlier + 300, 0.05, false)))
        val out = r.onPump(s, mapOf(earlier to rows), on = true, now = now)
        val chunk = ReadingsCodec.decodeChunk(decrypt(out.single().content))
        assertEquals(earlier, chunk.hour)
        assertEquals(rows, chunk.pump)
        assertTrue(chunk.readings.isEmpty())
        // unchanged rows go nowhere; a pump gone leaves the chunks without `p`
        assertTrue(r.onPump(s, mapOf(earlier to rows), on = true, now = now + 10).isEmpty())
        assertTrue(r.onPump(s, emptyMap(), on = false, now = now + 20).isEmpty())
        assertTrue(r.republish(s, now + 30).isEmpty())
    }
}
