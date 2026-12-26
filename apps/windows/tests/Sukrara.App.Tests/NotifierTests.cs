// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

public sealed class NotifierTests
{
    readonly FakeClock clock = new();
    readonly FakeCenter center = new();
    readonly FakePlayer player = new();
    ValueSet<string> failed = [];

    static readonly string level = AlertNotificationIDs.NotificationID(AlertGroup.Level);

    AlertFiring Firing(AlertKind kind, double mgdl = 62, double? rate = -1.5, int treated = 0) =>
        new("abc", kind, clock.Now, 70, N: 1, treated, new GlucoseSample(clock.Now, mgdl, rate));

    Notifier Notifier(
        AppLanguage lang = AppLanguage.En, AlertSettings? settings = null, bool throughFocus = false,
        FakeCenter? center = null) =>
        new(center ?? this.center, player, () => settings ?? new(), new AlertText(lang), clock,
            throughFocus: () => throughFocus)
        {
            OnFailedSteps = steps => failed = steps,
        };

    static AlertSettings With(AlertKind kind, Func<AlertRule, AlertRule> change)
    {
        var s = new AlertSettings();
        return s.With(kind, change(s[kind]));
    }

    const string Alert = AlertNotificationIDs.AlertCategory;

    IEnumerable<InterruptionLevel> Levels => center.Added.Select(r => r.Content.Level);

    // MARK: the buttons

    static ValueList<NotificationCategory> Categories(AppLanguage lang = AppLanguage.En) =>
        App.Notifier.Categories(new(lang));

    static NotificationCategory Category(string id, AppLanguage lang = AppLanguage.En) =>
        Categories(lang).Single(c => c.Id == id);

    [Fact]
    public void CategoryIDsAreTheAppOnes()
    {
        string[] plain =
        [
            "app.mauri.sukrara.alert", "app.mauri.sukrara.alert.relaxed", "app.mauri.sukrara.alert.muteOnly",
            "app.mauri.sukrara.muted",
        ];
        // and the wearer's pump alarms' (SPEC §8) and *Sensor ended*'s (SPEC §10), without actions; the unexplained-high
        // checklist's (SPEC §9); Windows': a test's, and
        // the ones that say Sukrara stopped, or was updated and doesn't watch
        Assert.Equal(
            [
                .. plain, .. plain.Select(p => p + ".treatment"), .. plain.SkipLast(1).Select(p => p + ".update"),
                AlertNotificationIDs.PumpCategory, AlertNotificationIDs.HighCheckCategory,
                AlertNotificationIDs.SensorEndedCategory, "app.mauri.sukrara.test", "app.mauri.sukrara.stopped",
                LastWord.Category,
                UpdateNotice.Category, UpdateNotice.PageCategory, UpdateNotice.StoreCategory,
            ],
            Categories().Select(c => c.Id).ToHashSet());
        static IEnumerable<string> Actions(string id) => Category(id).Actions.Select(a => a.Id);
        Assert.Empty(Actions(AlertNotificationIDs.PumpCategory));
        Assert.Empty(Actions(AlertNotificationIDs.SensorEndedCategory));
        Assert.Equal(
            [AlertNotificationIDs.HighCheckChangedAction, AlertNotificationIDs.HighCheckOffAction],
            Actions(AlertNotificationIDs.HighCheckCategory));
        foreach (var id in new[]
                 {
                     AlertNotificationIDs.HighCheckCategory, AlertNotificationIDs.PumpCategory,
                     AlertNotificationIDs.SensorEndedCategory,
                 })
            Assert.True(Category(id).Dismissal, id);
        // the order everywhere: Repeat less / as usual, then Mute; the muted note only Unmute (no Change time)
        Assert.Equal([AlertNotificationIDs.RemindLessAction, AlertNotificationIDs.MuteAction], Actions(plain[0]));
        Assert.Equal([AlertNotificationIDs.RemindAsUsualAction, AlertNotificationIDs.MuteAction], Actions(plain[1]));
        Assert.Equal([AlertNotificationIDs.UnmuteAction], Actions(plain[3]));
    }

    /// <summary>The owner's review, 2026-11-14: no notification action has an ellipsis, in English or Spanish. And no more
    /// than the five buttons Windows shows.</summary>
    [Fact]
    public void NoActionTitleHasAnEllipsis()
    {
        foreach (var c in AppLanguage.AllCases.SelectMany(Categories))
        {
            Assert.InRange(c.Actions.Count, 0, 5);
            Assert.All(c.Actions, a => Assert.DoesNotMatch(@"…|\.\.\.", a.Title));
        }
    }

    /// <summary>The <c>.treatment</c> categories have <i>Treatment</i> first, which brings Sukrara forward, then the same
    /// actions.</summary>
    [Fact]
    public void TreatmentComesFirstAndOpensSukrara()
    {
        var alert = Category("app.mauri.sukrara.alert.treatment");
        Assert.Equal(["Treatment", "Repeat less", "Mute"], alert.Actions.Select(a => a.Title));
        Assert.True(alert.Actions[0].Foreground);
        Assert.Equal(["Treatment", "Unmute"], Category("app.mauri.sukrara.muted.treatment").Actions.Select(a => a.Title));
        Assert.Equal(
            ["Tratamiento", "Repetir menos", "Silenciar"],
            Category(alert.Id, AppLanguage.Es).Actions.Select(a => a.Title));
    }

