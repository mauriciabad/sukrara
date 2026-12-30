// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.localserver.HttpRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * The phone changes to another person's glucose while a watch still has something for the one before (contracts/watchface/payload README
 * "Another person's glucose"): nothing of it is stored, silences an alert or is offered to log as the new person's.
 */
class AnotherPersonsWatchTest {
    @get:Rule
    val sentLog = SentLog()

    private val clock = FakeClock(Instant.parse("2026-12-26T20:00:00Z"))
    private val secure = InMemorySecureStore()

    /** As the app's record of the source says it (`SourceRecord.cameAt`). */
    private var cameAt = 0L
    private val key = WatchKey(secure, clock, cameAt = { cameAt })
    private val muted = ArrayList<String>()
    private val log = Log()
    private val writes = WatchWrites(key, log, Controls(), clock, log = { SentLog.line(it) })

    /** The phone's own entry path as far as it matters here (TreatmentsModule.fromWatch): an id once, and not from before `since`. */
    private inner class Log : WatchEntries {
        val stored = LinkedHashMap<String, WatchEntry>()
        val listed = ArrayList<String>()
        var slow: CompletableDeferred<Unit>? = null
        override val open = flowOf(true)

        override suspend fun add(e: WatchEntry): WatchLogged {
            slow?.await()
            if (e.id in stored) return WatchLogged.Known(null)
            if (e.at < maxOf(e.since, clock.now().minusSeconds(WatchWrites.DAY_S))) return WatchLogged.When
            stored[e.id] = e
            return WatchLogged.Stored(Treatment(e.id, e.kind, e.amount.toDouble(), e.at, modifiedAt = e.at, origin = TreatmentOrigin.Phone))
        }

        override suspend fun notLogged(e: WatchEntry) {
            listed += e.id
        }

        override suspend fun undo(id: String) = if (stored.remove(id) != null) WatchUndone.Done else WatchUndone.Unknown

        override suspend fun facts() = KindFacts.NONE
    }

    private inner class Controls : AlertControls {
        override suspend fun mute(
            kind: String,
            minutes: Int,
        ) {
            muted += "$kind $minutes"
        }

        override suspend fun unmute(kind: String) = Unit

        override suspend fun remindLess(kind: String) = Unit

        override suspend fun remindAsUsual(kind: String) = Unit

        override suspend fun muteAll(minutes: Int?) {
            muted += "all $minutes"
        }

        override suspend fun unmuteAll() = Unit
    }

    /** Somebody else's glucose from now on: what the app does with the stores then (`AppSources`). */
    private fun change() {
        cameAt = clock.now().toEpochMilli()
        log.stored.clear()
        log.listed.clear()
    }

    private fun theKey() = runBlocking { key.get()!! }

    /** What a watch sends now, signed with [with]: the answer's `r`. */
    private fun send(
        path: String,
        fields: List<Pair<String, String>>,
        with: ByteArray,
    ): String {
        val body = fields + ("mac" to WatchWrites.sign(with, fields.map { it.second })) + ("v" to "${WatchPayload.VERSION}")
        val json = JsonObject(body.associate { (k, v) -> k to JsonPrimitive(v) }).toString()
        val a = writes.answer(HttpRequest("POST", path, emptyMap(), mapOf("content-type" to "application/json"), body = json))
        assertEquals("200 OK", a.status)
        return Json
            .parseToJsonElement(a.body)
            .jsonObject
            .getValue("r")
            .jsonPrimitive.content
    }

    /** A dose of [at]; [late] null = a watch app that doesn't say; [anyway]: *Log anyway* after the pen's question. */
    private fun dose(
        at: Instant,
        with: ByteArray,
        late: String? = "0",
        anyway: Boolean = false,
        id: String = ID,
    ) = send(
        WatchWrites.ENTRIES,
        listOf(
            "id" to id,
            "k" to "rapid",
            "a" to "4.5",
            "t" to "${at.epochSecond}",
            "s" to "${clock.now().epochSecond}",
            "f" to if (anyway) "1" else "0",
        ) + listOfNotNull(late?.let { "late" to it }),
        with,
    )

