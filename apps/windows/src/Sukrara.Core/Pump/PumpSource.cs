// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A source's rank, highest first: the hub reads one source at a time, the highest-ranked fresh one
/// (contracts/pump/README.md "The hub"; the readings' order, contracts/sources/dedup.json, without the home network).
/// </summary>
public enum PumpRank
{
    /// <summary>The pump itself over Bluetooth.</summary>
    Pump,
    /// <summary>An app on the phone: MiniMed Mobile's notification, AAPS's broadcast, an official app's notification.
    /// </summary>
    [Raw("phone_app")] PhoneApp,
    /// <summary>A service over the internet: CareLink, Nightscout, Medtrum EasyView.</summary>
    Online,
    /// <summary>A history-only service (Tandem Source): never live.</summary>
    [Raw("online_history")] OnlineHistory,
    /// <summary>Another Sukrara (a follower's wearer, sharing version 4).</summary>
    Sukrara,
    Imported,
}

/// <summary>The pump link now: fresh, old (struck, with its age) or lost (contracts/pump/README.md "The
/// hub").</summary>
public enum PumpLink { Fresh, Old, Lost }

/// <summary>What a source can say (docs/54 A2). The hub keeps only that (<c>PumpFeed.Apply</c>).</summary>
/// <param name="LiveRate">Sends the basal rate now (intervals with rates); false = dose-only (auto basal pulses in
/// 5-min slots).</param>
/// <param name="SeparatesAutoBoluses">Tells automatic boluses (corrections, SMBs) from auto basal; false = every
/// automatic dose counts as basal.</param>
/// <param name="SendsIob">Sends the pump's active insulin.</param>
/// <param name="SendsMinus">Sends a negative active insulin (a loop's net IOB); false = a minus is never shown.</param>
/// <param name="SendsMax">Sends the pump's maximum basal rate.</param>
/// <param name="LiveBolus">Says a bolus while it goes in (starting, delivering x of y, extended).</param>
public sealed record PumpCaps(
    bool LiveRate, bool SeparatesAutoBoluses, bool SendsIob, bool SendsMinus, bool SendsMax, bool LiveBolus);

/// <summary>Who a source is and how it speaks: fixed for the source's life.</summary>
/// <param name="Id">The source's id (contracts/sources: <c>minimed</c>, <c>nightscout</c>…; <c>synthetic</c> in debug
/// builds).</param>
/// <param name="Model">The model family id (<c>minimed_780g</c>, <c>omnipod_5</c>…), null = not said.</param>
/// <param name="EveryS">How often its status comes, in seconds (the pump's own cadence, not the glucose's).</param>
/// <param name="DelayS">How late its status reaches this device, in seconds.</param>
/// <param name="BolusWindowMin">The automatic boluses' own window for the rate (Control-IQ's 60 min), null = the rate's
/// window.</param>
/// <param name="System">The loop system it reads (<c>aaps</c>), null = its own: two sources of one system are one pump
/// (contracts/pump/README.md "One pump, two sources").</param>
public sealed record PumpSourceInfo(
    string Id, string? Model, PumpAlgorithm Algorithm, PumpCaps Caps, PumpRank Rank, long EveryS, long DelayS,
    int? BolusWindowMin = null, string? System = null);

/// <summary>A span <c>[From, To]</c> (epoch s) an update mirrors: the records a source lists in full there (automatic
/// doses, delivery intervals, bolus details) that the update doesn't hold are gone. Active insulin, modes, alarms and
/// parts are said as the source sees them and never cleared by a span.</summary>
public sealed record PumpSpan(long From, long To);

/// <summary>One batch from a source, the unit the hub merges (and the stores keep): the latest status (null =
/// unchanged) and series rows, each upserted by its key: active insulin and automatic doses by time (and kind),
/// intervals by start, modes by id, parts by kind and start, alarms by kind and time, bolus details by
/// record.</summary>
/// <param name="MaxBasal">The pump's maximum basal rate (u/h), null = unchanged.</param>
/// <param name="Covers">The span the batch mirrors (CareLink's answer).</param>
public sealed record PumpUpdate(
    PumpStatus? Status = null, ValueList<IobPoint>? Iob = null, ValueList<AutoDose>? Doses = null,
    ValueList<DeliveryInterval>? Intervals = null, ValueList<PumpMode>? Modes = null, ValueList<PumpPart>? Parts = null,
    ValueList<PumpAlarm>? Alarms = null, double? MaxBasal = null, PumpSpan? Covers = null,
    ValueList<PumpBolusDetail>? Boluses = null)
{
    public ValueList<IobPoint> Iob { get; init; } = Iob ?? [];
    public ValueList<AutoDose> Doses { get; init; } = Doses ?? [];
    public ValueList<DeliveryInterval> Intervals { get; init; } = Intervals ?? [];
    public ValueList<PumpMode> Modes { get; init; } = Modes ?? [];
    public ValueList<PumpPart> Parts { get; init; } = Parts ?? [];
    public ValueList<PumpAlarm> Alarms { get; init; } = Alarms ?? [];
    public ValueList<PumpBolusDetail> Boluses { get; init; } = Boluses ?? [];
}

/// <summary>A pump source: MiniMed, Nightscout… and the debug builds' synthetic pump. Its <see cref="Updates"/> run
/// while iterated; the app iterates every attached source and reads the best one (<see cref="PumpHub"/>).</summary>
public interface PumpSource
{
    PumpSourceInfo Info { get; }
    IAsyncEnumerable<PumpUpdate> Updates { get; }
}
