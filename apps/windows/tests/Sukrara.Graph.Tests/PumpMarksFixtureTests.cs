// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The pump's marks on the treatment row against contracts/graph/pump/marks.json (every app runs the same
/// file): each alarm kind's icon and their rank, the status's entries (the ball pile, a meal's level), the alarms
/// drawn, carbs riding on a bolus, an entry's own words, and the icons' place on a plot.</summary>
public class PumpMarksFixtureTests
{
    static readonly Json Root = Contracts.Object("graph/pump/marks.json");
    const long Now = 1_800_000_000;

    static double? N(JsonElement e) => e.ValueKind == JsonValueKind.Number ? e.GetDouble() : null;
    static IEnumerable<JsonElement> Rows(Json j, string key) => j.Array(key).Select(x => x.Element);

    [Fact]
    public void IconsAndRank()
    {
        Assert.Equal(Root.Number("rideS"), PumpMarks.RideS);
        Assert.Equal(Root.Number("iconDp"), PumpMarks.IconDp);
        var icons = Root.Child("icons");
        Assert.Equal(AlarmKind.AllCases.Select(k => k.RawValue).Order(), icons.Keys.Order());
        foreach (var k in icons.Keys)
            Assert.Equal((k, icons.String(k)), (k, AlarmIcons.Of(AlarmKind.FromRawValue(k)!.Value)?.Raw()));
        Assert.Equal(
            Rows(Root, "rank").Select(x => x.GetString()),
            AlarmIcon.AllCases.OrderByDescending(i => i.Rank()).Select(i => i.Raw()));
    }

    [Fact]
    public void Entries()
    {
        foreach (var c in Root.Array("entries"))
        {
            PumpBolus? bolus = null;
            if (c["bolus"] != null)
            {
                var b = c.Child("bolus");
                bolus = new PumpBolus(
                    BolusPhase.FromRawValue(b.String("phase"))!.Value, Now + (long)b.Number("t")!.Value,
                    b.Number("delivered"), b.Number("programmed"), Estimated: b.Bool("estimated") ?? false,
                    Ended: BolusEnd.FromRawValue(b.String("ended")), Meal: MealSize.FromRawValue(b.String("meal")));
            }
            var boluses = Rows(c, "boluses").Select(r => new PumpBolusDetail(
                r[0].GetString()!, Now + r[1].GetInt64(), r[2].GetString(), Delivered: N(r[4]), Programmed: N(r[3]),
                Unconfirmed: r[5].ValueKind == JsonValueKind.True)).ToArray();
            var want = Rows(c, "expect").Select(e => $"{e[0].GetString()} {e[1].GetInt64()} {N(e[2])}");
            var got = PumpMarks.Entries(new PumpStatus(Now, Bolus: bolus), boluses)
                .Select(e => $"{e.Look.Raw()} {e.T - Now} {e.Units}");
            Assert.Equal((c.Name, string.Join(" | ", want)), (c.Name, string.Join(" | ", got)));
        }
    }

    static PumpAlarm Alarm(JsonElement e) =>
        new(AlarmKind.FromRawValue(e[0].GetString())!.Value, Now + e[1].GetInt64(), e[0].GetString());

    static ValueList<ChartAlarm> Icons(Json c, string key, long since) =>
        [.. Rows(c, key).Select(e => new ChartAlarm(since + e[0].GetInt64(), AlarmIcons.Of(e[1].GetString())!.Value))];

    [Fact]
    public void Alarms()
    {
        foreach (var c in Root.Array("alarms"))
        {
            var status = c["status"] is { } s ? Alarm(s) : null;
            Assert.Equal(
                (c.Name, Icons(c, "expect", Now)),
                (c.Name, PumpMarks.Alarms([.. Rows(c, "alarms").Select(Alarm)], status)));
        }
    }

    [Fact]
    public void Rides()
    {
        foreach (var c in Root.Array("rides"))
        {
            var marks = c.Array("marks").ToArray();
            var looks = marks.Where(o => o["look"] != null)
                .ToDictionary(o => o.String("id")!, o => MarkLooks.Of(o.String("look"))!.Value);
            var list = marks.Select(o =>
                new GraphMark(Now + o.Number("t")!.Value, o.String("k")!, 1, Id: o.String("id")!)).ToArray();
            Assert.Equal(
                (c.Name, string.Join(" ", Rows(c, "expect").Select(x => x.GetString()))),
                (c.Name, string.Join(" ", list.Where(m => PumpMarks.Rides(m, list, looks)).Select(m => m.Id))));
        }
    }

    [Fact]
    public void Text()
    {
        foreach (var c in Root.Array("text"))
        {
            var look = MarkLooks.Of(c.String("look"))!.Value;
            var m = new GraphMark(0, look.Kind(), c.Number("units") ?? 0, Id: "e");
            Assert.Equal(
                (look, c.String("expect")),
                (look, TreatmentMarks.Own(m, look, c.String("locale") == "es" ? CardWords.Es : CardWords.En)));
        }
    }

    [Fact]
    public void Place()
    {
        var plot = Root.Child("plot");
        double left = plot.Number("left")!.Value, right = plot.Number("right")!.Value;
        double from = plot.Number("from")!.Value, end = plot.Number("end")!.Value;
        double X(long t) => left + (t - from) / (end - from) * (right - left);
        var cases = Root.Array("place").ToArray();
        Assert.True(cases.Length >= 6);
        foreach (var c in cases)
        {
            var got = PumpMarks.Place(
                Icons(c, "alarms", 0), X, left, right, [.. Rows(c, "avoid").Select(x => X(x.GetInt64()))], 1);
            var want = Rows(c, "expect").ToArray();
            Assert.True(
                want.Length == got.Count && want.Zip(got, (w, g) =>
                    Math.Abs(w[0].GetDouble() - g.X) <= 0.5 && w[1].GetString() == g.Icon.Raw()).All(ok => ok),
                $"{c.Name}: {string.Join(" ", got)}");
        }
    }
}
