// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>The made-up pump day for pictures (synthetic only; the Mac's and Android's PumpDayScene the same): a
/// dose-only 780G-like pump, now = the day's 19:00; auto basal held when glucose 25 min ahead is under 100, the set
/// changed at 12:30 (delivery off 12:26-12:34), a Temp Target 150 16:00-17:45 with a pause 16:40-17:15, meals with
/// boluses at 08:05, 13:55 and 18:52.</summary>
static class PumpDayScene
{
    public const long Now = 1_761_591_600; // 2025-10-27 19:00 UTC
    const long Midnight = Now - 19 * 3600;

    /// <summary>What a pump that sends only its doses can say.</summary>
    public static readonly PumpCaps DoseOnly = new(
        LiveRate: false, SeparatesAutoBoluses: true, SendsIob: true, SendsMinus: false, SendsMax: false,
        LiveBolus: false);

    static long Hm(long h, long m = 0) => h * 3600 + m * 60;

    static double Gl(double s)
    {
        var t = s / 60;
        double B(long c, double w, double a) => a * Math.Exp(-Math.Pow((t - c / 60.0) / w, 2));
        return 112 + B(Hm(9, 5), 40, 82) + B(Hm(9, 50), 30, 20) - B(Hm(11, 30), 22, 46) + B(Hm(14, 55), 45, 92)
            + B(Hm(16), 30, 18) - B(Hm(18, 10), 35, 14) + 3 * Math.Sin(t / 7) + 2 * Math.Sin(t / 13);
    }

