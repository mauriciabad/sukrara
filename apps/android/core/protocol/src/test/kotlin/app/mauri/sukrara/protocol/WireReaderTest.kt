// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol

import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.protocol.ble.BleFraming
import app.mauri.sukrara.protocol.testing.OgsVectors
import app.mauri.sukrara.protocol.testing.OutsideMessages
import app.mauri.sukrara.protocol.testing.OutsideMessages.onAPhonesThread
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What everybody's messages are read with: an event from the element it is, and nothing over the bounds. */
class WireReaderTest {
    private val vectors = OgsVectors()

    /** The reference's events, whose ids and signatures were made elsewhere: each field comes out as it was sent. */
    @Test fun anEventIsReadStraightFromTheMessageItCameIn() {
        assertTrue(vectors.events.isNotEmpty())
        vectors.root.getValue("events").jsonObject.forEach { (name, sent) ->
            val message = WireReader.read("[\"EVENT\",\"sub\",$sent]") as JsonArray
            assertEquals(name, vectors.events.getValue(name), SignedEvent.of(message[2]))
        }
        // written another way (escapes, spaces, a field nobody knows): the same event
        val event =
            vectors.events.values
                .first()
                .copy(content = "a \"quote\", a / and an é", createdAt = 1_792_000_000)
        val sent =
            event
                .toJson()
                .replace("/ and an é", "\\/ and an \\u00e9")
                .replace(",\"", " , \"")
                .dropLast(1) + ",\"more\":{\"id\":[1]}}"
        assertEquals(event, SignedEvent.of(WireReader.read(sent)))
        assertEquals(event, SignedEvent.parse(sent))
    }

    @Test fun whatIsNoEventIsNull() {
        val event =
            vectors.events.values
                .first()
                .toJson()
        assertNotNull(SignedEvent.of(WireReader.read(event)))
        assertNull(SignedEvent.of(null))
        assertNull(SignedEvent.of(JsonPrimitive(event)))
        assertNull(SignedEvent.of(WireReader.read("[$event]")))
        assertNull(SignedEvent.of(WireReader.read("{}")))
        assertNull(SignedEvent.of(WireReader.read(event.replaceFirst("\"id\":\"", "\"id\":7,\"was\":\""))))
        assertNull(SignedEvent.of(WireReader.read(event.replaceFirst("\"tags\":", "\"tags\":null,\"were\":"))))
    }

    @Test fun theBoundsAreExact() {
        fun nested(levels: Int) = "[".repeat(levels) + "]".repeat(levels)
        assertNotNull(WireReader.read(nested(WireReader.MAX_DEPTH)))
        assertNull(WireReader.read(nested(WireReader.MAX_DEPTH + 1)))
        // beside each other they don't add up
        assertNotNull(WireReader.read("[" + List(100) { nested(WireReader.MAX_DEPTH - 1) }.joinToString(",") + "]"))

        fun long(size: Int) = "\"" + "x".repeat(size - 2) + "\""
        assertNotNull(WireReader.read(long(WireReader.MAX_CHARS)))
        assertNull(WireReader.read(long(WireReader.MAX_CHARS + 1)))
        assertNull(WireReader.read("no JSON"))
    }

    /** The longest message of each way in, all of it one inside the other, on a thread as a phone has them. */
    @Test fun aDeepMessageIsNoMessage() {
        val event = vectors.events.values.first()
        for (size in listOf(BleFraming.MAX_MESSAGE, WireReader.MAX_CHARS)) {
            for (arrays in listOf(false, true)) {
                val sent = OutsideMessages.deep(event, size, arrays)
                assertTrue(sent.length in size - 8..size)
                onAPhonesThread { assertNull(WireReader.read(sent)) }
            }
        }
    }

    /**
     * Why the depth has a bound of our own: a reader without one takes the longest message a phone nearby may send, and
     * then its element can't be written as text (or compared, or hashed) on such a thread. The library's reader has had
     * a bound of its own since 1.12; before, it had none.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun withoutABoundTheElementIsTooDeepForAThread() {
        val unbound = Json { maxNestingDepth = Int.MAX_VALUE }
        val sent = OutsideMessages.deep(vectors.events.values.first(), BleFraming.MAX_MESSAGE)
        assertThrows(StackOverflowError::class.java) {
            onAPhonesThread { unbound.parseToJsonElement(sent).toString() }
        }
    }

    /** Room to spare for everything the apps send each other: every file in contracts/ is within the depth, whole. */
    @Test fun everythingInTheContractsIsWithinTheBounds() {
        val files =
            Contracts.root
                .walk()
                .filter { it.isFile && it.extension == "json" }
                .toList()
        assertTrue(files.size > 100)
        for (f in files) WireJson.parseToJsonElement(f.readText())
        // the messages' own: a file of dozens of them is shorter than the longest message
        val messages = files.filter { it.startsWith(Contracts.root.resolve("protocol")) }
        assertTrue(messages.size > 10)
        for (f in messages) assertNotNull(f.name, WireReader.read(f.readText()))
    }
}
