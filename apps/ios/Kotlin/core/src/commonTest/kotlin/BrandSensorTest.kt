// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.sensor.brand

import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.sensor.dexcom.Dexcom
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A Dexcom G7 on an iPhone, by the recorded packets of `contracts/sensor/traces` and a made-up Core Bluetooth. No real one was ever held to it. */
@OptIn(ExperimentalCoroutinesApi::class)
class BrandSensorTest {
    private val trace = Trace.of("g7-session")
    private val session = byteArrayOf(0x05, 0x01, 0x01)
    private val g7 = "11111111-2222-3333-4444-555555555555"
    private val theirs = "99999999-2222-3333-4444-555555555555"
    private val inside = listOf(Dexcom.CONTROL, Dexcom.AUTHENTICATION, Dexcom.BACKFILL).map { it.toString() }

    private class Store : SecureStore {
        val kept = HashMap<String, ByteArray>()
        var isFull = false
        var isLocked = false

        override suspend fun read(name: String): ByteArray? {
            if (isLocked) throw SecretUnreadableException(name, transient = true, cause = null)
            return kept[name]
        }

        override suspend fun write(name: String, bytes: ByteArray) {
            check(!isFull) { "not kept" }
            kept[name] = bytes
        }

        override suspend fun delete(name: String) {
            kept.remove(name)
        }
    }

    private class Radio : BrandRadio {
        val did = ArrayList<String>()
        var knows = true

        override fun search(services: List<String>, held: Boolean) {
            did += if (held) "search held" else "search"
        }

        override fun stopSearch() = Unit

        override fun connect(id: String, services: List<String>, after: Int): Boolean {
            did += "connect ${id.take(4)} $after"
            return knows
        }

        override fun drop() {
            did += "drop"
        }

        override fun listen(characteristic: String) {
            did += "listen ${characteristic.substring(4, 8)}"
        }

        override fun write(characteristic: String, value: ByteArray, answered: Boolean) {
            did += "WRITE"
        }

        override fun read(characteristic: String) {
            did += "read ${characteristic.substring(4, 8)}"
        }

        fun take(): List<String> = did.toList().also { did.clear() }
    }

    private class News : BrandNews {
        val states = ArrayList<BrandState>()
        val starts = ArrayList<Long>()
        val readings = ArrayList<BrandReading>()
        var facts: BrandFacts? = null

        override fun status(status: BrandStatus) {
            states += status.state
            starts += status.start
        }

        override fun readings(readings: List<BrandReading>) {
            this.readings += readings
        }

        override fun sensor(facts: BrandFacts?) {
            this.facts = facts
        }

        override fun log(line: String) = app.mauri.sukrara.core.testing.SentLog.line(line)
    }

    private inner class World(private val test: TestScope, val store: Store = Store()) {
        var now = 1_800_000_000L
        val radio = Radio()
        val news = News()
        val sensor =
            BrandSensor(
                store,
                radio,
                object : BrandClock {
                    override fun ms() = now * 1000

                    override fun elapsed() = now * 1000
                },
                news,
                test.backgroundScope,
            )

        fun go(what: BrandSensor.() -> Unit) {
            sensor.what()
            test.runCurrent()
        }

        fun chosen(profile: String = "dexcom-g7"): World {
            go { radio(BrandRadioState.On) }
            go { pair(profile, "") { assertTrue(it) } }
            go { start() }
            return this
        }

        fun held() = go { seen(g7, "DXCM3K", listOf("FEBC"), held = true) }

        fun says(label: String) = go { received(Dexcom.CONTROL.toString(), trace[label], false) }

        fun session() = go { received(Dexcom.AUTHENTICATION.toString(), session, false) }

        fun reads(): World {
            held()
            go { connected(inside) }
            session()
            says("egv-97")
            return this
        }
    }

    private fun go(test: World.() -> Unit) = runTest { World(this).test() }

    @Test
    fun aStrangersSensorIsNeverConnectedTo() = go {
        chosen()
        assertEquals(listOf("search held"), radio.take())
        go { seen(theirs, "DXCM77", listOf("FEBC"), held = false) }
        go { seen(theirs, "Libre", listOf("FEBC"), held = true) }
        assertEquals(emptyList(), radio.take())
        assertEquals(BrandState.Searching, news.states.last())
    }

