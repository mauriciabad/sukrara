// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The cases of contracts/alerts/first-night.json (SPEC §1 "The first night", #405), over the stored JSON. Those
/// whose settings an earlier version stored, without a word on the night, aren't run: Windows never had one.</summary>
public sealed class FirstNightTests
{
    static IEnumerable<Json> Cases() => Contracts.Cases("alerts/first-night.json")
        .Where(c => !c.Has("stored") || c.Child("stored").Child("night").Has("set"));

    public static TheoryData<string> Names => [.. Cases().Select(c => c.Name)];

    [Fact]
    public void TheCasesAreFound() => Assert.True(Cases().Count() >= 19);

    [Theory]
    [MemberData(nameof(Names))]
    public void Case(string name)
    {
        var c = Cases().Single(x => x.Name == name);
        var own = c.Has("stored") ? Read(c.Child("stored")) : new AlertSettings();
        var theirs = c.Has("theirs") ? c.Child("theirs") : (Json?)null;
        foreach (var step in c.Array("steps"))
        {
            var key = step.Keys.Single();
            own = key switch
            {
                "start" or "theirs" => own,
                "turn" => own.TurnNight(step.String(key) == "on"),
                "day" => Rules(step.Child(key)).Aggregate(own, (s, x) => s.With(x.Kind, With(s[x.Kind], x.Fields))),
                "night" => Rules(step.Child(key))
                    .Aggregate(own, (s, x) => s.ChangeNight(x.Kind, rule => With(rule, x.Fields))),
                "hours" => own with
                {
                    Night = own.Night with { From = Minute(step.Child(key), "from"), To = Minute(step.Child(key), "to") },
                },
                _ => throw new InvalidDataException($"unknown step {key}"),
            };
            if (key == "theirs") theirs = step.Child(key);
            own = AlertSettings.Decode(own.Encoded());
        }
        Assert.Equal(c.Bool("set"), own.Night.IsSet);
        if (c.Has("hours"))
        {
            var hours = c.Child("hours");
            Assert.Equal((Minute(hours, "from"), Minute(hours, "to")), (own.Night.From, own.Night.To));
        }
        Compare(c.Child("night"), own.NightOrDay);
        var used = own;
        if (theirs is { } t)
        {
            var wearer = WearerSettings.Of($$"""{"alerts":{{t.Element.GetRawText()}}}""", "Ana");
            Assert.NotNull(wearer);
            used = own.InUse(SettingsFrom.Wearer, wearer);
        }
        Compare(c.Child("inUse"), used.NightOrDay);
        foreach (var kind in c.Child("says").Keys)
        {
            var alert = AlertKind.FromRawValue(kind) ?? throw new InvalidDataException($"unknown alert {kind}");
            Assert.Equal(
                c.Child("says").String(kind),
                used.AtNightOf(alert, own.Night.IsSet) switch
                {
                    null => "none",
                    AtNight.TooNotification => "too_notification",
                    { } night => night.ToString().ToLowerInvariant(),
                });
        }
    }

    static AlertSettings Read(Json stored) => AlertSettings.Decode(Encoding.UTF8.GetBytes(stored.Element.GetRawText()));

    static int Minute(Json hours, string key) => (int)(hours.Number(key) ?? -1);

    static IEnumerable<(AlertKind Kind, Json Fields)> Rules(Json rules) => rules.Keys.Select(k => (
        AlertKind.FromRawValue(k) ?? throw new InvalidDataException($"unknown alert {k}"), rules.Child(k)));

    static AlertRule With(AlertRule rule, Json fields) => fields.Keys.Aggregate(rule, (r, field) => field switch
    {
        "on" => r with { On = fields.Bool(field) == true },
        "alarm" => r with { Alarm = fields.Bool(field) == true },
        "repeatMin" => r with { RepeatMin = Minute(fields, field) },
        "mgdl" or "rate" or "min" => r with { Threshold = fields.Number(field) ?? -1 },
        _ => throw new InvalidDataException($"unknown field {field}"),
    });

    static void Compare(Json expected, NightSettings night)
    {
        foreach (var (kind, fields) in Rules(expected)) Assert.Equal(With(night[kind], fields), night[kind]);
    }
}
