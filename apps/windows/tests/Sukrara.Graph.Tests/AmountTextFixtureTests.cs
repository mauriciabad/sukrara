// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>A treatment's amount as every surface writes it (<c>TreatmentMarks.Amount</c> over <c>AmountText</c>)
/// against contracts/treatments/amounts.json (#216: a pump's 1.95u is never 2u), in English and Spanish; the Mac's and
/// Android's AmountTextFixtureTest(s) run the same file.</summary>
public class AmountTextFixtureTests
{
    [Fact]
    public void EveryAmountIsWrittenAsTheContractSays()
    {
        var cases = Contracts.Object("treatments/amounts.json").Array("cases").ToList();
        Assert.True(cases.Count >= 10);
        GraphFixtures.Each(cases, c =>
        {
            foreach (var lang in new[] { "en", "es" })
                Assert.Equal(
                    c.String(lang),
                    TreatmentMarks.Amount(c.String("k")!, c.Number("a")!.Value, CultureInfo.GetCultureInfo(lang)));
        });
    }
}
