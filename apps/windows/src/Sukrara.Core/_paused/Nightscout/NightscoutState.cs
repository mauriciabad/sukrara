// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;

namespace Sukrara.Core;

/// <summary>This PC's treatment log with a Nightscout site (<c>state.json</c> in the site's folder,
/// <c>KeptHistory</c>): this install's name there, every entry (tombstones included) and the ledger of what came from the
/// site and what went up. Another site has a folder of its own (two people's treatments never mix).</summary>
/// <param name="Site">The site root this log belongs to (<see cref="NightscoutSite.Root"/>).</param>
/// <param name="Device">This install's name on the site (<c>Sukrara-&lt;6 hex></c>), made once per site.</param>
/// <param name="Entries">Every entry by id, tombstones included.</param>
[method: JsonConstructor]
public sealed record NightscoutState(
    int V, string Site, string Device, ValueMap<string, Treatment> Entries, NightscoutTreatments.Ledger Ledger)
{
    public const int FormatVersion = 1;

    /// <summary>The sensor the site's newest Sensor Start / Sensor Change started (null = none known).</summary>
    public NightscoutSensorLife.Life? Sensor { get; init; }
    /// <summary>The automatic history fill's memory (#299; null = none yet).</summary>
    public FillMemory? Fill { get; init; }
    /// <summary>The person's site moved here (<c>NightscoutSource.Move</c>): its first read deletes nothing on this
    /// PC.</summary>
    public bool? Moved { get; init; }
    /// <summary>Entries of the address before that the site doesn't have: they stay here, neither sent nor
    /// deleted.</summary>
    public ValueSet<string>? Kept { get; init; }

    public NightscoutState(string site, string? device = null)
        : this(
            FormatVersion, site, device ?? NightscoutTreatments.NewDevice(), ValueMap<string, Treatment>.Empty,
            new NightscoutTreatments.Ledger())
    { }

    /// <summary>The person's site has another address now, <paramref name="site"/>: what came from it stays the site's,
    /// what was logged here goes up again, and everything it has is read back once.</summary>
    /// <param name="there">This PC's own log of that address, when it read it before (<i>Someone Else</i> first, then
    /// <i>Same Person</i>). The two become one, each entry still what it was: what either took from a site is never this
    /// PC's to send, so no insulin or carbs go up a second time.</param>
    public NightscoutState Move(string site, NightscoutState? there = null)
    {
        var moved = this with
        {
            Site = site,
            Fill = null,
            Ledger = Ledger with { Pushed = there?.Ledger.Pushed ?? ValueMap<string, long>.Empty },
            Moved = true,
        };
        return there == null ? moved : (moved with { Device = there.Device }).Joined(there);
    }

    /// <summary><paramref name="there"/>'s entries and what it took from a site, added to this log of the same person:
    /// each entry still what it was, the newer version of one both have.</summary>
    NightscoutState Joined(NightscoutState there)
    {
        var entries = new Dictionary<string, Treatment>(Entries);
        foreach (var (id, t) in there.Entries)
            if (!entries.TryGetValue(id, out var mine) || mine.U < t.U) entries[id] = t;
        var pulled = new HashSet<string>(Ledger.Pulled);
        pulled.UnionWith(there.Ledger.Pulled);
        var kept = Kept == null && there.Kept == null ? null : new HashSet<string>([.. Kept ?? [], .. there.Kept ?? []]);
        // two logs of one site: what one log sent, the other took back as the site's. One entry, this PC's own.
        foreach (var own in entries.Keys.Where(id => !pulled.Contains(id) && kept?.Contains(id) != true).ToList())
        {
            foreach (var field in NightscoutTreatments.Field.AllCases)
            {
                var copy = NightscoutTreatments.Id(own, field);
                if (!entries.Remove(copy)) continue;
                pulled.Remove(copy);
                kept?.Remove(copy);
            }
        }
        return this with
        {
            Sensor = Sensor ?? there.Sensor,
            Entries = entries.ToValueMap(),
            Ledger = Ledger with { Pulled = pulled.ToValueSet() },
            Kept = kept?.ToValueSet(),
        };
    }

    /// <summary><paramref name="newer"/>, a log this PC started for the same site while it couldn't open this one, joined
    /// to it (or this one goes on later: an older version ran for some days): what either sent stays sent, and the
    /// missing days are looked for again.</summary>
    public NightscoutState Join(NightscoutState newer)
    {
        var pushed = new Dictionary<string, long>(Ledger.Pushed);
        foreach (var (id, u) in newer.Ledger.Pushed)
            pushed[id] = pushed.TryGetValue(id, out var mine) ? Math.Max(mine, u) : u;
        return (this with
        {
            Sensor = new[] { Sensor, newer.Sensor }.OfType<NightscoutSensorLife.Life>().MaxBy(s => s.Start),
            Fill = null,
            Ledger = Ledger with { Pushed = pushed.ToValueMap() },
        }).Joined(newer);
    }

    /// <summary>Whether it holds anything of the person worth keeping (<c>KeptHistory</c>).</summary>
    public bool Holds => Entries.Count > 0 || Sensor != null;

    /// <summary>The live entries, oldest first.</summary>
    public ValueList<Treatment> Live =>
        [.. Entries.Values.Where(t => !t.Del).OrderBy(t => t.T).ThenBy(t => t.Id, StringComparer.Ordinal)];

    /// <summary>Entries written here that haven't reached the site as they are now (they go up when the site is read
    /// again).</summary>
    public int Unsent => Entries.Values.Count(t =>
    {
        if (Ledger.Pulled.Contains(t.Id) || Kept?.Contains(t.Id) == true) return false;
        var sent = Ledger.Pushed.TryGetValue(t.Id, out var u);
        return t.Del ? sent : !sent || u < t.U;
    });
}
