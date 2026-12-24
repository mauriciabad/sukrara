// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>The made-up person of a <c>Fixture</c> launch (debug builds only; the Mac's FixtureFollower.swift), to try
/// every window without anyone's data: two weeks of readings that go on, a pump, treatments that can be logged, changed
/// and taken back, alerts that can be muted (no sound, no notification), and every reason for having no value
/// (<see cref="Reasons"/>). Nothing leaves the process, and only the settings are written.</summary>
sealed partial class FixtureModel : AppModel
{
    /// <summary>What the glucose does, from the moment it is chosen.</summary>
    public enum Scene
    {
        /// <summary>The made-up days as they come.</summary>
        Day,
        /// <summary>It has fallen under the low threshold and stays there.</summary>
        Low,
        /// <summary>It has climbed over the high one and stays there.</summary>
        High,
        /// <summary>The last reading is 25 minutes old.</summary>
        Quiet,
        /// <summary>A new sensor warms up.</summary>
        WarmingUp,
        /// <summary>The sensor ended three hours ago.</summary>
        Ended,
    }

    const string Name = "Fixture";
    const double DayS = 86_400, HourS = 3600;
    /// <summary>The report's 14 days and one to come.</summary>
    const int Days = 15;
    const int SensorDays = 14;

    readonly TimeSource clock;
    readonly Func<double, CancellationToken, Task> sleep;
    readonly AlertEngine engine;
    readonly DateTimeOffset start;
    MainTask? minutes;

    /// <summary>Two weeks up to the start and a day to come, of which those up to now are shown; made again when the
    /// scene or the trend's setting changes.</summary>
    ValueList<Reading> made = [];
    TrendUse? madeWith;
    DateTimeOffset sceneAt;
    readonly SyntheticPump? pump;
    readonly ValueList<PumpBolusDetail> boluses;
    PumpHub pumps = new();
    ValueMap<string, Treatment> log;
    ValueMap<string, TreatmentDelivery> deliveries;
    LinkState link = new LinkState.Following(Name, CanWrite: true);
    Profile me = new("Test PC", null);
    bool online = true;

    // what the surfaces read, worked out once per change
    DateTimeOffset now;
    ValueList<Reading> shown = [];
    PumpState pumpState = PumpState.None;
    CardData cardData, panelData;

    /// <param name="pump">null = the person uses none.</param>
    public FixtureModel(
        LaunchPlan plan, SettingsStoring settings, SyntheticPump? pump = null, TimeSource? clock = null,
        Func<double, CancellationToken, Task>? sleep = null) : base(plan, settings)
    {
        this.clock = clock ?? new SystemClock();
        this.sleep = sleep ?? Sleep.For;
        now = start = sceneAt = this.clock.Now;
        cardData = panelData = new CardData { Readings = [], Now = now.TimeIntervalSince1970 };
        log = Treatments(start).ToValueMap(t => t.Id, t => t);
        deliveries = log.Values.Where(t => t.O == Treatment.Origin.Mac)
            .ToValueMap(t => t.Id, _ => TreatmentDelivery.Accepted);
        engine = new AlertEngine(new AlertContext { Settings = AlertRules, Treatments = Quieting });
        engine.Handle(new AlertInput.Source(start), start);
        this.pump = pump;
        boluses = Boluses(start);
        if (pump != null) pumps = pumps.Attach(pump.Info);
        SettingsChanged();
    }

    /// <summary>The one <c>SUKRARA_PUMP</c> asks for (contracts/pump/synthetic.json): not set = a pump on automatic,
    /// "none" = no pump. A state it doesn't know ends the launch: a picture of something else would mislead.</summary>
    public static FixtureModel Of(LaunchPlan plan, SettingsStoring settings, Func<string, string?> env)
    {
        var asked = env("SUKRARA_PUMP") ?? "auto";
        var pump = asked == "none" ? null : SyntheticPump.Of(asked) ?? throw new ArgumentException(
            $"SUKRARA_PUMP={asked}: unknown state or kind (contracts/pump/synthetic.json)");
        return new FixtureModel(plan, settings, pump);
    }

    // MARK: what can be tried

    /// <summary>What the glucose does now.</summary>
    public Scene Glucose
    {
        get;
        set
        {
            (field, sceneAt, madeWith) = (value, clock.Now, null);
            Refresh();
        }
    }

    /// <summary>The reason shown now; null = none, the glucose shows.</summary>
    public NoDataReason? Tried
    {
        get;
        set
        {
            field = value;
            Refresh();
        }
    }

    // MARK: start and stop

