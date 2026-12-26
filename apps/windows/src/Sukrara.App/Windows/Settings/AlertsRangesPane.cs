// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Settings › Alerts (AlertsRangesPane.swift): alerts on/off; each kind as a row with its summary, which opens its
/// page (level, repeat, its sound with ▶, like an alarm, a test; the fast ones also the trend arrow, the same setting as
/// Readings'); the way to the ranges (Readings), kept apart from these levels; what is quiet right now with its ways out;
/// the night; <i>Automatic mute</i>; the sounds; <i>Do not disturb</i>; and <i>Fine-tuning</i>. The mirrored rules (each
/// kind's on / level / repeat but no data's, <i>Automatic mute</i>, the night) are read-only outside Custom; what isn't
/// mirrored (alerts on/off, no data, sounds, like an alarm, the notification's buttons) is this PC's.</summary>
static class AlertsRangesPane
{
    /// <summary>Windows' Settings › System › Notifications.</summary>
    public const string NotificationSettings = "ms-settings:notifications";
    /// <summary>Windows' Settings › System › Sound.</summary>
    public const string SoundSettings = "ms-settings:sound";

    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        // a pump user's *Where should your alerts ring?* and checklist: only on her own glucose
        var hers = !model.FollowsSomeoneElse();
        var sections = new List<SettingsSection>();
        if (model.Alerts.ReadError) sections.Add(ReadError(model));
        sections.AddRange(SharedSections.SettingsFrom(model));
        sections.Add(Kinds(host));
        if (ActiveNow(host) is { } active) sections.Add(active);
        if (hers && (model.HasPump || model.Alerts.Settings.Rings.Count > 0)) sections.Add(AlertSourcesSection.Of(model));
        if (hers && model.HasPump) sections.Add(HighCheck(model));
        sections.Add(Night(model));
        // #39: the wearer's very low nobody answered on their phone, escalated to this PC: only while their settings apply
        // (the wearer's alerts are mirrored), never where it does nothing (Appendix G finding 9)
        if (model is { SettingsFrom: SettingsFrom.Wearer, LinkSource: true }) sections.Add(Escalation(model));
        // SPEC §8: the wearer's pump alarms that ring here, this PC's own (never mirrored), while it follows someone
        if (model.LinkSource) sections.Add(TheirPump(model));
        sections.Add(AutomaticMute(model));
        sections.Add(Sounds(host));
        if (DoNotDisturb(host) is { } focus) sections.Add(focus);
        sections.Add(new SettingsSection([
            SharedSections.Link(model, new SettingsPage.FineTuning(), FineTuning.Summary(model.ShownAlerts)),
        ])
        { Id = "fine-tuning" });
        return new SettingsForm([.. sections]);
    }

    static SettingsSection ReadError(SettingsModel model) => new(
    [
        new NoticeRow(new NoticeContent(
            L10n.T("Alert settings couldn't be read. Sukrara keeps using the last ones it read."), Tone: NoticeTone.Error)
        {
            Buttons = [new Act(L10n.T("Reset alert settings"), model.Alerts.ResetToDefaults)],
        }),
    ])
    { Id = "read-error" };

    static SettingsSection Kinds(SettingsHost host)
    {
        var model = host.Model;
        var s = model.Alerts.Settings;
        return new SettingsSection(
        [
            new SwitchRow(L10n.T("Glucose alerts"), s.On, on => model.Alerts.Update(a => a with { On = on }))
            {
                Detail = L10n.T("On this PC. A phone or another computer keeps its own"), Settings = ["alerts.on"],
            },
            .. AlertKind.AllCases.Select(kind => KindRow(model, kind)),
            // SPEC §10: no data is quiet from the sensor's end on, and this tells instead: this PC's own
            new SwitchRow(L10n.T("Sensor ended"), s.SensorEnded, on =>
            {
                if (on) model.Alerts.Update(a => a with { SensorEnded = true });
                // off, nothing tells that the readings stopped after the sensor's end: it asks first
                else host.Ask(EndedOffQuestion(() => model.Alerts.Update(a => a with { SensorEnded = false })));
            })
            {
                Detail = s[AlertKind.NoData].On
                    ? L10n.T("When its readings stop after its end. Sounds like No data")
                    : L10n.T("When its readings stop after its end. No sound while No data is off"),
                Greyed = Greyed.Unless(s.On, L10n.T("Needs alerts on")), Settings = ["alerts.sensorEnded"],
            },
        ])
        {
            Title = L10n.T("Alerts"),
            // the levels stay apart from the ranges (as LibreLink keeps them); the way to the ranges
            Footer = L10n.T("The ranges colour the graph; these levels alert."),
            Buttons = [new Act(L10n.T("Ranges…"), () => model.Go(SettingsPane.Readings))],
        };
    }

    /// <summary>One alert: its switch, a summary of what applies, and the way to its page.</summary>
    static SwitchRow KindRow(SettingsModel model, AlertKind kind) => new(
        KindName(kind), model.ShownAlerts[kind].On,
        on => model.Alerts.Update(a => a.With(kind, a[kind] with { On = on })))
    {
        Detail = Summary(kind, model.ShownAlerts, model.Unit),
        From = Mirror(model, kind),
        Open = () => model.Open(new SettingsPage.Alert(kind)),
        Settings = ["alerts.kind.on"],
    };

    /// <summary>Where a mirrored rule comes from; null = this PC's own to change (no data's always is).</summary>
    internal static string? Mirror(SettingsModel model, AlertKind? kind = null) =>
        model.AlertsMirrored && kind != AlertKind.NoData ? model.MirrorSource : null;

    internal static Question EndedOffQuestion(Action off) => new(
        L10n.T("Turn off Sensor ended?"),
        L10n.T("Nothing will tell you when readings stop after the sensor's end. No data is already quiet by then."),
        [new Question.Answer(L10n.T("Turn off"), off)]);

    /// <summary>What is quiet right now, each with its ways out (the panel's blocks): Mute all, each side's mute, Repeat
    /// less.</summary>
    static SettingsSection? ActiveNow(SettingsHost host)
    {
        if (host.App is not { Alerts: { } alerts } app || alerts.Ui is { MuteAllUntil: null, Quiets.Count: 0 })
            return null;
        // the night's line is with the night's switch
        var blocks = AlertBlocks.Of(alerts.Ui with { NightUntil = null }, app.Now, app.Ask);
        return new SettingsSection(
        [
            .. app.AskFailed ? [new NoticeRow(AlertBlocks.AskFailed)] : Array.Empty<SettingsRow>(),
            .. blocks.Select(b => new TextRow(b.Title)
            {
                Id = $"now-{b.Id}", Detail = b.Text, Picture = new RowPicture.Glyph(b.Glyph), Buttons = b.Buttons,
            }),
        ])
        { Title = L10n.T("Active now") };
    }

    /// <summary>SPEC §9: a high that won't come down after her bolus asks her to check the set and ketones.</summary>
    static SettingsSection HighCheck(SettingsModel model) => new(
    [
        new SwitchRow(
            L10n.T("High that won't come down"), model.Alerts.Settings.HighCheck,
            on => model.Alerts.Update(a => a with { HighCheck = on }))
        {
            Detail = L10n.T(
                "After your bolus, asks you once to check the set and ketones when a high isn't coming down. Never a dose."),
            Settings = ["alerts.highCheck"],
        },
    ])
    { Id = "high-check" };

    /// <summary>Night alerts (#38): the switch, its hours, and every alert's night rule (very low always on).</summary>
    static SettingsSection Night(SettingsModel model)
    {
        // never set, it shows the day's: what it would begin with
        var n = model.ShownAlerts.NightOrDay;
        var off = Greyed.BySwitch(n.On);
        TimeRow Hour(string label, int minute, string setting, Func<NightSettings, int, NightSettings> put) =>
            new(label, minute, m => model.Alerts.Update(a => a with { Night = put(a.Night, m) }))
            {
                Greyed = off ?? Greyed.Theirs(model.AlertsMirrored),
                Says = off is null,
                Settings = [setting],
            };
        return new SettingsSection(
        [
            new SwitchRow(
                L10n.T("Night alerts"), n.On,
                on => model.Alerts.Update(a => a.TurnNight(on)))
            {
                Detail = !model.AlertsMirrored && model.ShownAlerts.NightIsAsDay
                    ? L10n.T("Starts as a copy of your alerts by day. Change what should be different at night.")
                    : L10n.T("Their own levels, repeats and sound for the hours you sleep"),
                From = Mirror(model),
                Settings = ["alerts.night.on"],
            },
            Hour(L10n.T("Starts"), n.From, "alerts.night.from", (x, m) => x with { From = m }),
            Hour(L10n.T("Ends"), n.To, "alerts.night.to", (x, m) => x with { To = m }),
            // the page of each opens also while the night alerts are off: what is there, greyed too
            .. AlertKind.AllCases.Select(kind => new PageRow(
                KindName(kind), () => model.Open(new SettingsPage.AtNight(kind)))
            {
                Id = $"night-{kind.RawValue}", Detail = NightSummary(kind, n, model.Unit), Greyed = off, Says = false,
            }),
        ])
        {
            Title = L10n.T("Night alerts"),
            Footer = L10n.T(
                "Very low always alerts at night. Automatic mute, the waits near an alert level, the notification's buttons and the sounds are the same day and night."),
        };
    }

    static SettingsSection Escalation(SettingsModel model) => new(
    [
        new SwitchRow(
            L10n.T("When they don't answer a very low"), model.Alerts.Settings.Escalation.Follow,
            on => model.Alerts.Update(a => a with { Escalation = a.Escalation with { Follow = on } }))
        {
            Detail = L10n.T(
                "Alert me, also when muted here, if nobody answers it on their phone: “Very low · no response”."),
            Settings = ["alerts.escalation.follow"],
        },
    ])
    { Title = L10n.T("If a very low gets no answer") };

    /// <summary><i>Their pump</i> (SPEC §8): one switch per kind of the wearer's pump alarms, titled by its notification's
    /// headline; the first three (insulin isn't going in) are on by default.</summary>
    static SettingsSection TheirPump(SettingsModel model)
    {
        var s = model.Alerts.Settings;
        var off = Greyed.Unless(s.On, L10n.T("Needs alerts on"));
        return new SettingsSection([.. PumpAlertKind.AllCases.Select(kind => new SwitchRow(
            PumpKindName(kind), s.Pump.Contains(kind),
            on => model.Alerts.Update(a => a with
            {
                Pump = on ? [.. a.Pump, kind] : [.. a.Pump.Where(k => k != kind)],
            }))
        {
            Detail = kind == PumpAlertKind.Stopped
                ? L10n.T("Also an empty battery, an expired pod or a set that came off") : null,
            Greyed = off, Says = false, Settings = ["alerts.pump"],
        })])
        {
            Title = L10n.T("Their pump"),
            Greyed = off,
            Footer = L10n.T(
                "Their pump already alerts them. These alert you here; the first three mean insulin isn't going in."),
        };
    }

    /// <summary>A pump alarm kind's name: its notification's headline (contracts/alerts/copy.json <c>pump_headline</c>).
    /// </summary>
    internal static string PumpKindName(PumpAlertKind k) => k switch
    {
        PumpAlertKind.Stopped => L10n.T("Insulin stopped"),
        PumpAlertKind.Blocked => L10n.T("Insulin flow blocked"),
        PumpAlertKind.Empty => L10n.T("No insulin left"),
        PumpAlertKind.InsulinLow => L10n.T("Insulin low"),
        PumpAlertKind.BatteryLow => L10n.T("Pump battery low"),
        PumpAlertKind.Automation => L10n.T("Automation off"),
        _ => L10n.T("Fingerstick needed"),
    };

    /// <summary>Each quiet rule: its switch, its length while on (<i>For 15 min</i>) or <i>Off</i>, and the way to its page.
    /// </summary>
    static SettingsSection AutomaticMute(SettingsModel model) => new(
    [
        .. QuietRuleKind.AllCases.Select(which => new SwitchRow(
            which.Name, which.In(model.ShownAlerts).On,
            on => model.Alerts.Update(a => which.Put(a, which.In(a) with { On = on })))
        {
            Detail = which.Summary(which.In(model.ShownAlerts)), From = Mirror(model),
            Open = () => model.Open(new SettingsPage.AutomaticMute(which)), Settings = [$"{which.SchemaId}.on"],
        }),
    ])
    { Title = L10n.T("Automatic mute") };

    static SettingsSection Sounds(SettingsHost host)
    {
        var model = host.Model;
        var s = model.Alerts.Settings.Sounds;
        void Put(Func<AlertSoundSettings, AlertSoundSettings> change) =>
            model.Alerts.Update(a => a with { Sounds = change(a.Sounds) });
        var rows = new List<SettingsRow>
        {
            PickerRow.Of(
                L10n.T("Sound pack"), SettingsSpec.Options["soundPack"], PackName, s.Pack,
                pack => Put(x => x with { Pack = pack })) with
            {
                Detail = L10n.T("What every alert sounds like, unless it has its own"),
                Button = PreviewButton(host, s.Pack, AlertKind.Low), Settings = ["alerts.sounds.pack"],
            },
            new SwitchRow(L10n.T("Different sound each time"), s.Shuffle, on => Put(x => x with { Shuffle = on }))
            {
                Detail = L10n.T("The pack has several for each alert"), Settings = ["alerts.sounds.shuffle"],
            },
            new TextRow(L10n.T("Notifications"))
            {
                Detail = L10n.T("Whether they show, and what the lock screen says, is in Windows' settings"),
                Buttons = [new Act(L10n.T("Notification settings…"), () => host.OpenLink(NotificationSettings))],
            },
        };
        // the panel's warning, hidden on purpose: said here, with the way back
        if (model.QuietWarningHidden)
            rows.Add(new TextRow(L10n.T("Alert notifications or sounds are off in Windows"))
            {
                Detail = L10n.T("The panel doesn't warn about it"),
                Picture = new RowPicture.Glyph("\uE7ED"),
                Buttons = [new Act(L10n.T("Show warning"), model.ShowQuietWarning)],
                Settings = ["alerts.quietHidden"],
            });
        return new SettingsSection([.. rows]) { Title = L10n.T("Sounds") };
    }

    /// <summary>Where Sukrara stands with <i>Do not disturb</i> (#184); null = this run posts no notifications.</summary>
    internal static SettingsSection? DoNotDisturb(SettingsHost host)
    {
        if (host.Model.FocusStatus is not { } status) return null;
        var rows = new List<SettingsRow>
        {
            new SwitchRow(
                L10n.T("Let Sukrara through"),
                status is FocusStatus.Through or FocusStatus.NotAsked or FocusStatus.TurnedOff, host.LetThrough)
            {
                Detail = status.Detail,
                Greyed = Greyed.Unless(status != FocusStatus.Unavailable, L10n.T("Needs Windows 11")),
                Settings = ["alerts.throughFocus"],
            },
        };
        if (status == FocusStatus.NotAsked)
            rows.Add(new NoticeRow(new NoticeContent(status.Statement)
            {
                Buttons = [new(L10n.T("Ask me again"), () => host.LetThrough(true)), OpenNotificationSettings(host)],
            }));
        if (status == FocusStatus.TurnedOff)
            rows.Add(new NoticeRow(new NoticeContent(status.Statement) { Buttons = [OpenNotificationSettings(host)] }));
        return new SettingsSection([.. rows]) { Title = L10n.T("Do not disturb") };
    }

    internal static Act OpenNotificationSettings(SettingsHost host) =>
        new(L10n.T("Open notification settings"), () => host.OpenLink(NotificationSettings));

    /// <summary>▶: plays <paramref name="pack"/>'s sound for <paramref name="kind"/> once.</summary>
    internal static Act PreviewButton(SettingsHost host, string pack, AlertKind kind) =>
        new(L10n.T("Play"), () => host.Play?.Invoke(pack, kind))
        {
            Spoken = L10n.F($"Play {PackName(pack)}"),
            Greyed = Greyed.Unless(pack != "none", L10n.T("No sound is chosen"))
                ?? Greyed.Unless(host.Play != null, L10n.T("This is a trial run: it makes no sound")),
        };

    /// <summary>"Always on · Up to 55 mg/dL · every 5 min · like an alarm", "Off" (one alert's night rule).</summary>
    internal static string NightSummary(AlertKind kind, NightSettings n, GlucoseUnit unit)
    {
        // the sounds are the same day and night: not spoken of here
        List<string> parts = [.. RuleParts(kind, n[kind], unit)];
        if (n[kind].Alarm) parts.Add(L10n.T("like an alarm"));
        if (kind == AlertKind.VeryLow) parts.Insert(0, L10n.T("Always on"));
        return string.Join(" · ", parts);
    }

    /// <summary>"Below 70 mg/dL · every 5 min · Quest · like an alarm" (what applies; very low "Up to 55 mg/dL").</summary>
    internal static string Summary(AlertKind kind, AlertSettings s, GlucoseUnit unit)
    {
        var pack = s.SoundPack(kind);
        // her Alert sources (SPEC §2): a kind they quiet says so instead of its sound; like an alarm only where it stays
        var ring = s.Ring(kind);
        List<string> parts =
        [
            .. RuleParts(kind, s[kind], unit),
            ring == AlertRing.Silent ? L10n.T("without sound (Where should your alerts ring?)")
                : pack == "none" ? L10n.T("silent") : PackName(pack),
        ];
        if (ring == AlertRing.Alarm) parts.Add(L10n.T("like an alarm"));
        return string.Join(" · ", parts);
    }

    /// <summary>"Off" if it is, when it alerts and how often.</summary>
    static IEnumerable<string> RuleParts(AlertKind kind, AlertRule r, GlucoseUnit unit)
    {
        if (!r.On) yield return L10n.T("Off");
        var (level, symbol) = (unit.Format((int)r.Threshold), unit.Symbol);
        yield return kind.Group switch
        {
            AlertGroup.Rate => L10n.F($"Faster than {unit.RateText(r.Threshold)} {unit.RateSymbol}"),
            AlertGroup.NoData => L10n.F($"After {Durations.Text((int)r.Threshold)} without data"),
            _ when kind == AlertKind.Low => L10n.F($"Below {level} {symbol}"),
            _ when kind == AlertKind.VeryLow => L10n.F($"Up to {level} {symbol}"),
            _ => L10n.F($"From {level} {symbol}"),
        };
        yield return r.RepeatMin == 0 ? L10n.T("once") : L10n.F($"every {Durations.Text(r.RepeatMin)}");
    }

    internal static string KindName(AlertKind k) => k switch
    {
        AlertKind.VeryLow => L10n.T("Very low"),
        AlertKind.Low => L10n.T("Low"),
        AlertKind.High => L10n.T("High"),
        AlertKind.VeryHigh => L10n.T("Very high"),
        AlertKind.ExtremelyHigh => L10n.T("Extremely high"),
        AlertKind.FallingFast => L10n.T("Falling fast"),
        AlertKind.RisingFast => L10n.T("Rising fast"),
        _ => L10n.T("No data"),
    };

    internal static string PackName(string p) => p switch
    {
        "system" => L10n.T("System sound"),
        "none" => L10n.T("No sound"),
        _ => char.ToUpperInvariant(p[0]) + p[1..],
    };

    /// <summary>The number format of the setting <paramref name="id"/>; null = it has none.</summary>
    internal static NumberSpec? Format(string id) =>
        SettingsSpec.Settings.FirstOrDefault(s => s.Id == id)?.Number is { } number
            ? SettingsSpec.Numbers.GetValueOrDefault(number) : null;
}

