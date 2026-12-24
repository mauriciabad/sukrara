// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The follower's words for the wearer's source (#265): contracts/sources/status.json in both languages
/// (Android's <c>WearerSourceTest</c> and the Mac read the same file).</summary>
public class WearerStatusTests
{
    static readonly Json status = Contracts.Object("sources/status.json");

    public static TheoryData<AppLanguage> Languages => [AppLanguage.En, AppLanguage.Es];

    [Theory, MemberData(nameof(Languages))]
    public void TheWordsAreTheContracts(AppLanguage language)
    {
        var words = new StatusWords(language);
        var l = language.RawValue;
        foreach (var st in WearerStatus.States)
            Assert.Equal((st, status.Child("states").Child(st).String(l)), (st, words.Why(st)));
        foreach (var src in WearerStatus.Sources)
        {
            var want = status.Child("sources").Child(src).Child(l);
            Assert.Equal((src, want.String("name"), want.String("from")), (src, words.Name(src), words.From(src)));
        }
        Assert.Equal(status.Child("phone").Child(l).String("from"), words.From(null));

        string Want(string key, string? mark = null, string? value = null)
        {
            var text = status.Child("words").Child(l).String(key);
            Assert.NotNull(text);
            return mark == null ? text : text.Replace("{" + mark + "}", value);
        }
        Assert.Equal(Want("title_source", "from", "LibreLinkUp"), words.TitleSource("libreLinkUp"));
        Assert.Equal(Want("title_not_arriving"), words.TitleNotArriving);
        Assert.Equal(Want("title_silent"), words.TitleSilent);
        Assert.Equal(Want("connected", "time", "9:50"), words.Connected("9:50"));
        Assert.Equal(Want("silent", "time", "9:50"), words.Silent("9:50"));
        Assert.Equal(Want("silent_never"), words.SilentNever);
        Assert.Equal(Want("maintenance_until", "until", "23:00"), words.MaintenanceUntil("23:00"));
        Assert.Equal(Want("row_source"), words.RowSource);
        Assert.Equal(Want("row_sensor"), words.RowSensor);
        Assert.Equal(Want("row_fine"), words.RowFine);
        Assert.Equal(Want("alert_from", "from", words.From("sensor")), words.AlertFrom("sensor"));
    }

    [Fact]
    public void ASensorHasItsBrandsName()
    {
        var sensors = status.Child("sensors");
        Assert.NotEmpty(sensors.Keys);
        foreach (var family in sensors.Keys) Assert.Equal(sensors.String(family), StatusWords.Sensor(family));
        Assert.Null(StatusWords.Sensor("somethingNew"));
    }

    [Theory, MemberData(nameof(Languages))]
    public void EveryReasonInWords(AppLanguage language)
    {
        const int now = 1_792_087_200, until = 1;
        foreach (var c in status.Array("reasons"))
        {
            int? heardAt = c.Bool("heard") == false ? null : now - (c.Bool("connected") == true ? 240 : 3000);
            var said = c.String("src") is { } src
                ? new WearerStatus(src, c.String("st")!, heardAt ?? now, Until: c.Has("until") ? until : null) : null;
            var got = WearerQuietText.Reason(WearerQuiet.Of(said, heardAt, now), now, language);
            var want = c.Child(language.RawValue);
            Assert.Equal((c.Name, want.String("title")), (c.Name, got.Title));
            var body = want.String("body")!.Replace("{time}", heardAt is { } t ? Freshness.TimeText(t, now) : "");
            if (c.String("until") is { } end) body = body.Replace(end, WearerQuietText.Time(until));
            Assert.Equal((c.Name, body), (c.Name, got.Body));
        }
    }

    [Fact]
    public void SettingsRowsSayHowTheirSourceIs()
    {
        Assert.Null(WearerQuietText.Rows(null));
        var fine = new WearerStatus("sensor", "live", 1000, "libre3");
        Assert.Equal(
            ("Sensor, read by Sukrara", "Working", "FreeStyle Libre 3"), WearerQuietText.Rows(fine, AppLanguage.En));
        // a source and a state of a later version: its id, and nothing said about how it is
        var later = new WearerStatus("newSource", "newState", 1000);
        Assert.Equal(("newSource", null, null), WearerQuietText.Rows(later, AppLanguage.En));
    }
}