    /// <summary>docs/48: a follower's no data while this PC reads an older version than the wearer's says so and has
    /// <i>Update</i> first (Sukrara forward); the wearer's older: the words only.</summary>
    [Fact]
    public void AFollowersNoDataNamesTheAppToUpdate()
    {
        var n = Notifier();
        n.Why = () => new AlertText.Why.Update(ThisApp: true);
        n.Post(Firing(AlertKind.NoData), sound: true, Alert);
        var mine = center.Added[^1].Content;
        Assert.Equal("No data · update Sukrara", mine.Title);
        Assert.Equal("app.mauri.sukrara.alert.update", mine.Category);
        n.Why = () => new AlertText.Why.Update(ThisApp: false);
        n.Post(Firing(AlertKind.NoData), sound: true, Alert);
        var theirs = center.Added[^1].Content;
        Assert.Equal("No data · their Sukrara needs an update", theirs.Title);
        Assert.Equal(Alert, theirs.Category);
        var update = Category("app.mauri.sukrara.alert.update", AppLanguage.Es).Actions[0];
        Assert.Equal(new(AlertNotificationIDs.UpdateAction, "Actualizar", Foreground: true), update);
    }

    /// <summary>Every kind a treatment answers (both sides, not no data), only on a PC that can add entries; the answer
    /// maps back to its side.</summary>
    [Fact]
    public void TreatmentOnBothSidesButNoData()
    {
        var s = new AlertSettings();
        const string suffix = AlertNotificationIDs.TreatmentSuffix;
        foreach (var kind in AlertKind.AllCases)
        {
            Assert.Equal(
                kind != AlertKind.NoData,
                AlertNotificationIDs.Category(kind, s, relaxed: false, canLog: true)
                    .EndsWith(suffix, StringComparison.Ordinal));
            Assert.DoesNotContain(suffix, AlertNotificationIDs.Category(kind, s, relaxed: false, canLog: false));
        }
        Assert.Equal(
            "app.mauri.sukrara.alert.relaxed.treatment",
            AlertNotificationIDs.Category(AlertKind.Low, s, relaxed: true, canLog: true));
        Assert.EndsWith(suffix, AlertNotificationIDs.MutedCategory(AlertSide.FallingFast, canLog: true));
        Assert.EndsWith(suffix, AlertNotificationIDs.MutedCategory(AlertSide.High, canLog: true));
        Assert.Equal(
            AlertNotificationIDs.MutedNoteCategory, AlertNotificationIDs.MutedCategory(AlertSide.NoData, canLog: true));
        foreach (var side in new[] { AlertSide.Low, AlertSide.High })
            Assert.Equal(side, App.Notifier.Treatment(AlertNotificationIDs.TreatmentAction, side));
        Assert.Null(App.Notifier.Treatment(AlertNotificationIDs.MuteAction, AlertSide.Low));
        Assert.Null(App.Notifier.Action(AlertNotificationIDs.TreatmentAction, AlertSide.Low, null, s));
    }

    [Fact]
    public void ActionsMapToAlertActions()
    {
        var s = new AlertSettings();
        var longest = (int)AlertLimits.LongestMuteMin;
        void Is(AlertAction? wanted, string action, AlertSide? side, string? typed = null) =>
            Assert.Equal(wanted, App.Notifier.Action(action, side, typed, s));
        Is(new AlertAction.Mute(AlertSide.Low, 30), AlertNotificationIDs.MuteAction, AlertSide.Low, "");
        Is(new AlertAction.Mute(AlertSide.High, 60), AlertNotificationIDs.MuteAction, AlertSide.High, "1 h");
        Is(new AlertAction.Mute(AlertSide.Low, 45), AlertNotificationIDs.MuteAction, AlertSide.Low, "45");
        Is(new AlertAction.Reshow(AlertSide.Low), AlertNotificationIDs.MuteAction, AlertSide.Low, "soon");
        Is(new AlertAction.Reshow(AlertSide.High), AlertNotificationIDs.MuteAction, AlertSide.High, "0");
        Is(new AlertAction.Mute(AlertSide.Low, longest), AlertNotificationIDs.MuteAction, AlertSide.Low, $"{longest + 600}");
        Is(new AlertAction.RemindLess(AlertSide.High), AlertNotificationIDs.RemindLessAction, AlertSide.High);
        Is(new AlertAction.RemindAsUsual(AlertSide.High), AlertNotificationIDs.RemindAsUsualAction, AlertSide.High);
        Is(new AlertAction.Unmute(AlertSide.NoData), AlertNotificationIDs.UnmuteAction, AlertSide.NoData);
        Is(null, NotificationResponse.Default, AlertSide.Low);
        Is(null, AlertNotificationIDs.UnmuteAction, side: null);
    }

    // MARK: the words

    [Fact]
    public void AlertTextIsSelfContainedInEnglishAndSpanish()
    {
        Notifier(AppLanguage.En).Post(Firing(AlertKind.Low), sound: true, Alert);
        Notifier(AppLanguage.Es).Post(Firing(AlertKind.Low), sound: true, Alert);
        var (en, es) = (center.Added[0], center.Added[1]);
        Assert.Equal(("Low", "62 mg/dL ↘"), (en.Content.Title, en.Content.Body));
        Assert.Equal(("Baja", "62 mg/dL ↘"), (es.Content.Title, es.Content.Body));
        Assert.Equal(level, en.Id);
        Assert.Equal("low", en.Content.UserInfo[App.Notifier.SideKey]);
    }