/// <summary>The quiet rules (SPEC §2), in the page's order: the two after a treatment, then the pair that follow the
/// readings back into range (their minutes are <i>Back in range within</i>).</summary>
enum QuietRuleKind { AfterInsulin, AfterCarbs, FallingHigh, RisingLow }

static class QuietRuleKinds
{
    extension(QuietRuleKind which)
    {
        public QuietRule In(AlertSettings s) => which switch
        {
            QuietRuleKind.AfterInsulin => s.MuteAfterInsulin,
            QuietRuleKind.AfterCarbs => s.MuteAfterCarbs,
            QuietRuleKind.FallingHigh => s.MuteFallingHigh,
            _ => s.MuteRisingLow,
        };

        public AlertSettings Put(AlertSettings s, QuietRule rule) => which switch
        {
            QuietRuleKind.AfterInsulin => s with { MuteAfterInsulin = rule },
            QuietRuleKind.AfterCarbs => s with { MuteAfterCarbs = rule },
            QuietRuleKind.FallingHigh => s with { MuteFallingHigh = rule },
            _ => s with { MuteRisingLow = rule },
        };

        /// <summary>Its settings in the schema: <c>….on</c> and <c>….min</c>.</summary>
        public string SchemaId => which switch
        {
            QuietRuleKind.AfterInsulin => "alerts.muteAfterInsulin",
            QuietRuleKind.AfterCarbs => "alerts.muteAfterCarbs",
            QuietRuleKind.FallingHigh => "alerts.muteFallingHigh",
            _ => "alerts.muteRisingLow",
        };

