// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// From contracts/sensor/sensors.json, checked against it by the tests: tools/looks/gen.py writes only the Mac's and Android's for now.
namespace Sukrara.Core;

/// <summary>The drawing of a glucose sensor (SensorLooks/&lt;RawValue&gt;.svg). <c>Other</c> = no maker's, for a sensor the
/// source doesn't name: never a guess.</summary>
public enum SensorLook
{
    [Raw("libre-2")] Libre2,
    [Raw("libre-3")] Libre3,
    [Raw("dexcom-g7")] DexcomG7,
    [Raw("dexcom-g6")] DexcomG6,
    Guardian,
    Simplera,
    Smartguide,
    Linx,
    Eversense,
    Ican,
    [Raw("nano-cgm")] NanoCgm,
    Gs1,
    Gs3,
    [Raw("caresens-air")] CaresensAir,
    Ottai,
    Syai,
    Other,
}

/// <summary><c>Current</c>, no longer made (<c>Ended</c>: found by search only), or not on sale yet (<c>Upcoming</c>: never
/// offered).</summary>
public enum SensorSale { Current, Ended, Upcoming }

/// <summary>A sensor a person can say they wear (contracts/sensor/sensors.json): its name (a brand name, not translated),
/// how many days one lasts (null = not known), its drawing, the family Android reads itself (<c>Profile</c>) and the sources
/// that read only their maker's sensors and bring this one (<c>SourceKind</c> raw values).</summary>
public sealed record CatalogSensor(
    string Id, string Brand, string Name, int? Days, SensorLook Look, SensorSale Sale, string? Profile,
    ValueList<string> Sources);

/// <summary>THE sensors, by brand in the order the list shows them.</summary>
public static class SensorCatalog
{
    /// <summary>A brand's id (<c>CatalogSensor.Brand</c>) and its name.</summary>
    public static readonly ValueList<(string Id, string Name)> Brands =
    [
        ("Abbott", "Abbott"),
        ("Dexcom", "Dexcom"),
        ("MiniMed", "MiniMed (Medtronic)"),
        ("Roche", "Accu-Chek (Roche)"),
        ("MicroTech", "MicroTech"),
        ("Senseonics", "Senseonics"),
        ("Sinocare", "Sinocare / Menarini"),
        ("Medtrum", "Medtrum"),
        ("Sibionics", "Sibionics"),
        ("iSENS", "i-SENS"),
        ("Ottai", "Ottai"),
        ("Syai", "Syai"),
    ];

