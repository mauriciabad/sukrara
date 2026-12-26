// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Every timeline of <c>contracts/alerts/scenarios</c> through the PC's whole delivery: the real
/// <see cref="AlertController"/>, <see cref="Notifier"/>, <see cref="ToastXml"/> and <see cref="NotificationResponder"/>
/// over a simulated Windows and virtual time (Android's <c>AlertRuntimeTest</c>). What is compared isn't what the rules
/// decide but what the person sees and hears. Expectations never change here (CLAUDE.md).</summary>
public sealed class AlertRuntimeTests
{
    public static TheoryData<Scenario> Scenarios => [.. Scenario.All()];

    [Theory, MemberData(nameof(Scenarios), DisableDiscoveryEnumeration = true)]
    public void Timeline(Scenario sc) => Holds(sc, crashes: false);

    /// <summary>The same with Sukrara crashing after every single instant and opening again over what it had saved, its
    /// source answering with the newest reading it has: every alert still comes, once, at its time. (When one goes away
    /// isn't compared: judged anew, a corrected reading or a rise can end it one reading earlier.)</summary>
    [Theory, MemberData(nameof(Scenarios), DisableDiscoveryEnumeration = true)]
    public void TimelineWithACrashAfterEveryInstant(Scenario sc) => Holds(sc, crashes: true);

    static void Holds(Scenario sc, bool crashes) =>
        Holds(sc, crashes, setup => new DirectAlerts(setup), crashes ? AsksFirstAfterACrash : AsksFirst);

    /// <summary>Plays <paramref name="sc"/> on two devices whose alerts <paramref name="make"/> gives, and holds what they
    /// did against it. <paramref name="known"/>: what is known to differ, by the timeline's title, exactly.</summary>
    internal static void Holds(
        Scenario sc, bool crashes, Func<ScenarioSetup, TimelineAlerts> make,
        IReadOnlyDictionary<string, string[]>? known = null)
    {
        var devices = new List<RuntimeDevice>();
        var diffs = ScenarioRun.Run(sc, setup =>
        {
            var device = new RuntimeDevice(setup, make(setup)) { Crashes = crashes };
            devices.Add(device);
            return device;
        }, clears: !crashes);
        if (known?.GetValueOrDefault(sc.Title) is { } differs)
        {
            Assert.Equal(differs, diffs);
            diffs.Clear();
        }
        foreach (var d in devices)
        {
            d.LivesOnWithoutReadings();
            diffs.AddRange(d.Broken);
        }
        Assert.True(diffs.Count == 0, $"{sc}\n{string.Join("\n", diffs)}");
    }

    const string TwoAbsences =
        "A No data without repeats, the app gone for over five minutes: it rings once more, as readings may have come and stopped again";

    /// <summary>Opened again, the C# rules ask the source before they say that nothing comes, which no timeline has (SPEC §1 "A
    /// source that must be asked"): this No data rings two minutes later. Android's, which decide here, play it as it is.
    /// </summary>
    internal static readonly Dictionary<string, string[]> AsksFirst = new()
    {
        [TwoAbsences] =
        [
            "minute 40: expected [clear no_data, No glucose data], got [clear no_data]",
            "minute 42: expected [nothing], got [No glucose data]",
        ],
    };
    /// <summary>The same where what goes away isn't compared.</summary>
    internal static readonly Dictionary<string, string[]> AsksFirstAfterACrash = new()
    {
        [TwoAbsences] =
        [
            "minute 40: expected [No glucose data], got [nothing]", "minute 42: expected [nothing], got [No glucose data]",
        ],
    };

    /// <summary>The device isn't vacuous: silence where the timeline wants an alert is reported.</summary>
    [Fact]
    public void AMissingAlertIsReported()
    {
        var sc = Scenario.Parse("t.txt", "scenario nothing expected\n 0 glucose 50\n 2")[0];
        var diffs = ScenarioRun.Run(sc, setup => new RuntimeDevice(setup, new DirectAlerts(setup)));
        Assert.Contains("minute 0: expected [nothing], got [Very low glucose]", diffs);
    }
}

/// <summary>A timeline's clock, set by hand.</summary>
sealed class TimelineClock(DateTimeOffset start) : TimeSource
{
    public DateTimeOffset Now { get; set; } = start;
    public double? Monotonic { get; set; } = start.TimeIntervalSince1970;
    public double? Asleep => 0;
}

