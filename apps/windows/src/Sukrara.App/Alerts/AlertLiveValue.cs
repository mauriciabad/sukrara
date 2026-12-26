// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>When an alert's notification shows the newest reading again, without sound (#195, SPEC §1 "Showing an
/// alert"): a value left up for minutes is wrong (glucose always moves), and one that differs from the taskbar reads as
/// wrong (the owner's choice: it always matches). So it is updated whenever what it says changes: the value moved
/// <see cref="MinMoveMgdl"/> (any change), the arrow changed, it became or left LO / HI, or the card's freshness step
/// changed (the reading's time once late, the ring once stale: <see cref="AlertText.Look"/>). Never in the
/// <see cref="AfterRing"/> after the alert rang. The same rule as Android's <c>AlertLiveValue.kt</c>.</summary>
static class AlertLiveValue
{
    /// <summary>The smallest move of the value (mg/dL) that updates the notification: any change, so it matches the
    /// taskbar.</summary>
    public const int MinMoveMgdl = 1;

    /// <summary>No update this soon (s) after the alert rang: Android stops a sound still playing on a silent update, and
    /// every app keeps the same rule.</summary>
    public const double AfterRing = 10;

    /// <summary>What the notification says about a reading: its value, its arrow (or the ring), its time shown, stale, and
    /// whether it is the sensor's LO (-1) or HI (1), said in words whatever the number (Swift's <c>Look</c>).</summary>
    public readonly record struct Shown(int Mgdl, string? Arrow, bool Late, bool Stale, int Bound = 0);

    /// <summary><paramref name="r"/>'s look at <paramref name="now"/>, old from <paramref name="stale"/> (the newest
    /// reading's, null = 5 min), the card's.</summary>
    public static Shown Look(GlucoseSample r, DateTimeOffset now, double? stale = null)
    {
        var face = AlertText.Look(r, now, stale);
        return new(
            Num.Int(r.Mgdl), face.ArrowText, Late: face.Fresh != Freshness.Fresh, Stale: face.Strike,
            Bound: r.IsLo ? -1 : r.IsHi ? 1 : 0);
    }

    /// <summary>Whether the notification showing <paramref name="shown"/> is updated to
    /// <paramref name="next"/>.</summary>
    public static bool Changed(Shown shown, Shown next) =>
        Math.Abs(next.Mgdl - shown.Mgdl) >= MinMoveMgdl || next.Arrow != shown.Arrow || next.Late != shown.Late
        || next.Stale != shown.Stale || next.Bound != shown.Bound;

    /// <summary>Whether to update now: something changed and the alert didn't ring in the last <see cref="AfterRing"/>
    /// (<paramref name="rangAt"/> null = it didn't ring since this notification was shown; one after
    /// <paramref name="now"/>, the clock set back, is long past).</summary>
    public static bool Due(Shown shown, Shown next, DateTimeOffset? rangAt, DateTimeOffset now) =>
        !(rangAt is { } rang && now.TimeIntervalSince(rang) is >= 0 and < AfterRing) && Changed(shown, next);

    /// <summary>When <paramref name="r"/>'s look (old from <paramref name="stale"/>) changes by itself next (the card's
    /// next freshness step after <paramref name="now"/>), or null.</summary>
    public static DateTimeOffset? NextStep(GlucoseSample r, DateTimeOffset now, double? stale = null) =>
        Freshness.NextChangeAt(r.At.TimeIntervalSince1970, now: now.TimeIntervalSince1970, stale: stale) is { } at
            ? DateTimeOffset.FromTimeIntervalSince1970(at) : null;
}
