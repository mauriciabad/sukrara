// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The interface's messages (docs/67): each example of contracts/windows/logic.json is read and written back equal, on both sides. */
class MessagesTest {
    private fun same(
        example: JsonElement,
        again: String,
    ) = assertEquals(plain(example), plain(Json.parseToJsonElement(again)))

    private fun fromWindow(line: String) = Wire.encodeToString(ToLogic.serializer(), Wire.decodeFromString(ToLogic.serializer(), line))

    private fun toWindow(line: String) = lineOf(messageOf(line))

    /** 1 and 1.0 are the same number. */
    private fun plain(e: JsonElement): Any? =
        when (e) {
            is JsonObject -> e.mapValues { plain(it.value) }
            is JsonArray -> e.map(::plain)
            is JsonPrimitive -> if (e.isString) "\"${e.content}\"" else e.doubleOrNull ?: e.content
        }

    private val file = (System.getProperty("sukrara.messages")?.let(::File) ?: Contracts.root.resolve("windows/logic.json")).takeIf { it.exists() }

    private fun examples(of: String): List<JsonObject> {
        assumeTrue("contracts/windows/logic.json isn't here yet", file != null)
        return ((Json.parseToJsonElement(file!!.readText()) as JsonObject).getValue(of) as JsonArray).map { it as JsonObject }.also { assertTrue(it.isNotEmpty()) }
    }

    private fun JsonObject.text(key: String) = (getValue(key) as JsonPrimitive).content

    @Test fun whatTheLogicSays() = examples("logic").forEach { same(it, toWindow(it.toString())) }

    @Test fun whatTheWindowSays() = examples("window").forEach { same(it, fromWindow(it.toString())) }

    @Test fun whatOnlyTestsSay() =
        examples("test").forEach { same(it, if (it.text("m") == "did") toWindow(it.toString()) else fromWindow(it.toString())) }

    /** What an `ok` brings is what its question asked for. */
    @Test fun answers() =
        examples("answers").forEach { example ->
            val ok = example.getValue("ok") as JsonObject
            same(ok, toWindow(ok.toString()))
            val brought = (messageOf(ok.toString()) as Ok).result!!

            fun <T> again(of: KSerializer<T>) = Wire.encodeToString(of, Wire.decodeFromJsonElement(of, brought))
            same(
                brought,
                when (val to = example.text("to")) {
                    "stored" -> again(StoredReadings.serializer())
                    "invite" -> again(InviteSays.serializer())
                    "signInPage" -> again(PageToSignIn.serializer())
                    "report" -> again(ReportText.serializer())
                    else -> error("no type for the answer to $to")
                },
            )
        }

    /** Every message this side knows has its example: one that the window doesn't know fails here. */
    @OptIn(ExperimentalSerializationApi::class)
    @Test fun everyMessageHasItsExample() {
        fun known(of: SerialDescriptor) = of.getElementDescriptor(1).elementDescriptors.map { it.serialName }.toSet()
        val here = known(ToLogic.serializer().descriptor) + known(ToWindow.serializer().descriptor)
        val there = listOf("logic", "window", "test").flatMap(::examples).map { it.text("m") }.toSet()
        assertEquals((there + "cancelSignIn").sorted(), here.sorted()) // agreed after b2a90d10d: its example is on its way
    }

    @Test fun aMissingFieldIsNone() {
        assertEquals(Wrote("a", true), Wire.decodeFromString(ToLogic.serializer(), """{"m":"wrote","phone":"a","ok":true,"new":1}"""))
        assertEquals(MuteAll(3, null), Wire.decodeFromString(ToLogic.serializer(), """{"m":"muteAll","q":3}"""))
        assertEquals(RangSo(3, "a", Heard.NOBODY, null), Wire.decodeFromString(ToLogic.serializer(), """{"m":"rang","q":3,"id":"a","heard":"nobody"}"""))
        assertEquals(Ok(9), messageOf("""{"m":"ok","q":9}"""))
    }
}
