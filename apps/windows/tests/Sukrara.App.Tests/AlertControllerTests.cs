// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Records what the controller asks the notification layer to do.</summary>
sealed class RecordingNotifier : AlertNotifying
{
    public abstract record Call
    {
        public sealed record Post(AlertKind Kind, string Id, bool Sound, string Category) : Call;
        public sealed record Clear(AlertGroup Group) : Call;
        public sealed record Muted(AlertSide Side) : Call;
        public sealed record Unmuted(AlertSide Side) : Call;
    }

    public List<Call> Calls { get; } = [];
    public List<Call.Post> Posts => [.. Calls.OfType<Call.Post>()];

    /// <summary>The value each post showed (#195: the newest reading while the alert is up), in order.</summary>
    public List<double?> Values { get; } = [];
    public void Post(AlertFiring f, bool sound, string category, bool escalated = false)
    {
        Calls.Add(new Call.Post(f.Kind, f.Id, sound, category));
        Values.Add(f.Reading?.Mgdl);
    }

    public void Clear(AlertGroup group) => Calls.Add(new Call.Clear(group));

    /// <summary>Each muted note's category, in order.</summary>
    public List<string> MutedCategories { get; } = [];
    public void PostMuted(AlertSide side, DateTimeOffset until, string category)
    {
        Calls.Add(new Call.Muted(side));
        MutedCategories.Add(category);
    }

    public void RemoveMuted(AlertSide side) => Calls.Add(new Call.Unmuted(side));

    /// <summary>The event log's alert-state lines, in order.</summary>
    public List<string> Lines { get; } = [];
    public void Log(string line) => Lines.Add(line);

    /// <summary>The "stopped monitoring" notes, in order (null = removed).</summary>
    public List<string?> Monitoring { get; } = [];
    public void MonitoringStopped(string? reason) => Monitoring.Add(reason);

    public List<AlertKind> Tests { get; } = [];
    public void AskImportant() { }
    public void PostTest(AlertKind kind, Action<bool>? shown = null) => Tests.Add(kind);

    /// <summary>The pump alarms' posts and clears (SPEC §8), in order: "ring", "show" with the cause, "clear".</summary>
    public List<(string What, PumpAlertKind Kind, AlarmKind? Cause)> PumpCalls { get; } = [];
    public void PostPump(PumpAlertKind kind, PumpAlarm cause, bool sound) =>
        PumpCalls.Add((sound ? "ring" : "show", kind, cause.Kind));
    public void ClearPump(PumpAlertKind kind) => PumpCalls.Add(("clear", kind, null));

    /// <summary>The unexplained-high checklist (SPEC §9): true a post with sound, false without, null a clear.</summary>
    public List<bool?> HighCalls { get; } = [];
    public void PostHighCheck(bool sound) => HighCalls.Add(sound);
    public void ClearHighCheck() => HighCalls.Add(null);

    /// <summary><i>Sensor ended</i> (SPEC §10): true a post with sound, false without, null a clear.</summary>
    public List<bool?> EndedCalls { get; } = [];
    /// <summary>The words of each post: true = <i>Sensor ended</i>, false = only that no readings come.</summary>
    public List<bool> EndedSure { get; } = [];
    public void PostSensorEnded(bool sure, bool sound)
    {
        EndedCalls.Add(sound);
        EndedSure.Add(sure);
    }
    public void ClearSensorEnded() => EndedCalls.Add(null);

    /// <summary>What was answered, in order (Windows only: its sound stops).</summary>
    public List<string> AnsweredIds { get; } = [];
    public void Answered(string id) => AnsweredIds.Add(id);
    public void SilenceAll() { }
}

/// <summary>A controller over a clock of the test's, everything it asks recorded.</summary>
public abstract class AlertControllerWorld
{
    private protected FakeClock Clock { get; init; } = new();
    private protected MemoryAlertStore Store { get; } = new();
    private protected RecordingNotifier Notifier { get; } = new();
    private protected RecordingWake Wake { get; } = new();

    private protected AlertController Controller(AlertSettings? settings = null) =>
        new(settings ?? new(), Clock, Store, Notifier, Wake);

    private protected int NowS => (int)Clock.Now.ToUnixTimeSeconds();
}