/// <summary>The alerts of one PC on a timeline, however they are made: what its app tells them, over a simulated Windows
/// (<see cref="AlertController"/> says what each does).</summary>
interface TimelineAlerts
{
    TimelineClock Clock { get; }
    FakeCenter Center { get; }
    FakePlayer Player { get; }
    /// <summary>The event log's lines that no notification says.</summary>
    event Action<string>? Logged;
    /// <summary>That a side is back in range comes after what it led to (docs/67 <c>did</c>).</summary>
    bool TellsBackLate { get; }
    /// <summary>When they want to look again.</summary>
    DateTimeOffset? WakesAt { get; }
    IEnumerable<AlertGroup> DismissedGroups { get; }

    /// <summary><see cref="Clock"/> has moved on, or back.</summary>
    void TimeMoved();
    /// <summary>The PC is in another time zone.</summary>
    void SetZone(TimeZoneInfo zone);
    /// <summary>They end without a goodbye and begin again over what they had saved.</summary>
    void Open(AlertSettings settings);
    void SetMirroring();
    void SetPumpFollowing();
    void SetPumpSet(PumpSetNow set);
    void SourceStarted();
    void ResetMonitoring();
    void Reading(Reading r, bool answered = true);
    void Sensor(SensorWindow? window);
    void Treatments(ValueList<AlertTreatment> list);
    void SetSettings(AlertSettings s);
    void WearerAlert(AlertPayload p);
    void SensorEnd(SensorEndNow? now);
    void PumpAlarms(PumpAlarmsNow now);
    void Tick();
    /// <summary>The person, in the panel.</summary>
    void Perform(AlertAction action);
    /// <summary>The person, on the notification; false = there is no such one or no such button.</summary>
    bool Answers(string id, string action, string? choice = null);
}

/// <summary>The controller in this process (<see cref="AlertRig"/>).</summary>
sealed class DirectAlerts : TimelineAlerts
{
    readonly AlertRig rig;
    TimeZoneInfo zone = TimeZoneInfo.Utc;

    public DirectAlerts(ScenarioSetup setup)
    {
        Clock = new(setup.Start);
        rig = new AlertRig(
            Clock, setup.Settings, () => zone, wearersOwn: setup.Role == ScenarioRole.Wearer);
        rig.Logged += line => Logged?.Invoke(line);
    }

    public TimelineClock Clock { get; }
    public FakeCenter Center => rig.Center;
    public FakePlayer Player => rig.Player;
    public event Action<string>? Logged;
    public bool TellsBackLate => false;
    public DateTimeOffset? WakesAt => rig.Wake.At;
    public IEnumerable<AlertGroup> DismissedGroups => rig.Alerts.DismissedGroups;

    public void TimeMoved() { }
    public void SetZone(TimeZoneInfo zone) => this.zone = zone;
    public void Open(AlertSettings settings) => rig.Open(settings);
    public void SetMirroring() => rig.Alerts.SetMirroring(true);
    public void SetPumpFollowing() => rig.Alerts.SetPumpFollowing(true);
    public void SetPumpSet(PumpSetNow set) => rig.Alerts.SetPumpSet(set);
    public void SourceStarted() => rig.Alerts.SourceStarted();
    public void ResetMonitoring() => rig.Alerts.ResetMonitoring();
    public void Reading(Reading r, bool answered = true) => rig.Alerts.Reading(r, answered: answered);
    public void Sensor(SensorWindow? window) => rig.Alerts.Sensor(window);
    public void Treatments(ValueList<AlertTreatment> list) => rig.Alerts.Treatments(list);
    public void SetSettings(AlertSettings s) => rig.Alerts.SetSettings(s);
    public void WearerAlert(AlertPayload p) => rig.Alerts.WearerAlert(p);
    public void SensorEnd(SensorEndNow? now) => rig.Alerts.SensorEnd(now);
    public void PumpAlarms(PumpAlarmsNow now) => rig.Alerts.PumpAlarms(now);
    public void Tick() => rig.Alerts.Tick();
    public void Perform(AlertAction action) => rig.Alerts.Perform(action);
    public bool Answers(string id, string action, string? choice = null) => rig.Answers(id, action, choice);
}

/// <summary>A PC on a timeline. It tells what its Windows shows and what sounds, and holds every instant against the rules
/// of the delivery (<see cref="Broken"/>).</summary>
sealed class RuntimeDevice : ScenarioDevice
{
    readonly ScenarioRole role;
    readonly ScenarioReport report;
    readonly TimelineClock clock;
    AlertSettings settings;
    TimeZoneInfo zone = TimeZoneInfo.Utc;
    TimelineAlerts Alerts { get; }
    readonly DateTimeOffset start;