    @Test
    fun readsBesideTheDexcomAppAndWritesNothing() = go {
        chosen()
        radio.take()
        held()
        assertEquals(listOf("connect 1111 0"), radio.take())
        go { connected(inside) }
        assertEquals(listOf("listen 3535"), radio.take())
        session()
        says("egv-97")
        assertEquals(listOf("listen 3534", "listen 3536"), radio.take())
        assertEquals(97, news.readings.single().mgdl)
        assertEquals(now - 5, news.readings.single().at)
        assertEquals(BrandState.Live, news.states.last())
        assertEquals(now - 2005, news.facts!!.start)
        assertEquals(now - 2005 + 10 * 86_400, news.facts!!.end)
        assertEquals("DXCM3K", news.facts!!.name)
        // it hangs up after each value: the next connect waits at once, for that is what wakes a sleeping app
        go { lost("the sensor hung up") }
        assertEquals(listOf("connect 1111 2"), radio.take())
        assertEquals(BrandState.Live, news.states.last())
    }

    /** All apps share one link: the value may be here before Sukrara saw the Dexcom app's session. */
    @Test
    fun aValueThatCameBeforeTheSessionWasSeenIsTaken() = go {
        chosen().reads()
        go { lost("the sensor hung up") }
        radio.take()
        now += 300
        go { connected(inside) }
        assertEquals(listOf("listen 3534", "listen 3535"), radio.take())
        val next = trace["egv-97"].copyOf().also { it[2] = (0x07D5 + 300).toByte(); it[3] = ((0x07D5 + 300) shr 8).toByte(); it[6] = 10 }
        go { received(Dexcom.CONTROL.toString(), next, false) }
        assertEquals(2, news.readings.size)
        assertEquals(300, news.readings[1].at - news.readings[0].at)
        assertFalse("WRITE" in radio.did)
    }

    @Test
    fun noValueWhileItWarmsUpNorFromHalfAPacket() = go {
        chosen()
        held()
        go { connected(inside) }
        session()
        says("life-2")
        assertEquals(BrandState.WarmingUp, news.states.last())
        assertTrue(news.facts!!.warmupEnd > now)
        go { received(Dexcom.CONTROL.toString(), trace["egv-97"].copyOf(12), false) }
        go { received(Dexcom.CONTROL.toString(), ByteArray(0), false) }
        assertEquals(0, news.readings.size)
    }

    /** The Dexcom app was taken away, or never opened its session: said once a whole link went by without it. */
    @Test
    fun withoutTheDexcomAppItSaysSo() = go {
        chosen()
        held()
        go { connected(inside) }
        assertFalse(BrandState.WaitingForApp in news.states)
        go { lost("the sensor hung up") }
        assertEquals(BrandState.WaitingForApp, news.states.last())
    }

    /** An old sensor on the same iPhone: skipped, and the search goes on without it. */
    @Test
    fun oneThatHadEndedBeforeIsSkipped() = go {
        chosen()
        held()
        go { connected(inside) }
        session()
        radio.take()
        says("life-8")
        assertEquals(listOf("drop", "drop", "search held"), radio.take())
        held()
        assertEquals(emptyList(), radio.take())
        assertEquals(0, news.readings.size)
    }

    @Test
    fun oneThatStartedLongBeforeIsAskedAbout() = go {
        chosen()
        held()
        go { connected(inside) }
        session()
        says("egv-138")
        assertEquals(BrandState.IsItYours, news.states.last())
        assertEquals(0, news.readings.size)
        val start = news.starts.last()
        assertEquals(now - 87491, start)
        go { isYours(start, true) }
        go { connected(inside) }
        session()
        says("egv-138")
        assertEquals(138, news.readings.single().mgdl)
    }

