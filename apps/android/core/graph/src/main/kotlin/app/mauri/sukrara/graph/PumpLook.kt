// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.SetConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZoneId

/**
 * Everything Settings › Pump decides (contracts/settings/settings.json section `pump`; the Mac's `PumpLook`): the
 * shape's body, how the rate counts (automatic corrections, the time counted, *Full at*), what the badges say, her
 * names for the modes, the floor line's icons, the bands and insulin flowing. [GraphConfig.pump] carries it to every
 * card surface's style ([GraphConfig.graphStyle], [GraphConfig.appPanelStyle]) and to the pump logic ([params]).
 */
data class PumpLook(
    val shape: PumpShapeKind = PumpShapeKind.DROP,
    /** *Automatic corrections* counted in the rate and her usual (`pump.rateCorrections`). */
    val corrections: Boolean = true,
    /** *Time counted*, minutes (`pump.rateWindow`). */
    val windowMin: Int = 30,
    /** *Full at*: a fixed rate (u/h) while `pump.rateFull` is fixed; null = twice her usual. */
    val fullFixed: Double? = null,
    val badges: BadgeFormat = BadgeFormat.BOTH,
    /** Her names for the modes (`pump.modeNames`), by the slot's kind. */
    val modeNames: Map<OverrideKind, String> = emptyMap(),
    /** The floor line's states that show their icon (`pump.lineIcons` off = none). */
    val icons: Set<FloorKind> = ICONS,
    val bands: Set<FloorKind> = PumpBands.DEFAULTS,
    val flow: Boolean = false,
    /** The statuses that show beside the glucose while they last (`pump.statusMetrics`); insulin stopped always does. */
    val statuses: Set<OverrideKind> = STATUSES.toSet(),
    /** *My infusion sets*: the site badge's set and its days. */
    val sets: SetConfig = SetConfig(),
) {
    /** The pump logic's settings: the rate's window, corrections, *Full at*; the day starts at [dayStartMin]. */
    fun params(
        dayStartMin: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ) = PumpParams(windowMin, corrections, fullFixed, dayStartMin, zone, sets)

    companion object {
        /** Every state the floor line marks with an icon (flowing has none). */
        val ICONS: Set<FloorKind> = FloorKind.entries.toSet() - FloorKind.FLOWING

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

        /** A stored icon / band list (`holding,paused`) as floor kinds; an unknown id is left out. */
        fun kinds(text: String): Set<FloorKind> =
            text
                .split(',')
                .mapNotNull { id -> FloorKind.entries.firstOrNull { it.id == id.trim() } }
                .toSet()

        /** The floor line's icons in the page's order (schema options `pumpIcon`). */
        val ICON_OPTIONS: List<FloorKind> =
            listOf(
                FloorKind.HOLDING,
                FloorKind.PAUSED,
                FloorKind.STOPPED,
                FloorKind.LIMITED,
                FloorKind.MANUAL,
                FloorKind.LESS,
                FloorKind.MORE,
                FloorKind.SLEEP,
            )

        /** The bands in the page's order (schema options `pumpBand`; paused stands for stopped too). */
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

        /** The icons as stored, in the options' order. */
        fun kindsText(kinds: Set<FloorKind>): String = ICON_OPTIONS.filter { it in kinds }.joinToString(",") { it.id }

        /**
         * The stored bands (`pump.bands`, options `pumpBand`) as the renderer's: *paused* is the pause's and the pump
         * stopping's (one switch: both fade and hatch the ranges).
         */
        fun bands(text: String): Set<FloorKind> =
            kinds(text).let {
                if (FloorKind.PAUSED in
                    it
                ) {
                    it + FloorKind.STOPPED
                } else {
                    it - FloorKind.STOPPED
                }
            }

        /** The renderer's bands as stored (stopped rides on paused). */
        fun bandsText(bands: Set<FloorKind>): String = BAND_OPTIONS.filter { it in bands }.joinToString(",") { it.id }

        /** `pump.modeNames` (`{"less":"Gym"}`) as names by kind; blank names and unknown modes are left out. */
        fun modeNames(text: String): Map<OverrideKind, String> {
            val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
            return o.entries
                .mapNotNull { (id, v) ->
                    val kind = MODES[id] ?: return@mapNotNull null
                    val name = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull()?.trim()
                    if (name.isNullOrEmpty()) null else kind to name
                }.toMap()
        }

        /** Names by kind as stored, in the options' order; "" = none. */
        fun modeNamesText(names: Map<OverrideKind, String>): String {
            val kept = MODES.entries.mapNotNull { (id, k) -> names[k]?.trim()?.takeIf { it.isNotEmpty() }?.let { id to JsonPrimitive(it) } }
            return if (kept.isEmpty()) "" else JsonObject(kept.toMap()).toString()
        }
    }
}
