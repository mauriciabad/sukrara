// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The `alert` event content (wearer → followers, SPEC §4; the envelope and encryption are `:core:protocol`'s).
 * [state] `fire`, `show` (on screen again without sound) or `clear` (a clear repeats the [id] of the firing it ends); [at] unix s; [t]/[sgv]/[r] the reading
 * (null for no data without one); [th] the threshold that matched; [n] the episode's count; [tr] treatments
 * acknowledged in the headline (0, 1, 2).
 */
@Serializable
data class AlertEvent(
    val v: Int = VERSION,
    val type: String = TYPE,
    val id: String,
    val k: AlertKind,
    val state: State,
    val at: Long,
    val t: Long? = null,
    val sgv: Int? = null,
    val r: Double? = null,
    val th: Double? = null,
    val n: Int = 0,
    val tr: Int = 0,
    /** #39: nobody has answered this very low on the wearer's phone for [esc] minutes (`fire` only; null = not escalated). */
    val esc: Int? = null,
    /** [sgv] is a number of unknown age, [t] its post's time (SPEC §1); null = a reading. */
    val held: Boolean? = null,
    /** The low is over 15 min old and the source still shows it (SPEC §1 "A low that lasts"); null = no. */
    val still: Boolean? = null,
) {
    @Serializable
    enum class State {
        @SerialName("fire")
        FIRE,

        @SerialName("clear")
        CLEAR,

        /**
         * The episode's alert is on screen again without sound between its alerts (after a reading back in range for a
         * moment, or a change to a milder kind of its side): followers show it silently (SPEC §1 "Showing an alert").
         */
        @SerialName("show")
        SHOW,

        /** #39: the escalated very low [id] was answered on the wearer's phone. */
        @SerialName("answered")
        ANSWERED,

        /**
         * A number of unknown age the wearer's rules made no alert of ([AlertEvent.held], SPEC §1): for followers with their
         * own rules, which judge it; nothing to a mirroring one.
         */
        @SerialName("held")
        HELD,
    }

    /** The firing a follower shows for a `fire` event ([escalated]: the follower takes the wearer's escalations). */
    fun toFiring(escalated: Boolean = false): Firing {
        val reading = if (t != null && sgv != null) AlertReading(t, sgv, r) else null
        return Firing(k, id, n, reading, th ?: 0.0, at, tr, escalated && esc != null, unsure = held == true, still = still == true)
    }

    companion object {
        const val TYPE = "alert"

        /** Followers ignore events older than this (SPEC §4). */
        const val MAX_AGE_S = 10 * 60L

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
                explicitNulls = false
            }

        fun fire(f: Firing) =
            AlertEvent(
                id = f.id,
                k = f.kind,
                state = State.FIRE,
                at = f.at,
                t = f.reading?.t,
                sgv = f.reading?.mgdl,
                r = f.reading?.rate,
                th = f.threshold,
                n = f.n,
                tr = f.treated,
                held = true.takeIf { f.unsure },
                still = true.takeIf { f.still },
            )

        /** The number of unknown age [r] alone ([State.HELD]). */
        fun held(id: String, r: AlertReading, at: Long) =
            AlertEvent(id = id, k = AlertKind.LOW, state = State.HELD, at = at, t = r.t, sgv = r.mgdl, held = true)

        /** The silent show of [f] (same fields as [fire]). */
        fun show(f: Firing) = fire(f).copy(state = State.SHOW)

        fun clear(kind: AlertKind, id: String, at: Long, last: AlertReading?) =
            AlertEvent(
                id = id,
                k = kind,
                state = State.CLEAR,
                at = at,
                t = last?.t,
                sgv = last?.mgdl,
                r = last?.rate,
            )

        fun answered(kind: AlertKind, id: String, at: Long) = AlertEvent(id = id, k = kind, state = State.ANSWERED, at = at)

        /** The sharing format's version (contracts/apps/formats.json; `:core:protocol` Wire.V, AlertEventVersionTest). */
        const val VERSION = 5

        fun encode(e: AlertEvent): String = json.encodeToString(serializer(), e)

        /** A decrypted payload as an alert event, or null (not one, another version, unknown kind). */
        fun decode(text: String): AlertEvent? =
            runCatching { json.decodeFromString(serializer(), text) }
                .getOrNull()
                ?.takeIf { it.v == VERSION && it.type == TYPE }
    }
}
