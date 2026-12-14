// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The automatic-dose guard (contracts/pump/README.md "Automatic doses", contracts/alerts/SPEC.md §2 "Automatic doses",
/// cases `contracts/pump/cases/automatic.json`; Android's `AutomaticDose`): every source that reads insulin from a pump
/// or a loop asks it before an insulin record becomes a treatment. A dose the pump or the loop gave by itself (auto
/// basal, an auto correction, an SMB, Control-IQ's automatic bolus) is never a treatment, so it never quiets an alert
/// (only a treatment does: `muteAfterInsulin`); a pump source sends it to the pump hub as an `AutoDose` instead. A bolus
/// she gave on the pump is a read-only treatment and quiets highs like rapid insulin she logged.
///
/// Where a source names every delivery type (CareLink, its CSV, Tidepool, Tandem Source) only the types she gives are boluses: an
/// unknown or missing type counts as automatic, because a bolus missing from the chart costs her less than a high alert
/// silenced by a dose she never gave. Nightscout only flags the loop's doses, so a dose without a flag is hers.
public enum AutomaticDose {
    /// CareLink's `activationType` of a bolus she gave (the bolus wizard, a manual bolus).
    public static let careLinkGiven: Set<String> = ["RECOMMENDED", "MANUAL"]
    /// CareLink's CSV *Bolus Source* of a bolus she gave (contracts/history/carelink-csv.json `manualSources`).
    public static let careLinkCsvGiven: Set<String> = [
        "BOLUS_WIZARD", "MANUAL", "CLOSED_LOOP_FOOD_BOLUS", "CLOSED_LOOP_BG_CORRECTION",
        "CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS",
    ]
    /// Tidepool's bolus `subType` of a bolus she gave (`automated` is the loop's).
    public static let tidepoolGiven: Set<String> = ["normal", "square", "dual/square"]
    /// Tandem Source's bolus `options` (`LID_BOLUS_REQUESTED_MSG2`, tconnectsync events.json) of a bolus she gave:
    /// standard, extended, quick, from the phone (standard, extended, with Control-IQ's suggestion) and late. Control-IQ's
    /// automatic bolus (3) and the Eating Soon automatic bolus (6) are the pump's.
    public static let tandemGiven: Set<Int> = [0, 1, 2, 4, 5, 7, 8]
    /// Nightscout events that are the loop's insulin whatever else they say.
    public static let nightscoutEvents: Set<String> = ["SMB", "Temp Basal", "Temporary Basal"]
    /// tconnectsync's words for Control-IQ's automatic boluses ("Automatic Bolus", "Eating Soon Automatic Bolus").
    public static let nightscoutAutoWords = "Automatic Bolus"

    /// A CareLink `INSULIN` marker with `activationType`: automatic unless she gave it.
    public static func careLink(activationType: String?) -> Bool { !careLinkGiven.contains(activationType ?? "") }

    /// A CareLink CSV bolus with `bolusSource`: automatic unless she gave it.
    public static func careLinkCsv(bolusSource: String?) -> Bool { !careLinkCsvGiven.contains(bolusSource ?? "") }

    /// A Tidepool `bolus` with `subType`: automatic unless she gave it.
    public static func tidepool(subType: String?) -> Bool { !tidepoolGiven.contains(subType ?? "") }

    /// A Tandem Source bolus with `options`: automatic unless she gave it (a bolus without its request is automatic).
    public static func tandem(options: Int?) -> Bool { !tandemGiven.contains(options ?? -1) }

    /// A Nightscout treatment: automatic when the loop flagged it (`isSMB`, `type: SMB`, an SMB or temp basal event,
    /// Loop's `automatic: true`) or its uploader's words say so (tconnectsync's "Automatic Bolus" notes).
    public static func nightscout(
        eventType: String?, isSMB: Bool?, type: String?, automatic: Bool?, notes: String?
    ) -> Bool {
        isSMB == true || type == "SMB" || nightscoutEvents.contains(eventType ?? "") || automatic == true
            || notes?.range(of: nightscoutAutoWords, options: .caseInsensitive) != nil
    }

    /// The guard by source family and the record's marks as strings (the cases' and the alert timelines' form):
    /// `carelink`, `carelink-csv`, `tidepool`, `tandem`, `nightscout`; `hub` (a pump source's `AutoDose`) and any other source are
    /// automatic.
    public static func of(source: String, fields: [String: String]) -> Bool {
        func bool(_ k: String) -> Bool? { fields[k] == "true" ? true : fields[k] == "false" ? false : nil }
        switch source {
        case "carelink": return careLink(activationType: fields["activationType"])
        case "carelink-csv": return careLinkCsv(bolusSource: fields["bolusSource"])
        case "tidepool": return tidepool(subType: fields["subType"])
        case "tandem": return tandem(options: fields["options"].flatMap { Int($0) })
        case "nightscout":
            return nightscout(
                eventType: fields["eventType"], isSMB: bool("isSMB"), type: fields["type"],
                automatic: bool("automatic"),
                notes: fields["notes"])
        default: return true
        }
    }
}
