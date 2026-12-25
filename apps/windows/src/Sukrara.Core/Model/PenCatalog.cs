// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// From contracts/pens/pens.json, checked against it by the tests: tools/looks/gen.py writes only the Mac's and Android's for now.
namespace Sukrara.Core;

/// <summary>The drawing of an insulin pen (PenLooks/&lt;RawValue&gt;.svg). <c>Other</c> = no maker's, for a pen nobody can name
/// or that nobody has chosen yet: never a guess.</summary>
public enum PenLook
{
    [Raw("novopen-6-silver")] Novopen6Silver,
    [Raw("novopen-6-blue")] Novopen6Blue,
    [Raw("novopen-echo-plus-red")] NovopenEchoPlusRed,
    [Raw("novopen-echo-plus-blue")] NovopenEchoPlusBlue,
    Other,
}

/// <summary>An insulin pen a person can say they have (contracts/pens/pens.json): the model (Android's <c>PenProfile</c>
/// id), its name (not translated), its color (an id: its word is a string) and its drawing, one for each pen, so
/// <c>Look</c> is what is kept.</summary>
public sealed record CatalogPen(PenLook Look, string Model, string Name, string Color)
{
    public string Id => Look.RawValue;
}

/// <summary>THE insulin pens, in the order a list shows them.</summary>
public static class PenCatalog
{
    public static readonly ValueList<CatalogPen> Pens =
    [
        new(PenLook.NovopenEchoPlusRed, "echoPlus", "NovoPen Echo Plus", "red"),
        new(PenLook.NovopenEchoPlusBlue, "echoPlus", "NovoPen Echo Plus", "blue"),
        new(PenLook.Novopen6Silver, "novopen6", "NovoPen 6", "silver"),
        new(PenLook.Novopen6Blue, "novopen6", "NovoPen 6", "blue"),
    ];

    /// <summary>The drawing kept as <paramref name="id"/> (<c>PenLook.RawValue</c>); none chosen, or one that isn't known:
    /// the plain pen.</summary>
    public static PenLook Look(string? id) => PenLook.FromRawValue(id) ?? PenLook.Other;
}
