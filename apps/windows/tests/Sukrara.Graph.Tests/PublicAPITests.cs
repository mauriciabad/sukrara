// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Nodes;
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>The entry points every Windows surface uses.</summary>
public class PublicAPITests
{
    const double Now = GraphFixtures.Now;
    static readonly GraphReading reading = new(Now - 60, 112, -1.2);

    static CardData Data(params GraphReading[] readings) => new() { Readings = [.. readings], Now = Now };

    static WidgetSnapshot Snapshot(CardData data, GraphConfig? config = null, NoDataReason? reason = null) => new()
    {
        WrittenAt = Now,
        Data = data,
        Config = config ?? new GraphConfig(),
        Unit = GlucoseUnit.Mmol,
        Reason = reason,
    };

    [Fact]
    public void WidgetSnapshotRoundTripsAndRejectsOtherVersions()
    {
        var data = Data(reading) with
        {
            Marks = [new GraphMark(Now - 600, "rapid", 4.5, Id: "i1")],
            Sensor = new SensorInfo(Now - 86400, Now + 13 * 86400, Now - 82800),
            Alerts = new CardAlerts(
                new AlertStatus.Paused(AlertStatus.Side.High, AlertStatus.Never),
                muteEnds: new Dictionary<string, double> { ["i1"] = Now + 3000 }.ToValueMap()),
            Pause = new CardPause(null),
        };
        var config = new GraphConfig
        {
            Bands = new Bands(High: 200),
            Slots = [RingSpec.Insulin, new(7 * 86400), new(14 * 86400, Kind: SlotKind.Gmi)],
            Marks = MarkShow.All,
            Pump = new PumpLook
            {
                ModeNames = new Dictionary<OverrideKind, string> { [OverrideKind.Less] = "Gym" }.ToValueMap(),
            },
        };
        var snap = Snapshot(data, config);
        var json = snap.Encoded();
        Assert.Equal(snap, WidgetSnapshot.Decode(json));
        // with everything a pump card and the counted metrics carry
        var pump = ExampleCard.Data(
            new ExampleCard.Picture.Card(true, ExampleCard.Moment.Suspended), new(3600, 900), CardWords.En);
        pump = pump with { Readings = [reading], Slots = SlotNumbers.Of([reading], Now, [config]) };
        Assert.Equal(Snapshot(pump), WidgetSnapshot.Decode(Snapshot(pump).Encoded()));

        var other = JsonNode.Parse(json)!;
        other["v"] = WidgetSnapshot.Version + 1;
        Assert.Null(WidgetSnapshot.Decode(other.ToJsonString()));
        Assert.Null(WidgetSnapshot.Decode("{}"));
        Assert.Null(WidgetSnapshot.Decode("not json"));
    }

