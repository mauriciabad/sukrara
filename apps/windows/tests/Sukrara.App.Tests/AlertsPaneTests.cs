// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Settings › Alerts: each alert's summary, <i>Send test alert</i>, and what is on now.</summary>
public class AlertsPaneTests
{
    [Fact]
    public void TheSummarySaysWhatApplies()
    {
        var s = new AlertSettings();
        string Of(AlertKind kind, GlucoseUnit unit = GlucoseUnit.Mgdl) => AlertsRangesPane.Summary(kind, s, unit);
        Assert.Equal("Below 70 mg/dL · every 5 min · Quest", Of(AlertKind.Low));
        Assert.EndsWith("like an alarm", Of(AlertKind.VeryLow));
        s = s.With(AlertKind.High, s[AlertKind.High] with { On = false, RepeatMin = 0 });
        s = s with { Sounds = s.Sounds with { Kinds = s.Sounds.Kinds.With(AlertKind.High.RawValue, "none") } };
        Assert.Equal("Off · From 180 mg/dL · once · silent", Of(AlertKind.High));
        Assert.StartsWith("After 20 min without data", Of(AlertKind.NoData));
        // the night's list too, without the sound, which is the same day and night
        var n = s.Night;
        n = n.With(AlertKind.VeryLow, n[AlertKind.VeryLow] with { On = true, Threshold = 55, RepeatMin = 5, Alarm = true });
        n = n.With(AlertKind.Low, n[AlertKind.Low] with { On = true, Threshold = 70, RepeatMin = 5, Alarm = false });
        string AtNight(AlertKind kind) => AlertsRangesPane.NightSummary(kind, n, GlucoseUnit.Mgdl);
        Assert.Equal("Always on · Up to 55 mg/dL · every 5 min · like an alarm", AtNight(AlertKind.VeryLow));
        Assert.Equal("Below 70 mg/dL · every 5 min", AtNight(AlertKind.Low));
        Assert.StartsWith("Below 3.9 mmol/L", Of(AlertKind.Low, GlucoseUnit.Mmol));
    }

    /// <summary>A quiet rule's row says its length once: "For 1 h", or Off.</summary>
    [Fact]
    public void AQuietRulesRowSaysTheLengthOrOff()
    {
        var s = new AlertSettings();
        string Of(QuietRuleKind kind) => kind.Summary(kind.In(s));
        Assert.Equal("For 1 h", Of(QuietRuleKind.AfterInsulin));
        Assert.Equal("For 15 min", Of(QuietRuleKind.AfterCarbs));
        Assert.Equal("Back in range within 20 min", Of(QuietRuleKind.FallingHigh));
        s = QuietRuleKind.RisingLow.Put(s, QuietRuleKind.RisingLow.In(s) with { On = false });
        Assert.Equal("Off", Of(QuietRuleKind.RisingLow));
        Assert.Equal(2, QuietRuleKind.AllCases.Count(q => q.MinutesLabel == "Back in range within"));
    }

    static SettingsModel Model(out InMemorySettingsStore store, Func<NotificationState?>? notifications = null)
    {
        store = new InMemorySettingsStore();
        var model = Scratch.Settings(store: store);
        model.Notifications = notifications ?? (() => new NotificationState(NotificationPermission.Allowed, TimeSensitive.On));
        return model;
    }

    /// <summary>The test alert's row reads the alert's own sound and what Windows allows now: put right, it goes.</summary>
    [Fact]
    public void TheTestAlertFollowsTheSettings()
    {
        var state = new NotificationState(NotificationPermission.Allowed, TimeSensitive.On);
        var m = Model(out _, () => state);
        Assert.Null(m.TestAlertHold(AlertKind.Low));
        m.Alerts.Update(s => s with
        {
            Sounds = s.Sounds with { Kinds = s.Sounds.Kinds.With(AlertKind.Low.RawValue, "none") },
        });
        Assert.Equal(new TestAlertHold.NoSound(), m.TestAlertHold(AlertKind.Low));
        Assert.Null(m.TestAlertHold(AlertKind.High));
        state = state with { Permission = NotificationPermission.Of(banners: true, sound: false) };
        Assert.Equal(new TestAlertHold.Notifications(state.Permission), m.TestAlertHold(AlertKind.High));
        state = state with { Permission = NotificationPermission.Allowed };
        Assert.Null(m.TestAlertHold(AlertKind.High));
        m.Sound = () => PcSoundState.NoOutput;
        Assert.Equal(new TestAlertHold.Sound(PcSoundState.NoOutput), m.TestAlertHold(AlertKind.High));
    }

