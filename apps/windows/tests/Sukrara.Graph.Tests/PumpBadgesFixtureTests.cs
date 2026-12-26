// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The badge stack against contracts/graph/pump/badges.json (every app runs the same file): parts → items,
/// their order, texts (English and Spanish), colours, fills and spoken words; and the dent's cases of
/// contracts/graph/place/place.json.</summary>
public class PumpBadgesFixtureTests
{
    static PumpCard.Part Part(Json o) => new(
        PartKind.FromRawValue(o.String("kind"))!.Value, SiteLook.FromRawValue(o.String("look")), (int?)o.Number("days"),
        o.Number("units"), o.Number("atLeast"), o.Number("pct"), o.Bool("charging") ?? false, (long?)o.Number("leftS"),
        CareLevel.FromRawValue(o.String("alarm")));

    static IReadOnlyList<PumpBadges.Item> Items(Json c, CardWords w)
    {
        var format = BadgeFormats.Stored(c.String("format") ?? "both");
        var all = PumpBadges.Items(c.Array("parts").Select(Part), w, format, format);
        return c.Number("room") is { } room ? PumpBadges.Pick(all, (int)room) : all;
    }

    [Fact]
    public void Badges()
    {
        var cases = Contracts.Cases("graph/pump/badges.json").ToArray();
        Assert.NotEmpty(cases);
        Assert.Multiple([.. cases.Select(c => (Action)(() => Check(c)))]);
    }

    static void Check(Json c)
    {
        var e = c.Expect;
        IReadOnlyList<PumpBadges.Item> en = Items(c, CardWords.En), es = Items(c, CardWords.Es);
        static string All(string name, IEnumerable<string?> parts) => $"{name}: {string.Join(" | ", parts)}";
        static IEnumerable<string?> Texts(Json j, string key) => j.Array(key).Select(x => x.Element.GetString());
        Assert.Equal(
            All(c.Name, e.Array("items").Select(w =>
                $"{w.String("kind")} {w.String("icon")} {w.String("text")} {w.String("level")} {w.Bool("charging")}")),
            All(c.Name, en.Select(i =>
                $"{i.Kind.RawValue} {i.Icon.RawValue} {i.Text} {i.Level.RawValue} {i.Charging}")));
        foreach (var (w, i) in e.Array("items").Zip(en))
            Assert.True(Math.Abs((w.Number("fill") ?? -1) - i.Fill) <= 0.01, $"{c.Name} {i.Text}: fill {i.Fill}");
        Assert.Equal(All(c.Name, Texts(e, "es")), All(c.Name, es.Select(i => i.Text)));
        var spoken = e.Child("spoken");
        Assert.Equal(All(c.Name, Texts(spoken, "en")), All(c.Name, en.Select(i => i.Spoken)));
        Assert.Equal(All(c.Name, Texts(spoken, "es")), All(c.Name, es.Select(i => i.Spoken)));
    }

    /// <summary>place.json <c>dent</c>: the rows the bottom part holds, their tops, and where each dented layer starts
    /// again.</summary>
    [Fact]
    public void Dent()
    {
        var cases = Contracts.Object("graph/place/place.json").Array("dent").ToArray();
        Assert.True(cases.Length >= 6);
        static string R(double? v) =>
            v is { } x ? (Num.Rounded(x * 10) / 10).ToString("0.0", CultureInfo.InvariantCulture) : "null";
        static double? Value(Json j) => j.Element.ValueKind == JsonValueKind.Number ? j.Element.GetDouble() : null;
        Assert.Multiple([.. cases.Select(c => (Action)(() =>
        {
            var h = c.Child("chart").Number("h") ?? 0;
            var ts = GlucoseGraph.TextScale(c.Number("fontScale") ?? 1);
            var band = PumpArea.Fits(h, 1, ts);
            var dent = PumpDent.Of(
                Items(c, CardWords.En), 0, h, c.Number("lane1") ?? 0, band ? PumpArea.Strip.Both : null,
                c.String("sensor"), 1, ts);
            var e = c.Expect;
            var rows = e.Array("rows").Select(r => r.Element).ToArray();
            Assert.Equal(
                $"{c.Name}: {e.Bool("band")} {(int?)e.Number("room")} "
                + string.Join(" ", rows.Select(r => $"[{r[0].GetString()} {R(r[1].GetDouble())}]"))
                + " x " + string.Join(" ", e.Array("x").Select(x => R(Value(x)))),
                $"{c.Name}: {band} {dent.Room} "
                + string.Join(" ", dent.Rows.Select(r => $"[{r.Item.Text} {R(r.Y)}]"))
                + $" x {R(dent.BandX)} {R(dent.LaneX)} {R(dent.HourX)}");
        }))]);
    }

