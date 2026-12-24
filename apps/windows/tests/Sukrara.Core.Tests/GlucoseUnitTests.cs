// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary><c>GlucoseUnit</c> against <c>contracts/settings/units.json</c>: the factor, values and rates as written,
/// typed values back to stored mg/dL, and every mmol/L variant of the settings schema (every value of its grid comes
/// back unchanged).</summary>
public class GlucoseUnitTests
{
    static readonly Json root = Contracts.Object("settings/units.json");

    static GlucoseUnit Unit(System.Text.Json.JsonElement e) => GlucoseUnit.FromRawValue(e.Str)!.Value;
    static CultureInfo Locale(System.Text.Json.JsonElement e) => CultureInfo.GetCultureInfo(e.Str!);

    [Fact]
    public void TheFactorIsTheContracts() => Assert.Equal(root.Number("factor"), GlucoseUnit.MgdlPerMmol);

    [Fact]
    public void ValuesAndRatesAreWrittenAsTheContractSays()
    {
        var check = new Check();
        foreach (var c in root.Array("value").Select(c => c.Items))
            check.Equal(c[3].Str, Unit(c[1]).Format(c[0].GetInt32(), Locale(c[2])), $"{c[0]} {c[1]} {c[2]}");
        foreach (var c in root.Array("rate").Select(c => c.Items))
            check.Equal(c[3].Str, Unit(c[1]).RateText(c[0].GetDouble(), Locale(c[2])), $"rate {c[0]} {c[1]} {c[2]}");
        check.Done(atLeast: 20);
    }

    [Fact]
    public void TypedMmolBecomesTheStoredMgdlOnTheStep()
    {
        var check = new Check();
        foreach (var c in root.Array("input").Select(c => c.Items))
            check.Near(c[2].Num, GlucoseUnit.Mmol.Stored(c[0].GetDouble(), c[1].GetDouble()), $"{c[0]}", 1e-9);
        check.Done();
    }

    [Fact]
    public void TheSymbolsAreTheContracts()
    {
        foreach (var u in GlucoseUnit.AllCases)
            Assert.Equal([u.Symbol, u.RateSymbol], root.Child("symbol").Strings(u.RawValue));
    }

    /// <summary>Every glucose format has its mmol/L variant, and every value of it is stored as a valid value and shown
    /// back. </summary>
    [Fact]
    public void EveryMmolVariantComesBackUnchanged()
    {
        var check = new Check();
        var glucose = SettingsSpec.Numbers.Values.Where(f => f.Unit.StartsWith("mg/dL", StringComparison.Ordinal)).ToList();
        Assert.True(glucose.Count >= 10);
        foreach (var f in glucose)
        {
            var m = Assert.IsType<NumberSpec>(f.Mmol);
            var steps = Num.Int((m.Max - m.Min) / m.Step);
            foreach (var x in Enumerable.Range(0, steps + 1).Select(k => m.Min + k * m.Step).Concat(m.Presets))
            {
                var stored = f.Stored(x, GlucoseUnit.Mmol);
                check.True(f.Valid(stored), $"{f.Id}: {x} mmol/L → {stored}");
                check.Near(x, f.Shown(stored, GlucoseUnit.Mmol), $"{f.Id}: {x} mmol/L → {stored}", 1e-9);
                check.True(m.Valid(f.Shown(stored, GlucoseUnit.Mmol)), $"{f.Id}: {x} is on the variant's grid");
            }
            check.Near(m.Default, f.Shown(f.Default, GlucoseUnit.Mmol), $"{f.Id}: the variant's default", 1e-9);
            check.Equal(f, f.InUnit(GlucoseUnit.Mgdl), f.Id);
            check.Equal(f.Default, f.Stored(f.Default, GlucoseUnit.Mgdl), f.Id);
        }
        check.Done();
    }
}
