// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>The automatic-dose guard (contracts/pump/README.md "Automatic doses", contracts/alerts/SPEC.md §2
/// "Automatic doses", cases <c>contracts/pump/cases/automatic.json</c>): every source that reads insulin from a pump or
/// a loop asks it before an insulin record becomes a treatment. A dose the pump or the loop gave by itself (auto basal,
/// an auto correction, an SMB, Control-IQ's automatic bolus) is never a treatment, so it never quiets an alert (only a
/// treatment does: <c>muteAfterInsulin</c>); a pump source sends it to the pump hub as an <see cref="AutoDose"/>
/// instead. A bolus she gave on the pump is a read-only treatment and quiets highs like rapid insulin she logged.
/// <para>Where a source names every delivery type (CareLink, its CSV, Tidepool, Tandem Source) only the types she gives
/// are boluses: an unknown or missing type counts as automatic, because a bolus missing from the chart costs her less
/// than a high alert silenced by a dose she never gave. Nightscout only flags the loop's doses, so a dose without a
/// flag is hers.</para> </summary>
public static class AutomaticDose
{
    /// <summary>CareLink's <c>activationType</c> of a bolus she gave (the bolus wizard, a manual bolus).</summary>
    public static readonly ValueSet<string> CareLinkGiven = ["RECOMMENDED", "MANUAL"];
    /// <summary>CareLink's CSV <i>Bolus Source</i> of a bolus she gave (contracts/history/carelink-csv.json
    /// <c>manualSources</c>).</summary>
    public static readonly ValueSet<string> CareLinkCsvGiven =
    [
        "BOLUS_WIZARD", "MANUAL", "CLOSED_LOOP_FOOD_BOLUS", "CLOSED_LOOP_BG_CORRECTION",
        "CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS",
    ];
    /// <summary>Tidepool's bolus <c>subType</c> of a bolus she gave (<c>automated</c> is the loop's).</summary>
    public static readonly ValueSet<string> TidepoolGiven = ["normal", "square", "dual/square"];
    /// <summary>Tandem Source's bolus <c>options</c> (<c>LID_BOLUS_REQUESTED_MSG2</c>, tconnectsync events.json) of a
    /// bolus she gave: standard, extended, quick, from the phone (standard, extended, with Control-IQ's suggestion) and
    /// late. Control-IQ's automatic bolus (3) and the Eating Soon automatic bolus (6) are the pump's.</summary>
    public static readonly ValueSet<int> TandemGiven = [0, 1, 2, 4, 5, 7, 8];
    /// <summary>Nightscout events that are the loop's insulin whatever else they say.</summary>
    public static readonly ValueSet<string> NightscoutEvents = ["SMB", "Temp Basal", "Temporary Basal"];
    /// <summary>tconnectsync's words for Control-IQ's automatic boluses ("Automatic Bolus", "Eating Soon Automatic
    /// Bolus"). </summary>
    public const string NightscoutAutoWords = "Automatic Bolus";

    /// <summary>A CareLink <c>INSULIN</c> marker with <paramref name="activationType"/>: automatic unless she gave it.
    /// </summary>
    public static bool CareLink(string? activationType) => !CareLinkGiven.Contains(activationType ?? "");

    /// <summary>A CareLink CSV bolus with <paramref name="bolusSource"/>: automatic unless she gave it.</summary>
    public static bool CareLinkCsv(string? bolusSource) => !CareLinkCsvGiven.Contains(bolusSource ?? "");

    /// <summary>A Tidepool <c>bolus</c> with <paramref name="subType"/>: automatic unless she gave it.</summary>
    public static bool Tidepool(string? subType) => !TidepoolGiven.Contains(subType ?? "");

    /// <summary>A Tandem Source bolus with <paramref name="options"/>: automatic unless she gave it (a bolus without
    /// its request is automatic).</summary>
    public static bool Tandem(int? options) => !TandemGiven.Contains(options ?? -1);

    /// <summary>A Nightscout treatment: automatic when the loop flagged it (<c>isSMB</c>, <c>type: SMB</c>, an SMB or
    /// temp basal event, Loop's <c>automatic: true</c>) or its uploader's words say so (tconnectsync's "Automatic
    /// Bolus" notes). </summary>
    public static bool Nightscout(string? eventType, bool? isSMB, string? type, bool? automatic, string? notes) =>
        isSMB == true || type == "SMB" || NightscoutEvents.Contains(eventType ?? "") || automatic == true
        || notes?.Contains(NightscoutAutoWords, StringComparison.OrdinalIgnoreCase) == true;

    /// <summary>The guard by source family and the record's marks as strings (the cases' and the alert timelines'
    /// form): <c>carelink</c>, <c>carelink-csv</c>, <c>tidepool</c>, <c>tandem</c>, <c>nightscout</c>; <c>hub</c> (a
    /// pump source's <see cref="AutoDose"/>) and any other source are automatic.</summary>
    public static bool Of(string source, IReadOnlyDictionary<string, string> fields)
    {
        bool? Bool(string k) => fields.GetValueOrDefault(k) switch { "true" => true, "false" => false, _ => null };
        return source switch
        {
            "carelink" => CareLink(fields.GetValueOrDefault("activationType")),
            "carelink-csv" => CareLinkCsv(fields.GetValueOrDefault("bolusSource")),
            "tidepool" => Tidepool(fields.GetValueOrDefault("subType")),
            "tandem" => Tandem(
                int.TryParse(
                    fields.GetValueOrDefault("options"), NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture,
                    out var o) ? o : null),
            "nightscout" => Nightscout(
                fields.GetValueOrDefault("eventType"), Bool("isSMB"), fields.GetValueOrDefault("type"), Bool("automatic"),
                fields.GetValueOrDefault("notes")),
            _ => true,
        };
    }
}
