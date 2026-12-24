// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A point of the map, in pt from its top left.</summary>
public readonly record struct FlowPoint(double X, double Y)
{
    public static FlowPoint operator +(FlowPoint a, FlowPoint b) => new(a.X + b.X, a.Y + b.Y);
    public static FlowPoint operator -(FlowPoint a, FlowPoint b) => new(a.X - b.X, a.Y - b.Y);
    public static FlowPoint operator *(FlowPoint a, double k) => new(a.X * k, a.Y * k);

    public double Length => double.Hypot(X, Y);

    internal FlowPoint Swapped => new(Y, X);

    /// <summary>The length of a line through <paramref name="p"/>.</summary>
    internal static double LengthOf(IReadOnlyList<FlowPoint> p)
    {
        var sum = 0.0;
        for (var i = 1; i < p.Count; i++) sum += (p[i] - p[i - 1]).Length;
        return sum;
    }
}

/// <summary>A stop in its place: the middle of its circle and its radius.</summary>
public sealed record FlowSpot(FlowStop Stop, FlowPoint At, double Radius);

/// <summary>One line of a name or a note: <c>X</c> is its middle, or its start when <c>Start</c>; <c>Y</c> its top.
/// </summary>
/// <param name="Note">A note (<c>FlowStop.Note</c>), under the name.</param>
public sealed record FlowText(FlowPlace Place, string Text, double X, double Y, bool Start, bool Note);

/// <summary>A way to draw: its <c>Points</c> (evenly apart, the last one is the arrow's tip), the middle of its
/// <c>Sign</c> (null = no room), and where the disc of a broken or held way stands: the point <c>Cut</c>, <c>Disc</c>
/// wide.</summary>
public sealed record FlowTrack(
    FlowWay Way, bool Faint, ValueList<FlowPoint> Points, int Cut, double Disc, FlowPoint? Sign)
{
    public double Length => FlowPoint.LengthOf(Points);
}

/// <summary>The drop's run through one way, each time it leaves: from <c>Start</c> to <c>End</c> (ms), as far as the
/// point <c>Until</c>.</summary>
public sealed record FlowRun(int Track, double Start, double End, int Until);

/// <summary>How often the drops leave, and how fast they go (#363; contracts/sources/flow.json <c>beat</c> and
/// <c>pace</c>, every app's the same): every <see cref="Every"/> ms, so the maps of one page move together and rest
/// together. The rest is long enough to read a row's title and its line under it (about 15 words) with nothing moving
/// beside them, and a run longer than usual keeps <see cref="Rest"/> ms of it.
///
/// Within one phone a drop is fastest, over the internet slowest, and over the air nearby (Bluetooth, Wi-Fi) in
/// between: a hop to the next device, with no server in it. What may go over the internet is dashed as it, and as
/// slow.</summary>
public static class FlowBeat
{
    public const double Every = 9000;
    public const double Rest = 4000;

    /// <summary>The still time after drops that ran for <paramref name="ran"/> ms.</summary>
    public static double RestAfter(double ran) => Math.Max(Every - ran, Rest);

    /// <summary>The ms for each pt of a way.</summary>
    public static double Pace(FlowVia via) => via switch
    {
        FlowVia.Phone => 4,
        FlowVia.Bluetooth or FlowVia.Network => 8,
        _ => 16,
    };

    /// <summary>No way is gone in a blink, and none holds the round up.</summary>
    public const double Shortest = 120, Longest = 1800;

    /// <summary>How long a drop takes for <paramref name="length"/> pt of a way that goes by <paramref name="via"/>
    /// (ms).</summary>
    public static double Took(FlowVia via, double length) => Math.Clamp(Pace(via) * length, Shortest, Longest);
}

/// <summary>Everything to draw, in pt.</summary>
/// <param name="TextScale">The names are this much of their size, so that the longest word fits.</param>
public sealed record FlowPlan(
    double Width, double Height, bool Turned, double TextScale, double LineHeight, ValueList<FlowSpot> Spots,
    ValueList<FlowText> Texts, ValueList<FlowTrack> Tracks)
{
    /// <summary>One reading leaves each device and goes the whole way as one drop, each way at its own pace
    /// (<c>FlowBeat.Took</c>): it goes into a stop and comes out of it after the time it takes to cross it
    /// (<see cref="Crossing"/>), splits where the ways fork, waits for no other and stops where nothing goes on.
    /// </summary>
    public ValueList<FlowRun> Runs()
    {
        // when it leaves each stop
        var leaves = new Dictionary<FlowPlace, double>();
        foreach (var s in Spots)
            if (s.Stop.Place.Kind == FlowKind.Device && !s.Stop.Grey && Tracks.All(t => t.Way.To != s.Stop.Place))
                leaves[s.Stop.Place] = 0;
        var runs = new List<FlowRun>();
        var left = Enumerable.Range(0, Tracks.Count).Where(i => !Tracks[i].Faint).ToList();
        while (left.Where(i => leaves.ContainsKey(Tracks[i].Way.From)).ToList() is { Count: > 0 } ready)
        {
            var next = ready.MinBy(i => leaves[Tracks[i].Way.From]);
            left.Remove(next);
            var t = Tracks[next];
            var start = leaves[t.Way.From];
            var through = t.Way.Now == FlowNow.Works;
            var last = t.Points.Count - 1;
            var until = through ? last : t.Cut;
            var end = start + FlowBeat.Took(t.Way.Via, t.Length * until / last);
            runs.Add(new(next, start, end, until));
            if (through)
                leaves[t.Way.To] = Math.Min(
                    leaves.GetValueOrDefault(t.Way.To, double.PositiveInfinity), end + Crossing(t));
        }
        return [.. runs];
    }

    /// <summary>The time inside the stop <paramref name="into"/> leads to (ms): from its tip to as far on the other
    /// side, half at the pace it came with and half at the pace it leaves with. A fork has one time, at its ways' mean
    /// pace, so that they start together.</summary>
    double Crossing(FlowTrack into)
    {
        var on = Tracks.Where(t => !t.Faint && t.Way.From == into.Way.To)
            .Select(t => FlowBeat.Pace(t.Way.Via)).ToList();
        if (on.Count == 0) return 0;
        var spot = Spots.First(s => s.Stop.Place == into.Way.To);
        return (spot.At - into.Points[^1]).Length * (FlowBeat.Pace(into.Way.Via) + on.Average());
    }
}

/// <summary>How wide a text is at full size, and how high a line is (pt, at the person's text size).</summary>
public interface FlowInk
{
    double LineHeight { get; }
    double Width(string text);
}
