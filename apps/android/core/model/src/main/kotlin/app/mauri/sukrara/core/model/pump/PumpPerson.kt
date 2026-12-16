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

    /** A separate account that follows someone: shown once the person says it is the one shown ([WhosePump]). */
    Account("account"),

    /** Import history: your own. */
    Import("import"),
}

/**
 * The answer to *Is this Lucía's pump?* ([PumpPerson]): [same] = it is the pump of the person shown then ([shown]), else
 * someone else's. It holds for that person alone: another one shown ([PumpGlucose.shown]) makes it void.
 */
data class WhosePump(
    val shown: String,
    val same: Boolean,
)

/**
 * Whose glucose shows now, as the pump rule reads it: the [person] (null = the app doesn't ask), where it comes from,
 * the pump id of the Nightscout [site] read now (null = none), the id of the person [shown] (random, new with every
 * change of person; null = this device can't tell one person from the next, so nothing said of a pump holds) and the
 * [answers] given, by pump source id.
 */
data class PumpGlucose(
    val person: Person?,
    val source: SourceKind,
    val site: String? = null,
    val shown: String? = null,
    val answers: Map<String, WhosePump> = emptyMap(),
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
            PumpOf.Import -> glucose.person == Person.Yours
            PumpOf.Device -> if (pump in glucose.answers) said(pump, glucose) == true else glucose.person == Person.Yours
            PumpOf.Account -> keyed(pump) && said(pump, glucose) == true
            null -> false
        }
    }

    /** What was said of [pump] about the person shown now: theirs (true), someone else's (false); null = nothing. */
    fun said(
        pump: String,
        glucose: PumpGlucose,
    ): Boolean? = glucose.answers[pump]?.takeIf { it.shown.isNotEmpty() && it.shown == glucose.shown }?.same

    /**
     * Whether Sukrara asks whose pump source [pump] is (sources.json `pumpKeying` `asks`): an account's until someone
     * answers for the person shown; a pump app's of this phone only when it was said to be another person's than its
     * owner's and somebody else shows now (else it is the phone's person's). It stays hidden meanwhile.
     */
    fun asks(
        pump: String,
        glucose: PumpGlucose?,
    ): Boolean {
        if (glucose?.shown == null || said(pump, glucose) != null) return false
        return when (of(pump)) {
            PumpOf.Account -> keyed(pump)
            PumpOf.Device -> pump in glucose.answers
            else -> false
        }
    }

    /**
     * [answers] once the person says pump source [pump] is the one's shown ([same]) or someone else's. A pump app of this
     * phone that is the phone's person's keeps no answer: that is what it is until somebody says otherwise.
     */
    fun answered(
        answers: Map<String, WhosePump>,
        pump: String,
        person: Person?,
        shown: String,
        same: Boolean,
    ): Map<String, WhosePump> =
        if (of(pump) == PumpOf.Device && same == (person == Person.Yours)) answers - pump else answers + (pump to WhosePump(shown, same))

    /** A source id that names what it reads (`medtrum:1a2b3c4d`): the bare id could be anyone's. */
    private fun keyed(pump: String) = pump.substringAfter(':', "").isNotEmpty()

    /**
     * Source [base]'s id for what it reads ([what]: a site's root, an account and whom it follows): one per person, so
     * another's rows never mix into this one's. `base:` + FNV-1a 32 of [what], hex.
     */
    fun id(
        base: String,
        what: String,
    ): String {
        var h = 0x811c9dc5L
        for (b in what.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xff)
            h = (h * 0x01000193L) and 0xffffffffL
        }
        return "$base:" + h.toString(16).padStart(8, '0')
    }

    /**
     * Whether a follower takes the wearer's pump of source [src] (sources.json `relayed`): an account's only by the id that
     * says the wearer answered for it (an older version shares the bare one, unasked).
     */
    fun relayed(src: String): Boolean = of(src) != PumpOf.Account || keyed(src)
}
