// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Nodes;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>One kind's rule (SPEC §3): <c>Threshold</c> is mg/dL (level kinds), mg/dL/min (rate kinds) or minutes (no
/// data).</summary>
/// <param name="RepeatMin">Minutes between repeats within an episode; 0 = once per episode.</param>
/// <param name="Alarm">Ring like an alarm (Mac: Time Sensitive when entitled).</param>
public sealed record AlertRule(bool On, double Threshold, int RepeatMin, bool Alarm = false)
{
    /// <summary>SPEC §3 defaults (the owner's own settings, 2026-10-18).</summary>
    public static AlertRule Defaults(AlertKind kind) => kind switch
    {
        AlertKind.VeryLow => new(On: true, Threshold: 55, RepeatMin: 5, Alarm: true),
        AlertKind.Low => new(On: true, Threshold: 70, RepeatMin: 5),
        AlertKind.High => new(On: true, Threshold: 180, RepeatMin: 15),
        AlertKind.VeryHigh => new(On: true, Threshold: 250, RepeatMin: 10),
        AlertKind.ExtremelyHigh => new(On: true, Threshold: 300, RepeatMin: 5, Alarm: true),
        AlertKind.FallingFast or AlertKind.RisingFast => new(On: false, Threshold: 2.0, RepeatMin: 30),
        _ => new(On: true, Threshold: 20, RepeatMin: 60),
    };

    /// <summary>Every kind's default, in the kinds' order (<c>Rules</c>).</summary>
    internal static readonly ValueList<AlertRule> AllDefaults = [.. AlertKind.AllCases.Select(Defaults)];
}

/// <summary>A treatment / falling quiet rule: on, and its length in minutes.</summary>
public sealed record QuietRule(bool On, double Min);

/// <summary>The notification actions' numbers (SPEC §2–§3): Mute's first length, Remind less's interval, the margin.
/// </summary>
public sealed record NotificationActionSettings(
    int MuteMin = 30, int RelaxMin = 30, int BackMgdl = 10, int BackMin = 10);

/// <summary>SPEC §1 "Waiting before the first alert" and "Back by the margin" (#37): a low / high side's first alert of
/// an episode waits until the side has been out of range for <c>LowMin</c> / <c>HighMin</c> minutes in a row; a level
/// episode is back in range only once <c>MarginMgdl</c> inside the threshold. All 0 = today's behaviour.</summary>
public sealed record PersistenceSettings(int LowMin = 0, int HighMin = 0, int MarginMgdl = 0)
{
    /// <summary>Minutes <paramref name="kind"/>'s first alert waits for <paramref name="reading"/>: very low, extremely
    /// high, a LO, a HI and the non-level kinds never wait (the safety net is never delayed).</summary>
    public int WaitMin(AlertKind kind, GlucoseSample? reading)
    {
        if (reading is not { IsLo: false, IsHi: false }) return 0;
        if (kind is AlertKind.VeryLow or AlertKind.ExtremelyHigh) return 0;
        return kind.Side switch
        {
            AlertSide.Low => LowMin,
            AlertSide.High => HighMin,
            _ => 0,
        };
    }
}

/// <summary>SPEC §1 "Night alerts" (#38): a second set of every kind's rule in force each day from <c>From</c> to
/// <c>To</c> (minutes after local midnight; the window may cross midnight; equal = never). Very low is always on at
/// night.</summary>
public sealed record NightSettings
{
    /// <summary>22:00–07:00 (LoopFollow's night starts at 22:00; Nightscout's day starts at 7).</summary>
    public const int DefaultFrom = 22 * 60;
    public const int DefaultTo = 7 * 60;

    public bool On { get; init; }
    public int From { get; init; } = DefaultFrom;
    public int To { get; init; } = DefaultTo;
    /// <summary>In the kinds' order.</summary>
    public ValueList<AlertRule> Rules { get; init; } = AlertRule.AllDefaults;
    /// <summary>SPEC §3 <c>night.set</c>: this night was made here, by turning it on or by a change to one of its alerts.
    /// Read <see cref="IsSet"/>, never this. (The Mac's can be missing: an earlier version's, which Windows never had.)
    /// </summary>
    public bool Set { get; init; }

