// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.Testing;

/// <summary>Which device of a timeline one is.</summary>
public enum ScenarioRole
{
    /// <summary>The wearer's own phone: every rule, its answers, her checklist.</summary>
    Wearer,
    /// <summary>A follower that mirrors the wearer's alerts (<c>mirror</c>). Its own no data isn't run (SPEC §7).</summary>
    Mirror,
    /// <summary>A follower with rules of its own (<c>mirror own</c>).</summary>
    Own,
    /// <summary>Neither line: only the wearer's pump alarms and <i>Sensor ended</i> of it are compared.</summary>
    Beside,
}

/// <summary>What a device does, told to the run that compares it with the timeline.</summary>
public interface ScenarioReport
{
    /// <summary>An alert rang. <paramref name="ring"/>: how (SPEC §2 "Alert sources"; <c>Silent</c> = a new alert shown
    /// without sound). <paramref name="escalated"/>: "· no response" (#39).</summary>
    void Rang(AlertKind kind, int treated, AlertRing ring, bool escalated = false);
    /// <summary>The episode's alert is on screen again without sound (SPEC §1 "Showing an alert").</summary>
    void Shown(AlertKind kind, int treated);
    /// <summary>After a restart: shown again without sound.</summary>
    void Resumed(AlertKind kind);
    void Cleared(AlertKind kind);
    /// <summary>A side's Mute / Remind less ended by the margin. <paramref name="late"/>: the device tells it after what it
    /// led to in the same moment.</summary>
    void Back(AlertSide side, bool late = false);
    /// <summary>The escalation was answered on the wearer's phone: shown again plain.</summary>
    void Answered(AlertKind kind);

    /// <summary>The unexplained-high checklist (SPEC §9).</summary>
    void CheckAsked(bool quiet);
    void CheckResumed();
    void CheckCleared();

    /// <summary><i>Sensor ended</i> (SPEC §10).</summary>
    void SensorEndedRang();
    void SensorEndedShown();
    void SensorEndedCleared();

    /// <summary>The wearer's pump alarms (SPEC §8).</summary>
    void PumpRang(PumpAlertKind kind);
    void PumpShown(PumpAlertKind kind);
    void PumpResumed(PumpAlertKind kind);
    void PumpCleared(PumpAlertKind kind);
}

/// <summary>One device a timeline runs on (Android's <c>ScenarioDevice</c>): the bare rules
/// (<see cref="MachineDevice"/>), or an app's whole alerts.</summary>
public interface ScenarioDevice
{
    /// <summary>The device's clock now, and one that never jumps (s).</summary>
    void Now(DateTimeOffset now, double monotonic);
    /// <summary>The device is in another time zone; ticked right after.</summary>
    void Zone(TimeZoneInfo zone);
    void Reads(Reading reading);
    /// <summary>What its source says, its settings, and what the person does on it.</summary>
    void Do(AlertInput input);
    /// <summary>An <c>alert</c> event of the wearer's phone.</summary>
    void Hears(EscalationWatch.Event alert);
    /// <summary>What the source says now of its sensor's end.</summary>
    void SensorEnd(SensorEndNow? now);
    void Pump(PumpAlarmsNow now);
    void PumpSet(PumpSetNow set);
    void Swipe(AlertKind kind);
    void Swipe(PumpAlertKind kind);
    void SwipeSensorEnded();
    void SwipeCheck();
    /// <summary>The app's process ends and starts again over what it saved.</summary>
    void Restart();
    /// <summary>Its timer fired.</summary>
    void Tick();
    /// <summary>The instant is over: what is due now and got no input.</summary>
    void Settle();
    /// <summary>When it wants to be woken (null = never).</summary>
    DateTimeOffset? NextCheck { get; }
}

/// <summary>An app that has no process: it hears nothing, does nothing and wants nothing.</summary>
sealed class NoProcess : ScenarioDevice
{
    public static readonly NoProcess One = new();

