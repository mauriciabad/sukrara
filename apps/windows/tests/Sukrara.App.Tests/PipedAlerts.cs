// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Collections.Concurrent;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>A UI thread that turns only when a test wants it to: a timeline is played without an <c>await</c>, and what comes
/// over the pipe in between waits here.</summary>
sealed class TurnedThread : SynchronizationContext
{
    readonly BlockingCollection<(SendOrPostCallback Body, object? State)> turns = [];

    public override void Post(SendOrPostCallback d, object? state) => turns.Add((d, state));
    public override void Send(SendOrPostCallback d, object? state) => d(state);
    public override SynchronizationContext CreateCopy() => this;

    /// <summary>Turns until <paramref name="done"/>.</summary>
    public void Until(Func<bool> done, string what)
    {
        while (!done())
        {
            if (!turns.TryTake(out var turn, TimeSpan.FromSeconds(20))) throw new TimeoutException($"no {what}");
            turn.Body(turn.State);
        }
    }

    /// <summary>All that waits now.</summary>
    public void Turn()
    {
        while (turns.TryTake(out var turn)) turn.Body(turn.State);
    }
}

/// <summary>One PC's alerts with the rules in another process: Sukrara's <see cref="LogicModel"/> and its real notifier here,
/// the stand-in with the rules at the other end of a real pipe (docs/67 "Tests"). It speaks only the page's messages, so
/// the same runs over any logic that has <c>--test</c>. One after another it plays many timelines.</summary>
sealed class PipedAlerts : TimelineAlerts, IDisposable
{
    readonly string folder = Directory.CreateTempSubdirectory("sukrara-timelines-").FullName;
    /// <summary>Its own, though the timeline's other PC is on the same thread: each is let go on by itself.</summary>
    readonly TurnedThread ui = new();
    readonly InMemorySettingsStore settings = new();
    readonly LogicModel model;
    readonly NotificationResponder answers = new();
    readonly bool kills;
    readonly LogicsClock logics;
    /// <summary>The questions whose answer hasn't been looked at.</summary>
    readonly List<Task<FromLogic>> asked = [];
    readonly HashSet<AlertGroup> dismissed = [];
    /// <summary>What nobody had answered on the wearer's phone, by its slot.</summary>
    readonly Dictionary<string, FromLogic.Ring> escalated = [];
    FromLogic.Did did = new([], [], null);
    TimeZoneInfo zone = TimeZoneInfo.Utc;
    /// <summary>What the clock that never jumps has to add to a timeline's own (s): it goes on from one to the next.</summary>
    double before;
    bool behind, catching;
    /// <summary>The logic knows that a source runs, and reads it from its disk when it starts anew.</summary>
    bool sourceRuns;

    static string? OtherLogic =>
        Environment.GetEnvironmentVariable("SUKRARA_TEST_LOGIC") is { Length: > 0 } other ? other : null;

    /// <summary>The logic that ships plays them, not the stand-in with the C# rules.</summary>
    public static bool PlaysAndroids => OtherLogic != null;

    /// <summary>The timelines the logic can play: over the stand-in those the C# rules know, over another one every one there
    /// is (<see cref="KotlinsAlone"/>).</summary>
    public static IEnumerable<Scenario> Timelines => OtherLogic == null ? Scenario.All() : Scenario.InTheContracts();

    /// <summary>What plays the rules: the stand-in, or what <c>SUKRARA_TEST_LOGIC</c> names: a program, or the folder that has
    /// <c>logic\</c> in it as beside an installed Sukrara.exe (the Kotlin's own run on GitHub).</summary>
    static LogicCommand Command(string test)
    {
        if (OtherLogic is not { } other) return LogicCommand.Of(LogicRig.Program, test);
        other = Path.GetFullPath(other);
        if (!Directory.Exists(other)) return LogicCommand.Of(other, test);
        var installed = LogicCommand.Installed(other) ?? throw new DirectoryNotFoundException($"no logic in {other}");
        return installed with { Arguments = $"{installed.Arguments} {test}" };
    }