    /// <summary>This night has rules of its own, which come back as they were left. Else it is as the day
    /// (<see cref="AlertSettings.NightOrDay"/>).</summary>
    public bool IsSet => Set || On || Rules != AlertRule.AllDefaults;

    /// <summary><paramref name="kind"/>'s night rule; very low can't be off at night (the safety net).</summary>
    public AlertRule this[AlertKind kind] =>
        kind == AlertKind.VeryLow ? Rules[(int)kind] with { On = true } : Rules[(int)kind];

    public NightSettings With(AlertKind kind, AlertRule rule) => this with { Rules = Rules.With(kind, rule) };

    static int Minute(DateTimeOffset t, TimeZoneInfo tz) => (int)TimeZoneInfo.ConvertTime(t, tz).TimeOfDay.TotalMinutes;

    /// <summary>The night rules are in force at <paramref name="t"/> (local time in <paramref name="tz"/>).</summary>
    public bool IsActive(DateTimeOffset t, TimeZoneInfo tz)
    {
        if (!On || From == To) return false;
        var m = Minute(t, tz);
        return From < To ? m >= From && m < To : m >= From || m < To;
    }

    /// <summary>The next moment after <paramref name="t"/> the rules switch (night starts or ends), or null when off. A
    /// time the clock skips that day (summer time starts) is the moment it skipped it; one it shows twice, the first.
    /// </summary>
    public DateTimeOffset? NextSwitch(DateTimeOffset t, TimeZoneInfo tz)
    {
        if (!On || From == To) return null;
        var today = TimeZoneInfo.ConvertTime(t, tz).Date;
        DateTimeOffset? next = null;
        foreach (var m in (ReadOnlySpan<int>)[From, To])
        {
            for (var d = 0; d <= 1; d++)
            {
                var x = tz.Moments(today.AddDays(d).AddMinutes(m))[0];
                if (x > t && !(x >= next)) next = x;
            }
        }
        return next;
    }
}

/// <summary>SPEC §4 "No answer to a very low" (#39), each device's own: the wearer escalates a very low nobody answered
/// on its phone for <c>Min</c> minutes (<c>On</c>); a follower shows those escalations (<c>Follow</c>).</summary>
public sealed record EscalationSettings(bool On = true, int Min = 5, bool Follow = true);

/// <summary>Sound choice: the pack every kind uses, per-kind overrides (<c>system</c> / <c>none</c> allowed), shuffle
/// variants.</summary>
public sealed record AlertSoundSettings
{
    public static readonly ValueList<string> Packs = ["arcade", "kart", "quest", "soft"];
    public string Pack { get; init; } = "quest";
    public ValueMap<string, string> Kinds { get; init; } = ValueMap<string, string>.Empty;
    public bool Shuffle { get; init; } = true;
}

/// <summary>Where a follower's alerts come from (SPEC §3): mirror the wearer's <c>alert</c> events, or run the rules
/// here. </summary>
public enum AlertSource { Wearer, Own }

/// <summary>Where her alarms ring (SPEC §2 "Alert sources", docs/50 "Alerts and prompts"): the pump, its official app
/// (MiniMed Mobile, Omnipod 5, CamAPS FX…), Sukrara. Each device's own answer, never mirrored; none = not answered.
/// </summary>
public enum AlertRinger { Pump, App, Sukrara }

public static class AlertRingers
{
    extension(AlertRinger)
    {
        /// <summary>The stored comma list (schema <c>alerts.rings</c>): unknown words dropped.</summary>
        public static ValueList<AlertRinger> Parse(string text) =>
            text.Split(',').Select(w => AlertRinger.FromRawValue(w.Trim())).OfType<AlertRinger>().AsSet();

        public static string Wire(IEnumerable<AlertRinger> rings) =>
            string.Join(",", rings.AsSet().Select(r => r.RawValue));
    }
}

/// <summary>What Sukrara does for a mix of <see cref="AlertRinger"/>s (SPEC §2 "Alert sources"): <c>AsSet</c> (not
/// answered, or Sukrara alone), <c>Beside</c> (Sukrara and the pump or its app: never like an alarm but for the safety
/// net), <c>Quiet</c> (the pump or its app without Sukrara: shown without sound but for the safety net).</summary>
public enum RingPreset { AsSet, Beside, Quiet }

public static class RingPresets
{
    static readonly ValueList<AlertKind> net = [AlertKind.VeryLow, AlertKind.ExtremelyHigh, AlertKind.NoData];

