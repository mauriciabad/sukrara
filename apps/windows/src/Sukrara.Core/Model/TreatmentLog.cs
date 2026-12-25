// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The wearer's treatments (insulin, carbs, notes), one version per id, deleted entries kept as tombstones so
/// a deletion wins over an older copy arriving later.</summary>
public sealed record TreatmentLog
{
    /// <summary>Format version of the stored log.</summary>
    public int V { get; init; } = 1;

    /// <summary>Every entry by id (tombstones included).</summary>
    public ValueMap<string, Treatment> Entries { get; private init; } = ValueMap<string, Treatment>.Empty;

    public TreatmentLog() { }

    public TreatmentLog(IEnumerable<Treatment> entries) => Entries = Merged(Entries, entries, []);

    /// <summary>With <paramref name="incoming"/> merged in by the SPEC §1 rule (<see cref="TreatmentMerge.Winner"/>).
    /// </summary>
    public TreatmentLog Merge(IEnumerable<Treatment> incoming) => Merge(incoming, out _);

    /// <summary>The same; <paramref name="changed"/>: the entries that changed.</summary>
    public TreatmentLog Merge(IEnumerable<Treatment> incoming, out ValueList<Treatment> changed)
    {
        var won = new List<Treatment>();
        var entries = Merged(Entries, incoming, won);
        changed = [.. won];
        return won.Count == 0 ? this : this with { Entries = entries };
    }

    static ValueMap<string, Treatment> Merged(
        ValueMap<string, Treatment> entries, IEnumerable<Treatment> incoming, List<Treatment> changed)
    {
        var all = new Dictionary<string, Treatment>(entries);
        foreach (var t in incoming)
        {
            var current = all.GetValueOrDefault(t.Id);
            var won = TreatmentMerge.Winner(current, t);
            if (won == current) continue;
            all[t.Id] = won;
            changed.Add(won);
        }
        return all.ToValueMap();
    }

    /// <summary>The live (not deleted) entries, oldest first (ties by id, so the order is stable).</summary>
    public ValueList<Treatment> Live =>
        [.. Entries.Values.Where(t => !t.Del).OrderBy(t => t.T).ThenBy(t => t.Id, StringComparer.Ordinal)];
}