    /// <summary>The share of a dose still active <paramref name="m"/> minutes after it.</summary>
    static double Frac(double m, double td, double tp)
    {
        if (m <= 0) return 1;
        if (m >= td) return 0;
        double tau = tp * (1 - tp / td) / (1 - 2 * tp / td), a = 2 * tau / td;
        var s = 1 / (1 - a + (1 + a) * Math.Exp(-td / tau));
        return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * Math.Exp(-m / tau) + 1);
    }

    static double Round(double x, double step) => Num.Rounded(x / step) * step;

    public static ValueList<GraphReading> Readings() =>
    [
        .. Enumerable.Range(0, 19 * 12 + 1).Select(i => Midnight + i * 300L)
            .Select(t => new GraphReading(t, Num.Rounded(Gl(t - Midnight)), t == Now ? 0.4 : null)),
    ];

    static readonly (long T, double Units)[] meals =
        [(Midnight + Hm(8, 5), 5.2), (Midnight + Hm(13, 55), 6.5), (Midnight + Hm(18, 52), 6.0)];

    /// <summary>The day's meal boluses as she logged them: the ▼ marks.</summary>
    public static ValueList<GraphMark> Marks() =>
        [.. meals.Select(m => new GraphMark(m.T, "rapid", m.Units, Id: $"b{m.T - Midnight}"))];

    public static PumpState State(params string[] states)
    {
        var doses = new List<AutoDose>();
        var deliveries = new List<(long T, double Units)>(meals);
        const long first = Midnight - 3 * 3600;
        for (var t = first; t <= Now; t += 300)
        {
            var s = t - Midnight;
            var p = Gl(s + 25 * 60);
            var off = s >= Hm(16, 40) && s < Hm(17, 15) || s >= Hm(12, 26) && s < Hm(12, 34);
            var target = s >= Hm(16) && s < Hm(17, 45);
            var since = meals.Where(m => m.T <= t).Select(m => (t - m.T) / 60).DefaultIfEmpty(999).Min();
            var r = off || p < 100 ? 0 : Math.Min(Math.Max(0.45 + (p - 120) * 0.006, 0.3), 0.9) * (target ? 0.6 : 1);
            var u = Round(r / 12, 0.025);
            if (u > 0) doses.Add(new AutoDose(t, u, false));
            var a = Round(since < 30 || off || target ? 0 : Math.Min(Math.Max((p - 150) * 0.0065, 0), 0.45), 0.025);
            if (a >= 0.05) doses.Add(new AutoDose(t, a, true));
            deliveries.Add((t, u + (a >= 0.05 ? a : 0)));
        }
        List<DeliveryInterval> intervals =
        [
            Suspended(Midnight + Hm(12, 26), end: Midnight + Hm(12, 34)),
            Suspended(Midnight + Hm(16, 40), end: Midnight + Hm(17, 15)),
        ];
        List<PumpMode> modes =
        [
            new("less", ModeKind.Less, Midnight + Hm(16), "Temp Target", 150, ExpectedEnd: Midnight + Hm(17, 45),
                End: Midnight + Hm(17, 45)),
            new("pause", ModeKind.Pause, Midnight + Hm(16, 40), "Pause", End: Midnight + Hm(17, 15)),
        ];
        var status = new PumpStatus(
            Now, Automation: new PumpAutomation(Automation.Automatic, Now, "SmartGuard", first),
            Delivery: new PumpDeliveryNow(DeliveryKind.Automated, T: Now));
        foreach (var s in states)
        {
            switch (s)
            {
                case "holding":
                    Quiet(25);
                    break;
                case "pause":
                    Quiet(20);
                    intervals.Add(Suspended(Ago(20), expected: Ago(-40)));
                    modes.Add(new PumpMode("p", ModeKind.Pause, Start: Ago(20), ExpectedEnd: Ago(-40)));
                    break;
                case "stopped":
                    Quiet(15);
                    intervals.Add(Suspended(Ago(15), why: SuspendWhy.Fault));
                    modes.Add(new PumpMode("s", ModeKind.Stopped, Start: Ago(15), By: ModeBy.Pump));
                    break;
                case "over":
                    Quiet(40);
                    intervals.Add(Suspended(Ago(40), expected: Ago(15)));
                    modes.Add(new PumpMode("o", ModeKind.Pause, Start: Ago(40), ExpectedEnd: Ago(15)));
                    break;
                case "less":
                    modes.Add(new PumpMode("l", ModeKind.Less, Start: Ago(30), ExpectedEnd: Ago(-90)));
                    break;
                case "more":
                    modes.Add(new PumpMode("m", ModeKind.More, Percent: 135, Start: Ago(40), ExpectedEnd: Ago(-50)));
                    break;
                case "limited":
                    status = status with { Automation = new(Automation.Limited, Now, "Safe Basal", Ago(40)) };
                    modes.Add(new PumpMode("lim", ModeKind.Limited, Start: Ago(40), By: ModeBy.Pump));
                    break;
                case "temp":
                    Quiet(60);
                    status = status with { Automation = new(Automation.Manual, Now, "Manual", Ago(60)) };
                    modes.Add(new PumpMode("t", ModeKind.Manual, Percent: 50, Start: Ago(25), ExpectedEnd: Ago(-20)));
                    break;
                case "sleep":
                    modes.Add(new PumpMode("z", ModeKind.Sleep, Start: Ago(180), ExpectedEnd: Ago(-300)));
                    break;
                case "extended":
                    status = status with
                    {
                        Bolus = new PumpBolus(
                            BolusPhase.Extended, Now, 3, 6, ExtUnits: 3, ExtMinutes: 120, End: Ago(-62)),
                    };
                    break;
            }
        }
        var iob = new List<IobPoint>();
        for (var t = first; t <= Now; t += 300)
        {
            var sum = deliveries.Where(x => x.T <= t).OrderBy(x => x.T)
                .Sum(x => x.Units * Frac((t - x.T) / 60.0, 150, 45));
            iob.Add(new IobPoint(t, Round(sum, 0.01)));
        }
        return new PumpState
        {
            Status = status with { Iob = new PumpIob(iob[^1].Units, IobCounts.Bolus, Now) },
            Iob = [.. iob],
            Doses = [.. doses],
            Slots = PumpRate.Slots(doses),
            Intervals = [.. intervals.OrderBy(i => i.Start)],
            Modes = [.. modes.OrderBy(m => m.Start)],
        };

        static long Ago(long minutes) => Now - minutes * 60;
        void Quiet(long minutes) => doses.RemoveAll(x => x.T > Ago(minutes));
        static DeliveryInterval Suspended(
            long start, long? end = null, long? expected = null, SuspendWhy why = SuspendWhy.Person) =>
            new(DeliveryKind.Suspended, start, end, expected, Why: why);
    }

    /// <summary>The card's pump input for <paramref name="states"/>; "marks" adds the treatment row's pump marks
    /// (docs/54 G5): a bolus the pump hasn't confirmed at 18:10 (1.5u), a meal announced as usual at 16:30, the
    /// sensor's signal lost at 16:05, the pump stopped at 17:20 and a fingerstick asked at 18:35.</summary>
    public static PumpCard Card(params string[] states)
    {
        var s = State(states);
        var chart = PumpFloor.Chart(s, Now);
        if (states.Contains("marks"))
            chart = chart with
            {
                Entries =
                [
                    new PumpEntry("u", Now - 50 * 60, MarkLook.Unconfirmed, 1.5),
                    new PumpEntry("m", Now - 150 * 60, MarkLook.MealUsual),
                ],
                Alarms =
                [
                    new ChartAlarm(Now - 175 * 60, AlarmIcon.Signal), new ChartAlarm(Now - 100 * 60, AlarmIcon.Stopped),
                    new ChartAlarm(Now - 25 * 60, AlarmIcon.Automation),
                ],
            };
        return new PumpCard { T = Now, Iob = s.Status!.Iob!.Units, Rate = 0.57, Usual = 0.57, Chart = chart };
    }

    /// <summary>The 13:55 meal's carbs with its bolus (they ride on its ▼) and a snack alone at 15:20 (its own dot).
    /// </summary>
    public static ValueList<GraphMark> Carbs() =>
    [
        new(Midnight + Hm(13, 55), "carbs", 60, Id: $"c{Hm(13, 55)}"),
        new(Midnight + Hm(15, 20), "carbs", 15, Id: $"c{Hm(15, 20)}"),
    ];
}