    extension(RingPreset)
    {
        /// <summary>Swift's <c>RingPreset(rings)</c>.</summary>
        public static RingPreset Of(IReadOnlyCollection<AlertRinger> rings) =>
            rings.All(r => r == AlertRinger.Sukrara) ? RingPreset.AsSet
            : rings.Contains(AlertRinger.Sukrara) ? RingPreset.Beside : RingPreset.Quiet;

        /// <summary>The kinds no preset softens: very low, extremely high and no data ring as she set them (SPEC §2).
        /// </summary>
        public static ValueList<AlertKind> SafetyNet => net;
    }
}

/// <summary>How an alert rings on this device (SPEC §2 "Alert sources").</summary>
public enum AlertRing { Alarm, Notification, Silent }

/// <summary>What an alert's page says of its night under <i>Like an alarm</i> (SPEC §1 "The first night"): <c>Too</c> =
/// <i>At night too</i>, the night was never set here, so what is chosen by day goes for it as well;
/// <c>TooNotification</c> = <i>At night too: a notification</i>, the same with the alarm off, for <i>too</i> alone could be
/// read as if it rang then; the others = <i>At night:
/// like an alarm</i>, <i>a notification</i> or <i>off</i>, the night has its own, whatever is chosen by day.</summary>
public enum AtNight { Too, TooNotification, Alarm, Notification, Off }

/// <summary>The alert settings: SPEC §3 JSON, the same keys on every app, and the shape the wearer mirrors to
/// followers. </summary>
public sealed record AlertSettings
{
    public const int FormatVersion = 1;

    public bool On { get; init; } = true;
    /// <summary>In the kinds' order.</summary>
    public ValueList<AlertRule> Rules { get; init; } = AlertRule.AllDefaults;
    public QuietRule MuteAfterInsulin { get; init; } = new(On: true, Min: 60);
    public QuietRule MuteFallingHigh { get; init; } = new(On: true, Min: 20);
    /// <summary>#193: lows quiet while the readings rise back into range within <c>Min</c> (SPEC §2
    /// <c>muteRisingLow</c>). </summary>
    public QuietRule MuteRisingLow { get; init; } = new(On: true, Min: 20);
    public QuietRule MuteAfterCarbs { get; init; } = new(On: true, Min: 15);
    public AlertSoundSettings Sounds { get; init; } = new();
    public NotificationActionSettings NotificationActions { get; init; } = new();
    public PersistenceSettings Persistence { get; init; } = new();
    public NightSettings Night { get; init; } = new();
    public EscalationSettings Escalation { get; init; } = new();
    /// <summary>A follower's: the wearer's pump alarms this device sounds (SPEC §8; each device's own, never mirrored),
    /// a set: each once, in the kinds' order.</summary>
    public ValueList<PumpAlertKind> Pump { get; init => field = value.AsSet(); } = PumpAlertKind.Defaults;
    /// <summary><i>Sensor ended</i> on this PC (SPEC §10; each device's own, never mirrored).</summary>
    public bool SensorEnded { get; init; } = true;
    public AlertSource Source { get; init; } = AlertSource.Wearer;
    /// <summary>Where her alarms ring (SPEC §2 "Alert sources"): each device's own, applied on her own devices only. A
    /// set, as <see cref="Pump"/>.</summary>
    public ValueList<AlertRinger> Rings { get; init => field = value.AsSet(); } = [];
    /// <summary>The pump <c>Rings</c> was answered about (schema <c>alerts.ringsPump</c>, a <c>source.pump</c> id): for
    /// another one it doesn't count.</summary>
    public string RingsPump { get; init; } = "";
    /// <summary>The unexplained-high checklist (SPEC §9): each device's own, never mirrored.</summary>
    public bool HighCheck { get; init; } = true;
    /// <summary>A fact of the device running the rules, never stored: this is the wearer's own phone's run. Only there
    /// may carbs (#2) and a rise back into range (#193) quiet very low (SPEC §2); the wearer's run for the followers,
    /// every follower and this PC keep alerting on very low.</summary>
    public bool WearersOwn { get; init; } = true;

    public AlertRule this[AlertKind kind] => Rules[(int)kind];

