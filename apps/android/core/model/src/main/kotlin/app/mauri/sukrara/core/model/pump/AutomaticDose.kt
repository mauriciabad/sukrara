// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

/**
 * The automatic-dose guard (contracts/pump/README.md "Automatic doses", contracts/alerts/SPEC.md §2 "Automatic doses",
 * cases `contracts/pump/cases/automatic.json`; the Mac's `AutomaticDose`): every source that reads insulin from a pump
 * or a loop asks it before an insulin record becomes a treatment. A dose the pump or the loop gave by itself (auto basal,
 * an auto correction, an SMB, Control-IQ's automatic bolus) is never a treatment, so it never quiets an alert (only a
 * treatment does: `muteAfterInsulin`); a pump source sends it to the pump hub as an [AutoDose] instead. A bolus she gave
 * on the pump is a read-only treatment and quiets highs like rapid insulin she logged.
 *
 * Where a source names every delivery type (CareLink, its CSV, Tidepool, Tandem Source) only the types she gives are boluses: an
 * unknown or missing type counts as automatic, because a bolus missing from the chart costs her less than a high alert
 * silenced by a dose she never gave. Nightscout only flags the loop's doses, so a dose without a flag is hers.
 */
object AutomaticDose {
    /** CareLink's `activationType` of a bolus she gave (the bolus wizard, a manual bolus). */
    val CARELINK_GIVEN = setOf("RECOMMENDED", "MANUAL")

    /** CareLink's CSV *Bolus Source* of a bolus she gave (contracts/history/carelink-csv.json `manualSources`). */
    val CARELINK_CSV_GIVEN =
        setOf(
            "BOLUS_WIZARD",
            "MANUAL",
            "CLOSED_LOOP_FOOD_BOLUS",
            "CLOSED_LOOP_BG_CORRECTION",
            "CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS",
        )

    /** Tidepool's bolus `subType` of a bolus she gave (`automated` is the loop's). */
    val TIDEPOOL_GIVEN = setOf("normal", "square", "dual/square")

    /**
     * Tandem Source's bolus `options` (`LID_BOLUS_REQUESTED_MSG2`, tconnectsync events.json) of a bolus she gave:
     * standard, extended, quick, from the phone (standard, extended, with Control-IQ's suggestion) and late. Control-IQ's
     * automatic bolus (3) and the Eating Soon automatic bolus (6) are the pump's.
     */
    val TANDEM_GIVEN = setOf(0, 1, 2, 4, 5, 7, 8)

    /** Nightscout events that are the loop's insulin whatever else they say. */
    val NIGHTSCOUT_EVENTS = setOf("SMB", "Temp Basal", "Temporary Basal")

    /** tconnectsync's words for Control-IQ's automatic boluses ("Automatic Bolus", "Eating Soon Automatic Bolus"). */
    const val NIGHTSCOUT_AUTO_WORDS = "Automatic Bolus"

    /** A CareLink `INSULIN` marker with [activationType]: automatic unless she gave it. */
    fun careLink(activationType: String?): Boolean = activationType !in CARELINK_GIVEN

    /** A CareLink CSV bolus with [bolusSource]: automatic unless she gave it. */
    fun careLinkCsv(bolusSource: String?): Boolean = bolusSource !in CARELINK_CSV_GIVEN

    /** A Tidepool `bolus` with [subType]: automatic unless she gave it. */
    fun tidepool(subType: String?): Boolean = subType !in TIDEPOOL_GIVEN

    /** A Tandem Source bolus with [options]: automatic unless she gave it (a bolus without its request is automatic). */
    fun tandem(options: Int?): Boolean = options !in TANDEM_GIVEN

    /**
     * A Nightscout treatment: automatic when the loop flagged it (`isSMB`, `type: SMB`, an SMB or temp basal event,
     * Loop's `automatic: true`) or its uploader's words say so (tconnectsync's "Automatic Bolus" notes).
     */
    fun nightscout(
        eventType: String?,
        isSmb: Boolean?,
        type: String?,
        automatic: Boolean?,
        notes: String?,
    ): Boolean =
        isSmb == true ||
            type == "SMB" ||
            eventType in NIGHTSCOUT_EVENTS ||
            automatic == true ||
            notes?.contains(NIGHTSCOUT_AUTO_WORDS, ignoreCase = true) == true

    /**
     * The guard by source family and the record's marks as strings (the cases' and the alert timelines' form):
     * `carelink`, `carelink-csv`, `tidepool`, `tandem`, `nightscout`; `hub` (a pump source's [AutoDose]) and any other source are
     * automatic.
     */
    fun of(
        source: String,
        fields: Map<String, String>,
    ): Boolean =
        when (source) {
            "carelink" -> {
                careLink(fields["activationType"])
            }

            "carelink-csv" -> {
                careLinkCsv(fields["bolusSource"])
            }

            "tidepool" -> {
                tidepool(fields["subType"])
            }

            "tandem" -> {
                tandem(fields["options"]?.toIntOrNull())
            }

            "nightscout" -> {
                nightscout(
                    fields["eventType"],
                    fields["isSMB"]?.toBooleanStrictOrNull(),
                    fields["type"],
                    fields["automatic"]?.toBooleanStrictOrNull(),
                    fields["notes"],
                )
            }

            else -> {
                true
            }
        }
}
