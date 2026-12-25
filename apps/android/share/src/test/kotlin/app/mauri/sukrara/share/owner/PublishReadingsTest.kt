// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.LivePayload
import app.mauri.sukrara.protocol.event.ReadingsCodec
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.event.WireReading
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.PublishReadings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Synthetic readings only. Events are decoded with :core:protocol as a follower would. */
class PublishReadingsTest {
    private val ctx = OwnerFixtures.context()
    private val now = Wire.hourOf(OwnerFixtures.NOW) + 1800
    private val s = CreateIdentity(ctx)(null, now).state
    private val publisher = PublishReadings(ctx)

    private fun reading(t: Long, mgdl: Int) = Reading(Instant.ofEpochSecond(t), mgdl, 1.0, SourceId.Libre3)

    private fun decrypt(content: String) = crypto.decrypt(s.readKey(crypto).secret, s.device(crypto).public, content)!!

    @Test fun aFreshReadingGoesLiveAndAnEarlierHourAsAChunkAtOnce() {
        val out = publisher.onReadings(s, listOf(reading(now - 3700, 100), reading(now - 60, 140)), now)
        val live = out.single { it.kind == Wire.KIND_LIVE }
        assertEquals(140, ReadingsCodec.decodeLive(decrypt(live.content)).reading!!.sgv)
        assertEquals(s.device(crypto).public.hex, live.pubkey)
        val chunk = out.single { it.tag("d") == Wire.chunkD(s.sid, Wire.hourOf(now - 3700)) }
        assertEquals(listOf(100), ReadingsCodec.decodeChunk(decrypt(chunk.content)).readings.map { it.sgv })
    }

    /** MiniMed's value from before a reconnect, then the new one at the same time: followers can't wait for the chunk. */
    @Test fun theNewestReadingCorrectedGoesLiveAgain() {
        publisher.onReadings(s, listOf(reading(now - 60, 72)), now - 30)
        val out = live(publisher.onReadings(s, listOf(reading(now - 60, 52)), now))
        assertEquals(listOf(52), out.map { it.reading!!.sgv })
        assertTrue("the same again", live(publisher.onReadings(s, listOf(reading(now - 60, 52)), now + 5)).isEmpty())
        // an older one corrected isn't now's: the chunk brings it
        publisher.onReadings(s, listOf(reading(now - 1, 60)), now)
        assertTrue(live(publisher.onReadings(s, listOf(reading(now - 60, 53), reading(now - 1, 60)), now + 6)).isEmpty())
    }

    @Test fun anOldReadingIsNotLiveAndTheCurrentHourChunkIsPacedByTheTick() {
        val first = publisher.onReadings(s, listOf(reading(now - 900, 120)), now)
        assertTrue(first.none { it.kind == Wire.KIND_LIVE })
        assertEquals(Wire.chunkD(s.sid, Wire.hourOf(now)), first.single().tag("d"))
        // a minute later the current hour changed again: it waits for the next tick (≥ 5 min after the last chunk)
        assertTrue(publisher.onReadings(s, listOf(reading(now - 840, 121)), now + 60).none { it.kind == Wire.KIND_DATA })
        assertTrue(publisher.tick(s, now + 120).isEmpty())
        assertEquals(Wire.chunkD(s.sid, Wire.hourOf(now)), publisher.tick(s, now + PublishReadings.CHUNK_EVERY).single().tag("d"))
    }

    private fun imported(t: Long, mgdl: Int) = reading(t, mgdl).copy(source = SourceId("import-file"))

    /** Every reading in [events], live or in a chunk. */
    private fun sent(events: List<SignedEvent>): Set<Int> =
        events
            .flatMap {
                if (it.kind == Wire.KIND_LIVE) {
                    listOfNotNull(ReadingsCodec.decodeLive(decrypt(it.content)).reading)
                } else {
                    ReadingsCodec.decodeChunk(decrypt(it.content)).readings
                }
            }.map { it.sgv }
            .toSet()

    /** #324: on a follower's device it would end or put off *No data* although the source is still silent. */
    @Test fun anImportNewerThanTheSourcesLastReadingWaitsForTheNextOne() {
        val before = listOf(imported(now - 3000, 90), reading(now - 2400, 120))
        assertEquals("older than the source's own: at once", setOf(90, 120), sent(publisher.onReadings(s, before, now)))
        val import = before + imported(now - 900, 130) + imported(now - 1200, 125)
        assertTrue(publisher.onReadings(s, import, now + 1).isEmpty())
        assertEquals("a new follower doesn't get them either", setOf(90, 120), sent(publisher.republish(s, now + 2)))
        assertTrue(publisher.tick(s, now + 600).isEmpty())
        assertEquals(now - 2400, publisher.newestReading)

        val back = publisher.onReadings(s, import + reading(now + 890, 140), now + 900)
        assertEquals("the source's own first", listOf(140), live(back).map { it.reading!!.sgv })
        assertEquals(Wire.KIND_LIVE, back.first().kind)
        assertEquals(setOf(125, 130, 140), sent(back))
    }

