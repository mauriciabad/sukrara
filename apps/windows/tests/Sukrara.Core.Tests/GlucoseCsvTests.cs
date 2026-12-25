// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Testing;
using Period = Sukrara.Core.GlucoseCsv.Period;

namespace Sukrara.Core.Tests;

public class GlucoseCsvTests
{
    [Fact]
    public void TwentyThreeColumns()
    {
        Assert.Equal(23, GlucoseCsv.Header(GlucoseUnit.Mgdl).Count);
        Assert.Equal("Historic Glucose mmol/L", GlucoseCsv.Header(GlucoseUnit.Mmol)[4]);
    }

    static string Written(Json c)
    {
        var readings = c.Array("readings").Select(r => new Reading(
            DateTimeOffset.FromUnixTimeSeconds(r.Long("t")!.Value), r.Int("sgv")!.Value, r.Number("rate")));
        // a fixture leaves out the version, which the export doesn't write
        var treatments = c.Array("treatments").Select(t => Coding.Decode<Treatment>(
            t.Has("u") ? t.Element.GetRawText() : t.Element.GetRawText().Insert(1, "\"u\":1,"))
            ?? throw new FormatException($"{c}: not a treatment"));
        var sensor = c.Object("sensor") is { } s
            ? new GlucoseCsv.Sensor(s.Text("serial"), s.Long("start")!.Value, s.Long("end")!.Value) : null;
        return GlucoseCsv.Write(
            readings, treatments, c.Long("from")!.Value, c.Long("to")!.Value,
            TimeZoneInfo.FindSystemTimeZoneById(c.Text("zone")), c.Long("generated")!.Value, sensor,
            c.Bool("mmol") == true ? GlucoseUnit.Mmol : GlucoseUnit.Mgdl);
    }

    /// <summary>In a PC that writes numbers and dates another way too: the file is the same everywhere.</summary>
    [Theory]
    [InlineData("en-US")]
    [InlineData("es-ES")]
    [InlineData("ar-SA")]
    public void WritesExactlyWhatAndroidWrites(string culture)
    {
        var before = CultureInfo.CurrentCulture;
        CultureInfo.CurrentCulture = CultureInfo.GetCultureInfo(culture);
        try
        {
            var check = new Check();
            foreach (var c in Contracts.Cases("export"))
            {
                var got = Written(c);
                check.True(got.EndsWith("\r\n", StringComparison.Ordinal), $"{c}: ends its last line");
                check.Same(c.Strings("expect"), got.Split("\r\n")[..^1], c.Name);
            }
            check.Done(atLeast: 6);
        }
        finally { CultureInfo.CurrentCulture = before; }
    }

    [Fact]
    public void Periods()
    {
        const long now = 1_760_000_000;
        static GlucoseCsv.Sensor Sensor(long start, long end) => new("", start, end);
        Assert.Equal(["sensor", "7", "14", "30", "all"], Period.AllCases.Select(p => p.RawValue));
        Assert.Equal(
            (1_759_000_000, now + 1), Period.Sensor.Range(now, Sensor(1_759_000_000, 1_760_200_000), null));
        Assert.Null(Period.Sensor.Range(now, null, null));
        Assert.Equal([Period.D7, Period.D14, Period.D30, Period.All], Period.Offered(null));
        Assert.Equal(Period.AllCases, Period.Offered(Sensor(1_759_000_000, 1_760_200_000)));
        Assert.Equal(
            (1_758_000_000, 1_759_000_001), Period.Sensor.Range(now, Sensor(1_758_000_000, 1_759_000_000), null));
        Assert.Equal((now + 1 - 14 * 86400, now + 1), Period.D14.Range(now, null, null));
        Assert.Equal((1_757_000_000, now + 1), Period.All.Range(now, null, 1_757_000_000));
    }

    /// <summary>The days of the period in the person's zone, the last one the last it holds.</summary>
    [Fact]
    public void TheFileIsNamedAfterItsDays()
    {
        var zone = TimeZoneInfo.FindSystemTimeZoneById("Europe/Madrid");
        // 2026-10-05 00:00 to 2026-10-20 00:00, in Madrid
        Assert.Equal(
            "sukrara-glucose-2026-10-05-to-2026-10-19.csv", GlucoseCsv.FileName(1_791_151_200, 1_792_447_200, zone));
    }
}
