// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The interface's messages (docs/67): each example of contracts/windows/logic.json is read and written back equal, on both sides. */
class MessagesTest {
    private fun back(line: String) {
        val again =
            runCatching { Wire.encodeToString(ToLogic.serializer(), Wire.decodeFromString(ToLogic.serializer(), line)) }
                .getOrElse { Wire.encodeToString(ToWindow.serializer(), Wire.decodeFromString(ToWindow.serializer(), line)) }
        assertEquals(plain(Json.parseToJsonElement(line)), plain(Json.parseToJsonElement(again)))
    }

    /** 1 and 1.0 are the same number. */
    private fun plain(e: JsonElement): Any? =
        when (e) {
            is JsonObject -> e.mapValues { plain(it.value) }
            is JsonArray -> e.map(::plain)
            is JsonPrimitive -> if (e.isString) "\"${e.content}\"" else e.doubleOrNull ?: e.content
        }

    /** The page's own examples, until logic.json is here. */
    @Test fun thePagesExamples() {
        listOf(
            """{"m":"start","v":1,"data":"C:\\Sukrara\\logic","language":"es","zone":"Europe/Madrid","settings":{"alerts":{"on":true}},"online":true}""",
            """{"m":"hello","v":1,"build":"0915c7c9"}""",
            """{"m":"beat","starting":"readings"}""",
            """{"m":"ready"}""",
            """{"m":"beat","ran":1798135200}""",
            """{"m":"quit","q":9}""",
            """{"m":"ok","q":9}""",
            """{"m":"failed","q":9,"why":"refused"}""",
            """{"m":"ring","q":31,"id":"5f","slot":"level","kind":"low","side":"low","sound":true,"alarm":false,"escalated":false,"treated":1,
               "n":2,"at":1798135200,"threshold":70,"reading":{"t":1798135200,"mgdl":62,"flag":null,"rate":-1.2,"band":-1,"from":null},"who":null,
               "relaxed":0,"canRelax":true,"because":null}""",
            """{"m":"rang","q":31,"id":"5f","heard":"sukrara"}""",
            """{"m":"rang","q":31,"id":"5f","heard":"nobody","why":"no_device"}""",
            """{"m":"clear","slot":"level"}""",
            """{"m":"muted","side":"low","until":null}""",
            """{"m":"mute","q":3,"side":"low","minutes":60}""",
            """{"m":"muteAll","q":4,"until":null}""",
            """{"m":"awake","q":5,"online":true}""",
            """{"m":"plan","noData":1798136400}""",
            """{"m":"readings","history":1,"list":[[1798135200,120,0.4,0],[1798135260,121,null,null]]}""",
        ).forEach(::back)
    }

    @Test fun everyExample() {
        val file = Contracts.root.resolve("windows/logic.json")
        assumeTrue("contracts/windows/logic.json isn't here yet", file.exists())
        val messages = (Json.parseToJsonElement(file.readText()) as JsonObject)["messages"] as JsonArray
        messages.forEach { back(it.toString()) }
    }
}
