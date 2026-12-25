// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The model over the logic in its own process (docs/67): what the logic says becomes what the windows read, what
/// they ask goes to it as messages, and <see cref="LogicRings"/> rings what it says to ring. While it isn't ready
/// (<see cref="LogicGuard"/>) nobody alerts, and that is all this says: no value of before, no state of the alerts.
///</summary>
sealed partial class LogicModel : AppModel
{
    /// <summary>What Windows and the person wait for, at most (s): the logic's own limits (docs/67 "A run").</summary>
    const double QuitWithin = 2, EndsWithin = 1, SleepsWithin = 1;

    static readonly Log log = new("logic");

    readonly TimeSource clock;
    readonly Func<double, CancellationToken, Task> sleep;
    readonly Func<TimeZoneInfo> zone;
    readonly NotificationPosting center;
    readonly LogicGuard guard;
    readonly LogicRings rings;
    readonly LastWord lastWord;
    MainTask? minutes;

    DateTimeOffset now;
    bool online = true;
    /// <summary>What it was told of the settings and the zone; null = it isn't running.</summary>
    ValueMap<string, JsonElement>? told;
    string? toldZone;

    /// <param name="command">Starts the logic.</param>
    /// <param name="delivery">Shows and sounds what it says to ring.</param>
    /// <param name="zone">The PC's time zone; null = really.</param>
    /// <param name="later">What <see cref="LastWord"/> waits with; null = really.</param>
    public LogicModel(
        LaunchPlan plan, SettingsStoring settings, LogicCommand command, AlertDelivery delivery, TimeSource? clock = null,
        Func<double, CancellationToken, Task>? sleep = null, Func<TimeZoneInfo>? zone = null,
        Action<double, Action>? later = null) : base(plan, settings)
    {
        this.clock = clock ?? new SystemClock();
        this.sleep = sleep ?? Sleep.For;
        this.zone = zone ?? (() => TimeZoneInfo.Local);
        center = delivery.Center;
        now = this.clock.Now;
        guard = new LogicGuard(command, this.clock, this.sleep)
        {
            Begin = Begin,
            Said = Take,
            Changed = StandingChanged,
            Alarm = RingStopped,
        };
        rings = new LogicRings(
            delivery, this, () => Rules, guard.Send, this.clock, this.sleep, this.zone, failed =>
            {
                failedSteps = failed;
                Touch();
            });
        Notifier = rings.Notifier;
        rings.StoppedHeard += StoppedHeard;
        lastWord = new LastWord(delivery.Center, this.clock, delivery.Text, later);
        last = LogicLast.Load(plan.Data.Paths);
    }

    // MARK: start and stop

    public override void Run()
    {
        // one that showed while Sukrara wasn't open is over; one that waits stays until the logic says when
        lastWord.Opened();
        guard.Start();
        minutes ??= MainActor.Start(async stop =>
        {
            while (true)
            {
                // whatever the logic has said, the next minute comes
                try { Refresh(); }
                catch (Exception e) { log.Error("a minute's look failed", e); }
                await sleep(NextLook, stop);
            }
        });
    }

    /// <summary>Until the next minute, or a second after what the newest reading looks like changes, or it is too old for the
    /// trend whose minutes the pill counts: while this PC repeats the wearer's alerts nobody else looks then (#388).</summary>
    internal double NextLook
    {
        get
        {
            var t = now.TimeIntervalSince1970;
            var minute = 60.5 - t % 60;
            var changes = Freshness.NextChangeAt(CardData.Latest, t) ?? double.MaxValue;
            if (CardData is { Alerts.ByTrend: true, Latest.T: var newest } && newest + TrendRate.ClearMaxAge + 1 is var over
                && over > t) changes = Math.Min(changes, over);
            // in a minute's last half second the next one is less than the second it waits at least
            return Math.Max(1, Math.Min(changes - t, minute));
        }
    }

    /// <summary>Everything that changes by itself.</summary>
    void Refresh()
    {
        CheckNotifications();
        LeaveLastWord();
        Redraw();
    }

    public override void CheckNotifications() => Notifications = center.State;

    public override async Task Stop()
    {
        minutes?.Cancel();
        kept.Clear();
        // without Sukrara nothing alerts, which the person knows who quits it
        lastWord.Closed();
        if (radio != null) await radio.Stop();
        await guard.Stop(QuitWithin);
    }

    /// <summary>The notice for a stopped Sukrara stays: a PC that comes back without it must not look as if someone were
    /// monitoring.</summary>
    public override void SessionEnds()
    {
        minutes?.Cancel();
        kept.Clear();
        guard.EndNow(TimeSpan.FromSeconds(EndsWithin));
    }

    // MARK: what Windows says

    public override void WillSleep()
    {
        // a PC that sleeps isn't a Sukrara that stopped, whatever the logic still plans
        lastWord.WillSleep();
        if (!guard.AskAndWait(new ToLogic.Sleeps(), TimeSpan.FromSeconds(SleepsWithin)))
            log.Error("it hadn't saved when the PC went to sleep");
    }

    public override void DidWake()
    {
        Tell(new ToLogic.Awake(online));
        lastWord.DidWake();
        Refresh();
    }

    public override void SystemTimeChanged()
    {
        if (told != null && Zone is var id && id != toldZone)
        {
            Tell(new ToLogic.Zone(toldZone = id));
            // what waits or stays there says an hour of the place before
            rings.SayHoursAgain();
            announced = null;
            AnnounceMaintenance();
        }
        Tell(new ToLogic.Clock());
        Refresh();
    }

    public override void NetworkChanged(bool online)
    {
        // told of every change of the networks: still online, it is another one
        Tell(new ToLogic.Network(online, Another: online));
        this.online = online;
    }