public sealed class AlertControllerTests : AlertControllerWorld
{
    Reading Reading(int mgdl, double minutesAgo = 0, double? rate = 0) =>
        new(Clock.Now.AddMinutes(-minutesAgo), mgdl, rate);

    Reading Low => Reading(60, rate: -0.5);

    RecordingNotifier.Call.Post First()
    {
        Assert.NotEmpty(Notifier.Posts);
        return Notifier.Posts[0];
    }

    [Fact]
    public void NoTimerAndNoAlarmBeforeTheFirstReading()
    {
        var c = Controller();
        Assert.Null(c.NextWake);
        Assert.Null(Wake.At);
        Clock.Advance(6 * 3600);
        c.Tick();
        Assert.Empty(Notifier.Posts);
        Assert.Null(c.NextWake);
    }

    [Fact]
    public void NoDataIsTimedByTheEngineNotByTheNextReading()
    {
        var c = Controller();
        c.Reading(Reading(110));
        var wait = new AlertSettings()[AlertKind.NoData].Threshold * 60;
        Assert.True(Wake.At <= Clock.Now.AddSeconds(wait));
        Clock.Advance(wait + 1);
        c.Tick();
        Assert.Contains(Notifier.Posts, p => p is { Kind: AlertKind.NoData, Sound: true });
    }

    [Fact]
    public void ALowFiresWithSoundAndItsCategory()
    {
        var c = Controller();
        c.Reading(Low);
        Assert.Equal((AlertKind.Low, true), (First().Kind, First().Sound));
        Assert.Equal(AlertNotificationIDs.AlertCategory, First().Category);
        Assert.True(c.UI.IsAlerting);
    }

    /// <summary>SPEC §9 through the controller: her pump, her bolus 90 min ago, a high that stays: it asks once with sound,
    /// a relaunch shows it again without sound, the high ending takes it away.</summary>
    [Fact]
    public void TheUnexplainedHighChecklistAsksOnceAndGoes()
    {
        var c = Controller();
        c.SetPumpSet(new(Clock.Now.AddDays(-3)));
        c.Treatments([new(TreatmentKind.RapidInsulin, Clock.Now.AddMinutes(-89))]);
        for (var m = 20; m >= 0; m -= 5) c.Reading(Reading(280, minutesAgo: m));
        Assert.Empty(Notifier.HighCalls); // 89 min after her bolus: not yet
        Clock.Advance(60);
        c.Reading(Reading(280));
        Assert.Equal([true], Notifier.HighCalls);
        Clock.Advance(300);
        c.Reading(Reading(282));
        Assert.Equal([true], Notifier.HighCalls); // once per high
        var relaunched = Controller();
        Assert.Equal([true, false], Notifier.HighCalls); // a relaunch: again without sound
        Clock.Advance(60);
        relaunched.Reading(Reading(283));
        Assert.Equal([true, false], Notifier.HighCalls); // a reading before the pump is heard keeps it
        relaunched.SetPumpSet(new(Clock.Now.AddDays(-3)));
        relaunched.Treatments([new(TreatmentKind.RapidInsulin, Clock.Now.AddMinutes(-96))]);
        Clock.Advance(240);
        relaunched.Reading(Reading(150));
        Assert.Equal([true, false, null], Notifier.HighCalls); // the high is over
    }

    /// <summary>SPEC §2 "Alert sources": her answer is her own glucose's only. On her own glucose the low the pump rings
    /// shows without sound; following someone else (a parent's PC with <i>Your pump</i> ticked) it rings as the rules
    /// decide.</summary>
    [Fact]
    public void AlertSourcesApplyOnlyToHerOwnGlucose()
    {
        var s = new AlertSettings { Rings = [AlertRinger.Pump] };
        s = s.With(AlertKind.Low, s[AlertKind.Low] with { Alarm = true });
        var c = Controller(s);
        c.Reading(Low);
        Assert.Equal((AlertKind.Low, false), (First().Kind, First().Sound));
        Assert.False(c.RingSettings.Ringing()[AlertKind.Low].Alarm);
        Store.State = null;
        Notifier.Calls.Clear();
        var following = Controller(s);
        following.SetFollowsSomeoneElse(true);
        following.Reading(Low);
        Assert.Equal((AlertKind.Low, true), (First().Kind, First().Sound));
        Assert.True(following.RingSettings.Ringing()[AlertKind.Low].Alarm);
        Assert.Equal([AlertRinger.Pump], following.Settings.Rings); // the stored answer stays for when it is hers again
    }