    /// <summary>A new reading a minute, as from a sensor.</summary>
    public override void Run() => minutes ??= MainActor.Start(async stop =>
    {
        while (true)
        {
            Refresh();
            // half a second into the next minute
            await sleep(60.5 - clock.Now.TimeIntervalSince1970 % 60, stop);
        }
    });

    public override async Task Stop()
    {
        if (minutes is not { } running) return;
        minutes = null;
        running.Cancel();
        await running.Done;
    }

    public override void SessionEnds() { }
    public override void WillSleep() { }
    public override void DidWake() => Refresh();
    public override void SystemTimeChanged() => Refresh();
    public override void LoadHistory() => Refresh();

    public override void NetworkChanged(bool online)
    {
        this.online = online;
        Touch();
    }

    protected override void SettingsChanged()
    {
        base.SettingsChanged();
        engine.Handle(new AlertInput.Settings(AlertRules), clock.Now);
        Refresh();
    }

    AlertSettings AlertRules => new AlertSettingsStore(Settings).Settings;

    /// <summary>Everything as it is now.</summary>
    void Refresh()
    {
        now = clock.Now;
        if (madeWith != Graph.UsedTrend) Make();
        shown = Tried == null ? [.. made.TakeWhile(r => r.T <= now)] : [];
        var sensor = Sensor;
        var on = DateTimeOffset.FromTimeIntervalSince1970(sensor.Start);
        engine.Handle(
            new AlertInput.Sensor(new SensorWindow(on, on.AddDays(SensorDays), on.AddSeconds(HourS))), now);
        engine.Handle(
            NewestReading is { } r ? new AlertInput.Reading(new GlucoseSample(r)) : new AlertInput.Tick(), now);
        var t = now.ToUnixTimeSeconds();
        if (pump != null)
        {
            var day = SyntheticPump.Day(t, pump.Pump, pump.Asked) with { Boluses = boluses };
            pumps = pumps.Apply(day, pump.Info.Id, t);
        }
        pumpState = pumps.State(t, glucose: null, madeUp: ValueSet.Create([SyntheticPump.Id]));
        Draw(sensor, t);
        Touch();
    }

    /// <summary>The cards of the panel and of every smaller surface.</summary>
    void Draw(SensorInfo sensor, long t)
    {
        var entries = TreatmentLog.Entries;
        var marks = CardAlertsMapping.Marks(entries);
        var graph = Freshness.WithStale(shown.Select(r => new GraphReading(r)), delay: 60);
        panelData = new CardData
        {
            Readings = graph,
            Marks = marks,
            Sensor = sensor,
            Alerts = CardAlertsMapping.Of(engine.UIState(now), engine.Settings, marks, now, Graph.LastShown),
            Now = now.TimeIntervalSince1970,
            Slots = graph.Count == 0 ? null : SlotNumbers.Of(graph, now.TimeIntervalSince1970, [Graph]),
            Pump = PumpCard.Of(
                pumpState, t, PumpParams,
                // each unit once: the pump's own boluses, not the entries that repeat them
                PumpList.Given(
                    [.. entries.Where(e => e.K == Treatment.Kind.Rapid).Select(e => (e.T, e.A))], pumpState.Boluses),
                SiteEntries),
        };
        cardData = panelData with { Readings = [.. graph.Where(r => r.T > t - DayS)] };
    }

    /// <summary>The made-up days with the scene over their end, each reading with its own trend.</summary>
    void Make()
    {
        madeWith = Graph.UsedTrend;
        var days = RealisticSynthetic.Readings(start.TimeIntervalSince1970 + DayS, Days);
        var from = sceneAt.TimeIntervalSince1970;
        // half an hour on the way there, then steady with a breath
        GraphReading Towards(double level, GraphReading r)
        {
            var there = Math.Clamp((r.T - (from - 30 * 60)) / (25 * 60), 0, 1);
            var v = r.V * (1 - there) + (level + 3 * Math.Sin(r.T / 400)) * there;
            return r with { V = v, Rate = there > 0 ? null : r.Rate };
        }
        var scene = Glucose switch
        {
            Scene.Low => days.Select(r => Towards(62, r)),
            Scene.High => days.Select(r => Towards(268, r)),
            Scene.Quiet => days.Where(r => r.T <= from - 25 * 60),
            Scene.WarmingUp => days.Where(r => r.T <= from - 30 * 60),
            Scene.Ended => days.Where(r => r.T <= from - 3 * HourS),
            _ => days,
        };
        made = TrendRate.Annotate(
            [.. scene.Select(r => new Reading(DateTimeOffset.FromTimeIntervalSince1970(r.T), Num.Int(r.V), r.Rate))],
            madeWith);
    }