    /// <summary>Sukrara crashes at the end of every instant and is open again at once.</summary>
    public bool Crashes { get; init; }

    /// <summary>The delivery's own rules that were broken, one line each.</summary>
    public List<string> Broken { get; } = [];

    /// <summary>What each alert's notification says: the kind, its treatments and whether nobody answered, by its
    /// title.</summary>
    static readonly Dictionary<string, (AlertKind Kind, int Treated, bool Escalated)> titles = (
        from kind in AlertKind.AllCases
        from treated in new[] { 0, 1, 2 }
        from escalated in new[] { false, true }
        let f = new AlertFiring("", kind, default, 0, 1, treated)
        select (Title: new AlertText(AppLanguage.En).Title(f, escalated), kind, treated, escalated))
        .DistinctBy(x => x.Title).ToDictionary(x => x.Title, x => (x.kind, x.treated, x.escalated));

    static readonly Dictionary<string, AlertGroup> groups =
        AlertGroup.AllCases.ToDictionary(AlertNotificationIDs.NotificationID, g => g);
    static readonly Dictionary<string, PumpAlertKind> pumps =
        PumpAlertKind.AllCases.ToDictionary(AlertNotificationIDs.PumpNotificationID, k => k);

    /// <summary>The alert each group has had since its last clear, also one the person closed: its firing and
    /// kind.</summary>
    readonly Dictionary<AlertGroup, (string Firing, AlertKind Kind)> open = [];
    readonly HashSet<PumpAlertKind> pumpOpen = [];
    bool endedOpen, checkOpen, starting;
    readonly HashSet<AlertGroup> resumed = [];
    /// <summary>The wearer's alerts that a start took away, as nobody knew whether they last: there again without sound with the
    /// first glucose that says so (SPEC §4), by their firing.</summary>
    readonly Dictionary<AlertGroup, string> away = [];
    DateTimeOffset? startedAt;
    /// <summary>What it does now is nobody's to compare.</summary>
    bool unseen;

    ValueList<AlertTreatment> treatments = [];
    SensorWindow? sensor;
    SensorEndNow? sensorEnd;
    PumpSetNow? pumpSet;
    /// <summary>The newest reading: one can come after a newer one.</summary>
    Reading? newest;
    bool sourceRuns;
    int rings;

    public RuntimeDevice(ScenarioSetup setup, TimelineAlerts alerts)
    {
        (role, report, settings, start) = (setup.Role, setup.Report, setup.Settings, setup.Start);
        (Alerts, clock) = (alerts, alerts.Clock);
        Alerts.Center.Posted += Shows;
        Alerts.Center.Gone += Goes;
        Alerts.Logged += Logs;
        SetUp();
    }

    /// <summary>What the app tells the alerts when it opens.</summary>
    void SetUp()
    {
        if (role == ScenarioRole.Mirror) Alerts.SetMirroring();
        if (role != ScenarioRole.Wearer) Alerts.SetPumpFollowing();
        if (pumpSet != null) Alerts.SetPumpSet(pumpSet);
    }

    // MARK: what the person sees and hears

    void Break(string rule) =>
        Broken.Add($"{role} at {(clock.Now - start).TotalMinutes:0.##} min: {rule}");

    void Shows(NotificationRequest r)
    {
        var c = r.Content;
        // Sukrara plays before it posts: a new ring since the last post is this one's
        var ours = Alerts.Player.Rings.Count > rings;
        rings = Alerts.Player.Rings.Count;
        if (ours && c.Sound != AlertSound.None) Break($"two sounds for {r.Id}");
        if (ours && Alerts.Player.Rings[^1].Id != r.Id) Break($"another notification's sound with {r.Id}");
        var sounds = ours || c.Sound != AlertSound.None;
        if (sounds && c.Level == InterruptionLevel.Passive) Break($"{r.Id} sounds but never shows a banner");

        if (unseen)
        {
            if (sounds) Break($"{r.Id} sounds because Sukrara was opened");
        }
        else if (groups.TryGetValue(r.Id, out var group)) AlertShows(r, group, sounds);
        else if (pumps.TryGetValue(r.Id, out var pump))
        {
            pumpOpen.Add(pump);
            if (sounds) report.PumpRang(pump);
            else if (starting) report.PumpResumed(pump);
            else report.PumpShown(pump);
        }
        else if (r.Id == AlertNotificationIDs.SensorEndedID)
        {
            endedOpen = true;
            if (sounds) report.SensorEndedRang();
            else report.SensorEndedShown();
        }
        else if (r.Id == AlertNotificationIDs.HighCheckID)
        {
            checkOpen = true;
            if (sounds) report.CheckAsked(quiet: false);
            else if (starting) report.CheckResumed();
            else report.CheckAsked(quiet: true);
        }
        else if (sounds) Break($"{r.Id} sounds");
    }

