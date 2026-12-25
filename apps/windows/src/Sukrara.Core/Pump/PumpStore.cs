// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using System.Text;

namespace Sukrara.Core;

/// <summary>THE pump stores (contracts/pump/README.md "The stores", cases/store.json; Android's PumpStore the same): per
/// source its status and info, and the rows of every <see cref="PumpUpdate"/> it sent, kept as readings are (no age
/// limit). <c>PumpFileStore</c> implements it in files of its own. The app's model stores each update and replays
/// the stores when it starts and when a source attaches.</summary>
public interface PumpStoring
{
    /// <summary><paramref name="u"/> from <paramref name="info"/>'s source, as the hub keeps it
    /// (<see cref="PumpFeed.Accept"/>): its rows upserted by their keys.</summary>
    Task Store(PumpSourceInfo info, PumpUpdate u);
    /// <summary><paramref name="info"/>'s source feeds the hub: it replays at the next start.</summary>
    Task Attach(PumpSourceInfo info);
    /// <summary>Source <paramref name="id"/> left the hub (turned off, removed): its rows stay as history, it no longer
    /// replays at start.</summary>
    Task Detach(string id);
    /// <summary>The sources attached when the app last ran, as they said who they are: the hub replays them at
    /// start.</summary>
    Task<ValueList<PumpSourceInfo>> Attached();
    /// <summary>What the hub keeps of source <paramref name="id"/> at <paramref name="now"/>
    /// (<see cref="PumpFeed.Window"/>) as one update; null = nothing stored.</summary>
    Task<PumpUpdate?> Replay(string id, long now);
    /// <summary>Every row of source <paramref name="id"/>, no age limit (history, export); null = nothing
    /// stored.</summary>
    Task<PumpUpdate?> Rows(string id);
    /// <summary>A change of whose glucose: every pump row and bolus detail goes, no source stays attached.</summary>
    Task RemoveAll();
    /// <summary>Source <paramref name="id"/>'s rows taken out of the stores (a change of person keeps them with that
    /// person's history, <c>KeptHistory</c>): who it was and every row, null = nothing stored.</summary>
    Task<(PumpSourceInfo Info, PumpUpdate Rows)?> Take(string id);
    /// <summary>Rows taken out earlier (<see cref="Take"/>) back in, under <paramref name="info"/>'s source, not
    /// attached.</summary>
    Task Put(PumpSourceInfo info, PumpUpdate rows);
    /// <summary>A file was unreadable and moved aside (shown to the person).</summary>
    Task<StoreIssue?> Issue { get; }
}

/// <summary>What a pump says about one bolus beyond a treatment's units (docs/53 §4.3 "Boluses stay treatments"): a hub
/// row keyed by its <paramref name="Record"/> (<see cref="PumpRecord.Id"/>), so a bolus she gave keeps its marks beside
/// its
/// <paramref name="Treatment"/> (delivered of programmed, the extended part, how it ended) and a bolus the pump can't
/// say she gave (CareLink's <c>UNDETERMINED</c>) is drawn as <paramref name="Unconfirmed"/> without ever being a
/// treatment (null
/// <paramref name="Treatment"/>: never stored as one, never given to an alert).</summary>
/// <param name="Treatment">The read-only treatment it is (a bolus she gave), null = none (the pump's unconfirmed
/// bolus). </param>
/// <param name="Unconfirmed">Neither delivered nor known not to be: never shown as delivered.</param>
public sealed record PumpBolusDetail(
    string Record, long T, string? Treatment = null, double? Delivered = null, double? Programmed = null,
    double? ExtUnits = null, int? ExtMinutes = null, BolusEnd? Ended = null, bool Unconfirmed = false);

/// <summary>A pump record's id as stored and synced: hashed with its source, never the pump's own id (or a
/// serial).</summary>
public static class PumpRecord
{
    /// <summary>Lowercase hex of the first 16 bytes of SHA-256(<c>&lt;source&gt;:&lt;record&gt;</c>).</summary>
    public static string Id(string source, string record) =>
        Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes($"{source}:{record}")).AsSpan(0, 16));
}