    SensorInfo Sensor
    {
        get
        {
            var from = sceneAt.TimeIntervalSince1970;
            var on = Glucose switch
            {
                Scene.WarmingUp => from - 20 * 60,
                Scene.Ended => from - 3 * HourS - SensorDays * DayS,
                _ => start.TimeIntervalSince1970 - 6 * DayS,
            };
            return new SensorInfo(on, on + SensorDays * DayS, on + HourS);
        }
    }

    // MARK: what the surfaces read

    public override DateTimeOffset Now => now;
    public override CardData CardData => cardData;
    public override CardData PanelData => panelData;
    public override Reading? NewestReading => shown.Count > 0 ? shown[^1] : null;
    public override ValueList<Reading> Readings(DateTimeOffset since) => [.. shown.SkipWhile(r => r.T < since)];
    public override Task<ValueList<Reading>> StoredReadings(DateTimeOffset since) => Task.FromResult(Readings(since));
    public override int HistoryLoads => 1;
    public override NoDataReason? NoDataReason => Tried;
    public override bool AlertingOnLastData => false;
    public override MaintenanceWindow? Maintenance => null;

    // MARK: the alerts

    public override AlertsNow Alerts => new(engine.UIState(now), engine.Settings);
    public override AlertText.Why? AlertWhy => null;

    public override Task<bool> Perform(AlertAction action)
    {
        engine.Handle(action switch
        {
            AlertAction.Mute(var side, var length) => new AlertInput.Mute(side, length),
            AlertAction.RemindLess(var side) => new AlertInput.RemindLess(side),
            AlertAction.Unmute(var side) => new AlertInput.Unmute(side),
            AlertAction.RemindAsUsual(var side) => new AlertInput.RemindAsUsual(side),
            AlertAction.MuteAll(var until) => new AlertInput.MuteAll(until),
            AlertAction.UnmuteAll => new AlertInput.UnmuteAll(),
            _ => new AlertInput.Tick(), // the others are answers to a notification, and this run shows none
        }, clock.Now);
        Refresh();
        return Task.FromResult(true);
    }

    /// <summary>No notification leaves this run.</summary>
    public override Task<bool> SendTestAlert(AlertKind kind) => Task.FromResult(false);

    // MARK: the source and the link

    public override bool Awaits => true;

    public override SourceNow SourceNow
    {
        get
        {
            var kind = SourceKind ?? (link.IsFollowing ? Core.SourceKind.Sukrara : (SourceKind?)null);
            return new SourceNow
            {
                Kind = kind,
                Name = Name,
                Latest = NewestReading?.T,
                Glucose = Tried == null ? FlowNow.Works : FlowNow.Broken,
                Pump = PumpSystem.InUse(Settings.Value(WindowsSettings.SourcePump), kind, pumpState.Source?.Id),
                PumpState = pumpState,
            };
        }
    }

    public override PathNow Path => new(online ? LinkPath.Internet : LinkPath.Offline, SourceKind switch
    {
        Core.SourceKind.Nightscout => "Nightscout",
        Core.SourceKind.LibreLinkUp => "LibreLinkUp",
        Core.SourceKind.DexcomShare => "Dexcom Share",
        Core.SourceKind.MiniMed => "CareLink",
        _ => null,
    });

    public override double? SourceStart => start.TimeIntervalSince1970;

    public override Task<bool> RetrySource()
    {
        Tried = null;
        return Task.FromResult(true);
    }

    public override bool FollowsSomeoneElse => FollowsSource && link.IsFollowing;
    public override bool OwnLogActive => !FollowsSource;
    public override bool PumpArrows => SourceKind == Core.SourceKind.MiniMed;

    public override LinkState Link => link;
    public override bool KeychainUnreadable => false;
    public override bool BluetoothBlocked => false;
    public override string? LinkName => link.IsFollowing ? Name : null;
    public override Profile? Me => link.IsFollowing ? me : null;

    public override Task<bool> SetProfile(Profile me)
    {
        this.me = me;
        Touch();
        return Task.FromResult(true);
    }

    /// <summary>A low threshold that isn't Sukrara's own, so the pages show whose settings these are.</summary>
    static readonly WearerSettings theirs =
        WearerSettings.Of("""{"alerts":{"alerts":{"low":{"on":true,"mgdl":75}}}}""", Name)!;

    public override WearerSettings? Wearer => FollowsSomeoneElse ? theirs : null;
    public override (bool Held, DateTimeOffset? Since) LinkHistory => (true, made.FirstOrDefault()?.T);

    public override Task<bool> LeaveLink(bool keepHistory)
    {
        link = new LinkState.NotFollowing();
        if (FollowsSource) Tried = new NoDataReason.NoSource();
        SettingsChanged();
        return Task.FromResult(true);
    }

    // MARK: treatments

