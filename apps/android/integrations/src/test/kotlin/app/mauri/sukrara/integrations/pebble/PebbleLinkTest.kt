// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.secure.SecretName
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
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.WristPost
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.integrations.garmin.UpdateSide
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchEntry
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchKind
import app.mauri.sukrara.integrations.garmin.WatchLogged
import app.mauri.sukrara.integrations.garmin.WatchPayloadSource
import app.mauri.sukrara.integrations.garmin.WatchUndone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import java.time.Duration
import java.time.Instant
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The link with [FakePebble]: what reaches which watch, when, and which way each ring goes (docs/68 "One ring, one way"). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PebbleLinkTest {
    private val clock = FakeClock(Instant.parse("2026-11-16T10:09:36Z"))
    private val pebble = FakePebble()
    private val settings = InMemorySettingsRepository()
    private val secure = InMemorySecureStore()
    private val memory = InMemoryStateStore(PebbleMemory())
    private val lines = mutableListOf<String>()
    private var locked = true
    private var otherWatch = false

    /** The person keeps the alerts silent on this phone: Do Not Disturb, silent mode or their channel. */
    private var quiet = false

    /** When whose glucose this phone shows last changed (epoch ms). */
    private var cameAt = 0L
    private val treatments = InMemoryTreatmentsRepository()

    /** The notifications given to the watch after all. */
    private val posted = mutableListOf<String>()

    /** How many keep the phone awake now, and how often one did. */
    private var held = 0
    private var holds = 0

    /** How often the notification is looked for before Android has it up. */
    private var notYet = 0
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

    private class Entries : WatchEntries {
        val stored = mutableListOf<WatchEntry>()

        /** What this phone keeps for the person to log. */
        val late = mutableListOf<WatchEntry>()
        var tooLate = false
        override val open = flowOf(true)

        override suspend fun notLogged(e: WatchEntry) {
            late += e
        }

        override suspend fun add(e: WatchEntry): WatchLogged {
            if (tooLate) return WatchLogged.When
            val t = Treatment(e.id, e.kind, e.amount.toDouble(), e.at, modifiedAt = e.at, origin = TreatmentOrigin.Phone)
            if (stored.any { it.id == e.id }) return WatchLogged.Known(t)
            stored += e
            return WatchLogged.Stored(t)
        }

        override suspend fun undo(id: String) = WatchUndone.Unknown

        override suspend fun facts() = KindFacts.NONE
    }

    private val entries = Entries()

    private suspend fun TestScope.link(
        on: Boolean = true,
        memory: InMemoryStateStore<PebbleMemory> = this@PebbleLinkTest.memory,
        secure: SecureStore = this@PebbleLinkTest.secure,
    ): PebbleLink {
        val d = StandardTestDispatcher(testScheduler)
        settings.set(PebbleSettings.On, on)
        return PebbleLink(
            settings,
            { hasApp ->
                WatchPayloadSource(
                    settings,
                    glucose,
                    treatments,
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
            pebble,
            clock,
            d,
            { lines += it },
            entries,
            WatchKey(secure, clock, SecretName.PEBBLE_WATCH, cameAt = { cameAt }),
            memory = memory,
            locked = { locked },
            otherWatch = { otherWatch },
            post =
                object : WristPost {
                    override fun toWatch(kind: String) = if (notYet > 0) false.also { notYet-- } else posted.add(kind)

                    override fun quiet(kind: String) = quiet
                },
            awake = {
                held++
                holds++
                AutoCloseable { held-- }
            },
        ).also {
            it.start(backgroundScope)
            wait(5)
        }
    }

    private fun TestScope.wait(seconds: Int) {
        repeat(seconds) {
            clock.advance(Duration.ofSeconds(1))
            advanceTimeBy(1000)
        }
        runCurrent()
    }

    private suspend fun PebbleLink.asks(
        uuid: String,
        watch: String = "w1",
        version: Int = PebblePlan.VERSION,
        profile: Int = 0,
    ) = message(PebblePhoneApp.Gravel, uuid, watch, mapOf(PebblePlan.KEY_REQUEST to byteArrayOf(version.toByte(), 0, profile.toByte())))

    /** [uuid] is opened on [watch] and asks, as Sukrara's watch code does. */
    private suspend fun TestScope.opens(
        link: PebbleLink,
        uuid: String,
        watch: String = "w1",
        version: Int = PebblePlan.VERSION,
    ) {
        pebble.screens[watch] = uuid
        link.moved()
        assertTrue(link.asks(uuid, watch, version))
        wait(5)
    }

    /** The phone rings [kind], as the runtime does: the notifier asks, then the wrist's kinds are said. */
    private fun PebbleLink.ring(kind: String): Boolean {
        val kept = takes(kind, locked, quiet)
        if (locked) glucose.value = glucose.value.copy(alerts = glucose.value.alerts.copy(wristKinds = setOf(kind)))
        return kept
    }

    private val rung get() = pebble.got.filter { it.rings.isNotEmpty() }.map { it.watch to it.rings.single() }

    // ---- glucose

    @Test
    fun theOpenFaceGetsEveryChangeAndNothingElseIsSentTo() =
        runTest {
            val link = link()
            pebble.screens["w1"] = "11111111-2222-4333-8444-555555555555"
            pebble.tell()
            wait(5)
            assertEquals("another maker's face", 0, pebble.tries)
            opens(link, PebbleApp.Hills.id)
            assertEquals("what it asked for, once", 1, pebble.got.size)
            assertEquals("the payload alone", setOf(PebblePlan.KEY_PAYLOAD), pebble.got[0].parts.keys)
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 64, null, SourceId.Libre3))
            wait(5)
            assertEquals(2, pebble.got.size)
            pebble.screens["w1"] = null
            pebble.tell()
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 66, null, SourceId.Libre3))
            wait(300)
            assertEquals("closed: no tries", 2, pebble.tries)
        }

    @Test
    fun twoWatchesEachGetTheirAppsPayload() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id, "w1")
            opens(link, PebbleApp.App.test, "w2")
            assertEquals(listOf(0, 1), pebble.got.map { it.parts.getValue(PebblePlan.KEY_PAYLOAD)[1].toInt() })
            pebble.got.clear()
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 64, null, SourceId.Libre3))
            wait(5)
            assertEquals(setOf("w1", "w2"), pebble.got.map { it.watch }.toSet())
        }

    @Test
    fun onlyASendWithoutAnAnswerIsTriedAgainAndLessAndLess() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.takesMs = 10_000
            val before = pebble.tries
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 64, null, SourceId.Libre3))
            wait(10 * 60)
            val tries = pebble.tries - before
            assertTrue("$tries tries in 10 min", tries in 5..8)
            pebble.takesMs = 300
            wait(135)
            assertEquals(
                "the watch has it in the end",
                PebbleSent.Taken,
                link.state.value.watches
                    .single()
                    .last,
            )
            pebble.allowed = false
            val then = pebble.tries
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 66, null, SourceId.Libre3))
            wait(10 * 60)
            assertEquals("not allowed: once", then + 1, pebble.tries)
            assertTrue(link.state.value.notAllowed)
        }

    @Test
    fun offOrWithAFalsePebbleAppNothingGoesOutAndNothingIsTaken() =
        runTest {
            pebble.screens["w1"] = PebbleApp.Hills.id
            val off = link(on = false)
            assertFalse(off.listensTo(PebblePhoneApp.Gravel))
            pebble.phoneApps = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Foreign, PebblePhoneApp.Pebble to PebbleTrust.Unchecked)
            val link = link()
            wait(120)
            assertFalse(link.listensTo(PebblePhoneApp.Gravel) || link.listensTo(PebblePhoneApp.Pebble))
            assertFalse(link.ring("low"))
            assertEquals(0, pebble.tries)
        }

    @Test
    fun offItCostsNothing() =
        runTest {
            link(on = false)
            val looks = pebble.looks
            wait(30 * 60)
            assertEquals("no look at the phone's apps every minute", looks, pebble.looks)
            assertEquals(0, pebble.tries)
        }

    @Test
    fun withBothPebbleAppsThePersonChooses() {
        val both = PebblePhoneApp.entries.associateWith { PebbleTrust.Known }
        assertEquals(null, PebblePhoneApps.choose(both, ""))
        assertEquals(PebblePhoneApp.Pebble, PebblePhoneApps.choose(both, "pebble"))
        assertEquals(PebblePhoneApp.Gravel, PebblePhoneApps.choose(both - PebblePhoneApp.Pebble, "pebble"))
    }

    @Test
    fun anotherVersionGetsItsAnswerAndSaysWhichSideToUpdate() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id, version = PebblePlan.VERSION + 1)
            assertEquals("the head is for every version", 1, pebble.got.size)
            assertEquals(UpdateSide.Phone, link.state.value.update)
            assertFalse("it may not know how to say a ring: the notification does", link.ring("low"))
            opens(link, PebbleApp.Hills.id, version = PebblePlan.VERSION)
            assertEquals(null, link.state.value.update)
        }

    // ---- writes

    @Test
    fun anEntryIsStoredOnceAndAnsweredFromWhatIsStored() =
        runTest {
            val link = link()
            opens(link, PebbleApp.App.id)
            pebble.got.clear()
            val id = "3f0a1b2c-4d5e-4f60-8a7b-9c0d1e2f3a4b"
            val now = clock.now().epochSecond
            val write = entry(id, 0, "4.5", now, WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!)
            repeat(2) { assertTrue(link.message(PebblePhoneApp.Gravel, PebbleApp.App.id, "w1", mapOf(PebblePlan.KEY_REQUEST to write))) }
            wait(3)
            assertEquals(1, entries.stored.size)
            val answers = pebble.got.mapNotNull { it.parts[PebblePlan.KEY_ANSWER] }.map { PebblePlan.answers[it[1].toInt()] }
            assertEquals(listOf("stored", "known"), answers)
            assertFalse(
                "the face writes nothing",
                link.message(PebblePhoneApp.Gravel, PebbleApp.Hills.id, "w1", mapOf(PebblePlan.KEY_REQUEST to write)),
            )
            assertFalse("another maker's app", link.message(PebblePhoneApp.Gravel, UUID.randomUUID().toString(), "w1", mapOf(2 to write)))
            val said = lines.joinToString()
            for (secret in listOf("4.5", "62", id, "w1", WatchKey.hex(WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!))) {
                assertFalse(
                    secret,
                    secret in said,
                )
            }
        }

    /** Garmin's key judges what its watches kept from before it was made (#429): made or given early, by a Pebble, it would log that by itself. */
    @Test
    fun aPebblesKeyIsItsOwnAndMakesNoneForGarmin() =
        runTest {
            val link = link()
            opens(link, PebbleApp.App.id)
            val given =
                WatchKey.hex(
                    pebble.got
                        .single()
                        .parts
                        .getValue(PebblePlan.KEY_PAYLOAD),
                )
            val pebbles = WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!
            assertTrue("the app got its key", WatchKey.hex(pebbles) in given)
            assertNull("no key for Garmin", secure.read(SecretName.WATCH_KEY))
            clock.advance(Duration.ofDays(9))
            val garmins = WatchKey(secure, clock)
            assertFalse(pebbles.contentEquals(garmins.get()))
            assertEquals("made when Garmin's link first asks", clock.now(), garmins.since())
        }

    /** #423: the phone packed none of it and tried again for half an hour, with the glucose in the same message. */
    @Test
    fun carbsOnCarbsNeverKeepTheGlucoseFromTheWatch() =
        runTest {
            val link = link()
            val now = clock.now()
            for ((i, d) in listOf(27 to 7.5, 17 to 75.0, 2 to 15.0, 1 to 5.0).withIndex()) {
                val at = now - Duration.ofMinutes(d.first.toLong())
                val kind = if (i == 0) TreatmentKind.RapidInsulin else TreatmentKind.Carbs
                val t = Treatment(UUID.randomUUID().toString(), kind, d.second, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
                treatments.upsertIfNewer(TreatmentRecord(t))
            }
            val quiet = TreatmentQuiet(rapidS = 3600, carbsS = 900)
            glucose.value = glucose.value.copy(alerts = glucose.value.alerts.copy(treatmentQuiet = quiet))
            opens(link, PebbleApp.Hills.id)
            opens(link, PebbleApp.App.id, watch = "w2")
            assertEquals(setOf("w1", "w2"), pebble.got.map { it.watch }.toSet())
            assertTrue("whole", lines.none { "without" in it })
        }

    /** The watch learns whose glucose it is and the key that signs for them in one message; until then it can write nothing. */
    @Test
    fun whatAWatchKeptForThePersonBeforeIsNotTakenAndTheNextGlucoseBringsAnotherKey() =
        runTest {
            val link = link()
            opens(link, PebbleApp.App.id)

            fun keys() = pebble.got.mapNotNull { it.parts[PebblePlan.KEY_PAYLOAD] }.map(WatchKey::hex)
            val before = WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!
            assertTrue(WatchKey.hex(before) in keys().last())
            cameAt = clock.now().toEpochMilli()
            val dose = entry(UUID.randomUUID().toString(), 0, "4.5", clock.now().epochSecond - 60, before, sent = clock.now().epochSecond)
            assertTrue(link.message(PebblePhoneApp.Gravel, PebbleApp.App.id, "w1", mapOf(PebblePlan.KEY_REQUEST to dose)))
            wait(1)
            val answers = pebble.got.mapNotNull { it.parts[PebblePlan.KEY_ANSWER] }.map { PebblePlan.answers[it[1].toInt()] }
            assertEquals(listOf("sig"), answers)
            assertTrue(entries.stored.isEmpty() && entries.late.isEmpty())
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 140, null, SourceId.LibreLinkUp))
            wait(5)
            val theirs = WatchKey(secure, clock, SecretName.PEBBLE_WATCH, cameAt = { cameAt }).get()!!
            assertFalse(before.contentEquals(theirs))
            assertTrue(WatchKey.hex(theirs) in keys().last())
        }

    /** The phone's list is for every make of watch; its notification opens the page of this one. */
    @Test
    fun whatAPebbleSentTooLateIsKeptAsAPebbles() =
        runTest {
            val link = link()
            opens(link, PebbleApp.App.id)
            entries.tooLate = true
            val key = WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!
            val write =
                entry("3f0a1b2c-4d5e-4f60-8a7b-9c0d1e2f3a4b", 0, "4.5", clock.now().epochSecond - 3600, key, clock.now().epochSecond)
            assertTrue(link.message(PebblePhoneApp.Gravel, PebbleApp.App.id, "w1", mapOf(PebblePlan.KEY_REQUEST to write)))
            assertEquals(listOf("4.5" to WatchKind.Pebble), entries.late.map { it.amount to it.watch })
        }

    /** As on Garmin (#429): the glucose never waits for the key, but its absence is said, once, and each payload asks again. */
    @Test
    fun withoutAKeyTheAppStillGetsItsGlucoseAndTheLinkSaysWhatDoesntWork() =
        runTest {
            var why: Exception? = IllegalArgumentException("unknown secret")
            val failing =
                object : SecureStore by secure {
                    override suspend fun read(name: String): ByteArray? = why?.let { throw it } ?: secure.read(name)
                }
            val link = link(secure = failing)

            fun said() = lines.filter { "no key" in it || "key is there" in it }
            opens(link, PebbleApp.Hills.id)
            assertFalse("a face writes nothing, so it needs none", link.state.value.keyless)
            opens(link, PebbleApp.App.id)
            assertEquals("the app has its glucose", PebbleApp.App.id, pebble.got.last().uuid)
            assertTrue(link.state.value.keyless)
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 64, null, SourceId.Libre3))
            wait(5)
            assertEquals(listOf("no key for the watch (IllegalArgumentException): it can't log or mute here"), said())
            // the page's way out: opened on the watch again, it asks
            why = null
            assertTrue(link.asks(PebbleApp.App.id))
            wait(5)
            assertFalse(link.state.value.keyless)
            assertEquals("the watch's key is there again", said().last())
            val key = WatchKey.hex(WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!)
            assertTrue(
                "the app has it",
                key in
                    WatchKey.hex(
                        pebble.got
                            .last()
                            .parts
                            .getValue(PebblePlan.KEY_PAYLOAD),
                    ),
            )
            assertTrue("never the key itself", lines.none { key in it })
        }

    /** [at]: when it was taken; [sent]: when the watch sends it. */
    private fun entry(
        id: String,
        kind: Int,
        amount: String,
        at: Long,
        key: ByteArray,
        sent: Long = at,
    ): ByteArray {
        fun i32(v: Long) = ByteArray(4) { (v shr (8 * it)).toByte() }
        val text = "$id|${PebblePlan.kinds[kind]}|$amount|$at|$sent|0|0"
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(text.toByteArray())
        val uuid =
            id
                .replace("-", "")
                .chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
        return byteArrayOf(PebblePlan.VERSION.toByte(), 1) + uuid + i32(sent) + kind.toByte() + i32(at) + 0 + 0 +
            amount.length.toByte() + amount.toByteArray() + mac
    }

    // ---- who may bring a message

    class Host :
        Application(),
        PebbleHost {
        override var pebble: PebbleHost.Incoming? = null
    }

    /** [PebbleListener] is open to every app on the phone: only the chosen Pebble app, as its maker signs it, is heard. */
    @Test
    @Config(application = Host::class, shadows = [SignedApps::class])
    fun aFalseCallerIsNeverHeardNorAWatchAppThatIsntOurs() =
        runTest {
            val link = link()
            pebble.screens["w1"] = PebbleApp.App.id
            val host = ApplicationProvider.getApplicationContext<Host>()
            host.pebble = PebbleHost.Incoming(link, backgroundScope)
            val service = Robolectric.buildService(PebbleListener::class.java).also { it.get().apps = SignedApps.phoneApps(host) }
            val door = service.create().get().onBind(Intent(PebbleWire.RECEIVE))
            val gravel = PebblePhoneApp.Gravel.pkg

            suspend fun brings(
                uid: Int,
                uuid: String = PebbleApp.App.id,
                action: String = PebbleWire.GOT_DATA,
                request: ByteArray = byteArrayOf(PebblePlan.VERSION.toByte(), 0, 0),
            ): String? {
                ShadowBinder.setCallingUid(uid)
                val message =
                    Bundle().apply {
                        putString(PebbleWire.ACTION, action)
                        putString(PebbleWire.APP, uuid)
                        putString(PebbleWire.WATCH, "w1")
                        putBundle(PebbleWire.DATA, PebbleWire.dictionary(mapOf(PebblePlan.KEY_REQUEST to request)))
                    }
                val answer = PebbleWire.ask(door, message, 1_000).also { wait(5) } ?: return null
                return answer.getBundle(PebbleWire.RESULTS)?.getString(PebbleWire.TYPE) ?: "empty"
            }
            val write =
                entry(
                    "3f0a1b2c-4d5e-4f60-8a7b-9c0d1e2f3a4b",
                    0,
                    "4.5",
                    clock.now().epochSecond,
                    WatchKey(secure, clock, SecretName.PEBBLE_WATCH).get()!!,
                )

            fun nothing(why: String) {
                assertEquals(why, 0, pebble.tries + entries.stored.size)
                assertEquals(why, emptyMap<String, Int>(), link.state.value.heard)
            }
            // it says it is a Pebble app; Android says which app it is
            SignedApps.install(host, "org.example.other", uid = 10_301)
            for (action in listOf(PebbleWire.GOT_DATA, PebbleWire.GOT_OPENED)) {
                assertEquals("no answer at all", null, brings(10_301, action = action))
                nothing("another app")
            }
            // what isn't even a request: nothing of a stranger's is read, so nothing is said of it either
            assertTrue(door.transact(PebbleWire.TX, Parcel.obtain().apply { writeString("no request") }, Parcel.obtain(), 0))
            val said = lines.size
            repeat(500) { door.transact(PebbleWire.TX, Parcel.obtain(), null, IBinder.FLAG_ONEWAY) }
            wait(5)
            nothing("again and again")
            assertEquals("nor does it fill the log", said, lines.size)
            assertEquals(null, brings(10_301, request = write))
            nothing("another app, with an entry that is signed right")
            assertEquals(null, brings(10_999))
            nothing("a caller that Android doesn't know")
            SignedApps.install(host, gravel, SignedApps.FALSE, uid = 10_302)
            assertEquals(null, brings(10_302, request = write))
            nothing("Gravel's name, another's signature")
            SignedApps.install(host, PebblePhoneApp.Pebble.pkg, uid = 10_303)
            assertEquals(null, brings(10_303))
            nothing("a Pebble app whose maker's certificate Sukrara doesn't know")
            SignedApps.install(host, gravel, uid = 10_302)
            assertEquals("NACK", brings(10_302, uuid = "11111111-2222-4333-8444-555555555555", request = write))
            nothing("the real Gravel, another maker's watch app")
            assertEquals("ACK", brings(10_302))
            assertEquals("the real one", 1, pebble.got.size)
            assertEquals("ACK", brings(10_302, request = write))
            assertEquals(1, entries.stored.size)
            settings.set(PebbleSettings.On, false)
            wait(1)
            assertEquals("off", "empty", brings(10_302))
            assertEquals("off, a stranger", null, brings(10_301))
            host.pebble = null
            assertEquals("before Sukrara is up", "empty", brings(10_302))
            assertEquals("before Sukrara is up, a stranger", null, brings(10_301))
        }

    @Test
    fun theDoorIsOpenOnlyWhilePebbleIsOnAndItsAppIsTheRealOne() =
        runTest {
            link(on = false)
            assertEquals("said once, after the settings were read", listOf(false), pebble.receives)
            settings.set(PebbleSettings.On, true)
            wait(1)
            assertEquals(listOf(false, true), pebble.receives)
            pebble.phoneApps = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Foreign)
            wait(120)
            assertEquals("another app took Gravel's place", listOf(false, true, false), pebble.receives)
        }

    // ---- one ring, one way (the table in docs/68, line by line)

    @Test
    fun ring01_ourFaceIsOpen_itSaysItAlone() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            assertTrue(link.ring("low"))
            wait(30)
            assertEquals(listOf("w1" to "low"), rung)
            assertEquals(emptyList<String>(), posted)
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 60, null, SourceId.Libre3))
            wait(5)
            assertEquals("the next reading brings the alert's text, never another buzz", 1, rung.size)
        }

    @Test
    fun ring02_everyRingOfThePhoneIsOneOnTheWatch() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            repeat(3) {
                assertTrue(link.ring("low"))
                wait(300)
            }
            assertEquals(3, rung.size)
        }

    @Test
    fun ring03_somethingElseIsOpen_theNotification() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.screens["w1"] = null
            pebble.tell()
            wait(5)
            assertFalse(link.ring("low"))
            wait(30)
            assertEquals(0, rung.size + posted.size)
        }

    @Test
    fun ring04_inThePersonsHand_onThePhoneOnly() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            locked = false
            assertTrue(link.ring("low"))
            wait(60)
            assertEquals(0, rung.size + posted.size)
        }

    @Test
    fun ring05_theFaceClosesBeforeItHasIt_theNotification() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.onTheWay = { pebble.screens["w1"] = null }
            assertTrue(link.ring("low"))
            wait(30)
            assertEquals(emptyList<Any>(), rung)
            assertEquals(listOf("low"), posted)
        }

    @Test
    fun ring06_theFaceClosesBetweenTheRingAndItsAnswer_inDoubtTheNotificationToo() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.beforeAnswer = { pebble.screens["w1"] = null }
            assertTrue(link.ring("low"))
            wait(30)
            assertEquals(listOf("low"), posted)
        }

    @Test
    fun ring07_noAnswerBusyNotAllowedOrTheAppDies_theNotification() =
        runTest {
            val link = link()
            val ways: List<Pair<String, () -> Unit>> =
                listOf(
                    "slow" to { pebble.takesMs = 10_000 },
                    "busy" to { pebble.busy = true },
                    "not allowed" to { pebble.allowed = false },
                    "killed" to { pebble.dead = true },
                )
            for ((name, breaks) in ways) {
                pebble.takesMs = 300
                pebble.busy = false
                pebble.allowed = true
                pebble.dead = false
                opens(link, PebbleApp.Hills.id)
                posted.clear()
                breaks()
                assertTrue(name, link.ring("low"))
                wait(21)
                assertEquals(name, listOf("low"), posted)
            }
        }

    @Test
    fun ring08_noWatchInReach_itWaitsForOne() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.screens.clear()
            pebble.tell()
            wait(5)
            assertTrue(link.ring("low"))
            wait(600)
            assertEquals(0, rung.size + posted.size)
            pebble.screens["w1"] = null
            pebble.tell()
            wait(10)
            assertEquals("back with another face: its notification", listOf("low"), posted)
            pebble.screens.clear()
            pebble.tell()
            wait(5)
            pebble.screens["w1"] = null
            pebble.tell()
            wait(10)
            assertEquals("it has had it", 1, posted.size)
        }

    @Test
    fun ring09_theWatchGoesWithTheRingOnItsWay_itWaitsForItToComeBack() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.onTheWay = { pebble.screens.clear() }
            assertTrue(link.ring("low"))
            wait(30)
            assertEquals("no watch would get the notification", 0, posted.size)
            pebble.onTheWay = {}
            pebble.screens["w1"] = PebbleApp.Hills.id
            pebble.tell()
            wait(10)
            assertEquals("back with our face", listOf("w1" to "low"), rung)
            assertEquals(0, posted.size)
        }

    @Test
    fun ring10_overOrSeenWhenTheWatchIsBack_nothing() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            for (over in listOf({ glucose.value = glucose.value.copy(alerts = AlertUiState()) }, { locked = false })) {
                locked = true
                pebble.screens.clear()
                pebble.tell()
                wait(5)
                assertTrue(link.ring("low"))
                wait(30)
                over()
                wait(5)
                pebble.screens["w1"] = PebbleApp.Hills.id
                pebble.tell()
                wait(10)
                assertEquals(0, rung.size + posted.size)
            }
        }

    @Test
    fun ring11_twoWatches_ourFaceOnOneOnly_theNotificationForBoth() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id, "w1")
            pebble.screens["w2"] = null
            pebble.tell()
            wait(5)
            assertFalse(link.ring("low"))
            opens(link, PebbleApp.App.id, "w2")
            assertTrue(link.ring("low"))
            wait(5)
            assertEquals(listOf("w1" to "low", "w2" to "low"), rung.sortedBy { it.first })
        }

    @Test
    fun ring12_sukraraOpensForIt_orTheNotification() =
        runTest {
            settings.set(PebbleSettings.Opens, true)
            val link = link()
            opens(link, PebbleApp.App.id)
            pebble.screens["w1"] = null
            pebble.tell()
            wait(5)
            pebble.onOpen = { w, uuid ->
                pebble.screens[w] = uuid
                backgroundScope.launch {
                    delay(1_500)
                    link.asks(uuid, w)
                }
            }
            assertTrue(link.ring("low"))
            wait(15)
            assertEquals(listOf("w1" to "low"), rung)
            assertEquals(0, posted.size)
            pebble.screens["w1"] = null
            pebble.tell()
            wait(5)
            pebble.onOpen = { _, _ -> }
            assertTrue(link.ring("low"))
            wait(21)
            assertEquals("it never opened", listOf("low"), posted)
            pebble.got.clear()
            pebble.screens["w1"] = PebbleApp.App.id
            assertTrue("opened by the person later", link.asks(PebbleApp.App.id))
            wait(5)
            assertEquals("its data, no ring", listOf(emptyList<String>()), pebble.got.map { it.rings })
        }

    @Test
    fun ring13_neverHeardFromAnotherWatchOrAlertsOff_asWithoutTheLink() =
        runTest {
            val link = link()
            pebble.screens["w1"] = PebbleApp.Hills.id
            pebble.tell()
            wait(5)
            assertFalse("never heard from", link.state.value.alerts || link.ring("low"))
            opens(link, PebbleApp.Hills.id)
            otherWatch = true
            assertFalse("Gadgetbridge's watch would miss it", link.ring("low"))
            otherWatch = false
            settings.set(PebbleSettings.Alerts, false)
            wait(1)
            assertFalse("off", link.ring("low"))
        }

    @Test
    fun ring14_aSecondRingWhileTheFirstIsOnItsWay_eachIsSettled() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.takesMs = 5_000
            assertTrue(link.ring("low"))
            wait(3)
            pebble.beforeAnswer = { pebble.takesMs = 10_000 }
            assertTrue(link.ring("low"))
            wait(40)
            assertEquals("the first by the face", 1, rung.size)
            assertEquals("the second, unanswered, by the notification", listOf("low"), posted)
        }

    @Test
    fun ring15_sukraraEndsWithTheRingOnItsWay_theNextStartSettlesIt() =
        runTest {
            glucose.value = glucose.value.copy(alerts = AlertUiState(wristKinds = setOf("low")))
            pebble.screens["w1"] = null
            link(memory = InMemoryStateStore(PebbleMemory(heard = mapOf(PebbleApp.Hills.id to PebblePlan.VERSION), owed = setOf("low"))))
            wait(10)
            assertEquals(listOf("low"), posted)
        }

    @Test
    fun ring16_unlockedMeanwhile_theNotificationStaysOnThePhone() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.takesMs = 10_000
            assertTrue(link.ring("low"))
            wait(2)
            locked = false
            wait(30)
            assertEquals(0, posted.size)
        }

    @Test
    fun ring17_theStandInAsksAgainForTheSameRing_oneBuzz() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            assertTrue(link.ring("low") && link.ring("low"))
            wait(30)
            assertEquals(1, rung.size + posted.size)
        }

    @Test
    fun ring18_theWatchComesAndGoesWhileItIsSettled_theRingIsNotLost() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.screens.clear()
            pebble.tell()
            wait(5)
            assertTrue(link.ring("low"))
            pebble.screens["w1"] = null
            repeat(6) {
                pebble.tell()
                wait(1)
            }
            wait(10)
            assertEquals(listOf("low"), posted)
        }

    @Test
    fun ring19_givenBackBeforeTheNotificationIsUp_itGoesOnceItIs() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.onTheWay = { pebble.screens["w1"] = null }
            notYet = 2
            assertTrue(link.ring("low"))
            wait(30)
            assertEquals(listOf("low"), posted)
        }

    @Test
    fun ring20_theNextRingComesWhileOneWaits_theNotificationTellsBoth() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.screens.clear()
            pebble.tell()
            wait(5)
            assertTrue(link.ring("low"))
            wait(300)
            pebble.screens["w1"] = null
            pebble.tell()
            wait(1)
            assertFalse("something else is open: the notification", link.ring("low"))
            wait(30)
            assertEquals("and not a second time", 0, rung.size + posted.size)
        }

    @Test
    fun ring21_aVeryLowIsALowWhenTheWatchIsBack_itSaysTheLow() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.screens.clear()
            pebble.tell()
            wait(5)
            assertTrue(link.ring("very_low"))
            wait(60)
            glucose.value = glucose.value.copy(alerts = AlertUiState(wristKinds = setOf("low")))
            wait(60)
            pebble.screens["w1"] = PebbleApp.Hills.id
            pebble.tell()
            wait(10)
            assertEquals(listOf("w1" to "low"), rung)
        }

    @Test
    fun ring22_aWorseOneRingsWhileTheFirstIsOnItsWay_onlyTheWorseIsLeftToTell() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            pebble.takesMs = 10_000
            assertTrue(link.ring("low"))
            wait(3)
            assertTrue(link.ring("very_low"))
            wait(40)
            assertEquals("one notification has both", listOf("very_low"), posted)
        }

    @Test
    fun ring23_sukraraOpensForTwoAlertsOrOnTwoWatches_eachIsSaidThere() =
        runTest {
            settings.set(PebbleSettings.Opens, true)
            val link = link()
            for (w in listOf("w1", "w2")) opens(link, PebbleApp.App.id, w)

            fun away() {
                for (w in listOf("w1", "w2")) pebble.screens[w] = null
                pebble.tell()
                wait(5)
                pebble.got.clear()
            }
            away()
            pebble.onOpen = { w, uuid ->
                backgroundScope.launch {
                    delay(if (w == "w1") 1_000 else 3_000)
                    pebble.screens[w] = uuid
                    link.asks(uuid, w)
                }
            }
            assertTrue(link.ring("low"))
            wait(15)
            assertEquals(listOf("w1" to "low", "w2" to "low"), rung.sortedBy { it.first })
            assertEquals(0, posted.size)
            away()
            pebble.screens.remove("w2")
            pebble.tell()
            wait(5)
            assertTrue(link.takes("low", true, false) && link.takes("falling_fast", true, false))
            glucose.value = glucose.value.copy(alerts = glucose.value.alerts.copy(wristKinds = setOf("low", "falling_fast")))
            wait(15)
            assertEquals(listOf("falling_fast", "low"), rung.map { it.second }.sorted())
            assertEquals(0, posted.size)
        }

    @Test
    fun ring25_aWatchBelievedAwayIsThere_itIsAskedAndHasTheRing() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            for ((open, says) in listOf(
                PebbleApp.Hills.id to (listOf("w1" to "low") to 0),
                null to (emptyList<Pair<String, String>>() to 1),
            )) {
                pebble.screens.clear()
                pebble.tell()
                wait(5)
                pebble.got.clear()
                posted.clear()
                // back, and nobody says so: a night on one face
                pebble.screens["w1"] = open
                assertTrue(link.ring("low"))
                wait(10)
                assertEquals("with $open", says, rung to posted.size)
                wait(300)
                assertEquals("once", says, rung to posted.size)
            }
        }

    @Test
    fun ring26_silentOnThePhone_theFaceShowsItWithoutVibrating() =
        runTest {
            settings.set(PebbleSettings.Opens, true)
            var opened = 0
            pebble.onOpen = { _, _ -> opened++ }
            val link = link()
            opens(link, PebbleApp.App.id)
            opens(link, PebbleApp.Hills.id)
            pebble.got.clear()
            quiet = true
            assertTrue("no notification beside it", link.ring("high"))
            wait(30)
            assertEquals("the glucose's message has it", listOf(emptyList<String>()), pebble.got.map { it.rings })
            quiet = false
            wait(300)
            assertEquals("nor once the phone may ring", 0, rung.size + posted.size + opened)
            quiet = true
            pebble.allowed = false
            glucose.value = glucose.value.copy(latest = Reading(clock.now(), 190, null, SourceId.Libre3))
            wait(5)
            assertFalse("the face gets nothing: the notification", link.ring("high"))
            pebble.allowed = true
            pebble.screens["w1"] = null
            pebble.tell()
            wait(5)
            assertFalse("something else is open: the notification", link.ring("high"))
            wait(30)
            assertEquals("nothing is opened for it, and nobody owes it", 0, rung.size + posted.size + opened)
        }

    @Test
    fun ring27_silentOnThePhoneByTheTimeAWatchIsBack_itComesAsItWouldRingNow() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)

            fun away() {
                pebble.screens.clear()
                pebble.tell()
                wait(5)
            }

            fun back(open: String?) {
                pebble.screens["w1"] = open
                pebble.tell()
                wait(10)
            }
            away()
            assertTrue(link.ring("low"))
            quiet = true
            back(PebbleApp.Hills.id)
            assertEquals("shown", 0, rung.size + posted.size)
            quiet = false
            away()
            assertTrue(link.ring("low"))
            quiet = true
            back(null)
            assertEquals("its notification", 0 to listOf("low"), rung.size to posted)
            posted.clear()
            quiet = false
            away()
            assertTrue(link.ring("low"))
            quiet = true
            assertFalse("with no watch as any notification", link.ring("low"))
            quiet = false
            back(PebbleApp.Hills.id)
            assertEquals("the one that rang still waits", listOf("w1" to "low"), rung)
            quiet = true
            away()
            assertFalse(link.ring("low"))
            quiet = false
            back(PebbleApp.Hills.id)
            assertEquals("the silent one never did", 1, rung.size)
        }

    /** Asleep, every wait of the link stands still: the alert would come with the phone's next waking. */
    private fun TestScope.staysAwakeUntil(
        what: String,
        done: () -> Boolean,
    ) {
        runCurrent()
        var s = 0
        while (!done()) {
            assertTrue("$what: asleep after $s s", held > 0)
            assertTrue("$what: never", s++ < 60)
            wait(1)
        }
        wait(1)
        assertEquals("$what: lets it sleep", 0, held)
    }

    @Test
    fun thePhoneIsAwakeUntilTheRingIsOnTheWrist() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            assertEquals("glucose may wait for the next waking", 0, holds)
            pebble.takesMs = 10_000
            notYet = 2
            assertTrue(link.ring("low"))
            staysAwakeUntil("no answer") { posted.size == 1 }
            pebble.takesMs = 300
            pebble.screens.clear()
            pebble.tell()
            wait(5)
            val before = holds
            assertTrue(link.ring("low"))
            wait(60)
            assertEquals("no watch: it isn't waited for awake", 0, held)
            pebble.screens["w1"] = PebbleApp.Hills.id
            pebble.tell()
            staysAwakeUntil("a watch that is back") { rung.size == 1 }
            assertTrue(holds > before)
            pebble.got.clear()
            link.missed("low", locked = true)
            staysAwakeUntil("a ring before the link ran") { rung.size == 1 }
        }

    @Test
    fun theChoicesTravelWithTheRingAndAreOffByThemselves() =
        runTest {
            val link = link()
            opens(link, PebbleApp.Hills.id)
            link.ring("very_low")
            wait(5)
            assertEquals(
                0,
                pebble.got
                    .last()
                    .parts
                    .getValue(PebblePlan.KEY_RING)[1]
                    .toInt(),
            )
            settings.set(PebbleSettings.Repeats, true)
            settings.set(PebbleSettings.Sound, true)
            settings.set(PebbleSettings.ThroughQuiet, true)
            wait(1)
            link.ring("very_low")
            wait(5)
            assertEquals(
                listOf(1, 7),
                pebble.got
                    .last()
                    .parts
                    .getValue(PebblePlan.KEY_RING)
                    .map { it.toInt() },
            )
        }
}
