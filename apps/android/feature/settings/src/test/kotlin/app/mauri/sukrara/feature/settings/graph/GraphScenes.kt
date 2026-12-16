// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.runtime.Composable
import app.mauri.sukrara.core.model.pump.PumpScale
import app.mauri.sukrara.graph.BadgeFormat
import app.mauri.sukrara.graph.FloorKind
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.MarkShow
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.graph.PumpShapeKind

/** The graph's pages in the states people meet (#315), synthetic: with a MiniMed 780G and without a pump. */
internal object GraphScenes {
    val PUMP = MetricsScenes.PUMP.copy(shape = ShapeData.EXAMPLE)
    val PEN = PumpHere()

    /** A scale of her own: 3 × her typical peak over 14 days + 2u, and a fixed longest tip. */
    val OWN_SCALE =
        PumpScale(auto = false, colourTimes = 3.0, colourDays = 14, colourExtra = 2.0, tipTimes = 0.0, tipDays = 7, tipExtra = 2.5)

    private val a = GraphActions()

    /** Every page by name, for [p] (the drawings' names without the person). */
    fun pages(p: PumpHere): Map<String, @Composable () -> Unit> {
        // a pump user's settings: the pump defaults took the mute lines off
        val c = GraphConfig(gridHours = 2, marks = GraphSettings.pumpMarks(MarkShow.DEFAULT, pump = p.any))

        fun look(change: (PumpLook) -> PumpLook) = c.copy(pump = change(c.pump))
        val part: (GraphPart, GraphConfig) -> (@Composable () -> Unit) = { k, config -> { PartContent(k, config, a, {}, pump = p) } }
        return mapOf(
            "graph" to { GraphContent(c, a, {}, pump = p) },
            "graph-hours" to { TimeShownContent(c, a, {}, pump = p) },
            "graph-treatments" to { GraphMarksContent(c, a, {}, pump = p) },
            "graph-iob" to part(GraphPart.IOB, c),
            "line" to part(GraphPart.LINE, c),
            "line-zero" to part(GraphPart.LINE, look { it.copy(line = it.line + FloorKind.HOLDING) }),
            "line-off" to
                part(
                    GraphPart.LINE,
                    c.copy(
                        parts =
                            mapOf(
                                GraphPart.LINE to
                                    app.mauri.sukrara.graph
                                        .PartShow(app = false),
                            ),
                    ),
                ),
            "left-sensor" to part(GraphPart.SENSOR, c),
            "left-set" to part(GraphPart.SET, c),
            "left-reservoir" to part(GraphPart.RESERVOIR, c),
            "left-battery" to part(GraphPart.BATTERY, look { it.copy(battery = BadgeFormat.TIME_FIRST) }),
            "active" to { InsulinShapeContent(c, a, {}, pump = p) },
            "active-cookie" to { InsulinShapeContent(look { it.copy(shape = PumpShapeKind.COOKIE) }, a, {}, pump = p) },
            "scale" to { ScaleContent(c, a, {}, pump = p) },
            "scale-off" to { ScaleContent(look { it.copy(scale = OWN_SCALE) }, a, {}, pump = p) },
            "scale-cookie" to { ScaleContent(look { it.copy(shape = PumpShapeKind.COOKIE) }, a, {}, pump = p) },
        )
    }
}
