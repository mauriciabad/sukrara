// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind

/** What says whose pump a pump source reads (contracts/sources/sources.json `pumps` `of`). */
enum class PumpOf(
    val id: String,
) {
    /** It comes with the glucose source (the same account, site or stream): the same person's. */
    Source("source"),

    /** An app on this phone: the person's whose phone it is. */
    Device("device"),

    /** A separate account that follows someone: whether that is the person shown isn't known. */
    Account("account"),

    /** Import history: your own. */
    Import("import"),
}

/**
 * Whose glucose shows now, as the pump rule reads it: the [person] (null = the app doesn't ask), where it comes from,
 * and the pump id of the Nightscout [site] read now (null = none).
 */
data class PumpGlucose(
    val person: Person?,
    val source: SourceKind,
    val site: String? = null,
)

/**
 * THE rule of whose pump shows (contracts/sources/sources.json `pumps`, `pumpKeying`; the Mac's the same): people act on
 * active insulin, so a pump shows only when it is known to be the person's whose glucose shows. Not known = not shown.
 * The pump hub asks it for every source, so no surface can show, alert on or share another person's.
 */
object PumpPerson {
    private val sources =
        mapOf(
            "minimed" to SourceKind.MiniMed,
            NIGHTSCOUT to SourceKind.Nightscout,
            FOLLOWED to SourceKind.Sukrara,
        )
    private val others =
        mapOf(
            AapsSystem.ID to PumpOf.Device,
            "omnipod5" to PumpOf.Device,
            "medtrum" to PumpOf.Account,
            "tidepool" to PumpOf.Import,
            "tandem-source" to PumpOf.Import,
            "carelink" to PumpOf.Import,
        )

    private const val NIGHTSCOUT = "nightscout"

    /** The followed wearer's pump (`sukrara`). */
    const val FOLLOWED = "sukrara"

    private fun base(pump: String) = pump.substringBefore(':')

    /** What says whose pump source [pump] reads; null = an id the rule doesn't know (never shown). */
    fun of(pump: String): PumpOf? = if (base(pump) in sources) PumpOf.Source else others[base(pump)]

    /** The glucose source pump source [pump] comes with; null = none. */
    fun source(pump: String): SourceKind? = sources[base(pump)]

    /** Whether pump source [pump] is known to be the person's whose glucose shows ([glucose]; null = nobody's). */
    fun shows(
        pump: String,
        glucose: PumpGlucose?,
    ): Boolean {
        if (glucose == null) return false
        return when (of(pump)) {
            PumpOf.Source -> source(pump) == glucose.source && (base(pump) != NIGHTSCOUT || pump == glucose.site)
            PumpOf.Device, PumpOf.Import -> glucose.person == Person.Yours
            PumpOf.Account, null -> false
        }
    }

    /** Whether a follower takes the wearer's pump of source [src] (sources.json `relayed`). */
    fun relayed(src: String): Boolean = of(src) != PumpOf.Account
}