    public void Now(DateTimeOffset now, double monotonic) { }
    public void Zone(TimeZoneInfo zone) { }
    public void Reads(Reading reading) { }
    public void Do(AlertInput input) { }
    public void Hears(EscalationWatch.Event alert) { }
    public void SensorEnd(SensorEndNow? now) { }
    public void Pump(PumpAlarmsNow now) { }
    public void PumpSet(PumpSetNow set) { }
    public void Swipe(AlertKind kind) { }
    public void Swipe(PumpAlertKind kind) { }
    public void SwipeSensorEnded() { }
    public void SwipeCheck() { }
    public void Restart() { }
    public void Tick() { }
    public void Settle() { }
    public DateTimeOffset? NextCheck => null;
}

/// <param name="Role">Which device.</param>
/// <param name="Settings">Its rules at the start.</param>
/// <param name="Start">The timeline's minute 0. Its days are UTC's.</param>
/// <param name="Report">Gets what the device does.</param>
public sealed record ScenarioSetup(
    ScenarioRole Role, AlertSettings Settings, DateTimeOffset Start, ScenarioReport Report);

/// <summary>The rules alone, without an app around them. A restart goes through the saved state's JSON.</summary>
public sealed class MachineDevice : ScenarioDevice
{
    readonly ScenarioRole role;
    readonly ScenarioReport report;
    AlertSettings s;
    DateTimeOffset now;
    double monotonic;

    /// <summary>Where the device is: a timeline begins in UTC.</summary>
    TimeZoneInfo zone = TimeZoneInfo.Utc;

    AlertEngine engine;
    readonly AlertMirror mirror = new();
    /// <summary>The wearer's firings heard, by id (Unmute shows one again).</summary>
    readonly Dictionary<string, AlertFiring> published = [];
    GlucoseSample? last;

    PumpAlerts pump = new();
    long pumpMuteAll;
    SensorEndedNotice sensorEnded = new();
    SensorEndNow? sensorNow;
    SensorWindow? window;
    bool disproved;
    HighCheck check = new();
    PumpSetNow? set;

    public MachineDevice(ScenarioSetup setup)
    {
        (role, s, report, now) = (setup.Role, setup.Settings, setup.Report, setup.Start);
        engine = new(new AlertContext
        {
            Settings = s,
            TimeZone = zone,
            WearersOwn = role == ScenarioRole.Wearer,
        });
    }

    bool Rules => role is ScenarioRole.Wearer or ScenarioRole.Own;
    long T => (long)now.TimeIntervalSince1970;

    public void Now(DateTimeOffset now, double monotonic) => (this.now, this.monotonic) = (now, monotonic);

    public void Zone(TimeZoneInfo zone)
    {
        this.zone = zone;
        engine.Moved(zone);
    }

    public void Reads(Reading reading)
    {
        last = new GlucoseSample(reading);
        if (role == ScenarioRole.Wearer) check.Reading(last);
        if (Rules) Handle(new AlertInput.Reading(last));
        else MirrorReads();
    }

    /// <summary>Its Mute / Remind less on the wearer's alerts end back by the margin.</summary>
    void MirrorReads()
    {
        if (role != ScenarioRole.Mirror) return;
        foreach (var side in mirror.Reading(last, s, now)) report.Back(side);
    }

    public void Tick()
    {
        if (Rules) Handle(new AlertInput.Tick());
        else MirrorReads();
    }

    public void Do(AlertInput input)
    {
        if (input is AlertInput.Settings { Now: var settings }) s = settings;
        if (input is AlertInput.Sensor { Window: var w }) window = w;
        if (input is AlertInput.MuteAll { Until: var end })
            pumpMuteAll = end == Mutes.MuteAllForever ? long.MaxValue : (long)end.TimeIntervalSince1970;
        if (input is AlertInput.UnmuteAll) pumpMuteAll = 0;
        if (input is AlertInput.MuteAll or AlertInput.UnmuteAll or AlertInput.Settings) PumpEvaluate();
        if (Rules) Handle(input);
        else if (role == ScenarioRole.Mirror) MirrorDoes(input);
    }

    void Handle(AlertInput input) => Tell(engine.Handle(input, now, monotonic));