        /// <summary>The format of its minutes.</summary>
        public NumberSpec Minutes => which switch
        {
            QuietRuleKind.AfterInsulin => SettingsSpec.MuteInsulin,
            QuietRuleKind.AfterCarbs => SettingsSpec.MuteCarbs,
            QuietRuleKind.FallingHigh => SettingsSpec.MuteFalling,
            _ => SettingsSpec.MuteRising,
        };

        bool ByTrend => which is QuietRuleKind.FallingHigh or QuietRuleKind.RisingLow;

        public string Name => which switch
        {
            QuietRuleKind.AfterInsulin => L10n.T("Mute highs after insulin"),
            QuietRuleKind.AfterCarbs => L10n.T("Mute lows after carbs"),
            QuietRuleKind.FallingHigh => L10n.T("Mute highs falling back into range"),
            _ => L10n.T("Mute lows rising back into range"),
        };

        /// <summary>The minutes' label: how long after a treatment, or how soon it must be back in range.</summary>
        public string MinutesLabel => which.ByTrend ? L10n.T("Back in range within") : L10n.T("How long");

        /// <summary>What the rule does.</summary>
        public string Explanation => which switch
        {
            QuietRuleKind.AfterInsulin => L10n.T(
                "Rapid insulin you log mutes every high and rising fast alert while it starts working. If glucose is still high after that, it alerts at once."),
            QuietRuleKind.AfterCarbs => L10n.T(
                "Carbs you log mute low and falling fast alerts while they work, and very low too on the phone that gets your glucose. A phone or PC that follows you still alerts on a very low."),
            QuietRuleKind.FallingHigh => L10n.T(
                "While the last readings show glucose clearly falling back into range in time, high and very high alerts wait. They come at once if it stalls or the readings stop."),
            _ => L10n.T(
                "While the last readings show glucose clearly rising back into range in time, low alerts wait. They come at once if it stalls or the readings stop. A very low waits only on the phone that gets your glucose, never its first alert."),
        };

