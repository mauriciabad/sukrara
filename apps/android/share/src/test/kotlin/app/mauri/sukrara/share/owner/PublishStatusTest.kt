// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner

import app.mauri.sukrara.core.model.ClockBehind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.StopReason
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.StatusCodec
import app.mauri.sukrara.protocol.event.StatusPayload
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.PublishReadings
import app.mauri.sukrara.share.owner.usecase.PublishStatus
import app.mauri.sukrara.share.owner.usecase.WearerStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** The wearer's source status (#265, PROTOCOL-v2 "Source status"): what it says (status.json `wearer`) and when it goes out. */
class PublishStatusTest {
    private val ctx = OwnerFixtures.context()
    private val now = OwnerFixtures.NOW
    private val s = CreateIdentity(ctx)(null, now).state

    private fun decode(ev: app.mauri.sukrara.protocol.SignedEvent): StatusPayload {
        assertEquals(Wire.KIND_DATA, ev.kind)
        assertEquals(Wire.statusD(s.sid), ev.tag("d"))
        assertEquals((ev.createdAt + Wire.TTL_STATUS).toString(), ev.tag("expiration"))
        return StatusCodec.decode(crypto.decrypt(s.readKey(crypto).secret, s.device(crypto).public, ev.content)!!)
    }