    void Tell(IEnumerable<AlertEffect> effects)
    {
        foreach (var e in effects)
        {
            switch (e)
            {
                case AlertEffect.Fire { Firing: var f }:
                    // her own device rings as her Alert sources ask (SPEC §2)
                    report.Rang(f.Kind, f.Treated, s.At(now, zone).Ring(f.Kind));
                    break;
                case AlertEffect.Show { Firing: var f }: report.Shown(f.Kind, f.Treated); break;
                case AlertEffect.Clear { Firing: var f }: report.Cleared(f.Kind); break;
                case AlertEffect.Resume { Firing: var f }: report.Resumed(f.Kind); break;
                case AlertEffect.Back { Side: var side }: report.Back(side); break;
            }
        }
    }

    void MirrorDoes(AlertInput input)
    {
        switch (input)
        {
            case AlertInput.Mute { Side: var side, Minutes: var min }:
                var up = mirror.Saved.Up.GetValueOrDefault(side.MainKind.Group)?.Kind;
                if (mirror.Mute(side, now.AddMinutes(min))) report.Cleared(up!.Value);
                break;
            case AlertInput.RemindLess { Side: var side }: mirror.RemindLess(side, s.NotificationActions.RelaxMin); break;
            case AlertInput.Unmute { Side: var side }: ShowAgain(mirror.Unmute(side, now)); break;
            case AlertInput.RemindAsUsual { Side: var side }: ShowAgain(mirror.RemindAsUsual(side, now)); break;
            case AlertInput.MuteAll { Until: var until }:
                var were = mirror.Saved.Up;
                foreach (var g in mirror.MuteAll(until)) report.Cleared(were[g].Kind);
                break;
            case AlertInput.UnmuteAll:
                foreach (var id in mirror.UnmuteAll(now)) ShowAgain(id);
                break;
        }
    }

    void ShowAgain(string? id)
    {
        if (id != null && published.TryGetValue(id, out var f)) report.Rang(f.Kind, f.Treated, AlertRing.Notification);
    }

    public void Hears(EscalationWatch.Event alert)
    {
        switch (alert)
        {
            case EscalationWatch.Event.Fire { Firing: var f, Esc: var esc }:
                published[f.Id] = f;
                var escalated = esc != null && s.Escalation.Follow;
                if (mirror.Fire(f.Kind, f.Id, f.At, escalated))
                    report.Rang(f.Kind, f.Treated, AlertRing.Notification, escalated);
                break;
            case EscalationWatch.Event.Show { Firing: var f }:
                published[f.Id] = f;
                if (mirror.Show(f.Kind, f.Id, f.At)) report.Shown(f.Kind, f.Treated);
                break;
            case EscalationWatch.Event.Clear { Firing: var f }:
                if (mirror.Clear(f.Kind, f.Id)) report.Cleared(f.Kind);
                break;
            case EscalationWatch.Event.Answered { Kind: var kind }:
                if (mirror.Answered(kind) != null) report.Answered(kind);
                break;
        }
    }

    // MARK: the pump, the sensor's end, the checklist

    public void Pump(PumpAlarmsNow now)
    {
        pump.Feed(now);
        PumpEvaluate();
    }

    void PumpEvaluate()
    {
        if (role == ScenarioRole.Wearer) return;
        foreach (var e in pump.Evaluate(s.On ? s.Pump : [], pumpMuteAll, T))
        {
            switch (e)
            {
                case PumpAlertEffect.Ring: report.PumpRang(e.Kind); break;
                case PumpAlertEffect.Show: report.PumpShown(e.Kind); break;
                case PumpAlertEffect.Clear: report.PumpCleared(e.Kind); break;
            }
        }
    }

    public void SensorEnd(SensorEndNow? now) => sensorNow = now;

    long? NewestRead => last is { At: var at } ? (long)at.TimeIntervalSince1970 : null;
    long QuietUntil => s.NoDataOffUntil(now, zone);