        /// <summary>The row's summary: "For 1 h", "Back in range within 20 min", or "Off" (never the rule's name again).
        /// </summary>
        public string Summary(QuietRule rule)
        {
            var length = Durations.Text((int)rule.Min);
            return !rule.On ? L10n.T("Off")
                : which.ByTrend ? L10n.F($"Back in range within {length}") : L10n.F($"For {length}");
        }
    }
}

/// <summary>A quiet rule's page: its switch, its minutes (greyed while off) and what it does; read-only while the wearer's
/// rules apply.</summary>
static class QuietDetails
{
    public static SettingsForm Form(SettingsModel model, QuietRuleKind which)
    {
        var rule = which.In(model.ShownAlerts);
        var from = AlertsRangesPane.Mirror(model);
        void Put(Func<QuietRule, QuietRule> change) =>
            model.Alerts.Update(a => which.Put(a, change(which.In(a))));
        return new SettingsForm(
        [
            new SettingsSection(
            [
                new SwitchRow(which.Name, rule.On, on => Put(r => r with { On = on }))
                {
                    From = from, Settings = [$"{which.SchemaId}.on"],
                },
                new NumberRow(which.MinutesLabel, which.Minutes, rule.Min, v => Put(r => r with { Min = v }))
                {
                    From = from, Greyed = from is null ? Greyed.BySwitch(rule.On) : null, Says = false,
                    Settings = [$"{which.SchemaId}.min"],
                },
            ]) { Id = "rule", Footer = which.Explanation },
        ]);
    }
}

