// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph;

/// <summary><i>Arrow style › Number of arrows</i> (<c>ArrowStyle.Stacked</c>; ArrowStack.swift): up to three straight
/// arrows side by side, each Sukrara's own arrow (<c>GlucoseCard.DrawArrow</c>) at its size, always as close as their
/// tips touch (the owner's pick, #315). The geometry is contracts/trend <c>bands.json</c> <c>stack</c>, in units of the
/// arrow's size (Android <c>ArrowStack</c> the same).</summary>
static class ArrowStack
{
    public const double Length = 0.88, HeadWidth = 0.60, HeadLength = 0.40, Notch = 0.75, Shaft = 0.14;
    /// <summary>From arrow to arrow, as a share of the head's width.</summary>
    public const double Pitch = 0.76;
    /// <summary>What the head's length and the shaft lose as the heads narrow in a tight room.</summary>
    public const double NarrowLength = 0.11, NarrowShaft = 0.04;

    /// <summary>One group's measures, in the size's unit.</summary>
    public readonly record struct Plan(double Head, double Pitch, double HeadLength, double Shaft, double Width);

    /// <summary><paramref name="n"/> arrows (a fraction while the count changes) of <paramref name="size"/> in
    /// <paramref name="room"/>: at their full size, or where the group is wider than the room with narrower heads that
    /// fill it, never shorter (the Mac's <c>plan</c>).</summary>
    public static Plan PlanOf(double n, double size, double room)
    {
        double full = HeadWidth * size, k = 1 + (Math.Max(n, 1) - 1) * Pitch;
        var head = Math.Min(full, Math.Max(0, room) / k);
        var lost = 1 - head / Math.Max(full, 0.0001);
        return new Plan(
            head, Pitch * head, (HeadLength - NarrowLength * lost) * size, (Shaft - NarrowShaft * lost) * size, head * k);
    }

    /// <summary>The group's one outline, centred at the origin, pointing up (y-down): neighbouring heads meet at the
    /// middle between them, so nothing overlaps.</summary>
    public static DrawPath Path(int n, Plan p, double size)
    {
        double hw = p.Head / 2, sw = p.Shaft / 2, half = p.Pitch / 2;
        double tip = -Length * size / 2, barb = tip + p.HeadLength, inner = tip + p.HeadLength * Notch;
        // the head's upper edge and its lower one at dx from its axis
        double Upper(double dx) => tip + (barb - tip) * dx / hw;
        double Lower(double dx) => inner + (barb - inner) * dx / hw;
        double X(int i) => (i - (n - 1) / 2.0) * p.Pitch;
        var path = new DrawPath();
        path.Move(new Point(X(0) - hw, barb));
        for (var i = 0; i < n; i++)
        {
            if (i > 0) path.AddLine(new Point(X(i) - half, Upper(half)));
            path.AddLine(new Point(X(i), tip));
        }
        path.AddLine(new Point(X(n - 1) + hw, barb));
        for (var i = n - 1; i >= 0; i--)
        {
            path.AddLine(new Point(X(i) + sw, Lower(sw)));
            path.AddLine(new Point(X(i) + sw, -tip));
            path.AddLine(new Point(X(i) - sw, -tip));
            path.AddLine(new Point(X(i) - sw, Lower(sw)));
            if (i > 0) path.AddLine(new Point(X(i) - half, Lower(half)));
        }
        return path.CloseSubpath();
    }

    /// <summary>Draws <paramref name="count"/> arrows (signed: + up, − down; none at 0) centred at the origin (y-down).
    /// </summary>
    public static void Draw(Canvas ctx, int count, double size, double room, Color color)
    {
        var n = Math.Min(3, Math.Abs(count));
        if (n == 0 || size <= 0) return;
        ctx.SaveGState();
        if (count < 0) ctx.ScaleBy(1, -1);
        ctx.AddPath(Path(n, PlanOf(n, size, room), size));
        ctx.SetFillColor(color);
        ctx.FillPath();
        ctx.RestoreGState();
    }
}
