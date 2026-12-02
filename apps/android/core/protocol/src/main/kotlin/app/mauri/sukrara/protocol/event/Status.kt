// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol.event

import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.Payload.longOrNull
import app.mauri.sukrara.protocol.event.Payload.requireV
import app.mauri.sukrara.protocol.event.Payload.string
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The wearer's source status (PROTOCOL-v2 "Source status", contracts/sources/status.json): where its glucose comes from
 * ([src], a sources.json id), how that is going ([st]), the sensor family when the phone reads it itself ([sensor]),
 * LibreView's maintenance end ([until], unix s) and the most seconds to the phone's next sign of life ([every]).
 * Unknown values are kept as sent: a follower shows them as unknown (`:core:model` WearerSource).
 */
data class StatusPayload(
    val src: String,
    val st: String,
    val sensor: String? = null,
    val until: Long? = null,
    val every: Long = EVERY_DEFAULT,
) {
    companion object {
        const val EVERY_DEFAULT = 300L
        private const val EVERY_MIN = 60L
        private const val EVERY_MAX = 3600L

        /** [every] as a follower takes it: missing = 300, clamped to 60..3600 (status.json). */
        fun everyOf(every: Long?): Long = (every ?: EVERY_DEFAULT).coerceIn(EVERY_MIN, EVERY_MAX)
    }
}

/** The status event's content codec (kind 30078, `d` = H("cgm2:status:"+sid)). */
object StatusCodec {
    private const val MAX_TEXT = 40

    fun encode(s: StatusPayload): String =
        buildJsonObject {
            put("v", Wire.V)
            put("type", "status")
            put("src", s.src)
            put("st", s.st)
            s.sensor?.let { put("sensor", it) }
            s.until?.let { put("until", it) }
            put("every", s.every)
        }.toString()

    fun decode(json: String): StatusPayload {
        val o = Payload.parse(json)
        o.requireV(Wire.V)
        if (o.string("type") != "status") throw InvalidPayload("type must be status")
        val src = o.string("src") ?: throw InvalidPayload("missing src")
        val st = o.string("st") ?: throw InvalidPayload("missing st")
        if (src.length > MAX_TEXT || st.length > MAX_TEXT) throw InvalidPayload("src or st too long")
        val sensor = o.string("sensor")?.takeIf { it.length <= MAX_TEXT }
        return StatusPayload(src, st, sensor, o.longOrNull("until"), StatusPayload.everyOf(o.longOrNull("every")))
    }
}
