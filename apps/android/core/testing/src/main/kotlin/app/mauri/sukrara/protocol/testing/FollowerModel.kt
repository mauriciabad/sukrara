// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol.testing

import app.mauri.sukrara.core.platform.TreeMap
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.event.SettingsPayload
import app.mauri.sukrara.protocol.event.StatusPayload
import app.mauri.sukrara.protocol.event.TreatmentPayload
import app.mauri.sukrara.protocol.event.WireReading
import app.mauri.sukrara.protocol.follow.FollowResult
import app.mauri.sukrara.protocol.follow.FollowUpdate
import app.mauri.sukrara.protocol.follow.FollowerState
import app.mauri.sukrara.protocol.follow.Item
import app.mauri.sukrara.protocol.follow.StreamFollower
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What a follower engine stores from [StreamFollower]'s accepted items — the minimal reducer the fixtures' expected
 * state is written against (the follower engine does the same into Room): first reading per `t` wins, the newest live event's
 * sensor, treatments merged by `(u, o)` unless overridden, newest settings, every accepted alert, the wearer's profile
 * from the newest roster that has one (a roster without a profile keeps the last one).
 */
class FollowerModel(private val crypto: NostrCrypto, initial: FollowerState) {
    var follower = StreamFollower(crypto, initial)
        private set
    val readings = TreeMap<Long, WireReading>()
    var sensor: SensorLife? = null
    val treatments = linkedMapOf<String, TreatmentPayload>()
    var settings: SettingsPayload? = null

    /** The newest source status and its `created_at`. */
    var status: Pair<StatusPayload, Long>? = null
    val alerts = mutableListOf<AlertPayload>()
    var wearer: Profile? = null

    /** The newest pump event and its `created_at` (PROTOCOL-v2 "Pump"); each hour's newest chunk rows that carry `p`. */
    var pump: Pair<PumpPayload, Long>? = null
    val pumpHours = TreeMap<Long, PumpRows>()

    fun feed(ev: SignedEvent, now: Long): FollowResult {
        val r = follower.onEvent(ev, now)
        if (r is FollowResult.Accepted) apply(r.item)
        return r
    }

    /**
     * An app restart: the follower keeps its persisted state and the stored data but not the event ids it has seen nor
     * its rekey throttle (the Mac keeps those in memory only), so relay replays are judged again by the rules alone.
     */
    fun restart() {
        follower = StreamFollower(crypto, follower.state.copy(seen = emptyMap(), rekeyAt = emptyMap(), update = null))
    }

    /** The app to update (THE VERSION RULE) as the fixtures write it: `this`, `wearer` or null. */
    fun updateJson(): JsonElement =
        when (follower.state.update) {
            FollowUpdate.ThisApp -> JsonPrimitive("this")
            FollowUpdate.Wearer -> JsonPrimitive("wearer")
            null -> JsonNull
        }

    /** The state as the sync fixtures' `expected` JSON (contracts/protocol/sync/README.md; the Mac compares the same). */
    fun stateJson(): JsonObject {
        val s = follower.state
        return buildJsonObject {
            put("status", s.status.name.lowercase())
            put(
                "epochs",
                buildJsonArray {
                    s.epochs.values
                        .map { it.n }
                        .sorted()
                        .forEach { add(JsonPrimitive(it)) }
                },
            )
            put("devices", buildJsonArray { s.devices.forEach { add(JsonPrimitive(it)) } })
            put("writers", buildJsonArray { s.writers.forEach { add(JsonPrimitive(it)) } })
            put("wearer", wearer?.toJson() ?: JsonNull)
            put(
                "readings",
                buildJsonArray {
                    readings.values.forEach { r ->
                        add(
                            buildJsonArray {
                                add(JsonPrimitive(r.t))
                                add(JsonPrimitive(r.sgv))
                                add(r.rate?.let(::JsonPrimitive) ?: JsonNull)
                            },
                        )
                    }
                },
            )
            put(
                "sensor",
                sensor?.let {
                    buildJsonObject {
                        put("ss", it.start)
                        put("se", it.end)
                        put("sw", it.warmupEnd)
                    }
                } ?: JsonNull,
            )
            put(
                "treatments",
                buildJsonArray {
                    treatments.values.sortedBy { it.id }.forEach {
                        add(
                            buildJsonObject {
                                put("id", it.id)
                                put("k", it.kind)
                                put("a", it.amount)
                                put("u", it.u)
                                put("o", it.origin)
                                put("del", it.deleted)
                            },
                        )
                    }
                },
            )
            put(
                "settings",
                settings?.let {
                    buildJsonObject {
                        put("u", it.u)
                        put("graph", it.graph)
                        put("alerts", it.alerts)
                    }
                } ?: JsonNull,
            )
            put("alerts", alerts.size)
            put("update", updateJson())
            put(
                "sourceStatus",
                status?.let { (it, at) ->
                    buildJsonObject {
                        put("src", it.src)
                        put("st", it.st)
                        put("sensor", it.sensor)
                        put("until", it.until)
                        put("every", it.every)
                        put("at", at)
                    }
                } ?: JsonNull,
            )
            // only in sequences that carry the pump (sharing 4): the others' expectations stay as they were
            pump?.let { (p, at) ->
                put(
                    "pump",
                    buildJsonObject {
                        put("at", at)
                        put("src", p.src?.id)
                        put("model", p.status?.model)
                        put("algo", p.status?.algo)
                        put("t", p.status?.t)
                        put("iob", p.status?.iob?.u)
                        put("uh", p.status?.dlv?.uh)
                        put("usual", p.usual)
                        put("peak", p.peak)
                        put("dose", p.rows.dose.size)
                        put("ivl", p.rows.ivl.size)
                        put("mode", p.rows.mode.size)
                        put("part", p.rows.part.size)
                    },
                )
            }
            if (pump != null || pumpHours.isNotEmpty()) {
                put(
                    "pumpHours",
                    buildJsonArray {
                        pumpHours.forEach { (h, r) ->
                            add(
                                buildJsonArray {
                                    listOf(h, r.iob.size, r.dose.size, r.ivl.size, r.mode.size, r.part.size, r.alarm.size)
                                        .forEach { add(JsonPrimitive(it.toLong())) }
                                },
                            )
                        }
                    },
                )
            }
        }
    }

    private fun apply(item: Item) {
        when (item) {
            is Item.Chunk -> {
                item.chunk.readings.forEach { readings.getOrPut(it.t) { it } }
                item.chunk.pump?.let { pumpHours[item.chunk.hour] = it }
            }

            is Item.Pump -> {
                pump = item.pump to item.at
            }

            is Item.Live -> {
                item.live.reading?.let { readings.getOrPut(it.t) { it } }
                if (item.sensorChanged) sensor = item.live.sensor
            }

            is Item.Treatment -> {
                val held = treatments[item.treatment.id]
                if (held == null || item.override || item.treatment.newerThan(held)) treatments[item.treatment.id] = item.treatment
            }

            is Item.Settings -> {
                settings = item.settings
            }

            is Item.Status -> {
                status = item.status to item.at
            }

            is Item.Alert -> {
                alerts += item.alert
            }

            is Item.Roster -> {
                wearer = item.roster.profile ?: wearer
            }

            else -> {
                Unit
            }
        }
    }
}
