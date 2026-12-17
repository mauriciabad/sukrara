// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.SourceKind

/** How a pump's glucose arrives (contracts/sources/sources.json `pumpSystems` `glucose`). */
enum class PumpWith(
    val id: String,
) {
    /** With the pump: one source brings both. */
    With("with"),

    /** On its own way: another source, chosen apart. */
    Separate("separate"),
}

/**
 * A pump as a person chooses it (schema `source.pump`; contracts/sources/sources.json `pumpSystems`, in the lists' order;
 * the Mac's the same): what it does to the glucose, the [source] that brings both (null = the glucose comes
 * separately), the pump sources it feeds ([pumps]: [PumpPerson]'s ids, before the `:`).
 */
enum class PumpSystem(
    val id: String,
    val glucose: PumpWith,
    val source: SourceKind?,
    val pumps: List<String>,
) {
    MiniMed("miniMed", PumpWith.With, SourceKind.MiniMed, listOf("minimed", "carelink")),
    Nightscout("nightscout", PumpWith.With, SourceKind.Nightscout, listOf("nightscout")),

    /** The followed Sukrara's: it comes with the link, so no list offers it. */
    Sukrara("sukrara", PumpWith.With, SourceKind.Sukrara, listOf("sukrara")),
    Omnipod5("omnipod5", PumpWith.Separate, null, listOf("omnipod5")),
    Aaps("aaps", PumpWith.Separate, null, listOf("aaps")),
    Medtrum("medtrum", PumpWith.Separate, null, listOf("medtrum")),

    /** A Tandem t:slim X2: only its past days arrive (Import history). */
    Tandem("tandem", PumpWith.Separate, null, listOf("tandem-source")),

    /** A Tandem Mobi: the same, another pump (its own drawing, its own sets). */
    TandemMobi("tandemMobi", PumpWith.Separate, null, listOf("tandem-source")),

    /** *Pump not listed*: nothing arrives, its infusion set counts. */
    Other("other", PumpWith.Separate, null, listOf("tidepool")),
    ;

    companion object {
        /** The stored answer *No pump* ("" = not answered). */
        const val NONE = "none"

        fun of(id: String?): PumpSystem? = entries.firstOrNull { it.id == id }

        /** The system pump source [pump] belongs to. */
        fun ofPump(pump: String): PumpSystem? = entries.firstOrNull { pump.substringBefore(':') in it.pumps }

        /**
         * The pump in use: the one that comes with the glucose ([glucose]: MiniMed's, a followed Sukrara's), the one chosen
         * ([chosen], the stored answer), or with none chosen the one that shows ([read], the hub's source): while a pump's data
         * shows, no page says there is none. One that brings its own glucose stays in use beside another source's, and isn't on
         * the card then ([apart]). null = none, or not answered.
         */
        fun inUse(
            chosen: String,
            glucose: SourceKind?,
            read: String?,
        ): PumpSystem? {
            val speaking = read?.let(::ofPump)
            val stored = of(chosen)?.takeIf { it != Sukrara }
            return when (glucose) {
                SourceKind.MiniMed -> MiniMed
                SourceKind.Sukrara -> Sukrara.takeIf { speaking == it } ?: stored ?: speaking
                else -> stored ?: speaking
            }
        }
    }

    /**
     * Sukrara can't read it: nothing of it arrives live, its infusion set counts.
     */
    val unread: Boolean get() = this == Tandem || this == TandemMobi || this == Other

    /**
     * It brings its own glucose and [glucose] comes from elsewhere: Sukrara reads it only as the glucose's source, so it isn't
     * on the card.
     */
    fun apart(glucose: SourceKind?): Boolean = source != null && source != glucose
}