    /// <summary>These settings with <paramref name="kind"/>'s rule replaced (Swift's <c>s[kind] = rule</c>).</summary>
    public AlertSettings With(AlertKind kind, AlertRule rule) => this with { Rules = Rules.With(kind, rule) };

    /// <summary>The day's rules as a night has them: a very low can't be off (the safety net).</summary>
    ValueList<AlertRule> DayAtNight => Rules.With(AlertKind.VeryLow, this[AlertKind.VeryLow] with { On = true });

    /// <summary>The night as it is, or as it would begin: the day's rules while it was never set here (SPEC §1 "The first
    /// night"). On a follower's too, where the wearer's night can be on though this device never had one.</summary>
    public NightSettings NightOrDay => Night.IsSet ? Night : Night with { Rules = DayAtNight };

    /// <summary>Every alert is at night as by day: it was never set, or nothing in it was changed yet.</summary>
    public bool NightIsAsDay
    {
        get
        {
            var (night, day) = (NightOrDay, DayAtNight);
            return AlertKind.AllCases.All(kind => night[kind] == day[(int)kind]);
        }
    }

    /// <summary>Night alerts turned on or off: the first time they begin as a copy of the day; from then on they are as
    /// they were left.</summary>
    public AlertSettings TurnNight(bool on) => this with
    {
        Night = on ? NightOrDay with { On = true, Set = true } : Night with { On = false, Set = Night.IsSet },
    };

    /// <summary>One alert's night rule changed. Of a night never set here the rest is the day's.</summary>
    public AlertSettings ChangeNight(AlertKind kind, Func<AlertRule, AlertRule> change) => this with
    {
        Night = NightOrDay.With(kind, change(NightOrDay[kind])) with { Set = true },
    };

    /// <summary>What <paramref name="kind"/>'s page says of its night; null = nothing, no night rules ever come. Asked of the
    /// settings in use. <paramref name="setHere"/>: this device's own night was set (<see cref="NightSettings.IsSet"/>); in
    /// the wearer's night the one in use always says it was.</summary>
    public AtNight? AtNightOf(AlertKind kind, bool setHere)
    {
        if (!On || !Night.On || Night.From == Night.To) return null;
        var rule = Night[kind];
        if (!rule.On) return AtNight.Off;
        if (!setHere && this[kind].On) return rule.Alarm ? AtNight.Too : AtNight.TooNotification;
        return rule.Alarm ? AtNight.Alarm : AtNight.Notification;
    }

    /// <summary>These settings with the rules in force at <paramref name="t"/>: the night set inside its window, else
    /// as they are (SPEC §1).</summary>
    public AlertSettings At(DateTimeOffset t, TimeZoneInfo tz) =>
        Night.IsActive(t, tz) ? this with { Rules = [.. AlertKind.AllCases.Select(k => Night[k])] } : this;

    /// <summary>No data is off at <paramref name="t"/> and on again when the night starts or ends (unix s): until then
    /// <i>Sensor ended</i>, which takes its place, waits to ring (SPEC §10). 0 = it is on, or off both by day and at
    /// night. </summary>
    public long NoDataOffUntil(DateTimeOffset t, TimeZoneInfo tz) =>
        !At(t, tz)[AlertKind.NoData].On && Night.NextSwitch(t, tz) is { } next && At(next, tz)[AlertKind.NoData].On
            ? (long)next.TimeIntervalSince1970 : 0;

    /// <summary>What Sukrara does for <c>Rings</c> (SPEC §2 "Alert sources").</summary>
    public RingPreset Preset => RingPreset.Of(Rings);

    /// <summary>How <paramref name="kind"/> rings on her own device under <c>Preset</c> (SPEC §2 "Alert sources"): the
    /// safety net as she set it; else beside the pump never like an alarm, quiet = shown without sound.</summary>
    public AlertRing Ring(AlertKind kind)
    {
        var set = this[kind].Alarm ? AlertRing.Alarm : AlertRing.Notification;
        if (RingPreset.SafetyNet.Contains(kind)) return set;
        return Preset switch
        {
            RingPreset.Beside => AlertRing.Notification,
            RingPreset.Quiet => AlertRing.Silent,
            _ => set,
        };
    }

