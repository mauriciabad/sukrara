// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

// The card settings' text forms (SettingsText.swift): how they are stored on this PC and sent in the wearer's settings
// event (contracts/protocol/PROTOCOL-v2.md "Settings", the same spellings as Android's GraphConfig JSON). Every parser
// takes anything and returns a value the settings accept (or null = use the default).

public sealed partial record GraphConfig
{
    /// <summary>"IOB:0:0,TIR:604800:0,TIR:2592000:1" (kind:window s:dimmed).</summary>
    public static string SlotsText(IEnumerable<RingSpec> s) => string.Join(",", s.Select(SlotText));

    public static string SlotText(RingSpec r) =>
        string.Create(CultureInfo.InvariantCulture, $"{r.Kind.Raw()}:{(int)r.Window}:{(r.Faded ? 1 : 0)}");

    /// <summary>Exactly three valid metrics with active insulin once at most, else null (by the pump: <c>Slots</c>).
    /// </summary>
    public static ValueList<RingSpec>? ParseSlots(string text)
    {
        var parts = text.Split(',');
        var s = parts.Select(ParseSlot).OfType<RingSpec>().ToValueList();
        var valid = parts.Length == Sukrara.Graph.Slots.MetricCount && s.Count == parts.Length
            && s.Count(m => m.Kind == SlotKind.Iob) <= 1;
        return valid ? s : null;
    }

    /// <summary>The periods a metric of <paramref name="kind"/> can have: GMI from 7 days (an estimated A1c needs
    /// weeks), the others <c>MetricWindow</c> (GraphText.kt <c>windowSpec</c>).</summary>
    public static NumberSpec WindowSpec(SlotKind kind) =>
        kind == SlotKind.Gmi ? SettingsSpec.GmiWindow : SettingsSpec.MetricWindow;

    /// <summary>One metric, "TIR:2592000:1"; null when malformed. The period is coerced to its kind's format
    /// (<c>WindowSpec</c>); active insulin has none and is never dimmed.</summary>
    public static RingSpec? ParseSlot(string e)
    {
        var p = e.Trim().Split(':', StringSplitOptions.RemoveEmptyEntries);
        if (p.Length != 3 || SlotKinds.Of(p[0]) is not { } kind
            || !double.TryParse(p[1], NumberStyles.Float, CultureInfo.InvariantCulture, out var window)) return null;
        if (kind == SlotKind.Iob) return RingSpec.Insulin;
        return new RingSpec(WindowSpec(kind).Coerce(window), Kind: kind, Faded: p[2] != "0");
    }

    /// <summary>"100,120" → sorted distinct values the line format accepts (<c>SettingsSpec.Line</c>), at most its
    /// <c>MaxItems</c>.</summary>
    public static ValueList<int> ParseLines(string text)
    {
        var spec = SettingsSpec.Line;
        var values = new SortedSet<int>();
        foreach (var part in text.Split(','))
            if (double.TryParse(part.Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out var v) && spec.Valid(v))
                values.Add((int)v);
        return values.Take(spec.MaxItems).ToValueList();
    }

    public static string LinesText(IEnumerable<int> l) =>
        string.Join(",", l.Select(x => x.ToString(CultureInfo.InvariantCulture)));

    /// <summary>"TIGHT,TARGET,…" with each of the six bands once, else null.</summary>
    public static ValueList<Band>? ParseRingOrder(string text) => Sukrara.Graph.RingOrder.Parse(text);

    public static string RingOrderText(IEnumerable<Band> o) => Sukrara.Graph.RingOrder.Text(o);
}

public sealed partial class MarkShow
{
    /// <summary>The stored and wire form ("rapid:point+line+amount+time,long:…").</summary>
    public string SettingsText => Text;
    public static MarkShow ParseSettings(string? text) => Parse(text);

    /// <summary>Whether kind <paramref name="k"/> (rapid, long, carbs, note) shows <paramref name="part"/> (point,
    /// line, amount, time).</summary>
    public bool Shows(string k, string part) => Has(k, part);
    public MarkShow Setting(string k, string part, bool on) => With(k, part, on);

    /// <summary>The parts kind <paramref name="k"/> can show, in order.</summary>
    public static ValueList<string> PartsOf(string k) => Parts(k);
    public static ValueList<string> KindIds => Kinds;
    public static ValueList<string> PartIds => AllParts;
}

public static class BandSettings
{
    /// <summary>The settings spelling (<c>ringOrder</c>).</summary>
    public static string SettingsName(this Band band) => band.Name();

    /// <summary>The range's colour on the card (the settings' ring order list shows it).</summary>
    public static Color Color(this Band band, bool dark) => GraphPalette.Of(dark).Of(band);
}