/// <summary>An alert's page: when it alerts (level, repeat; read-only while the wearer's rules apply), for <i>Falling
/// fast</i> and <i>Rising fast</i> the trend arrow they read, its sound with ▶, like an alarm, and a test.</summary>
static class AlertDetails
{
    public static SettingsForm Form(SettingsHost host, AlertKind kind)
    {
        var model = host.Model;
        var shown = model.ShownAlerts[kind];
        var from = AlertsRangesPane.Mirror(model, kind);
        void Put(Func<AlertRule, AlertRule> change) => model.Alerts.Update(a => a.With(kind, change(a[kind])));
        var sections = new List<SettingsSection>
        {
            new(
            [
                new SwitchRow(
                    L10n.F($"{AlertsRangesPane.KindName(kind)} alert"), shown.On, on => Put(r => r with { On = on }))
                {
                    From = from, Settings = ["alerts.kind.on"],
                },
                LevelRow(
                    model, kind, $"alerts.threshold.{kind.RawValue}", shown.Threshold, k => model.ShownAlerts[k],
                    v => Put(r => r with { Threshold = v })) with { From = from },
                new NumberRow(
                    L10n.T("Repeat every"), SettingsSpec.AlertRepeat, shown.RepeatMin,
                    v => Put(r => r with { RepeatMin = (int)v }))
                {
                    Detail = L10n.T("While it goes on and nobody answers"), From = from,
                    Settings = ["alerts.kind.repeat"],
                },
            ])
            {
                Id = "when",
                Footer = from is null ? null
                    : L10n.T("When it alerts follows their rules. Choose This PC's own to change it on this PC."),
            },
        };
        if (kind.Group == AlertGroup.Rate) sections.Add(TrendSource(model));
        sections.Add(Sound(host, kind));
        return new SettingsForm([.. sections]);
    }