    /// <summary>These settings as her own device rings them: <i>like an alarm</i> only where <c>Ring</c> says so (the
    /// rules untouched).</summary>
    public AlertSettings Ringing() =>
        Preset == RingPreset.AsSet ? this
        : this with
        {
            Rules = [.. AlertKind.AllCases.Select(k => this[k] with { Alarm = Ring(k) == AlertRing.Alarm })],
        };

    /// <summary>The treatment whose quiet window covers <paramref name="kind"/>, or null: the rule is off, or the kind
    /// is never quieted by a treatment (no data; very low on a follower). Rapid insulin quiets every high, extremely
    /// high too (the owner, 2026-11-23: an alarm minutes after the dose is pointless; its window's end still
    /// alerts).</summary>
    public TreatmentKind? QuietedBy(AlertKind kind) =>
        (kind != AlertKind.VeryLow || WearersOwn) && kind.Treatment is { } t && QuietRuleOf(t).On ? t : null;

    /// <summary>Swift's <c>quietRule(_:)</c> (here a type has that name).</summary>
    public QuietRule QuietRuleOf(TreatmentKind treatment) =>
        treatment == TreatmentKind.RapidInsulin ? MuteAfterInsulin : MuteAfterCarbs;

    /// <summary>How long a treatment quiets the alerts it answers (s).</summary>
    public double QuietDuration(TreatmentKind treatment) => QuietRuleOf(treatment).Min * 60;

    /// <summary>The sound pack <paramref name="kind"/> plays: the per-kind override, else the pack.</summary>
    public string SoundPack(AlertKind kind) => Sounds.Kinds.GetValueOrDefault(kind.RawValue) ?? Sounds.Pack;

    /// <summary>The slowest enabled level alert's repeat (minutes; 0 = none): Remind less must be slower than
    /// it.</summary>
    public int RelaxFloor =>
        AlertKind.LevelsByPriority.Select(k => this[k]).Where(r => r.On && r.RepeatMin > 0).Select(r => r.RepeatMin)
            .DefaultIfEmpty(0).Max();

    /// <summary>The Remind less presets the settings offer: only ones slower than every enabled level alert's repeat.
    /// </summary>
    public ValueList<int> RelaxChoices
    {
        get
        {
            var c = AlertLimits.RelaxPresets.Where(p => p > RelaxFloor).ToValueList();
            return c.Count == 0 ? [(int)SettingsSpec.ActionRelax.Max] : c;
        }
    }

    /// <summary>The Mute… lengths a notification offers: <c>MuteMin</c> first, then the other presets.</summary>
    public ValueList<int> MuteChoices =>
        AlertLimits.MutePresets.Prepend(NotificationActions.MuteMin).Distinct().ToValueList();

    /// <summary>Whether Remind less would slow <paramref name="kind"/> (it repeats faster than
    /// <c>RelaxMin</c>).</summary>
    public bool CanRelax(AlertKind kind) =>
        this[kind].RepeatMin is > 0 and var r && r < NotificationActions.RelaxMin;

    // MARK: - SPEC §3 JSON

    /// <summary>The threshold's JSON key per kind (SPEC §3).</summary>
    static string ThresholdKey(AlertKind kind) => kind.Group switch
    {
        AlertGroup.Level => "mgdl",
        AlertGroup.Rate => "rate",
        _ => "min",
    };

    /// <summary>Any JSON value, read without ever failing: one malformed field can only lose itself.</summary>
    readonly record struct Loose(JsonElement? Value)
    {
        public Loose this[string key] =>
            Value is { ValueKind: JsonValueKind.Object } o && o.TryGetProperty(key, out var v) ? new(v) : default;

        public bool? Bool => Value?.ValueKind switch
        {
            JsonValueKind.True => true,
            JsonValueKind.False => false,
            _ => null,
        };
        public double? Number =>
            Value is { ValueKind: JsonValueKind.Number } n && n.TryGetDouble(out var d) && double.IsFinite(d)
                ? d : null;
        public string? String => Value is { ValueKind: JsonValueKind.String } s ? s.GetString() : null;
    }

