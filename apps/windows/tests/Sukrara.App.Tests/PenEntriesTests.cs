// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;
using Sukrara.Testing;
using Kind = Sukrara.Core.Treatment.Kind;
using Origin = Sukrara.Core.Treatment.Origin;
using Row = Sukrara.App.TreatmentsModel.Row;

namespace Sukrara.App.Tests;

/// <summary>Pen entries on a PC: the Treatments page's lines and Add treatment's <i>Already logged by the
/// pen?</i>.</summary>
public class PenEntriesTests
{
    const long t0 = 1_800_000_000;

    static Treatment Pen(long t, bool del = false, Kind k = Kind.Rapid, double a = 8.5) => new(
        k, a, t, 1, Origin.Phone, Del: del, Id: $"p{t}", Pr: 1.5, Pen: "NP1",
        Pd: [new(t - 60, 1.5, P: true), new(t, 8.5)]);

    static Treatment Typed(Kind k, long t) => new(k, 8, t, 2, Origin.Mac);

    static TreatmentsModel Model(params Treatment[] entries) =>
        new(entries.Select(e => new Row(e, null)), canWrite: true, actions: null);

    [Fact]
    public void ATypedInsulinNearAPenEntryOfItsKindAsksFirst()
    {
        var model = Model(Pen(t0 - 1800));
        Assert.Equal([$"p{t0 - 1800}"], model.PenDuplicates([Typed(Kind.Rapid, t0)]).Select(t => t.Id));
        // another kind, carbs only, or further than 45 min: no question
        Assert.Empty(model.PenDuplicates([Typed(Kind.Long, t0)]));
        Assert.Empty(model.PenDuplicates([Typed(Kind.Carbs, t0)]));
        Assert.Empty(model.PenDuplicates([Typed(Kind.Rapid, t0 + 46 * 60)]));
        // a deleted pen entry or one typed by hand doesn't count
        Assert.Empty(Model(Pen(t0, del: true), Typed(Kind.Rapid, t0)).PenDuplicates([Typed(Kind.Rapid, t0)]));
    }

    /// <summary>#389: two injections of rapid insulin and one of long-acting, all logged by the pens, and both insulins typed
    /// again. The question names all three, as the rapid typed can be either and <i>Log anyway</i> logs all that is typed.
    /// </summary>
    [Fact]
    public void EveryDoseThatAPenLoggedIsNamed()
    {
        var model = Model(
            Pen(t0 - 2400), Pen(t0 - 600, a: 2), Pen(t0 - 300, k: Kind.Long, a: 14), Pen(t0 - 2760));
        var near = model.PenDuplicates([Typed(Kind.Carbs, t0), Typed(Kind.Rapid, t0), Typed(Kind.Long, t0)]);
        Assert.Equal(new[] { 2400, 600, 300 }.Select(ago => $"p{t0 - ago}"), near.Select(t => t.Id));
        // and what the pump gave, in the same question
        var all = AddTreatmentForm.TwiceQuestion(near, [(t0 - 90, 1), (t0 - 60, 3)], again: false, log: () => { });
        Assert.Equal("Already logged by the pen?", all.Title);
        static string At(long ago) => Clock.Time(DateTimeOffset.FromUnixTimeSeconds(t0 - ago));
        Assert.Equal(
        [
            $"{Here("8.5")}u rapid at {At(2400)}", $"2u rapid at {At(600)}", $"14u long-acting at {At(300)}",
            $"Your pump gave 1u at {At(90)}", $"Your pump gave 3u at {At(60)}", "Log what you typed too?",
        ], all.Text.Split('\n'));
        var spoken = all.Spoken!.Split('\n');
        Assert.Equal($"2 units rapid at {At(600)}", spoken[1]);
        Assert.Equal($"Your pump gave 1 unit at {At(90)}", spoken[3]);
        // one that came while the question was open: another question
        Assert.Equal(
            "Another dose was just logged", AddTreatmentForm.TwiceQuestion(near, [], again: true, log: () => { }).Title);
    }

    /// <summary>contracts/pens/scenarios.json <c>near</c>: the pens' entries a dose typed then could be. In the scenarios that
    /// ask it every dose the pen gives is an injection of its own; how doses become injections is the phone's.</summary>
    [Fact]
    public void ADoseTypedCouldBeAnyOfThePens()
    {
        var (day, asked) = (t0 - t0 % 86_400, 0);
        long At(string time) => day + (long)TimeSpan.Parse(time, CultureInfo.InvariantCulture).TotalSeconds;
        foreach (var scenario in Contracts.Object("pens/scenarios.json").Array("scenarios"))
        {
            var steps = scenario.Array("steps").ToList();
            if (!steps.Any(s => s.Has("near"))) continue;
            var pens = steps.SelectMany(s => s.Array("add")).Select(d => d.Element)
                .Select(d => Pen(At(d[0].GetString()!), a: d[1].GetDouble())).ToArray();
            foreach (var step in steps.Where(s => s.Has("near")))
            {
                var typed = Typed(Kind.FromRawValue(step.Child("near").String("k"))!.Value, At(step.Child("near").String("t")!));
                // "@1", a list of them, or null for none
                var want = step.String("is") is { } one ? [one] : step.Array("is").Select(x => x.Element.GetString()!).ToList();
                Assert.Equal(
                    want.Select(at => pens[int.Parse(at[1..], CultureInfo.InvariantCulture) - 1].Id),
                    Model(pens).PenDuplicates([typed]).Select(t => t.Id));
                asked++;
            }
        }
        Assert.True(asked >= 12, $"{asked} asked");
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
