// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** [SourceKind], [SourceSpec] and [ReadingRank] against contracts/sources (sources.json, dedup.json). */
class SourcesContractTest {
    private val sources = Json.parseToJsonElement(Contracts.file("sources/sources.json").readText()).jsonObject
    private val dedup = Json.parseToJsonElement(Contracts.file("sources/dedup.json").readText()).jsonObject

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.strings(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun `every Android source declares what the contract says, and only those`() {
        val android =
            sources
                .getValue("sources")
                .jsonArray
                .map { it.jsonObject }
                .filter { "android" in it.strings("platforms") }
        assertEquals(android.map { it.str("id") }, SourceKind.entries.map { it.id })
        for (s in android) {
            val kind = SourceKind.of(s.str("id"))!!
            assertEquals(kind.id, s.strings("persons").toSet(), kind.persons.map { it.id }.toSet())
            assertEquals(kind.id, s.getValue("firstHand").jsonPrimitive.boolean, kind.firstHand)
            for (person in kind.persons) {
                val name = "${kind.id} (${person.id})"
                val d = declared(s, person)
                assertEquals(name, d.offline, kind.offline(person))
                assertEquals(name, d.group, kind.group(person).name.lowercase())
                assertEquals(name, d.delay, kind.delaySeconds(person))
                assertEquals(name, d.backfill, kind.backfill(person))
                assertEquals(name, d.readings, kind.readings(person).map { it.id }.toSet())
            }
            assertEquals(kind.id, s.strings("readings").toSet(), kind.readings.map { it.id }.toSet())
            assertEquals(
                kind.id,
                (s["channels"] as? JsonArray)?.map { it.jsonObject.str("id") }.orEmpty(),
                kind.channels.map { it.id },
            )
            assertEquals(kind.id, s.str("life"), kind.life.id)
            // the wear setting: its schema id, stored in the source file under the key the source names
            val wear = (s.getValue("wear") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            val stored = wear?.let { id -> SettingsSpec.SETTINGS.first { it.id == id }.android }
            assertEquals(kind.id, stored, kind.wear?.let { "state:$it" })
        }
        assertEquals(sources.strings("persons"), Person.entries.map { it.id })
    }

    /** What sources.json declares for [person] on Android: the source's own fields, or (with `channels`) theirs. */
    private data class Declared(
        val offline: Boolean,
        val group: String,
        val delay: Int,
        val backfill: Boolean,
        val readings: Set<String>,
    )

    private fun declared(
        s: JsonObject,
        person: Person,
    ): Declared {
        val channels =
            (s["channels"] as? JsonArray)?.map { it.jsonObject }?.filter {
                "android" in it.strings("platforms") && person.id in it.strings("persons")
            } ?: return Declared(
                s.getValue("offline").jsonPrimitive.boolean,
                s.str("group"),
                s.getValue("delay_s").jsonPrimitive.int,
                s.getValue("backfill").jsonPrimitive.boolean,
                s.strings("readings").toSet(),
            )
        val offline = channels.any { it.getValue("offline").jsonPrimitive.boolean }
        return Declared(
            offline,
            if (offline) "offline" else "online",
            channels.minOf { it.getValue("delay_s").jsonPrimitive.int },
            channels.any { it.getValue("backfill").jsonPrimitive.boolean },
            channels.flatMap { it.strings("readings") }.toSet(),
        )
    }

    @Test
    fun `a source not offered yet is in no picker`() {
        for (person in Person.entries) {
            assertEquals(SourceKind.entries.filter { it.offered(person) }, SourceKind.forPerson(person))
        }
        // MiniMed: your glucose through its notification and CareLink; someone else's through CareLink (docs/51)
        assertEquals(true, SourceKind.MiniMed.offered(Person.Yours))
        assertEquals(true, SourceKind.MiniMed.offered(Person.Theirs))
        // the Dexcom app's notification: this phone's own person's; Dexcom Share: yours and theirs (docs/56)
        assertEquals(true, SourceKind.DexcomApp.offered(Person.Yours))
        assertEquals(false, SourceKind.DexcomApp.offered(Person.Theirs))
        assertEquals(true, SourceKind.DexcomShare.offered(Person.Yours))
        assertEquals(true, SourceKind.DexcomShare.offered(Person.Theirs))
    }

    @Test
    fun `each person and source gets the behaviour the contract keys`() {
        var checked = 0
        for (c in sources.getValue("keying").jsonArray.map { it.jsonObject }) {
            val kind = SourceKind.of(c.str("source")) ?: continue // the Mac's own
            val spec = SourceSpec.of(Person.of(c.str("person")), kind)!!
            val name = "${c.str("person")} × ${c.str("source")} (${c.str("settingsFrom")})"
            assertEquals(name, c.getValue("owner").jsonPrimitive.boolean, spec.owner)
            assertEquals(name, c.getValue("stream").jsonPrimitive.boolean, spec.stream)
            val role = spec.alertRole(mirrorsWearer = c.str("settingsFrom") == "wearer")
            assertEquals(name, c.str("alertRole"), ROLES.getValue(role))
            checked++
        }
        assertEquals("every Android pair is keyed", 16, checked)
        for (c in sources.getValue("invalid").jsonArray.map { it.jsonObject }) {
            assertNull(SourceSpec.of(Person.of(c.str("person")), SourceKind.of(c.str("source"))))
        }
    }

    @Test
    fun `every reading id ranks as the contract says`() {
        val ranks = dedup.strings("rank")
        assertEquals(ranks, ReadingRank.Rank.entries.map { it.name.replaceFirstChar(Char::lowercase) })
        for ((id, rank) in dedup.getValue("readingRank").jsonObject) {
            assertEquals(id, rank.jsonPrimitive.content, ReadingRank.of(SourceId(id)).name.replaceFirstChar(Char::lowercase))
        }
        assertEquals(
            dedup
                .getValue("window_s")
                .jsonPrimitive.int
                .toLong(),
            ReadingRank.WINDOW.seconds,
        )
        assertEquals(
            dedup
                .getValue("slot_s")
                .jsonPrimitive.int
                .toLong(),
            ReadingRank.SLOT.seconds,
        )
        assertEquals(dedup.getValue("slot_mgdl").jsonPrimitive.int, ReadingRank.SAME_MGDL)
        assertEquals(dedup.strings("slotSources").map(::SourceId).toSet(), ReadingRank.FIVE_MINUTES)
        assertEquals(
            dedup
                .getValue("gap_s")
                .jsonPrimitive.int
                .toLong(),
            ReadingRank.GAP.seconds,
        )
    }

    @Test
    fun `the rank rule keeps one reading per measurement`() {
        for (c in dedup.getValue("cases").jsonArray.map { it.jsonObject }) {
            val stored = c.readings("stored")
            val plan = ReadingRank.plan(stored, c.readings("incoming"))
            val kept =
                (stored - plan.remove.toSet()).filterNot { s -> plan.upsert.any { it.t == s.t && it.source == s.source } } + plan.upsert
            assertEquals(c.str("name"), c.readings("kept").key(), kept.key())
        }
    }

    private fun JsonObject.readings(key: String) =
        (getValue(key) as JsonArray).map {
            val r = it.jsonArray
            Reading(
                Instant.ofEpochSecond(r[0].jsonPrimitive.int.toLong()),
                r[2].jsonPrimitive.int,
                null,
                SourceId(r[1].jsonPrimitive.content),
            )
        }

    private fun List<Reading>.key() =
        sortedWith(
            compareBy({ it.t }, { it.source.id }),
        ).map { Triple(it.t.epochSecond, it.source.id, it.mgdl) }

    private companion object {
        val ROLES =
            mapOf(
                SourceAlertRole.Wearer to "WEARER",
                SourceAlertRole.FollowerMirror to "FOLLOWER_MIRROR",
                SourceAlertRole.FollowerOwn to "FOLLOWER_OWN",
            )
    }
}