    /// <summary>The PC's time zone by its IANA name, the one of its country where Windows' has several.</summary>
    string Zone
    {
        get
        {
            var here = zone();
            if (here.HasIanaId) return here.Id;
            if (TimeZoneInfo.TryConvertWindowsIdToIanaId(
                    here.Id, RegionInfo.CurrentRegion.TwoLetterISORegionName, out var id)
                || TimeZoneInfo.TryConvertWindowsIdToIanaId(here.Id, out id)) return id;
            // Windows 10 before 1903 can't say: right until the hour changes, and it is told then
            var hours = (int)Math.Round(here.GetUtcOffset(clock.Now).TotalHours, MidpointRounding.AwayFromZero);
            log.Error("the time zone has no name the logic knows");
            return hours == 0 ? "Etc/UTC" : $"Etc/GMT{-hours:+0;-0}";
        }
    }

    // MARK: to the logic

    ToLogic.Start Begin()
    {
        // one that ended before it was ready has said its states too
        Forget();
        (told, toldZone) = (LogicSettings.Of(Settings), Zone);
        return new ToLogic.Start(
            LogicJson.Version, System.IO.Path.Combine(Plan.Data.Paths.Root, "logic"), AppLanguage.Current.RawValue,
            toldZone, told, online);
    }

    protected override void SettingsChanged()
    {
        base.SettingsChanged();
        if (told is not { } before) return;
        told = LogicSettings.Of(Settings);
        if (LogicSettings.Changed(before, told) is { Count: > 0 } changed) Tell(new ToLogic.Set(changed));
        Redraw();
    }

    /// <summary>Asks for something whose answer changes nothing here.</summary>
    void Tell(ToLogic.Ask message)
    {
        var answer = guard.Ask(message, AnswerWithin);
        MainActor.Start(async () =>
        {
            if (await answer is FromLogic.Failed { Reason: not LogicProcess.NotRunning } failed)
                log.Error($"{message.GetType().Name} not done: {failed.Reason}");
        });
    }

    /// <summary>The answers to its notifications reach it.</summary>
    public void Hear(NotificationResponder answers)
    {
        answers.Notifier = rings.Notifier;
        answers.Ask = Ask;
        answers.Settings = () => Rules;
    }

    /// <summary><i>Sukrara stopped monitoring</i>, by <see cref="LastWord"/>'s own rule, for it is the same news: nothing
    /// while <i>No data</i> is off at this hour or nothing was read, else as <i>No data</i> rings; without a sound while
    /// every alert is muted. One failure rings once, for Sukrara must not annoy: rung, it is the last word too, until the logic
    /// monitors again. Only shown, or heard by nobody, the last word stays: its moment is after the mute.</summary>
    void RingStopped()
    {
        if (last?.Awaits == false || !Rules.On || !Rules.At(clock.Now, zone())[AlertKind.NoData].On) return;
        rings.Notifier.RingStopped(LogicText.Of(Standing).Body!, sound: !((hushed ?? Moment(last?.MuteAllUntil)) > clock.Now));
    }

    void StoppedHeard()
    {
        rangStopped = true;
        lastWord.Remove();
    }

    /// <summary><i>Sukrara stopped monitoring</i> was heard, and the logic hasn't been ready since.</summary>
    bool rangStopped;

    // MARK: the phone nearby

    /// <summary>Makes what finds phones over Bluetooth; null = this run doesn't use it.</summary>
    public Func<BluetoothPhones>? Bluetooth { get; init; }
    NearbyRadio? radio;
    /// <summary>Why no phone is connected over Bluetooth; null = one is, or nobody looks for one.</summary>
    NearbyState? nearby;

    void UseRadio(bool on)
    {
        if (!on)
        {
            nearby = null;
            _ = radio?.Stop();
        }
        else if (Bluetooth is null) Tell(new NearbyEvent.State(NearbyState.Missing));
        else (radio ??= new NearbyRadio(Bluetooth(), Tell, sleep, clock)).Start();
    }

    void Tell(NearbyEvent said)
    {
        switch (said)
        {
            case NearbyEvent.State { Now: var now }:
                nearby = now;
                guard.Send(new ToLogic.Nearby(now.RawValue, null, null));
                Touch();
                break;
            case NearbyEvent.Open o:
                nearby = null;
                guard.Send(new ToLogic.Nearby("open", o.Phone, o.Mtu));
                break;
            case NearbyEvent.Closed c: guard.Send(new ToLogic.Nearby("closed", c.Phone, null)); break;
            case NearbyEvent.Frame f: guard.Send(new ToLogic.Frame(f.Phone, f.Bytes)); break;
            case NearbyEvent.Wrote w: guard.Send(new ToLogic.Wrote(w.Phone, w.Ok)); break;
        }
    }

    // MARK: how it is

    public LogicStanding Standing => guard.Standing;

    /// <summary>It runs and alerts: only then is anything of it said.</summary>
    bool Ready => Standing == LogicStanding.Ready;

    void StandingChanged()
    {
        if (Ready)
        {
            rangStopped = false;
            rings.Notifier.MonitoringStopped(null);
            rings.Resumed(states.Alerts?.Active.Keys ?? [], states.Alerts?.Quiets.Select(q => q.Kind.Side) ?? []);
            // before anything else is asked
            TellKept();
            hushed = null;
            KeepLast();
            AnnounceMaintenance();
            Refresh();
        }
        // a slow start is the same run: each state is said once, before `ready`
        else if (Standing != LogicStanding.Slow) Forget();
        // nobody will ever hear it: it didn't happen
        if (Standing == LogicStanding.OtherVersion) TellKept();
        FollowStanding();
        Touch();
    }
}