    void SensorEndedEvaluate()
    {
        if (role == ScenarioRole.Wearer) return;
        SensorEndedSaw(sensorEnded.Evaluate(
            sensorNow, NewestRead, on: s.On && s.SensorEnded, pumpMuteAll, T, QuietUntil));
        // SPEC §1 "A disproved end": its own rules hear of it, as the apps' do
        var over = sensorEnded.Disproves(sensorNow, NewestRead);
        if (role == ScenarioRole.Own && over != disproved && window is { } w)
            Handle(new AlertInput.Sensor(w with { Disproved = over }));
        disproved = over;
    }

    void SensorEndedSaw(SensorEndedNotice.Effect? effect)
    {
        switch (effect)
        {
            case SensorEndedNotice.Effect.Ring: report.SensorEndedRang(); break;
            case SensorEndedNotice.Effect.Show: report.SensorEndedShown(); break;
            case SensorEndedNotice.Effect.Clear: report.SensorEndedCleared(); break;
        }
    }

    public void PumpSet(PumpSetNow set) => this.set = set;

    void CheckEvaluate()
    {
        if (role != ScenarioRole.Wearer) return;
        CheckSaw(check.Evaluate(
            s, set, engine.Context.Treatments.Where(x => x.Kind == TreatmentKind.RapidInsulin).Select(x => x.At),
            muteAllUntil: engine.MuteAllEnd(now), now, zone));
    }

    void CheckSaw(IEnumerable<HighCheckEffect> effects)
    {
        foreach (var e in effects)
        {
            switch (e)
            {
                case HighCheckEffect.Ask { Quiet: var quiet }: report.CheckAsked(quiet); break;
                case HighCheckEffect.Resume: report.CheckResumed(); break;
                case HighCheckEffect.Clear: report.CheckCleared(); break;
            }
        }
    }

    public void Settle()
    {
        if (role == ScenarioRole.Mirror)
            foreach (var id in mirror.Expire(now)) ShowAgain(id);
        PumpEvaluate();
        CheckEvaluate();
        SensorEndedEvaluate();
    }

    // MARK: the person, the process

    /// <summary>The bare rules have no notifications: a swipe changes nothing of theirs.</summary>
    public void Swipe(AlertKind kind) { }
    public void Swipe(PumpAlertKind kind) => pump.Seen(kind);
    public void SwipeSensorEnded() => sensorEnded.Seen();
    public void SwipeCheck() => check.Seen();

    public void Restart()
    {
        if (role == ScenarioRole.Wearer)
        {
            var saved = AlertEngine.Snapshot.Decode(engine.TakeSnapshot().Encoded())
                ?? throw new InvalidOperationException("the saved state can't be read back");
            (engine, var resumed) = AlertEngine.Restore(saved, engine.Context, now);
            Tell(resumed);
            // an app that starts gives its rules what it has, and they look
            Handle(new AlertInput.Tick());
            check = new HighCheck(Reread(check.Saved));
            CheckSaw(check.Resume());
            return;
        }
        // a follower's mirror and rules go on as they were: only what the timelines restart (SPEC §8, §10)
        pump = new PumpAlerts(Reread(pump.Snapshot));
        foreach (var e in pump.Resume()) report.PumpResumed(e.Kind);
        sensorEnded = new SensorEndedNotice(sensorEnded.Saved is { } kept ? Reread(kept) : null);
        SensorEndedSaw(sensorEnded.Resume());
    }

    static T Reread<T>(T value) where T : class =>
        AlertJson.Decode<T>(AlertJson.Encode(value)) is { } back && back.Equals(value) ? back
            : throw new InvalidOperationException($"{typeof(T).Name} isn't the same after it was saved");

    public DateTimeOffset? NextCheck
    {
        get
        {
            var t = T;
            static DateTimeOffset? At(long? t) => t is { } s ? DateTimeOffset.FromUnixTimeSeconds(s) : null;
            return new[]
            {
                Rules ? engine.NextCheck(now) : role == ScenarioRole.Mirror ? mirror.NextCheck(now) : null,
                role == ScenarioRole.Wearer ? null : At(pump.NextCheckAt(pumpMuteAll, t)),
                role == ScenarioRole.Wearer ? null
                    : At(sensorEnded.NextCheckAt(sensorNow, NewestRead, pumpMuteAll, t, QuietUntil)),
            }.Min();
        }
    }
}
