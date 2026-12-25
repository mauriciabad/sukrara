// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Every notification case of <c>contracts/alerts/copy.json</c> a computer shows, in English and Spanish (#42):
/// the title, the body in mg/dL and mmol/L, the actions and the test alert. The same file is Android's
/// <c>AlertCopyTest</c>; the state lines are <c>MuteCopyTests</c>.</summary>
public sealed class AlertCopyTests
{
    static readonly HashSet<string> notification =
    [
        "headline", "headline_escalated", "body", "action", "test_title", "pump_headline", "pump_body", "sensor_ended",
        "sensor_ended_body", "sensor_ended_unsure", "sensor_ended_unsure_body",
    ];

    /// <summary>The buttons that say the glossary's words here (GLOSSARY.md "Repeat less"; docs/65): the contract still has
    /// the other apps' <i>Remind less</i>.</summary>
    static readonly Dictionary<string, (string En, string Es)> ours = new()
    {
        ["remind_less"] = ("Repeat less", "Repetir menos"),
        ["remind_as_usual"] = ("Repeat as usual", "Repetir como siempre"),
    };

    static readonly DateTimeOffset at = DateTimeOffset.FromUnixTimeSeconds(1_000_020);

    /// <summary>The cases without a platform of their own.</summary>
    public static TheoryData<Json> Cases =>
    [
        .. Contracts.Object("alerts/copy.json").Array("cases")
            .Where(c => notification.Contains(c.String("state")!) && c["platform"] == null && c["device"] == null)
            .Select(c => c.Named(string.Join(' ',
                c.String("state"), c.String("kind") ?? c.String("action") ?? c.String("alarm"), "→", c.String("en")))),
    ];

    [Fact]
    public void CopyFileIsFound() => Assert.True(Cases.Count >= 30);

    [Theory, MemberData(nameof(Cases), DisableDiscoveryEnumeration = true)]
    public void Copy(Json c)
    {
        Assert.Equal(Expected(c, AppLanguage.En), Word(c, AppLanguage.En));
        Assert.Equal(Expected(c, AppLanguage.Es), Word(c, AppLanguage.Es));
    }

    /// <summary>A body case's reading time: <c>ageS</c> or <c>ageMin</c> before <see cref="at"/>.</summary>
    static DateTimeOffset ReadingAt(Json c) => at.AddSeconds(-(c.Number("ageS") ?? (c.Number("ageMin") ?? 0) * 60));

    /// <summary>Its expected text, <c>{time}</c> the reading's time as the card writes it.</summary>
    static string Expected(Json c, AppLanguage lang)
    {
        if (c.String("action") is { } action && ours.TryGetValue(action, out var words))
            return lang == AppLanguage.En ? words.En : words.Es;
        return c.String(lang.RawValue)!.Replace(
            "{time}", Freshness.TimeText(ReadingAt(c).TimeIntervalSince1970, at.TimeIntervalSince1970));
    }

    static string? Word(Json c, AppLanguage lang)
    {
        var text = new AlertText(lang)
        {
            Unit = c.String("unit") == "mmol" ? GlucoseUnit.Mmol : GlucoseUnit.Mgdl,
        };
        AlertFiring Firing()
        {
            var kind = AlertKind.FromRawValue(c.String("kind"))!.Value;
            return new(
                "e1", kind, at, kind == AlertKind.NoData ? 20 : 70, N: 1, (int)(c.Number("treated") ?? 0),
                c.Number("mgdl") is { } mgdl ? new GlucoseSample(ReadingAt(c), mgdl, c.Number("rate")) : null);
        }
        AlertText.Why? why = c.String("why") switch
        {
            "maintenance" => new AlertText.Why.Maintenance(c.String("ends")),
            "update" => new AlertText.Why.Update(ThisApp: true),
            "update_wearer" => new AlertText.Why.Update(ThisApp: false),
            // #265: which side of a follow is quiet (`wearer_phone`, `wearer_<src>`)
            { } w when w.StartsWith("wearer_", StringComparison.Ordinal) => new AlertText.Why.Wearer(w["wearer_".Length..]),
            _ => null,
        };
        return c.String("state") switch
        {
            "headline" => text.Title(Firing(), escalated: false, why),
            "headline_escalated" => text.Title(Firing(), escalated: true),
            "body" => text.Body(Firing(), at, why),
            "test_title" => text.TestTitle(Firing()),
            // SPEC §8: a follower's notification for the wearer's pump alarm
            "pump_headline" => text.PumpHeadline(PumpAlertKind.FromRawValue(c.String("kind"))!.Value),
            "pump_body" => text.PumpBody(AlarmKind.FromRawValue(c.String("alarm"))!.Value),
            "sensor_ended" => text.SensorEnded(sure: true),
            "sensor_ended_body" => text.SensorEndedBody(sure: true),
            "sensor_ended_unsure" => text.SensorEnded(sure: false),
            "sensor_ended_unsure_body" => text.SensorEndedBody(sure: false),
            "action" => c.String("action") switch
            {
                "mute" => text.Mute,
                "remind_less" => text.RemindLess,
                "remind_as_usual" => text.RemindAsUsual,
                "unmute" => text.Unmute,
                "treatment" => text.Treatment,
                "update" => text.Update,
                _ => null,
            },
            _ => null,
        };
    }
}
