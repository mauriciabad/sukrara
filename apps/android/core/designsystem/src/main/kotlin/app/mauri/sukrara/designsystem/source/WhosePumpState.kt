// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.pump.PumpSystem

/**
 * The pump in use that can't say whose it is (`PumpPerson`): source [id] of [system], which follows [follows] (an account's
 * name for them; null = it gives none, or it is this phone's own app), beside the glucose of [shown] ([shownName], null =
 * not known). [said]: theirs (true), someone else's (false), null = nothing for the person shown; [asks]: Sukrara asks now.
 */
data class WhosePumpState(
    val id: String,
    val system: PumpSystem,
    val shown: Person,
    val shownName: String? = null,
    val follows: String? = null,
    val said: Boolean? = null,
    val asks: Boolean = false,
) {
    /** An app on this phone: its person's until somebody says otherwise. */
    val device: Boolean get() = system != PumpSystem.Medtrum

    /** On the card: said to be theirs, or this phone's own beside your own glucose with nothing said. */
    val shows: Boolean get() = said ?: (device && shown == Person.Yours && !asks)
}