    /// <summary>SPEC §9: following someone else the checklist never asks (they'd be asked about "your bolus, your set"),
    /// and one up when the follow starts goes.</summary>
    [Fact]
    public void TheChecklistNeverAsksWhileFollowingSomeoneElse()
    {
        var c = Controller();
        c.SetFollowsSomeoneElse(true);
        c.SetPumpSet(new(Clock.Now.AddDays(-3)));
        c.Treatments([new(TreatmentKind.RapidInsulin, Clock.Now.AddMinutes(-95))]);
        for (var m = 20; m >= 0; m -= 5) c.Reading(Reading(280, minutesAgo: m));
        Assert.Empty(Notifier.HighCalls);
        c.SetFollowsSomeoneElse(false);
        Clock.Advance(60);
        c.Reading(Reading(281));
        Assert.Equal([true], Notifier.HighCalls); // her own glucose again: it asks
        c.SetFollowsSomeoneElse(true);
        Assert.Equal([true, null], Notifier.HighCalls); // following someone else: it goes
    }

    [Fact]
    public void EpisodesAndMutesSurviveARelaunchWithoutRingingAgain()
    {
        var c = Controller();
        c.Reading(Low);
        c.Perform(new AlertAction.MuteAll(Clock.Now.AddHours(1)));
        Assert.NotNull(Store.State);
        Clock.Advance(60);
        Notifier.Calls.Clear();
        var relaunched = Controller();
        // the alert that was up shows again silently, nothing rings
        Assert.DoesNotContain(Notifier.Posts, p => p.Sound);
        Assert.NotNull(relaunched.UI.MuteAllUntil);
    }

