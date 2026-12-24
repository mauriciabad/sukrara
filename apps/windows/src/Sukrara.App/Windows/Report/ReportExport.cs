// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;

namespace Sukrara.App;

// Export CSV… (ReportWindow.swift's `ReportExport`): what a period holds and how its file is written. Where the file
// goes is asked by the page.

partial class ReportModel
{
    /// <summary>The sensor the export's <i>This sensor</i> covers (its start and end; the wearer's serial isn't
    /// shared). </summary>
    GlucoseCsv.Sensor? Sensor =>
        app.CardData.Sensor is { } s ? new GlucoseCsv.Sensor("", (long)s.Start, (long)s.End) : null;

    /// <summary>The periods the export offers now.</summary>
    public ValueList<GlucoseCsv.Period> Periods => GlucoseCsv.Period.Offered(Sensor);

    /// <summary>The export's period that is the report's own, where it offers it.</summary>
    public GlucoseCsv.Period OwnPeriod => days switch
    {
        14 => GlucoseCsv.Period.D14,
        30 => GlucoseCsv.Period.D30,
        90 => GlucoseCsv.Period.All, // no 90-day export: All time holds the 90 days
        _ => GlucoseCsv.Period.D7,
    };

    /// <summary>A period's entries, ready to be written: <i>All time</i> reads the source's whole store, years of it,
    /// and nothing keeps them after. null = the period has no known range (no sensor).</summary>
    public async Task<CsvExport?> Export(GlucoseCsv.Period period, DateTimeOffset now)
    {
        var sensor = Sensor;
        var stored = period == GlucoseCsv.Period.All ? await app.StoredReadings(DateTimeOffset.MinValue) : null;
        var treatments = app.TreatmentLog.Entries;
        var first = (stored ?? Held).FirstOrDefault()?.T.ToUnixTimeSeconds();
        var oldest = treatments.Select(t => (long?)t.T).Append(first).Min();
        if (period.Range(now.ToUnixTimeSeconds(), sensor, oldest) is not var (from, to)) return null;
        return new CsvExport(
            // as stored, with the sensor's own rate, which what is held for the charts doesn't have
            stored ?? await app.StoredReadings(DateTimeOffset.FromUnixTimeSeconds(from)), treatments, from, to, now, sensor,
            app.Unit);
    }
}

/// <summary>The CSV of one period.</summary>
sealed record CsvExport(
    ValueList<Reading> Readings, ValueList<Treatment> Treatments, long From, long To, DateTimeOffset Now,
    GlucoseCsv.Sensor? Sensor, GlucoseUnit Unit)
{
    /// <summary>The name the save dialog starts with: the period only, never a person's.</summary>
    public string FileName => GlucoseCsv.FileName(From, To, TimeZoneInfo.Local);

    /// <summary>What the file says (long: not on the UI thread).</summary>
    public string Text() => GlucoseCsv.Write(
        Readings, Treatments, From, To, TimeZoneInfo.Local, Now.ToUnixTimeSeconds(), Sensor, Unit);

    /// <summary>Writes it to <paramref name="path"/>, whole or not at all.</summary>
    public Task Save(string path) => Task.Run(() => StoreFiles.Write(Encoding.UTF8.GetBytes(Text()), path));
}

partial class ReportText
{
    public static string Title(GlucoseCsv.Period period) => period switch
    {
        GlucoseCsv.Period.Sensor => L10n.T("This sensor"),
        GlucoseCsv.Period.D7 => L10n.T("Last 7 days"),
        GlucoseCsv.Period.D14 => L10n.T("Last 14 days"),
        GlucoseCsv.Period.D30 => L10n.T("Last 30 days"),
        GlucoseCsv.Period.All => L10n.T("All time"),
        _ => throw new ArgumentOutOfRangeException(nameof(period), period, "has no name"),
    };
}
