// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.follower

import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowerState
import app.mauri.sukrara.protocol.testing.ContractFiles
import app.mauri.sukrara.share.FakeRelayTransport
import app.mauri.sukrara.share.OwnerFixtures.crypto
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/**
 * The follower sequences in contracts/protocol/sync through the real [FollowerEngine] (not only `StreamFollower`, which
 * `SyncFixturesTest` pins): a seeded follower record, every step's event delivered by a fake relay, `{"restart"}` =
 * a new engine on the same SecureStore (what a process restart keeps). The engine must leave the fixture's expected
 * status, keys, devices, writers, the wearer's profile, readings, sensor, treatments, settings and the app to update —
 * what the person sees.
 */
class FollowerSyncFixtureTest {
    private val files =
        java.io
            .File(Contracts.root, "protocol/sync")
            .listFiles { f -> f.extension == "json" }!!
            .map { it.nameWithoutExtension }
            // the wearer's side (IdentityConflictTest); the follower's leave and the wearer's side of it (LeaveFixtureTest,
            // FollowerEngineTest, LeaveWearerTest); the order of the first hours (FirstHoursTest)
            .filter { it != "owner-conflict" && it != "leave" && it != "first-hours" }
            .sorted()

    @Test fun everyFollowerSequenceLeavesTheExpectedState() {
        assertEquals(
            listOf(
                "conflict-rotation",
                "join-readings",
                "other-version",
                "pump",
                "replace-identity",
                "revoke-reapprove",
                "rotation",
                "sensor-life",
                "settings-mirror",
                "source-status",
                "treatments-writer",
            ),
            files,
        )
        files.forEach { replay(it) }
    }