    /// <summary>contracts/alerts/SPEC.md §1: no alert level; fast alerts add the rate; no data says when the last value
    /// came.</summary>
    [Fact]
    public void BodyFollowsTheSpec()
    {
        AlertText en = new(AppLanguage.En), es = new(AppLanguage.Es);
        var fast = Firing(AlertKind.FallingFast, 120, -2.4);
        Assert.Equal("120 mg/dL ↓ · falling 2.4 mg/dL/min", en.Body(fast, clock.Now));
        Assert.Equal("120 mg/dL ↓ · baja 2,4 mg/dL/min", es.Body(fast, clock.Now));
        Assert.EndsWith(" · rising 2.0 mg/dL/min", en.Body(Firing(AlertKind.RisingFast, 150, 2.0), clock.Now));
        Assert.DoesNotContain("·", en.Body(Firing(AlertKind.FallingFast, rate: null), clock.Now));
        var old = Firing(AlertKind.NoData) with { Reading = new(clock.Now.AddMinutes(-25), 120) };
        // #195: when the last reading came, never "for 25 min" (a time doesn't go out of date on a notification left up)
        var now = clock.Now.TimeIntervalSince1970;
        var at = Freshness.TimeText(now - 25 * 60, now);
        Assert.Equal($"Last reading {at} · 120 mg/dL", en.Body(old, clock.Now));
        Assert.Equal($"Última lectura {at} · 120 mg/dL", es.Body(old, clock.Now));
        Assert.StartsWith("LO · below 40 mg/dL", en.Body(Firing(AlertKind.VeryLow, 39, null), clock.Now));
        Assert.Equal("Baja · vuelve a comer", es.Headline(Firing(AlertKind.Low, treated: 2)));
    }

    /// <summary>contracts/settings/units.json: in mmol/L the value, the LO bound and the rate are in the unit, the
    /// language's decimal separator; and so is the picture's value.</summary>
    [Fact]
    public void BodyInMmolWritesEveryNumberInTheUnit()
    {
        var en = new AlertText(AppLanguage.En) { Unit = GlucoseUnit.Mmol };
        var es = new AlertText(AppLanguage.Es) { Unit = GlucoseUnit.Mmol };
        var fast = Firing(AlertKind.FallingFast, 69, -2.4);
        Assert.Equal("3.8 mmol/L ↓ · falling 0.13 mmol/L/min", en.Body(fast, clock.Now));
        Assert.Equal("3,8 mmol/L ↓ · baja 0,13 mmol/L/min", es.Body(fast, clock.Now));
        Assert.StartsWith("LO · below 2.2 mmol/L", en.Body(Firing(AlertKind.VeryLow, 39, null), clock.Now));
        Assert.StartsWith(
            "HI · por encima de 22,2 mmol/L", es.Body(Firing(AlertKind.ExtremelyHigh, 401, null), clock.Now));
        // the notifier writes the unit it is given now
        var n = new Notifier(center, player, () => new(), new(AppLanguage.En), clock, unit: () => GlucoseUnit.Mmol);
        n.Post(Firing(AlertKind.Low), sound: false, Alert);
        var content = center.Added[^1].Content;
        Assert.StartsWith("3.4 mmol/L", content.Body);
        Assert.Equal(GlucoseUnit.Mmol.CardText(62), content.Picture?.Look.Text);
    }

    [Fact]
    public void ThePCsOwnLanguageAndNumbers()
    {
        try
        {
            AppLanguage.Forced = AppLanguage.Es;
            Assert.Equal(AppLanguage.Es, AlertText.Preferred().Language);
            AppLanguage.Forced = AppLanguage.En;
            Assert.Equal(AppLanguage.En, AlertText.Preferred().Language);
        }
        finally { AppLanguage.Forced = null; }
    }

    // MARK: how it comes and sounds

    [Fact]
    public void ASilentResumeHasNoSoundARingHasOneOfOurs()
    {
        Notifier().Post(Firing(AlertKind.Low), sound: false, Alert);
        Assert.Empty(player.Rings);
        Assert.Equal(AlertSound.None, center.Added[0].Content.Sound);
        Notifier().Post(Firing(AlertKind.Low), sound: true, Alert);
        var ring = Assert.Single(player.Rings);
        Assert.StartsWith("quest_low_", ring.Sound);
        Assert.False(ring.UntilAnswered);
        Assert.Equal(AlertSound.None, center.Added[1].Content.Sound); // never two
    }

    /// <summary>A very low rings like an alarm until it is answered, wherever the answer comes from.</summary>
    [Fact]
    public void AnAlarmSoundsUntilItIsAnswered()
    {
        var n = Notifier();
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        Assert.Equal(InterruptionLevel.Alarm, center.Added[^1].Content.Level);
        Assert.True(player.Going.ContainsKey(level));
        n.Answered(level);
        Assert.Empty(player.Going);
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        n.Clear(AlertGroup.Level); // back in range
        Assert.Empty(player.Going);
    }

    /// <summary>#195: a post without sound (a value update, a silent show, a re-post after an action) never presents a
    /// banner again. But an alarm nobody answered stays on screen, with its new value and still sounding.</summary>
    [Fact]
    public void ASilentPostIsPassiveButForAnAlarmStillUnanswered()
    {
        var n = Notifier();
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        n.Post(Firing(AlertKind.VeryLow, 48), sound: false, Alert);
        Assert.Single(player.Rings);
        Assert.True(player.Going.ContainsKey(level));
        n.Answered(level);
        n.Post(Firing(AlertKind.VeryLow, 47), sound: false, Alert);
        Notifier().Post(Firing(AlertKind.Low), sound: false, Alert);
        Assert.Equal(
            [InterruptionLevel.Alarm, InterruptionLevel.Alarm, InterruptionLevel.Passive, InterruptionLevel.Passive],
            Levels);
        Assert.All(center.Added, r => Assert.Equal((level, AlertSound.None), (r.Id, r.Content.Sound)));
        Assert.StartsWith("48 mg/dL", center.Added[1].Content.Body);
    }

