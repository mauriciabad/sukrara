// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>The catalogues of sensors, pens and pumps: the contracts', and nothing in the sensors' against what the app
/// knows of a sensor's life.</summary>
public class SensorCatalogTests
{
    [Fact]
    public void TheSensorsAreTheContracts()
    {
        var json = Contracts.Object("sensor/sensors.json");
        Assert.Equal(json.Strings("looks"), SensorLook.AllCases.Select(l => l.RawValue));
        Assert.Equal(json.Array("brands").Select(b => (b.Text("id"), b.Text("label"))), SensorCatalog.Brands);
        Assert.Equal(
            json.Array("sensors").Select(s => new CatalogSensor(
                s.Text("id"), s.Text("brand"), s.Text("name"), s.Int("days"), s.Enum<SensorLook>("look"),
                s.Enum<SensorSale>("status"), s.String("profile"), s.Strings("sources"))),
            SensorCatalog.Sensors);
        Assert.All(SensorCatalog.Sensors, s => Assert.Contains(SensorCatalog.Brands, b => b.Id == s.Brand));
    }

    [Fact]
    public void ThePensAreTheContracts()
    {
        var json = Contracts.Object("pens/pens.json");
        Assert.Equal(json.Strings("looks"), PenLook.AllCases.Select(l => l.RawValue));
        Assert.Equal(
            json.Array("pens").Select(
                p => new CatalogPen(p.Enum<PenLook>("look"), p.Text("model"), p.Text("name"), p.Text("color"))),
            PenCatalog.Pens);
        Assert.Equal(PenLook.Novopen6Blue, PenCatalog.Look("novopen-6-blue"));
        Assert.Equal(PenLook.Other, PenCatalog.Look(null));
    }

    [Fact]
    public void ThePumpsAreTheContracts()
    {
        var json = Contracts.Object("pump/pumps.json");
        Assert.Equal([.. json.Strings("looks"), .. json.Strings("setLooks")], PumpPicture.AllCases.Select(l => l.RawValue));
        Assert.Equal(json.Strings("setLooks"), PumpPicture.AllCases.Where(l => l.FromSet).Select(l => l.RawValue));
        Assert.Equal(
            json.Array("pumps").Select(p => new CatalogPump(
                p.Text("id"), p.Text("brand"), p.Text("name"), p.Enum<PumpPicture>("look"), p.Enum<SetStatus>("status"))),
            PumpCatalog.Pumps);
        Assert.Equal(PumpPicture.Other, PumpCatalog.Look("nobody's"));
    }

    /// <summary>What is on sale lasts a length the person can set, on every source it can come through, as <i>Lasts</i>
    /// offers it.</summary>
    [Fact]
    public void EveryLengthCanBeSet()
    {
        var check = new Check();
        foreach (var kind in SourceKind.AllCases)
        {
            if (kind.Wear?.Format is not { } format) continue;
            foreach (var s in SensorCatalog.Choices(kind.RawValue))
                check.Equal(s.Days!.Value * 1440.0, format.Coerce(s.Days.Value * 1440.0), $"{s.Id} through {kind}");
        }
        check.Done(atLeast: 50);
    }

    [Fact]
    public void AMakersSourceOffersItsOwnSensors()
    {
        Assert.Equal(
            ["instinct", "simplera-sync", "guardian-4", "guardian-3"],
            SensorCatalog.Choices("miniMed").Select(s => s.Id));
        Assert.All(SensorCatalog.Choices("libreLinkUp"), s => Assert.Equal("Abbott", s.Brand));
        var any = SensorCatalog.Choices("nightscout");
        Assert.Contains(any, s => s.Id == "dexcom-g7");
        Assert.DoesNotContain(any, s => s.Sale == SensorSale.Upcoming);
        Assert.Equal(SensorLook.Libre3, SensorCatalog.Of("libre-3")?.Look);
        Assert.Null(SensorCatalog.Of(""));
    }
}
