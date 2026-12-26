// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The newest pen read on this device: its pen's insulin (<paramref name="Kind"/>, rapid or long-acting), read
/// at
/// <paramref name="At"/> (epoch s). A PC reads no pens, so it never has one; the type is here for the contract's cases.
/// </summary>
public sealed record PenReadAt(Treatment.Kind Kind, long At);

/// <summary>What THE order of the treatment kinds is decided from, gathered in one place (the app's model).</summary>
/// <param name="Reading">The newest reading in mg/dL while fresh (the alerts' 15 min; null = none, or older).</param>
/// <param name="LowBelow">The low alert's threshold in force now (whether or not the alert is on).</param>
/// <param name="Ringing">The alert kinds ringing (raw values).</param>
/// <param name="Pen">The newest pen read (null on a PC).</param>
/// <param name="Pump">A pump is linked (a source reports it: its boluses come in by themselves).</param>
public sealed record KindFacts(
    int? Reading, double LowBelow, ValueSet<string> Ringing, PenReadAt? Pen = null, bool Pump = false)
{
    /// <summary>Nothing known: the usual order.</summary>
    public static readonly KindFacts None = new(null, 70, []);
}

/// <summary>THE order of the treatment kinds wherever Sukrara offers to log one (contracts/treatments/kind-order.json):
/// the focused kind first, then the others in <see cref="Usual"/>. Add Treatment focuses the first (its fields stay in
/// <see cref="Usual"/>). Carbs while low (the reading under the low alert's threshold, or an alert carbs answer rings);
/// else the other insulin for <see cref="PenS"/> after a pen was read; else carbs while a pump is linked; else
/// rapid.</summary>
public static class KindOrder
{
    /// <summary>The dialog's fields, left to right.</summary>
    public static readonly ValueList<Treatment.Kind> Usual =
        [Treatment.Kind.Rapid, Treatment.Kind.Long, Treatment.Kind.Carbs];

    /// <summary>The alerts carbs answer (contracts/alerts SPEC: very low, low, falling fast).</summary>
    public static readonly ValueSet<string> CarbsAlerts = ["very_low", "low", "falling_fast"];

    /// <summary>How long a pen's read puts the other insulin first: as long as the phone's read notification
    /// lasts.</summary>
    public const long PenS = 2 * 3600;

    /// <summary>Glucose is low now: carbs is what's needed.</summary>
    public static bool Low(KindFacts f) => f.Reading < f.LowBelow || f.Ringing.Overlaps(CarbsAlerts);

    /// <summary>The kind focused at <paramref name="now"/> (epoch s): the order's first.</summary>
    public static Treatment.Kind Focus(KindFacts f, long now)
    {
        if (Low(f)) return Treatment.Kind.Carbs;
        if (f.Pen is { } p && now - p.At is >= 0 and < PenS)
            return p.Kind == Treatment.Kind.Rapid ? Treatment.Kind.Long : Treatment.Kind.Rapid;
        return f.Pump ? Treatment.Kind.Carbs : Treatment.Kind.Rapid;
    }

    /// <summary>The kinds in order at <paramref name="now"/> (epoch s): <see cref="Focus"/>, then the rest of
    /// <see cref="Usual"/>.</summary>
    public static ValueList<Treatment.Kind> Of(KindFacts f, long now)
    {
        var first = Focus(f, now);
        return [first, .. Usual.Where(k => k != first)];
    }
}