    /// <summary>A very low that turns into a low: the alarm is over, and the low is shown as any other.</summary>
    [Fact]
    public void AnAlarmThatGotBetterStandsNoMore()
    {
        var n = Notifier();
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        n.Clear(AlertGroup.Level);
        n.Post(Firing(AlertKind.Low, 58), sound: false, Alert);
        Assert.Empty(player.Going);
        Assert.Equal(InterruptionLevel.Passive, center.Added[^1].Content.Level);
    }

    /// <summary>Like an alarm only at night, or only by day: the rules in force at that moment decide, and her Alert
    /// sources after them (SPEC §1 "Night alerts", §2 "Alert sources"). It is 8:00 here.</summary>
    [Theory]
    [InlineData(false, true, 7, 9, false, true)]
    [InlineData(true, false, 7, 9, false, false)]
    [InlineData(false, true, 22, 7, false, false)]
    [InlineData(true, false, 22, 7, false, true)]
    // the pump rings too: a low is never like an alarm, at night neither
    [InlineData(true, true, 7, 9, true, false)]
    public void TheRulesOfTheHourRing(
        bool byDay, bool atNight, int from, int to, bool pumpRingsToo, bool likeAnAlarm)
    {
        var s = With(AlertKind.Low, r => r with { Alarm = byDay });
        s = s with
        {
            Night = (s.Night with { On = true, From = from * 60, To = to * 60 })
                .With(AlertKind.Low, s.Night[AlertKind.Low] with { Alarm = atNight }),
            Rings = pumpRingsToo ? [AlertRinger.Pump, AlertRinger.Sukrara] : [],
        };
        new Notifier(center, player, () => s, new(AppLanguage.En), clock, zone: () => TimeZoneInfo.Utc)
            .Post(Firing(AlertKind.Low), sound: true, Alert);
        Assert.Equal(
            likeAnAlarm ? InterruptionLevel.Alarm : InterruptionLevel.Active, center.Added[0].Content.Level);
        Assert.Equal(likeAnAlarm, player.Going.ContainsKey(level));
    }

    /// <summary>An alarm that Windows sounds (its own sound was chosen, or ours failed) goes on when the notification comes
    /// again with a new value: a silent one would end Windows' sound, and nobody has answered. Answered, it is
    /// silent.</summary>
    [Theory]
    [InlineData("system", null)]
    [InlineData("quest", "no speakers or headphones")]
    public void ANewValueDoesntEndAnAlarmThatWindowsSounds(string pack, string? fails)
    {
        player.Fails = fails;
        var n = Notifier(settings: new() { Sounds = new() { Pack = pack } });
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        n.Post(Firing(AlertKind.VeryLow, 48), sound: false, Alert);
        var now = center.Added[^1];
        Assert.StartsWith("48 mg/dL", now.Content.Body);
        Assert.Equal(center.Added[0].Content.Sound, now.Content.Sound);
        var audio = FakeCenter.Xml(now).Element("audio");
        Assert.Equal(("true", null), (audio?.Attribute("loop")?.Value, audio?.Attribute("silent")?.Value));
        n.Answered(level);
        n.Post(Firing(AlertKind.VeryLow, 47), sound: false, Alert);
        Assert.Equal(
            (AlertSound.None, InterruptionLevel.Passive),
            (center.Added[^1].Content.Sound, center.Added[^1].Content.Level));
    }

    /// <summary><i>No sound</i> is the person's choice: the alert still shows, like an alarm too, and nothing
    /// sounds.</summary>
    [Fact]
    public void AnAlertWithoutASoundStillShows()
    {
        Notifier(settings: new() { Sounds = new() { Pack = "none" } })
            .Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        Assert.Equal([InterruptionLevel.Alarm], Levels);
        Assert.Equal(AlertSound.None, center.Added[0].Content.Sound);
        Assert.Empty(player.Rings);
    }

    [Fact]
    public void WindowsOwnSoundIsLeftToWindows()
    {
        Notifier(settings: new() { Sounds = new() { Pack = "system" } }).Post(Firing(AlertKind.Low), sound: true, Alert);
        Assert.Equal(AlertSound.System, center.Added[0].Content.Sound);
        Assert.Empty(player.Rings);
    }

    /// <summary>#184: Do not disturb holds an ordinary alert back by default; the person can let every alert through, on a
    /// Windows that has it. Like an alarm goes through by itself.</summary>
    [Fact]
    public void AlertsAreImportantOnlyWhenThePersonLetsSukraraThrough()
    {
        Notifier().Post(Firing(AlertKind.Low), sound: true, "");
        Notifier().PostTest(AlertKind.Low);
        Notifier(throughFocus: true).Post(Firing(AlertKind.Low), sound: true, "");
        Notifier(throughFocus: true).Post(Firing(AlertKind.VeryLow, 50), sound: true, "");
        center.State = center.State with { TimeSensitive = TimeSensitive.TurnedOff };
        Notifier(throughFocus: true).Post(Firing(AlertKind.Low), sound: true, "");
        Notifier().Post(Firing(AlertKind.Low), sound: true, "", escalated: true);
        Assert.Equal(
            [
                InterruptionLevel.Active, InterruptionLevel.Active, InterruptionLevel.TimeSensitive,
                InterruptionLevel.Alarm, InterruptionLevel.Active, InterruptionLevel.Alarm,
            ],
            Levels);
    }

