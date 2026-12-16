// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.graph.PumpLook

/** Settings › Insulin pump's states for the tests and goldens (synthetic: the made-up 780G's numbers). */
object PumpScenes {
    /**
     * A 780G through CareLink that tells its automatic boluses apart (and *Pump's clock*: CareLink tells it).
     */
    val SOURCE =
        PumpSourceInfo(
            "minimed",
            "minimed_780g",
            PumpAlgorithm.Pump,
            PumpCaps(
                liveRate = false,
                separatesAutoBoluses = true,
                sendsIob = true,
                sendsMinus = false,
                sendsMax = true,
                liveBolus = false,
            ),
            PumpRank.Pump,
            300,
            60,
        )

    /** No pump linked, she hasn't said she uses one: only the switch. */
    val OFF = PumpUi()

    /** A pump linked: every row. */
    val LINKED =
        PumpUi(
            look = PumpLook(modeNames = mapOf(app.mauri.sukrara.core.model.pump.OverrideKind.Less to "Gym")),
            source = SOURCE,
        )
}
