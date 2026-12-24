// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Where the overview's graph looks: the end of its window (<paramref name="End"/>, epoch s; null = following
/// now) and its length while zoomed (<paramref name="Span"/>, s; null = the place's <i>Time shown</i>). The same rules
/// as Android's home graph (ChartScroll.kt): the gestures, Narrator's ways and the tests drive this one
/// value.</summary>
sealed partial record ChartScroll(double? End = null, double? Span = null)
{
    /// <summary>A length within this of the place's own counts as not zoomed (the pill goes away).</summary>
    public const double SameSpan = 30;

    /// <summary>Scrolled or zoomed: the graph doesn't show the usual window up to now (the <i>Now</i> pill shows).
    /// </summary>
    public bool Away => End != null || Span != null;

    /// <summary>The window's length now; <paramref name="def"/> = the place's <i>Time shown</i>.</summary>
    public double SpanOr(double def) => Span ?? def;

    /// <summary>The end moved by <paramref name="dt"/> s, kept within <paramref name="minEnd"/>…<paramref name="now"/>
    /// (at <paramref name="now"/> the graph follows now again).</summary>
    public ChartScroll By(double dt, double minEnd, double now)
    {
        var next = Math.Min(Math.Max((End ?? now) + dt, Math.Min(minEnd, now)), now);
        return this with { End = next >= now ? null : next };
    }

    /// <summary>The time axis zoomed by <paramref name="factor"/> (> 1 = in) keeping the moment at
    /// <paramref name="anchor"/> (0 = the plot's left edge, 1 = its right edge) in place, within
    /// <c>ChartView.MinSpan</c>…<c>MaxSpan</c> and the history (<paramref name="first"/> = the oldest reading); a
    /// window that reaches now keeps following now.</summary>
    public ChartScroll Zoom(double factor, double anchor, double def, double first, double now)
    {
        if (!(factor > 0) || !double.IsFinite(factor)) return this;
        var (lo, hi) = SpanLimits(def, first, now);
        var span0 = SpanOr(def);
        var span1 = Math.Min(Math.Max(span0 / factor, lo), hi);
        var end0 = End ?? now;
        var a = Math.Clamp(anchor, 0, 1);
        var at = end0 - span0 * (1 - a);
        return At(Math.Min(Math.Max(at + span1 * (1 - a), Math.Min(first + span1, now)), now), span1, def, now);
    }

    /// <summary>One zoom step for Narrator and the keyboard: twice as long (<paramref name="zoomOut"/>) or half as
    /// long, anchored at the end.</summary>
    public ChartScroll Step(bool zoomOut, double def, double first, double now) =>
        Zoom(zoomOut ? 0.5 : 2, anchor: 1, def, first, now);

    /// <summary>Half a window earlier or later (<i>Earlier</i> / <i>Later</i>).</summary>
    public ChartScroll Page(bool forward, double def, double first, double now)
    {
        var s = SpanOr(def);
        return By((forward ? 1 : -1) * s / 2, first + s, now);
    }

    /// <summary>The window at <paramref name="end"/> with length <paramref name="span"/>.</summary>
    static ChartScroll At(double end, double span, double def, double now) =>
        new(end >= now ? null : end, Math.Abs(span - def) < SameSpan ? null : span);

    /// <summary>The view the renderer draws, null while following now at the place's own length.</summary>
    public ChartView? View(double now, double pill, ClosedRange? y) =>
        Away || pill > 0 ? new ChartView(End ?? now, y, pill, Span: Span) : null;

    /// <summary>The shortest and longest window for <paramref name="def"/> (the place's own length) with history from
    /// <paramref name="first"/> at <paramref name="now"/> (s).</summary>
    public static (double Shortest, double Longest) SpanLimits(double def, double first, double now) =>
        (Math.Min(ChartView.MinSpan, def), Math.Max(def, Math.Min(ChartView.MaxSpan, now - first)));
}