    /// <summary>Lenient (a wearer's mirrored JSON, a file from another version): unknown keys are ignored, a missing or
    /// malformed field keeps its SPEC §3 default (only that field), every number is coerced to its schema format
    /// (<see cref="SettingsSpec"/>).</summary>
    static AlertSettings Read(Loose root)
    {
        // an `alerts` object's rules, each missing or bad field at its default (also the night set's)
        static ValueList<AlertRule> Rules(Loose alerts) =>
        [
            .. AlertKind.AllCases.Select(kind =>
            {
                var d = AlertRule.Defaults(kind);
                var p = alerts[kind.RawValue];
                return new AlertRule(
                    On: p["on"].Bool ?? d.On,
                    Threshold: p[ThresholdKey(kind)].Number is { } x
                        ? AlertLimits.Threshold(kind).Coerce(x) : d.Threshold,
                    RepeatMin: Whole(p["repeatMin"], SettingsSpec.AlertRepeat, d.RepeatMin),
                    Alarm: p["alarm"].Bool ?? d.Alarm);
            }),
        ];
        static int Whole(Loose value, NumberSpec limits, int fallback) =>
            value.Number is { } x ? (int)limits.Coerce(x) : fallback;
        static int Minute(Loose value, int fallback) =>
            value.Number is >= 0 and < 1440 and var x ? (int)x : fallback;
        static QuietRule Quiet(Loose value, QuietRule d, NumberSpec limits) =>
            new(On: value["on"].Bool ?? d.On, Min: value["min"].Number is { } x ? limits.Coerce(x) : d.Min);

        var d = new AlertSettings();
        var (night, actions, near, unanswered, sounds) = (
            root["night"], root["notificationActions"], root["persistence"], root["escalation"], root["sounds"]);
        var nightRules = Rules(night["alerts"]);
        return new AlertSettings
        {
            On = root["on"].Bool ?? d.On,
            Rules = Rules(root["alerts"]),
            Night = new()
            {
                On = night["on"].Bool ?? d.Night.On,
                From = Minute(night["from"], d.Night.From),
                To = Minute(night["to"], d.Night.To),
                // never off at night
                Rules = nightRules.With(AlertKind.VeryLow, nightRules[(int)AlertKind.VeryLow] with { On = true }),
                Set = night["set"].Bool ?? d.Night.Set,
            },
            MuteAfterInsulin = Quiet(root["muteAfterInsulin"], d.MuteAfterInsulin, SettingsSpec.MuteInsulin),
            MuteFallingHigh = Quiet(root["muteFallingHigh"], d.MuteFallingHigh, SettingsSpec.MuteFalling),
            MuteRisingLow = Quiet(root["muteRisingLow"], d.MuteRisingLow, SettingsSpec.MuteRising),
            MuteAfterCarbs = Quiet(root["muteAfterCarbs"], d.MuteAfterCarbs, SettingsSpec.MuteCarbs),
            Sounds = new()
            {
                Pack = sounds["pack"].String ?? d.Sounds.Pack,
                Kinds = sounds["kinds"].Value is { ValueKind: JsonValueKind.Object } kinds
                    ? kinds.EnumerateObject().Where(p => p.Value.ValueKind == JsonValueKind.String)
                        .DistinctBy(p => p.Name).ToValueMap(p => p.Name, p => p.Value.GetString()!)
                    : d.Sounds.Kinds,
                Shuffle = sounds["shuffle"].Bool ?? d.Sounds.Shuffle,
            },
            NotificationActions = new(
                MuteMin: Whole(actions["muteMin"], SettingsSpec.ActionMute, d.NotificationActions.MuteMin),
                RelaxMin: Whole(actions["relaxMin"], SettingsSpec.ActionRelax, d.NotificationActions.RelaxMin),
                BackMgdl: Whole(actions["backMgdl"], SettingsSpec.BackMgdl, d.NotificationActions.BackMgdl),
                BackMin: Whole(actions["backMin"], SettingsSpec.BackMin, d.NotificationActions.BackMin)),
            Persistence = new(
                LowMin: Whole(near["lowMin"], SettingsSpec.PersistLow, d.Persistence.LowMin),
                HighMin: Whole(near["highMin"], SettingsSpec.PersistHigh, d.Persistence.HighMin),
                MarginMgdl: Whole(near["marginMgdl"], SettingsSpec.PersistMargin, d.Persistence.MarginMgdl)),
            Escalation = new(
                On: unanswered["on"].Bool ?? d.Escalation.On,
                Min: Whole(unanswered["min"], SettingsSpec.EscalateMin, d.Escalation.Min),
                Follow: unanswered["follow"].Bool ?? d.Escalation.Follow),
            Pump = root["pump"].String is { } pump ? PumpAlertKind.Decode(pump) : d.Pump,
            SensorEnded = root["sensorEnded"].Bool ?? d.SensorEnded,
            Source = AlertSource.FromRawValue(root["source"].String) ?? d.Source,
            Rings = root["rings"].String is { } rings ? AlertRinger.Parse(rings) : d.Rings,
            RingsPump = root["ringsPump"].String ?? d.RingsPump,
            HighCheck = root["highCheck"].Bool ?? d.HighCheck,
        };
    }

