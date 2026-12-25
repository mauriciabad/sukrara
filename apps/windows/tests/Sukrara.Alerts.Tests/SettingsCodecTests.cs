// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Alerts.Tests;

/// <summary>SPEC §3 JSON: defaults, lenient decoding (a wearer's mirrored settings, Android-encoded), keys out, schema
/// limits.</summary>
public sealed class SettingsCodecTests
{
    static AlertSettings Decode(string json) => AlertSettings.Decode(Encoding.UTF8.GetBytes(json));

    /// <summary>The SPEC §3 example, as Android writes it (ints where Kotlin has ints, <c>2.0</c> rates, <c>alarm</c>
    /// only where true).</summary>
    const string SpecExample =
        """
        {"v":1,"on":true,"alerts":{"very_low":{"on":true,"mgdl":55,"repeatMin":5,"alarm":true},"low":{"on":true,"mgdl":70,"repeatMin":5},
        "high":{"on":true,"mgdl":180,"repeatMin":15},"very_high":{"on":true,"mgdl":250,"repeatMin":10},
        "extremely_high":{"on":true,"mgdl":300,"repeatMin":5,"alarm":true},
        "falling_fast":{"on":false,"rate":2.0,"repeatMin":30},"rising_fast":{"on":false,"rate":2.0,"repeatMin":30},
        "no_data":{"on":true,"min":20,"repeatMin":60}},"muteAfterInsulin":{"on":true,"min":60},
        "muteFallingHigh":{"on":true,"min":20},"muteRisingLow":{"on":true,"min":20},"muteAfterCarbs":{"on":true,"min":15},
        "sounds":{"pack":"quest","kinds":{},"shuffle":true},
        "notificationActions":{"muteMin":30,"relaxMin":30,"backMgdl":10,"backMin":10},"source":"wearer"}
        """;

    [Fact]
    public void SpecExampleIsTheDefaults() => Assert.Equal(new AlertSettings(), Decode(SpecExample));

    /// <summary>The SPEC.md §3 block itself (contracts) decodes to the defaults: the spec and the code can't drift.
    /// </summary>
    [Fact]
    public void SpecDocumentBlockIsTheDefaults()
    {
        var spec = Contracts.Text("alerts/SPEC.md").ReplaceLineEndings("\n");
        var section = spec[spec.IndexOf("## 3. Settings", StringComparison.Ordinal)..];
        var json = section.Split("```json\n", 2)[1].Split("\n```", 2)[0];
        Assert.Equal(new AlertSettings(), Decode(json));
        // and the defaults write exactly that object (so the decode above cannot pass by falling back)
        var written = JsonNode.Parse(new AlertSettings().Encoded());
        Assert.True(JsonNode.DeepEquals(Plain(JsonNode.Parse(json)), Plain(written)), written?.ToJsonString());
    }

    /// <summary>With every number as a double: the document writes 2.0 where the code writes 2.</summary>
    static JsonNode? Plain(JsonNode? node) => node switch
    {
        JsonObject o => new JsonObject(o.Select(p => KeyValuePair.Create(p.Key, Plain(p.Value)))),
        JsonValue v when v.GetValueKind() == JsonValueKind.Number => JsonValue.Create(v.GetValue<double>()),
        _ => node?.DeepClone(),
    };

    [Fact]
    public void DefaultsMatchSpec()
    {
        var s = new AlertSettings();
        Assert.True(s.On);
        Assert.Equal(AlertSource.Wearer, s.Source);
        Assert.Equal(new AlertRule(On: true, Threshold: 55, RepeatMin: 5, Alarm: true), s[AlertKind.VeryLow]);
        Assert.Equal(new AlertRule(On: true, Threshold: 70, RepeatMin: 5), s[AlertKind.Low]);
        Assert.Equal(new AlertRule(On: true, Threshold: 180, RepeatMin: 15), s[AlertKind.High]);
        Assert.Equal(new AlertRule(On: true, Threshold: 250, RepeatMin: 10), s[AlertKind.VeryHigh]);
        Assert.Equal(new AlertRule(On: true, Threshold: 300, RepeatMin: 5, Alarm: true), s[AlertKind.ExtremelyHigh]);
        Assert.Equal(new AlertRule(On: false, Threshold: 2, RepeatMin: 30), s[AlertKind.FallingFast]);
        Assert.Equal(new AlertRule(On: false, Threshold: 2, RepeatMin: 30), s[AlertKind.RisingFast]);
        Assert.Equal(new AlertRule(On: true, Threshold: 20, RepeatMin: 60), s[AlertKind.NoData]);
        Assert.Equal(new QuietRule(On: true, Min: 60), s.MuteAfterInsulin);
        Assert.Equal(new QuietRule(On: true, Min: 20), s.MuteFallingHigh);
        Assert.Equal(new QuietRule(On: true, Min: 20), s.MuteRisingLow);
        Assert.Equal(new QuietRule(On: true, Min: 15), s.MuteAfterCarbs);
        Assert.True(s.Sounds is { Pack: "quest", Kinds.Count: 0, Shuffle: true });
        Assert.Equal(
            new NotificationActionSettings(MuteMin: 30, RelaxMin: 30, BackMgdl: 10, BackMin: 10), s.NotificationActions);
    }

