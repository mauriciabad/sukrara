// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Kind = Sukrara.Core.Treatment.Kind;
using Origin = Sukrara.Core.Treatment.Origin;
using Row = Sukrara.App.TreatmentsModel.Row;

namespace Sukrara.App.Tests;

/// <summary>Pen entries on a PC: the Treatments page's lines and Add treatment's <i>Already logged by the
/// pen?</i>.</summary>
public class PenEntriesTests
{
    const long t0 = 1_800_000_000;

    static Treatment Pen(long t, bool del = false) => new(
        Kind.Rapid, 8.5, t, 1, Origin.Phone, Del: del, Id: $"p{t}", Pr: 1.5, Pen: "NP1",
        Pd: [new(t - 60, 1.5, P: true), new(t, 8.5)]);

    static Treatment Typed(Kind k, long t) => new(k, 8, t, 2, Origin.Mac);

    static TreatmentsModel Model(params Treatment[] entries) =>
        new(entries.Select(e => new Row(e, null)), canWrite: true, actions: null);

    [Fact]
    public void ATypedInsulinNearAPenEntryOfItsKindAsksFirst()
    {
        var model = Model(Pen(t0 - 1800));
        Assert.Equal($"p{t0 - 1800}", model.PenDuplicate([Typed(Kind.Rapid, t0)])?.Id);
        // another kind, carbs only, or further than 45 min: no question
        Assert.Null(model.PenDuplicate([Typed(Kind.Long, t0)]));
        Assert.Null(model.PenDuplicate([Typed(Kind.Carbs, t0)]));
        Assert.Null(model.PenDuplicate([Typed(Kind.Rapid, t0 + 46 * 60)]));
        // a deleted pen entry or one typed by hand doesn't count
        Assert.Null(Model(Pen(t0, del: true), Typed(Kind.Rapid, t0)).PenDuplicate([Typed(Kind.Rapid, t0)]));
    }

    [Fact]
    public void PenRowsSayWhereTheyCameFromAndThePriming()
    {
        var p = Pen(t0);
        Assert.Equal($"From the pen · {Here("1.5")}u primed", TreatmentsView.PenLine(p));
        Assert.Equal("From the pen", TreatmentsView.PenLine(p with { Pr = null }));
        Assert.Null(TreatmentsView.PenLine(Typed(Kind.Rapid, t0)));
        Assert.Equal("1u primed", TreatmentsView.DoseText(new(t0, 1, P: true)));
        Assert.Equal($"{Here("8.5")}u", TreatmentsView.DoseText(new(t0, 8.5)));
        Assert.Equal("Read from the pen on their phone", TreatmentsView.LoggedBy(p));
        Assert.StartsWith($"{Here("8.5")}u rapid at ", AddTreatmentForm.PenLine(p));
    }

    static string Here(string number) => L10n.Decimal(number);
}