    /// <summary>The no-data reason reaches the widget as the app decided it (#72), every kind with its
    /// payload.</summary>
    [Fact]
    public void WidgetSnapshotCarriesTheNoDataReason()
    {
        NoDataReason?[] reasons =
        [
            null, new NoDataReason.NotFollowing(), new NoDataReason.WaitingApproval(),
            new NoDataReason.Juggluco(new NoDataReason.JugglucoWait.Unreachable("192.168.1.23")),
            new NoDataReason.Juggluco(new NoDataReason.JugglucoWait.NotHomeNetwork("example.com")),
            new NoDataReason.Nightscout(new NoDataReason.NightscoutWait.Silent(Now - 3000)),
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Maintenance(null)),
            new NoDataReason.UpdateToFollow(ThisApp: true), new NoDataReason.ClockBehind(12),
        ];
        foreach (var reason in reasons)
            Assert.Equal(reason, WidgetSnapshot.Decode(Snapshot(Data(), reason: reason).Encoded())?.Reason);
    }

    [Fact]
    public void FaceIsInTheUsersUnit()
    {
        string? Text(CardData data, GlucoseUnit unit) => GlucoseCard.Face(data, unit, CardSurface.Test).Text;
        Assert.Equal("112", Text(Data(reading), GlucoseUnit.Mgdl));
        Assert.Equal(6.2.ToString("F1"), Text(Data(reading), GlucoseUnit.Mmol));
        Assert.Null(Text(Data(), GlucoseUnit.Mgdl));
    }

    /// <summary>A past reading (the Treatments window's glucose then) as the card writes and says it (#207).</summary>
    [Fact]
    public void APastReadingIsWrittenAndSpokenLikeTheCards()
    {
        Assert.Equal("142", Freshness.ValueText(142, GlucoseUnit.Mgdl));
        Assert.Equal(GlucoseUnit.Mmol.CardText(112), Freshness.ValueText(112, GlucoseUnit.Mmol));
        Assert.Equal("LO", Freshness.ValueText(39, GlucoseUnit.Mgdl));
        Assert.Equal("HI", Freshness.ValueText(401, GlucoseUnit.Mmol));
        Assert.Equal(
            "142 milligrams per decilitre, rising",
            GlucoseCard.SpokenReading(142, band: 1, GlucoseUnit.Mgdl, CardWords.En));
        Assert.Equal(
            "90 milligrams per decilitre, trend unknown",
            GlucoseCard.SpokenReading(90, band: null, GlucoseUnit.Mgdl, CardWords.En));
        foreach (var kind in new[] { "rapid", "long", "carbs", "note" })
        {
            using var badge = GlucoseCard.TreatmentBadge(kind, 22, dark: false);
            Assert.Equal((44, 44), (badge.Width, badge.Height));
            // the mark, opaque, on its faint circle
            Assert.Equal((kind, 255), (kind, badge.MaxAlpha()));
        }
    }

    /// <summary>The value widget's sentence (no chart), with the default settings unless <paramref name="config"/> says
    /// otherwise.</summary>
    static string Spoken(
        CardData data, CardSurface surface = CardSurface.WidgetValue, GraphConfig? config = null,
        CardWords? words = null) =>
        GlucoseCard.AccessibilityLabel(
            data, GlucoseUnit.Mgdl, surface, config ?? new GraphConfig(), words: words ?? CardWords.En);

    /// <summary>The public entry point says THE sentence (contracts/graph/spoken, <c>SpokenFixtureTests</c>) with each
    /// surface's own parts: the value surfaces their slots, the chart surfaces their summary, a text place the value
    /// only. </summary>
    [Fact]
    public void EverySurfaceSaysTheSameGlucoseSentence()
    {
        // every 5 min: the newest 9 h in range, the 3 h before high
        var data = Data(
            [.. Enumerable.Range(0, 144).Select(i => new GraphReading(Now - i * 300, i < 108 ? 120 : 200, 0))]);
        const string glucose = "120 milligrams per decilitre, steady, in range, just now";
        Assert.Equal(glucose, Spoken(data, CardSurface.MenubarTitle));
        foreach (var s in new[] { CardSurface.MenubarCard, CardSurface.WidgetValue, CardSurface.WidgetCombined })
            Assert.StartsWith(glucose + ". ", Spoken(data, s));
        // the default slots: the day's ring (the 7-day one has too little data), then the chart's summary
        Assert.Equal(glucose + ". 75% in range over 1 day", Spoken(data));
        Assert.EndsWith(
            ". 75% in range over 1 day. Last 12 hours: 75% in range, 0% below, 25% above",
            Spoken(data, CardSurface.WidgetCombined));
        Assert.EndsWith(
            "Last 6 hours: 100% in range, 0% below, 0% above",
            Spoken(data, CardSurface.MenubarCard, new GraphConfig { Hours = 6 }));
        // the graph widget shows no value: its data's time (as its pill, at every age), then the summary
        Assert.StartsWith("Glucose: last reading ", Spoken(data, CardSurface.WidgetGraph));
        Assert.Contains(". Last 12 hours: ", Spoken(data, CardSurface.WidgetGraph));
        Assert.Equal("Glucose: no readings yet", Spoken(Data(), CardSurface.MenubarTitle));
    }

    /// <summary>Never by colour alone: the range follows the user's bounds (UX review F6).</summary>
    [Fact]
    public void TheSpokenRangeFollowsTheSettings()
    {
        var data = Data(new GraphReading(Now - 60, 200, 0));
        Assert.Contains(", high, ", Spoken(data, CardSurface.MenubarTitle));
        Assert.Contains(", in range, ", Spoken(data, CardSurface.MenubarTitle, new GraphConfig { Bands = new Bands(High: 220) }));
    }

    [Fact]
    public void SpokenInSpanish()
    {
        var low = Data(new GraphReading(Now - 120, 64, -2.5)) with
        {
            Alerts = new CardAlerts(new AlertStatus.Needed(AlertStatus.Side.Low)),
        };
        Assert.Equal(
            "64 miligramos por decilitro, bajando rápido, baja, hace 2 min. Come hidratos",
            Spoken(low, CardSurface.MenubarTitle, words: CardWords.Es));
    }

    [Fact]
    public void EveryCardSurfaceRendersABitmap()
    {
        foreach (var s in CardSurface.AllCases.Where(s => !s.Glyph()))
        {
            using var image = GlucoseCard.Image(
                s, new Size(332, 138), new GraphConfig(), Data(reading), GlucoseUnit.Mmol, dark: true);
            Assert.Equal((s, 664), (s, image.Width));
            Assert.NotNull(image.Ink(4));
        }
    }
}