    /// <summary>An alert's level with the values it makes count, by day or at night.</summary>
    /// <param name="rules">The other alerts' rules, which bound this one's values.</param>
    internal static NumberRow LevelRow(
        SettingsModel model, AlertKind kind, string setting, double level, Func<AlertKind, AlertRule> rules,
        Action<double> set) => new(L10n.T("Alert level"), AlertsRangesPane.Format(setting)!, level, set)
        {
            Unit = model.Unit,
            Settings = [setting],
            Span = v => RangeSpans.Text(
                RangeSpans.OfAlert(kind, k => k == kind ? new AlertRule(On: true, Threshold: v, RepeatMin: 0) : rules(k)),
                model.Unit),
        };

    /// <summary>The same choice as Readings › Trend arrow (<c>SettingsModel.Trend</c>, one store, never a copy).</summary>
    static SettingsSection TrendSource(SettingsModel model)
    {
        var pump = model.PumpArrows();
        return new SettingsSection(
        [
            PickerRow.Of(
                L10n.T("How the trend is calculated"), TrendSetting.Own, s => TrendArrowSection.Name(s, pump), model.Trend,
                s => model.Trend = s) with
            {
                From = model.Editable ? null : model.MirrorSource,
                Greyed = model.Editable
                    ? Greyed.Unless(!model.TrendSame, TrendArrowSection.SameReason(pump)) : null,
                Settings = ["glucose.trend"],
            },
        ])
        {
            Title = L10n.T("Trend arrow"),
            Footer = L10n.T(
                "The same choice as Readings › Trend arrow: every arrow and spoken trend follow it too."),
        };
    }

