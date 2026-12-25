// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App.Tests;

/// <summary>The infusion sets' words and drawings, and what <i>My infusion sets</i> does to the one she wears (#315).
/// </summary>
public class SetPicturesTests
{
    [Fact]
    public void EverySetHasItsDrawing()
    {
        Assert.All(SetCatalog.Sets, s => Assert.NotNull(SetTypeLook.Picture(s.Id, [])));
        Assert.All(SetCatalog.CustomLooks, look => Assert.NotNull(SetTypeLook.PictureOf(look)));
        Assert.Null(SetTypeLook.Picture("set3", []));
    }

    [Fact]
    public void ASetThisPCCantNameKeepsItsDays()
    {
        MySet[] hers = [new("own-1a2b3c4d", 4, "The blue one", "grip")];
        static Treatment Entry(string? id, int? days) =>
            new(Treatment.Kind.Site, 0, 0, 0, Treatment.Origin.Mac, St: id, Sd: days);
        Assert.Equal("Set changed · Extended, 7 days", SetTypeLook.Entry(Entry("minimed-extended", 7), []));
        Assert.Equal("Set changed · The blue one, 4 days", SetTypeLook.Entry(Entry(hers[0].Id, 4), hers));
        Assert.Equal("Set changed · 4 days", SetTypeLook.Entry(Entry(hers[0].Id, 4), []));
        Assert.Equal("Set changed · 7 days", SetTypeLook.Entry(Entry("extended", 7), []));
        Assert.Equal("Set changed", SetTypeLook.Entry(Entry(null, null), []));
        Assert.Equal("Infusion set", SetTypeLook.Name(hers[0].Id, []));
    }

    /// <summary>One custom set: her own name and drawing for it on the Pump page, the card and the Treatments list,
    /// never <i>Infusion set</i> and the plain mark. (A PC reminds of no set: the phone does.)</summary>
    [Fact]
    public void ACustomSetIsHersEverywhere()
    {
        var blue = new MySet("own-1a2b3c4d", 4, "The blue one", "pod");
        var parameters = new PumpParams { Zone = TimeZoneInfo.Utc, Sets = new SetConfig([blue]) };
        const long now = 1_765_900_000, start = now - 2 * 86_400;
        var pump = new PumpState { Status = new PumpStatus(now) { Model = "minimed_780g" } };
        SiteEntry[] sites = [new(start, blue.Id, 4)];
        // the Pump page
        var worn = PumpCard.Site(pump, now, parameters, sites);
        Assert.Equal(4, worn?.LifeDays);
        Assert.Equal("The blue one", SetTypeLook.Name(worn?.Type, parameters.Sets.Sets));
        Assert.NotNull(SetTypeLook.Picture(worn?.Type, parameters.Sets.Sets));
        // the card: a pod's badge, as she drew it
        var badge = PumpCard.PartsOf(pump, now, parameters, sites: sites).First(p => p.Kind == PartKind.Site);
        Assert.Equal(SiteLook.Pod, badge.Look);
        // the Treatments list
        var entry = new Treatment(Treatment.Kind.Site, 0, start, 0, Treatment.Origin.Mac, St: blue.Id, Sd: 4);
        Assert.Equal("Set changed · The blue one, 4 days", TreatmentsView.Title(entry, [blue]));
    }
}
