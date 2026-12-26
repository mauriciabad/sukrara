// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What of the alerts survives a relaunch: the engine's open episodes and this PC's mutes
/// (<see cref="AlertEngine.Snapshot"/>), the mirrored wearer's alerts and their mutes (<see cref="AlertMirror"/>). Not
/// the settings: those are the <c>alerts</c> setting.</summary>
sealed record AlertState
{
    public const int FormatVersion = 1;
    [JsonPropertyName("v"), JsonRequired] public int V { get; init; } = FormatVersion;
    [JsonPropertyName("engine")] public required AlertEngine.Snapshot Engine { get; init; }
    [JsonPropertyName("mirror")] public required AlertMirror.State Mirror { get; init; }
    /// <summary>The wearer's newest firing per group (Unmute / Repeat as usual shows it again after a
    /// relaunch).</summary>
    [JsonPropertyName("mirrored"), JsonRequired]
    public ValueMap<AlertGroup, AlertFiring> Mirrored { get; init; } = ValueMap<AlertGroup, AlertFiring>.Empty;
    /// <summary>#128: readings stamped at or before this don't feed the rules (a follow or source that ended: what was
    /// still on its way can't arm no data again); null = no fence. Saved, so a relaunch can't drop it.</summary>
    [JsonPropertyName("fence")] public DateTimeOffset? Fence { get; init; }
    /// <summary>#195: the groups whose alert the person dismissed or clicked away: they stay away until a ring, also
    /// after a relaunch (null = none).</summary>
    [JsonPropertyName("dismissed")] public ValueList<AlertGroup>? Dismissed { get; init => field = value?.AsSet(); }
    /// <summary>SPEC §8: the follower's pump alerts up (what rang, what was dismissed), null = none.</summary>
    [JsonPropertyName("pump")] public PumpAlerts.State? Pump { get; init; }
    /// <summary>SPEC §10: <i>Sensor ended</i>, up (rang or held by Mute all, dismissed) or the last one, null = none
    /// yet.</summary>
    [JsonPropertyName("sensorEnded")] public SensorEndedNotice.State? SensorEnded { get; init; }
    /// <summary>SPEC §9: the unexplained-high checklist (asked in this high, up, dismissed, its recent readings), null =
    /// none.</summary>
    [JsonPropertyName("highCheck")] public HighCheck.State? HighCheck { get; init; }
    /// <summary>Whose readings no data counts for (the source, and the person, site or account; null = none, or not kept
    /// yet): what is kept here is theirs alone (#353).</summary>
    [JsonPropertyName("source")] public string? Source { get; init; }
    /// <summary>That source was set up anew then and hasn't answered since (<c>AlertController.Anew</c>); null = it
    /// has.</summary>
    [JsonPropertyName("anew")] public DateTimeOffset? Anew { get; init; }
    /// <summary>The newest reading judged, with the source's own time (<c>AlertController</c>'s
    /// <c>heard</c>).</summary>
    [JsonPropertyName("heard")] public GlucoseSample? Heard { get; init; }
}

/// <summary>Loads and saves <see cref="AlertState"/> (tests use an in-memory one).</summary>
interface AlertStateStoring
{
    /// <summary>Null when there is none, it is unreadable or of another version (the caller starts fresh: alerts
    /// on).</summary>
    AlertState? Load();
    void Save(AlertState state);
}

/// <summary><c>Data\alert-state.json</c>, written atomically.</summary>
sealed class AlertStateFile(SukraraPaths paths) : AlertStateStoring
{
    static readonly Log log = new("alerts");

    public string Url { get; } = Path.Combine(paths.Data, "alert-state.json");

    /// <summary>An unreadable file is copied aside (<c>alert-state.json.corrupt-&lt;unix s></c>) before the next save
    /// replaces it, so what went wrong can still be looked at; one of another version is simply replaced.</summary>
    public AlertState? Load(DateTimeOffset now)
    {
        byte[]? data;
        try { data = StoreFiles.Read(Url); }
        catch (Exception e) when (StoreFiles.IsRefusal(e))
        {
            log.Error("alert state can't be opened: starting with alerts on and nothing muted", e);
            return null;
        }
        if (data == null) return null;
        if (!StoreFiles.MakesSense(data) || AlertJson.Decode<AlertState>(data) is not { } state)
        {
            var kept = StoreFiles.Quarantine(Url, now).Quarantined;
            log.Error($"alert state unreadable, {(kept == null ? "not kept" : "kept aside")}: starting with alerts on "
                + "and nothing muted");
            return null;
        }
        if (state.V == AlertState.FormatVersion && state.Engine.V == AlertEngine.Snapshot.FormatVersion) return state;
        log.Error("alert state of another version: starting with alerts on and nothing muted");
        return null;
    }

    public AlertState? Load() => Load(DateTimeOffset.Now);

    /// <summary>A disk that refuses it never stops an alert: the alerts go on from memory, and only a relaunch would
    /// miss it.</summary>
    public void Save(AlertState state)
    {
        try { StoreFiles.Write(AlertJson.Encode(state), Url); }
        catch (Exception e) when (StoreFiles.IsRefusal(e)) { log.Error("alert state not saved", e); }
    }
}