    private fun mute(
        pressed: Instant,
        with: ByteArray,
    ) = send(
        WatchWrites.MUTE,
        listOf(
            "id" to ID,
            "do" to "mute",
            "side" to "low",
            "min" to "30",
            "s" to "${clock.now().epochSecond}",
            "c" to "${pressed.epochSecond}",
        ),
        with,
    )

    private fun nothingOfIt() {
        assertEquals("stored", emptySet<String>(), log.stored.keys)
        assertEquals("offered to log", emptyList<String>(), log.listed)
        assertEquals("muted", emptyList<String>(), muted)
    }

    @Test
    fun aDoseThatWaitedOnTheWatchIsNeverTheNewPersons() {
        val before = theKey()
        val at = clock.now()
        clock.advance(Duration.ofHours(1))
        change()
        clock.advance(Duration.ofHours(2))
        assertEquals("sig", dose(at, before))
        nothingOfIt()
        // the watch has the new glucose, and the key that came with it: what it finds there waited for that key
        val now = theKey()
        assertFalse(before.contentEquals(now))
        assertEquals("when", dose(at, now, late = "1"))
        nothingOfIt()
    }

    /** It is out of reach for hours and still shows the glucose of before: what is confirmed there meanwhile is that person's too. */
    @Test
    fun norOneConfirmedAfterTheChangeOnAWatchThatHadNotHeardOfIt() {
        val before = theKey()
        change()
        clock.advance(Duration.ofHours(1))
        val at = clock.now()
        assertEquals("sig", dose(at, before))
        assertEquals("when", dose(at, theKey(), late = "1"))
        nothingOfIt()
    }

    /** The log went with the person before, so this phone doesn't know the dose any more: it was in there, and its answer got lost. */
    @Test
    fun norOneThatWasLoggedAndWhoseAnswerGotLost() {
        val before = theKey()
        val at = clock.now()
        assertEquals("stored", dose(at, before))
        change()
        assertEquals("sig", dose(at, before))
        assertEquals("when", dose(at, theKey(), late = "1"))
        nothingOfIt()
        // taken back on the watch instead: there is nothing to take back
        assertEquals("sig", undo(before))
        assertEquals("unknown", undo(theKey()))
    }

    private fun undo(with: ByteArray) =
        send(WatchWrites.UNDO, listOf("id" to ID, "s" to "${clock.now().epochSecond}"), with)

    /** The pen's question was asked for the person before; *Log anyway* is pressed when the watch has the new one's key. */
    @Test
    fun norOneTheWatchAsksAboutOnlyNow() {
        val at = clock.now()
        theKey()
        clock.advance(Duration.ofMinutes(5))
        change()
        clock.advance(Duration.ofMinutes(5))
        assertEquals("when", dose(at, theKey(), anyway = true))
        nothingOfIt()
    }

    @Test
    fun theSecondOfTheChangeIsStillThePersonBefores() {
        clock.instant = Instant.parse("2026-12-26T20:00:05.200Z")
        val at = clock.now()
        val before = theKey()
        clock.instant = Instant.parse("2026-12-26T20:00:05.600Z")
        change()
        val now = theKey()
        assertEquals("sig", dose(at, before))
        assertEquals("when", dose(at, now, anyway = true))
        assertEquals("when", mute(at, now))
        nothingOfIt()
        clock.advance(Duration.ofSeconds(2))
        assertEquals("stored", dose(clock.now(), now))
    }

    @Test
    fun aMuteOfBeforeSilencesNothing() {
        val before = theKey()
        val at = clock.now()
        clock.advance(Duration.ofMinutes(1))
        change()
        val now = theKey()
        clock.advance(Duration.ofMinutes(1))
        assertEquals("sig", mute(at, before))
        assertEquals("when", mute(at, now))
        nothingOfIt()
        assertEquals("the new person's own", "done", mute(clock.now(), now))
        assertEquals(listOf("low 30"), muted)
    }

