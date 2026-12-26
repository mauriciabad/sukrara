// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text;
using System.Text.Json;
using Sukrara.Alerts;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.LogicStandIn;

/// <summary>The C# alert rules (<see cref="AlertController"/>) as the logic with <c>--test</c> (docs/67 "Tests"): the time
/// and what its sources would bring come over the pipe, its rings go over it, and a timeline is played as fast as both can
/// talk.</summary>
/// <remarks><c>onDisk</c>: Everything is kept in the folder the window gives, so that a process that is ended goes on where it
/// was. Without it only <c>again</c> does, over the same bytes in memory: thousands of instants take seconds.</remarks>
sealed class RulesLogic
{
    /// <summary>A clock that is told the time, and how much has really passed.</summary>
    sealed class ToldClock : TimeSource
    {
        public DateTimeOffset Now { get; private set; } = DateTimeOffset.UnixEpoch;
        public double? Monotonic { get; private set; } = 0;
        public double? Asleep { get; set; } = 0;

        public void Tell(long t, long elapsed) => (Now, Monotonic) = (At(t), elapsed);
    }

    sealed class NoTimer : WakeScheduling
    {
        public void Schedule(DateTimeOffset? at, Action fire) { }
    }

    /// <summary>What the rules keep, as the bytes of its file.</summary>
    sealed class Store(byte[]? saved, Action<byte[]> written) : AlertStateStoring
    {
        public AlertState? Load() => saved == null ? null
            : AlertJson.Decode<AlertState>(saved) ?? throw new InvalidDataException("the saved state can't be read");

        public void Save(AlertState state) => written(saved = AlertJson.Encode(state));
    }

    /// <summary>What the logic's other files would hold: the time, and the last it was given of each thing.</summary>
    sealed record World(long T, long Elapsed, ToLogic.Given Given);

    readonly Pipe pipe;
    readonly bool onDisk;
    readonly PipeNotifier notifier;
    readonly PlanCenter plan;
    readonly ToldClock clock = new();
    Store store;
    AlertController alerts = null!;
    string folder = "";
    AlertSettings settings = new();
    /// <summary>Where the PC is.</summary>
    TimeZoneInfo zone = TimeZoneInfo.Utc;
    ToLogic.Given given = new(Device: "computer");
    FromLogic.Alerts? said;

    public RulesLogic(Pipe pipe, bool onDisk)
    {
        (this.pipe, this.onDisk) = (pipe, onDisk);
        store = new Store(null, _ => { });
        plan = new PlanCenter(pipe);
        notifier = new PipeNotifier(pipe, clock, () => alerts?.Settings ?? settings, () => zone);
    }

    public int Run()
    {
        foreach (var message in pipe.Heard())
        {
            switch (message)
            {
                case ToLogic.Start start: Start(start); break;
                case ToLogic.Rang rang: notifier.Rang(rang); break;
                case ToLogic.Ask ask:
                    if (Do(ask) is { } wrong) pipe.Say(new FromLogic.Failed(ask.Q, wrong));
                    else
                    {
                        SayAlerts();
                        pipe.Say(new FromLogic.Did(notifier.TakeBack(), [], alerts.NextWake?.ToUnixTimeSeconds()));
                        pipe.Say(new FromLogic.Ok(ask.Q));
                    }
                    if (ask is ToLogic.Quit or ToLogic.Ends) return 0;
                    break;
            }
        }
        return 0;
    }

    void Start(ToLogic.Start start)
    {
        folder = start.Data;
        zone = TimeZoneInfo.FindSystemTimeZoneById(start.Where);
        Take(start.Settings);
        pipe.Say(new FromLogic.Hello(LogicJson.Version, "stand-in, --test"));
        if (onDisk && File.Exists(WorldFile))
        {
            // the process that was ended goes on in the timeline it was in
            var world = JsonSerializer.Deserialize<World>(File.ReadAllBytes(WorldFile), LogicJson.Options)!;
            given = world.Given;
            clock.Tell(world.T, world.Elapsed);
            store = Stored(File.Exists(AlertsFile) ? File.ReadAllBytes(AlertsFile) : null);
            Again();
        }
        else Open();
        foreach (var state in MadeUp.States(0, settings))
            if (state is not FromLogic.Alerts) pipe.Say(state);
        SayAlerts();
        pipe.Say(new FromLogic.Ready());
    }

    string AlertsFile => Path.Combine(folder, "alerts.json");
    string WorldFile => Path.Combine(folder, "world.json");

    Store Stored(byte[]? saved) => new(saved, bytes =>
    {
        if (onDisk) File.WriteAllBytes(AlertsFile, bytes);
    });

    void Keep()
    {
        if (!onDisk) return;
        Directory.CreateDirectory(folder);
        File.WriteAllBytes(
            WorldFile, JsonSerializer.SerializeToUtf8Bytes(
                new World(clock.Now.ToUnixTimeSeconds(), (long)clock.Monotonic!.Value, given), LogicJson.Options));
    }

    void Take(ValueMap<string, JsonElement> told)
    {
        if (told.TryGetValue(LogicSettings.Alerts, out var json))
            settings = AlertSettings.Decode(Encoding.UTF8.GetBytes(json.GetRawText()));
    }

    /// <summary>The rules begin, over what they kept.</summary>
    void Open()
    {
        alerts = new AlertController(
            settings, clock, store, notifier, new NoTimer(), new LastWord(plan, clock, later: (_, body) => body()),
            () => zone, wearersOwn: given.Device == "phone");
        if (given.Device == "mirror") alerts.SetMirroring(true);
        if (given.Device != "phone") alerts.SetPumpFollowing(true);
        if (given.PumpSet is { } set) alerts.SetPumpSet(Of(set));
    }