    JsonObject Json()
    {
        static JsonObject Quiet(QuietRule r) => new() { ["on"] = r.On, ["min"] = r.Min };
        static JsonObject Alerts(Func<AlertKind, AlertRule> rule) =>
            new(AlertKind.AllCases.Select(k => KeyValuePair.Create(k.RawValue, (JsonNode?)new JsonObject
            {
                ["on"] = rule(k).On,
                [ThresholdKey(k)] = rule(k).Threshold,
                ["repeatMin"] = rule(k).RepeatMin,
                ["alarm"] = rule(k).Alarm,
            })));

        return new()
        {
            ["v"] = FormatVersion,
            ["on"] = On,
            ["alerts"] = Alerts(k => this[k]),
            ["muteAfterInsulin"] = Quiet(MuteAfterInsulin),
            ["muteFallingHigh"] = Quiet(MuteFallingHigh),
            ["muteRisingLow"] = Quiet(MuteRisingLow),
            ["muteAfterCarbs"] = Quiet(MuteAfterCarbs),
            ["sounds"] = new JsonObject
            {
                ["pack"] = Sounds.Pack,
                ["kinds"] = new JsonObject(Sounds.Kinds.Select(p => KeyValuePair.Create(p.Key, (JsonNode?)p.Value))),
                ["shuffle"] = Sounds.Shuffle,
            },
            ["notificationActions"] = new JsonObject
            {
                ["muteMin"] = NotificationActions.MuteMin,
                ["relaxMin"] = NotificationActions.RelaxMin,
                ["backMgdl"] = NotificationActions.BackMgdl,
                ["backMin"] = NotificationActions.BackMin,
            },
            ["night"] = new JsonObject
            {
                ["on"] = Night.On,
                ["from"] = Night.From,
                ["to"] = Night.To,
                ["set"] = Night.Set,
                ["alerts"] = Alerts(k => Night[k]),
            },
            ["persistence"] = new JsonObject
            {
                ["lowMin"] = Persistence.LowMin,
                ["highMin"] = Persistence.HighMin,
                ["marginMgdl"] = Persistence.MarginMgdl,
            },
            ["escalation"] = new JsonObject
            {
                ["on"] = Escalation.On,
                ["min"] = Escalation.Min,
                ["follow"] = Escalation.Follow,
            },
            ["pump"] = PumpAlertKind.Encode(Pump),
            ["sensorEnded"] = SensorEnded,
            ["source"] = Source.RawValue,
            ["rings"] = AlertRinger.Wire(Rings),
            ["ringsPump"] = RingsPump,
            ["highCheck"] = HighCheck,
        };
    }

    /// <summary>Lenient decode of stored / mirrored JSON; anything unreadable gives the defaults.</summary>
    public static AlertSettings Decode(ReadOnlySpan<byte> data)
    {
        try
        {
            using var doc = AlertJson.Parse(data);
            return Read(new(doc.RootElement));
        }
        // whatever is wrong with it (Swift's `try?`): alerts on, at their defaults
        catch (Exception)
        {
            return new();
        }
    }

    /// <summary>Canonical JSON (sorted keys): what is stored and mirrored.</summary>
    public byte[] Encoded() => AlertJson.Canonical(Json());
}

public static class AlertSets
{
    /// <summary>The list with <paramref name="kind"/>'s rule replaced.</summary>
    public static ValueList<AlertRule> With(this ValueList<AlertRule> rules, AlertKind kind, AlertRule rule) =>
        [.. rules.Select((r, i) => i == (int)kind ? rule : r)];

    /// <summary>Each once, in the enum's order: a Swift <c>Set</c>, equal to another with the same members.</summary>
    public static ValueList<T> AsSet<T>(this IEnumerable<T> items) where T : struct, Enum =>
        items.Distinct().Order().ToValueList();
}
