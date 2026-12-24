// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.at
import app.mauri.sukrara.core.model.nextPhaseAt
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The card's badge decides the warm-up with THE numbers and rule (contracts/sensor/life.json), as the alerts do. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SensorTimingFixtureTest {
    private val file = Json.parseToJsonElement(Contracts.file("sensor/life.json").readText()).jsonObject

    @Test
    fun badgeWarmsUpLikeTheAlerts() {
        val now = 1_800_000_000L
        for (e in file["cases"]!!.jsonArray) {
            val c = e.jsonObject
            val start = now + c["start"]!!.jsonPrimitive.long
            val warmupEnd = now + c["warmupEnd"]!!.jsonPrimitive.long
            val latest =
                c["latest"]
                    ?.takeIf { it !is JsonNull }
                    ?.jsonPrimitive
                    ?.longOrNull
                    ?.let { now + it }
            val want = c["expect"]!!.jsonObject["warming"]!!.jsonPrimitive.boolean
            val info = SensorInfo(start, start + SensorTiming.DEFAULT_WEAR_MIN * 60L, warmupEnd)
            assertEquals(c["name"]!!.jsonPrimitive.content, want, SensorLife.warming(info, latest, now))
        }
    }

    /** The card, whatever its sensor's source: past its end while its readings come, ended once they stopped (`phases`). */
    @Test
    fun badgeEndsWhenTheReadingsStop() {
        val now = 1_800_000_000L
        val words = Scenes.words()
        for (e in file["phases"]!!.jsonArray) {
            val c = e.jsonObject

            fun at(k: String) = (c[k] as? JsonPrimitive)?.longOrNull?.let { now + it }
            val info =
                SensorInfo(
                    at("start")!!,
                    at("end")!!,
                    at("warmupEnd")!!,
                    endedAtS = at("said"),
                    sourceStartS = at("sourceStart"),
                    shownUntilS = at("shown"),
                )
            val look = SensorBadge.look(info, now, at("latest"), words)!!
            val want = c["expect"]!!.jsonPrimitive.content
            val name = c["name"]!!.jsonPrimitive.content
            assertEquals(name, want == "past_end", look.pastEnd)
            assertEquals(name, want == "ended", look.ended)
            assertEquals(name, want == "warming", look.warmup != null)
        }
    }

    /** A card drawn once redraws at each minute past the end, then when the readings have stopped; nothing after that. */
    @Test
    fun aCardPastItsEndSaysWhenItChanges() {
        val end = 1_800_000_000L
        val info = SensorInfo(end - 15 * 86_400L, end)
        assertEquals(end, sensorNextChangeAt(info, end - 30, end - 20))
        assertEquals(end + 60, sensorNextChangeAt(info, end - 30, end))
        assertEquals(end + 180, sensorNextChangeAt(info, end + 100, end + 130))
        assertEquals("the readings stopped at the end", end + 871, sensorNextChangeAt(info, end - 30, end + 850))
        assertEquals("an hour at a time", end + 3 * 3600L, sensorNextChangeAt(info, end + 10_200, end + 10_260))
        assertEquals(null, sensorNextChangeAt(info, end - 30, end + 871))
        val started = info.copy(sourceStartS = end + 7000)
        assertEquals("the source just started: its wait", end + 7901, sensorNextChangeAt(started, end - 30, end + 7200))
    }

    /** The Dexcom app still shows the number (docs/56): no card says *ended* before that word is over, and each redraws then. */
    @Test
    fun aNumberStillShownPutsOffEnded() {
        val now = 1_800_000_000L
        val end = Instant.ofEpochSecond(now - 7_200)
        val latest = now - 1_200
        val shows = SensorState.PastEnd(end).at(latest, now, shownUntilS = now + 600)
        assertEquals(SensorState.PastEnd(end, shownUntil = Instant.ofEpochSecond(now + 600)), shows)
        assertEquals(false, shows.faceSensor(latest, now)!!.ended)
        assertEquals(now + 600, shows.nextPhaseAt(latest, now))
        assertEquals(SensorState.Ended, shows.at(latest, now + 600))
        assertEquals("a card drawn before knows the moment too", true, shows.faceSensor(latest, now + 600)!!.ended)
        assertEquals("the source said it ended", SensorState.Ended, SensorState.Ended.at(latest, now, shownUntilS = now + 600))
        assertEquals("without the word, as any source", SensorState.Ended, SensorState.PastEnd(end).at(latest, now))
    }

    /** The hub's states get the defaults: a warm-up starts the default warm-up before its end; an active sensor never warms. */
    @Test
    fun hubStatesUseTheDefaults() {
        val ready = Instant.ofEpochSecond(1_800_000_000L)
        val warming = SensorState.WarmingUp(ready).cardInfo()!!
        assertEquals(ready.epochSecond - SensorTiming.DEFAULT_WARMUP_MIN * 60L, warming.startS)
        assertEquals(warming.startS + SensorTiming.DEFAULT_WEAR_MIN * 60L, warming.endS)
        val active = SensorState.Active(ready).cardInfo()!!
        assertEquals(ready.epochSecond - SensorTiming.DEFAULT_WEAR_MIN * 60L, active.startS)
        assertFalse(SensorLife.warming(active, latestT = ready.epochSecond - 60, now = ready.epochSecond))
    }

    /** A new sensor paired while the last one still sent: the last one's readings, newer than its start, don't end its warm-up. */
    @Test
    fun theLastSensorsReadingDoesNotEndTheWarmUp() {
        val ready = Instant.ofEpochSecond(1_800_000_000L)
        val paired = ready.minusSeconds(40 * 60)
        val warming = SensorState.WarmingUp(ready, "B", from = paired)
        val info = warming.cardInfo()!!
        assertEquals("its other dates stay", SensorState.WarmingUp(ready, "B").cardInfo()!!.endS, info.endS)
        val now = ready.epochSecond - 30 * 60
        assertEquals(true, SensorLife.warming(info, latestT = paired.epochSecond - 60, now = now))
        assertFalse("its own first reading", SensorLife.warming(info, latestT = now - 10, now = now))
        val unpaired = SensorState.WarmingUp(ready, "B").cardInfo()!!
        assertFalse("without it, any reading since the start", SensorLife.warming(unpaired, paired.epochSecond - 60, now))
    }

    /** #343: a source that has just started has no reading yet: no card says that the sensor ended, and each redraws after the wait. */
    @Test
    fun noReadingYetIsNotEnded() {
        val now = 1_800_000_000L
        val end = Instant.ofEpochSecond(now - 7_200)
        for (latest in listOf(null, now - 3_600)) {
            val waiting = SensorState.PastEnd(end, "A").at(latest, now, sourceStartS = now)
            assertEquals(SensorState.PastEnd(end, "A", Instant.ofEpochSecond(now)), waiting)
            assertEquals(false, waiting.faceSensor(latest, now)!!.ended)
            assertEquals(now + 901, waiting.nextPhaseAt(latest, now, now))
            assertEquals(SensorState.Ended, waiting.at(latest, now + 901, now))
            assertEquals("a card drawn before knows the moment too", true, waiting.faceSensor(latest, now + 901)!!.ended)
        }
        assertEquals("a reading since", SensorState.PastEnd(end, "A"), SensorState.PastEnd(end, "A").at(now + 60, now + 70, now))
        assertEquals("the source said it ended", SensorState.Ended, SensorState.Ended.at(null, now, now))
        assertEquals("a clock set back", SensorState.Ended, SensorState.PastEnd(end).at(null, now, now + 3_600))
    }
}