    /// <summary>Nobody has answered Windows' question yet: an alert asks it again, and the question alone comes without a sound.</summary>
    [Fact]
    public void WithoutAnAnswerWindowsIsMadeToAsk()
    {
        center.State = center.State with { TimeSensitive = TimeSensitive.NotAsked };
        Notifier(throughFocus: true).Post(Firing(AlertKind.Low), sound: true, "");
        Notifier().Post(Firing(AlertKind.Low), sound: true, "");
        Notifier(throughFocus: true).AskImportant();
        Assert.Equal([InterruptionLevel.TimeSensitive, InterruptionLevel.Active, InterruptionLevel.TimeSensitive], Levels);
        Assert.Equal(AlertSound.None, center.Added[^1].Content.Sound);
    }

    /// <summary>While Do not disturb may hold an alert back, Windows sounds it: exactly when it shows it. Sukrara's own
    /// sound would ring in a meeting for a notification nobody sees. An alarm shows, so it is Sukrara's.</summary>
    [Fact]
    public void DuringDoNotDisturbWindowsDecidesTheSound()
    {
        center.State = center.State with { DoNotDisturb = true };
        Notifier().Post(Firing(AlertKind.Low), sound: true, Alert);
        Assert.Empty(player.Rings);
        Assert.Equal(AlertSound.System, center.Added[^1].Content.Sound);
        Notifier().Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        Assert.Single(player.Rings);
        Assert.Equal(AlertSound.None, center.Added[^1].Content.Sound);
    }

    /// <summary>Notifications or their sounds turned off for Sukrara in Windows: the person's switch counts for its own
    /// player too (the panel warns). The post still goes to Windows, which decides.</summary>
    [Fact]
    public void WindowsSwitchesCountForOurSoundsToo()
    {
        foreach (var off in new[] { NotificationPermission.Denied, NotificationPermission.Of(banners: true, sound: false) })
        {
            center.State = center.State with { Permission = off };
            Notifier().Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
            Assert.Equal(AlertSound.System, center.Added[^1].Content.Sound);
        }
        Assert.Empty(player.Rings);
        // without banners it still sounds
        center.State = center.State with { Permission = NotificationPermission.Of(banners: false, sound: true) };
        Notifier().Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        Assert.Single(player.Rings);
    }

    /// <summary><i>Sensor ended</i> takes no data's place (SPEC §10), so it rings as no data would: a parent asleep
    /// wakes.</summary>
    [Fact]
    public void SensorEndedRingsAsNoDataDoes()
    {
        var alarm = With(AlertKind.NoData, r => r with { Alarm = true });
        Notifier(settings: alarm).PostSensorEnded(sure: true, sound: true);
        Notifier().PostSensorEnded(sure: true, sound: true);
        Notifier(settings: alarm).PostSensorEnded(sure: true, sound: false);
        Notifier(settings: With(AlertKind.NoData, r => r with { On = false, Alarm = true }))
            .PostSensorEnded(sure: false, sound: true);
        Assert.Equal(
            [
                InterruptionLevel.Alarm, InterruptionLevel.Active, InterruptionLevel.Passive, InterruptionLevel.Passive,
            ],
            Levels);
        Assert.Equal(2, player.Rings.Count);
        Assert.All(player.Rings, r => Assert.StartsWith("quest_no_data_", r.Sound));
        Assert.Equal(
            ["Sensor ended", "Sensor ended", "Sensor ended", "No readings"], center.Added.Select(r => r.Content.Title));
    }

    /// <summary>The kinds' sounds take turns: with shuffle never the same variant twice in a row.</summary>
    [Fact]
    public void TheSameVariantNeverComesTwiceInARow()
    {
        var n = Notifier();
        for (var i = 0; i < 40; i++) n.Post(Firing(AlertKind.Low), sound: true, Alert);
        var sounds = player.Rings.Select(r => r.Sound).ToList();
        Assert.All(sounds.Zip(sounds.Skip(1)), p => Assert.NotEqual(p.First, p.Second));
        Assert.Equal(3, sounds.Distinct().Count());
    }

    // MARK: never silent because of an error

    /// <summary>The sound can't even start: the same notification rings with Windows' alarm, once.</summary>
    [Fact]
    public void ASoundThatFailsAtOnceIsWindowsAlarm()
    {
        player.Fails = "no speakers or headphones";
        Notifier().Post(Firing(AlertKind.Low), sound: true, Alert);
        Assert.Equal(AlertSound.Alarm, Assert.Single(center.Added).Content.Sound);
    }

    /// <summary>Speakers come, or others: what was heard isn't rung again. An alarm that Windows sounds is: posted while
    /// there were none, it may never have sounded.</summary>
    [Fact]
    public void OtherSpeakersRingOnlyWhatMayNotHaveBeenHeard()
    {
        Notifier().Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        player.FindsOutput();
        Assert.Single(center.Added);
        var n = Notifier(settings: new() { Sounds = new() { Pack = "system" } });
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        n.Post(Firing(AlertKind.VeryLow, 48), sound: false, Alert);
        player.FindsOutput();
        Assert.Equal(4, center.Added.Count);
        Assert.Equal(center.Added[2], center.Added[3]);
        n.Answered(level);
        player.FindsOutput();
        Assert.Equal(4, center.Added.Count);
    }

