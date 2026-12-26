// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The dent (docs/50 "The chart", the owner 2026-12-13; contracts/graph/place/place.json <c>dent</c>): the
/// pump's badges stack on the sensor badge (bottom left) and take room only from the bottom part, the active-insulin
/// band, the marker lane and the hour row, each as far as the widest row beside it; the plot and its % column keep
/// their normal left edge. The rows are <c>GlucoseGraph.SensorDp</c> + <see cref="GapDp"/> apart, bottom up from the
/// sensor badge (or from the hour row without one), as many as fit under the plot: three with the band, one without
/// (the small widget, the notification), the most urgent kept (<see cref="PumpBadges.Pick"/>). Decided from the chart's
/// geometry alone (a pump card with badges keeps its marker lane), so the dent never jumps while data comes in. Widths
/// are the <see cref="TextModel"/>'s (the room the sensor badge keeps free, <c>GlucoseGraph.SensorWidth</c>), so every
/// app dents the same.</summary>
sealed record PumpDent
{
    /// <param name="Y">The row's top (pt).</param>
    public readonly record struct Row(PumpBadges.Item Item, double Y);

    /// <summary>The rows drawn, bottom up.</summary>
    public ValueList<Row> Rows { get; init; } = [];
    /// <summary>The rows the bottom part holds.</summary>
    public int Room { get; init; }
    /// <summary>Where each dented layer starts again (null = not dented): the band (with its floor line), the marker
    /// lane, the hour row (a treatment label there slides clear of it, an hour label under it is left out).</summary>
    public double? BandX { get; init; }
    public double? LaneX { get; init; }
    public double? HourX { get; init; }

    /// <summary>The space between two rows (dp).</summary>
    public const double GapDp = 3;
    /// <summary>How far past a row's room its layer starts again (dp), beyond the badge's erased outline.</summary>
    public const double MarginDp = 3;
    /// <summary>How far the active-insulin area fades in from the band's dent edge (dp): it reads as going on behind
    /// the stack, not as insulin starting there.</summary>
    public const double FadeDp = 10;

    /// <summary>The dent of a chart whose area ends at <paramref name="maxY"/> (its left edge <paramref name="minX"/>),
    /// with <paramref name="lane1"/> of second label lane, the pump's strip <paramref name="under"/> the plot (null =
    /// none), and the sensor badge's <paramref name="sensor"/> label (null = no badge in the hour row).
    /// <paramref name="d"/> = pt per dp, <paramref name="ts"/> = the chart's text scale.</summary>
    public static PumpDent Of(
        IReadOnlyList<PumpBadges.Item> items, double minX, double maxY, double lane1, PumpArea.Strip? under,
        string? sensor, double d, double ts = 1)
    {
        var t = d * ts;
        double h = GlucoseGraph.SensorDp * t, pitch = h + GapDp * d;
        var sensorY = GlucoseGraph.SensorTop(maxY, lane1, d, ts);
        var bottom = maxY - GlucoseGraph.TextRow * t - lane1;
        var laneTop = bottom - 12 * d;
        var strip = (under?.Dp ?? 0) * d;
        var plotBottom = laneTop - strip;
        var above = Math.Max(0, (int)Math.Floor((sensorY - (plotBottom + 2 * d) + 0.5 * d) / pitch));
        var hasSensor = sensor != null;
        var room = Math.Min(hasSensor ? above : above + 1, PumpBadges.MaxItems - (hasSensor ? 1 : 0));
        // the sensor badge dents the hour row on a pump card: a treatment label keeps clear of it
        double? bandX = null, laneX = null;
        double? hourX = sensor is { } label
            ? minX + GlucoseGraph.SensorWidth(label, t) + GlucoseGraph.BadgeCut * d : null;
        var rows = new List<Row>();
        foreach (var (i, item) in PumpBadges.Pick(items, room).Index())
        {
            var y = sensorY - (hasSensor ? i + 1 : i) * pitch;
            rows.Add(new Row(item, y));
            var x = minX + PumpBadges.Room(item, h) + GlucoseGraph.BadgeCut * d + MarginDp * d;
            bool Beside(double a, double b) => Math.Min(y + h, b) - Math.Max(y, a) > 1 * d;
            if (strip > 0 && Beside(plotBottom, laneTop)) bandX = Math.Max(bandX ?? x, x);
            if (Beside(laneTop, bottom)) laneX = Math.Max(laneX ?? x, x);
            if (Beside(bottom, maxY)) hourX = Math.Max(hourX ?? x, x);
        }
        return new PumpDent { Rows = [.. rows], Room = room, BandX = bandX, LaneX = laneX, HourX = hourX };
    }

    /// <summary>Whether a marker at <paramref name="px"/> stays clear of the marker lane's dent: one under it is left
    /// out with its label, never moved off its time.</summary>
    public bool ClearOfLane(double px, double d) => LaneX is not { } x || px - 5.5 * d >= x;
}
