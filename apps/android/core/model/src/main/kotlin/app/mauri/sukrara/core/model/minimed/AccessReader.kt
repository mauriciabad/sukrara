// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpSystem

/**
 * Whose notifications Sukrara reads now through its one notification access. *Glucose in the car* needs the same access and reads
 * none (docs/58), so whoever offers to turn the access off asks for both ([idle]).
 */
enum class AccessReader {
    /** MiniMed Mobile's: your glucose, and your pump. */
    MiniMed,

    /** The Omnipod 5 app's: your pump, without a glucose. */
    Omnipod5,
    ;

    companion object {
        /** [careLinkOnly]: your MiniMed is read from CareLink alone. Null = no app's notification is read. */
        fun of(
            spec: SourceSpec?,
            careLinkOnly: Boolean,
            pump: PumpSystem?,
        ): AccessReader? =
            when {
                spec?.kind == SourceKind.MiniMed && spec.person == Person.Yours && !careLinkOnly -> MiniMed
                pump == PumpSystem.Omnipod5 -> Omnipod5
                else -> null
            }

        /** The [access] is on and nothing uses it, [car] = *Glucose in the car* is on: only then may a page say to turn it off. */
        fun idle(
            access: Boolean,
            reader: AccessReader?,
            car: Boolean,
        ): Boolean = access && reader == null && !car
    }
}
