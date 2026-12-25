// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Alerts.Tests;

/// <summary>Every state-line case of <c>contracts/alerts/copy.json</c> in English and Spanish, the file every app
/// reads. The card's pill cases (<c>pill</c>, <c>pill_forever</c>) are the renderer's; the notification's own words are
/// the app's. </summary>
public sealed class MuteCopyTests
{
    static Json[] Cases() => [.. Contracts.Object("alerts/copy.json").Array("cases")];

    [Fact]
    public void CopyFileIsFound() => Assert.True(Cases().Length >= 15);

    static string? Line(Json c, AppLanguage l)
    {
        var side = AlertSide.FromRawValue(c.String("side"));
        var left = (int)(c.Number("leftMin") ?? -1);
        return c.String("state") switch
        {
            "side_muted" => MuteCopy.SideMuted(side!.Value, leftMin: left, l),
            "side_after" => MuteCopy.SideAfter(
                side!.Value, TreatmentKind.FromRawValue(c.String("treatment"))!.Value, leftMin: left, l),
            "side_falling" => MuteCopy.SideFalling(side!.Value, l),
            "side_rising" => MuteCopy.SideRising(side!.Value, l),
            "side_less" => MuteCopy.SideLess(side!.Value, intervalMin: (int)(c.Number("intervalMin") ?? -1), l),
            "all_timed" => MuteCopy.AllTimed(leftMin: left, l),
            "all_forever" => MuteCopy.AllForever(l),
            "notif_title" => MuteCopy.NotificationTitle(side!.Value, l),
            "notif_text" => MuteCopy.NotificationText(until: c.String("until") ?? "", l),
            "night" => MuteCopy.NightUntil(until: c.String("until") ?? "", l),
            "choice" => MuteCopy.Choice((int)(c.Number("min") ?? -1), l),
            "choice_forever" => MuteCopy.ChoiceForever(l),
            _ => null,
        };
    }

    /// <summary>The states <see cref="MuteCopy"/> words.</summary>
    static readonly string[] states =
    [
        "side_muted", "side_after", "side_falling", "side_rising", "side_less", "all_timed", "all_forever", "notif_title",
        "notif_text", "night", "choice", "choice_forever",
    ];

    public static TheoryData<int, string> Lines
    {
        get
        {
            var data = new TheoryData<int, string>();
            foreach (var (c, i) in Cases().Select((c, i) => (c, i)))
            {
                if (!states.Contains(c.String("state"))) continue;
                data.Add(i, $"{c.String("state")} {c.String("side")} → {c.String("en")}");
            }
            return data;
        }
    }

    [Theory, MemberData(nameof(Lines))]
    public void LineOfTheCopyFile(int index, string name)
    {
        var c = Cases()[index];
        Assert.True(c.String("en") is { } en && Line(c, AppLanguage.En) == en, $"{name}: {Line(c, AppLanguage.En)}");
        Assert.Equal(c.String("es"), Line(c, AppLanguage.Es));
    }

    [Fact]
    public void AllLineCountsDown()
    {
        var now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
        var end = now.AddMinutes(72);
        var late = now.AddSeconds(71 * 60 + 1);
        Assert.Equal("Alerts muted · 1 h 12 min left", MuteCopy.AllLine(until: end, now, AppLanguage.En));
        Assert.Equal("Alerts muted · 1 min left", MuteCopy.AllLine(until: end, late, AppLanguage.En));
        Assert.Equal("Alertas silenciadas · queda 1 min", MuteCopy.AllLine(until: end, late, AppLanguage.Es));
        Assert.Null(MuteCopy.AllLine(until: end, now: end, AppLanguage.En));
        Assert.Equal(
            MuteCopy.AllForever(AppLanguage.En), MuteCopy.AllLine(until: Mutes.MuteAllForever, now, AppLanguage.En));
    }

    [Fact]
    public void QuietReasonLines()
    {
        var now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
        var in12 = now.AddMinutes(12);
        Assert.Equal(
            "Lows muted after carbs · 12 min left",
            MuteCopy.Line(new QuietReason.Treatment(TreatmentKind.Carbs, now, in12), AlertSide.Low, now, AppLanguage.En));
        Assert.Equal(
            "Highs muted while falling back into range",
            MuteCopy.Line(new QuietReason.FallingBack(8), AlertSide.High, now, AppLanguage.En));
        Assert.Equal(
            "Lows muted while rising back into range",
            MuteCopy.Line(new QuietReason.RisingBack(8), AlertSide.Low, now, AppLanguage.En));
        Assert.Equal(
            "No data muted · 12 min left",
            MuteCopy.Line(new QuietReason.SideMuted(in12), AlertSide.NoData, now, AppLanguage.En));
        Assert.Equal(
            "Alertas sin datos silenciadas · quedan 12 min",
            MuteCopy.Line(new QuietReason.SideMuted(in12), AlertSide.NoData, now, AppLanguage.Es));
        // a quiet that has ended never claims alerts are muted
        Assert.Null(MuteCopy.Line(new QuietReason.AllMuted(now), AlertSide.High, now, AppLanguage.En));
        Assert.Null(MuteCopy.Line(new QuietReason.SideMuted(now), AlertSide.Low, now.AddSeconds(1), AppLanguage.En));
    }
}