    [Fact]
    public void EveryMuteActionHasItsLogLine()
    {
        var c = Controller();
        c.Reading(Low);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 30));
        c.Perform(new AlertAction.Unmute(AlertSide.Low));
        c.Perform(new AlertAction.RemindLess(AlertSide.Low));
        c.Perform(new AlertAction.RemindAsUsual(AlertSide.Low));
        c.Perform(new AlertAction.MuteAll(Clock.Now.AddHours(2)));
        c.Perform(new AlertAction.UnmuteAll());
        c.Perform(new AlertAction.MuteAll(Mutes.MuteAllForever));
        c.Perform(new AlertAction.UnmuteAll());
        c.Perform(new AlertAction.Reshow(AlertSide.Low));
        var relax = new AlertSettings().NotificationActions.RelaxMin;
        Assert.Equal(
            [
                "Low alerts muted for 30 min", "Low alerts unmuted", $"Low reminders every {Durations.Text(relax)}",
                "Low reminders as usual", "All alerts muted for 2 h", "Alerts unmuted",
                "All alerts muted until you turn it off", "Alerts unmuted",
            ],
            Notifier.Lines);
    }

    [Fact]
    public void ATimedMuteAllEndingByItselfIsLoggedOnceBeforeWhatItLetsRing()
    {
        var c = Controller();
        c.Reading(Reading(110));
        c.Perform(new AlertAction.MuteAll(Clock.Now.AddMinutes(30)));
        Clock.Advance(1800);
        c.Reading(Low);
        Assert.Equal(["All alerts muted for 30 min", "Alerts back on"], Notifier.Lines);
        Assert.Contains(Notifier.Posts, p => p is { Kind: AlertKind.Low, Sound: true });
        Clock.Advance(60);
        c.Tick();
        Assert.Single(Notifier.Lines, "Alerts back on");
    }

    [Fact]
    public void BackInRangeByTheMarginIsLogged()
    {
        var c = Controller(new() { NotificationActions = new(BackMin: 0) });
        c.Reading(Low);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 60));
        Clock.Advance(300);
        c.Reading(Reading(110));
        Assert.Equal("Low back in range: alerts as usual", Notifier.Lines[^1]);
    }

    /// <summary><i>Repeat less</i> is offered where it would repeat less than now: at night by the night's own
    /// repeat.</summary>
    [Fact]
    public void TheButtonsAreTheHoursToo()
    {
        var s = new AlertSettings();
        var seldom = s.Night[AlertKind.Low] with { RepeatMin = s.NotificationActions.RelaxMin };
        // it is 8:00
        s = s with { Night = (s.Night with { On = true, From = 7 * 60, To = 9 * 60 }).With(AlertKind.Low, seldom) };
        var c = new AlertController(s, Clock, Store, Notifier, Wake, zone: () => TimeZoneInfo.Utc);
        c.Reading(Low);
        Assert.Equal(AlertNotificationIDs.AlertMuteOnlyCategory, First().Category);
    }

    [Fact]
    public void MuteActionPostsTheMutedNoteAndUnmuteRemovesIt()
    {
        var c = Controller();
        c.Reading(Low);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 30));
        Assert.Contains(new RecordingNotifier.Call.Muted(AlertSide.Low), Notifier.Calls);
        Assert.False(c.UI.IsAlerting);
        c.Perform(new AlertAction.Unmute(AlertSide.Low));
        Assert.Contains(new RecordingNotifier.Call.Unmuted(AlertSide.Low), Notifier.Calls);
    }

    [Fact]
    public void RemindLessShowsTheAlertAgainSilentlyWithRemindAsUsual()
    {
        var c = Controller();
        c.Reading(Low);
        var id = First().Id;
        Notifier.Calls.Clear();
        c.Perform(new AlertAction.RemindLess(AlertSide.Low));
        Assert.Equal(
            [new RecordingNotifier.Call.Post(AlertKind.Low, id, false, AlertNotificationIDs.AlertRelaxedCategory)],
            Notifier.Calls);
        Notifier.Calls.Clear();
        c.Perform(new AlertAction.RemindAsUsual(AlertSide.Low));
        Assert.Equal(
            [new RecordingNotifier.Call.Post(AlertKind.Low, id, false, AlertNotificationIDs.AlertCategory)],
            Notifier.Calls);
    }

    [Fact]
    public void AnUnreadableMuteReplyChangesNothingAndShowsTheAlertAgainSilently()
    {
        var c = Controller();
        c.Reading(Low);
        var first = First();
        var before = Store.State;
        Notifier.Calls.Clear();
        var action = App.Notifier.Action(AlertNotificationIDs.MuteAction, AlertSide.Low, "soon", c.Settings);
        c.Perform(action!);
        Assert.Equal([first with { Sound = false }], Notifier.Calls);
        Assert.Equal(before, Store.State);
        Assert.True(c.UI.IsAlerting);
    }

    [Fact]
    public void AnUnreadableReplyOnTheMutedNoteShowsItAgain()
    {
        var c = Controller();
        c.Reading(Low);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 30));
        Notifier.Calls.Clear();
        c.Perform(new AlertAction.Reshow(AlertSide.Low));
        Assert.Equal([new RecordingNotifier.Call.Muted(AlertSide.Low)], Notifier.Calls);
    }

    /// <summary>#194: <i>Treatment</i> on a low opens Add treatment answering the low (THE kinds' order: carbs first) and
    /// the low comes back silently (Windows removed it); nothing else changes.</summary>
    [Fact]
    public void TreatmentOpensAddTreatmentAndShowsTheAlertAgainSilently()
    {
        var c = Controller();
        c.CanLog = () => true;
        var opened = new List<AlertSide>();
        c.OpenAddTreatment = opened.Add;
        c.Reading(Low);
        var first = First();
        Assert.Equal(AlertNotificationIDs.AlertCategory + AlertNotificationIDs.TreatmentSuffix, first.Category);
        var before = Store.State;
        Notifier.Calls.Clear();
        c.Perform(new AlertAction.Treatment(AlertSide.Low));
        Assert.Equal([AlertSide.Low], opened);
        Assert.Equal([first with { Sound = false }], Notifier.Calls);
        Assert.Equal(before, Store.State);
        Assert.True(c.UI.IsAlerting);
        Assert.Null(AlertController.LogLine(new AlertAction.Treatment(AlertSide.Low), c.Settings, Clock.Now));
    }

    /// <summary><i>Treatment</i> on a high answers the high: rapid insulin first unless glucose is low (the owner's review,
    /// 2026-11-14; THE kinds' order).</summary>
    [Fact]
    public void TreatmentOnAHighOpensRapidInsulin()
    {
        var c = Controller();
        var opened = new List<AlertSide>();
        c.OpenAddTreatment = opened.Add;
        c.Perform(new AlertAction.Treatment(AlertSide.High));
        c.Perform(new AlertAction.Treatment(AlertSide.RisingFast));
        Assert.Equal([AlertSide.High, AlertSide.RisingFast], opened);
        static Treatment.Kind Focus(AlertSide s) =>
            KindOrder.Focus(new(190, 70, [s.MainKind.RawValue]), now: 0);
        Assert.All(opened, s => Assert.Equal(Treatment.Kind.Rapid, Focus(s)));
        Assert.Equal(Treatment.Kind.Carbs, Focus(AlertSide.FallingFast));
    }

    /// <summary>The muted note keeps <i>Treatment</i> first on a PC that can add entries; without it, the plain
    /// categories.</summary>
    [Fact]
    public void TreatmentOnlyWhereThisPCCanAddEntries()
    {
        var c = Controller();
        c.Reading(Low);
        Assert.DoesNotContain(AlertNotificationIDs.TreatmentSuffix, First().Category);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 30));
        Assert.Equal(AlertNotificationIDs.MutedNoteCategory, Notifier.MutedCategories[^1]);
        c.CanLog = () => true;
        c.Perform(new AlertAction.Reshow(AlertSide.Low));
        Assert.Equal(
            AlertNotificationIDs.MutedNoteCategory + AlertNotificationIDs.TreatmentSuffix, Notifier.MutedCategories[^1]);
    }

    // MARK: mirroring

    AlertPayload Payload(string kind, bool fires) =>
        new("w1", kind, fires, NowS, NowS, Sgv: 60, Rate: -0.5, Threshold: 70);

    [Fact]
    public void AMirroredAlertComesBackSilentlyAfterRemindLessAndAnUnreadableReply()
    {
        var c = Controller();
        c.SetMirroring(true);
        c.WearerAlert(Payload("low", fires: true));
        RecordingNotifier.Call[] silent =
            [new RecordingNotifier.Call.Post(AlertKind.Low, "w1", false, AlertNotificationIDs.AlertRelaxedCategory)];
        Notifier.Calls.Clear();
        c.Perform(new AlertAction.RemindLess(AlertSide.Low));
        Assert.Equal(silent, Notifier.Calls);
        Notifier.Calls.Clear();
        c.Perform(new AlertAction.Reshow(AlertSide.Low));
        Assert.Equal(silent, Notifier.Calls);
    }

    [Fact]
    public void MirroringShowsTheWearersAlertAndRunsOnlyNoDataHere()
    {
        var c = Controller();
        c.SetMirroring(true);
        c.Reading(Low); // a low here: the wearer decides, not this PC
        Assert.Empty(Notifier.Posts);
        c.WearerAlert(Payload("low", fires: true));
        Assert.Contains(Notifier.Posts, p => p is { Kind: AlertKind.Low, Id: "w1", Sound: true });
        c.WearerAlert(Payload("low", fires: false));
        Assert.Equal(new RecordingNotifier.Call.Clear(AlertGroup.Level), Notifier.Calls[^1]);
    }

    [Fact]
    public void AMirroredMuteSurvivesARelaunch()
    {
        var c = Controller();
        c.SetMirroring(true);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 60));
        var relaunched = Controller();
        relaunched.SetMirroring(true);
        Notifier.Calls.Clear();
        relaunched.WearerAlert(Payload("low", fires: true));
        Assert.Empty(Notifier.Posts);
    }

    /// <summary>The wearer's alert that was up shows again after a relaunch, without sound, and follows the readings: it
    /// would stay with the value from before.</summary>
    [Fact]
    public void AMirroredAlertUpFollowsTheReadingsAlsoAfterARelaunch()
    {
        var c = Controller();
        c.SetMirroring(true);
        c.WearerAlert(Payload("low", fires: true));
        Clock.Advance(60);
        var relaunched = Controller();
        relaunched.SetMirroring(true);
        Assert.False(Notifier.Posts[^1].Sound);
        relaunched.Reading(Reading(54, rate: -2));
        Assert.Equal(54, Notifier.Values[^1]);
        Assert.Single(Notifier.Posts, p => p.Sound);
    }

    /// <summary>The rules here judge no fall while this PC mirrors the wearer's alerts, so they can't say that one is over:
    /// the note, the log and the panel go on saying that it is muted, as it is.</summary>
    [Fact]
    public void AMirroredMuteOfAFastFallIsNeverSaidToBeOverWhileItHolds()
    {
        var on = new AlertSettings();
        var c = Controller(on.With(AlertKind.FallingFast, on[AlertKind.FallingFast] with { On = true }));
        c.SetMirroring(true);
        c.Perform(new AlertAction.Mute(AlertSide.FallingFast, 120));
        Notifier.Calls.Clear();
        var read = new List<Reading>();
        for (var m = 0; m < 30; m++)
        {
            Clock.Advance(60);
            read.Add(Reading(200 - 3 * m, rate: -3));
            c.Reading(TrendRate.Annotate(read, TrendSetting.Sensor)[^1]);
        }
        Assert.DoesNotContain(new RecordingNotifier.Call.Unmuted(AlertSide.FallingFast), Notifier.Calls);
        Assert.DoesNotContain(Notifier.Lines, l => l.Contains("back in range", StringComparison.Ordinal));
        c.RefreshUI();
        var line = Assert.Single(c.UI.Quiets);
        Assert.Equal(AlertSide.FallingFast, line.Side);
        Assert.IsType<QuietReason.SideMuted>(line.Quiet);
        c.WearerAlert(Payload("falling_fast", fires: true));
        Assert.Empty(Notifier.Posts);
    }

    /// <summary>#6: following someone else (or stopping) starts fresh: this PC's Mute all and side mutes end; a <i>Settings
    /// from</i> change (mirroring on / off) keeps them.</summary>
    [Fact]
    public void WhoseReadingsChangedEndsTheMutesSettingsFromKeepsThem()
    {
        var c = Controller();
        c.Perform(new AlertAction.MuteAll(Clock.Now.AddHours(1)));
        c.Perform(new AlertAction.Mute(AlertSide.Low, 60));
        c.SetMirroring(true);
        c.SetMirroring(false);
        Assert.NotNull(c.UI.MuteAllUntil);
        c.ResetMonitoring();
        Assert.Null(c.UI.MuteAllUntil);
        Assert.Empty(c.UI.Quiets);
    }

    /// <summary>#128: after an ending, a reading still on its way (stamped before it) can't arm no data again, also after a
    /// relaunch; the next source's start clears the fence, so a join's backfill counts.</summary>
    [Fact]
    public void AnEndingFencesQueuedReadingsAJoinDoesNot()
    {
        var c = Controller();
        c.Reading(Reading(110));
        c.ResetMonitoring();
        Clock.Advance(60);
        c.Reading(Reading(111, minutesAgo: 2)); // queued before the ending
        Assert.Null(c.NextWake);
        var relaunched = Controller();
        relaunched.Reading(Reading(112, minutesAgo: 1.5));
        Assert.Null(relaunched.NextWake);
        relaunched.SourceStarted(); // a join: its backfill counts
        relaunched.Reading(Reading(113, minutesAgo: 5));
        Assert.NotNull(relaunched.NextWake);
    }

    [Fact]
    public void StoppingFollowingDisarmsNoData()
    {
        var c = Controller();
        c.Reading(Reading(110));
        c.ResetMonitoring();
        Assert.Null(c.NextWake);
        Clock.Advance(3 * 3600);
        c.Tick();
        Assert.DoesNotContain(Notifier.Posts, p => p.Kind == AlertKind.NoData);
    }

    AlertPayload VeryLow(int? esc = null, bool answered = false) =>
        new("v1", "very_low", Fires: !answered, NowS, NowS, Sgv: 50, Threshold: 55) { Esc = esc, Answered = answered };

    /// <summary>#39: the wearer's very low nobody answered there shows through this PC's own Mute once, and its answer
    /// shows it plain again without sound; this PC can turn escalations off.</summary>
    [Fact]
    public void AnEscalatedVeryLowBreaksThroughThisPCsMuteOnceAndAnAnswerShowsItPlain()
    {
        var c = Controller();
        c.SetMirroring(true);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 60));
        Notifier.Calls.Clear();
        c.WearerAlert(VeryLow());
        Assert.Empty(Notifier.Posts);
        c.WearerAlert(VeryLow(esc: 5));
        Assert.Contains(Notifier.Posts, p => p is { Kind: AlertKind.VeryLow, Id: "v1", Sound: true });
        Notifier.Calls.Clear();
        c.WearerAlert(VeryLow(esc: 5)); // the same escalated copy again (another relay): nothing new
        Assert.Empty(Notifier.Posts);
        c.WearerAlert(VeryLow(answered: true));
        Assert.Contains(Notifier.Posts, p => p is { Kind: AlertKind.VeryLow, Id: "v1", Sound: false });
        // its alarm stops here too
        Assert.Contains(AlertNotificationIDs.NotificationID(AlertGroup.Level), Notifier.AnsweredIds);
    }

    [Fact]
    public void APCThatTurnedEscalationsOffKeepsItsMute()
    {
        var c = Controller();
        c.SetSettings(new() { Escalation = new(Follow: false) });
        c.SetMirroring(true);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 60));
        Notifier.Calls.Clear();
        c.WearerAlert(VeryLow(esc: 5));
        Assert.Empty(Notifier.Posts);
    }

    // MARK: the clock and the place

    /// <summary>The clock set back an hour: the low that rings after it names its own value, not the one of a reading dated
    /// an hour later.</summary>
    [Fact]
    public void AnAlertAfterTheClockWasSetBackNamesItsOwnValue()
    {
        var c = Controller();
        c.Reading(Reading(110));
        Clock.SetForward(-3600);
        c.Tick();
        Clock.Advance(300);
        c.Reading(Low);
        Assert.Equal([60d], Notifier.Values);
    }

    /// <summary>Night is night where the person is now (SPEC §1 "Night alerts": local time of the device). They fly from
    /// UTC to UTC+9 with Sukrara open: at noon UTC it is 21:00 there, past the night's start, and its own rule for a high
    /// counts at once. A minute before the night of another place, the timer is set for its start.</summary>
    [Fact]
    public void TheNightIsWhereThePCIsNow()
    {
        var home = TimeZoneInfo.Utc;
        var there = TimeZoneInfo.CreateCustomTimeZone("there", TimeSpan.FromHours(9), "there", "there");
        var here = home;
        // the clock says noon
        Clock.SetForward(12 * 3600 - Clock.Now.TimeOfDay.TotalSeconds);
        var s = new AlertSettings();
        s = s with { Night = s.Night with { On = true, From = 20 * 60, To = 7 * 60 } };
        s = s with { Night = s.Night.With(AlertKind.High, s.Night[AlertKind.High] with { On = false }) };
        var c = new AlertController(s, Clock, Store, Notifier, Wake, zone: () => here);
        c.Reading(Reading(200));
        Assert.Equal(AlertKind.High, First().Kind);
        Assert.Null(c.UI.NightUntil);
        here = there;
        // what the app does when Windows says that the time or its zone changed
        c.Tick();
        Assert.Equal(new RecordingNotifier.Call.Clear(AlertGroup.Level), Notifier.Calls[^1]);
        // 7:00 there is 22:00 at home
        Assert.Equal(Clock.Now.AddHours(10), c.UI.NightUntil);
        here = home;
        c.Tick();
        Assert.Null(c.UI.NightUntil);
        Assert.Equal(AlertKind.High, Notifier.Posts[^1].Kind);
        // 19:59 there
        here = TimeZoneInfo.CreateCustomTimeZone("nearly", new TimeSpan(7, 59, 0), "nearly", "nearly");
        c.Tick();
        Assert.Null(c.UI.NightUntil);
        Assert.Equal(Clock.Now.AddMinutes(1), Wake.At);
        Clock.Advance(60);
        c.Tick();
        Assert.Equal(new RecordingNotifier.Call.Clear(AlertGroup.Level), Notifier.Calls[^1]);
        Assert.Equal(Clock.Now.AddHours(11), c.UI.NightUntil);
    }
}
