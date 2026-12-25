// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The readings the logic has sent, each with its own trend, oldest first and one per moment: the last 90 days,
/// about 130,000 at a reading a minute.</summary>
sealed class LogicHistory
{
    const double Held = 90 * 86_400;

    readonly List<Reading> readings = [];
    int? history;

    /// <summary>The number of what is here, which may be no reading at all; null = this run hasn't sent any yet.</summary>
    public int? Number => history;

    /// <summary>The numbers another has taken the place of in this run: a line of one of them comes late, and may be of another
    /// person.</summary>
    readonly HashSet<int> replaced = [];

    /// <summary>Counts how often it changed other than by a new reading at its end: another source, days that came from
    /// before.</summary>
    public int Loads { get; private set; }

    public Reading? Newest => readings.Count > 0 ? readings[^1] : null;

    public void Clear()
    {
        readings.Clear();
        replaced.Clear();
        history = null;
    }

    public void Take(FromLogic.Readings more)
    {
        if (replaced.Contains(more.History)) return;
        if (more.History != history)
        {
            if (history is { } last) replaced.Add(last);
            readings.Clear();
            history = more.History;
            Loads++;
        }
        if (more.List.Count == 0) return;
        ValueList<Reading> added = [.. more.List.Select(Of)];
        // one that was corrected, or came late, takes its place among the others
        if (Newest is { } newest && !(added[0].T > newest.T))
        {
            var all = readings.Concat(added).GroupBy(r => r.T, (_, same) => same.Last()).OrderBy(r => r.T).ToList();
            readings.Clear();
            readings.AddRange(all);
            Loads++;
        }
        else readings.AddRange(added);
        readings.RemoveRange(0, From(readings[^1].T.AddingTimeInterval(-Held)));
    }

    static Reading Of(LogicRow r) =>
        new Reading(DateTimeOffset.FromUnixTimeSeconds(r.T), r.Mgdl).WithTrend(r.Rate, r.Band, TrendFrom.Readings);

    public ValueList<Reading> Since(DateTimeOffset oldest) =>
        ValueList.Create(CollectionsMarshal.AsSpan(readings)[From(oldest)..]);

    /// <summary>The first one at <paramref name="oldest"/> or after it.</summary>
    int From(DateTimeOffset oldest)
    {
        var (lo, hi) = (0, readings.Count);
        while (lo < hi)
        {
            var mid = (lo + hi) / 2;
            if (readings[mid].T < oldest) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }
}