    /// <summary>It fails after the notification was posted (the headphones went): it comes again as it is now, with
    /// Windows' alarm.</summary>
    [Fact]
    public void ASoundThatFailsLaterMakesTheNotificationRing()
    {
        var n = Notifier();
        n.Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        n.Post(Firing(AlertKind.VeryLow, 48), sound: false, Alert);
        player.Rings[0].Failed("gone");
        var again = center.Added[^1].Content;
        Assert.Equal((AlertSound.Alarm, InterruptionLevel.Alarm), (again.Sound, again.Level));
        Assert.StartsWith("48 mg/dL", again.Body);

        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        n.Post(Firing(AlertKind.Low, 60), sound: false, Alert);
        player.Rings[1].Failed("gone");
        // the value update was only in the list: ringing, it is a banner again
        Assert.Equal(
            (AlertSound.Alarm, InterruptionLevel.Active), (center.Added[^1].Content.Sound, center.Added[^1].Content.Level));
    }

    /// <summary>Answered, gone or rung anew by then: a late failure rings nothing.</summary>
    [Fact]
    public void ALateFailureOfASoundThatIsOverRingsNothing()
    {
        var n = Notifier();
        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        n.Answered(level);
        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        n.Clear(AlertGroup.Level);
        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        var posts = center.Added.Count;
        foreach (var r in player.Rings.SkipLast(1).ToList()) r.Failed("late");
        Assert.Equal(posts, center.Added.Count);
        player.Rings[^1].Failed("now");
        Assert.Equal(posts + 1, center.Added.Count);
    }

    const string Refused = "COMException 0x803E0111";

    /// <summary>0.14.1 (Android) lesson: an alert whose notification can't be posted is never dropped silently. Windows
    /// refused it: Sukrara posts it again plain (the same words in the same place, no actions, no picture), writes it to the
    /// event log and lists it for the panel's "An alert couldn't be shown" (the step and Windows' error, never a value) until
    /// an alert of that group is posted. Its own sound goes on meanwhile: it needs no notification.</summary>
    [Fact]
    public void ARefusedAlertIsPostedAgainPlainAndListedUntilAnAlertOfItsGroupIsPosted()
    {
        var n = Notifier();
        center.Refuse = 1;
        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        Assert.Equal(2, center.Added.Count);
        var plain = center.Added[1];
        Assert.Equal((level, "Low", "62 mg/dL ↘"), (plain.Id, plain.Content.Title, plain.Content.Body));
        Assert.Equal("", plain.Content.Category);
        Assert.Empty(plain.Content.UserInfo);
        Assert.Null(plain.Content.Picture);
        Assert.Equal(AlertSound.None, plain.Content.Sound); // not a second one
        Assert.Single(player.Rings);
        Assert.Equal([$"Show:level {Refused}"], failed);

        n.Post(Firing(AlertKind.Low, 60), sound: true, Alert);
        Assert.Empty(failed);
    }

    /// <summary>Where Windows was to sound it, the plain one asks for the sound again.</summary>
    [Fact]
    public void ARefusedAlertThatWindowsWasToSoundStillAsksForIt()
    {
        player.Fails = "broken";
        center.Refuse = 1;
        Notifier().Post(Firing(AlertKind.VeryLow, 50), sound: true, Alert);
        Assert.Equal(2, center.Added.Count);
        Assert.Equal(
            (AlertSound.Alarm, InterruptionLevel.Alarm), (center.Added[1].Content.Sound, center.Added[1].Content.Level));
    }

    /// <summary>A test that Windows refuses is nowhere on screen: nothing goes on sounding for it.</summary>
    [Fact]
    public void ARefusedTestAlertIsSilent()
    {
        var late = new FakeCenter { Later = [] };
        var said = new List<bool>();
        center.Refuse = 1;
        Notifier().PostTest(AlertKind.VeryLow, said.Add);
        Assert.Empty(player.Going);
        Notifier(center: late).PostTest(AlertKind.VeryLow, said.Add);
        late.Later[0](null);
        Assert.Single(player.Going);
        late.Later[0](FakeCenter.Refusal);
        Assert.Empty(player.Going);
        Assert.Single(late.Added);
        Assert.Equal([false, true, false], said);
    }

    /// <summary>The notices are posted again plain, as an alert is: <i>Sensor ended</i> rings like an alarm where no data
    /// does, and only the notification can stop it.</summary>
    [Fact]
    public void ARefusedNoticeIsPostedAgainPlain()
    {
        var n = Notifier(settings: With(AlertKind.NoData, r => r with { Alarm = true }));
        void Refused(Action post, string id, InterruptionLevel at)
        {
            center.Added.Clear();
            center.Refuse = 1;
            post();
            Assert.Equal(2, center.Added.Count);
            var (first, plain) = (center.Added[0].Content, center.Added[1]);
            Assert.Equal(
                (id, first.Title, first.Body, at),
                (plain.Id, plain.Content.Title, plain.Content.Body, plain.Content.Level));
            Assert.Equal("", plain.Content.Category);
            Assert.Empty(plain.Content.UserInfo);
            Assert.True(center.Up.ContainsKey(id));
            Assert.Contains(failed, f => f.StartsWith("Show:", StringComparison.Ordinal));
            post();
            Assert.Empty(failed);
        }
        Refused(
            () => n.PostSensorEnded(sure: true, sound: true), AlertNotificationIDs.SensorEndedID,
            InterruptionLevel.Alarm);
        Assert.True(player.Going.ContainsKey(AlertNotificationIDs.SensorEndedID));
        Refused(
            () => n.PostPump(PumpAlertKind.Blocked, new(AlarmKind.Occlusion, T: 1), sound: true),
            AlertNotificationIDs.PumpNotificationID(PumpAlertKind.Blocked), InterruptionLevel.Active);
        Refused(() => n.PostHighCheck(sound: true), AlertNotificationIDs.HighCheckID, InterruptionLevel.Active);
    }

