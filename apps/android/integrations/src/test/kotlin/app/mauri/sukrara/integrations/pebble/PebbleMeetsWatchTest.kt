// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.data.secure.SecretName
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchEntry
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchLogged
import app.mauri.sukrara.integrations.garmin.WatchPayloadSource
import app.mauri.sukrara.integrations.garmin.WatchUndone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * Where the two sides meet: what this phone's code really sends goes through the watch's real C (apps/pebble/shared, built for this
 * computer by apps/pebble/test/watch.sh and driven by test/phone.c), and what the watch asks, writes and answers comes back. Every
 * other test has a stand-in for one of them, and with those alone the watch once took each ring, answered, and never vibrated.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PebbleMeetsWatchTest {
    private val clock = FakeClock(Instant.parse("2026-11-16T10:09:36Z"))
    private val settings = InMemorySettingsRepository()
    private val posted = mutableListOf<String>()
    private val watch = Watch()
    private val glucose =
        MutableStateFlow(
            GlucoseState(
                spec = SourceSpec.YourSensor,
                latest = Reading(clock.now().minusSeconds(30), 62, null, SourceId.Libre3),
                recent = listOf(Reading(clock.now().minusSeconds(30), 62, null, SourceId.Libre3)),
                sensor = SensorState.Active(clock.now() + Duration.ofDays(5)),
                source = SourceStatus.NotStarted,
                alerts = AlertUiState(),
                link = null,
                monitoringStartedAt = clock.now() - Duration.ofDays(1),
            ),
        )

    /** The watch's program, with one of Sukrara's apps open: a message is taken when its C has taken it. */
    private class Watch : PebblePort {
        private val process = ProcessBuilder(program.path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val to = process.outputStream.bufferedWriter()
        private val from = process.inputStream.bufferedReader()
        var open: PebbleApp? = null

        fun say(line: String): String {
            to.write(line + "\n")
            to.flush()
            return checkNotNull(from.readLine()) { "the watch fell: $line" }
        }

        fun end() = process.destroy()

        override fun installed() = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Known)

        override suspend fun watches(app: PebblePhoneApp) = listOf(PebbleDevice("w1", "Pebble Time 2", "emery", open?.id))

        override fun changes(app: PebblePhoneApp): Flow<Unit> = flow { awaitCancellation() }

        override fun receive(on: Boolean) = Unit

        override suspend fun send(
            app: PebblePhoneApp,
            uuid: String,
            watch: String,
            parts: Map<Int, ByteArray>,
        ): PebbleSent =
            when {
                uuid != open?.id -> PebbleSent.Closed
                say("gets " + parts.entries.joinToString(" ") { "${it.key}=${WatchKey.hex(it.value)}" }) == "taken" -> PebbleSent.Taken
                else -> PebbleSent.Refused
            }

        override suspend fun open(
            app: PebblePhoneApp,
            uuid: String,
            watch: String,
        ) = false
    }

    private val entries =
        object : WatchEntries {
            val stored = mutableListOf<WatchEntry>()
            override val open = flowOf(true)

            override suspend fun add(e: WatchEntry): WatchLogged {
                val t = Treatment(e.id, e.kind, e.amount.toDouble(), e.at, modifiedAt = e.at, origin = TreatmentOrigin.Phone)
                if (stored.any { it.id == e.id }) return WatchLogged.Known(t)
                stored += e
                return WatchLogged.Stored(t)
            }

            override suspend fun undo(id: String) = WatchUndone.Unknown

            override suspend fun facts() = KindFacts.NONE
        }

    private val mutes = mutableListOf<String>()
    private val alerts =
        object : AlertControls {
            override suspend fun mute(
                kind: String,
                minutes: Int,
            ) {
                mutes += "$kind $minutes"
            }

            override suspend fun unmute(kind: String) = Unit

            override suspend fun remindLess(kind: String) = Unit

            override suspend fun remindAsUsual(kind: String) = Unit

            override suspend fun muteAll(minutes: Int?) = Unit

            override suspend fun unmuteAll() = Unit
        }

    @After fun tearDown() = watch.end()

    /** The link with [app] open on the watch, whose clock is [behind] the phone's: opened, it has asked and been answered. */
    private suspend fun TestScope.link(
        app: PebbleApp,
        behind: Long = 0,
    ): PebbleLink {
        val d = StandardTestDispatcher(testScheduler)
        settings.set(PebbleSettings.On, true)
        val link =
            PebbleLink(
                settings,
                { hasApp ->
                    WatchPayloadSource(
                        settings,
                        glucose,
                        InMemoryTreatmentsRepository(),
                        InMemoryReadingsRepository(),
                        clock,
                        d,
                        flowOf(null),
                        entries,
                        flowOf(emptyMap()),
                        flowOf(PumpState()),
                        { null },
                        hasApp,
                    )
                },
                watch,
                clock,
                d,
                {},
                entries,
                WatchKey(InMemorySecureStore(), clock, SecretName.PEBBLE_WATCH),
                alerts,
                InMemoryStateStore(PebbleMemory()),
                post = { kind -> posted.add(kind) },
            )
        link.start(backgroundScope)
        wait(5)
        watch.say("clock ${clock.now().epochSecond - behind}")
        watch.say("open ${PebblePlan.profiles.indexOf(app.profile?.key)}")
        watch.open = app
        link.moved()
        assertTrue("what it asks when it opens", link.brings(watch.say("asks")))
        wait(5)
        return link
    }

    private fun TestScope.wait(seconds: Int) {
        repeat(seconds) {
            clock.advance(Duration.ofSeconds(1))
            advanceTimeBy(1000)
        }
        runCurrent()
    }

    /** The Pebble app brings Sukrara what the watch sent. */
    private suspend fun PebbleLink.brings(request: String): Boolean {
        val b = request.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return message(PebblePhoneApp.Gravel, watch.open!!.id, "w1", mapOf(PebblePlan.KEY_REQUEST to b))
    }

    private fun PebbleLink.ring(kind: String): Boolean {
        val kept = takes(kind, locked = true, quiet = false)
        glucose.value = glucose.value.copy(alerts = AlertUiState(wristKinds = setOf(kind)))
        return kept
    }

    /** The watch's C drops a message it can't read whole, the glucose with it: what the phone sends instead of a broken key it has to take. */
    @Test
    fun theGlucoseComesWhateverElseOfThePayloadIsBroken() {
        val cases = Json.parseToJsonElement(Contracts.file("watchface/payload/cases.json").readText()).jsonObject
        var at = clock.now().epochSecond.toInt()
        for ((list, app) in listOf("cases" to PebbleApp.Hills, "app" to PebbleApp.App)) {
            val payload =
                plain(
                    cases
                        .getValue(list)
                        .jsonArray[0]
                        .jsonObject
                        .getValue("payload"),
                ) as Map<*, *>
            watch.say("open ${PebblePlan.profiles.indexOf(app.profile?.key)}")
            for ((i, f) in PebblePlan.fields.filter { app.profile?.key in it.profiles }.withIndex()) {
                at += 5
                watch.say("clock $at")
                val g = mapOf("t" to at - 30, "v" to 100 + i, "rate" to -1.0, "band" to 0, "deg" to 0.0, "old" to at + 270)
                val whole =
                    payload.entries.associate { (k, v) -> k as String to v } +
                        PebbleLink.faceToo(emptyMap(), 0) + mapOf("ring" to emptyList<Any>(), "sent" to at, "g" to g)
                val broken = whole + (f.key to if (f.key == "g") g + ("band" to Any()) else Any())
                val without = mutableListOf<String>()
                val bytes = PebblePacker.pack(broken) { without += it }
                assertEquals(listOf(f.key), without)
                assertEquals(f.key, "taken", watch.say("gets ${PebblePlan.KEY_PAYLOAD}=${WatchKey.hex(bytes)}"))
                assertEquals("$list without ${f.key}", "${100 + i} 0", watch.say("sees").substringBeforeLast(' '))
            }
        }
    }

    private fun plain(e: JsonElement): Any? =
        when (e) {
            is JsonNull -> null
            is JsonObject -> e.mapValues { plain(it.value) }
            is JsonArray -> e.map(::plain)
            is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.intOrNull ?: e.float
        }

    @Test
    fun aRingThePhoneKeepsToItselfVibratesTheFaceOnce() = ringsOnce(PebbleApp.Hills)

    @Test
    fun aRingThePhoneKeepsToItselfVibratesTheAppOnce() = ringsOnce(PebbleApp.App)

    private fun ringsOnce(app: PebbleApp) =
        runTest {
            val link = link(app)
            assertEquals("the glucose, fresh, and quiet", "62 0 0", watch.say("sees"))
            assertTrue(link.ring("low"))
            wait(30)
            assertEquals("it vibrated", 1, watch.say("sees").vibrations())
            assertEquals("so no notification says it too", emptyList<String>(), posted)
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 60, null, SourceId.Libre3))
            wait(5)
            assertEquals("the next reading is no ring", "60 0 1", watch.say("sees"))
        }

    @Test
    fun inTheWatchsQuietTimeItVibratesOnlyIfThePersonLetsIt() =
        runTest {
            val link = link(PebbleApp.Hills)
            watch.say("quiet 1")
            assertTrue(link.ring("very_low"))
            wait(30)
            assertEquals(0, watch.say("sees").vibrations())
            settings.set(PebbleSettings.ThroughQuiet, true)
            wait(1)
            assertTrue(link.ring("very_low"))
            wait(30)
            assertEquals(1, watch.say("sees").vibrations())
        }

    @Test
    fun anEntryIsStoredAsThePersonConfirmedItAndLeavesTheWatch() =
        runTest {
            // the watch is two minutes behind: the entry has the phone's time
            val link = link(PebbleApp.App, behind = 120)
            val now = clock.now().epochSecond
            watch.say("clock ${now - 120}")
            val request = watch.say("entry 0 45")
            repeat(2) { assertTrue("sent again, as when the answer is lost", link.brings(request)) }
            wait(5)
            val e = entries.stored.single()
            assertEquals(listOf(TreatmentKind.RapidInsulin, "4.5"), listOf(e.kind, e.amount))
            assertTrue("${e.at.epochSecond - now} s", e.at.epochSecond - now in -10..10)
            assertEquals("answered: stored, and nothing waits", "0 ${PebblePlan.answers.indexOf("stored")}", watch.say("waiting"))
        }

    @Test
    fun aMuteOnTheWatchMutesHere() =
        runTest {
            val link = link(PebbleApp.App)
            watch.say("clock ${clock.now().epochSecond}")
            // the lows, 30 min
            val request = watch.say("mute 0 1 30")
            repeat(2) { assertTrue(link.brings(request)) }
            wait(5)
            assertEquals("once", listOf("low 30"), mutes)
            assertEquals("0 ${PebblePlan.answers.indexOf("done")}", watch.say("waiting"))
        }

    private fun String.vibrations() = substringAfterLast(' ').toInt()

    companion object {
        private lateinit var program: File

        @BeforeClass
        @JvmStatic
        fun build() {
            val tests = File(Contracts.root.absoluteFile.parentFile, "apps/pebble/test")
            program = File.createTempFile("pebble", "watch")
            val cc =
                ProcessBuilder("sh", "$tests/watch.sh", program.path, "$tests/phone.c")
                    .redirectErrorStream(true)
                    .start()
            val said = cc.inputStream.bufferedReader().readText()
            check(cc.waitFor() == 0) { "the watch's C doesn't build here (it needs a C compiler): $said" }
        }

        @AfterClass
        @JvmStatic
        fun clean() {
            program.delete()
        }
    }
}