    @Test
    fun whatTheNewPersonLogsIsLoggedAndListedAsEver() {
        change()
        val now = theKey()
        clock.advance(Duration.ofMinutes(5))
        assertEquals("stored", dose(clock.now(), now, id = OTHER))
        val old = clock.now()
        clock.advance(Duration.ofHours(30))
        assertEquals("too old to log by itself", "when", dose(old, now))
        assertEquals("but theirs", listOf(ID), log.listed)
    }

    /** The key is made when a watch first asks for it, maybe days after the change: *15 min ago* right after that is theirs. */
    @Test
    fun aDoseIsTheNewPersonsFromTheChangeOnNotFromTheKey() {
        val before = clock.now()
        clock.advance(Duration.ofMinutes(1))
        change()
        clock.advance(Duration.ofMinutes(20))
        val now = theKey()
        val at = clock.now().minus(Duration.ofMinutes(15))
        assertEquals("from before the change", "when", dose(before, now))
        assertEquals("a mute counts from the key", "when", mute(clock.now().minusSeconds(60), now))
        nothingOfIt()
        assertEquals("stored", dose(at, now))
    }

    /** The write says the moment of the phone's clock, which was a day ahead then and is right now. */
    @Test
    fun aChangeMadeWithTheClockAheadKeepsNothingWaiting() {
        val right = clock.now()
        clock.advance(Duration.ofDays(1))
        change()
        val key = theKey()
        clock.instant = right
        assertArrayEquals(key, theKey())
        clock.advance(Duration.ofMinutes(5))
        assertEquals("stored", dose(clock.now(), key))
    }

    /** The watch app from before 26 December 2026: nothing says whether it had heard of the change, so the person decides. */
    @Test
    fun aWatchAppThatDoesntSayIsAskedAbout() {
        val at = clock.now()
        clock.advance(Duration.ofMinutes(1))
        change()
        val now = theKey()
        clock.advance(Duration.ofMinutes(1))
        assertEquals("when", dose(at, now, late = null))
        nothingOfIt()
        assertEquals("when", dose(clock.now(), now, late = null))
        assertEquals(emptySet<String>(), log.stored.keys)
        assertEquals(listOf(ID), log.listed)
    }

    @Test
    fun thereAndBackAgainIsAPersonOfTheirOwn() {
        val first = theKey()
        val at = clock.now()
        change()
        clock.advance(Duration.ofMinutes(10))
        val second = theKey()
        change()
        clock.advance(Duration.ofMinutes(10))
        val third = theKey()
        assertEquals("sig", dose(at, first))
        assertEquals("sig", dose(at, second))
        assertEquals("when", dose(at, third, late = "1"))
        nothingOfIt()
    }

    /** The change is one write, and the key goes by it: Android may end the app right after. */
    @Test
    fun theKeyGoesByTheChangeAloneAndIsKept() =
        runBlocking {
            val before = theKey()
            change()
            val started = WatchKey(secure, clock, cameAt = { cameAt })
            val now = started.get()!!
            assertFalse(before.contentEquals(now))
            assertArrayEquals("asked again", now, started.get())
            assertArrayEquals("and after a restart", now, WatchKey(secure, clock, cameAt = { cameAt }).get())
        }

    /** The clean-up of a change waits for it: stored after that, it would be the new person's. */
    @Test
    fun aWriteUnderWayIsWaitedFor() =
        runBlocking {
            val slow = CompletableDeferred<Unit>().also { log.slow = it }
            val k = theKey()
            val answer = async(Dispatchers.IO) { dose(clock.now(), k) }
            while (!key.turn.isLocked) Thread.sleep(5)
            assertFalse("the change waits", key.turn.tryLock())
            slow.complete(Unit)
            assertEquals("stored", answer.await())
            assertTrue(key.turn.tryLock())
        }

    private companion object {
        const val ID = "4f8a2c1e-7b3d-4e5f-9a1b-2c3d4e5f6a7b"
        const val OTHER = "5f8a2c1e-7b3d-4e5f-9a1b-2c3d4e5f6a7b"
    }
}
