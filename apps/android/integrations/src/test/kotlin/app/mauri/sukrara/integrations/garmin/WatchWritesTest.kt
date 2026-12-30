// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.localserver.HttpAnswer
import app.mauri.sukrara.integrations.localserver.HttpRequest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.time.Duration
import java.time.Instant

/**
 * contracts/watchface/payload entries.json and mutes.json on Android's endpoint: the signature, the send time, the id and
 * the kind are checked here and nothing reaches the phone's path when one fails; the rest goes to the phone's entry path
 * (its own rules: WatchEntryTest in :feature:treatments) with the fields as sent, and its outcome comes back as the
 * contract's answer. Mutes run the alert runtime's own actions, each id once.
 */
class WatchWritesTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val entries = Json.parseToJsonElement(Contracts.file("watchface/payload/entries.json").readText()).jsonObject
    private val mutes = Json.parseToJsonElement(Contracts.file("watchface/payload/mutes.json").readText()).jsonObject
    private val undos = Json.parseToJsonElement(Contracts.file("watchface/payload/undos.json").readText()).jsonObject
    private val now = entries.getValue("now").jsonPrimitive.long
    private val clock = FakeClock(Instant.ofEpochSecond(now))
    private val bytes =
        entries
            .getValue("key")
            .jsonPrimitive.content
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

    /** The fixtures' key as this phone keeps it, made at [since] (epoch s). */
    private fun key(since: Long): WatchKey {
        val secure = InMemorySecureStore()
        runBlocking { secure.write(WatchKey.NAME, bytes + ByteBuffer.allocate(16).putLong(since).array()) }
        return WatchKey(secure, clock)
    }

    private val made = entries.getValue("since").jsonPrimitive.long

    /** The phone's path as the case's answer says it ended; records what it was handed. */
    private class Port : WatchEntries {
        var outcome: WatchLogged = WatchLogged.Off
        val got = ArrayList<WatchEntry>()
        override val open = flowOf(true)

        override suspend fun add(e: WatchEntry): WatchLogged {
            got += e
            return outcome
        }

        val late = ArrayList<WatchEntry>()

        override suspend fun notLogged(e: WatchEntry) {
            late += e
        }

        var undone: WatchUndone = WatchUndone.Off
        val undos = ArrayList<String>()

        override suspend fun undo(id: String): WatchUndone {
            undos += id
            return undone
        }

        override suspend fun facts() = KindFacts.NONE
    }

    private fun request(
        path: String,
        c: JsonObject,
    ): HttpRequest {
        val body = c.getValue("body").jsonObject
        val form = c.getValue("encoding").jsonPrimitive.content == "form"
        val text =
            if (form) {
                body.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v.jsonPrimitive.content, "UTF-8") }
            } else {
                body.toString()
            }
        val type = if (form) "application/x-www-form-urlencoded" else "application/json"
        return HttpRequest("POST", path, emptyMap(), mapOf("content-type" to type), body = text)
    }

    private fun treatment(
        e: JsonObject?,
        id: String,
    ): Treatment? {
        e ?: return null
        val at = Instant.ofEpochSecond(e.getValue("t").jsonPrimitive.long)
        return Treatment(
            id,
            KINDS.getValue(e.getValue("k").jsonPrimitive.content),
            e.getValue("a").jsonPrimitive.double,
            at,
            modifiedAt = at,
            origin = TreatmentOrigin.Phone,
        )
    }

    @Test
    fun everyEntryCase() {
        for (c in entries.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val answer = c.getValue("answer").jsonObject
            val r = answer.getValue("r").jsonPrimitive.content
            val body = c.getValue("body").jsonObject
            val id = body.getValue("id").jsonPrimitive.content
            // the signed text is the body's fields in the contract's order
            val late = body["late"]?.jsonPrimitive?.content
            val fields = listOf("id", "k", "a", "t", "s", "f") + listOfNotNull("late".takeIf { late != null })
            val signed = fields.joinToString("|") { body.getValue(it).jsonPrimitive.content }
            assertEquals(name, c.getValue("signed").jsonPrimitive.content, signed)
            val port = Port()
            port.outcome =
                when (r) {
                    "stored" -> {
                        WatchLogged.Stored(treatment(answer.getValue("e").jsonObject, id)!!)
                    }

                    "known" -> {
                        WatchLogged.Known(treatment(answer["e"]?.takeIf { it !is JsonNull }?.jsonObject, id))
                    }

                    "pen" -> {
                        answer.getValue("pen").jsonObject.let {
                            WatchLogged.Pen(it.getValue("t").jsonPrimitive.long, it.getValue("a").jsonPrimitive.double)
                        }
                    }

                    "amount" -> {
                        WatchLogged.Amount
                    }

                    "when" -> {
                        WatchLogged.When
                    }

                    "off" -> {
                        WatchLogged.Off
                    }

                    else -> {
                        WatchLogged.Off
                    }
                }
            val since =
                c["phone"]
                    ?.jsonObject
                    ?.get("since")
                    ?.jsonPrimitive
                    ?.long ?: made
            val writes = WatchWrites(key(since), port, null, clock, log = { SentLog.line(it) })
            val a = writes.answer(request(WatchWrites.ENTRIES, c))
            assertEquals(name, "200 OK", a.status)
            assertJson(name, answer, Json.parseToJsonElement(a.body))
            if (r in setOf("v", "sig", "clock", "id", "kind")) {
                assertTrue("$name: never reaches the phone's path", port.got.isEmpty())
            } else {
                val e = port.got.single()
                assertEquals(name, id, e.id)
                assertEquals(name, KINDS.getValue(body.getValue("k").jsonPrimitive.content), e.kind)
                assertEquals(name, body.getValue("a").jsonPrimitive.content, e.amount)
                assertEquals(name, body.getValue("t").jsonPrimitive.long, e.at.epochSecond)
                assertEquals(name, body.getValue("f").jsonPrimitive.content == "1", e.force)
                // the watch says whether it waited for the key; one that can't say is judged by when the phone made it
                val taken = mapOf(null to Instant.ofEpochSecond(since), "0" to Instant.EPOCH, "1" to Instant.MAX)
                assertEquals("$name: since when it is taken", taken.getValue(late), e.since)
                // what the watch lets go as too old, the phone keeps
                assertEquals(name, listOfNotNull(e.copy(at = minOf(e.at, clock.now())).takeIf { r == "when" }), port.late)
            }
        }
    }

    @Test
    fun everyUndoCase() {
        assertEquals(now, undos.getValue("now").jsonPrimitive.long)
        for (c in undos.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val answer = c.getValue("answer").jsonObject
            val r = answer.getValue("r").jsonPrimitive.content
            val body = c.getValue("body").jsonObject
            val id = body.getValue("id").jsonPrimitive.content
            val signed = listOf("id", "s").joinToString("|") { body.getValue(it).jsonPrimitive.content }
            assertEquals(name, c.getValue("signed").jsonPrimitive.content, signed)
            val port = Port()
            WatchUndone.entries.firstOrNull { it.r == r }?.let { port.undone = it }
            val writes = WatchWrites(key(made), port, null, clock, log = { SentLog.line(it) })
            val a = writes.answer(request(WatchWrites.UNDO, c))
            assertEquals(name, "200 OK", a.status)
            assertJson(name, answer, Json.parseToJsonElement(a.body))
            if (r in setOf("sig", "clock", "id")) {
                assertTrue("$name: never reaches the phone's delete", port.undos.isEmpty())
            } else {
                assertEquals(name, listOf(id), port.undos)
            }
            assertTrue("$name: nothing logged", port.got.isEmpty())
            // what the same phone gets after it: the entry itself, which was on its way
            val then = c["then"]?.jsonObject ?: continue
            port.outcome = WatchLogged.Off
            val b = writes.answer(request(WatchWrites.ENTRIES, then))
            assertJson("$name, then", then.getValue("answer"), Json.parseToJsonElement(b.body))
            assertTrue("$name, then: never reaches the phone's log", port.got.isEmpty() && port.late.isEmpty())
        }
    }

    /**
     * A phone that gives no key, met by a watch that has one of before (#429: closed again after it was open). `sig` would keep what
     * was logged in between on the watch until another key comes, and this phone's stays the same: no answer, and it comes again.
     */
    @Test
    fun aPhoneThatGivesNoKeyTakesNothingAndAnswersNothing() {
        val port = Port()
        val writes = WatchWrites(null, port, null, clock, log = { SentLog.line(it) })
        for ((path, file) in mapOf(WatchWrites.ENTRIES to entries, WatchWrites.UNDO to undos, WatchWrites.MUTE to mutes)) {
            val a = writes.answer(request(path, file.getValue("cases").jsonArray[0].jsonObject))
            assertEquals(path, HttpAnswer("503 Service Unavailable", "{}"), a)
        }
        assertTrue(port.got.isEmpty() && port.late.isEmpty() && port.undos.isEmpty())
    }

    /**
     * After `sig` the watch waits for another key, and this phone's stays the same: a dose sent while the Keystore was busy would
     * never leave the watch, and nobody would hear of it. So it gets no answer, and the watch sends it again.
     */
    @Test
    fun aKeyThatCantBeReadForNowLeavesTheDoseOnTheWatch() {
        val c = entries.getValue("cases").jsonArray[0].jsonObject
        val port = Port()
        val answer = c.getValue("answer").jsonObject
        val id = answer.getValue("id").jsonPrimitive.content
        port.outcome = WatchLogged.Stored(treatment(answer.getValue("e").jsonObject, id)!!)
        val secure = Refusing(null)
        runBlocking { secure.write(WatchKey.NAME, bytes + ByteBuffer.allocate(16).putLong(made).array()) }
        secure.why = SecretUnreadableException(WatchKey.NAME, transient = true, cause = null)
        val writes = WatchWrites(WatchKey(secure, clock), port, null, clock, log = { SentLog.line(it) })
        assertEquals("503 Service Unavailable", writes.answer(request(WatchWrites.ENTRIES, c)).status)
        assertTrue(port.got.isEmpty())
        secure.why = null
        assertTrue(writes.answer(request(WatchWrites.ENTRIES, c)).body.contains("\"r\":\"stored\""))
    }

    /** Its answer was lost, so the watch sends it again hours later: a treatment logged since keeps the lows quiet. */
    @Test
    fun anUnmuteDoneOnceIsNeverDoneAgainWhileItCounts() {
        var back = 0
        val controls =
            object : AlertControls {
                override suspend fun mute(
                    kind: String,
                    minutes: Int,
                ) = Unit

                override suspend fun unmute(kind: String) {
                    back++
                }

                override suspend fun remindLess(kind: String) = Unit

                override suspend fun remindAsUsual(kind: String) = Unit

                override suspend fun muteAll(minutes: Int?) = Unit

                override suspend fun unmuteAll() = Unit
            }
        val writes = WatchWrites(key(made), Port(), controls, clock, log = { SentLog.line(it) })
        val pressed = clock.now().epochSecond

        fun send(): String {
            val s = clock.now().epochSecond
            val fields = listOf("d6b71945-0a6a-4972-8788-b35001122340", "unmute", "low", "0", "$s", "$pressed")
            val body = listOf("id", "do", "side", "min", "s", "c").zip(fields).toMap()
            val json = JsonObject((body + ("mac" to WatchWrites.sign(bytes, fields)) + ("v" to "7")).mapValues { JsonPrimitive(it.value) })
            val type = mapOf("content-type" to "application/json")
            val a = writes.answer(HttpRequest("POST", WatchWrites.MUTE, emptyMap(), type, body = json.toString()))
            return Json
                .parseToJsonElement(a.body)
                .jsonObject
                .getValue("r")
                .jsonPrimitive.content
        }
        assertEquals("done", send())
        clock.advance(Duration.ofHours(3))
        assertEquals("known", send())
        assertEquals(1, back)
    }

    /** A full phone: no answer at all, so the watch keeps the dose; never one that lets it go. */
    @Test
    fun whatThePhoneCouldntStoreStaysOnTheWatch() {
        val c = entries.getValue("cases").jsonArray[0].jsonObject
        val lines = ArrayList<String>()
        val full =
            object : WatchEntries by WatchEntries.None {
                override suspend fun add(e: WatchEntry): WatchLogged = throw IllegalStateException("disk full")
            }
        val a = WatchWrites(key(made), full, null, clock, log = { lines += it }).answer(request(WatchWrites.ENTRIES, c))
        assertEquals(HttpAnswer("503 Service Unavailable", "{}"), a)
        assertEquals(listOf("watch write failed: IllegalStateException, the watch keeps it"), lines)
    }

    @Test
    fun notARequestIsABadRequest() {
        val w = WatchWrites(key(made), Port(), null, clock, log = { SentLog.line(it) })
        assertEquals(
            "400 Bad Request",
            w
                .answer(
                    HttpRequest(
                        "POST",
                        WatchWrites.ENTRIES,
                        emptyMap(),
                        mapOf("content-type" to "application/json"),
                        "{",
                    ),
                ).status,
        )
        assertEquals("400 Bad Request", w.answer(HttpRequest("POST", WatchWrites.ENTRIES, emptyMap(), emptyMap(), """{"id":"x"}""")).status)
        assertEquals("404 Not Found", w.answer(HttpRequest("POST", "sukrara/other", emptyMap(), emptyMap(), "")).status)
    }

    @Test
    fun everyMuteCaseInOrder() {
        val calls = ArrayList<String>()
        val controls =
            object : AlertControls {
                override suspend fun mute(
                    kind: String,
                    minutes: Int,
                ) {
                    calls += "mute($kind,$minutes)"
                }

                override suspend fun unmute(kind: String) {
                    calls += "unmute($kind)"
                }

                override suspend fun remindLess(kind: String) {
                    calls += "remindLess($kind)"
                }

                override suspend fun remindAsUsual(kind: String) {
                    calls += "remindAsUsual($kind)"
                }

                override suspend fun muteAll(minutes: Int?) {
                    calls += "muteAll($minutes)"
                }

                override suspend fun unmuteAll() {
                    calls += "unmuteAll()"
                }
            }
        val since = mutes.getValue("since").jsonPrimitive.long
        var old: Boolean? = null
        val writes = WatchWrites(key(since), Port(), controls, clock, log = { SentLog.line(it) }) { old = !it }
        for (c in mutes.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val body = c.getValue("body").jsonObject
            // c last, and only where the watch says it (the builds before 26 December 2026 don't)
            val signed = listOf("id", "do", "side", "min", "s", "c").mapNotNull { body[it]?.jsonPrimitive?.content }.joinToString("|")
            assertEquals(name, c.getValue("signed").jsonPrimitive.content, signed)
            calls.clear()
            val a = writes.answer(request(WatchWrites.MUTE, c))
            assertEquals(name, "200 OK", a.status)
            assertJson(name, c.getValue("answer"), Json.parseToJsonElement(a.body))
            val call = c["calls"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
            assertEquals(name, listOfNotNull(call), calls)
            val r =
                c
                    .getValue("answer")
                    .jsonObject
                    .getValue("r")
                    .jsonPrimitive.content
            if (r == "done" || r == "when") assertEquals("$name: the watch app needs its update", "c" !in body, old)
        }
    }

    @Test
    fun theKeyIsMadeOnceAndKept() =
        runBlocking {
            val secure = InMemorySecureStore()
            val first = WatchKey(secure, clock)
            val k = first.get()!!
            assertEquals(32, k.size)
            assertEquals(clock.now(), first.since())
            clock.advance(Duration.ofDays(3))
            val restarted = WatchKey(secure, clock)
            assertTrue(k.contentEquals(restarted.get()!!))
            assertEquals("still when it was made", clock.now() - Duration.ofDays(3), restarted.since())
            assertNull(restarted.error)
            assertFalse(WatchKey(InMemorySecureStore(), clock).get()!!.contentEquals(k))
        }

    /** #429: the store refused the key's name for five weeks, and nothing said so. */
    @Test
    fun aKeyThatCantBeMadeOrReadSaysWhy() =
        runBlocking {
            val secure = Refusing(IllegalArgumentException("unknown secret"))
            val key = WatchKey(secure, clock)
            assertNull(key.get())
            assertNull(key.since())
            assertEquals("IllegalArgumentException", key.error)
            // the store works again: made then
            secure.why = null
            assertEquals(32, key.get()!!.size)
            assertNull(key.error)
        }

    @Test
    fun aBusyStoreKeepsItsKeyAndADamagedOneGetsANewOne() =
        runBlocking {
            val secure = Refusing(null)
            val first = WatchKey(secure, clock).get()!!
            clock.advance(Duration.ofDays(1))
            // the Keystore is busy: no key for now, and never a new one over it
            secure.why = SecretUnreadableException(WatchKey.NAME, transient = true, cause = null)
            val restarted = WatchKey(secure, clock)
            assertNull(restarted.get())
            assertEquals("SecretUnreadableException", restarted.error)
            assertEquals(1, secure.written)
            secure.why = null
            assertTrue(first.contentEquals(restarted.get()!!))
            // it will never open again: a new one from now on, so what waited for the old one isn't taken
            secure.why = SecretUnreadableException(WatchKey.NAME, transient = false, cause = null)
            val damaged = WatchKey(secure, clock)
            assertFalse(first.contentEquals(damaged.get()!!))
            assertEquals(clock.now(), damaged.since())
        }

    @Test
    fun aClockThatWasAheadWhenTheKeyWasMadeRefusesNothingLater() =
        runBlocking {
            val secure = InMemorySecureStore()
            val right = clock.now()
            clock.advance(Duration.ofDays(365))
            val key = WatchKey(secure, clock)
            val k = key.get()!!
            clock.instant = right
            assertEquals("the same process", right, key.since())
            assertTrue("the same key", k.contentEquals(key.get()!!))
            assertEquals("and after a restart", right, WatchKey(secure, clock).since())
        }

    /** A store in memory whose reads end in [why], and whose writes do unless it is a secret that can't be read. */
    private class Refusing(
        var why: Exception?,
    ) : SecureStore {
        private val kept = InMemorySecureStore()
        var written = 0

        override suspend fun read(name: String): ByteArray? = why?.let { throw it } ?: kept.read(name)

        override suspend fun write(
            name: String,
            bytes: ByteArray,
        ) {
            why?.takeIf { it !is SecretUnreadableException }?.let { throw it }
            written++
            kept.write(name, bytes)
        }

        override suspend fun delete(name: String) = kept.delete(name)
    }

    /** Same JSON, numbers by value. */
    private fun assertJson(
        where: String,
        expected: JsonElement,
        actual: JsonElement,
    ) {
        when (expected) {
            is JsonObject -> {
                val o = actual as? JsonObject ?: throw AssertionError("$where: $actual")
                assertEquals("$where: keys", expected.keys, o.keys)
                expected.forEach { (k, v) -> assertJson("$where.$k", v, o.getValue(k)) }
            }

            is JsonPrimitive -> {
                if (expected is JsonNull || expected.isString || expected.booleanOrNull != null) {
                    assertEquals(where, expected, actual)
                } else {
                    assertEquals(where, expected.double, (actual as JsonPrimitive).double, 1e-9)
                }
            }

            else -> {
                assertEquals(where, expected.jsonArray, actual.jsonArray)
            }
        }
    }

    private companion object {
        val KINDS =
            mapOf(
                "rapid" to TreatmentKind.RapidInsulin,
                "long" to TreatmentKind.LongInsulin,
                "carbs" to TreatmentKind.Carbs,
                "note" to TreatmentKind.Note,
            )
    }
}