    static SettingsSection Sound(SettingsHost host, AlertKind kind)
    {
        var model = host.Model;
        var s = model.Alerts.Settings;
        // "" = the same as the pack
        ValueList<string> packs = ["", .. SettingsSpec.Options["soundPack"]];
        return new SettingsSection(
        [
            PickerRow.Of(
                L10n.T("Sound"), packs, p => p.Length == 0 ? L10n.T("Same as the pack") : AlertsRangesPane.PackName(p),
                s.Sounds.Kinds.GetValueOrDefault(kind.RawValue) ?? "", p => model.Alerts.Update(a => a with
                {
                    Sounds = a.Sounds with
                    {
                        Kinds = p.Length == 0
                            ? a.Sounds.Kinds.Without(kind.RawValue) : a.Sounds.Kinds.With(kind.RawValue, p),
                    },
                })) with
            {
                Button = AlertsRangesPane.PreviewButton(host, s.SoundPack(kind), kind), Settings = ["alerts.kind.sound"],
            },
            new SwitchRow(
                L10n.T("Like an alarm"), s[kind].Alarm,
                on => model.Alerts.Update(a => a.With(kind, a[kind] with { Alarm = on })))
            {
                Detail = L10n.T(
                    "Stays on screen and rings until you answer it. It is as loud as this PC, and silent when it's muted"),
                Settings = ["alerts.kind.alarm"],
            },
            .. NightRow(model, kind),
            .. TestRows(host, kind),
        ])
        { Title = L10n.T("Sound") };
    }

    /// <summary>Right under <i>Like an alarm</i> while night alerts are on: how the alert comes at night, and the way to its
    /// page there. So whoever takes the alarm off by day sees whether the night loses it too (#405).</summary>
    static IEnumerable<SettingsRow> NightRow(SettingsModel model, AlertKind kind)
    {
        if (model.ShownAlerts.AtNightOf(kind, setHere: model.Alerts.Settings.Night.IsSet) is { } night)
            yield return new PageRow(Line(night), () => model.Open(new SettingsPage.AtNight(kind))) { Id = "at-night" };
    }

    internal static string Line(AtNight night) => night switch
    {
        AtNight.Too => L10n.T("At night too"),
        AtNight.TooNotification => L10n.T("At night too: a notification"),
        AtNight.Alarm => L10n.T("At night: like an alarm"),
        AtNight.Notification => L10n.T("At night: a notification"),
        _ => L10n.T("At night: off"),
    };

    /// <summary><i>Send test alert</i> and, once pressed, how it went: <i>Sent</i>, or what keeps it silent with the step
    /// that changes it. Never before: a silent PC may be the person's choice (FEATURES.md "Quiet alerts on purpose").
    /// </summary>
    static IEnumerable<SettingsRow> TestRows(SettingsHost host, AlertKind kind)
    {
        var model = host.Model;
        bool? shown = model.Tested is { } t && t.Kind == kind ? t.Shown : null;
        var hold = shown == true ? model.TestAlertHold(kind) : null;
        yield return new TextRow(L10n.T("Test alert"))
        {
            Detail = L10n.T("A real notification titled “Test”. Nothing is muted or logged"),
            Value = shown == true && hold is null ? L10n.T("Sent") : null,
            Buttons =
            [
                new Act(L10n.T("Send test alert"), () => host.SendTest(kind))
                {
                    Greyed = host.App?.NoTestAlert is { } why ? new Greyed(why) : null,
                },
            ],
        };
        if (shown == false)
            yield return new NoticeRow(
                new NoticeContent(L10n.T("The test alert couldn't be shown"), Tone: NoticeTone.Error)
                {
                    Buttons = [AlertsRangesPane.OpenNotificationSettings(host)],
                });
        if (hold is not null)
            yield return new NoticeRow(new NoticeContent(
                hold.Title, Tone: hold is TestAlertHold.NoSound or TestAlertHold.DoNotDisturb ? NoticeTone.Note : NoticeTone.Warning)
            {
                Buttons = hold switch
                {
                    TestAlertHold.Notifications or TestAlertHold.DoNotDisturb =>
                        [AlertsRangesPane.OpenNotificationSettings(host)],
                    TestAlertHold.Sound =>
                        [new Act(L10n.T("Open sound settings"), () => host.OpenLink(AlertsRangesPane.SoundSettings))],
                    // the choice is the row above
                    _ => [],
                },
            });
    }
}

/// <summary>A night alert's page: on (very low always), its level and repeat at night (read-only while the wearer's rules
/// apply) and like an alarm.</summary>
static class NightDetails
{
    public static SettingsForm Form(SettingsModel model, AlertKind kind)
    {
        var night = model.ShownAlerts.NightOrDay;
        var shown = night[kind];
        var from = AlertsRangesPane.Mirror(model, kind);
        var off = Greyed.Unless(night.On, L10n.T("Needs night alerts on"));
        void Put(Func<AlertRule, AlertRule> change) => model.Alerts.Update(a => a.ChangeNight(kind, change));
        return new SettingsForm(
        [
            new SettingsSection(
            [
                new SwitchRow(
                    L10n.F($"{AlertsRangesPane.KindName(kind)} alert at night"), shown.On,
                    on => Put(r => r with { On = on }))
                {
                    // the safety net can't be off at night
                    From = kind == AlertKind.VeryLow ? L10n.T("always at night") : from, Greyed = off, Says = false,
                    Settings = ["alerts.night.kind.on"],
                },
                AlertDetails.LevelRow(
                    model, kind, $"alerts.night.threshold.{kind.RawValue}", shown.Threshold, k => night[k],
                    v => Put(r => r with { Threshold = v })) with { From = from, Greyed = off, Says = false },
                new NumberRow(
                    L10n.T("Repeat every"), SettingsSpec.AlertRepeat, shown.RepeatMin,
                    v => Put(r => r with { RepeatMin = (int)v }))
                {
                    From = from, Greyed = off, Says = false, Settings = ["alerts.night.kind.repeat"],
                },
                new SwitchRow(
                    L10n.T("Like an alarm"), shown.Alarm, on => Put(r => r with { Alarm = on }))
                {
                    Greyed = off, Says = false, Settings = ["alerts.night.kind.alarm"],
                },
            ])
            {
                Id = "night", Greyed = off,
                Footer = L10n.T("Applies only between the night alerts' start and end."),
            },
        ]);
    }
}

