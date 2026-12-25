// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.desktop.FakePhones.Companion.DAY
import app.mauri.sukrara.desktop.FakePhones.Companion.now
import app.mauri.sukrara.desktop.FakePhones.Phone
import app.mauri.sukrara.desktop.FakePhones.Worn
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import app.mauri.sukrara.sensor.juggluco.lan.LanJuggluco
import app.mauri.sukrara.sensor.juggluco.lan.LanMemory
import app.mauri.sukrara.sensor.juggluco.lan.LanPace
import app.mauri.sukrara.sensor.juggluco.lan.LanPerson
import app.mauri.sukrara.sensor.juggluco.lan.LanRecord
import app.mauri.sukrara.sensor.juggluco.lan.LanStranger
import app.mauri.sukrara.sensor.juggluco.lan.LanTypedSecret
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What docs/67 "Juggluco on this network" says of whom a phone is read for, where the moment counts or no window comes to. */
class LanJugglucoTest {
    /** A disk whose writes wait while it is [held]. */
    private class SlowDisk(
        private val disk: StateStore<LanRecord>,
    ) : StateStore<LanRecord> by disk {
        @Volatile var held: CompletableDeferred<Unit>? = null
        val writes = CompletableDeferred<Unit>()

        override suspend fun update(transform: (LanRecord) -> LanRecord) {
            held?.let {
                writes.complete(Unit)
                it.await()
            }
            disk.update(transform)
        }
    }

    /** [here]: of whom the history is that is open. */
    private class World(
        phones: FakePhones,
        private val here: Set<String>,
        pace: LanPace = LanPace(),
    ) {
        val disk = SlowDisk(InMemoryStateStore(LanRecord()))
        val memory = LanMemory(disk, InMemoryStateStore(LanRecord()))
        val stored = InMemoryReadingsRepository()
        private val secure = InMemorySecureStore()
        val secret = JugglucoSecret(secure)
        val typed = LanTypedSecret(secure)
        val source =
            LanJuggluco(
                memory,
                secret,
                TestServers(arrayOf("--juggluco", phones.argument)).home,
                stored,
                { here },
                typed,
                NetworkState.Always,
                SystemClock,
                { System.nanoTime() / 1_000_000 },
                Dispatchers.IO,
                flowOf(14 * 1_440),
                pace = pace,
            )

        /** Whether another person's history was opened by the last answer. */
        var another: Boolean? = null

        private val change: suspend (Boolean, suspend () -> Unit) -> Unit = { a, block ->
            another = a
            block()
        }

        suspend fun site(
            url: String,
            token: String? = null,
            same: Boolean? = null,
        ) = source.site(url, token, same, { true }, change)

        suspend fun patient(
            id: String?,
            same: Boolean?,
        ) = source.patient(id, same, { true }, change)

        val r get() = memory.now.value

        fun sensorsOf(key: String) = r.people[key]?.sensors
    }

    private fun ana() = Phone(Worn("ANA1", now() - 9 * DAY, 110))

    private fun leo() = Phone(Worn("LEO0", now() - 20 * DAY, 200, end = now() - 6 * DAY), Worn("LEO1", now() - 6 * DAY, 200))

    private suspend fun until(
        what: String,
        so: suspend () -> Boolean,
    ) = withTimeout(60_000) {
        while (!so()) delay(50)
        what
    }

    /** What her phone says while the answer about his is being written is hers: her sensor in his list would let her readings into his history. */
    @Test fun whatWasSaidBeforeTheAnswer() =
        FakePhones("192.168.1.23", "192.168.1.77").use { phones ->
            val ana = ana()
            phones["192.168.1.23"] = ana
            phones["192.168.1.77"] = leo()
            runBlocking {
                val w = World(phones, here = setOf("a"))
                w.memory.update {
                    LanRecord("192.168.1.23", "a", mapOf("a" to LanPerson(setOf("ANA1"), seenS = now())), LanStranger("192.168.1.77", setOf("LEO1"), chosen = true))
                }
                val reads = launch(Dispatchers.IO) { w.source.readings.collect { w.stored.upsert(it) } }
                until("she is read") { ana.asked.any { "/x/live" in it.path } && w.r.person.turns.serial == "ANA1" && w.stored.latest().first() != null }
                delay(1_000)
                val held = CompletableDeferred<Unit>()
                w.disk.held = held
                try {
                    val answer = async(Dispatchers.IO) { w.patient("192.168.1.77", false) }
                    w.disk.writes.await()
                    // her next sensor reads its first value now
                    val lists = ana.asked.count { "/x/stream" in it.path }
                    ana.sensors += Worn("ANA2", now() - 2 * 3_600, 130)
                    ana.reads(135)
                    until("asked of whom that is") { ana.asked.count { "/x/stream" in it.path } > lists }
                    delay(1_000)
                    w.disk.held = null
                    held.complete(Unit)
                    assertNull(answer.await())
                    until("hers is learnt") { "ANA2" in w.r.people.values.flatMap { it.sensors } }
                    assertTrue(w.r.read != "a")
                    assertEquals("his", setOf("LEO1"), w.sensorsOf(w.r.read))
                    assertEquals("hers", setOf("ANA1", "ANA2"), w.sensorsOf("a"))
                } finally {
                    w.disk.held = null
                    held.complete(Unit)
                    reads.cancelAndJoin()
                }
            }
        }

