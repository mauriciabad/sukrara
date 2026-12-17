// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpScale
import app.mauri.sukrara.core.model.pump.SetConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZoneId

/**
 * Everything the pump's settings decide (contracts/settings/settings.json `pump.*`; the Mac's `PumpLook`): the shape's
 * body, how the rate counts (automatic corrections, the time averaged), its scale, what the reservoir's and the battery's
 * time left say, her names for the modes, the statuses on the line and which of them shade the graph. [GraphConfig.pump]
 * carries it to every card surface's style ([GraphConfig.graphStyle], [GraphConfig.appPanelStyle]) and to the pump logic
 * ([params]).
 */
data class PumpLook(
    val shape: PumpShapeKind = PumpShapeKind.DROP,
    /** *Automatic corrections* counted in the rate and her usual (`pump.rateCorrections`). */
    val corrections: Boolean = true,
    /** *Time averaged*, minutes (`pump.rateWindow`). */
    val windowMin: Int = 30,
    /** *Scale*: what the darkest colour and the longest tip mean (`pump.scaleAuto` and its six values). */
    val scale: PumpScale = PumpScale(),
    /** What the reservoir's and the battery's time left say (`pump.reservoirFormat`, `pump.batteryFormat`). */
    val reservoir: BadgeFormat = BadgeFormat.BOTH,
    val battery: BadgeFormat = BadgeFormat.BOTH,
    /** Her names for the modes (`pump.modeNames`), by the slot's kind. */
    val modeNames: Map<OverrideKind, String> = emptyMap(),
    /** The statuses on the pump status line (`pump.lineKinds`); insulin stopped always is. */
    val line: Set<FloorKind> = LINE,
    /** Those that also shade the graph while they're on the line (`pump.bands`); insulin stopped always does. */
    val bands: Set<FloorKind> = PumpBands.DEFAULTS,
    /** The statuses that show beside the glucose while they last (`pump.statusMetrics`); insulin stopped always does. */
    val statuses: Set<OverrideKind> = STATUSES.toSet(),
    /** *My infusion sets*: the site badge's set and its days. */
    val sets: SetConfig = SetConfig(),
) {
    /** The pump logic's settings: the rate's window, corrections, the scale; the day starts at [dayStartMin]. */
    fun params(
        dayStartMin: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ) = PumpParams(windowMin, corrections, scale, dayStartMin, zone, sets)

    companion object {
        /** The line's statuses in the page's order (schema options `pumpLine`). */
        val LINE_OPTIONS: List<FloorKind> =
            listOf(
                FloorKind.PAUSED,
                FloorKind.LIMITED,
                FloorKind.MANUAL,
                FloorKind.LESS,
                FloorKind.MORE,
                FloorKind.SLEEP,
                FloorKind.HOLDING,
            )

        /** The line as it starts: all but *Basal at 0*, which an automatic pump does all day. */
        val LINE: Set<FloorKind> = LINE_OPTIONS.toSet() - FloorKind.HOLDING + FloorKind.STOPPED

        /** The statuses she can show or hide beside the glucose, in the page's order (schema options `pumpMetric`). */
        val STATUSES: List<OverrideKind> =
            listOf(
                OverrideKind.Paused,
                OverrideKind.Limited,
                OverrideKind.Manual,
                OverrideKind.Less,
                OverrideKind.Bolus,
                OverrideKind.Extended,
                OverrideKind.More,
                OverrideKind.Sleep,
            )

        /** A stored comma list (`paused,bolus`) as its ids, blanks left out. */
        fun list(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

        /** `pump.statusMetrics` as kinds; an unknown id is left out. */
        fun statuses(text: String): Set<OverrideKind> = list(text).mapNotNull { id -> STATUSES.firstOrNull { it.id == id } }.toSet()

        fun statusesText(on: Set<OverrideKind>): String = STATUSES.filter { it in on }.joinToString(",") { it.id }

        /** The modes she can rename (schema options `pumpMode`), by their stored id. */
        val MODES: Map<String, OverrideKind> =
            mapOf("less" to OverrideKind.Less, "more" to OverrideKind.More, "sleep" to OverrideKind.Sleep)

        /** A stored list (`holding,paused`) as the line's kinds, insulin stopped always among them; an unknown id is left out. */
        fun kinds(text: String): Set<FloorKind> =
            list(text).mapNotNull { id -> LINE_OPTIONS.firstOrNull { it.id == id } }.toSet() + FloorKind.STOPPED

        /** The bands as stored (schema options `pumpBand`). */
        val BAND_OPTIONS: List<FloorKind> =
            listOf(
                FloorKind.LESS,
                FloorKind.MORE,
                FloorKind.PAUSED,
                FloorKind.LIMITED,
                FloorKind.MANUAL,
                FloorKind.SLEEP,
                FloorKind.HOLDING,
            )

        /** The line's kinds as stored, in the options' order (insulin stopped isn't stored). */
        fun kindsText(kinds: Set<FloorKind>): String = LINE_OPTIONS.filter { it in kinds }.joinToString(",") { it.id }

        /** The renderer's bands as stored. */
        fun bandsText(bands: Set<FloorKind>): String = BAND_OPTIONS.filter { it in bands }.joinToString(",") { it.id }

        /**
         * Whether [text] can be a mode's name: it has a letter. "120" or "5.5" beside the glucose reads as a glucose, a goal or
         * insulin, also on a follower's phone.
         */
        fun isModeName(text: String): Boolean = text.any(Char::isLetter)

        /** `pump.modeNames` (`{"less":"Gym"}`) as names by kind; what is no name ([isModeName]) and unknown modes are left out. */
        fun modeNames(text: String): Map<OverrideKind, String> {
            val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
            return o.entries
                .mapNotNull { (id, v) ->
                    val kind = MODES[id] ?: return@mapNotNull null
                    val name = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull()?.trim()
                    if (name == null || !isModeName(name)) null else kind to name
                }.toMap()
        }

        /** Names by kind as stored, in the options' order; "" = none. */
        fun modeNamesText(names: Map<OverrideKind, String>): String {
            val kept = MODES.entries.mapNotNull { (id, k) -> names[k]?.trim()?.takeIf(::isModeName)?.let { id to JsonPrimitive(it) } }
            return if (kept.isEmpty()) "" else JsonObject(kept.toMap()).toString()
        }
    }
}