    [Fact]
    public void APlainAlertRefusedTooStaysListedAndAResumeStaysSilent()
    {
        var n = Notifier();
        center.Refuse = 2;
        n.Post(Firing(AlertKind.High, 220, 1), sound: false, Alert);
        Assert.Equal(2, center.Added.Count);
        Assert.Equal(AlertSound.None, center.Added[1].Content.Sound);
        ValueSet<string> both = [$"Show:level {Refused}", $"Plain:level {Refused}"];
        Assert.Equal(both, failed);
        // another group posted fine: the level group's failure stays
        n.Post(Firing(AlertKind.NoData), sound: true, Alert);
        Assert.Equal(both, failed);
    }

    /// <summary>Windows answers later: a refusal that comes back after the alert was cleared never brings it
    /// back.</summary>
    [Fact]
    public void ARefusalAfterTheAlertEndedPostsNothing()
    {
        var late = new FakeCenter { Later = [] };
        var n = Notifier(center: late);
        n.Post(Firing(AlertKind.Low), sound: true, Alert);
        n.Clear(AlertGroup.Level);
        late.Later[0](FakeCenter.Refusal);
        Assert.Single(late.Added);
        Assert.Equal([$"Show:level {Refused}"], failed);
    }

    /// <summary>Windows takes it, and says no a moment later: that counts too.</summary>
    [Fact]
    public void ARefusalAfterItWasTakenIsARefusal()
    {
        var late = new FakeCenter { Later = [] };
        Notifier(center: late).Post(Firing(AlertKind.Low), sound: true, Alert);
        late.Later[0](null);
        Assert.Empty(failed);
        late.Later[0](FakeCenter.Refusal);
        Assert.Equal(2, late.Added.Count);
        Assert.Equal([$"Show:level {Refused}"], failed);
    }

    /// <summary><i>Copy report</i>: the failed steps, the app's and Windows' versions; nothing personal.</summary>
    [Fact]
    public void TheAlertReportHasTheStepsAndTheVersionsOnly() => Assert.Equal(
        $"Sukrara 1.2.3 · Windows 10.0.26200\nAlert steps failed: Plain:level {Refused}, Show:level {Refused}",
        AlertReport.Text([$"Show:level {Refused}", $"Plain:level {Refused}"], "1.2.3", "10.0.26200"));

    // MARK: the notes and the test

    [Fact]
    public void MutedNoteIsSilentWithItsCategory()
    {
        Notifier().PostMuted(AlertSide.Low, clock.Now.AddMinutes(30), AlertNotificationIDs.MutedNoteCategory);
        var r = Assert.Single(center.Added);
        Assert.Equal(AlertNotificationIDs.MutedNotificationID(AlertSide.Low), r.Id);
        Assert.Equal(("Lows muted", InterruptionLevel.Passive), (r.Content.Title, r.Content.Level));
        Assert.Equal($"Until {Clock.Time(clock.Now.AddMinutes(30))}", r.Content.Body);
        Assert.Equal(AlertNotificationIDs.MutedNoteCategory, r.Content.Category);
        Assert.Empty(player.Rings);
    }

    /// <summary>#109: a PC that stopped monitoring says so once, passively (no sound), with why; it goes when it's
    /// back.</summary>
    [Fact]
    public void TheStoppedMonitoringNoteIsPassiveAndReplaceable()
    {
        var n = Notifier();
        n.MonitoringStopped("Not monitoring: they stopped sharing");
        n.MonitoringStopped("Not monitoring: they stopped sharing");
        Assert.Equal(2, center.Added.Count);
        Assert.All(center.Added, r => Assert.Equal(App.Notifier.MonitoringStoppedID, r.Id));
        var c = center.Added[0].Content;
        Assert.StartsWith("Not monitoring: they stopped sharing\n", c.Body);
        Assert.Equal((InterruptionLevel.Passive, AlertSound.None, ""), (c.Level, c.Sound, c.Category));
        n.MonitoringStopped(null);
        Assert.Equal([App.Notifier.MonitoringStoppedID], center.Removed);
    }

    /// <summary>The test alert is real: its sound, like an alarm if the alert is, and <i>Stop</i> to end that. It never
    /// takes a real alert's place.</summary>
    [Fact]
    public void ATestAlertRingsAsTheRealOneAndCanBeStopped()
    {
        var n = Notifier();
        n.PostTest(AlertKind.VeryLow);
        var test = Assert.Single(center.Added);
        Assert.Equal("Test · Very low", test.Content.Title);
        Assert.NotEqual(level, test.Id);
        Assert.Equal("Stop", Assert.Single(Category(test.Content.Category).Actions).Title);
        Assert.True(player.Going.ContainsKey(test.Id));
        n.Answered(test.Id);
        Assert.Empty(player.Going);
    }