    void AlertShows(NotificationRequest r, AlertGroup group, bool sounds)
    {
        // a mirroring follower's own no data isn't run (SPEC §7)
        if (role == ScenarioRole.Mirror && group == AlertGroup.NoData) return;
        var (kind, treated, escalated) = titles[r.Content.Title];
        var firing = r.Content.UserInfo[Notifier.FiringKey];
        var known = open.TryGetValue(group, out var was) && was.Firing == firing;
        open[group] = (firing, kind);
        var rule = settings.At(clock.Now, zone);
        if (sounds)
        {
            var alarm = r.Content.Level == InterruptionLevel.Alarm;
            if (alarm != Alerts.Player.Going.ContainsKey(r.Id)) Break($"{kind} like an alarm must go on sounding, no other");
            report.Rang(kind, treated, alarm ? AlertRing.Alarm : AlertRing.Notification, escalated);
        }
        // the alert that was up, once a start
        else if (starting)
        {
            if (resumed.Add(group)) report.Resumed(kind);
        }
        // the same alert with another value, or without "no response" once it was answered
        else if (known) return;
        else if (away.Remove(group, out var before) && before == firing) report.Resumed(kind);
        else if (rule.Ring(kind) == AlertRing.Silent) report.Rang(kind, treated, AlertRing.Silent);
        else report.Shown(kind, treated);
    }

    void Goes(string id)
    {
        if (Alerts.Player.Going.ContainsKey(id)) Break($"{id} is gone and still sounds");
        if (unseen) return;
        if (groups.TryGetValue(id, out var group) && open.Remove(group, out var was))
        {
            if (role == ScenarioRole.Mirror && startedAt == clock.Now) away[group] = was.Firing;
            report.Cleared(was.Kind);
        }
        else if (pumps.TryGetValue(id, out var pump) && pumpOpen.Remove(pump)) report.PumpCleared(pump);
        else if (id == AlertNotificationIDs.SensorEndedID && endedOpen)
        {
            endedOpen = false;
            report.SensorEndedCleared();
        }
        else if (id == AlertNotificationIDs.HighCheckID && checkOpen)
        {
            checkOpen = false;
            report.CheckCleared();
        }
    }

    /// <summary>What only the event log says.</summary>
    void Logs(string line)
    {
        foreach (var side in AlertSide.AllCases)
            if (line == AlertLog.Back(side)) report.Back(side, late: Alerts.TellsBackLate);
        foreach (var kind in AlertKind.AllCases)
            if (line == AlertLog.Answered(kind)) report.Answered(kind);
    }

    // MARK: inputs

    public void Now(DateTimeOffset now, double monotonic)
    {
        // the clock was set back: what was read is as old as it was
        if (now < clock.Now && newest is { } r) newest = r with { T = r.T - (clock.Now - now) };
        (clock.Now, clock.Monotonic) = (now, monotonic);
        Alerts.TimeMoved();
    }

    public void Zone(TimeZoneInfo zone)
    {
        this.zone = zone;
        Alerts.SetZone(zone);
    }

    public void Reads(Reading reading)
    {
        if (!(reading.T < newest?.T)) newest = reading;
        // the app has a source before it has a reading
        StartSource();
        Alerts.Reading(reading);
    }

    void StartSource()
    {
        if (!sourceRuns) Alerts.SourceStarted();
        sourceRuns = true;
    }

    public void Do(AlertInput input)
    {
        switch (input)
        {
            case AlertInput.Sensor { Window: var w }:
                sensor = w;
                Alerts.Sensor(w);
                break;
            case AlertInput.Source:
                // another one: what was read before is over
                if (sourceRuns) Alerts.ResetMonitoring();
                sourceRuns = false;
                newest = null;
                StartSource();
                break;
            case AlertInput.Treatments { List: var list }:
                treatments = list;
                Alerts.Treatments(list);
                break;
            case AlertInput.Settings { Now: var s }:
                settings = s;
                Alerts.SetSettings(s);
                break;
            case AlertInput.Tick: Alerts.Tick(); break;
            default: Act(input); break;
        }
    }