    sealed class Asking(SettingsStoring settings) : UnconnectedModel(
        new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(System.IO.Path.GetTempPath())), settings)
    {
        public int Asked { get; private set; }
        public override void AskImportantNotifications() => Asked++;
    }

    /// <summary><i>Let Sukrara through</i>: Windows' question comes as it is turned on, not at the first alert, and until it is answered the
    /// page says that the alerts wait.</summary>
    [Fact]
    public Task LettingSukraraThroughMakesWindowsAskAtOnce() => MainThread.Run(() =>
    {
        var state = new NotificationState(NotificationPermission.Allowed, TimeSensitive.NotAsked);
        var m = Model(out var store, () => state);
        var app = new Asking(store);
        SettingsSection Rows() => AlertsRangesPane.DoNotDisturb(new SettingsHost(m) { App = app })!;
        SwitchRow Switch() => Rows().Rows.OfType<SwitchRow>().Single();
        Assert.Empty(Rows().Rows.OfType<NoticeRow>());
        Switch().Set(true);
        Assert.Equal((1, true), (app.Asked, Switch().IsOn));
        var waits = Rows().Rows.OfType<NoticeRow>().Single().Content;
        Assert.Equal("Only alerts like an alarm come during Do not disturb", waits.Title);
        waits.Buttons[0].Do();
        Assert.Equal(2, app.Asked);
        // allowed: nothing is left to ask, now or the next time it is turned on
        state = state with { TimeSensitive = TimeSensitive.On };
        Assert.Empty(Rows().Rows.OfType<NoticeRow>());
        Switch().Set(false);
        Switch().Set(true);
        Assert.Equal(2, app.Asked);
    });

    /// <summary>The wearer's level stands in words with where it comes from; made this PC's own, it starts there.</summary>
    [Fact]
    public void AMirroredAlertIsShownNotChanged()
    {
        var marta = WearerSettings.Of("""{"alerts":{"alerts":{"low":{"on":true,"mgdl":72}}}}""", "Marta");
        var model = Scratch.Settings(marta);
        NumberRow Level() => SettingsForms.Of(new SettingsPage.Alert(AlertKind.Low), Scratch.Host(model)).Rows
            .OfType<NumberRow>().First(r => r.Settings.Contains("alerts.threshold.low"));
        Assert.Equal(72, Level().Number);
        Assert.Equal("from Marta", Level().From);
        model.UseInUseAsOwn();
        // theirs is where this PC's own starts
        Assert.Equal((72, null), (Level().Number, Level().From));
        Level().Set(80);
        Assert.Equal(80, model.ShownAlerts[AlertKind.Low].Threshold);
    }

    // MARK: the night (SPEC §1 "The first night", #405)

    /// <summary><i>Night alerts</i> pressed for the first time: the day's levels are the night's, as stored. Off and on
    /// again it is the same night, whatever the day is by then.</summary>
    [Fact]
    public void NightAlertsPressedForTheFirstTime()
    {
        var store = new InMemorySettingsStore();
        var model = Scratch.Settings(own: true, store: store);
        SwitchRow Night() => AlertsRangesPane.Form(new SettingsHost(model)).Rows.OfType<SwitchRow>()
            .Single(r => r.Settings.Contains("alerts.night.on"));
        const string copied = "Starts as a copy of your alerts by day. Change what should be different at night.";
        void Low(double level) =>
            model.Alerts.Update(a => a.With(AlertKind.Low, a[AlertKind.Low] with { Threshold = level }));
        Low(80);
        Assert.Equal(copied, Night().Detail);
        Night().Set(true);
        var night = Scratch.Settings(own: true, store: store).Alerts.Settings.Night;
        Assert.Equal((true, 80), (night.On, night[AlertKind.Low].Threshold));
        Assert.Equal(copied, Night().Detail);
        Low(65);
        Night().Set(false);
        Night().Set(true);
        Assert.Equal(night, model.Alerts.Settings.Night);
        Assert.NotEqual(copied, Night().Detail);
    }

    /// <summary>The line under <i>Like an alarm</i>: what is chosen by day goes for the night only while no night was set on
    /// this PC. It leads to the alert's page at night.</summary>
    [Fact]
    public void AnAlertsPageSaysHowItComesAtNight()
    {
        var model = Scratch.Settings(WearerSettings.Of("""{"alerts":{"night":{"on":true}}}""", "Marta"));
        PageRow? Line(AlertKind kind) => AlertDetails.Form(new SettingsHost(model), kind).Rows.OfType<PageRow>()
            .SingleOrDefault(r => r.Id == "at-night");
        Assert.Equal("At night too", Line(AlertKind.VeryLow)?.Title);
        model.Alerts.Update(a => a.With(AlertKind.VeryLow, a[AlertKind.VeryLow] with { Alarm = false }));
        Assert.Equal("At night too: a notification", Line(AlertKind.VeryLow)?.Title);
        Assert.False(model.ShownAlerts.Night[AlertKind.VeryLow].Alarm);
        Line(AlertKind.VeryLow)!.Open();
        Assert.Equal(new SettingsPage.AtNight(AlertKind.VeryLow), model.Pages[^1]);
        model.Alerts.Update(a => a.ChangeNight(AlertKind.VeryLow, rule => rule with { Alarm = true }));
        Assert.Equal("At night: like an alarm", Line(AlertKind.VeryLow)?.Title);
        model.Alerts.Update(a => a.With(AlertKind.Low, a[AlertKind.Low] with { Alarm = true }));
        Assert.Equal("At night: a notification", Line(AlertKind.Low)?.Title);
        model.Wearer = WearerSettings.Of("""{"alerts":{"night":{"on":false}}}""", "Marta");
        Assert.Null(Line(AlertKind.Low));
    }

    // MARK: what is on now

    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);

    [Fact]
    public void EveryQuietHasItsWayOut()
    {
        var asked = new List<AlertAction>();
        var ui = AlertUIState.Idle with { MuteAllUntil = now.AddMinutes(40), NightUntil = now.AddHours(3) };
        var changed = 0;
        var blocks = AlertBlocks.Of(ui, now, asked.Add, change: () => changed++);
        Assert.Equal(["night", "mute-all"], blocks.Select(b => b.Id));
        blocks[0].Buttons.Single().Do();
        Assert.Equal(1, changed);
        Assert.Contains("this PC only", blocks[1].Text);
        Assert.Equal(["Unmute", "Change time"], blocks[1].Buttons.Select(b => b.Title));
        blocks[1].Buttons[0].Do();
        Assert.Equal(new AlertAction.UnmuteAll(), Assert.Single(asked));
        // its time is over: nothing says it is muted
        Assert.DoesNotContain(AlertBlocks.Of(ui, now.AddHours(1), asked.Add), b => b.Id == "mute-all");
    }

    [Fact]
    public void ALengthTypedForMuteAllStaysInItsRange()
    {
        Assert.Equal(90, CustomMuteAll.Minutes("1 h 30 min"));
        Assert.Equal(45, CustomMuteAll.Minutes("45"));
        foreach (var wrong in new[] { "", "soon", "4", "100 h" }) Assert.Null(CustomMuteAll.Minutes(wrong));
        Assert.Equal("Enter 5 min–24 h, e.g. 1 h 30 min", CustomMuteAll.Note);
    }
}