    /** #324: the source stays silent: followers get them once no *No data* limit can still be waiting for them. */
    @Test fun anImportReachesFollowersFiveHoursOldWhenTheSourceStaysSilent() {
        publisher.onReadings(s, listOf(reading(now - 2400, 120), imported(now - 900, 130)), now)
        val due = now - 900 + PublishReadings.IMPORTED_HOLD
        assertTrue(publisher.tick(s, due - 1).isEmpty())
        val out = publisher.tick(s, due)
        assertTrue(live(out).isEmpty())
        assertEquals(setOf(130), sent(out))
        val limit =
            Json
                .parseToJsonElement(Contracts.file("settings/settings.json").readText())
                .jsonObject
                .getValue("numbers")
                .jsonObject
                .getValue("thresholdNoData")
                .jsonObject
                .getValue("max")
                .jsonPrimitive.long
        assertTrue("$limit min", PublishReadings.IMPORTED_HOLD > limit * 60)
    }

    private fun live(events: List<SignedEvent>) =
        events
            .filter {
                it.kind == Wire.KIND_LIVE
            }.map { ReadingsCodec.decodeLive(decrypt(it.content)) }

    @Test fun everyReadingsLiveEventCarriesTheSensor() {
        val sensor = SensorLife(now - 3 * Wire.DAY, now + 12 * Wire.DAY, now - 3 * Wire.DAY + 3600)
        publisher.onSensor(s, sensor, now - 120)
        val out = live(publisher.onReadings(s, listOf(reading(now - 60, 140)), now))
        assertEquals(LivePayload(WireReading(now - 60, 140, 1.0), sensor), out.single())
    }

    /** #55: a new sensor warms up with no reading; followers learn it at once and again every tick until the first reading. */
    @Test fun aNewSensorIsSentWithoutAReadingAndEveryTickWhileItWarmsUp() {
        publisher.onReadings(s, listOf(reading(now - 240, 150)), now - 200)
        val old = SensorLife(now - 15 * Wire.DAY, now - 100, now - 15 * Wire.DAY + 3600)
        assertEquals(listOf(LivePayload(null, old)), live(publisher.onSensor(s, old, now - 200)))
        // the same sensor again (a re-read pairing) sends nothing
        assertTrue(publisher.onSensor(s, old, now - 190).isEmpty())
        val fresh = SensorLife(now - 60, now + 15 * Wire.DAY, now + 3540)
        assertEquals(listOf(LivePayload(null, fresh)), live(publisher.onSensor(s, fresh, now - 60)))
        val step = PublishReadings.CHUNK_EVERY
        assertEquals(listOf(LivePayload(null, fresh)), live(publisher.tick(s, now)))
        assertEquals(listOf(LivePayload(null, fresh)), live(publisher.tick(s, now + step)))
        // the first reading ends the warm-up: it carries the sensor, and the ticks stop repeating it
        val first = live(publisher.onReadings(s, listOf(reading(now + 3600, 110)), now + 3600))
        assertEquals(listOf(LivePayload(WireReading(now + 3600, 110, 1.0), fresh)), first)
        assertTrue(live(publisher.tick(s, now + 3600 + step)).isEmpty())
    }

    @Test fun aWarmUpWithNoReadingStopsBeingRepeatedAfterItsGrace() {
        val fresh = SensorLife(now - 60, now + 15 * Wire.DAY, now + 3540)
        publisher.onSensor(s, fresh, now - 60)
        assertEquals(1, live(publisher.tick(s, now + 3540 + PublishReadings.WARMUP_GRACE - 1)).size)
        assertTrue(live(publisher.tick(s, now + 3540 + PublishReadings.WARMUP_GRACE)).isEmpty())
    }

    @Test fun aSensorEndedEarlyOrRemovedIsSentAtOnceAndNothingBeforeOneIsKnown() {
        assertTrue(publisher.onSensor(s, null, now - 300).isEmpty())
        val sensor = SensorLife(now - 3 * Wire.DAY, now + 12 * Wire.DAY, now - 3 * Wire.DAY + 3600)
        publisher.onSensor(s, sensor, now - 300)
        val ended = sensor.copy(end = now - 10)
        assertEquals(listOf(LivePayload(null, ended)), live(publisher.onSensor(s, ended, now - 10)))
        // removed: a live event with no sensor clears what followers knew
        val cleared = publisher.onSensor(s, null, now)
        assertEquals(listOf(LivePayload(null, null)), live(cleared))
        assertEquals("""{"v":${Wire.V}}""", decrypt(cleared.single().content))
        assertTrue(live(publisher.tick(s, now + PublishReadings.CHUNK_EVERY)).isEmpty())
    }