    /// <summary>The person: on the notification when it has the button, else in the panel.</summary>
    void Act(AlertInput input)
    {
        (AlertSide? Side, string Button, AlertAction Panel) chosen = input switch
        {
            AlertInput.Mute m => (m.Side, AlertNotificationIDs.MuteAction, new AlertAction.Mute(m.Side, m.Minutes)),
            AlertInput.RemindLess m =>
                (m.Side, AlertNotificationIDs.RemindLessAction, new AlertAction.RemindLess(m.Side)),
            AlertInput.Unmute m => (m.Side, AlertNotificationIDs.UnmuteAction, new AlertAction.Unmute(m.Side)),
            AlertInput.RemindAsUsual m =>
                (m.Side, AlertNotificationIDs.RemindAsUsualAction, new AlertAction.RemindAsUsual(m.Side)),
            AlertInput.MuteAll m => (null, "", new AlertAction.MuteAll(m.Until)),
            AlertInput.UnmuteAll => (null, "", new AlertAction.UnmuteAll()),
            _ => throw new ArgumentOutOfRangeException(nameof(input), input, null),
        };
        var (side, button, panel) = chosen;
        var id = side is not { } of ? "" : button == AlertNotificationIDs.UnmuteAction
            ? AlertNotificationIDs.MutedNotificationID(of) : AlertNotificationIDs.NotificationID(of.MainKind.Group);
        var on = Alerts.Center.Up.GetValueOrDefault(id)?.Content.UserInfo.GetValueOrDefault(Notifier.SideKey);
        var choice = (input as AlertInput.Mute)?.Minutes.ToString(System.Globalization.CultureInfo.InvariantCulture);
        if (on != side?.RawValue || !Alerts.Answers(id, button, choice)) Alerts.Perform(panel);
        if (side != null && Alerts.Player.Going.ContainsKey(id)) Break($"{id} was answered and still sounds");
    }

    public void Hears(EscalationWatch.Event alert)
    {
        static AlertPayload Of(AlertFiring f, bool fires) => new(
            f.Id, f.Kind.RawValue, fires, (int)f.At.ToUnixTimeSeconds(), (int?)f.Reading?.At.ToUnixTimeSeconds(),
            (int?)f.Reading?.Mgdl, f.Reading?.Rate, f.Threshold, f.N, f.Treated);
        Alerts.WearerAlert(alert switch
        {
            EscalationWatch.Event.Fire e => Of(e.Firing, fires: true) with { Esc = e.Esc },
            EscalationWatch.Event.Show e => Of(e.Firing, fires: false) with { Shows = true },
            EscalationWatch.Event.Clear e => Of(e.Firing, fires: false),
            EscalationWatch.Event.Answered e => new AlertPayload(
                e.Id, e.Kind.RawValue, Fires: false, (int)clock.Now.ToUnixTimeSeconds())
            { Answered = true },
            _ => throw new ArgumentOutOfRangeException(nameof(alert), alert, null),
        });
    }

    public void SensorEnd(SensorEndNow? now)
    {
        sensorEnd = now;
        Alerts.SensorEnd(now);
    }
    public void Pump(PumpAlarmsNow now) => Alerts.PumpAlarms(now);

    public void PumpSet(PumpSetNow set)
    {
        pumpSet = set;
        Alerts.SetPumpSet(set);
    }

    // MARK: closing, starting again, time

    void Close(string id)
    {
        if (!Alerts.Answers(id, NotificationResponse.Dismiss)) Break($"{id} isn't there to be closed");
        if (Alerts.Player.Going.ContainsKey(id)) Break($"{id} was closed and still sounds");
    }

    public void Swipe(AlertKind kind) => Close(AlertNotificationIDs.NotificationID(kind.Group));
    public void Swipe(PumpAlertKind kind) => Close(AlertNotificationIDs.PumpNotificationID(kind));
    public void SwipeSensorEnded() => Close(AlertNotificationIDs.SensorEndedID);
    public void SwipeCheck() => Close(AlertNotificationIDs.HighCheckID);

