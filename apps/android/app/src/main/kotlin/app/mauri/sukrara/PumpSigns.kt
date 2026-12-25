// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpSystem

/**
 * What on this phone says that its person uses a pump, while nobody chose one (schema `source.pump` empty: an update from
 * 0.25.0, whose answers aren't carried over). Only a reason to ask (home's *Choose your pump*), never an answer.
 */
data class PumpSigns(
    /** 0.25.0's *I use an insulin pump* was on. */
    val switched: Boolean = false,
    /** 0.25.0 read Omnipod 5's notifications. */
    val omnipod5: Boolean = false,
    /** MiniMed is the glucose's source. */
    val miniMed: Boolean = false,
    /** Signed in to EasyView. */
    val medtrum: Boolean = false,
    /** A pump's data arrives, shown or not. */
    val heard: Boolean = false,
    /** *My infusion sets* has one, or a set change was logged lately. */
    val sets: Boolean = false,
) {
    val any: Boolean get() = switched || omnipod5 || miniMed || medtrum || heard || sets

    /** There is a sign, no pump was [chosen] (*No pump* neither), and it is your own glucose that shows ([spec]). */
    fun counts(
        chosen: String,
        spec: SourceSpec?,
    ): Boolean = chosen.isEmpty() && spec?.owner == true && any

    /** The pump they name, for the list to offer first; null = none is named, or more than one. */
    val pump: PumpSystem?
        get() =
            listOfNotNull(
                PumpSystem.Omnipod5.takeIf { omnipod5 },
                PumpSystem.MiniMed.takeIf { miniMed },
                PumpSystem.Medtrum.takeIf { medtrum },
            ).singleOrNull()
}
