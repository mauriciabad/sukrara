// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * `contracts/graph/status.json` through the alert rules (Mac: `StatusFixtureTests`): each case's readings, treatments and mutes as
 * they came, and what the pill says at the end. On the wearer's phone, on a follower's with its own rules, and on one that
 * mirrors the wearer's alerts: the same pill on the three. How each pill looks: `:core:graph` GraphFixtureTest.
 */
class StatusFixtureTest {
    private val now = 1_800_000_000L

    private fun JsonObject.at(k: String) = now + getValue(k).jsonPrimitive.long

    private fun end(v: JsonElement?): Long = v!!.jsonPrimitive.longOrNull?.let { now + it } ?: Rules.NEVER

    /** The machine of [role] after everything [c] says, in time order. */
    private fun machine(role: AlertRole, c: JsonObject): AlertMachine {
        val inputs = mutableListOf<Pair<Long, AlertInput>>()
        val readings = c["before"]?.jsonArray.orEmpty().map { it.jsonObject } + c.getValue("reading").jsonObject
        readings.mapTo(inputs) { r -> r.at("t").let { it to AlertInput.Reading(AlertReading(it, r.getValue("sgv").jsonPrimitive.int)) } }
        // the log as it grew: each entry comes at its own time
        val log = c.getValue("treatments").jsonArray.map { it.jsonObject }

        fun logged(k: String, by: Long) = log.filter { it.getValue("k").jsonPrimitive.content == k }.map { it.at("t") }.filter { it <= by }
        log.map { it.at("t") }.mapTo(inputs) { it to AlertInput.Treatments(Doses(logged("carbs", it), logged("rapid", it))) }
        c["paused"]?.jsonObject?.forEach { (side, left) ->
            // a mute of whole minutes that ends then
            val minutes = ((left.jsonPrimitive.int + 59) / 60).coerceAtLeast(1)
            val kind = Side.entries.single { it.wire == side }.mainKind
            inputs += end(left) - minutes * 60 to AlertInput.Mute(kind, minutes)
        }
        c["allMuted"]?.let { inputs += now to AlertInput.MuteAll(end(it)) }
        val settings = AlertSettingsCodec.decode(c["settings"]?.toString() ?: "{}")!!
        return AlertMachine(role, settings, zone = { ZoneOffset.UTC }).apply {
            start(null, null, null, now - 7200, now - 7200)
            inputs.sortedBy { it.first }.forEach { (t, input) -> handle(input, t, t) }
            handle(AlertInput.Tick, now, now)
        }
    }

    /** [s] as the file writes it, a treatment by its id. */
    private fun name(s: AlertStatus, c: JsonObject): String =
        when (s) {
            AlertStatus.None -> {
                "none"
            }

            is AlertStatus.Needed -> {
                "needed:${s.kind.wire}"
            }

            is AlertStatus.Taken -> {
                val k = if (s.treatment == TreatmentKind.CARBS) "carbs" else "rapid"
                val log = c.getValue("treatments").jsonArray.map { it.jsonObject }
                val entry = log.single { it.getValue("k").jsonPrimitive.content == k && it.at("t") == s.at }
                "taken:${s.kind.wire}:${entry.getValue("id").jsonPrimitive.content}"
            }

            is AlertStatus.Paused -> {
                "paused:${s.kind.wire}"
            }

            is AlertStatus.Muted -> {
                "muted"
            }
        }

    private fun until(s: AlertStatus): Long? =
        when (s) {
            is AlertStatus.Taken -> s.until
            is AlertStatus.Paused -> s.until
            is AlertStatus.Muted -> s.until
            else -> null
        }

    @Test fun thePillIsTheSameOnEveryPhone() {
        val file = Json.parseToJsonElement(Contracts.file("graph/status.json").readText())
        val cases = file.jsonObject.getValue("cases").jsonArray
        assertTrue("no cases with readings before", cases.any { "before" in it.jsonObject })
        for (e in cases) {
            val c = e.jsonObject
            val want = c.getValue("expect").jsonObject
            for (role in listOf(AlertRole.WEARER, AlertRole.FOLLOWER_OWN, AlertRole.FOLLOWER_MIRROR)) {
                val where = "${c.getValue("name").jsonPrimitive.content} ($role)"
                val got = machine(role, c).status(now)
                assertEquals(where, want.getValue("status").jsonPrimitive.content, name(got, c))
                assertEquals("$where: until", want["until"]?.let(::end), until(got))
            }
        }
    }
}