    public void Restart()
    {
        // no goodbye: what counts is what was saved up to here
        starting = true;
        startedAt = clock.Now;
        resumed.Clear();
        // closed for a while: by now Windows may have said that Sukrara stopped, and a start takes that away
        Alerts.Center.Pass();
        Alerts.Center.CameByItself.Clear();
        Alerts.Open(settings);
        if (Alerts.Center.Up.ContainsKey(LastWord.Id)) Break("the notice that Sukrara stopped is still there after a start");
        // one the person closed is still the episode's alert, on the record and not on screen
        foreach (var g in Alerts.DismissedGroups)
        {
            if (Alerts.Center.Up.ContainsKey(AlertNotificationIDs.NotificationID(g))) Break($"{g} was closed and is back");
            if (!unseen && open.TryGetValue(g, out var alert)) report.Resumed(alert.Kind);
        }
        starting = false;
        // the app reads its stores and says what is set up, first that a source is read (the Mac's order), then shows the last
        // reading it kept
        if (sourceRuns) Alerts.SourceStarted();
        SetUp();
        Alerts.Treatments(treatments);
        if (sensor != null) Alerts.Sensor(sensor);
        // the one it kept: her own source answers with it, a follow shows it before the wearer is heard; after a crash the
        // source has already answered
        if (newest != null) Alerts.Reading(newest, answered: unseen || role == ScenarioRole.Wearer);
        if (unseen) Alerts.SensorEnd(sensorEnd);
    }

    public void Tick() => Alerts.Tick();

    public void Settle()
    {
        if (Alerts.WakesAt <= clock.Now) Alerts.Tick();
        if (Alerts.WakesAt <= clock.Now) Break("its timer asks for a moment that is over");
        // Sukrara lives: the notice that it stopped never comes
        Alerts.Center.Pass();
        if (Alerts.Center.CameByItself.Count > 0) Break("Windows says that Sukrara stopped, and it runs");
        Alerts.Center.CameByItself.Clear();
        ShowsNow();
        if (!Crashes) return;
        unseen = true;
        Restart();
        unseen = false;
    }

    /// <summary>From here on nothing comes any more and Sukrara runs. The notice that it stopped must wait for exactly
    /// <see cref="LastWord.Margin"/> after the moment <i>No data</i> then rings: what Windows would say had it died
    /// now.</summary>
    public void LivesOnWithoutReadings()
    {
        unseen = true;
        var now = clock.Now;
        var waits = Alerts.Center.Scheduled.GetValueOrDefault(LastWord.Id)?.At;
        DateTimeOffset? rang = null;
        void Hears(NotificationRequest r)
        {
            if (r.Id == AlertNotificationIDs.NotificationID(AlertGroup.NoData) && r.Content.Level != InterruptionLevel.Passive)
                rang ??= clock.Now;
        }
        Alerts.Center.Posted -= Shows;
        Alerts.Center.Posted += Hears;
        while (rang == null && Alerts.WakesAt is { } at && at - now < TimeSpan.FromHours(48))
        {
            clock.Monotonic += Math.Max(0, (at - clock.Now).TotalSeconds);
            clock.Now = at > clock.Now ? at : clock.Now.AddSeconds(1);
            Alerts.TimeMoved();
            Alerts.Tick();
        }
        if (waits != rang?.AddSeconds(LastWord.Margin))
            Broken.Add($"{role}: No data rings {(rang == null ? "never" : $"at {(rang.Value - start).TotalMinutes:0.##} min")}, "
                + $"the notice waits for {(waits == null ? "never" : $"{(waits.Value - start).TotalMinutes:0.##} min")}");
    }

    /// <summary>An alert that is up says the newest reading (#195), but for the seconds after it rang.</summary>
    void ShowsNow()
    {
        if (newest is not { } r) return;
        foreach (var g in new[] { AlertGroup.Level, AlertGroup.Rate })
        {
            if (Alerts.Center.Up.GetValueOrDefault(AlertNotificationIDs.NotificationID(g)) is not { } up) continue;
            var value = GlucoseRange.IsLo(r.Mgdl) ? "LO " : GlucoseRange.IsHi(r.Mgdl) ? "HI " : $"{r.Mgdl} mg/dL";
            if (!up.Content.Body.StartsWith(value, StringComparison.Ordinal) && Alerts.WakesAt - clock.Now > TimeSpan.FromSeconds(10))
                Break($"{g} shows \"{up.Content.Body}\", the reading is {r.Mgdl}");
        }
    }

    public DateTimeOffset? NextCheck => Alerts.WakesAt;
}
