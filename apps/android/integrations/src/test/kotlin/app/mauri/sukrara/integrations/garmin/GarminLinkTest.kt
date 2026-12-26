// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.LastTreatment
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.WatchDisplay
import app.mauri.sukrara.graph.id
import app.mauri.sukrara.graph.muteRuleOf
import app.mauri.sukrara.integrations.localserver.HttpAnswer
import app.mauri.sukrara.integrations.localserver.HttpRequest
import app.mauri.sukrara.integrations.omnipod.Omnipod5Pump
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class GarminLinkTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val clock = FakeClock(Instant.parse("2026-11-16T10:09:36Z"))

    /** Garmin Connect as the test sets it: the watches, whether the face is on them, what each send ends in. */
    private class FakePort : ConnectIqPort {
        var gcm = true
        var watches: List<IqDevice>? = listOf(IqDevice(7, "Descent Mk3i 43mm", true))
        var face = true

        /** The Connect IQ app ids on the watch ([face] off = none). */
        var apps = mutableSetOf(GarminApp.Aura.id)
        var version: Int? = 3
        var answers = ArrayDeque<IqSend>()

        /** What a send ends in once [answers] runs out; per app id in [answersFor] first. */
        var otherwise: IqSend = IqSend.Delivered
        val answersFor = HashMap<String, ArrayDeque<IqSend>>()
        val sent = ArrayList<Map<*, *>>()
        val sentTo = ArrayList<String>()

        override fun installed() = gcm

        override suspend fun devices() = watches

        /** How many app-info questions Garmin Connect was asked. */
        var asked = 0

        /** How long Garmin Connect takes over an app-info question, and over a message. */
        var infoMs = 0L
        var sendMs = 0L

        override suspend fun appVersion(
            device: IqDevice,
            app: String,
        ): Int? {
            asked++
            delay(infoMs)
            return if (face && app in apps) version else null
        }

        override suspend fun send(
            device: IqDevice,
            app: String,
            message: ByteArray,
        ): IqSend {
            sent += MonkeyCDecode.decode(message) as Map<*, *>
            sentTo += app
            delay(sendMs)
            return answersFor[app]?.removeFirstOrNull() ?: answers.removeFirstOrNull() ?: otherwise
        }
    }

    private fun state(vararg mgdl: Pair<Long, Int>) =
        GlucoseState(
            spec = SourceSpec.YourSensor,
            latest = mgdl.lastOrNull()?.let { reading(it) },
            recent = mgdl.map(::reading),
            sensor = SensorState.Active(clock.now() + Duration.ofDays(5)),
            source = SourceStatus.NotStarted,
            alerts = AlertUiState(),
            link = null,
            monitoringStartedAt = clock.now() - Duration.ofDays(1),
        )

    private fun reading(p: Pair<Long, Int>) = Reading(clock.now().plusSeconds(p.first), p.second, null, SourceId.Libre3)

    private fun TestScope.link(
        port: FakePort,
        glucose: MutableStateFlow<GlucoseState>,
        settings: InMemorySettingsRepository = InMemorySettingsRepository(),
        treatments: InMemoryTreatmentsRepository = InMemoryTreatmentsRepository(),
        key: WatchKey? = null,
        own: Map<Long, WatchDisplay> = emptyMap(),
        memory: WatchSettingsStore? = null,
        pump: PumpState = PumpState(),
        log: (String) -> Unit = {},
    ): GarminLink {
        val d = StandardTestDispatcher(testScheduler)
        return GarminLink(
            settings,
            glucose,
            treatments,
            InMemoryReadingsRepository(),
            port,
            clock,
            d,
            {
                SentLog.line(it)
                log(it)
            },
            fetchPort = 0,
            key = key,
            watchDisplays = flowOf(own),
            memory = memory,
            pump = flowOf(pump),
        ).also { it.start(backgroundScope) }
    }

    /** What the app's newest push says rings. */
    private fun FakePort.appRing() = (sent.last { it["p"] == GarminApp.App.key }["ring"] as List<*>).map { (it as Map<*, *>)["k"] }

    @Test
    fun whatTheRuntimePutsOnTheWristIsPushedAtOnce() =
        runTest {
            // #248: the wrist says what the runtime's wristKinds say (rang with the phone locked, not seen since); each
            // change reaches the app and the data field at once
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.App.id, GarminApp.Field.id) }
            val seen = AlertUiState(firingKinds = setOf("low"))
            val glucose = MutableStateFlow(state(-30L to 62).copy(alerts = seen))
            link(port, glucose)
            settle()
            assertEquals("rang with the phone in the hand: the phone alone says it", emptyList<Any?>(), port.appRing())
            val before = port.sent.size
            glucose.value = glucose.value.copy(alerts = seen.copy(wristKinds = setOf("low")))
            settle()
            assertEquals("rang with the phone locked: the app and the field get it", before + 2, port.sent.size)
            assertEquals(listOf("low"), port.appRing())
            assertEquals(
                listOf("low"),
                (port.sent.last { it["p"] == GarminApp.Field.key }["ring"] as List<*>).map { (it as Map<*, *>)["k"] },
            )
            glucose.value = glucose.value.copy(alerts = seen)
            settle()
            assertEquals("unlocked: seen, quiet on the wrist", emptyList<Any?>(), port.appRing())
        }

    /** What each of [sent]'s messages says rings, and to whom. */
    private fun FakePort.rings() = sent.map { m -> m["p"] to (m["ring"] as List<*>?)?.map { (it as Map<*, *>)["k"] } }

    /** The owner, 24 December: the watch buzzes for a kind that comes, so an alert that rings again goes for a moment first. */
    @Test
    fun anAlertThatNobodyHeardGoesAndComesBackAtEachTry() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Aura.id, GarminApp.App.id, GarminApp.Field.id) }
            val up = AlertUiState(firingKinds = setOf("low", "falling_fast"), wristKinds = setOf("low", "falling_fast"))
            val glucose = MutableStateFlow(state(-30L to 62).copy(alerts = up))
            link(port, glucose)
            settle()
            val both = listOf("low", "falling_fast")
            assertEquals("a new alert", listOf("app" to both, "field" to both, "face" to null), port.rings())
            for (n in 1..2) {
                port.sent.clear()
                glucose.value = glucose.value.copy(alerts = up.copy(wristAgain = mapOf("low" to n)))
                settle()
                val gone = listOf("falling_fast")
                assertEquals("try $n", listOf("app" to gone, "app" to both, "field" to gone, "field" to both, "face" to null), port.rings())
                // a watch that finds both waiting keeps the newer one
                for (app in listOf("app", "field")) {
                    val (first, whole) = port.sent.filter { it["p"] == app }.map { it["sent"] as Int }
                    assertTrue("$first, $whole", first < whole)
                }
            }
            // the next reading, or the phone was heard after all: no new try
            port.sent.clear()
            glucose.value = state(-30L to 62, 30L to 61).copy(alerts = up.copy(wristAgain = mapOf("low" to 2)))
            settle()
            assertEquals(listOf("face" to null, "app" to both, "field" to both), port.rings())
        }

    /** Seen on the phone, which took it off the wrist, and tried again with the phone locked: it is new there as it is. */
    @Test
    fun aTryOfAnAlertThatTheWatchDoesNotHaveIsOneMessage() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Field.id) }
            val seen = AlertUiState(firingKinds = setOf("low"))
            val glucose = MutableStateFlow(state(-30L to 62).copy(alerts = seen))
            link(port, glucose)
            settle()
            port.sent.clear()
            glucose.value = glucose.value.copy(alerts = seen.copy(wristKinds = setOf("low"), wristAgain = mapOf("low" to 1)))
            settle()
            assertEquals(listOf("field" to listOf("low")), port.rings())
        }

    @Test
    fun aTryWhoseMessageFailedIsSentAgainFromThere() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Field.id) }
            val up = AlertUiState(firingKinds = setOf("low"), wristKinds = setOf("low"))
            val glucose = MutableStateFlow(state(-30L to 62).copy(alerts = up))
            link(port, glucose)
            settle()
            port.sent.clear()
            port.answers = ArrayDeque(listOf(IqSend.Delivered, IqSend.Failed(5)))
            glucose.value = glucose.value.copy(alerts = up.copy(wristAgain = mapOf("low" to 1)))
            settle()
            advanceTimeBy(20_000)
            runCurrent()
            assertEquals(listOf("field" to emptyList(), "field" to listOf("low"), "field" to listOf("low")), port.rings())
            // the first one lost: the second would be no news, so it waits for that
            port.sent.clear()
            port.answers = ArrayDeque(listOf(IqSend.Failed(5)))
            glucose.value = glucose.value.copy(alerts = up.copy(wristAgain = mapOf("low" to 2)))
            settle()
            assertEquals(listOf("field" to emptyList<String>()), port.rings())
            advanceTimeBy(20_000)
            runCurrent()
            assertEquals(listOf("field" to emptyList(), "field" to emptyList(), "field" to listOf("low")), port.rings())
        }

    /** Sukrara started again meanwhile: what the watch has isn't known, and it may have the alert already. */
    @Test
    fun aTryInANewProcessGoesAndComesBackToo() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Field.id) }
            val up = AlertUiState(firingKinds = setOf("low"), wristKinds = setOf("low"), wristAgain = mapOf("low" to 1))
            link(port, MutableStateFlow(state(-30L to 62).copy(alerts = up)))
            settle()
            assertEquals(listOf("field" to emptyList(), "field" to listOf("low")), port.rings())
        }

    @Test
    fun anAlertGoesToTheAppsThatSayItBeforeTheFace() =
        runTest {
            // Garmin Connect sends one message at a time: a change of what rings goes to the app and the data field
            // first, then the face; an unchanged ring keeps the usual order
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Aura.id, GarminApp.App.id, GarminApp.Field.id) }
            val seen = AlertUiState(firingKinds = setOf("high"))
            val glucose = MutableStateFlow(state(-30L to 210).copy(alerts = seen))
            link(port, glucose)
            settle()
            assertEquals(listOf("face", "app", "field"), port.sent.map { it["p"] })
            port.sent.clear()
            glucose.value = glucose.value.copy(alerts = seen.copy(wristKinds = setOf("high")))
            settle()
            assertEquals("rang with the phone locked", listOf("app", "field", "face"), port.sent.map { it["p"] })
            port.sent.clear()
            glucose.value = state(-30L to 210, 30L to 214).copy(alerts = seen.copy(wristKinds = setOf("high")))
            settle()
            assertEquals("the next reading, the same alert", listOf("face", "app", "field"), port.sent.map { it["p"] })
            port.sent.clear()
            glucose.value = glucose.value.copy(alerts = seen)
            settle()
            assertEquals("unlocked: the wrist goes quiet first", listOf("app", "field", "face"), port.sent.map { it["p"] })
        }

    @Test
    fun eachWatchGetsTheAppWithItsOwnValuesAndItsId() =
        runTest {
            val port =
                FakePort().apply {
                    watches = listOf(IqDevice(7, "Descent Mk3i 43mm", true), IqDevice(8, "Venu 3", true))
                    apps = mutableSetOf(GarminApp.App.id)
                }
            val own = WatchDisplay(hours = 3, side = false, reportDays = 7, ringOrder = RingSpec.DEFAULT_RING_ORDER.reversed())
            val link = link(port, MutableStateFlow(state(-30L to 112)), own = mapOf(8L to own))
            settle()
            val byWatch = port.sent.associateBy { it["w"] }
            assertEquals(setOf("7", "8"), byWatch.keys)
            val ds7 = byWatch.getValue("7")["ds"] as Map<*, *>
            val ds8 = byWatch.getValue("8")["ds"] as Map<*, *>
            // watch 7 follows the app; watch 8 has its own chart time, % column, report period and ring order
            assertEquals(12, ds7["hours"])
            assertEquals(true, ds7["side"])
            assertEquals(14, byWatch.getValue("7")["repD"])
            assertEquals(3, ds8["hours"])
            assertEquals(false, ds8["side"])
            assertEquals(7, byWatch.getValue("8")["repD"])
            assertEquals(RingSpec.DEFAULT_RING_ORDER.reversed().map { it.ordinal }, byWatch.getValue("8")["ro"])

            // the fetch: the asking watch's own values by its w; never w itself
            fun fetch(w: String?) =
                link.answer(HttpRequest("GET", "sukrara/app", w?.let { mapOf("w" to it) } ?: emptyMap(), emptyMap())).body
            assertTrue(fetch("8").contains("\"repD\":7"))
            assertTrue(fetch("7").contains("\"repD\":14"))
            assertFalse(fetch("8").contains("\"w\":\"8\""))
            // without w and two watches with the app: the app's own values
            assertTrue(fetch(null).contains("\"repD\":14"))
            link.stop()
        }

    /** Watch 7's own *Last treatment* [own7] over the app's [app]; watch 8 the same as the app: what each one's app and face get. */
    private suspend fun TestScope.lastByWatch(
        app: Boolean,
        own7: Boolean,
    ): FakePort {
        val port =
            FakePort().apply {
                watches = listOf(IqDevice(7, "Descent Mk3i 43mm", true), IqDevice(8, "Venu 3", true))
                apps = mutableSetOf(GarminApp.App.id, GarminApp.Aura.id)
            }
        val settings = InMemorySettingsRepository()
        settings.set(GraphSettings.Last, app)
        val treatments = InMemoryTreatmentsRepository()
        treatments.upsertIfNewer(TreatmentRecord(treatment("r1", TreatmentKind.RapidInsulin, 3.0, 600)))
        link(port, MutableStateFlow(state(-30L to 180)), settings, treatments, own = mapOf(7L to WatchDisplay(lastOn = own7)))
        return port
    }

    private fun FakePort.appLast(w: String) = sent.last { it["p"] == GarminApp.App.key && it["w"] == w }["last"]

    @Test
    fun theAppsLastTreatmentFollowsTheWatchsOwnSwitch() =
        runTest {
            // watch 7 has its own Last treatment off, the app's is on: no last on 7, the app's rule on 8
            val off = lastByWatch(app = true, own7 = false)
            settle()
            assertNull(off.appLast("7"))
            assertEquals(listOf("rapid"), ((off.appLast("8") as Map<*, *>)["items"] as List<*>).map { (it as Map<*, *>)["k"] })
            // the face's treatment field is its own: it travels whatever the card's switch says
            assertTrue(off.sent.filter { it["p"] == GarminApp.Aura.profile.key }.all { it["last"] != null })
        }

    @Test
    fun aWatchsOwnLastTreatmentOnShowsItWhileTheAppsIsOff() =
        runTest {
            val on = lastByWatch(app = false, own7 = true)
            settle()
            assertNotNull(on.appLast("7"))
            assertNull(on.appLast("8"))
        }

    @Test
    fun aFetchWithoutItsIdIsTheOneWatchWithTheApp() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.App.id) }
            val link = link(port, MutableStateFlow(state(-30L to 112)), own = mapOf(7L to WatchDisplay(reportDays = 30)))
            settle()
            val body = link.answer(HttpRequest("GET", "sukrara/app", emptyMap(), emptyMap())).body
            assertTrue(body.contains("\"repD\":30"))
            link.stop()
        }

    @Test
    fun eachSukraraAppGetsItsOwnProfileAndOnlyTheAppTheKey() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Aura.id, GarminApp.App.id, GarminApp.Field.beta) }
            val key = WatchKey(InMemorySecureStore(), clock)
            val link = link(port, MutableStateFlow(state(-30L to 112)), key = key)
            settle()
            // the field's beta id is the one on the watch: it is pushed to, its public id isn't
            assertEquals(listOf(GarminApp.Aura.id, GarminApp.App.id, GarminApp.Field.beta), port.sentTo)
            assertEquals(listOf("face", "app", "field"), port.sent.map { it["p"] })
            assertTrue(port.sent.all { it["v"] == WatchPayload.VERSION })
            assertEquals(WatchKey.hex(key.get()!!), port.sent[1]["key"])
            assertNull(port.sent[0]["key"])
            assertNull(port.sent[2]["key"])
            assertEquals(216, WatchHistory.unpack(port.sent[1]["hist"] as String).size)
            assertEquals(36, WatchHistory.unpack(port.sent[2]["hist"] as String).size)
            val w =
                link.state.value.watches
                    .single()
            assertEquals(true, w.has(GarminApp.App))
            assertEquals(true, w.has(GarminApp.Field))
            assertTrue(link.state.value.fetchOpen)
            // the fetch: each app's own profile, never the key
            val app = link.answer(HttpRequest("GET", "sukrara/app", emptyMap(), emptyMap()))
            assertTrue(app.status.startsWith("200"))
            assertTrue(app.body.contains("\"p\":\"app\""))
            assertFalse(app.body.contains("\"key\""))
            assertTrue(link.answer(HttpRequest("GET", "sukrara/field", emptyMap(), emptyMap())).body.contains("\"p\":\"field\""))
            // every watch face, Sukrara's or another's, fetches the one face profile
            assertTrue(link.answer(HttpRequest("GET", "sukrara/face", emptyMap(), emptyMap())).body.contains("\"p\":\"face\""))
            // every push and every fetch's answer as schema.json describes it
            port.sent.forEach { PayloadSchema.assertValid("the push of ${it["p"]}", GarminLink.json(it)) }
            for (path in listOf("sukrara/face", "sukrara/app", "sukrara/field")) {
                val body = link.answer(HttpRequest("GET", path, emptyMap(), emptyMap())).body
                PayloadSchema.assertValid("the fetch of $path", Json.parseToJsonElement(body))
            }
            assertEquals(HttpAnswer.NOT_FOUND, link.answer(HttpRequest("GET", "sukrara/aura", emptyMap(), emptyMap())))
            assertEquals(HttpAnswer.NOT_FOUND, link.answer(HttpRequest("GET", "sukrara/other", emptyMap(), emptyMap())))
            link.stop()
        }

    /** #429: the glucose never waits for the key, but its absence is said, once, and each push asks again. */
    @Test
    fun withoutAKeyTheAppStillGetsItsGlucoseAndTheLinkSaysWhatDoesntWork() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.App.id) }
            var why: Exception? = IllegalArgumentException("unknown secret")
            val memory = InMemorySecureStore()
            val secure =
                object : SecureStore by memory {
                    override suspend fun read(name: String): ByteArray? = why?.let { throw it } ?: memory.read(name)
                }
            val glucose = MutableStateFlow(state(-30L to 112))
            val lines = ArrayList<String>()
            val link = link(port, glucose, key = WatchKey(secure, clock), log = { lines += it })
            settle()
            assertNull(port.sent.single()["key"])
            assertTrue(link.state.value.keyless)
            glucose.value = state(-30L to 112, 30L to 114)
            settle()
            assertEquals(2, port.sent.size)
            assertEquals(
                listOf("no key for the watch (IllegalArgumentException): it can't log or mute here"),
                lines.filter { "key" in it },
            )
            why = null
            glucose.value = state(-30L to 112, 30L to 114, 90L to 116)
            settle()
            assertEquals(64, (port.sent.last()["key"] as String).length)
            assertFalse(link.state.value.keyless)
            assertEquals("the watch's key is there again", lines.last { "key" in it })
            assertTrue("never the key itself", lines.none { (port.sent.last()["key"] as String) in it })
            link.stop()
        }

    @Test
    fun aFailedAppIsRetriedAloneAndTheOthersAreNotSentAgain() =
        runTest {
            val port =
                FakePort().apply {
                    apps = mutableSetOf(GarminApp.Aura.id, GarminApp.App.id)
                    answersFor[GarminApp.App.id] = ArrayDeque(listOf(IqSend.Failed(IqSend.DURING_TRANSFER)))
                }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertEquals(listOf(GarminApp.Aura.id, GarminApp.App.id), port.sentTo)
            val w = {
                link.state.value.watches
                    .single()
            }
            assertTrue(w().link(GarminApp.App)!!.failed != null)
            assertTrue(w().link(GarminApp.Aura)!!.delivered != null)
            // the watch line: a delivery to one app is a delivery
            assertNull(w().failingSince)
            advanceTimeBy(15_001)
            assertEquals(listOf(GarminApp.Aura.id, GarminApp.App.id, GarminApp.App.id), port.sentTo)
            assertTrue(w().link(GarminApp.App)!!.delivered != null)
            link.stop()
        }

    @Test
    fun aWatchWithOnlyTheDataFieldOpensThePort() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Field.id) }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertEquals(listOf(GarminApp.Field.id), port.sentTo)
            assertTrue(link.state.value.fetchOpen)
            assertEquals(
                false,
                link.state.value.watches
                    .single()
                    .has(GarminApp.Aura),
            )
            link.stop()
        }

    private fun treatment(
        id: String,
        kind: TreatmentKind,
        amount: Double,
        agoS: Long,
    ): Treatment {
        val at = clock.now().minusSeconds(agoS)
        return Treatment(id, kind, amount, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
    }

    /** What the face shows at [s] (phone time) from a payload's `last`: README "On the watch". */
    private fun shown(
        last: Map<*, *>?,
        s: Long,
    ): List<Pair<Any?, Double>>? {
        var step = last
        while (step != null) {
            val until = step["until"] as Int
            if (until == WatchPayload.NEVER || s < until) {
                return (step["items"] as List<*>).map { (it as Map<*, *>)["k"] to (it["a"] as Float).toDouble() }
            }
            step = step["next"] as Map<*, *>?
        }
        return null
    }

    /** Past the link's settle time: a changed payload is sent. */
    private fun TestScope.settle() {
        advanceTimeBy(GarminLink.SETTLE_MS + 1)
        runCurrent()
    }

    @Test
    fun aReadingThatChangesThePayloadTwiceSendsOneMessage() =
        runTest {
            val port = FakePort()
            val glucose = MutableStateFlow(state(-30L to 112))
            link(port, glucose)
            settle()
            assertEquals(1, port.sent.size)
            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(-90L to 112, -30L to 115)
            advanceTimeBy(1_000)
            glucose.value = glucose.value.copy(alerts = AlertUiState(status = CardStatus.Needed(false)))
            settle()
            assertEquals(2, port.sent.size)
            assertEquals("needed", (port.sent[1]["st"] as Map<*, *>)["k"])
        }

    /** The wrist's *Insulin* pill goes as the card's *Take insulin* does (#315). */
    @Test
    fun noInsulinAskedOnTheWristWhileThePumpMayCorrect() =
        runTest {
            fun sent(
                automation: Automation?,
                ageS: Long,
                suspended: Pair<SuspendWhy, Long?>? = null,
            ): Any? {
                val t = clock.now().epochSecond - ageS
                val delivery =
                    suspended?.let { (why, until) ->
                        PumpDeliveryNow(DeliveryKind.Suspended, why, until = until?.let { clock.now().epochSecond + it }, t = t)
                    }
                val pump =
                    PumpState(
                        source = Omnipod5Pump.INFO,
                        status = PumpStatus(t, automation = automation?.let { PumpAutomation(it, t = t) }, delivery = delivery),
                    )
                val port = FakePort()
                link(port, MutableStateFlow(state(-30L to 202).copy(alerts = AlertUiState(status = CardStatus.Needed(false)))), pump = pump)
                settle()
                return port.sent.last()["st"]
            }
            assertNull("automatic", sent(Automation.Automatic, 60))
            assertNull("unknown", sent(Automation.Unknown, 60))
            assertNull("never said (Medtrum)", sent(null, 60))
            assertNull("old", sent(Automation.Manual, 7_200))
            assertEquals("needed", (sent(Automation.Manual, 60) as Map<*, *>)["k"])
            // the card says *Insulin stopped* / *Delivery stopped* there; a pause with time left asks as always
            assertNull("a pause past its end", sent(Automation.Manual, 60, SuspendWhy.Person to -600L))
            assertNull("the pump stopped itself", sent(Automation.Manual, 60, SuspendWhy.Fault to null))
            assertEquals("needed", (sent(Automation.Automatic, 60, SuspendWhy.Person to 600L) as Map<*, *>)["k"])
        }

    @Test
    fun everyNewReadingGoesToTheWatchWithTheFace() =
        runTest {
            val port = FakePort()
            val glucose = MutableStateFlow(state(-30L to 112))
            val link = link(port, glucose)
            settle()
            assertEquals(1, port.sent.size)
            assertEquals(112, (port.sent[0]["g"] as Map<*, *>)["v"])
            val w =
                link.state.value.watches
                    .single()
            assertEquals(clock.now(), w.delivered)
            assertTrue(w.installed == true)

            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(-90L to 112, -30L to 115)
            settle()
            assertEquals(2, port.sent.size)
            assertEquals(115, (port.sent[1]["g"] as Map<*, *>)["v"])
        }

    @Test
    fun aLoggedDoseGoesToTheWatchWithItsEnd() =
        runTest {
            val port = FakePort()
            val treatments = InMemoryTreatmentsRepository()
            treatments.upsertIfNewer(TreatmentRecord(treatment("r1", TreatmentKind.RapidInsulin, 3.0, 600)))
            val quiet = AlertUiState(treatmentQuiet = TreatmentQuiet(rapidS = 3600, carbsS = 900))
            link(port, MutableStateFlow(state(-30L to 180).copy(alerts = quiet)), treatments = treatments)
            settle()
            val last = port.sent.single()["last"] as Map<*, *>
            assertEquals(listOf("rapid" to 3.0f), (last["items"] as List<*>).map { (it as Map<*, *>)["k"] to it["a"] })
            // the card keeps rapid insulin 4 h: the watch lets it go then by itself
            assertEquals((clock.now().epochSecond - 600 + 4 * 3600).toInt(), last["until"])
            assertNull(last["next"])
        }

    @Test
    fun theFacesTreatmentIsTheCardsSlotAtEveryMoment() {
        val now = clock.now().epochSecond
        val quiet = TreatmentQuiet(rapidS = 3600, carbsS = 900)
        val rapid = TreatmentKind.RapidInsulin
        val carbs = TreatmentKind.Carbs
        val cases =
            listOf(
                // a meal: insulin and carbs together
                Triple(quiet, CardStatus.None, listOf(treatment("r", rapid, 4.5, 600), treatment("c", carbs, 45.0, 600))),
                // a correction, then snacks: the carbs ride along while the insulin's quiet runs, then the newest kept
                Triple(
                    quiet,
                    CardStatus.None,
                    listOf(treatment("r", rapid, 2.0, 1800), treatment("c1", carbs, 60.0, 3000), treatment("c2", carbs, 20.0, 600)),
                ),
                // carbs covering a low past their own keep
                Triple(quiet, CardStatus.Taken(carbs, now - 300, now + 2400), listOf(treatment("c", carbs, 5.0, 300))),
                // no quiet rules: only the keeps; long-acting and notes never
                Triple(
                    TreatmentQuiet(),
                    CardStatus.None,
                    listOf(
                        treatment("l", TreatmentKind.LongInsulin, 18.0, 60),
                        treatment("n", TreatmentKind.Note, 0.0, 30),
                        treatment("r", rapid, 1.0, 9000),
                        treatment("c", carbs, 80.0, 3600),
                    ),
                ),
                Triple(quiet, CardStatus.None, listOf(treatment("l", TreatmentKind.LongInsulin, 18.0, 60))),
            )
        for ((q, status, trs) in cases) {
            val state = state(-30L to 120).copy(alerts = AlertUiState(status = status, treatmentQuiet = q))
            val last = WatchPayload.last(state, trs, now)
            val ends =
                generateSequence<Map<*, *>>(
                    last,
                ) { it["next"] as Map<*, *>? }.map { (it["until"] as Int).toLong() }.filter { it > 0 }
            val moments = (0..8 * 60).map { now + it * 60L } + ends.flatMap { sequenceOf(it - 1, it) }
            for (s in moments) {
                // the alert runtime's status as the watch counts it: a quiet after a treatment ends at its end
                val st = if (status is CardStatus.Taken && s >= status.until) CardStatus.None else status
                val card = LastTreatment.of(trs, muteRuleOf(state.alerts), st, s)?.let { i -> listOfNotNull(i.tr, i.carbs?.tr) }
                assertEquals("${trs.map { it.id }} at +${s - now} s", card?.map { it.kind.id to it.amount }, shown(last, s))
            }
        }
    }

    @Test
    fun theSameStateIsNotSentTwice() =
        runTest {
            val port = FakePort()
            val same = state(-30L to 112)
            val glucose = MutableStateFlow(same)
            link(port, glucose)
            settle()
            clock.advance(Duration.ofSeconds(20))
            glucose.value = same.copy()
            settle()
            assertEquals(1, port.sent.size)
        }

    @Test
    fun aLostMessageIsRetriedWithBackoffUntilItArrives() =
        runTest {
            val port =
                FakePort().apply { answers.addAll(listOf(IqSend.NoAnswer, IqSend.Failed(IqSend.DURING_TRANSFER), IqSend.Delivered)) }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertEquals(1, port.sent.size)
            assertTrue(
                link.state.value.watches
                    .single()
                    .noAnswer,
            )
            assertNull(
                link.state.value.watches
                    .single()
                    .delivered,
            )
            advanceTimeBy(15_001)
            assertEquals(2, port.sent.size)
            advanceTimeBy(29_000)
            assertEquals(2, port.sent.size)
            advanceTimeBy(1_001)
            assertEquals(3, port.sent.size)
            val w =
                link.state.value.watches
                    .single()
            assertFalse(w.noAnswer)
            assertTrue(w.delivered != null)
        }

    @Test
    fun stuckMessagesAreTriedEveryFiveMinutesUntilOneArrives() =
        runTest {
            val port = FakePort().apply { otherwise = IqSend.NoAnswer }
            val glucose = MutableStateFlow(state(-30L to 112))
            val link = link(port, glucose)
            val watch = {
                link.state.value.watches
                    .single()
            }
            settle()
            assertEquals(1, port.sent.size)
            // 16 min later it is stuck, but its last try was long ago: this reading goes
            clock.advance(Duration.ofMinutes(16))
            glucose.value = state(-30L to 113)
            settle()
            assertEquals(2, port.sent.size)
            assertTrue(watch().stuck(clock.now()))
            // a minute later: no try for this reading, nor retries
            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(-30L to 114)
            settle()
            advanceTimeBy(30_000)
            assertEquals(2, port.sent.size)
            // Send now tries at once
            link.sendNow()
            runCurrent()
            assertEquals(3, port.sent.size)
            // 5 min after the last try the next reading goes; once one arrives, every reading goes again
            port.otherwise = IqSend.Delivered
            clock.advance(Duration.ofMinutes(5))
            glucose.value = state(-30L to 115)
            settle()
            assertEquals(4, port.sent.size)
            assertFalse(watch().stuck(clock.now()))
            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(-30L to 116)
            settle()
            assertEquals(5, port.sent.size)
        }

    @Test
    fun theLogNamesGarminsFailure() {
        assertEquals("Failed FAILURE_DURING_TRANSFER", IqSend.Failed(5).toString())
        assertEquals("Failed FAILURE_DEVICE_NOT_CONNECTED", IqSend.Failed(IqSend.DEVICE_NOT_CONNECTED).toString())
        assertEquals("Failed -1", IqSend.Failed(-1).toString())
        assertEquals("NoAnswer", IqSend.NoAnswer.toString())
    }

    @Test
    fun aWatchWithoutTheFaceGetsNothing() =
        runTest {
            val port = FakePort().apply { face = false }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertEquals(0, port.sent.size)
            assertEquals(
                false,
                link.state.value.watches
                    .single()
                    .installed,
            )
            assertEquals(GarminStatus.NotInstalled, GarminStatus.of(link.state.value, clock.now()))
        }

    @Test
    fun aWatchAwayGetsNothingUntilItIsBack() =
        runTest {
            val port = FakePort().apply { watches = listOf(IqDevice(7, "Descent", false)) }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertEquals(0, port.sent.size)
            port.watches = listOf(IqDevice(7, "Descent", true))
            advanceTimeBy(60_001)
            assertEquals(1, port.sent.size)
            assertTrue(
                link.state.value.watches
                    .single()
                    .connected,
            )
        }

    @Test
    fun offSendsNothing() =
        runTest {
            val settings = InMemorySettingsRepository()
            settings.set(GarminLink.SETTING, false)
            val port = FakePort()
            val link = link(port, MutableStateFlow(state(-30L to 112)), settings)
            settle()
            assertEquals(0, port.sent.size)
            assertEquals(GarminStatus.Off, GarminStatus.of(link.state.value, clock.now()))
        }

    @Test
    fun theFetchOpensOnlyWhileAWatchHasTheFace() =
        runTest {
            val port = FakePort()
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertTrue(link.state.value.fetchOpen)
            link.stop()
        }

    @Test
    fun noFaceNoFetch() =
        runTest {
            val port = FakePort().apply { face = false }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertFalse(link.state.value.fetchOpen)
        }

    @Test
    fun withoutAnAnswerAboutTheFaceItStillPushesAndOpensTheFetchOnceAPushArrives() =
        runTest {
            val port = FakePort().apply { version = ConnectIqPort.NO_ANSWER }
            port.answers.add(IqSend.NoAnswer)
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            assertEquals(1, port.sent.size)
            assertNull(
                link.state.value.watches
                    .single()
                    .installed,
            )
            assertFalse(link.state.value.fetchOpen)
            advanceTimeBy(15_001)
            assertEquals(2, port.sent.size)
            assertTrue(link.state.value.fetchOpen)
            link.stop()
        }

    @Test
    fun aGarminConnectThatDoesntSayWhichAppsItHasNeverHidesTheWatch() =
        runTest {
            // #315: just started (an update), every app question runs into its 20 s, so a round of questions and sends
            // lasts longer than the minute to the next reading, which starts it again
            val port =
                FakePort().apply {
                    version = ConnectIqPort.NO_ANSWER
                    apps = GarminApp.entries.map { it.id }.toMutableSet()
                    infoMs = 20_000
                    sendMs = 3_000
                }
            val glucose = MutableStateFlow(state(-30L to 112))
            val link = link(port, glucose)
            settle()
            assertEquals(
                "while it is still being asked",
                listOf("Descent Mk3i 43mm"),
                link.state.value.watches
                    .map { it.name },
            )
            assertEquals(GarminStatus.Waiting, GarminStatus.of(link.state.value, clock.now()))
            for (i in 1..5) {
                advanceTimeBy(60_000)
                clock.advance(Duration.ofMinutes(1))
                glucose.value = state(-30L to 112 + i)
                runCurrent()
            }
            settle()
            val w =
                link.state.value.watches
                    .single()
            assertTrue("what arrived is kept", w.delivered != null)
            assertTrue("every app gets its turn", port.sentTo.containsAll(GarminApp.entries.map { it.id }))
            assertTrue("so the apps can fetch, and say their version", link.state.value.fetchOpen)
            link.stop()
        }

    private class Kept : StateStore<GarminWatches> {
        override val data = MutableStateFlow(GarminWatches())

        override suspend fun update(transform: (GarminWatches) -> GarminWatches) {
            data.value = transform(data.value)
        }
    }

    @Test
    fun aRestartWithGarminConnectSilentKeepsTheWatchsFetchOpen() =
        runTest {
            // #315: an update restarts Sukrara while Garmin Connect confirms nothing; the apps still fetch every 5 min
            val kept = Kept()
            val before = link(FakePort(), MutableStateFlow(state(-30L to 112)), memory = WatchSettingsStore(kept))
            settle()
            before.stop()
            assertEquals(mapOf(7L to setOf(GarminApp.Aura.id)), kept.data.value.apps)
            val silent =
                FakePort().apply {
                    version = ConnectIqPort.NO_ANSWER
                    otherwise = IqSend.NoAnswer
                }
            val after = link(silent, MutableStateFlow(state(-30L to 112)), memory = WatchSettingsStore(kept))
            settle()
            assertTrue(after.state.value.fetchOpen)
            after.stop()
            // Garmin Connect says it is gone: forgotten, and nothing listens
            val gone = link(FakePort().apply { face = false }, MutableStateFlow(state(-30L to 112)), memory = WatchSettingsStore(kept))
            settle()
            assertFalse(gone.state.value.fetchOpen)
            assertEquals(emptyMap<Long, Set<String>>(), kept.data.value.apps)
            gone.stop()
        }

    @Test
    fun aWatchIsntCalledEmptyBeforeEveryAppIsAsked() =
        runTest {
            val port =
                FakePort().apply {
                    apps = mutableSetOf(GarminApp.Field.id)
                    infoMs = 5_000
                }
            val link = link(port, MutableStateFlow(state(-30L to 112)))
            settle()
            advanceTimeBy(12_000)
            // the face is known not to be there, the rest isn't known yet
            assertNull(
                link.state.value.watches
                    .single()
                    .installed,
            )
            advanceTimeBy(30_000)
            assertEquals(listOf(GarminApp.Field), link.state.value.found)
            link.stop()
        }

    @Test
    fun withTheSwitchOffTheAppsOnAWatchAreKnownAndNothingIsSent() =
        runTest {
            val port = FakePort().apply { apps = mutableSetOf(GarminApp.Aura.beta, GarminApp.Field.id) }
            val settings = InMemorySettingsRepository().apply { set(GarminLink.SETTING, false) }
            val link = link(port, MutableStateFlow(state(-30L to 112)), settings)
            settle()
            val s = link.state.value
            assertTrue(port.sent.isEmpty())
            assertFalse(s.fetchOpen)
            assertTrue(s.garminConnect)
            assertEquals(listOf(GarminApp.Aura, GarminApp.Field), s.found)
            assertEquals("Descent Mk3i 43mm", s.foundOn?.name)
            // asked once per app id, not again a minute later (only after a reconnect or half an hour)
            val asked = port.asked
            advanceTimeBy(Duration.ofMinutes(3).toMillis())
            runCurrent()
            assertEquals(asked, port.asked)
            assertEquals(GarminApp.entries.size * 2, asked)
            link.stop()
        }

    @Test
    fun withTheSwitchOffAndNoSukraraAppOrNoGarminConnectNothingIsFound() =
        runTest {
            val none = FakePort().apply { apps = mutableSetOf() }
            val off = InMemorySettingsRepository().apply { set(GarminLink.SETTING, false) }
            val a = link(none, MutableStateFlow(state(-30L to 112)), off)
            settle()
            assertEquals(emptyList<GarminApp>(), a.state.value.found)
            assertNull(a.state.value.foundOn)
            val noGcm = FakePort().apply { gcm = false }
            val b = link(noGcm, MutableStateFlow(state(-30L to 112)), InMemorySettingsRepository().apply { set(GarminLink.SETTING, false) })
            settle()
            assertFalse(b.state.value.garminConnect)
            assertEquals(emptyList<GarminApp>(), b.state.value.found)
            assertEquals(0, noGcm.asked)
            // a watch that isn't connected can't be asked: nothing known
            val away = FakePort().apply { watches = listOf(IqDevice(7, "Venu 3", false)) }
            val c = link(away, MutableStateFlow(state(-30L to 112)), InMemorySettingsRepository().apply { set(GarminLink.SETTING, false) })
            settle()
            assertEquals(emptyList<GarminApp>(), c.state.value.found)
            a.stop()
            b.stop()
            c.stop()
        }

    @Test
    fun theFetchRule() {
        val face = GarminLinkState(garminConnect = true, watches = listOf(GarminWatch(1, "D", true, true)))
        assertTrue(GarminLink.fetchOpen(true, face))
        assertFalse(GarminLink.fetchOpen(false, face))
        assertFalse(GarminLink.fetchOpen(true, face.copy(garminConnect = false)))
        assertFalse(GarminLink.fetchOpen(true, face.copy(watches = listOf(GarminWatch(1, "D", true, null)))))
        assertFalse(GarminLink.fetchOpen(true, face.copy(watches = listOf(GarminWatch(1, "D", true, false)))))
        // a watch away that has the face keeps it open (the face fetches as soon as it is back)
        assertTrue(GarminLink.fetchOpen(true, face.copy(watches = listOf(GarminWatch(1, "D", false, true)))))
    }

    @Test
    fun theFacesReport() {
        val now = clock.now()
        val r =
            LinkReport.parse(
                mapOf(
                    "r" to "p.1794831700.1794831697.1794831696_fx.1794831720.1794831600.1794831590_e-104.1794831800.0.0_bad",
                    "d" to "1794831696.1794831701",
                ),
                now,
            )!!
        assertEquals(
            listOf(
                LinkRun("p", 1794831700, 1794831697, 1794831696),
                LinkRun("fx", 1794831720, 1794831600, 1794831590),
                LinkRun("e-104", 1794831800, 0, 0),
            ),
            r.runs,
        )
        assertEquals(Instant.ofEpochSecond(1794831696), r.drawn)
        // the newest it kept: the push, not the older fetch it refused nor the failed one
        assertEquals(Instant.ofEpochSecond(1794831696), r.has)
        assertEquals(Instant.ofEpochSecond(1794831701), r.drawnSince)
        assertNull(LinkReport.parse(mapOf("x" to "1"), now))
        assertEquals(null, LinkReport.parse(mapOf("r" to "", "d" to "junk"), now)!!.drawn)
    }

    @Test
    fun theFetchIsThePayloadAsJson() {
        val p = mapOf("v" to 1, "g" to mapOf("rate" to 0.4f, "band" to null), "hist" to listOf(100, null), "ok" to true, "u" to "mgdl")
        assertEquals("""{"v":1,"g":{"rate":0.4,"band":null},"hist":[100,null],"ok":true,"u":"mgdl"}""", GarminLink.json(p).toString())
    }
}
