// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/**
 * The MiniMed source's fixtures (contracts/sources/minimed, contracts/sources/carelink; docs/51) hold together, before
 * any reader runs them (docs/51 M2–M4 add MiniMedReadTest, MiniMedSlotsTest, MiniMedHealthTest, CareLinkContractTest):
 * the vocabulary is the words through THE normalisation, the states and `st` values are the ones the other contracts
 * know, the readings fit the rank and range rules. tools/check `fixtures` checks each file is its generator's output.
 */
class MiniMedFixturesTest {
    private fun json(path: String) = Json.parseToJsonElement(Contracts.file(path).readText()).jsonObject

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.list(key: String) = getValue(key).jsonArray.map { it.jsonObject }

    private val nullable = { e: kotlinx.serialization.json.JsonElement? -> e?.takeIf { it != JsonNull } }

    /** notification.json's `norm`: … and ... as one '.', whitespace runs as one space, trimmed, lower case. */
    private fun norm(s: String) =
        s
            .replace("…", ".")
            .replace("...", ".")
            .replace(Regex("[ \\t\\n\\r\\u000B\\u000C]+"), " ")
            .trim()
            .lowercase()

    @Test
    fun `the reader's vocabulary is every language's words, normalised`() {
        val doc = json("sources/minimed/notification.json")
        val words = doc.getValue("words").jsonObject
        val vocab = doc.getValue("vocabulary").jsonObject
        val high = mutableMapOf<String, Int>()
        val low = mutableMapOf<String, Int>()
        val mg = mutableSetOf<String>()
        val mmol = mutableSetOf<String>()
        for ((_, w) in words) {
            val o = w.jsonObject
            mg += norm(o.str("mgdl"))
            mmol += norm(o.str("mmol"))
            for ((key, limit) in listOf("high" to 400, "low40" to 40, "low50" to 50)) {
                for (unit in listOf("mgdl", "mmol")) {
                    val (plain, nu, line) =
                        o
                            .getValue(key)
                            .jsonObject
                            .getValue(unit)
                            .jsonArray
                            .map { it.jsonPrimitive.content }
                    val into = if (key == "high") high else low
                    for (p in listOf(plain, nu, line.replace("%s", o.str(unit)))) into[norm(p)] = limit
                }
            }
        }
        assertEquals(
            mg,
            vocab
                .getValue("mgdl")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        assertEquals(
            mmol,
            vocab
                .getValue("mmol")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        assertEquals(high, vocab.getValue("high").jsonObject.mapValues { it.value.jsonPrimitive.int })
        assertEquals(low, vocab.getValue("low").jsonObject.mapValues { it.value.jsonPrimitive.int })
        assertEquals(12, vocab.getValue("arrows").jsonObject.size)
    }

    @Test
    fun `every notification case says one of the reader's states, with every key`() {
        val states = setOf("VALUE", "HIGH", "LOW", "NO_VALUE", "UPDATING", "RECONNECTING", "MESSAGE", "NOT_RECOGNISED", "IGNORED")
        val keys = setOf("state", "mgdl", "unit", "arrows", "iob", "smartGuard", "message", "messageKind", "via")
        val cases = json("sources/minimed/notification.json").list("cases")
        assertEquals("names are unique", cases.size, cases.map { it.str("name") }.toSet().size)
        for (c in cases) {
            val e = c.getValue("expect").jsonObject
            val name = c.str("name")
            assertEquals(name, keys, e.keys)
            assertTrue(name, e.str("state") in states)
            val mgdl = nullable(e["mgdl"])?.jsonPrimitive?.int
            if (e.str("state") == "VALUE") assertTrue(name, mgdl != null && mgdl in GlucoseRange.FLOOR..GlucoseRange.CEILING)
            val snap = c.getValue("snapshot").jsonObject
            assertEquals(name, setOf("ongoing", "channel", "postTime", "title", "text", "views"), snap.keys)
        }
        // the spike's matrix in shape: every language × unit × the 7 arrows
        assertEquals(42, cases.count { Regex(""".+: .+ (mg/dL|mmol/L), -?\d arrows""").matches(it.str("name")) })
    }

    @Test
    fun `slots give readings in time order with the pump's rates`() {
        val doc = json("sources/minimed/slots.json")
        val rates =
            doc
                .getValue("rates")
                .jsonObject.values
                .map { it.jsonPrimitive.double }
                .toSet()
        for (c in doc.list("cases")) {
            val readings = c.getValue("readings").jsonArray.map { it.jsonArray }
            val t = readings.map { it[0].jsonPrimitive.long }
            assertEquals(c.str("name"), t.sorted().distinct(), t)
            for (r in readings) {
                val mgdl = r[1].jsonPrimitive.int
                val rate = (r[2] as? JsonPrimitive)?.doubleOrNull
                if (mgdl == GlucoseRange.LO || mgdl == GlucoseRange.HI) assertEquals(c.str("name"), null, rate)
                if (rate != null) assertTrue(c.str("name"), rate in rates)
            }
        }
    }

    @Test
    fun `MiniMed's health says the st values followers know`() {
        val st = json("sources/status.json").getValue("states").jsonObject.keys
        val health = json("sources/minimed/health.json")
        for ((state, value) in health.getValue("st").jsonObject) assertTrue(state, value.jsonPrimitive.content in st)
        val online =
            json("sources/health.json")
                .getValue("states")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet()
        for (c in health.list("combine")) {
            assertTrue(c.str("name"), c.str("path") in setOf("notification", "careLink", "none"))
            nullable(c["careLink"])?.let { assertTrue(c.str("name"), it.jsonPrimitive.content in online) }
            assertTrue(c.str("name"), c.str("st") in st)
        }
    }

    @Test
    fun `CareLink's fixtures hold together`() {
        val discovery = json("sources/carelink/discovery.json")
        val hosts = discovery.getValue("hosts").jsonArray.map { it.jsonPrimitive.content }
        for (c in discovery.list("cases")) {
            val e = c.getValue("expect").jsonObject
            if (e.str("outcome") != "ok") continue
            for (k in listOf("careLink", "cumulus", "sso")) {
                val host = java.net.URI(e.str(k)).host
                assertTrue(c.str("name"), e.str(k).startsWith("https://") && hosts.any { host == it || host.endsWith(".$it") })
            }
        }
        // PKCE S256: the challenge is base64url(SHA-256(verifier)), no padding
        val auth = json("sources/carelink/auth.json").list("authorize").single()
        val digest = MessageDigest.getInstance("SHA-256").digest(auth.str("verifier").toByteArray(Charsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        assertEquals(
            challenge,
            auth
                .getValue("expect")
                .jsonObject
                .getValue("params")
                .jsonObject
                .str("code_challenge"),
        )
        // display: readings in order and in the rank rule's range, treatment ids unique
        for (c in json("sources/carelink/display.json").list("cases")) {
            val e = c.getValue("expect").jsonObject
            if (e.str("outcome") != "ok") continue
            val t = e.getValue("readings").jsonArray.map { it.jsonArray[0].jsonPrimitive.long }
            assertEquals(c.str("name"), t.sorted().distinct(), t)
            assertTrue(
                c.str("name"),
                e.getValue("readings").jsonArray.all {
                    it.jsonArray[1].jsonPrimitive.int in
                        GlucoseRange.LO..GlucoseRange.HI
                },
            )
            val ids = e.getValue("treatments").jsonArray.map { it.jsonObject.str("id") }
            assertEquals(c.str("name"), ids.toSet().size, ids.size)
        }
        val poll = json("sources/carelink/poll.json")
        assertTrue(poll.getValue("margin_s").jsonPrimitive.int <= poll.getValue("margin_max_s").jsonPrimitive.int)
        assertTrue((poll.getValue("cases") as JsonArray).isNotEmpty())
        // the readings the source stores rank as dedup.json says
        assertEquals(ReadingRank.Rank.PhoneApp, ReadingRank.of(SourceId.MiniMed))
        assertEquals(ReadingRank.Rank.Online, ReadingRank.of(SourceId.CareLink))
    }
}