    /** Ana was read once; now another source's history is here, Leo's. His phone is the same person's as that: her list and history stay hers. */
    @Test fun theSamePersonAsAnotherSources() =
        FakePhones("192.168.1.23", "192.168.1.77").use { phones ->
            phones["192.168.1.23"] = ana()
            phones["192.168.1.77"] = leo()
            runBlocking {
                val w = World(phones, here = emptySet())
                w.memory.update { LanRecord("192.168.1.23", "a", mapOf("a" to LanPerson(setOf("ANA1"), seenS = now()))) }
                assertNull(w.site("192.168.1.77"))
                assertEquals("192.168.1.23" to "192.168.1.77", w.r.address to w.r.waits?.address)
                assertNull(w.patient("192.168.1.77", true))
                assertEquals("192.168.1.77" to null, w.r.address to w.r.waits)
                assertTrue(w.r.read != "a" && w.another == true)
                assertEquals(setOf("ANA1"), w.sensorsOf("a"))
                assertEquals(setOf("LEO1", "LEO0"), w.sensorsOf(w.r.read))
            }
        }

    /** *The same person* was said wrongly: *someone else* takes the phone away again, with every sensor it could be known by. */
    @Test fun aWrongAnswerIsTakenBack() =
        FakePhones("192.168.1.77").use { phones ->
            phones["192.168.1.77"] = leo()
            runBlocking {
                val w = World(phones, here = setOf("a"))
                w.memory.update { LanRecord("192.168.1.77", "a", mapOf("a" to LanPerson(setOf("ANA1", "LEO0", "LEO1"), seenS = now(), reads = "LEO1"))) }
                assertNull(w.site("192.168.1.77", same = false))
                assertTrue(w.r.read != "a" && w.another == true)
                assertEquals(setOf("ANA1"), w.sensorsOf("a"))
                assertEquals(setOf("LEO1", "LEO0"), w.sensorsOf(w.r.read))
            }
        }

    /** A look that couldn't ask everywhere in its time isn't done; what it found by then is there. */
    @Test fun aLookThatWasCut() =
        FakePhones("192.168.1.23", "192.168.1.77").use { phones ->
            phones["192.168.1.23"] = ana()
            phones.at("192.168.1.77").other = { Thread.sleep(3_000) }
            runBlocking {
                val w = World(phones, here = emptySet(), pace = LanPace(look = 1_400))
                assertEquals("unreachable", w.source.look())
                assertEquals(listOf("192.168.1.23" to false), w.source.view.first().found?.map { (at, secret) -> at.toString() to secret })
                phones.at("192.168.1.77").other = null
                assertNull(World(phones, here = emptySet()).source.look())
            }
        }

    /** The secret of a phone that waits: hers stays hers until the answer, and an end in the middle of the change is made up for by the next start. */
    @Test fun aSecretTypedForAnother() =
        FakePhones("192.168.1.23", "192.168.1.77").use { phones ->
            phones["192.168.1.23"] = Phone(*ana().sensors.toTypedArray(), secret = "hers")
            phones["192.168.1.77"] = Phone(*leo().sensors.toTypedArray(), secret = "his")
            runBlocking {
                val w = World(phones, here = setOf("a"))
                w.memory.update { LanRecord("192.168.1.23", "a", mapOf("a" to LanPerson(setOf("ANA1"), seenS = now()))) }
                w.secret.save("hers")
                assertEquals("refused", w.site("192.168.1.77"))
                assertNull(w.site("192.168.1.77", "his"))
                assertEquals("hers", w.secret.read())
                assertNull("the one typed for it is kept", w.site("192.168.1.77"))
                w.source.load()
                assertEquals("hers", w.secret.read())
                assertEquals("his" to null, w.typed.of("192.168.1.77") to w.typed.of("192.168.1.23"))
                w.memory.update { it.copy(address = "192.168.1.77", waits = null) }
                w.source.load()
                assertEquals("his" to null, w.secret.read() to w.typed.of("192.168.1.77"))
            }
        }
}