    /// <param name="kills">Each <see cref="Open"/> ends the process and waits for the next one; else the rules start anew in
    /// it.</param>
    public PipedAlerts(bool kills)
    {
        this.kills = kills;
        BeHere();
        Clock = new(DateTimeOffset.UnixEpoch);
        center = new FakeCenter(Clock);
        logics = new(Clock);
        model = new LogicModel(
            new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(folder)), settings,
            Command(kills ? "--test disk" : "--test"),
            new AlertDelivery(center, player, () => PcSoundState.On, new AlertText(AppLanguage.En)), logics,
            // no time passes but the timeline's: what waits for some, waits. A killed one starts again after its second
            (seconds, stop) => Task.Delay(kills && seconds <= 1 ? 5 : Timeout.Infinite, stop),
            () => zone, (_, body) => body());
        model.Hear(answers);
        model.Heard = Hear;
        model.Run();
        BecomesReady();
    }

    /// <summary>What begins now goes on on this PC's thread.</summary>
    void BeHere() => SynchronizationContext.SetSynchronizationContext(ui);

    void BecomesReady() => ui.Until(() => model.Standing == LogicStanding.Ready, "ready");

    /// <summary>Begins a timeline: nothing of the one before is up, here or there.</summary>
    public PipedAlerts Begin(ScenarioSetup setup)
    {
        CatchUp();
        Logged = null;
        sourceRuns = false;
        center.Forget();
        // for the guard, whose clock never jumps, no time passes between two timelines
        var gone = Clock.Monotonic!.Value - setup.Start.TimeIntervalSince1970;
        (logics.Ran, before) = (logics.Ran + gone, before + gone);
        (Clock.Now, Clock.Monotonic) = (setup.Start, setup.Start.TimeIntervalSince1970);
        TimeMoved();
        // the last one may have ended on a journey
        SetZone(TimeZoneInfo.Utc);
        SetSettings(setup.Settings);
        Give(new(Device: setup.Role switch
        {
            ScenarioRole.Wearer => "phone",
            ScenarioRole.Mirror => "mirror",
            _ => "computer",
        }));
        CatchUp();
        dismissed.Clear();
        center.Added.Clear();
        player.Rings.Clear();
        return this;
    }

    /// <summary>The timeline's clock, on which each process that is killed had worked for long: else the next would be waited
    /// for longer and longer.</summary>
    sealed class LogicsClock(TimelineClock timeline) : TimeSource
    {
        public double Ran { get; set; }
        public DateTimeOffset Now => timeline.Now;
        public double? Monotonic => timeline.Monotonic + Ran;
        public double? Asleep => timeline.Asleep;
    }

    // MARK: the pipe

    void Hear(FromLogic message)
    {
        switch (message)
        {
            case FromLogic.Did m:
                did = m;
                foreach (var side in m.Back) Logged?.Invoke(AlertLog.Back(side));
                break;
            case FromLogic.Ring r when AlertGroup.FromRawValue(r.Slot) is { } group:
                if (r.Sound) dismissed.Remove(group);
                // the wearer's phone was answered after all: the same alert again, without a sound and without its "no response"
                if (escalated.Remove(r.Slot, out var was) && !r.Sound && r.Id == was.Id && !r.Escalated)
                    Logged?.Invoke(AlertLog.Answered(AlertKind.FromRawValue(r.Kind)!.Value));
                if (r.Escalated) escalated[r.Slot] = r;
                break;
        }
    }

    void Say(ToLogic.Ask message)
    {
        BeHere();
        asked.Add(model.Ask(message));
        behind = true;
    }

    void Give(ToLogic.Given given) => Say(given);

    /// <summary>What was said is done there, and what it led to is done here.</summary>
    void CatchUp()
    {
        // what it does here asks too, while it is being caught up with
        if (catching) return;
        catching = true;
        BeHere();
        try
        {
            // what the person did is on its way first
            ui.Turn();
            if (behind) TimeMoved();
            foreach (var answer in asked)
            {
                ui.Until(() => answer.IsCompleted, "answer");
                Assert.IsType<FromLogic.Ok>(answer.Result);
            }
        }
        finally
        {
            asked.Clear();
            (behind, catching) = (false, false);
        }
    }

    /// <summary>As the person would find it: whoever looks lets it catch up first.</summary>
    T Now<T>(T what)
    {
        CatchUp();
        return what;
    }

    readonly FakeCenter center;
    readonly FakePlayer player = new();

    public TimelineClock Clock { get; }
    public FakeCenter Center => Now(center);
    public FakePlayer Player => Now(player);
    public event Action<string>? Logged;
    public bool TellsBackLate => true;

    public DateTimeOffset? WakesAt
    {
        get
        {
            CatchUp();
            return did.Next is { } next ? At(next) : null;
        }
    }

    public IEnumerable<AlertGroup> DismissedGroups => [.. dismissed];

    static DateTimeOffset At(long t) => DateTimeOffset.FromUnixTimeSeconds(t);

    // MARK: what is told

    public void TimeMoved() => Say(new ToLogic.Time(
        Clock.Now.ToUnixTimeSeconds(), (long)(Clock.Monotonic!.Value + before)));

    /// <summary>The page's <c>zone</c>: an IANA name, which there is for whole hours.</summary>
    public void SetZone(TimeZoneInfo zone)
    {
        if (zone.BaseUtcOffset == this.zone.BaseUtcOffset) return;
        if (zone.BaseUtcOffset.Minutes != 0) throw new NotSupportedException($"no zone's name for {zone.Id}");
        BeHere();
        this.zone = zone;
        model.SystemTimeChanged();
        ui.Turn();
        behind = true;
    }

    public void Open(AlertSettings settings)
    {
        CatchUp();
        if (kills)
        {
            logics.Ran += RestartRule.Worked;
            model.KillLogic();
            ui.Until(() => model.Standing != LogicStanding.Ready, "end");
            BecomesReady();
            behind = true;
        }
        else Say(new ToLogic.Again());
        CatchUp();
    }

    // the logic is told whose rules these are once, and reads its own disk when it starts anew
    public void SetMirroring() { }
    public void SetPumpFollowing() { }


    /// <summary>With the next one that starts.</summary>
    public void ResetMonitoring() => sourceRuns = false;

    public void SourceStarted()
    {
        if (!sourceRuns) Give(new(Source: Clock.Now.ToUnixTimeSeconds()));
        sourceRuns = true;
    }

    public void Reading(Reading r, bool answered = true)
    {
        if (answered)
            Give(new(Reading: new(
                r.T.ToUnixTimeSeconds(), r.Mgdl, r.Trend?.Rate, r.Trend?.Band, r.Trend?.Held)));
    }

    public void SetPumpSet(PumpSetNow set) => Give(new(PumpSet: new(set.Start?.ToUnixTimeSeconds())));

    public void Sensor(SensorWindow? window) => Give(new(Sensor: window is { } w
        ? new(w.Start.ToUnixTimeSeconds(), w.End.ToUnixTimeSeconds(), w.WarmupEnd.ToUnixTimeSeconds())
        : throw new NotSupportedException("no timeline takes the sensor away")));

    public void Treatments(ValueList<AlertTreatment> list) =>
        Give(new(Doses: [.. list.Select(t => new GivenDose(t.Kind, t.At.ToUnixTimeSeconds()))]));

    public void SetSettings(AlertSettings s)
    {
        BeHere();
        settings.Set(s.Encoded(), WindowsSettings.Alerts);
        model.SettingsTouched();
        ui.Turn();
        behind = true;
    }

    public void WearerAlert(AlertPayload p) => Give(new(Event: new(
        p.Fires ? "fire" : p.Shows ? "show" : p.Answered ? "answered" : "clear", p.Id, AlertKind.FromRawValue(p.Kind)!.Value,
        p.At, p.Sgv is { } mgdl ? new(p.T ?? p.At, mgdl, p.Rate, null, null) : null, p.Threshold, p.Count, p.Treatments,
        p.Esc)));

    public void SensorEnd(SensorEndNow? now)
    {
        if (now != null) Give(new(End: now));
    }

    public void PumpAlarms(PumpAlarmsNow now) => Give(new(Pump: now));

    public void Tick() => Say(new ToLogic.Clock());

    // MARK: the person

    public void Perform(AlertAction action)
    {
        CatchUp();
        model.Ask(action);
        behind = true;
        CatchUp();
        Assert.False(model.AskFailed);
    }

    public bool Answers(string id, string action, string? choice = null)
    {
        CatchUp();
        if (center.Answer(id, action, choice) is not { } answer) return false;
        if (action is NotificationResponse.Dismiss or NotificationResponse.Default)
            dismissed.UnionWith(AlertGroup.AllCases.Where(g => AlertNotificationIDs.NotificationID(g) == id));
        answers.Respond(answer);
        behind = true;
        CatchUp();
        Assert.False(model.AskFailed);
        return true;
    }

    public void Dispose()
    {
        BeHere();
        model.SessionEnds();
        // a process that was just ended holds its files a moment longer
        for (var wait = 0; ; wait++)
            try
            {
                Directory.Delete(folder, recursive: true);
                return;
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException && wait < 100) { Thread.Sleep(100); }
    }
}
#endif
