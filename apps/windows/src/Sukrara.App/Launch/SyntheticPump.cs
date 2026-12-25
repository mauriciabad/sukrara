// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Globalization;
using System.Runtime.CompilerServices;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The debug builds' made-up pump (docs/54 A2; contracts/pump/synthetic.json; the Mac's and Android's
/// SyntheticPump the same): nine days of the made-up day ending at now (auto basal, a hold before a low, a set change
/// at 12:30, sport with a temp target and a pause, three meals), then the states asked for on top. Now is the day's
/// 19:00, so the day's own events are always in the past. Made again every minute. <c>SUKRARA_PUMP=&lt;states&gt;</c>
/// on a fixture run feeds the app. Never in a release build (<c>#if DEBUG</c>).</summary>
/// <param name="pump">What it is.</param>
/// <param name="states">Some of <see cref="States"/>.</param>
/// <param name="clock">Now, epoch s; null = the PC's.</param>
sealed class SyntheticPump(SyntheticPump.Kind pump, IReadOnlySet<string> states, Func<long>? clock = null) : PumpSource
{
    /// <summary><c>Pump</c>: a pump-run, dose-only system (a 780G-like day); <c>Loop</c>: a phone-run loop that reports
    /// rates.</summary>
    public enum Kind { Pump, Loop }

    public const string Id = "synthetic";
    public const long Days = 9;

    /// <summary>Every state it takes (contracts/pump/synthetic.json <c>states</c>).</summary>
    public static readonly ValueList<string> States =
    [
        "auto", "holding", "suspend-low", "suspend-controller", "limited", "enter-bg", "manual", "off", "temp", "unknown",
        "less", "more", "sleep", "pause", "pause-open", "pause-over", "stopped",
        "bolus-starting", "bolus", "extended", "dual", "bolus-finished", "bolus-cancelled", "bolus-uncertain",
        "old", "lost",
        "set-new", "set-due", "set-late", "refill", "insulin-low", "insulin-floor", "battery-low", "charging",
        "controller-low", "meal-less", "meal-usual", "meal-more", "signal-lost",
    ];

    readonly Func<long> clock = clock ?? DateTimeOffset.UtcNow.ToUnixTimeSeconds;

    public Kind Pump { get; } = pump;
    public IReadOnlySet<string> Asked { get; } = states;

    /// <summary><c>SUKRARA_PUMP=&lt;state,state…&gt;[@loop]</c>: the states and the kind; null when a state or the kind
    /// is unknown.</summary>
    public static SyntheticPump? Of(string value, Func<long>? clock = null)
    {
        var parts = value.Split('@', 2);
        var asked = parts[0].Split(',', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries)
            .ToValueSet();
        return asked.All(States.Contains) && Kind.FromRawValue(parts.Length > 1 ? parts[1] : "pump") is { } kind
            ? new SyntheticPump(kind, asked, clock) : null;
    }

    public PumpSourceInfo Info => InfoOf(Pump);

    public IAsyncEnumerable<PumpUpdate> Updates => EveryMinute();

    async IAsyncEnumerable<PumpUpdate> EveryMinute([EnumeratorCancellation] CancellationToken cancel = default)
    {
        while (true)
        {
            yield return Day(clock(), Pump, Asked);
            await Sleep.For(60, cancel);
        }
    }

    public static PumpSourceInfo InfoOf(Kind kind) => kind == Kind.Pump
        ? new PumpSourceInfo(
            Id, "minimed_780g", PumpAlgorithm.Pump,
            new PumpCaps(
                LiveRate: false, SeparatesAutoBoluses: true, SendsIob: true, SendsMinus: false, SendsMax: false,
                LiveBolus: true),
            PumpRank.Pump, EveryS: 300, DelayS: 60)
        : new PumpSourceInfo(
            Id, "omnipod_dash", PumpAlgorithm.Phone,
            new PumpCaps(
                LiveRate: true, SeparatesAutoBoluses: true, SendsIob: true, SendsMinus: true, SendsMax: true,
                LiveBolus: true),
            PumpRank.Pump, EveryS: 300, DelayS: 60);