    [Fact]
    public void PartialAndJunkKeepDefaults()
    {
        var s = Decode(
            """{"on":false,"alerts":{"high":{"mgdl":200},"urgent_low":{"mgdl":40}},"source":"bogus","sounds":7,"extra":{"x":1}}""");
        Assert.False(s.On);
        Assert.Equal(new AlertRule(On: true, Threshold: 200, RepeatMin: 15), s[AlertKind.High]);
        Assert.Equal(AlertRule.Defaults(AlertKind.VeryLow), s[AlertKind.VeryLow]);
        Assert.Equal(AlertSource.Wearer, s.Source);
        Assert.Equal("quest", s.Sounds.Pack);
    }

    /// <summary>One malformed field loses only itself: a wearer's low 80 survives a junk field next to it.</summary>
    [Fact]
    public void OneMalformedFieldLosesOnlyItself()
    {
        var s = Decode(
            """{"alerts":{"low":{"mgdl":80,"on":1},"high":{"mgdl":"200"},"very_low":7},"sounds":{"pack":"kart","kinds":{"low":3}}}""");
        Assert.Equal(new AlertRule(On: true, Threshold: 80, RepeatMin: 5), s[AlertKind.Low]);
        Assert.Equal(AlertRule.Defaults(AlertKind.High), s[AlertKind.High]);
        Assert.Equal(AlertRule.Defaults(AlertKind.VeryLow), s[AlertKind.VeryLow]);
        Assert.True(s.Sounds is { Pack: "kart", Kinds.Count: 0 });
        Assert.Equal(new AlertSettings(), Decode("""{"on":null,"alerts":{"low":{"mgdl":1e999}},"night":[],"pump":0}"""));
    }

    [Fact]
    public void UnreadableJSONGivesDefaultsWithAlertsOn()
    {
        Assert.Equal(new AlertSettings(), Decode("not json"));
        Assert.Equal(new AlertSettings(), Decode(""));
        Assert.Equal(new AlertSettings(), Decode("[1]"));
        Assert.True(Decode("""{"on":"yes"}""").On);
    }

    /// <summary>A file an editor on Windows saved with a byte order mark reads as it is.</summary>
    [Fact]
    public void AByteOrderMarkLosesNothing() =>
        Assert.Equal(80, Decode("\uFEFF" + """{"alerts":{"low":{"mgdl":80}}}""")[AlertKind.Low].Threshold);

    [Fact]
    public void NumbersAreCoercedIntoTheSchema()
    {
        var s = Decode(
            """{"alerts":{"low":{"mgdl":10},"high":{"mgdl":180.4},"falling_fast":{"rate":2.04},"no_data":{"repeatMin":0}},"notificationActions":{"muteMin":9999}}""");
        Assert.Equal(50, s[AlertKind.Low].Threshold);
        Assert.Equal(180, s[AlertKind.High].Threshold);
        Assert.Equal(2.0, s[AlertKind.FallingFast].Threshold, 1e-9);
        Assert.Equal(0, s[AlertKind.NoData].RepeatMin); // 0 = once, a special value
        Assert.Equal(720, s.NotificationActions.MuteMin);
    }

    [Fact]
    public void PerKindAlarmIsRead()
    {
        var s = Decode("""{"v":1,"alerts":{"very_low":{"alarm":false},"low":{"alarm":true}}}""");
        Assert.False(s[AlertKind.VeryLow].Alarm);
        Assert.True(s[AlertKind.Low] is { Alarm: true, Threshold: 70 });
    }