/// <summary>Alerts › Fine-tuning (docs/35): the rows rarely touched, out of the main page: the waits and margin near a level
/// (SPEC §1 #37, mirrored: read-only outside Custom) and what the notification's buttons offer (this PC's).</summary>
static class FineTuning
{
    public static SettingsForm Form(SettingsModel model) => new([NearALevel(model), FromTheNotification(model)]);

    static SettingsSection NearALevel(SettingsModel model)
    {
        var p = model.ShownAlerts.Persistence;
        NumberRow Row(
            string label, NumberSpec format, int value, string setting,
            Func<PersistenceSettings, int, PersistenceSettings> put) =>
            new(label, format, value, v => model.Alerts.Update(a => a with { Persistence = put(a.Persistence, (int)v) }))
            {
                From = AlertsRangesPane.Mirror(model),
                Unit = model.Unit,
                Settings = [$"alerts.persistence.{setting}"],
            };
        return new SettingsSection(
        [
            Row(L10n.T("Low alerts wait"), SettingsSpec.PersistLow, p.LowMin, "lowMin", (x, v) => x with { LowMin = v }),
            Row(L10n.T("High alerts wait"), SettingsSpec.PersistHigh, p.HighMin, "highMin", (x, v) => x with { HighMin = v }),
            Row(
                L10n.T("Ignore bounces within"), SettingsSpec.PersistMargin, p.MarginMgdl, "marginMgdl",
                (x, v) => x with { MarginMgdl = v }),
        ])
        {
            Title = L10n.T("Near an alert level"),
            Footer = L10n.T(
                "A low or a high alerts only once glucose has been out of range this long in a row. Very low and extremely high never wait. A bounce back into range smaller than the margin is the same episode: no new first alert, and its treatments still count."),
        };
    }

    static SettingsSection FromTheNotification(SettingsModel model)
    {
        var n = model.Alerts.Settings.NotificationActions;
        void Put(Func<NotificationActionSettings, NotificationActionSettings> change) =>
            model.Alerts.Update(a => a with { NotificationActions = change(a.NotificationActions) });
        var choices = model.Alerts.Settings.RelaxChoices;
        return new SettingsSection(
        [
            new NumberRow(
                L10n.T("Mute first offers"), SettingsSpec.ActionMute, n.MuteMin, v => Put(x => x with { MuteMin = (int)v }))
            {
                Settings = ["alerts.actions.muteMin"],
            },
            PickerRow.Of(
                L10n.T("Repeat less: every"), choices.Contains(n.RelaxMin) ? choices : [n.RelaxMin, .. choices],
                Durations.Text, n.RelaxMin, v => Put(x => x with { RelaxMin = v })) with
            {
                Settings = ["alerts.actions.relaxMin"],
            },
            new NumberRow(
                L10n.T("Back in range by"), SettingsSpec.BackMgdl, n.BackMgdl, v => Put(x => x with { BackMgdl = (int)v }))
            {
                Unit = model.Unit, Settings = ["alerts.actions.backMgdl"],
            },
            new NumberRow(L10n.T("For at least"), SettingsSpec.BackMin, n.BackMin, v => Put(x => x with { BackMin = (int)v }))
            {
                Settings = ["alerts.actions.backMin"],
            },
        ])
        {
            Title = L10n.T("From the notification"),
            Footer = L10n.T(
                "Mute and Repeat less end once the value is back inside the alert level by this margin for this long."),
        };
    }

    /// <summary>"Waits near an alert level: lows Off, highs 15 min · Mute 30 min": what the page holds.</summary>
    internal static string Summary(AlertSettings s)
    {
        var low = NumberSettingRow.Word(SettingsSpec.PersistLow, s.Persistence.LowMin);
        var high = NumberSettingRow.Word(SettingsSpec.PersistHigh, s.Persistence.HighMin);
        var mute = NumberSettingRow.Word(SettingsSpec.ActionMute, s.NotificationActions.MuteMin);
        return L10n.F($"Waits near an alert level: lows {low}, highs {high} · Mute {mute}");
    }
}
