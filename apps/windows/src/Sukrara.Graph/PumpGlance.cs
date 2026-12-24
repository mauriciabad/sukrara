// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The pump in the places that can only write text (docs/50 "Live Update, the chip, Android 16, the Mac menu
/// bar"): active insulin beside the glucose in the tray, from the card's pump input (<see cref="PumpCard"/>) with the
/// card's own freshness (<see cref="GlucoseCard.PumpGlance"/>).</summary>
/// <param name="Iob">"2.4u" ("--" with no data; null = the source sends no active insulin, iLet).</param>
/// <param name="Spoken">Active insulin as a screen reader says it.</param>
public sealed record PumpGlance(PumpGlance.Age Fresh, string? Iob, string Spoken)
{
    /// <summary>The data's freshness (the Mac's <c>PumpGlance.Fresh</c>).</summary>
    public enum Age { Live, Old, None }

    /// <summary>Active insulin beside the glucose: none with no data or none sent.</summary>
    public string? Beside => Fresh == Age.None ? null : Iob;

    /// <summary>Beside the glucose but old: struck.</summary>
    public bool Struck => Fresh == Age.Old;

    /// <summary>The pump data's age at <paramref name="now"/>, as the shape judges it (<see cref="PumpFace.Of"/>).
    /// </summary>
    public static Age FreshOf(PumpCard p, long now)
    {
        var age = now - p.NumberT;
        if (p.Iob == null || age >= p.Lost) return Age.None;
        return age >= p.Stale ? Age.Old : Age.Live;
    }

    internal static PumpGlance Of(PumpCard p, long now, CardWords words)
    {
        var w = words;
        var fresh = FreshOf(p, now);
        var iob = !p.SendsIob ? null : fresh == Age.None ? "--" : PumpAmount.Units(p.Iob ?? 0, w.Locale);
        var spoken = w.Pump.NoData;
        if (fresh != Age.None)
        {
            // "−0.3" as the source sends it: a screen reader says "minus" for the plain sign
            var n = PumpAmount.Of(p.Iob ?? 0, w.Locale).Replace(PumpAmount.Minus, "-");
            var head = w.Floor.Active(w.Units(n, n == "1"));
            spoken = fresh == Age.Old ? head + ", " + w.Pump.Old : head;
        }
        return new PumpGlance(fresh, iob, spoken);
    }
}

public static partial class GlucoseCard
{
    /// <summary>The pump as the text places write it (<see cref="Graph.PumpGlance"/>: active insulin beside the glucose
    /// in the tray), from the card's pump input <paramref name="p"/> at <paramref name="now"/> with the card's
    /// freshness. Null = no pump.</summary>
    public static PumpGlance? PumpGlance(PumpCard? p, long now, CardWords? words = null) =>
        p is null ? null : Graph.PumpGlance.Of(p, now, words ?? CardWords.Current);
}
