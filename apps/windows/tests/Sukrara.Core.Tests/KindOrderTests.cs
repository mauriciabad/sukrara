// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>contracts/treatments/kind-order.json.</summary>
public class KindOrderTests
{
    static readonly Json root = Contracts.Object("treatments/kind-order.json");

    static IEnumerable<Treatment.Kind> Kinds(Json j, string key) =>
        j.Strings(key).Select(k => Treatment.Kind.FromRawValue(k)!.Value);

    [Fact]
    public void TheConstantsAreTheContracts()
    {
        Assert.Equal(Kinds(root, "usual"), KindOrder.Usual);
        Assert.Equal(root.Strings("carbs_alerts").ToValueSet(), KindOrder.CarbsAlerts);
        Assert.Equal(root.Long("pen_s"), KindOrder.PenS);
    }

    [Fact]
    public void EveryCase()
    {
        const long now = 1_794_823_776;
        var check = new Check();
        foreach (var c in root.Array("cases"))
        {
            var pen = c.Object("pen") is { } p ? new PenReadAt(p.Enum<Treatment.Kind>("k"), now - p.Long("ago_s")!.Value) : null;
            var facts = new KindFacts(
                c.Int("reading"), c.Number("lowBelow")!.Value, [.. c.Strings("ringing")], pen, c.Bool("pump") ?? false);
            var want = Kinds(c, "order").ToList();
            check.Same(want, KindOrder.Of(facts, now), c.Name);
            check.Equal(want[0], KindOrder.Focus(facts, now), c.Name);
        }
        check.Done(atLeast: 20);
    }
}