    public override TreatmentsNow TreatmentLog => new()
    {
        Entries = [.. log.Values.Where(t => !t.Del).OrderBy(t => t.T).ThenBy(t => t.Id, StringComparer.Ordinal)],
        Deliveries = deliveries,
        CanWrite = OwnLogActive || link is LinkState.Following { CanWrite: true },
        FromPump = pump == null ? [] : [PumpEntry],
    };

    /// <summary>In the log at once, and on the made-up phone some seconds later.</summary>
    public override Task<bool> Send(Treatment treatment)
    {
        var older = log.GetValueOrDefault(treatment.Id)?.U >= treatment.U;
        if (older || !TreatmentLog.CanWrite) return Task.FromResult(false);
        log = log.With(treatment.Id, treatment);
        Deliver(treatment.Id, TreatmentDelivery.Sending);
        MainActor.Start(async () =>
        {
            foreach (var state in new[] { TreatmentDelivery.Sent, TreatmentDelivery.Accepted })
            {
                await sleep(1.5, CancellationToken.None);
                Deliver(treatment.Id, state);
            }
        });
        engine.Handle(new AlertInput.Treatments(Quieting), clock.Now);
        Refresh();
        return Task.FromResult(true);
    }

    void Deliver(string id, TreatmentDelivery state)
    {
        deliveries = deliveries.With(id, state);
        Touch();
    }

    /// <summary>The entries that quiet an alert, as the rules take them.</summary>
    ValueList<AlertTreatment> Quieting =>
    [
        .. log.Values.Where(t => !t.Del && t.K is Treatment.Kind.Carbs or Treatment.Kind.Rapid)
            .Select(t => new AlertTreatment(
                t.K == Treatment.Kind.Carbs ? TreatmentKind.Carbs : TreatmentKind.RapidInsulin,
                DateTimeOffset.FromUnixTimeSeconds(t.T))),
    ];

    const string PumpEntry = "fixture-pump";

    /// <summary>One entry of each kind, and a week of meals before <paramref name="now"/>.</summary>
    static IEnumerable<Treatment> Treatments(DateTimeOffset now)
    {
        var t = now.ToUnixTimeSeconds();
        Treatment Entry(string id, Treatment.Kind k, double a, long ago, Treatment.Origin by, string note = "") =>
            new(k, a, t - ago, 1, by, note, Id: id);
        yield return Entry("fixture-1", Treatment.Kind.Rapid, 4.5, 1500, Treatment.Origin.Phone);
        yield return Entry("fixture-2", Treatment.Kind.Carbs, 45, 1320, Treatment.Origin.Mac);
        yield return Entry(PumpEntry, Treatment.Kind.Rapid, 6, 5 * 3600, Treatment.Origin.Phone);
        yield return Entry("fixture-long", Treatment.Kind.Long, 14, 11 * 3600, Treatment.Origin.Phone);
        yield return Entry("fixture-note", Treatment.Kind.Note, 0, 26 * 3600, Treatment.Origin.Mac, "Football, 1 h");
        yield return Entry("fixture-site", Treatment.Kind.Site, 0, 3 * 86_400, Treatment.Origin.Mac)
            with
        { St = "minimed-extended", Sd = 7 };
        foreach (var day in Enumerable.Range(1, 6))
            foreach (var (hours, carbs, units) in new[] { (3, 55, 5.5), (10, 70, 6.5), (15, 40, 4.0) })
            {
                var ago = day * 86_400L + hours * 3600;
                yield return Entry($"carbs-{day}-{hours}", Treatment.Kind.Carbs, carbs, ago, Treatment.Origin.Phone);
                ago += 600; // the insulin some minutes before
                yield return Entry($"rapid-{day}-{hours}", Treatment.Kind.Rapid, units, ago, Treatment.Origin.Phone);
            }
    }

    // MARK: the pump

    /// <summary>What the pump says of two boluses: one she stopped (<see cref="PumpEntry"/> in the log), and one it can't
    /// say went in.</summary>
    static ValueList<PumpBolusDetail> Boluses(DateTimeOffset now)
    {
        var t = now.ToUnixTimeSeconds();
        return
        [
            new(
                PumpRecord.Id(SyntheticPump.Id, "stopped"), t - 5 * 3600, PumpEntry, Delivered: 6, Programmed: 7,
                Ended: BolusEnd.Cancelled),
            new(PumpRecord.Id(SyntheticPump.Id, "unconfirmed"), t - 90 * 60, Programmed: 1.5, Unconfirmed: true),
        ];
    }

    public override PumpState Pump => pumpState;
    /// <summary>The made-up pump is known to be theirs: nothing is asked.</summary>
    public override Task<bool> AnswerPump(AccountPump asked, bool same) => Task.FromResult(false);
}
#endif