    /// <summary>#37: the waits and the margin are read and coerced into the schema (a low may wait at most 15 min).
    /// </summary>
    [Fact]
    public void PersistenceIsReadAndCoerced()
    {
        var p = Decode("""{"v":1,"persistence":{"lowMin":40,"highMin":30,"marginMgdl":5}}""").Persistence;
        Assert.Equal(new PersistenceSettings(LowMin: 15, HighMin: 30, MarginMgdl: 5), p);
        Assert.Equal(new PersistenceSettings(), Decode("""{"v":1}""").Persistence);
        static GlucoseSample At(double mgdl) => new(DateTimeOffset.UnixEpoch, mgdl);
        Assert.Equal(15, p.WaitMin(AlertKind.Low, At(65)));
        Assert.Equal(0, p.WaitMin(AlertKind.VeryLow, At(65)));
        Assert.Equal(0, p.WaitMin(AlertKind.Low, At(39)));
        Assert.Equal(0, p.WaitMin(AlertKind.ExtremelyHigh, At(320)));
        Assert.Equal(30, p.WaitMin(AlertKind.VeryHigh, At(260)));
    }

    /// <summary>#38: the night set is read like the day's (each field at its default when missing), very low always on.
    /// </summary>
    [Fact]
    public void NightIsReadAndVeryLowStaysOn()
    {
        var s = Decode(
            """{"v":1,"night":{"on":true,"from":1380,"to":2000,"alerts":{"very_low":{"on":false,"mgdl":60},"high":{"mgdl":260,"repeatMin":60}}}}""");
        Assert.True(s.Night is { On: true, From: 1380, To: NightSettings.DefaultTo });
        Assert.True(s.Night[AlertKind.VeryLow] is { On: true, Threshold: 60 });
        Assert.True(s.Night[AlertKind.High] is { Threshold: 260, RepeatMin: 60 });
        Assert.Equal(AlertRule.Defaults(AlertKind.Low), s.Night[AlertKind.Low]);
        Assert.Equal(s, AlertSettings.Decode(s.Encoded()));
        var off = new NightSettings().With(AlertKind.VeryLow, AlertRule.Defaults(AlertKind.VeryLow) with { On = false });
        Assert.True(off[AlertKind.VeryLow].On);
    }

    /// <summary>#38: the window, also across midnight, and when the rules switch next.</summary>
    [Fact]
    public void NightWindow()
    {
        var utc = TimeZoneInfo.Utc;
        static DateTimeOffset At(int h, int m, int day = 0) =>
            DateTimeOffset.FromUnixTimeSeconds(1_759_968_000 + day * 86400 + h * 3600 + m * 60);
        var n = new NightSettings { On = true };
        Assert.True(n.IsActive(At(23, 0), utc) && n.IsActive(At(6, 59), utc));
        Assert.False(n.IsActive(At(7, 0), utc) || n.IsActive(At(21, 59), utc));
        Assert.Equal(At(22, 0), n.NextSwitch(At(21, 0), utc));
        Assert.Equal(At(7, 0, day: 1), n.NextSwitch(At(23, 0), utc));
        n = n with { From = 13 * 60, To = 14 * 60 };
        Assert.True(n.IsActive(At(13, 30), utc));
        Assert.False(n.IsActive(At(14, 0), utc));
        var never = n with { To = n.From };
        Assert.False(never.IsActive(At(13, 0), utc));
        Assert.Null(never.NextSwitch(At(0, 0), utc));
        var s = new AlertSettings
        {
            Night = n.With(AlertKind.High, new AlertRule(On: false, Threshold: 180, RepeatMin: 15)),
        };
        Assert.False(s.At(At(13, 30), utc)[AlertKind.High].On);
        Assert.True(s.At(At(15, 0), utc)[AlertKind.High].On);
    }

    /// <summary>The nights the clocks change in Madrid: a time skipped (2:30 on 29 March 2026) is when they jump, one
    /// shown twice (2:30 on 25 October 2026) is its first, as the Mac's calendar has it.</summary>
    [Fact]
    public void NightWindowWhereTheClocksChange()
    {
        var madrid = TimeZoneInfo.FindSystemTimeZoneById("Europe/Madrid");
        var n = new NightSettings { On = true, From = 23 * 60, To = 2 * 60 + 30 };
        static DateTimeOffset Utc(int month, int day, int h, int m) => new(2026, month, day, h, m, 0, TimeSpan.Zero);
        Assert.Equal(Utc(3, 29, 1, 0), n.NextSwitch(Utc(3, 28, 23, 0), madrid));
        Assert.False(n.IsActive(Utc(3, 29, 1, 0), madrid));
        Assert.Equal(Utc(10, 25, 0, 30), n.NextSwitch(Utc(10, 24, 23, 0), madrid));
    }