    /** #355: the hub leaves out the readings from before the clock was set back; the next one goes live at once. */
    @Test fun afterTheClockIsSetBackTheNextReadingIsLiveAtOnce() {
        val old = listOf(reading(now - 7200, 130), reading(now - 60, 110))
        publisher.onReadings(s, old, now)
        val back = now - 3600
        assertTrue(live(publisher.onReadings(s, old.take(1), back + 60)).isEmpty())
        val hub = old.take(1) + reading(back + 300, 62)
        assertEquals(listOf(62), live(publisher.onReadings(s, hub, back + 300)).map { it.reading!!.sgv })
        assertTrue("not again", live(publisher.onReadings(s, hub, back + 310)).isEmpty())
        // the old hour's chunk isn't sent again with the reading from before in it
        val chunks = publisher.republish(s, back + 320).map { ReadingsCodec.decodeChunk(decrypt(it.content)) }
        assertEquals(listOf(130, 62), chunks.flatMap { it.readings }.sortedBy { it.t }.map { it.sgv })
    }

    /** The chunk of an hour sent before the change counts as long ago: its next one doesn't wait for the clock. */
    @Test fun aChunkSentBeforeTheClockWasSetBackDoesntHoldTheNextOneBack() {
        publisher.onReadings(s, listOf(reading(now + 1200, 110)), now + 1200)
        val out = publisher.onReadings(s, listOf(reading(now + 60, 62)), now + 60)
        assertEquals(Wire.chunkD(s.sid, Wire.hourOf(now)), out.single { it.kind == Wire.KIND_DATA }.tag("d"))
        assertEquals(1, live(out).size)
    }

    private val hub = mutableListOf<Reading>()

    /** An hour that went out: which one (hours after [now]'s), and its `created_at` against the right time. */
    private data class Sent(val hour: Long, val ahead: Long)

    private fun List<SignedEvent>.hours(at: Long): List<Sent> {
        val hourOf = (-30L..30L).associateBy { Wire.chunkD(s.sid, Wire.hourOf(now) + it * Wire.HOUR) }
        return filter { it.kind == Wire.KIND_DATA }.map { Sent(hourOf.getValue(it.tag("d")!!), it.createdAt - at) }
    }

    /** The [minutes] after [now], a reading in each, with the clock [off] by so much. The hub leaves out what is ahead of it (#355). */
    private fun goesOn(minutes: IntRange, off: Long = 0): List<Sent> =
        minutes.flatMap { minute ->
            val at = now + minute * 60L
            hub += reading(at + off, 120)
            publisher.onReadings(s, hub.filter { it.t.epochSecond <= at + off }.sortedBy { it.t }, at + off).hours(at)
        }

    /** The hour that went out while the clock was ahead says a time no relay takes yet: that one alone, not every hour after it. */
    @Test fun anHourSentWithAClockAheadTakesNoOtherWithIt() {
        goesOn(-180..2)
        val wrong = goesOn(3..12, off = 12 * Wire.HOUR)
        assertTrue("the hour of now went out with it", wrong.any { it.hour == 0L && it.ahead > 11 * Wire.HOUR })
        val later = goesOn(13..160) + publisher.republish(s, now + 160 * 60).hours(now + 160 * 60)
        assertEquals(setOf(0L), later.filter { it.ahead > PublishReadings.FUTURE_SLACK }.map { it.hour }.toSet())
        assertEquals("each hour after it went out", setOf(1L, 2L, 3L), later.map { it.hour }.filter { it > 0 }.toSet())
    }

    /** The other way round: hours sent while the clock was behind say an early time, and are the latest again once it is right. */
    @Test fun aClockThatWasBehindLeavesNothingBehind() {
        goesOn(-180..2)
        goesOn(3..12, off = -12 * Wire.HOUR)
        publisher.republish(s, now + 12 * 60 - 12 * Wire.HOUR)
        val at = now + 160 * 60
        val later = goesOn(13..160)
        assertTrue(later.all { it.ahead <= PublishReadings.FUTURE_SLACK })
        val again = publisher.republish(s, at).hours(at)
        assertEquals("the newest first", again.sortedByDescending { it.hour }, again)
        assertEquals("in time too", again.sortedByDescending { it.ahead }, again)
        assertEquals("each its own second", again.size, again.map { it.ahead }.toSet().size)
        assertTrue(again.first().hour == 3L && again.first().ahead in 0..PublishReadings.FUTURE_SLACK)
    }

    @Test fun republishedChunksHaveStrictlyIncreasingCreatedAt() {
        publisher.onReadings(s, listOf(reading(now - 3700, 100)), now)
        val first = publisher.republish(s, now).single()
        val second = publisher.republish(s, now).single()
        assertTrue(second.createdAt > first.createdAt)
    }
}
