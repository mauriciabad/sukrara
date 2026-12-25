// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

partial record ChartScroll
{
    /// <summary>The double tap: the place's own window ↔ 3 h, anchored at the pointer (<paramref name="anchor"/> 0…1 of
    /// the plot).</summary>
    public ChartScroll SmartZoom(double anchor, double def, double first, double now)
    {
        const double close = 3 * 3600;
        var current = SpanOr(def);
        // at 3 h (or a place that shows 3 h or less) the tap goes back to the place's own window
        var target = Math.Abs(current - close) < SameSpan || def <= close ? def : close;
        return Math.Abs(target - current) < SameSpan ? this : Zoom(current / target, anchor, def, first, now);
    }
}

/// <summary>A critically damped spring (no bounce) at the stiffness Android's home card eases with
/// (<c>EASE_STIFFNESS</c> 380): the graph's y range, the Now pill's opacity and the way back to now glide instead of
/// jumping. Pure: the value at any time comes from the start, the start velocity and the target.</summary>
readonly record struct Glide(double From, double Target, double Velocity = 0, double Start = 0)
{
    /// <summary>Still at <paramref name="value"/>.</summary>
    public Glide(double value) : this(value, value) { }

    /// <summary>The clock what moves on screen runs on, in seconds: it only goes forward, and tells apart much less
    /// than a frame (<c>TimeSource.Monotonic</c> goes in steps of 15 ms).</summary>
    public static double Seconds() => Stopwatch.GetElapsedTime(0).TotalSeconds;

    public static readonly double Omega = Math.Sqrt(380);
    /// <summary>Long enough for the spring to be within a ten-thousandth of the way (e^-ωt (1 + ωt)).</summary>
    public const double Settle = 0.6;

    public double Value(double t)
    {
        var dt = Math.Max(0, t - Start);
        if (dt >= Settle) return Target;
        var x0 = From - Target;
        return Target + (x0 + (Velocity + Omega * x0) * dt) * Math.Exp(-Omega * dt);
    }

    public double VelocityAt(double t)
    {
        var dt = Math.Max(0, t - Start);
        if (dt >= Settle) return 0;
        var b = Velocity + Omega * (From - Target);
        return (Velocity - Omega * b * dt) * Math.Exp(-Omega * dt);
    }

    public bool Settled(double t) => t - Start >= Settle || (From == Target && Velocity == 0);

    /// <summary>Glides from where it is at <paramref name="t"/> (keeping its speed) to <paramref name="target"/>;
    /// <paramref name="instant"/> (Windows' animation effects off) is there at once.</summary>
    public Glide To(double target, double t, bool instant) =>
        instant ? new Glide(target) : target == Target ? this : new Glide(Value(t), target, VelocityAt(t), t);
}

/// <summary>What the overview's graph draws while it glides: the y range and the Now pill eased towards the scroll's
/// own, and the way back to now (end and length together) after the Now pill or <i>Back to now</i>.</summary>
sealed class ChartEase
{
    Glide low = new(0), high = new(0);
    /// <summary>The y range has a value (the first target is taken as is, not glided to from nothing).</summary>
    bool hasY;
    /// <summary>The first target (where the panel opens) is taken as is.</summary>
    bool started;
    Glide pill = new(0);
    /// <summary>0 → 1 on the way back to now from <see cref="backEnd"/> / <see cref="backSpan"/>.</summary>
    Glide back = new(1);
    double backEnd, backSpan;
    /// <summary>0 → 1 from <see cref="pumpFrom"/> to the pump card now (<c>CardMotion</c>, docs/54 G7): the number
    /// counting, the slots moving.</summary>
    Glide pump = new(1);
    PumpCard? pumpFrom;

    /// <summary>The pump card changed from <paramref name="old"/> to <paramref name="now"/>: the card moves from the
    /// one to the other when anything it shows moved (<see cref="PumpMoves"/>; <paramref name="instant"/>: at once).
    /// </summary>
    public void Pump(PumpCard? old, PumpCard? now, double t, bool instant)
    {
        if (!PumpMoves(old, now)) return;
        pumpFrom = old;
        pump = instant ? new Glide(1) : new Glide(0).To(1, t, instant: false);
    }

    /// <summary>Whether the card shows <paramref name="now"/> differently from <paramref name="old"/> in a way that
    /// moves: the active insulin or the rate, a pump card coming or going, its states (which, and whether each ends), a
    /// bolus. Its age alone doesn't: the card is redrawn as it ages, every minute, without motion.</summary>
    public static bool PumpMoves(PumpCard? old, PumpCard? now)
    {
        if (old is null || now is null) return old is null != now is null;
        static IEnumerable<(OverrideKind, bool)> States(PumpCard p) => p.States.Select(s => (s.Kind, s.End != null));
        return old.Iob != now.Iob || old.Rate != now.Rate || old.Flow != now.Flow
            || !States(old).SequenceEqual(States(now)) || old.Bolus != now.Bolus
            || old.Extended is null != now.Extended is null;
    }

    /// <summary>The pump motion the card draws at <paramref name="t"/>; null = still.</summary>
    public CardMotion? Motion(double t) => pump.Settled(t) ? null : new CardMotion(pumpFrom, pump.Value(t));

    /// <summary>New targets: the visible window's own y range and whether the pill shows.</summary>
    public void Retarget(ClosedRange? y, bool away, double t, bool instant)
    {
        if (y is { } range)
        {
            low = low.To(range.LowerBound, t, instant || !hasY);
            high = high.To(range.UpperBound, t, instant || !hasY);
        }
        hasY = y != null; // a window without readings: the renderer's own range
        pill = pill.To(away ? 1 : 0, t, instant || !started);
        started = true;
    }

    /// <summary>The graph leaves <paramref name="end"/> / <paramref name="span"/> for now and the place's own window,
    /// gliding there (<paramref name="instant"/>: at once).</summary>
    public void GoBack(double end, double span, double t, bool instant)
    {
        if (instant) return;
        (backEnd, backSpan) = (end, span);
        back = new Glide(0).To(1, t, instant: false);
    }

    /// <summary>Everything has arrived at <paramref name="t"/> (the overview stops being drawn every frame).</summary>
    public bool Settled(double t) =>
        low.Settled(t) && high.Settled(t) && pill.Settled(t) && back.Settled(t) && pump.Settled(t);

    /// <summary>The window the renderer draws at <paramref name="t"/> for <paramref name="scroll"/> (null = the place's
    /// own window up to now, nothing gliding).</summary>
    public ChartView? View(ChartScroll scroll, double def, double now, double t)
    {
        var p = Math.Clamp(pill.Value(t), 0, 1);
        var lo = low.Value(t);
        ClosedRange? y = hasY ? new ClosedRange(lo, Math.Max(high.Value(t), lo + 1)) : null;
        if (scroll.Away) return new ChartView(scroll.End ?? now, y, p, Span: scroll.Span);
        if (!back.Settled(t))
        {
            var k = Math.Clamp(back.Value(t), 0, 1);
            var span = backSpan + (def - backSpan) * k;
            return new ChartView(
                Math.Min(backEnd + (now - backEnd) * k, now), y, p,
                Span: Math.Abs(span - def) < ChartScroll.SameSpan ? null : span);
        }
        return !Settled(t) || p > 0.001 ? new ChartView(now, y, p) : null;
    }
}