    /// <summary>A LibreView maintenance window ahead: one quiet notice an hour before, by Windows itself; learned too late,
    /// none.</summary>
    [Fact]
    public void AMaintenanceWindowIsToldOnceAnHourBefore()
    {
        var n = Notifier();
        var w = new MaintenanceWindow(clock.Now.AddHours(5), clock.Now.AddHours(7));
        n.ScheduleMaintenance(w, clock.Now);
        n.ScheduleMaintenance(w, clock.Now);
        var r = Assert.Single(center.Scheduled.Values);
        Assert.Equal(clock.Now.AddHours(4), r.At);
        Assert.Equal((InterruptionLevel.Passive, AlertSound.None), (r.Content.Level, r.Content.Sound));
        center.Scheduled.Clear();
        n.ScheduleMaintenance(w, clock.Now.AddHours(4.5));
        Assert.Empty(center.Scheduled);
    }
}

/// <summary>#19 / #184: what Windows says of important notifications, and where Sukrara stands with <i>Do not disturb</i>
/// (the person's choice).</summary>
public sealed class TimeSensitiveTests
{
    [Fact]
    public void ImportantNotificationsNeedWindows11AndThePersonsSwitch()
    {
        Assert.Equal(TimeSensitive.Unavailable, TimeSensitive.Of(build: 19045, allowed: null));
        Assert.Equal(TimeSensitive.Unavailable, TimeSensitive.Of(build: 19045, allowed: true));
        Assert.Equal(TimeSensitive.On, TimeSensitive.Of(build: 26200, allowed: true));
        // Windows asks at the first one
        Assert.Equal(TimeSensitive.NotAsked, TimeSensitive.Of(build: 26200, allowed: null));
        Assert.Equal(TimeSensitive.TurnedOff, TimeSensitive.Of(build: 26200, allowed: false));
    }

    /// <summary>#184: the statement follows the person's choice and what Windows allows.</summary>
    [Fact]
    public void FocusStatusIsTheChoiceAndWhatWindowsAllows()
    {
        Assert.Equal(FocusStatus.Respected, FocusStatus.Of(through: false, TimeSensitive.On));
        Assert.Equal(FocusStatus.Through, FocusStatus.Of(through: true, TimeSensitive.On));
        Assert.Equal(FocusStatus.Respected, FocusStatus.Of(through: false, TimeSensitive.NotAsked));
        Assert.Equal(FocusStatus.NotAsked, FocusStatus.Of(through: true, TimeSensitive.NotAsked));
        Assert.Equal(FocusStatus.Respected, FocusStatus.Of(through: false, TimeSensitive.TurnedOff));
        Assert.Equal(FocusStatus.TurnedOff, FocusStatus.Of(through: true, TimeSensitive.TurnedOff));
        Assert.Equal(FocusStatus.Unavailable, FocusStatus.Of(through: true, TimeSensitive.Unavailable));
        Assert.Equal([FocusStatus.Through], FocusStatus.AllCases.Where(s => s.AlertsThrough));
        Assert.Equal(5, FocusStatus.AllCases.Select(s => s.Detail).Distinct().Count());
        Assert.Equal(2, FocusStatus.AllCases.Select(s => s.Statement).Distinct().Count());
    }

    [Fact]
    public void WhyATestAlertStaysSilentTheMostCompleteSilenceFirst()
    {
        static TestAlertHold? Of(
            NotificationPermission? permission = null, bool dnd = false, bool alarm = false, string pack = "quest",
            PcSoundState sound = PcSoundState.On) =>
            TestAlertHold.Of(permission ?? NotificationPermission.Allowed, dnd, alarm, pack, sound);
        Assert.Null(Of());
        Assert.IsType<TestAlertHold.Notifications>(Of(NotificationPermission.Denied, dnd: true, pack: "none"));
        Assert.IsType<TestAlertHold.DoNotDisturb>(Of(dnd: true, pack: "none", sound: PcSoundState.Off));
        Assert.Null(Of(dnd: true, alarm: true));
        Assert.IsType<TestAlertHold.NoSound>(Of(pack: "none", sound: PcSoundState.Off));
        var titles = PcSoundState.AllCases.Where(s => s != PcSoundState.On).Select(s => Of(sound: s)!.Title).ToList();
        Assert.Equal(3, titles.Distinct().Count());
    }

    [Fact]
    public void ThePCsSoundIsOffWhenItOrSukraraIsMutedOrAtZero()
    {
        Assert.Equal(PcSoundState.On, PcSound.Of(muted: false, 0.4, mixerMuted: false, 1));
        Assert.Equal(PcSoundState.Off, PcSound.Of(muted: true, 0.4, mixerMuted: false, 1));
        Assert.Equal(PcSoundState.Off, PcSound.Of(muted: false, 0, mixerMuted: true, 1));
        Assert.Equal(PcSoundState.SukraraOff, PcSound.Of(muted: false, 0.4, mixerMuted: true, 1));
        Assert.Equal(PcSoundState.SukraraOff, PcSound.Of(muted: false, 0.4, mixerMuted: false, 0));
    }

    [Fact]
    public void TheWarningShowsForWhatIsDownAndNotHidden()
    {
        var quiet = NotificationPermission.Of(banners: true, sound: false);
        Assert.Equal([NotificationPermission.Sound], quiet.Down);
        Assert.True(quiet.NeedsAttention(ValueSet<string>.Empty));
        Assert.False(quiet.NeedsAttention(quiet.Down));
        // off for good is never hidden
        Assert.True(NotificationPermission.Denied.NeedsAttention(
            ValueSet.Create([NotificationPermission.Sound, NotificationPermission.Banners])));
        Assert.Equal(NotificationPermission.Allowed, NotificationPermission.Of(banners: true, sound: true));
    }
}
