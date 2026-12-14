// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.graph.PumpPreview

/** Settings › Insulin pump's states for the tests and goldens (synthetic: the made-up 780G's numbers). */
object PumpScenes {
    const val NOW = 1_761_591_600L

    /**
     * A 780G through CareLink that tells its automatic boluses apart (so *Automatic corrections* shows, and *Pump's
     * clock*: CareLink tells the pump's clock).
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
    val OFF = PumpUi(now = NOW)

    /** A pump linked: every row, her usual 0.57 u/h, the pump's maximum 3 u/h, her shape now at 2.4u. */
    val LINKED =
        PumpUi(
            look = PumpLook(modeNames = mapOf(app.mauri.sukrara.core.model.pump.OverrideKind.Less to "Gym")),
            source = SOURCE,
            usual = 0.57,
            max = 3.0,
            card = PumpPreview.card(NOW, 2.4, 0.62, 0.57),
            now = NOW,
        )
}