    private fun replay(name: String) =
        runTest {
            val fx = ContractFiles.json("protocol/sync/$name.json")
            val keys = fx.getValue("keys").jsonObject
            val follower = pair(keys.getValue(fx.str("follower")).jsonObject)
            val events = fx.getValue("events").jsonObject.mapValues { (_, v) -> SignedEvent.parse(v.toString())!! }
            val clock = FakeClock(Instant.ofEpochSecond(fx.getValue("now").jsonPrimitive.long))
            val secure = InMemorySecureStore()
            val store = FollowerStore(secure, crypto)
            val treatments = InMemoryTreatmentsRepository()
            val readings = InMemoryReadingsRepository()
            store.save(
                FollowerRecord(
                    stream = FollowerState(follower = follower, identity = PublicKeyHex(fx.str("identity"))),
                    token = "t",
                    code = "0000",
                    me = null,
                    wearer = null,
                    joinedAt = clock.now().epochSecond,
                ),
            )
            val received = mutableListOf<Reading>()
            val relay = FakeRelayTransport()
            val links = mutableListOf<LinkState?>()
            val notices = mutableListOf<FollowerNotice>()
            // the pump hub: every source attached and every update it got (PROTOCOL-v2 "Pump")
            val pumpSources = mutableListOf<app.mauri.sukrara.core.model.pump.PumpSource>()
            val pumpUpdates = mutableListOf<app.mauri.sukrara.core.model.pump.PumpUpdate>()
            val pumpHub =
                PumpAttach { src ->
                    pumpSources += src
                    src.updates.collect { pumpUpdates += it }
                }

            fun TestScope.start(): Pair<FollowerEngine, Job> {
                val e =
                    FollowerEngine(
                        crypto,
                        store,
                        { _, _ -> relay },
                        readings,
                        treatments,
                        clock,
                        StandardTestDispatcher(testScheduler),
                        setLink = { links += it },
                        onNotice = { n, _ -> notices += n },
                        pumpHub = pumpHub,
                    )
                val job = backgroundScope.launch { e.readings.collect { received += it } }
                runCurrent()
                return e to job
            }

            var (engine, job) = start()
            for (step in fx.getValue("steps").jsonArray.map { it.jsonObject }) {
                if (step["restart"]?.jsonPrimitive?.booleanOrNull == true) {
                    job.cancel()
                    runCurrent()
                    start().let { (e, j) ->
                        engine = e
                        job = j
                    }
                    continue
                }
                relay.deliver("sync", events.getValue(step.str("event")))
                runCurrent()
            }
            job.cancel()
            runCurrent()

            val expected = fx.getValue("expected").jsonObject
            val record = (store.load() as FollowerStore.Load.Loaded).record
            val s = record.stream
            assertEquals("$name status", expected.str("status"), s.status.name.lowercase())
            assertEquals(
                "$name epochs",
                expected.longs("epochs"),
                s.epochs.values
                    .map { it.n.toLong() }
                    .sorted(),
            )
            assertEquals("$name devices", expected.strs("devices"), s.devices)
            assertEquals("$name writers", expected.strs("writers"), s.writers)
            assertEquals("$name wearer", Profile.of(expected["wearer"]), record.wearer)
            val firstPerT = received.groupBy { it.t.epochSecond }.mapValues { it.value.first().mgdl }.toSortedMap()
            val want =
                expected.getValue("readings").jsonArray.associate { r ->
                    r.jsonArray[0].jsonPrimitive.long to
                        r.jsonArray[1]
                            .jsonPrimitive.long
                            .toInt()
                }
            assertEquals("$name readings", want, firstPerT)
            val sensor = expected["sensor"]?.takeIf { it != JsonNull }?.jsonObject
            assertEquals(
                "$name sensor",
                sensor?.let {
                    listOf(
                        it.getValue("ss").jsonPrimitive.long,
                        it.getValue("se").jsonPrimitive.long,
                        it.getValue("sw").jsonPrimitive.long,
                    )
                },
                record.sensor?.let { listOf(it.start, it.end, it.warmupEnd) },
            )
            val stored = treatments.changedSince(Instant.EPOCH).map { it.treatment }.sortedBy { it.id }
            val wantTreatments = expected.getValue("treatments").jsonArray.map { it.jsonObject }
            assertEquals(
                "$name treatments",
                wantTreatments.map { it.str("id") to it.getValue("del").jsonPrimitive.booleanOrNull },
                stored.map {
                    it.id to
                        it.deleted
                },
            )
            assertEquals(
                "$name treatment versions",
                wantTreatments.map { it.getValue("u").jsonPrimitive.long },
                stored.map { it.modifiedAt.toEpochMilli() },
            )
            val settings = expected["settings"]?.takeIf { it != JsonNull }?.jsonObject
            assertEquals("$name settings", settings?.getValue("u")?.jsonPrimitive?.long, record.settings?.u)
            // what the person sees: removed = "<wearer> stopped sharing with you" (the notification and home's reason,
            // whose `ended` disarms the no-data alarm), never a silent stream that ends in No data
            val removed = s.status.name.lowercase() == "revoked"
            assertEquals("$name link removed", removed, links.lastOrNull()?.revoked == true)
            // THE VERSION RULE: the link names the app to update, as the fixture's `update`
            val update =
                when (
                    fx
                        .getValue("expected")
                        .jsonObject["update"]
                        ?.jsonPrimitive
                        ?.contentOrNull
                ) {
                    "this" -> LinkUpdate.ThisApp
                    "wearer" -> LinkUpdate.Wearer
                    else -> null
                }
            assertEquals("$name update", update, links.lastOrNull()?.update)
            assertEquals("$name stopped-sharing notice", removed, notices.lastOrNull() == FollowerNotice.Revoked)
            // #265: the wearer's source status, kept in the record and handed to the link (what the reason and rows say)
            val status = expected["sourceStatus"]?.takeIf { it != JsonNull }?.jsonObject
            assertEquals(
                "$name source status",
                status?.let {
                    listOf(
                        it.str("src"),
                        it.str("st"),
                        it.getValue("every").jsonPrimitive.long,
                        it.getValue("at").jsonPrimitive.long,
                    )
                },
                record.status?.let { listOf(it.status.src, it.status.st, it.status.every, it.at) },
            )
            // docs/54 P1: the newest pump event kept in the record, the hub fed with it and with each chunk's hour
            val pump = expected["pump"]?.takeIf { it != JsonNull }?.jsonObject
            assertEquals(
                "$name pump",
                pump
                    ?.get("src")
                    ?.takeIf { it != JsonNull }
                    ?.jsonPrimitive
                    ?.content,
                record.pump?.src?.id,
            )
            if (pump != null) {
                assertEquals("$name pump at", pump.getValue("at").jsonPrimitive.long, record.stream.pumpAt)
                assertEquals("$name pump source", "sukrara", pumpSources.last().info.id)
                assertEquals("$name pump status", pump.getValue("t").jsonPrimitive.long, pumpUpdates.last { it.status != null }.status!!.t)
                assertEquals(
                    "$name pump hours",
                    expected.getValue("pumpHours").jsonArray.map { it.jsonArray[0].jsonPrimitive.long },
                    pumpUpdates.mapNotNull { it.covers?.from }.distinct().sorted(),
                )
            }
            if (status != null) {
                assertEquals("$name link source", status.str("st"), links.lastOrNull()?.source?.st)
                // the status counts as hearing the phone
                assertEquals("$name heard", true, (record.lastHeardAt ?: 0) >= status.getValue("at").jsonPrimitive.long)
            }
        }

    private fun pair(o: JsonObject) = KeyPair(SecretKey.ofHex(o.str("sec"))!!, PublicKeyHex(o.str("pub")))

    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

    private fun JsonObject.strs(k: String) = (getValue(k) as JsonArray).map { it.jsonPrimitive.content }

    private fun JsonObject.longs(k: String) = (getValue(k) as JsonArray).map { it.jsonPrimitive.long }.sorted()
}