    [Fact]
    public void WrittenJSONHasTheSpecKeys()
    {
        using var doc = JsonDocument.Parse(new AlertSettings().Encoded());
        static IEnumerable<string> Keys(JsonElement e) => e.EnumerateObject().Select(p => p.Name);
        Assert.Equal(
            [
                "alerts", "escalation", "highCheck", "muteAfterCarbs", "muteAfterInsulin", "muteFallingHigh",
                "muteRisingLow", "night", "notificationActions", "on", "persistence", "pump", "rings", "ringsPump",
                "sensorEnded", "sounds", "source", "v",
            ],
            Keys(doc.RootElement));
        var alerts = doc.RootElement.GetProperty("alerts");
        Assert.Equal(AlertKind.AllCases.Select(k => k.RawValue).Order(StringComparer.Ordinal), Keys(alerts));
        Assert.Equal(["alarm", "min", "on", "repeatMin"], Keys(alerts.GetProperty("no_data")));
        Assert.Equal(["alarm", "mgdl", "on", "repeatMin"], Keys(alerts.GetProperty("low")));
        Assert.Equal(["alarm", "on", "rate", "repeatMin"], Keys(alerts.GetProperty("rising_fast")));
        Assert.Equal(1, doc.RootElement.GetProperty("v").GetInt32());
    }

    [Fact]
    public void RoundTrip()
    {
        var s = new AlertSettings
        {
            Sounds = new() { Kinds = new Dictionary<string, string> { ["high"] = "kart" }.ToValueMap() },
            Source = AlertSource.Own,
            NotificationActions = new(RelaxMin: 45),
            Pump = [PumpAlertKind.Bg, PumpAlertKind.Stopped, PumpAlertKind.Bg],
        };
        s = s.With(AlertKind.High, s[AlertKind.High] with { Threshold = 200 })
            .With(AlertKind.RisingFast, s[AlertKind.RisingFast] with { On = true });
        Assert.Equal(200, s[AlertKind.High].Threshold);
        Assert.Equal([PumpAlertKind.Stopped, PumpAlertKind.Bg], s.Pump);
        Assert.Equal("kart", s.SoundPack(AlertKind.High));
        Assert.Equal(s, AlertSettings.Decode(s.Encoded()));
        Assert.NotEqual(s, new AlertSettings());
    }

    [Fact]
    public void Choices()
    {
        var s = new AlertSettings();
        Assert.Equal([30, 15, 60, 120], s.MuteChoices);
        Assert.Equal([20, 30, 45, 60, 90, 120], s.RelaxChoices); // slower than the slowest level repeat (high, 15)
        Assert.Equal([45, 15, 30, 60, 120], (s with { NotificationActions = new(MuteMin: 45) }).MuteChoices);
    }

    /// <summary>SPEC §2 "Alert sources": the answer round-trips (unknown words dropped), each preset rings as its table
    /// says.</summary>
    [Fact]
    public void AlertSources()
    {
        var set = new AlertSettings();
        Assert.Equal(RingPreset.AsSet, set.Preset);
        var s = set with { Rings = [AlertRinger.Sukrara, AlertRinger.Pump], RingsPump = "miniMed" };
        Assert.Equal(s, AlertSettings.Decode(s.Encoded()));
        Assert.Contains("\"rings\":\"pump,sukrara\"", Encoding.UTF8.GetString(s.Encoded()), StringComparison.Ordinal);
        Assert.Equal([AlertRinger.App], Decode("""{"rings":"app,watch"}""").Rings);
        Assert.Equal(RingPreset.AsSet, RingPreset.Of([AlertRinger.Sukrara]));
        Assert.Equal(RingPreset.Beside, s.Preset);
        var quiet = set with { Rings = [AlertRinger.Pump, AlertRinger.App] };
        Assert.Equal(RingPreset.Quiet, quiet.Preset);
        foreach (var k in AlertKind.AllCases)
        {
            var net = RingPreset.SafetyNet.Contains(k);
            Assert.Equal(net ? set.Ring(k) : AlertRing.Silent, quiet.Ring(k));
            Assert.Equal(net ? set.Ring(k) : AlertRing.Notification, s.Ring(k));
        }
        quiet = quiet.With(AlertKind.Low, quiet[AlertKind.Low] with { Alarm = true });
        Assert.False(quiet.Ringing()[AlertKind.Low].Alarm);
        Assert.True(quiet.Ringing()[AlertKind.VeryLow].Alarm);
        Assert.Equal(quiet[AlertKind.Low].Threshold, quiet.Ringing()[AlertKind.Low].Threshold);
    }
}
