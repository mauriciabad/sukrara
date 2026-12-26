// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertNote
import app.mauri.sukrara.core.model.AlertNoteType
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.feature.treatments.AlertHints
import app.mauri.sukrara.feature.treatments.LocalTreatmentSync
import app.mauri.sukrara.feature.treatments.QuietRules
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.integrations.garmin.ConnectIqPort
import app.mauri.sukrara.integrations.garmin.GarminApp
import app.mauri.sukrara.integrations.garmin.GarminLink
import app.mauri.sukrara.integrations.garmin.IqDevice
import app.mauri.sukrara.integrations.garmin.IqSend
import app.mauri.sukrara.integrations.garmin.NotLogged
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchLogged
import app.mauri.sukrara.integrations.garmin.WatchPayload
import app.mauri.sukrara.integrations.garmin.WatchWrites
import app.mauri.sukrara.integrations.localserver.HttpRequest
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * What a person logs and mutes on the watch, all the way through the phone's own store and log (#429: the store refused the
 * key's name, the refusal was swallowed, and every test had a store that takes any name). The phone makes its key, the push
 * carries it, what the watch signs with it is taken once, and what had waited on the watch since before it isn't.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class WatchSignsTest {
    @get:Rule
    val sentLog = SentLog()

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** The phone's Sukrara was just updated to the version that makes the key. */
    private val clock = FakeClock(Instant.parse("2026-12-26T10:00:00Z"))
    private val log = InMemoryTreatmentsRepository()
    private val late = mutableListOf<NotLogged>()
    private val alarms = mutableListOf<String>()
    private val watch = Watch()

    /** A watch with Sukrara's app: it signs with the key of the last push. */
    private class Watch : ConnectIqPort {
        var key: String? = null

        override fun installed() = true

        override suspend fun devices() = listOf(IqDevice(7, "Venu 3", true))

        override suspend fun appVersion(
            device: IqDevice,
            app: String,
        ): Int? = if (app == GarminApp.App.id) 1 else null

        override suspend fun send(
            device: IqDevice,
            app: String,
            message: ByteArray,
        ): IqSend {
            Regex("[0-9a-f]{64}").find(message.decodeToString())?.let { key = it.value }
            return IqSend.Delivered
        }
    }

    private val controls =
        object : AlertControls {
            override suspend fun mute(
                kind: String,
                minutes: Int,
            ) {
                alarms += "$kind muted for $minutes min"
            }

            override suspend fun unmute(kind: String) {
                alarms += "$kind back"
            }

            override suspend fun remindLess(kind: String) {
                alarms += "$kind less often"
            }

            override suspend fun remindAsUsual(kind: String) {
                alarms += "$kind as usual"
            }

            override suspend fun muteAll(minutes: Int?) {
                alarms += "all muted for ${minutes ?: "good"}"
            }

            override suspend fun unmuteAll() {
                alarms += "all back"
            }
        }

    private fun TestScope.store() =
        DataModule(
            context,
            "test",
            TestDispatchers(UnconfinedTestDispatcher(testScheduler)),
            clock,
            secretBox = OpenBox,
            userUnlocked = { true },
        ).secureStore

    private fun TestScope.entries(): WatchTreatments {
        val hints =
            object : AlertHints {
                override fun kindFacts() = KindFacts.NONE

                override val quiet = flowOf(QuietRules.NONE)
            }
        val treatments =
            TreatmentsModule(
                log,
                LocalTreatmentSync(),
                clock,
                MutableStateFlow(GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)),
                InMemorySettingsRepository(),
                CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
                hints,
            )
        return WatchTreatments({ treatments }, { late += it }) { id -> late.removeAll { it.id == id } }
    }

    private fun TestScope.link(
        entries: WatchTreatments,
        glucose: MutableStateFlow<GlucoseState> = MutableStateFlow(GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)),
    ) =
        GarminLink(
            InMemorySettingsRepository(),
            glucose,
            log,
            InMemoryReadingsRepository(),
            watch,
            clock,
            StandardTestDispatcher(testScheduler),
            { SentLog.line(it) },
            fetchPort = 0,
            entries = entries,
            key = WatchKey(store(), clock),
            alerts = controls,
        ).also {
            it.start(backgroundScope)
            advanceTimeBy(GarminLink.SETTLE_MS + 1)
            runCurrent()
        }

    /** What the phone answers to [fields], signed as the watch signs them. */
    private fun GarminLink.write(
        path: String,
        vararg fields: Pair<String, String>,
    ): String {
        val key = checkNotNull(watch.key) { "no push brought the watch a key" }
        val bytes = key.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val body = fields.toMap() + ("mac" to WatchWrites.sign(bytes, fields.map { it.second })) + ("v" to "${WatchPayload.VERSION}")
        val json = JsonObject(body.mapValues { JsonPrimitive(it.value) }).toString()
        val a = writes.answer(HttpRequest("POST", path, emptyMap(), mapOf("content-type" to "application/json"), body = json))
        assertEquals("200 OK", a.status)
        return Json
            .parseToJsonElement(a.body)
            .jsonObject
            .getValue("r")
            .jsonPrimitive.content
    }

    private val now get() = clock.now().epochSecond

    private fun GarminLink.rapid(
        id: String,
        units: String,
        at: Long,
        late: Boolean? = null,
    ) = write(
        WatchWrites.ENTRIES,
        *listOfNotNull(
            "id" to id,
            "k" to "rapid",
            "a" to units,
            "t" to "$at",
            "s" to "$now",
            "f" to "0",
            late?.let { "late" to if (it) "1" else "0" },
        ).toTypedArray(),
    )

    private fun GarminLink.mute(
        id: String,
        side: String,
        minutes: String,
        pressed: Long?,
        act: String = "mute",
    ) = write(
        WatchWrites.MUTE,
        *listOfNotNull(
            "id" to id,
            "do" to act,
            "side" to side,
            "min" to minutes,
            "s" to "$now",
            pressed?.let { "c" to "$it" },
        ).toTypedArray(),
    )

    @Test
    fun `what waited on the watch since before the key is refused and told, what comes after is taken once`() =
        runTest {
            val entries = entries()
            val link = link(entries)
            // the day of the update: the watch sends all it kept
            assertEquals("when", link.rapid(OLD_DOSE, "4.5", now - 3600))
            assertEquals("a mute of today's watch app says no time", "when", link.mute(uuid(1), "all", "0", pressed = null))
            assertEquals("when", link.mute(uuid(2), "all", "0", pressed = now - 4 * 86_400))
            assertEquals("no dose came in by itself", 0, stored().size)
            assertEquals("no alert went quiet", emptyList<String>(), alarms)
            assertEquals(listOf(NotLogged(OLD_DOSE, "rapid", "4.5", now - 3600)), late)

            // from then on
            clock.advance(Duration.ofMinutes(20))
            assertEquals("stored", link.rapid(uuid(3), "2", now - 60))
            assertEquals("the answer was lost, so it comes again", "known", link.rapid(uuid(3), "2", now - 60))
            assertEquals("the phone was away for 15 min", "stored", link.rapid(uuid(4), "1", now - 900))
            assertEquals("done", link.mute(uuid(5), "low", "30", pressed = now - 2))
            assertEquals(listOf(1.0, 2.0), stored().map { it.amount })
            assertEquals(listOf("low muted for 30 min"), alarms)

            // the person says on the phone that the first one belongs in the log: at its own time, once
            val e = checkNotNull(late.single().entry())
            assertTrue(entries.add(e) is WatchLogged.Stored)
            assertTrue(entries.add(e) is WatchLogged.Known)
            assertEquals(listOf(4.5, 1.0, 2.0), stored().map { it.amount })
            assertTrue(stored().all { it.kind == TreatmentKind.RapidInsulin })
            link.stop()
        }

    /**
     * The key was made at 10:00 and Garmin Connect held the push back until 13:00. The dose of 12:00 said *Waiting for the phone*, so
     * the person logged it on the phone: the watch says that it waited for the key, and it isn't logged a second time.
     */
    @Test
    fun `a dose that waited for a key held back on its way isn't logged by itself`() =
        runTest {
            val entries = entries()
            val link = link(entries)
            clock.advance(Duration.ofHours(3))
            assertEquals("when", link.rapid(OLD_DOSE, "4.5", now - 3600, late = true))
            assertEquals("nothing counts twice", 0, stored().size)
            assertEquals("the phone lists it", listOf(NotLogged(OLD_DOSE, "rapid", "4.5", now - 3600)), late)
            // with the key, the wait is for the phone to be near: as ever, and so is one of before that is logged now
            assertEquals("stored", link.rapid(uuid(7), "1", now - 2 * 3600, late = false))
            assertEquals("stored", link.rapid(uuid(8), "2", now - 4 * 3600, late = false))
            assertTrue("a tap logs it", entries.add(checkNotNull(late.single().entry())) is WatchLogged.Stored)
            assertEquals(listOf(2.0, 1.0, 4.5), stored().sortedBy { it.at }.map { it.amount })
            link.stop()
        }

    /**
     * *Undo* on the watch while an entry waits: it was tried, and the watch never heard an answer, so its undo goes to the phone. Whatever
     * became of the entry there, it isn't in the log after it, and it isn't offered either.
     */
    @Test
    fun `what was taken back on the watch is nowhere on the phone, whichever came first`() =
        runTest {
            val link = link(entries())

            fun GarminLink.undo(id: String) = write(WatchWrites.UNDO, "id" to id, "s" to "$now")
            clock.advance(Duration.ofMinutes(20))
            assertEquals("its answer was lost", "stored", link.rapid(uuid(1), "2", now - 60, late = false))
            assertEquals("done", link.undo(uuid(1)))
            assertEquals("still on its way", "unknown", link.undo(uuid(2)))
            assertEquals("then it comes", "known", link.rapid(uuid(2), "3", now - 60, late = false))
            assertEquals("it waited for the key, and was listed", "when", link.rapid(uuid(3), "4", now - 3600, late = true))
            assertEquals(1, late.size)
            assertEquals("unknown", link.undo(uuid(3)))
            assertEquals("the phone doesn't offer it any more", emptyList<NotLogged>(), late)
            assertEquals("the watch's next try", "known", link.rapid(uuid(3), "4", now - 3600, late = true))
            assertEquals(emptyList<NotLogged>(), late)
            assertTrue("nothing of it counts", stored().all { it.deleted })
            // a mute that was on its way comes after the Unmute that took it back
            assertEquals("done", link.mute(uuid(4), "low", "0", pressed = now, act = "unmute"))
            assertEquals("when", link.mute(uuid(5), "low", "30", pressed = now - 20))
            assertEquals("done", link.mute(uuid(6), "high", "30", pressed = now - 20))
            assertEquals(listOf("low back", "high muted for 30 min"), alarms)
            link.stop()
        }

    @Test
    fun `an unmute that waited on the watch leaves what was muted on the phone since`() =
        runTest {
            val glucose = MutableStateFlow(GlucoseState.Initial.copy(spec = SourceSpec.YourSensor))
            val link = link(entries(), glucose)
            clock.advance(Duration.ofHours(3))
            val since = AlertNote(clock.now() - Duration.ofMinutes(20), AlertNoteType.Muted, "very_low", minutes = 120)
            val less = since.copy(type = AlertNoteType.RemindLess, kind = "high", minutes = null)
            glucose.value = glucose.value.copy(alerts = glucose.value.alerts.copy(lately = listOf(since, less)))

            fun GarminLink.back(
                n: Int,
                act: String,
                side: String,
                pressed: Long,
            ) = mute(uuid(n), side, "0", pressed, act)
            assertEquals("the lows were muted since", "when", link.back(1, "unmute", "low", now - 3600))
            assertEquals("and the highs asked to remind less", "when", link.back(2, "usual", "high", now - 3600))
            assertEquals("not muted, though", "done", link.back(3, "unmute", "high", now - 3600))
            assertEquals("and Mute all wasn't touched", "done", link.back(4, "unmute", "all", now - 3600))
            assertEquals("pressed after that mute", "done", link.back(5, "unmute", "low", now - 60))
            assertEquals(listOf("high back", "all back", "low back"), alarms)
            link.stop()
        }

    @Test
    fun `the watch keeps its key over a restart of the phone`() =
        runTest {
            link(entries()).stop()
            val first = watch.key
            watch.key = null
            clock.advance(Duration.ofDays(2))
            val link = link(entries())
            assertEquals(first, watch.key)
            // a phone that was off for the night: ordinary waiting
            assertEquals("stored", link.rapid(uuid(6), "3", now - 8 * 3600))
            link.stop()
        }

    @Test
    fun `the notification says what wasn't logged, and nothing of it on the lock screen`() {
        Channels.create(context)
        val two = listOf(NotLogged(OLD_DOSE, "rapid", "4.5", now), NotLogged(uuid(1), "carbs", "30", now - 60))
        NotLoggedNotice.show(context, two, clock.now())
        val nm = context.getSystemService(NotificationManager::class.java)
        val n = checkNotNull(shadowOf(nm).getNotification(NotificationIds.WATCH_NOT_LOGGED))
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, "4.5u rapid insulin" in text && "30g carbs" in text)
        assertEquals("Not logged from your watch", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertNull(n.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        NotLoggedNotice.cancel(context)
        assertNull(shadowOf(nm).getNotification(NotificationIds.WATCH_NOT_LOGGED))
    }

    private suspend fun stored() = log.since(Instant.EPOCH).first()

    private fun uuid(n: Int) = "4f8a2c1e-7b3d-4e5f-9a1b-2c3d4e5f6a7$n"

    private companion object {
        const val OLD_DOSE = "0b6c1f5e-8a1d-4f2e-9c3b-5d7e8f9a0b1c"
    }
}