    /// <summary><c>PumpCard.PartsOf</c> from the hub's state: the site's days, insulin's time from a pod's own life
    /// counted from the status's time, the battery's drop since the part's start, the pump's own alarms as
    /// levels.</summary>
    [Fact]
    public void PartsFromTheHub()
    {
        const long t = 1_800_000_000, now = t + 3600;
        var s = new PumpState
        {
            Status = new PumpStatus(
                t, Insulin: new PumpInsulin(112, T: t), Battery: new PumpBattery(80, t, false),
                Controller: new PumpBattery(46, T: t)),
            Parts =
            [
                new PumpPart(PartKind.Site, t - 86_400, SiteLook.Pod, LifeDays: 3),
                new PumpPart(PartKind.Battery, Start: t - 5 * 86_400),
            ],
            Alarms =
            [
                new PumpAlarm(AlarmKind.InsulinLow, T: t - 60),
                new PumpAlarm(AlarmKind.BatteryLow, T: t - 600, Cleared: t - 300),
            ],
        };
        var p = PumpCard.PartsOf(s, now, new PumpParams { Zone = TimeZoneInfo.Utc });
        Assert.Equal([PartKind.Site, PartKind.Insulin, PartKind.Battery, PartKind.Controller], p.Select(x => x.Kind));
        Assert.Equal((SiteLook.Pod, 2, (CareLevel?)null), (p[0].Look, p[0].Days, p[0].Alarm));
        Assert.Equal((112.0, 2L * 86_400 - 3600, CareLevel.Warning), (p[1].Units, p[1].LeftS, p[1].Alarm));
        Assert.InRange(p[2].LeftS!.Value, 1_728_000 - 3600 - 60, 1_728_000 - 3600 + 60);
        Assert.Null(p[2].Alarm);
        Assert.Equal(46, p[3].Pct);
    }

    /// <summary>A <i>Set changed</i> entry (this PC's, or the phone's synced over the link) resets the site badge's
    /// clock; a deleted one gives it back; a reservoir alone never moves it (S3).</summary>
    [Fact]
    public void ASetChangedEntryResetsTheSite()
    {
        const long t = 1_800_000_000, now = t + 3600;
        var s = new PumpState
        {
            Status = new PumpStatus(t, "minimed_780g", Insulin: new PumpInsulin(112, T: t)),
            Parts =
            [
                new PumpPart(PartKind.Site, t - 4 * 86_400, SiteLook.Set, By: PartBy.Pump),
                new PumpPart(PartKind.Insulin, Start: t - 600, By: PartBy.Pump),
            ],
        };
        var set = new SetConfig([new MySet("minimed-mio-advance", 3)]);
        var p = new PumpParams { Zone = TimeZoneInfo.Utc, Sets = set };
        var before = PumpCard.PartsOf(s, now, p)[0];
        Assert.Equal(PartKind.Site, before.Kind);
        Assert.True(before.Days < 0);
        var synced = new SiteEntry(now - 60, "minimed-extended", 7);
        Assert.Equal(7, PumpCard.PartsOf(s, now, p, sites: [synced])[0].Days);
        Assert.Equal(before.Days, PumpCard.PartsOf(s, now, p, sites: [synced with { Deleted = true }])[0].Days);
    }

    /// <summary>A set only the pump reported has the wearer's own days here too: the part comes with them, and this
    /// PC's own list says nothing about someone else's set.</summary>
    [Fact]
    public void ASetThroughSukraraHasTheWearersDays()
    {
        const long t = 1_800_000_000;
        var s = new PumpState
        {
            Status = new PumpStatus(t, "minimed_780g"),
            Parts = [new PumpPart(PartKind.Site, Start: t - 2 * 86_400, By: PartBy.Pump)],
        };
        var hers = new PumpParams
        {
            DayStartMin = 0,
            Zone = TimeZoneInfo.Utc,
            Sets = new SetConfig([new MySet("own-1a2b3c4d", 4, "The blue one", "grip")]),
        };
        Assert.Equal(2, PumpCard.PartsOf(s, t, hers)[0].Days);
        s = s with
        {
            Parts = [.. PumpSets.Told(s.Parts, [], t, hers.Sets)],
            Source = new PumpSourceInfo(
                "sukrara", "minimed_780g", PumpAlgorithm.Pump, PumpDayScene.DoseOnly, PumpRank.Sukrara, EveryS: 300,
                DelayS: 0),
        };
        var mine = hers with { Sets = new SetConfig([new MySet("own-1a2b3c4d", 9, "Mine", "pod")]) };
        Assert.Equal(2, PumpCard.PartsOf(s, t, mine)[0].Days);
    }
}