    private fun text(
        o: JsonObject,
        key: String,
    ) = (o[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /** #343: a wearer's phone whose source has just started doesn't tell its followers that the sensor ended. */
    @Test fun aSourceThatHasJustStartedIsNotAnEndedSensor() {
        val at = Instant.ofEpochSecond(now)
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec(Person.Yours, SourceKind.Sensor),
                sensor = SensorState.PastEnd(at.minusSeconds(3600), sourceStart = at),
                source = SourceStatus.Connecting,
                service = ServiceState.Running,
            )
        assertEquals("sensor" to "connecting", WearerStatus.of(state))
        assertEquals("sensor" to "ended", WearerStatus.of(state.copy(sensor = SensorState.Ended)))
    }

    /** contracts/sources/status.json `wearer`: the state each wearer situation sends. */
    @Test fun statusJsonWearerCases() {
        val cases =
            Json
                .parseToJsonElement(Contracts.file("sources/status.json").readText())
                .jsonObject
                .getValue("wearer")
                .jsonArray
        cases.map { it.jsonObject }.forEach { c ->
            val name = text(c, "name")!!
            val at = Instant.ofEpochSecond(now)
            val sensor =
                when (text(c, "sensor")) {
                    "active" -> SensorState.Active(at.plus(Duration.ofDays(5)))
                    "bluetoothOff" -> SensorState.BluetoothOff
                    "takeOver" -> SensorState.ActionNeeded(SensorAction.TakeOver)
                    "scanSensor" -> SensorState.ActionNeeded(SensorAction.ScanSensor)
                    "pairAgain" -> SensorState.ActionNeeded(SensorAction.PairAgain)
                    "grantBluetooth" -> SensorState.ActionNeeded(SensorAction.GrantBluetooth)
                    "none" -> SensorState.None
                    "ended" -> SensorState.Ended
                    "warmingUp" -> SensorState.WarmingUp(at.plus(Duration.ofMinutes(40)))
                    else -> error(name)
                }
            val problem = text(c, "problem")?.let { p -> SourceProblem.entries.single { it.name.equals(p, ignoreCase = true) } }
            val until = c["until"]?.let { (it as? JsonPrimitive)?.longOrNull }?.let(Instant::ofEpochSecond)
            val source =
                when (text(c, "source")) {
                    "live" -> SourceStatus.Live(at.minusSeconds(60))
                    "interrupted" -> SourceStatus.Interrupted(at.minusSeconds(1500), problem, until)
                    "notStarted" -> SourceStatus.NotStarted
                    "connecting" -> SourceStatus.Connecting
                    else -> error(name)
                }
            val latest = text(c, "readings")?.let { Reading(at.minusSeconds(1500), 120, null, SourceId(it)) }
            val state =
                GlucoseState(
                    spec = SourceSpec(Person.Yours, SourceKind.of(text(c, "src"))!!),
                    latest = latest,
                    recent = listOfNotNull(latest),
                    sensor = sensor,
                    source = source,
                    alerts = GlucoseState.Initial.alerts,
                    link = null,
                    monitoringStartedAt = at.minus(Duration.ofDays(1)),
                    service = if (text(c, "service") == "stopped") ServiceState.Stopped(StopReason.StartDenied) else ServiceState.Running,
                    clockBehind =
                        if (c["clockBehind"]?.let { (it as JsonPrimitive).booleanOrNull } ==
                            true
                        ) {
                            ClockBehind(at, Duration.ofMinutes(9))
                        } else {
                            null
                        },
                )
            val phoneApp =
                when (text(c, "phoneApp")) {
                    "missing" -> "appMissing"
                    "unreachable" -> "appUnreachable"
                    "refused" -> "appRefused"
                    else -> null
                }
            val p = WearerStatus.payload(state, phoneApp, 300)!!
            assertEquals(name, text(c, "src"), p.src)
            assertEquals(name, text(c, "st"), p.st)
            assertEquals(name, text(c, "sensor_family"), p.sensor)
            assertEquals(name, until?.epochSecond, p.until)
        }
    }

    @Test fun someoneElsesGlucoseOrAStreamSendsNoStatus() {
        val theirs = GlucoseState.Initial.copy(spec = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
        assertNull(WearerStatus.payload(theirs, null, 300))
        assertNull(WearerStatus.payload(GlucoseState.Initial.copy(spec = SourceSpec.TheirSukrara), null, 300))
    }

    @Test fun aChangeGoesAtOnceTheSameOneNever() {
        val p = PublishStatus(ctx)
        val quiet = StatusPayload("libreLinkUp", "noNewReadings")
        assertEquals(quiet, decode(p.onStatus(s, quiet, now).single()))
        assertTrue(p.onStatus(s, quiet, now + 10).isEmpty())
        assertTrue(p.onStatus(s, null, now + 20).isEmpty())
        val live = StatusPayload("libreLinkUp", "live")
        val next = p.onStatus(s, live, now).single()
        // created_at strictly increases (a replaceable event): the same second becomes the next one
        assertEquals(now + 1, next.createdAt)
    }

    /** A heartbeat only while neither a status nor a reading newer than `every` went out: readings prove the phone alive. */
    @Test fun theHeartbeatWaitsWhileReadingsFlow() {
        val p = PublishStatus(ctx)
        assertTrue(p.tick(s, 0, now).isEmpty()) // nothing to say yet
        p.onStatus(s, StatusPayload("sensor", "live", "libre3"), now)
        // a reading a minute ago: no heartbeat
        assertTrue(p.tick(s, now + 240, now + 300).isEmpty())
        // the source went quiet: the tick 5 min after the last reading (a few seconds early still counts) says it again
        assertEquals(StatusPayload("sensor", "live", "libre3"), decode(p.tick(s, now + 240, now + 240 + 290).single()))
        assertTrue(p.tick(s, now + 240, now + 240 + 300).isEmpty())
        assertEquals(1, p.tick(s, now + 240, now + 240 + 590).size)
    }

    @Test fun aLongerUploadIntervalSpacesTheHeartbeat() {
        assertEquals(300, PublishStatus.every(PublishReadings.CHUNK_EVERY))
        assertEquals(900, PublishStatus.every(900))
        val p = PublishStatus(ctx)
        p.onStatus(s, StatusPayload("nightscout", "unreachable", every = 900), now)
        assertTrue(p.tick(s, 0, now + 600).isEmpty())
        assertEquals(1, p.tick(s, 0, now + 900).size)
    }

    /** docs/56: a follower's No data waits 12 min after each: it never follows the interval, nor the tick of a sleeping phone. */
    @Test fun theSameNumberIsSaidAgainWhateverTheUploadInterval() {
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec(Person.Yours, SourceKind.DexcomApp),
                sensor = SensorState.Active(null),
                source = SourceStatus.Interrupted(Instant.ofEpochSecond(now - 400), SourceProblem.DexcomSame),
            )
        val same = WearerStatus.payload(state, null, every = 900)!!
        assertEquals("dexcomSame", same.st)
        assertEquals(300L, same.every)
        val p = PublishStatus(ctx)
        val live = StatusPayload("dexcomApp", "live", every = 900)
        assertFalse(p.readingsFirst(live))
        p.onStatus(s, live, now)
        assertTrue("nothing of it for another status", p.stillSame(s, now + 900).isEmpty())
        assertTrue("the readings go first", p.readingsFirst(same))
        p.onStatus(s, same, now)
        assertFalse(p.readingsFirst(same))
        assertTrue(p.stillSame(s, now + 60).isEmpty())
        assertEquals(same, decode(p.stillSame(s, now + 240).single()))
        assertTrue("and before it says the number changed", p.readingsFirst(live))
        // LOW, and a possible low nobody can date: a follower's own low goes on by them
        var t = now + 300
        for ((problem, st) in listOf(SourceProblem.DexcomOld to "dexcomOld", SourceProblem.DexcomUnsure to "dexcomUnsure")) {
            val source = SourceStatus.Interrupted(Instant.ofEpochSecond(now - 400), problem)
            val old = WearerStatus.payload(state.copy(source = source), null, every = 900)!!
            assertEquals(st to 300L, old.st to old.every)
            assertTrue(p.readingsFirst(old))
            p.onStatus(s, old, t)
            assertEquals(old, decode(p.stillSame(s, t + 240).single()))
            t += 300
        }
    }

    @Test fun republishSendsTheLastOneUnderTheCurrentKey() {
        val p = PublishStatus(ctx)
        assertTrue(p.republish(s, now).isEmpty())
        p.onStatus(s, StatusPayload("phoneApp", "appMissing"), now)
        assertEquals(StatusPayload("phoneApp", "appMissing"), decode(p.republish(s, now + 60).single()))
    }
}
