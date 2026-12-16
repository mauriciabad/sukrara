// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.runtime.Composable
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.MarkShow

/** The metrics' pages in the states people meet (#315), synthetic: with a MiniMed 780G and without a pump. */
internal object MetricsScenes {
    /** A pump's source as its reader says it. */
    fun source(
        id: String,
        model: String?,
        liveBolus: Boolean = false,
        sendsIob: Boolean = true,
    ) = PumpSourceInfo(
        id,
        model,
        PumpAlgorithm.Pump,
        PumpCaps(
            liveRate = false,
            separatesAutoBoluses = true,
            sendsIob = sendsIob,
            sendsMinus = false,
            sendsMax = false,
            liveBolus = liveBolus,
        ),
        PumpRank.Online,
        everyS = 300,
        delayS = 60,
    )

    val PUMP = PumpHere(user = true, source = source("minimed", "minimed_780g"))
    val PEN = PumpHere()

    private val a = GraphActions()

    /** Every page by name, for [p] (the drawings' names without the person). */
    fun pages(p: PumpHere): Map<String, @Composable () -> Unit> {
        // a pump user's settings: the pump defaults took the mute lines off
        val c = GraphConfig(marks = GraphSettings.pumpMarks(MarkShow.DEFAULT, pump = p.any))
        return mapOf(
            "metrics" to { MetricsContent(c, a, {}, pump = p) },
            "metric-main" to { MetricContent(MetricSlot.Main, c, a, {}, pump = p) },
            "metric-second" to { MetricContent(MetricSlot.Second, c, a, {}, pump = p) },
            "metric-third" to { MetricContent(MetricSlot.Third, c, a, {}, pump = p) },
            "metrics-shown" to { MetricsShownContent(c, a, {}, pump = p) },
            "metrics-shown-small" to { MetricsShownContent(c.copy(metricsSmaller = true), a, {}, pump = p) },
            "metrics-shown-none" to { MetricsShownContent(c.copy(appMetrics = 0), a, {}, pump = p) },
            "order" to { MetricsOrderContent(c, a, {}, pump = p) },
            "order-left-before" to { MetricsOrderContent(c.copy(mainLeft = true, temporaryBefore = true), a, {}, pump = p) },
            "status" to { PumpStatusContent(c, a, {}, pump = p) },
            "last" to { LastTreatmentContent(c, a, {}, pump = p) },
            "last-off" to { LastTreatmentContent(c.copy(lastOn = false), a, {}, pump = p) },
            "rings" to { TirRingsContent(c, a, {}, pump = p) },
        )
    }
}
