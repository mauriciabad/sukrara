// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;

namespace Sukrara.Core;

/// <summary>What the Dexcom Share source keeps of one account beside its readings (<c>state.json</c> in its folder,
/// <see cref="KeptHistory"/>): whose it is and this PC's treatment log (Dexcom Share carries none). How to sign in to it
/// lives only in the secrets.</summary>
public sealed record DexcomShareState
{
    public const int FormatVersion = 1;

    [JsonRequired] public int V { get; init; } = FormatVersion;
    /// <summary>The account the readings and the log belong to, <c>&lt;region&gt;:&lt;account id&gt;</c> ("" = none
    /// yet).</summary>
    [JsonRequired] public string Identity { get; init; } = "";
    /// <summary>That account's name as it was typed: Dexcom Share says no person's, and a history kept apart is told by
    /// it.</summary>
    [JsonRequired] public string Name { get; init; } = "";
    /// <summary>This PC's treatment log, by id, tombstones included.</summary>
    [JsonRequired] public ValueMap<string, Treatment> Entries { get; init; } = ValueMap<string, Treatment>.Empty;

    /// <summary>Whether it holds anything of the person worth keeping (<see cref="KeptHistory"/>).</summary>
    public bool Holds => Entries.Count > 0;

    /// <summary>The live entries, oldest first.</summary>
    public ValueList<Treatment> Live => Entries.Live;

    /// <summary>With another account's log put into this one: the newer edit of an entry wins.</summary>
    public DexcomShareState Adding(ValueMap<string, Treatment> other)
    {
        var all = new Dictionary<string, Treatment>(Entries);
        foreach (var (id, t) in other)
            if (!all.TryGetValue(id, out var mine) || mine.U < t.U) all[id] = t;
        return this with { Entries = all.ToValueMap() };
    }
}