    const long Minute = 60, Hour = 3600, DayS = 86_400, Slot = PumpRate.SlotS;

    static long Hm(long h, long m = 0) => h * Hour + m * Minute;

    /// <summary>The made-up day's glucose at <paramref name="s"/> seconds after its midnight (the prototype's
    /// PumpDay).</summary>
    static double Glucose(double s)
    {
        var t = s / 60;
        double Bump(long centre, double width, double height) =>
            height * Math.Exp(-Math.Pow((t - centre / 60.0) / width, 2));
        return 112 + Bump(Hm(9, 5), 40, 82) + Bump(Hm(9, 50), 30, 20) - Bump(Hm(11, 30), 22, 46)
            + Bump(Hm(14, 55), 45, 92) + Bump(Hm(16), 30, 18) - Bump(Hm(18, 10), 35, 14)
            + 3 * Math.Sin(t / 7) + 2 * Math.Sin(t / 13);
    }

    /// <summary>The share of a dose still active <paramref name="m"/> minutes after it.</summary>
    /// <param name="td">Its duration, minutes.</param>
    /// <param name="tp">Its peak, minutes.</param>
    static double Active(double m, double td, double tp)
    {
        if (m <= 0) return 1;
        if (m >= td) return 0;
        var tau = tp * (1 - tp / td) / (1 - 2 * tp / td);
        var a = 2 * tau / td;
        var s = 1 / (1 - a + (1 + a) * Math.Exp(-td / tau));
        return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * Math.Exp(-m / tau) + 1);
    }

    static readonly ValueList<(long At, double Units)> meals = [(Hm(8, 5), 5.2), (Hm(13, 55), 6.5), (Hm(18, 52), 6.0)];
    static readonly long site = Hm(12, 30), nowOfDay = Hm(19);
    static readonly (long From, long To) siteOff = (Hm(12, 26), Hm(12, 34)), target = (Hm(16), Hm(17, 45)),
        pause = (Hm(16, 40), Hm(17, 15));

    /// <summary>To the nearest <paramref name="step"/>, half up, as Android's <c>roundToLong</c>.</summary>
    static double To(double step, double x) => Math.Floor(x / step + 0.5) * step;

    /// <summary>The whole update at <paramref name="now"/>: the made-up days, then <paramref name="states"/> on the
    /// last minutes.</summary>
    public static PumpUpdate Day(long now, Kind kind, IReadOnlySet<string> states)
    {
        var loop = kind == Kind.Loop;
        var last = now - (states.Contains("lost") ? 2 * Hour : states.Contains("old") ? 12 * Minute : 0);
        // the day's midnight (0 = today, now = 19:00)
        var today = last - nowOfDay;
        var first = PumpRate.SlotOf(last - Days * DayS);
        long Origin(long t) => today + (long)Math.Floor((t - today) / (double)DayS) * DayS;
        double GlucoseAt(long t)
        {
            var o = Origin(t);
            var k = (o - today) / DayS;
            var g = Glucose(t - o);
            if (k == 0) return g;
            var m = (t - o) / 60.0;
            return 112 + (g - 112) * (1 + 0.38 * Math.Sin(k * 1.7)) + 9 * Math.Sin(k * 0.9) + 6 * Math.Sin(m / 37);
        }
        bool Within(long t, (long From, long To) span) => t - Origin(t) >= span.From && t - Origin(t) < span.To;

        long[] days = [.. Enumerable.Range(0, (int)Days + 1).Select(k => today + (k - Days) * DayS)];
        (long T, double Units)[] boluses =
            [.. days.SelectMany(o => meals.Select(m => (o + m.At, m.Units))).Where(b => b.Item1 <= last)];
        var doses = new List<AutoDose>();
        var intervals = new List<DeliveryInterval>();
        List<(long T, double Units)> deliveries = [.. boluses];
        var lastRate = 0.0;
        for (var t = first; t <= last; t += Slot)
        {
            var ahead = GlucoseAt(t + 25 * Minute);
            var off = Within(t, pause) || Within(t, siteOff);
            var hold = ahead < 100;
            var inTarget = Within(t, target);
            var since = boluses.Where(b => b.T <= t).Select(b => (t - b.T) / Minute).DefaultIfEmpty(999).Min();
            var corrects = since >= 30 && !off && !inTarget;
            if (!loop)
            {
                var rate = off || hold ? 0 : Math.Clamp(0.45 + (ahead - 120) * 0.006, 0.3, 0.9) * (inTarget ? 0.6 : 1);
                var basal = To(0.025, rate / 12);
                if (basal > 0) doses.Add(new AutoDose(t, basal, Bolus: false));
                var auto = To(0.025, corrects ? Math.Clamp((ahead - 150) * 0.0065, 0, 0.45) : 0);
                if (auto >= 0.05) doses.Add(new AutoDose(t, auto, Bolus: true));
                deliveries.Add((t, basal + (auto >= 0.05 ? auto : 0)));
            }
            else
            {
                var rate = off || hold ? 0 : Math.Clamp(0.8 + (ahead - 110) * 0.028, 0.05, 3.2) * (inTarget ? 0.7 : 1);
                lastRate = To(0.05, rate);
                intervals.Add(new DeliveryInterval(
                    off ? DeliveryKind.Suspended : DeliveryKind.Automated, t, t + Slot > last ? null : t + Slot,
                    t + 30 * Minute, lastRate, Why: off ? SuspendWhy.Person : null));
                var auto = To(0.05, corrects ? Math.Clamp((ahead - 160) * 0.008, 0, 0.8) : 0);
                if (auto >= 0.1) doses.Add(new AutoDose(t, auto, Bolus: true));
                // net of the scheduled 0.8 u/h: a loop's active insulin goes below 0
                deliveries.Add((t, (lastRate - 0.8) / 12 + (auto >= 0.1 ? auto : 0)));
            }
        }
        var modes = new List<PumpMode>();
        for (var k = 0; k < days.Length; k++)
        {
            var o = days[k];
            if (o + target.To <= last)
                modes.Add(new PumpMode(
                    $"less-{k}", ModeKind.Less, o + target.From, loop ? "Activity" : "Temp Target", Target: 150,
                    ExpectedEnd: o + target.To, End: o + target.To));
            if (o + pause.To <= last)
            {
                modes.Add(new PumpMode($"pause-{k}", ModeKind.Pause, o + pause.From, "Pause", End: o + pause.To));
                if (!loop)
                    intervals.Add(new DeliveryInterval(
                        DeliveryKind.Suspended, o + pause.From, o + pause.To, Why: SuspendWhy.Person));
            }
            if (!loop && o + siteOff.To <= last)
                intervals.Add(new DeliveryInterval(
                    DeliveryKind.Suspended, o + siteOff.From, o + siteOff.To, Why: SuspendWhy.Person));
        }
        var (td, tp) = loop ? (300.0, 75.0) : (150.0, 45.0);
        (long T, double Units)[] sorted = [.. deliveries.OrderBy(d => d.T)];
        var iob = new List<IobPoint>();
        var oldest = 0;
        for (var t = first; t <= last; t += Slot)
        {
            while (oldest < sorted.Length && sorted[oldest].T < t - (long)td * Minute) oldest++;
            var sum = 0.0;
            for (var i = oldest; i < sorted.Length && sorted[i].T <= t; i++)
                sum += sorted[i].Units * Active((t - sorted[i].T) / 60.0, td, tp);
            iob.Add(new IobPoint(t, To(0.01, loop ? sum : Math.Max(0, sum))));
        }
        var changed = today + site;
        List<PumpPart> parts =
        [
            new(PartKind.Site, changed, loop ? SiteLook.Pod : SiteLook.Set, loop ? "omnipod-dash" : "minimed-extended",
                loop ? 3 : 7, PartBy.Pump),
            new(PartKind.Insulin, changed, By: PartBy.Pump),
        ];
        if (!loop) parts.Add(new PumpPart(PartKind.Battery, last - 5 * DayS, By: PartBy.Pump));
        var active = sorted.Where(d => d.T <= last).Sum(d => d.Units * Active((last - d.T) / 60.0, td, tp));
        var info = InfoOf(kind);
        var status = new PumpStatus(last, info.Model, info.Algorithm)
        {
            Automation = new PumpAutomation(
                Automation.Automatic, last, loop ? "Closed loop" : "SmartGuard", first),
            Delivery = new PumpDeliveryNow(DeliveryKind.Automated, last, Rate: loop ? lastRate : null),
            Iob = loop ? new PumpIob(To(0.01, active), IobCounts.Net, last)
                : new PumpIob(To(0.01, Math.Max(0, active)), IobCounts.Bolus, last),
            Insulin = new PumpInsulin(112, last),
            Battery = loop ? null : new PumpBattery(80, last, Charging: false),
            Controller = new PumpBattery(46, last, Charging: false),
        };
        var alarms = new List<PumpAlarm>();

        // no automatic insulin after `from`: the doses go, a loop's rates drop to 0 (as `kind` / `why` say)
        void Quiet(long from, DeliveryKind why = DeliveryKind.Automated, SuspendWhy? by = null)
        {
            doses.RemoveAll(d => d.T > from);
            if (loop)
                intervals = [.. intervals.Select(i => i.Start > from ? i with { Kind = why, Rate = 0, Why = by } : i)];
            else if (why == DeliveryKind.Suspended) intervals.Add(new DeliveryInterval(why, from, Why: by));
            status = status with { Delivery = status.Delivery! with { Rate = loop ? 0 : null } };
        }
        void Suspend(SuspendWhy why, long from, long? until = null)
        {
            Quiet(from, DeliveryKind.Suspended, why);
            status = status with
            {
                Delivery = new PumpDeliveryNow(DeliveryKind.Suspended, last, why, loop ? 0 : null, until),
            };
        }
        void Auto(Automation state, string? name, long since) =>
            status = status with { Automation = new PumpAutomation(state, last, name, since) };
        void Scheduled(long since, DeliveryKind now = DeliveryKind.Scheduled, double rate = 0.8, long? until = null)
        {
            Quiet(since, DeliveryKind.Scheduled);
            status = status with { Delivery = new PumpDeliveryNow(now, last, Rate: rate, Until: until) };
        }
        void Bolus(PumpBolus b) => status = status with { Bolus = b };
        void Restart(Func<PumpPart, bool> which, long start) =>
            parts = [.. parts.Select(p => which(p) ? p with { Start = start } : p)];

        foreach (var s in States.Where(states.Contains))
            switch (s)
            {
                case "holding": Quiet(last - 20 * Minute); break;
                case "suspend-low": Suspend(SuspendWhy.Low, last - 15 * Minute); break;
                case "suspend-controller": Suspend(SuspendWhy.Controller, last - 15 * Minute); break;
                case "limited":
                    var word = loop ? "Low glucose suspend" : "Safe Basal";
                    Auto(Automation.Limited, word, last - 40 * Minute);
                    modes.Add(new PumpMode("limited", ModeKind.Limited, last - 40 * Minute, word, By: ModeBy.Pump));
                    break;
                case "enter-bg":
                    Auto(Automation.Limited, "Safe Basal", last - 105 * Minute);
                    modes.Add(new PumpMode(
                        "limited", ModeKind.Limited, last - 105 * Minute, "Safe Basal", ExpectedEnd: last + 135 * Minute,
                        By: ModeBy.Pump));
                    alarms.Add(new PumpAlarm(AlarmKind.BgRequired, last - 5 * Minute, "bg_required"));
                    break;
                case "manual":
                    Auto(Automation.Manual, "Manual", last - 40 * Minute);
                    Scheduled(last - 40 * Minute);
                    modes.Add(new PumpMode("manual", ModeKind.Manual, last - 40 * Minute, "Manual"));
                    break;
                case "off":
                    Auto(Automation.Off, "Off", last - 40 * Minute);
                    Scheduled(last - 40 * Minute);
                    break;
                case "temp":
                    Auto(Automation.Manual, "Manual", last - 40 * Minute);
                    Scheduled(last - 40 * Minute, DeliveryKind.Temp, 0.4, last + 20 * Minute);
                    intervals.RemoveAll(i => i.Start >= last - 10 * Minute);
                    intervals.Add(new DeliveryInterval(
                        DeliveryKind.Temp, last - 10 * Minute, ExpectedEnd: last + 20 * Minute, Rate: 0.4,
                        Percent: 50));
                    modes.Add(new PumpMode(
                        "temp", ModeKind.Manual, last - 10 * Minute, "Temp Basal", Percent: 50,
                        ExpectedEnd: last + 20 * Minute));
                    break;
                case "unknown":
                    status = status with
                    {
                        Automation = new PumpAutomation(Automation.Unknown, last),
                        Delivery = new PumpDeliveryNow(DeliveryKind.Unknown, last),
                    };
                    break;
                case "less":
                    modes.Add(new PumpMode(
                        "less", ModeKind.Less, last - 30 * Minute, loop ? "Activity" : "Temp Target", Target: 150,
                        ExpectedEnd: last + 90 * Minute));
                    break;
                case "more":
                    modes.Add(new PumpMode(
                        "more", ModeKind.More, last - 10 * Minute, "Boost", Percent: 135,
                        ExpectedEnd: last + 50 * Minute));
                    break;
                case "sleep":
                    modes.Add(new PumpMode(
                        "sleep", ModeKind.Sleep, last - 3 * Hour, "Sleep", ExpectedEnd: last + 5 * Hour));
                    break;
                case "pause":
                    Suspend(SuspendWhy.Person, last - 20 * Minute, last + 40 * Minute);
                    modes.Add(new PumpMode(
                        "pause", ModeKind.Pause, last - 20 * Minute, "Pause", ExpectedEnd: last + 40 * Minute));
                    break;
                case "pause-open":
                    Suspend(SuspendWhy.Person, last - 20 * Minute);
                    modes.Add(new PumpMode("pause", ModeKind.Pause, last - 20 * Minute, "Pause"));
                    break;
                case "pause-over":
                    Suspend(SuspendWhy.Person, last - 70 * Minute, last - 10 * Minute);
                    modes.Add(new PumpMode(
                        "pause", ModeKind.Pause, last - 70 * Minute, "Pause", ExpectedEnd: last - 10 * Minute));
                    break;
                case "stopped":
                    Suspend(SuspendWhy.Fault, last - 15 * Minute);
                    modes.Add(new PumpMode("stopped", ModeKind.Stopped, last - 15 * Minute, By: ModeBy.Pump));
                    alarms.Add(new PumpAlarm(AlarmKind.Occlusion, last - 15 * Minute, "occlusion"));
                    break;
                case "bolus-starting":
                    Bolus(new PumpBolus(BolusPhase.Starting, last, 0, 4));
                    break;
                case "bolus":
                    Bolus(new PumpBolus(BolusPhase.Delivering, last, 2.1, 6, Estimated: true));
                    break;
                case "extended":
                    Bolus(new PumpBolus(BolusPhase.Extended, last, 1.5, 4, 2.5, 120, End: last + 80 * Minute));
                    break;
                case "dual":
                    Bolus(new PumpBolus(BolusPhase.Delivering, last, 1.2, 3, 3, 120, End: last + 121 * Minute));
                    break;
                case "bolus-finished":
                    Bolus(new PumpBolus(BolusPhase.Finished, last - 2 * Minute, 6, 6, Ended: BolusEnd.Completed));
                    break;
                case "bolus-cancelled":
                    Bolus(new PumpBolus(BolusPhase.Finished, last - 2 * Minute, 2, 5, Ended: BolusEnd.Cancelled));
                    break;
                case "bolus-uncertain":
                    Bolus(new PumpBolus(
                        BolusPhase.Uncertain, last - 50 * Minute, Programmed: 1.5, Ended: BolusEnd.Uncertain));
                    status = status with { Uncertain = true };
                    break;
                case "meal-less" or "meal-usual" or "meal-more":
                    Bolus(new PumpBolus(
                        BolusPhase.Finished, last - 40 * Minute, 3, 3, Ended: BolusEnd.Completed,
                        Meal: MealSize.FromRawValue(s["meal-".Length..])));
                    break;
                case "signal-lost":
                    alarms.Add(new PumpAlarm(
                        AlarmKind.SensorSignal, last - 75 * Minute, "lost_sensor_signal", last - 55 * Minute));
                    break;
                case "set-new" or "set-due" or "set-late":
                    var life = loop ? 3 : 7;
                    Restart(
                        p => p.Kind is PartKind.Site or PartKind.Insulin,
                        s == "set-new" ? last - 30 * Minute : last - (s == "set-due" ? life : life + 1) * DayS);
                    break;
                case "refill": // a new reservoir without a set change
                    Restart(p => p.Kind == PartKind.Insulin, last - 20 * Minute);
                    break;
                case "insulin-low":
                    status = status with { Insulin = new PumpInsulin(8, last) };
                    alarms.Add(new PumpAlarm(AlarmKind.InsulinLow, last - 5 * Minute, "insulin_low"));
                    break;
                case "insulin-floor":
                    status = status with { Insulin = new PumpInsulin(null, last, AtLeast: 50) };
                    break;
                case "battery-low":
                    status = status with { Battery = new PumpBattery(12, last, Charging: false) };
                    alarms.Add(new PumpAlarm(AlarmKind.BatteryLow, last - 5 * Minute, "battery_low"));
                    break;
                case "charging":
                    status = status with { Battery = new PumpBattery(40, last, Charging: true) };
                    break;
                case "controller-low":
                    status = status with { Controller = new PumpBattery(9, last, Charging: false) };
                    break;
            }
        return new PumpUpdate(
            status with { Alarm = alarms.MaxBy(a => a.T) }, [.. iob], [.. doses], [.. intervals.OrderBy(i => i.Start)],
            [.. modes.OrderBy(m => m.Start)], [.. parts], [.. alarms], loop ? 3 : null, new PumpSpan(first, now));
    }

    /// <summary>The hub's state at <paramref name="now"/> in one line, for a failing test.</summary>
    public static string Describe(PumpState s, long now, PumpParams parameters)
    {
        if (s.Source is not { } source) return "no pump source";
        if (s.Status is not { } status || s.Now(now, parameters) is not { } n) return $"{source.Id}: nothing heard yet";
        var modes = string.Join(",", n.Modes.Select(m => $"{m.Kind.RawValue}({m.Name})"));
        var overrides = string.Join(",", n.Overrides.Select(o => o.Kind.RawValue));
        return string.Create(
            CultureInfo.InvariantCulture,
            $"{source.Id} {source.Model} link={n.Link.RawValue} age={n.AgeS}s "
            + $"automation={status.Automation?.State.RawValue} delivery={status.Delivery?.Kind.RawValue} flow={n.Rate.Flow.RawValue} rate={n.Rate.Uh} usual={n.Usual} "
            + $"full={n.Full} peak={n.Peak} iob={n.Iob?.Units} overrides=[{overrides}] modes=[{modes}] "
            + $"bolus={status.Bolus?.Phase.RawValue} uncertain={status.Uncertain} alarm={n.Alarm?.Kind.RawValue}");
    }
}
#endif