    public static readonly ValueList<CatalogSensor> Sensors =
    [
        new("libre-3-plus", "Abbott", "FreeStyle Libre 3 Plus", 15, SensorLook.Libre3, SensorSale.Current, "libre3", ["libreLinkUp"]),
        new("libre-3", "Abbott", "FreeStyle Libre 3", 14, SensorLook.Libre3, SensorSale.Current, "libre3", ["libreLinkUp"]),
        new("libre-2-plus", "Abbott", "FreeStyle Libre 2 Plus", 15, SensorLook.Libre2, SensorSale.Current, null, ["libreLinkUp"]),
        new("libre-2", "Abbott", "FreeStyle Libre 2", 14, SensorLook.Libre2, SensorSale.Current, null, ["libreLinkUp"]),
        new("lingo", "Abbott", "Lingo", 14, SensorLook.Libre2, SensorSale.Current, null, []),
        new("dexcom-g7", "Dexcom", "Dexcom G7", 10, SensorLook.DexcomG7, SensorSale.Current, "dexcom-g7", ["dexcomApp", "dexcomShare"]),
        new("dexcom-one-plus", "Dexcom", "Dexcom ONE+", 10, SensorLook.DexcomG7, SensorSale.Current, "dexcom-g7", ["dexcomApp", "dexcomShare"]),
        new("dexcom-g7-15", "Dexcom", "Dexcom G7 15 Day", 15, SensorLook.DexcomG7, SensorSale.Current, "dexcom-g7-15", ["dexcomApp", "dexcomShare"]),
        new("stelo", "Dexcom", "Stelo", 15, SensorLook.DexcomG7, SensorSale.Current, "dexcom-g7-15", []),
        new("dexcom-g6", "Dexcom", "Dexcom G6", 10, SensorLook.DexcomG6, SensorSale.Ended, "dexcom-g6", ["dexcomApp", "dexcomShare"]),
        new("dexcom-one", "Dexcom", "Dexcom ONE", 10, SensorLook.DexcomG6, SensorSale.Ended, "dexcom-g6", []),
        new("instinct", "MiniMed", "Instinct", 15, SensorLook.Libre3, SensorSale.Current, null, ["miniMed"]),
        new("instinct-go", "MiniMed", "Instinct Go", 15, SensorLook.Libre3, SensorSale.Current, null, []),
        new("simplera-sync", "MiniMed", "Simplera Sync", 7, SensorLook.Simplera, SensorSale.Current, null, ["miniMed"]),
        new("simplera", "MiniMed", "Simplera", 7, SensorLook.Simplera, SensorSale.Current, null, []),
        new("guardian-4", "MiniMed", "Guardian 4", 7, SensorLook.Guardian, SensorSale.Current, null, ["miniMed"]),
        new("guardian-3", "MiniMed", "Guardian Sensor 3", 7, SensorLook.Guardian, SensorSale.Ended, null, ["miniMed"]),
        new("smartguide", "Roche", "Accu-Chek SmartGuide", 14, SensorLook.Smartguide, SensorSale.Current, "accu-chek-smartguide", []),
        new("linx", "MicroTech", "LinX", 15, SensorLook.Linx, SensorSale.Current, "aidex-x", []),
        new("aidex-x", "MicroTech", "Aidex X, GlucoRx Aidex X, LumiFlex, Wellion", 15, SensorLook.Linx, SensorSale.Current, "aidex-x", []),
        new("eversense-365", "Senseonics", "Eversense 365", 365, SensorLook.Eversense, SensorSale.Current, null, []),
        new("eversense-e3", "Senseonics", "Eversense E3", 180, SensorLook.Eversense, SensorSale.Current, null, []),
        new("glucomen-ican", "Sinocare", "GlucoMen iCan", 15, SensorLook.Ican, SensorSale.Current, null, []),
        new("ican-i3", "Sinocare", "iCan i3", 15, SensorLook.Ican, SensorSale.Current, null, []),
        new("nano-cgm", "Medtrum", "TouchCare Nano CGM", 14, SensorLook.NanoCgm, SensorSale.Current, null, []),
        new("gs1", "Sibionics", "Sibionics GS1", 14, SensorLook.Gs1, SensorSale.Current, null, []),
        new("gs3", "Sibionics", "Sibionics GS3", 14, SensorLook.Gs3, SensorSale.Current, null, []),
        new("caresens-air", "iSENS", "CareSens Air", 15, SensorLook.CaresensAir, SensorSale.Current, null, []),
        new("ottai", "Ottai", "Ottai", 14, SensorLook.Ottai, SensorSale.Current, null, []),
        new("syai-tag", "Syai", "Syai Tag", 14, SensorLook.Syai, SensorSale.Current, null, []),
        new("linx-s1", "MicroTech", "LinX S1", 15, SensorLook.Other, SensorSale.Upcoming, null, []),
        new("medtrum-s10", "Medtrum", "Medtrum S10", 14, SensorLook.Other, SensorSale.Upcoming, null, []),
        new("libre-duo", "Abbott", "Libre Duo", null, SensorLook.Other, SensorSale.Upcoming, null, []),
        new("caresens-air-2", "iSENS", "CareSens Air 2", 18, SensorLook.Other, SensorSale.Upcoming, null, []),
        new("dexcom-g8", "Dexcom", "Dexcom G8", null, SensorLook.Other, SensorSale.Upcoming, null, []),
    ];

    public static CatalogSensor? Of(string? id) => Sensors.FirstOrDefault(s => s.Id == id);

    /// <summary>What a person reading through <paramref name="source"/> can wear: its maker's sensors only, or any; never
    /// one not on sale yet.</summary>
    public static ValueList<CatalogSensor> Choices(string source)
    {
        var sold = Sensors.Where(s => s.Sale != SensorSale.Upcoming).ToValueList();
        var own = sold.Where(s => s.Sources.Contains(source)).ToValueList();
        return own.Count == 0 ? sold : own;
    }
}