    void SayAlerts()
    {
        alerts.RefreshUI();
        var now = MadeUp.Alerts(alerts.Settings, alerts.UI, alerts.Mirroring);
        if (said is { } last && last with { Rules = now.Rules } == now && last.Rules.GetRawText() == now.Rules.GetRawText())
            return;
        pipe.Say(said = now);
    }

    static DateTimeOffset At(long t) => DateTimeOffset.FromUnixTimeSeconds(t);

    /// <returns>Why not; null = done.</returns>
    string? Do(ToLogic.Ask ask)
    {
        switch (ask)
        {
            case ToLogic.Time { T: var t, Elapsed: var elapsed }:
                // what rang at another moment must have been answered by now
                if (At(t) != clock.Now && notifier.Unanswered) return "not_rang";
                // the clock was set back: what was read is as old as it was
                var back = Math.Max(0, elapsed - (long)clock.Monotonic!.Value - (t - clock.Now.ToUnixTimeSeconds()));
                if (given.Reading is { } r) given = given with { Reading = r with { T = r.T - back } };
                clock.Tell(t, elapsed);
                Keep();
                pipe.Say(new FromLogic.Beat(null, t));
                break;
            case ToLogic.Given more:
                Give(more);
                Keep();
                break;
            case ToLogic.Again: Again(); break;
            case ToLogic.Clock: alerts.Tick(); break;
            // the window's `clock` follows it
            case ToLogic.Zone { Id: var id }: zone = TimeZoneInfo.FindSystemTimeZoneById(id); break;
            case ToLogic.Set { Settings: var told }:
                Take(told);
                alerts.SetSettings(settings);
                break;
            case ToLogic.Sleeps: alerts.WillSleep(); break;
            case ToLogic.Awake { Slept: var slept }:
                clock.Asleep += slept ?? 0;
                alerts.DidWake();
                break;
            case ToLogic.Mute m: alerts.Perform(new AlertAction.Mute(m.Side, m.Minutes)); break;
            case ToLogic.Unmute m: alerts.Perform(new AlertAction.Unmute(m.Side)); break;
            case ToLogic.RemindLess m: alerts.Perform(new AlertAction.RemindLess(m.Side)); break;
            case ToLogic.RemindAsUsual m: alerts.Perform(new AlertAction.RemindAsUsual(m.Side)); break;
            case ToLogic.MuteAll m:
                alerts.Perform(new AlertAction.MuteAll(m.Until is { } end ? At(end) : Mutes.MuteAllForever));
                break;
            case ToLogic.UnmuteAll: alerts.Perform(new AlertAction.UnmuteAll()); break;
            case ToLogic.Seen m: alerts.Perform(notifier.Seen(m)); break;
        }
        return null;
    }

    void Give(ToLogic.Given more)
    {
        if (more.Device != null)
        {
            // another timeline: nothing of the last one is up, saved or read
            notifier.ClearAll();
            given = new(Device: more.Device);
            store = Stored(null);
            Open();
        }
        else if (more.Source is { } began)
        {
            if (given.Source != null) alerts.ResetMonitoring();
            given = given with { Source = began, Reading = null };
            alerts.SourceStarted("a");
        }
        else if (more.Reading is { } reading)
        {
            if (!(reading.T < given.Reading?.T)) given = given with { Reading = reading };
            if (given.Source == null) alerts.SourceStarted("a");
            // it has a source before it has a reading
            given = given with { Source = given.Source ?? reading.T };
            alerts.Reading(Of(reading));
        }
        else if (more.Doses is { } doses)
        {
            given = given with { Doses = doses };
            alerts.Treatments(Of(doses));
        }
        else if (more.Sensor is { } sensor)
        {
            given = given with { Sensor = sensor };
            alerts.Sensor(Of(sensor));
        }
        else if (more.PumpSet is { } set)
        {
            given = given with { PumpSet = set };
            alerts.SetPumpSet(Of(set));
        }
        else if (more.Event is { } heard) alerts.WearerAlert(Payload(heard));
        else if (more.End is { } end) alerts.SensorEnd(end);
        else if (more.Pump is { } pump) alerts.PumpAlarms(pump);
    }

    /// <summary>What is on the disk is read again, and the source hasn't answered yet.</summary>
    void Again()
    {
        Open();
        // first that a source is read, as the apps say it: without one a No data that is up would be over
        if (given.Source != null) alerts.SourceStarted("a");
        alerts.Treatments(Of(given.Doses ?? []));
        if (given.Sensor is { } sensor) alerts.Sensor(Of(sensor));
        if (given.Reading is { } newest) alerts.Reading(Of(newest), answered: false);
    }

    static ValueList<AlertTreatment> Of(ValueList<GivenDose> doses) =>
        [.. doses.Select(d => new AlertTreatment(d.Kind, At(d.At)))];

    static SensorWindow Of(GivenSensor s) => new(At(s.Start), At(s.End), At(s.WarmUntil));

    static PumpSetNow Of(GivenSet s) => new(s.Since is { } since ? At(since) : null);

    static Reading Of(GivenReading r) =>
        new Reading(At(r.T), (int)r.Mgdl).WithTrend(r.Rate, r.Band, TrendFrom.Readings, r.Held);

    static AlertPayload Payload(GivenEvent e) => new(
        e.Id, e.Kind.RawValue, Fires: e.State == "fire", (int)e.At, (int?)e.Reading?.T, (int?)e.Reading?.Mgdl, e.Reading?.Rate,
        e.Threshold, e.N, e.Treated)
    { Shows = e.State == "show", Answered = e.State == "answered", Esc = e.Esc };
}
#endif
