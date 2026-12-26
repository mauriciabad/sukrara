// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;
using Sukrara.Testing;
using static Sukrara.Graph.Tests.GraphFixtures;

namespace Sukrara.Graph.Tests;

/// <summary>THE spoken sentence (#25) against contracts/graph/spoken, in English and Spanish: the card's sentence
/// through <c>A11y.Card</c> and each slot's words through <c>A11y.Metric</c> / <c>A11y.Last</c>. The Mac's and
/// Android's SpokenFixtureTest(s) run the same files.</summary>
public class SpokenFixtureTests
{
    static readonly (string Language, CardWords Words)[] languages = [("en", CardWords.En), ("es", CardWords.Es)];

    [Fact]
    public void EveryCardCaseIsHere()
    {
        Assert.True(Cases("spoken/card.json").Count() >= 20);
        Assert.True(Cases("spoken/slots.json").Count() >= 10);
    }

    [Fact]
    public void TheCard() => Each("spoken/card.json", c =>
    {
        var r = c.Child("reading");
        var readings = new List<GraphReading>();
        var latest = r.Number("age") is { } age
            ? new GraphReading(Now - age, r.Number("sgv")!.Value, r.Number("rate")) : null;
        var h = c.Child("history");
        if (h.Number("hours") is { } hours)
            for (var i = (int)hours * 12; i > 0; i--)
                readings.Add(new GraphReading((latest?.T ?? Now) - i * 300, h.Number("sgv")!.Value));
        if (latest != null) readings.Add(latest);
        var s = c.Child("sensor");
        var sensor = s.Number("start") is { } start
            ? new SensorInfo(
                Now + start, Now + s.Number("end")!.Value, Now + start + 3600, SensorRenews.Of(s.String("renew")),
                EndedAt: Now + s.Number("said")) : null;
        var card = c.Child("card");
        var unit = c.String("unit") == "mmol" ? GlucoseUnit.Mmol : GlucoseUnit.Mgdl;
        var pump = c["pump"] is null ? null : PumpFixture.Card(c.Child("pump"), (long)Now);
        var style = new CardStyle
        {
            Graph = card.Number("graph") is { } window ? new GraphStyle { Window = window * 3600 } : null,
            Rings =
            [
                .. card.Array("rings").Select(x => new RingSpec(
                    x.Number("window")!.Value, TirRanges.Of(x.String("range")) ?? TirRange.InRange,
                    SlotKinds.Of(x.String("kind"))!.Value)),
            ],
            // no metrics named: by the pump, its active insulin alone
            ByPump = card["rings"] is null,
            Value = card.Bool("value") ?? true,
            Badge = card.Bool("badge") ?? true,
            Sensor = sensor,
            CountdownHours = (int?)card.Number("countdownHours") ?? SensorLife.DefaultCountdownHours,
            SensorTime = card.Bool("sensorTime") ?? false,
            Bands = new Bands(),
            MainLeft = card.String("side") == "left",
            TemporaryBefore = card.String("temporary") == "before",
            Unit = unit,
            Pump = pump,
        };
        var data = new CardData
        {
            Readings = readings.ToValueList(),
            Sensor = sensor,
            Alerts = new CardAlerts { Status = Status(c.String("status")) },
            Now = Now,
            Pump = pump,
        };
        // the reading's time as the clock writes it here
        var time = latest is null ? "" : Freshness.TimeText(latest.T, Now);
        foreach (var (language, words) in languages)
            Assert.Equal(
                c.Expect.String(language)?.Replace("{time}", time),
                A11y.Card(data, unit, CardSurface.WidgetCombined, style with { Words = words }, words));
    });

    [Fact]
    public void EachSlot() => Each("spoken/slots.json", c =>
    {
        const long now = (long)Now;
        foreach (var (language, words) in languages)
        {
            string got;
            if (c["shape"] != null)
            {
                var shape = c.Child("shape");
                var p = PumpFixture.Card(shape, now);
                var shown = shape.Array("shown").Select(x => OverrideKind.FromRawValue(x.Element.GetString())!.Value)
                    .ToValueSet();
                var face = PumpFace.Of(p, PumpShapeKind.Drop, now, new PumpScale().Tip(p.Usual), shown, words)!;
                got = A11y.PumpShape(face, p, now, words);
            }
            else if (c["state"] != null)
            {
                var p = PumpFixture.Card(c.Child("state"), now);
                got = A11y.PumpState(PumpSlots.Of(p, now, GlucoseUnit.Mgdl, words)[0], words);
            }
            else if (c.Child("slot") is var slot && slot.String("kind") is { } kind)
            {
                got = A11y.Metric(
                    SlotKinds.Of(kind)!.Value, TirRanges.Of(slot.String("range")) ?? TirRange.InRange,
                    slot.Number("window")!.Value, slot.String("text")!, words);
            }
            else
            {
                var with = c["with"] is null ? null : new LastTreatment.Companion(Mark(c.Child("with")), null);
                got = A11y.Last(new LastTreatment.Info(Mark(c.Child("last")), null, with), Now, words);
            }
            Assert.Equal(c.Expect.String(language), got);
        }
    });

    static GraphMark Mark(Json t) => new(Now - t.Number("age")!.Value, t.String("k")!, t.Number("a")!.Value);

    /// <summary><c>needed:low</c>, <c>taken:carbs:600</c>, <c>paused:high:never</c>, <c>muted:4800</c> (seconds from
    /// now) as the card's status.</summary>
    static AlertStatus Status(string? s)
    {
        static double End(string v) =>
            v == "never" ? AlertStatus.Never : Now + double.Parse(v, CultureInfo.InvariantCulture);
        static AlertStatus.Side Side(string v) => v == "low" ? AlertStatus.Side.Low : AlertStatus.Side.High;
        return s?.Split(':') switch
        {
            null => AlertStatus.None,
            ["needed", var side] => new AlertStatus.Needed(Side(side)),
            ["taken", "carbs", var end] =>
                new AlertStatus.Taken(AlertStatus.Side.Low, new GraphMark(Now - 600, "carbs", 30), End(end)),
            ["taken", var k, var end] =>
                new AlertStatus.Taken(AlertStatus.Side.High, new GraphMark(Now - 600, k, 3), End(end)),
            ["paused", var side, var end] => new AlertStatus.Paused(Side(side), End(end)),
            ["muted", var end] => new AlertStatus.Muted(End(end)),
            _ => throw new ArgumentException(s),
        };
    }
}