    @Test
    fun oneThatIsntYoursIsSkipped() = go {
        chosen()
        held()
        go { connected(inside) }
        session()
        says("egv-138")
        go { isYours(news.starts.last(), false) }
        radio.take()
        held()
        assertEquals(emptyList(), radio.take())
        assertEquals(BrandState.Searching, news.states.last())
    }

    /** Its own end: no connect any more, also after a restart, until a new one is chosen. */
    @Test
    fun itsEndHolds() = go {
        chosen().reads()
        says("life-8")
        assertEquals(BrandState.Ended, news.states.last())
        assertEquals(now, news.facts!!.ended)
        radio.take()
        go { lost("the sensor hung up") }
        go { look() }
        go { start() }
        assertEquals(BrandState.Ended, news.states.last())
        assertFalse(radio.did.any { it.startsWith("connect") || it.startsWith("search") })
        go { pair("dexcom-g7", "") {} }
        assertEquals("search held", radio.did.last())
    }

    /** iOS started the app anew: the same sensor by iOS's id, without a search. */
    @Test
    fun afterARestartItConnectsAtOnce() = runTest {
        val first = World(this).chosen().reads()
        val second = World(this, first.store)
        second.go { start() }
        assertEquals(BrandState.Unknown, second.news.states.last())
        assertEquals(97, first.news.readings.single().mgdl)
        second.go { radio(BrandRadioState.On) }
        assertEquals(listOf("connect 1111 0"), second.radio.take())
    }

    /** The iPhone's keychain didn't answer as the app started: the next look reads it, and nobody has to set anything up again. */
    @Test
    fun whatWasLockedIsReadAtTheNextLook() = runTest {
        val first = World(this).chosen().reads()
        val second = World(this, first.store)
        second.store.isLocked = true
        second.go { radio(BrandRadioState.On) }
        second.go { start() }
        assertEquals(BrandState.Locked, second.news.states.last())
        second.go { look() }
        assertEquals(emptyList(), second.radio.take())
        second.store.isLocked = false
        second.go { look() }
        assertEquals(listOf("connect 1111 0"), second.radio.take())
    }

    @Test
    fun oneThatIosForgotIsLookedForAgain() = go {
        chosen().reads()
        radio.knows = false
        radio.take()
        go { lost("the sensor hung up") }
        assertEquals(listOf("connect 1111 2", "search held"), radio.take())
        assertEquals(BrandState.Searching, news.states.last())
        radio.knows = true
        held()
        assertEquals(listOf("connect 1111 0"), radio.take())
    }

    @Test
    fun bluetoothOffAndBack() = go {
        chosen().reads()
        go { radio(BrandRadioState.Off) }
        assertEquals(BrandState.BluetoothOff, news.states.last())
        radio.take()
        go { radio(BrandRadioState.On) }
        assertEquals("connect 1111 0", radio.take().last())
    }

    @Test
    fun aSearchThatFindsNothingSaysSoAndGoesOn() = runTest {
        val world = World(this).chosen()
        advanceTimeBy(BrandSensor.NOT_FOUND_MS + 1)
        assertEquals(BrandState.NotFound, world.news.states.last())
        world.held()
        assertEquals("connect 1111 0", world.radio.take().last())
    }

    /** Nobody knows of a sensor that isn't kept: the page says that it failed. */
    @Test
    fun aFullDiskAndAFamilyItCantRead() = go {
        go { radio(BrandRadioState.On) }
        store.isFull = true
        // a failed assertion within the engine would be survived there
        val kept = ArrayList<Boolean>()
        go { pair("dexcom-g7", "") { kept += it } }
        store.isFull = false
        for (other in listOf("libre3", "aidex-x", "dexcom-g6", "?")) go { pair(other, "ABCDEF") { kept += it } }
        assertEquals(List(5) { false }, kept)
        assertEquals(emptyMap(), store.kept)
    }

    @Test
    fun forgottenItIsGone() = go {
        chosen().reads()
        var isDone = false
        go { forget { isDone = true } }
        assertTrue(isDone)
        assertEquals(null, news.facts)
        assertEquals(BrandState.None, news.states.last())
        assertEquals(emptyMap(), store.kept)
        assertEquals("drop", radio.did.last())
    }
}
