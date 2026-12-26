// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App;

// What the logic says, as the windows read it.
sealed partial class LogicModel
{
    /// <summary>How far back (s) the panel's chart scrolls, and what the other cards show.</summary>
    const double ChartSpan = 31 * 86_400, DaySpan = 86_400;

    /// <summary>The last of each state.</summary>
    sealed record States
    {
        public FromLogic.Glucose? Glucose { get; init; }
        public FromLogic.Why? Why { get; init; }
        public FromLogic.Sensor? Sensor { get; init; }
        public FromLogic.Pump Pump { get; init; } = new(PumpState.None);
        public TreatmentsNow Treatments { get; init; } = TreatmentsNow.None;
        public FromLogic.Alerts? Alerts { get; init; }
        public FromLogic.Link? Link { get; init; }
        public FromLogic.Wearer? Wearer { get; init; }
        public FromLogic.Sources? Sources { get; init; }
        public FromLogic.Flow? Flow { get; init; }
        public FromLogic.Plan? Plan { get; init; }
        public FromLogic.Saves? Saves { get; init; }
    }

    States states = new();
    readonly LogicHistory history = new();

    /// <summary>Whose history an answer given now is about, for the questions that change person.</summary>
    int? HistoryNow => history.Number;

    WearerSettings? wearer;
    AlertSettings? rules;
    ValueSet<string> failedSteps = [];
    /// <summary>The cards, made when they are asked for: at a start the history comes in many lines, one after the
    /// other.</summary>
    CardData? card, panel;
    /// <summary>What the last logic that was ready has said and still counts once it is gone; null = none has been.</summary>
    LogicLast? last;

    void Take(FromLogic message)
    {
        // one that can't be taken up must cost neither the others nor the app
        try { TakeUp(message); }
        catch (Exception e) { log.Error($"{message.GetType().Name} not taken up", e); }
#if DEBUG
        Heard?.Invoke(message);
#endif
    }

    void TakeUp(FromLogic message)
    {
        switch (message)
        {
            case FromLogic.Glucose m:
                states = states with { Glucose = m };
                KeepLast();
                rings.Notifier.Stale = m.Stale;
                if (m.PumpArrows != Graph.PumpArrows) base.SettingsChanged();
                break;
            case FromLogic.Why m: states = states with { Why = m }; break;
            case FromLogic.Readings m:
                history.Take(m);
                // days no card reaches: after a start they come in fifty lines, and drawing takes longer than taking them
                if (m.List.Count > 0 && m.List[^1].T < now.TimeIntervalSince1970 - ChartSpan)
                {
                    Touch();
                    return;
                }
                break;
            case FromLogic.Sensor m: states = states with { Sensor = m }; break;
            case FromLogic.Pump m: states = states with { Pump = m }; break;
            case FromLogic.Treatments m:
                // one of no moment there is can't be shown anywhere
                ValueList<Treatment> entries = [.. m.Log.Entries.Where(t => LogicTime.Holds(t.T))];
                if (entries.Count < m.Log.Entries.Count) log.Error("treatments of a moment that can't be");
                states = states with { Treatments = m.Log with { Entries = entries } };
                break;
            case FromLogic.Alerts m:
                states = states with { Alerts = m };
                rules = AlertSettings.Decode(Encoding.UTF8.GetBytes(m.Rules.GetRawText()));
                KeepLast();
                break;
            case FromLogic.Link m:
                states = states with { Link = m };
                TakeWearer();
                break;
            case FromLogic.Offers m: TakeOffers(m); break;
            case FromLogic.Wearer m:
                states = states with { Wearer = m };
                TakeWearer();
                break;
            case FromLogic.Sources m:
                states = states with { Sources = m };
                // the logic keeps it; this copy is what the settings' own rules read (`SettingsStoring.SettingsFrom`)
                if (SourceSpec.Of(m.Chosen?.Kind) is { } chosen) chosen.Store(Settings);
                else SourceSpec.Clear(Settings);
                AnnounceMaintenance();
                break;
            case FromLogic.Flow m: states = states with { Flow = m }; break;
            case FromLogic.Saves m: states = states with { Saves = m }; break;
            case FromLogic.Plan m:
                states = states with { Plan = m };
                LeaveLastWord();
                break;
            case FromLogic.Ring m: rings.Ring(m); break;
            case FromLogic.Clear m: rings.Clear(m.Slot); break;
            case FromLogic.Muted m: rings.Muted(m); break;
            case FromLogic.Radio m:
                UseRadio(m.On);
                return;
            case FromLogic.Send m:
                radio?.Write(m.Phone, m.Frame);
                return;
            case FromLogic.Leave m:
                radio?.Leave(m.Phone, m.For);
                return;
            case FromLogic.Damaged m:
                log.Error($"a file was {(m.By == null ? "damaged" : $"another version's ({m.By})")}: {m.What}");
                SayDamaged(LogicText.Damaged(m.What, m.By));
                break;
            case FromLogic.Failed m: log.Error($"it couldn't use something it was told: {m.Reason}"); break;
        }
        Redraw();
    }

    void TakeWearer()
    {
        wearer = LogicSettings.Wearer(states.Wearer?.Settings, states.Link?.Name);
        base.SettingsChanged();
    }

    /// <summary>The logic is gone: nothing it said of the glucose or the alerts is so any more. Whom this PC follows, their
    /// settings and the treatment log stay as they were, to be read.</summary>
    void Forget()
    {
        states = new()
        {
            Link = states.Link is { } link ? link with { Path = null, CanWrite = false } : null,
            Wearer = states.Wearer,
            Sources = states.Sources,
            Treatments = states.Treatments with { CanWrite = false },
        };
        history.Clear();
        rules = null;
        rings.Forsaken();
        // the next run asks for it again
        UseRadio(false);
        Redraw();
    }

    /// <summary>What counts of it once it is gone is on the disk as soon as it is so: the PC may be started again, with a logic
    /// that never is.</summary>
    void KeepLast()
    {
        if (!Ready || states is not { Alerts: { } alerts, Glucose: { } glucose }) return;
        var now = new LogicLast(glucose.Awaits, LogicAlerts.Ui(alerts).MuteAllUntil?.ToUnixTimeSeconds());
        if (now == last) return;
        last = now;
        now.Save(Plan.Data.Paths);
    }

    /// <summary>What the cards are made of changed, or the time did.</summary>
    void Redraw()
    {
        now = clock.Now.AddSeconds(states.Why?.ClockPut ?? 0);
        (card, panel) = (null, null);
        Touch();
    }

    static DateTimeOffset? Moment(long? t) => t is { } s ? DateTimeOffset.FromUnixTimeSeconds(s) : null;

    /// <summary>Puts the notice for a stopped Sukrara where the logic's plan has it. Not into the past: the logic is about
    /// to say what comes next, or will be found hanging. Nor once <i>Sukrara stopped monitoring</i> rang: it would be the same
    /// news again.</summary>
    void LeaveLastWord()
    {
        if (rangStopped || states.Plan is not { } plan) return;
        var ring = Moment(plan.NoData);
        if (ring?.AddingTimeInterval(LastWord.Margin) <= clock.Now) return;
        lastWord.Follow(ring, alarm: ring is { } at && Rules.At(at, zone())[AlertKind.NoData].Alarm);
    }

    /// <summary>The maintenance its heads-up waits for; null = none does.</summary>
    MaintenanceWindow? announced;

    /// <summary>LibreView's next maintenance has one quiet heads-up, an hour before (docs/45): it waits in Windows, and goes
    /// with the source.</summary>
    void AnnounceMaintenance()
    {
        if (!Ready) return;
        var ahead = Maintenance is { } w && w.Start > clock.Now ? w : null;
        if (ahead == announced) return;
        if (announced is { } before && before.Start != ahead?.Start) rings.Notifier.CallOffMaintenance(before);
        announced = ahead;
        if (ahead != null) rings.Notifier.ScheduleMaintenance(ahead, clock.Now);
    }

    // MARK: the card

    public override DateTimeOffset Now => now;

    public override CardData PanelData =>
        panel ??= Card(Graphed(Readings(now.AddingTimeInterval(-ChartSpan))), Sensor, Pause);

    public override CardData CardData =>
        card ??= PanelData with { Readings = [.. PanelData.Readings.SkipWhile(r => r.T <= PanelData.Now - DaySpan)] };

    /// <summary>The logic says from when the newest one is old.</summary>
    ValueList<GraphReading> Graphed(ValueList<Reading> readings)
    {
        var all = readings.Select(r => new GraphReading(r)).ToArray();
        if (all.Length > 0) all[^1] = all[^1] with { Stale = states.Glucose?.Stale };
        return [.. all];
    }

    SensorInfo? Sensor => Ready && states.Sensor is { Start: { } start, End: { } end } s
        ? new SensorInfo(start, end, s.WarmUntil ?? start, Renew, s.Ended, states.Glucose?.Start) : null;

    /// <summary>Where a new sensor is started.</summary>
    SensorRenew Renew => SourceKind switch
    {
        Core.SourceKind.LanJuggluco => SensorRenew.Juggluco,
        Core.SourceKind.Nightscout => SensorRenew.ItsApp,
        Core.SourceKind.LibreLinkUp => SensorRenew.LibreApp,
        Core.SourceKind.DexcomShare => SensorRenew.DexcomApp,
        Core.SourceKind.MiniMed => SensorRenew.Pump,
        _ => SensorRenew.Here,
    };

    /// <summary>LibreView's maintenance, which isn't an error.</summary>
    CardPause? Pause =>
        Ready && states.Why is { } why && (why.Problem ?? why.State) == "maintenance" ? new CardPause(why.Until) : null;

    public override Reading? NewestReading => Ready ? history.Newest : null;
    public override ValueList<Reading> Readings(DateTimeOffset since) => Ready ? history.Since(since) : [];
    public override int HistoryLoads => history.Loads;

    // MARK: why there is no value

    /// <summary>While the logic isn't ready it is the one that keeps every value away, with <see cref="Reason"/>'s own
    /// words.</summary>
    public override NoDataReason? NoDataReason
    {
        get
        {
            if (!Ready) return new NoDataReason.OfflineBuild();
            if (FollowsSource && KeychainUnreadable) return new NoDataReason.Broken(LinkProblem.KeyUnreadable);
            if (states.Why is not { } why) return null;
            var reason = LogicWhy.Of(
                why, SourceKind, states.Sources?.List.FirstOrDefault(s => s.Kind == SourceKind), Link,
                states.Glucose?.Answered);
            // over a value only what keeps every newer one away: the card itself says how old it is
            return reason is NoDataReason.Broken or NoDataReason.UpdateToFollow or NoDataReason.ClockBehind
                    or NoDataReason.Juggluco(NoDataReason.JugglucoWait.Another)
                || NewestReading == null || Look.State == LookState.NoReadings ? reason : null;
        }
    }

    public override NoDataText? Reason => Ready ? base.Reason : LogicText.Of(Standing);

    public override bool AlertingOnLastData => Ready && KeychainUnreadable && NewestReading != null;
    /// <summary>One that has begun is the reason for no value.</summary>
    public override MaintenanceWindow? Maintenance => SourceKind is { } kind ? Account(kind)?.Ahead : null;

    // MARK: the alerts

    /// <summary>The alert settings in force: the logic's word, or before it what it will go by.</summary>
    AlertSettings Rules => rules ?? new AlertSettingsStore(Settings).Settings.InUse(Settings.SettingsFrom, Wearer);

    public override AlertsNow? Alerts =>
        Ready && states.Alerts is { } a
            ? new AlertsNow(LogicAlerts.Ui(a, NewestReading?.T), Rules, a.Mirroring, failedSteps) : null;

    public override AlertText.Why? AlertWhy => rings.Because;

    // MARK: the source and the link

    public override bool Awaits => Ready && states.Glucose?.Awaits == true;

    public override SourceNow SourceNow
    {
        get
        {
            var (flow, kind) = (states.Flow, SourceKind);
            return new SourceNow
            {
                Kind = kind,
                Name = flow?.Name ?? states.Glucose?.Name,
                Site = flow?.Site,
                Latest = NewestReading?.T,
                // only what was heard in this run may look as if it came
                Glucose = states.Glucose?.Answered == null ? FlowNow.Waiting
                    : flow?.Links.GetValueOrDefault(Way(kind), FlowNow.Works) ?? FlowNow.Waiting,
                Pump = PumpSystem.InUse(Settings.Value(WindowsSettings.SourcePump), kind, Pump.Source?.Id),
                PumpState = Pump,
                Account = flow?.Account,
                OtherStopped = flow?.Links.ContainsKey(FlowLink.OtherSource) == true,
                OtherSource = flow?.OtherSource,
            };
        }
    }

    /// <summary>The piece of the glucose's way that is the source's own (contracts/sources/flow.json).</summary>
    static FlowLink Way(SourceKind? kind) => kind switch
    {
        null or Core.SourceKind.Sukrara => FlowLink.Other,
        Core.SourceKind.LanJuggluco => FlowLink.Juggluco,
        Core.SourceKind.MiniMed => FlowLink.CareLink,
        _ => FlowLink.Account,
    };

    public override PathNow? Path => states.Link is { Path: { } path } link ? new PathNow(path, link.Site) : null;
    public override bool FollowsSomeoneElse => states.Glucose?.SomeoneElse == true;
    public override bool OwnLogActive => states.Glucose?.OwnLog == true;
    public override bool PumpArrows => states.Glucose?.PumpArrows == true;

    public override LinkState Link => states.Link is { } link ? LogicWhy.Link(link) : new LinkState.NotFollowing();
    public override bool KeychainUnreadable => states.Link?.KeysUnreadable == true;
    /// <summary>Not while a phone is only looked for to follow it: the follow step says that itself.</summary>
    public override bool BluetoothBlocked => nearby == NearbyState.Refused && Link.IsFollowing;
    public override string? LinkName => states.Link?.Name;
    public override Profile? Me => states.Link?.Me?.Profile;
    public override WearerSettings? Wearer => wearer;
    /// <summary>Not said counts as held: the question before it is deleted is asked once too often, never once too
    /// little.</summary>
    public override (bool Held, DateTimeOffset? Since) LinkHistory =>
        (states.Link is { } link && link.Held != false, Moment(states.Link?.HeldSince));

    // MARK: treatments and the pump

    public override TreatmentsNow TreatmentLog => states.Treatments;
    public override PumpState Pump => Ready ? states.Pump.State : PumpState.None;
    /// <summary>One that is read isn't heard of either while the logic starts again.</summary>
    public override bool PumpUnheard => states.Pump.Unheard || !Ready && states.Pump.State.Source != null;
}
