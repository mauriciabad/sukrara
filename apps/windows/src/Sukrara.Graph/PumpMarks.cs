// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Frozen;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>A treatment-row entry's own look (docs/50 "Treatments"): a bolus the pump hasn't confirmed (the 3-2-1 ball
/// pile, "1.5u?") and a meal announced by size (the level: a plate ring filled a third, two thirds or full, its word as
/// the label). It takes its <c>Kind</c>'s colour, settings and label order.</summary>
public enum MarkLook
{
    Unconfirmed,
    [Raw("meal-less")] MealLess,
    [Raw("meal-usual")] MealUsual,
    [Raw("meal-more")] MealMore,
}

/// <summary><see cref="MarkLook"/>'s ids and rules.</summary>
public static class MarkLooks
{
    public static string Raw(this MarkLook l) => l.RawValue;
    public static MarkLook? Of(string? raw) => MarkLook.FromRawValue(raw);

    /// <summary>The treatment kind it stands beside: insulin for the pile, carbs for a meal.</summary>
    public static string Kind(this MarkLook l) => l == MarkLook.Unconfirmed ? "rapid" : "carbs";

    public static MarkLook Meal(MealSize s) => s switch
    {
        MealSize.Less => MarkLook.MealLess,
        MealSize.Usual => MarkLook.MealUsual,
        _ => MarkLook.MealMore,
    };
}

/// <summary>What the pump puts on the treatment row that isn't a treatment: never counted, never in the last-treatment
/// slot, never quiets an alert (no alert rule reads the pump), no mute line. <c>Units</c>: the pile's amount (null =
/// unknown).</summary>
public sealed record PumpEntry(string Id, long T, MarkLook Look, double? Units = null);

/// <summary>A pump alarm's icon on the treatment row: only what the curve can't show (docs/50 "The chart").</summary>
public enum AlarmIcon
{
    /// <summary>Insulin stopped going in (red octagon).</summary>
    Stopped,
    /// <summary>The sensor's signal lost (radio waves struck through).</summary>
    Signal,
    /// <summary>The automation asks for something: a fingerstick, it left (shield struck through).</summary>
    Automation,
}

public static class AlarmIcons
{
    public static string Raw(this AlarmIcon i) => i.RawValue;
    public static AlarmIcon? Of(string? raw) => AlarmIcon.FromRawValue(raw);

    /// <summary>Which merges into which: the most serious wins.</summary>
    internal static int Rank(this AlarmIcon i) => i switch
    {
        AlarmIcon.Stopped => 2,
        AlarmIcon.Signal => 1,
        _ => 0,
    };

    /// <summary>The icon of an alarm kind; null = none (lows, highs and care are the curve and the badges; a lost link
    /// fills back or shows as automation limited).</summary>
    public static AlarmIcon? Of(AlarmKind k) => k switch
    {
        AlarmKind.DeliveryStopped or AlarmKind.Occlusion or AlarmKind.InsulinEmpty or AlarmKind.BatteryEmpty
            or AlarmKind.SiteDetached or AlarmKind.PodExpired => AlarmIcon.Stopped,
        AlarmKind.SensorSignal => AlarmIcon.Signal,
        AlarmKind.BgRequired or AlarmKind.AutomationExit => AlarmIcon.Automation,
        _ => null,
    };
}

/// <summary>An alarm on the chart: when it was raised, and its icon.</summary>
public readonly record struct ChartAlarm(long T, AlarmIcon Icon);

/// <summary>THE pump's marks on the treatment row (contracts/graph/pump/marks.json): its entries beside the treatments,
/// carbs riding on a bolus, and the alarm icons.</summary>
static class PumpMarks
{
    /// <summary>Carbs this close to a bolus draw no marker of their own: the ▼ stands for both (their label stays).
    /// </summary>
    public const double RideS = 180;
    /// <summary>An alarm icon's size (dp), and the room it keeps from a marker.</summary>
    public const double IconDp = 9;

    /// <summary>The status's entries: its bolus when the pump doesn't know whether it went in, and the meal she
    /// announced with it. Older ones come with the stored bolus details (S4 / I2).</summary>
    public static ValueList<PumpEntry> Entries(PumpStatus st, IReadOnlyList<PumpBolusDetail>? boluses = null)
    {
        List<PumpEntry> entries =
        [
            .. (boluses ?? []).Where(d => d.Unconfirmed).Select(d => new PumpEntry(
                d.Treatment ?? $"pump-bolus-{d.Record}", d.T, MarkLook.Unconfirmed, d.Programmed ?? d.Delivered)),
        ];
        if (st.Bolus is not { } b) return [.. entries];
        if ((b.Phase == BolusPhase.Uncertain || b.Ended == BolusEnd.Uncertain) && entries.All(e => e.T != b.T))
            entries.Add(new PumpEntry($"pump-bolus-{b.T}", b.T, MarkLook.Unconfirmed, b.Programmed ?? b.Delivered));
        if (b.Meal is { } m) entries.Add(new PumpEntry($"pump-meal-{b.T}", b.T, MarkLooks.Meal(m)));
        return [.. entries];
    }

    /// <summary>Every alarm with an icon, oldest first (the status's newest too, once).</summary>
    public static ValueList<ChartAlarm> Alarms(IReadOnlyList<PumpAlarm> alarms, PumpAlarm? status)
    {
        var all = alarms.ToList();
        if (status is { } s && !all.Any(a => a.Kind == s.Kind && a.T == s.T)) all.Add(s);
        return
        [
            .. from a in all
               where AlarmIcons.Of(a.Kind) != null
               select new ChartAlarm(a.T, AlarmIcons.Of(a.Kind)!.Value) into icon
               orderby icon.T, icon.Icon.Rank() descending
               select icon,
        ];
    }

    /// <summary>The treatments with the pump's entries among them (an entry replaces a treatment with its id), and each
    /// entry's look by id.</summary>
    public static (IReadOnlyList<GraphMark> Marks, IReadOnlyDictionary<string, MarkLook> Looks) Marks(
        IReadOnlyList<GraphMark> marks, IReadOnlyList<PumpEntry> entries)
    {
        var looks = new Dictionary<string, MarkLook>();
        if (entries.Count == 0) return (marks, looks);
        foreach (var e in entries) looks.TryAdd(e.Id, e.Look);
        return (
            [
                .. marks.Where(m => !looks.ContainsKey(m.Id)),
                .. entries.Select(e => new GraphMark(e.T, e.Look.Kind(), e.Units ?? 0, Id: e.Id)),
            ],
            looks);
    }

    /// <summary>Whether carbs <paramref name="m"/> ride on a bolus (insulin, a pile too) among
    /// <paramref name="marks"/>: no marker of their own.</summary>
    public static bool Rides(
        GraphMark m, IReadOnlyList<GraphMark> marks, IReadOnlyDictionary<string, MarkLook> looks) =>
        m.K == "carbs" && !looks.ContainsKey(m.Id)
        && marks.Any(x => x.K == "rapid" && Math.Abs(x.T - m.T) <= RideS);

    /// <summary>Where the icons go on a plot <paramref name="left"/>…<paramref name="right"/> (<paramref name="x"/>
    /// places a time): each centred on its time, kept inside the plot; one closer than an icon (+ 1 dp) to the one
    /// before merges into it (the most serious wins); each moved right, clear of the row's markers at
    /// <paramref name="avoid"/>.</summary>
    public static IReadOnlyList<(double X, AlarmIcon Icon)> Place(
        IReadOnlyList<ChartAlarm> alarms, Func<long, double> x, double left, double right, IReadOnlyList<double> avoid,
        double d)
    {
        var s = IconDp * d;
        var placed = new List<(double X, AlarmIcon Icon)>();
        foreach (var a in alarms)
        {
            var px = Math.Min(Math.Max(x(a.T), left + s / 2), right - s / 2);
            if (placed.Count > 0 && placed[^1] is var g && px - g.X < s + 1 * d)
            {
                if (a.Icon.Rank() > g.Icon.Rank()) placed[^1] = (g.X, a.Icon);
                continue;
            }
            for (var i = 0; i < 6; i++)
            {
                var near = avoid.Where(m => Math.Abs(m - px) < s * 1.05 - 0.01 * d).Take(1).ToArray();
                if (near.Length == 0) break;
                px = near[0] + s * 1.05;
            }
            placed.Add((Math.Min(px, right - s / 2), a.Icon));
        }
        return placed;
    }

    /// <summary>Material Symbols Rounded, filled (Apache 2.0; viewBox 0 -960 960 960): <c>report</c> (the octagon),
    /// <c>sensors_off</c>, <c>remove_moderator</c>.</summary>
    public static readonly FrozenDictionary<AlarmIcon, string> Paths = new Dictionary<AlarmIcon, string>
    {
        [AlarmIcon.Stopped] =
            "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm"
            + "0-160q17 0 28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480"
            + "-440ZM363-120q-16 0-30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-1"
            + "1 25.5-17t30.5-6h234q16 0 30.5 6t25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143q-"
            + "11 11-25.5 17t-30.5 6H363Z",
        [AlarmIcon.Signal] =
            "M763-84 325-521q-2 10-3.5 20t-1.5 21q0 23 6 43.5t17 38.5q9 14 8.5 31T339-338q-12 12-29 11.5T284-341q-21"
            + "-29-32.5-65T240-480q0-28 6-54t17-49l-59-59q-21 36-32.5 76.5T160-480q0 56 17 105.5t49 89.5q11 14 11 30.5"
            + "T225-226q-12 12-29 11.5T168-229q-42-52-65-115.5T80-480q0-62 17.5-117T146-700l-63-63q-12-12-12-28.5T83-8"
            + "20q12-12 28.5-12t28.5 12l680 680q12 12 12 28t-12 28q-12 12-28.5 12T763-84Zm27-214q-14-8-18.5-24t2.5-31q"
            + "13-29 19.5-61t6.5-66q0-56-17-105.5T734-675q-11-14-11.5-30.5T734-734q12-12 29.5-11.5T792-731q42 51 65 11"
            + "5t23 136q0 45-9.5 87.5T843-312q-7 14-23 18t-30-4Zm-125-93q-17-4-25.5-17.5T635-439q2-10 3.5-20t1.5-21q0-"
            + "23-6-43.5T617-562q-9-14-8-31t13-29q12-12 28-11.5t26 14.5q21 29 32.5 64.5T720-480q0 15-1.5 30t-5.5 29q-4"
            + " 16-17.5 25t-30.5 5Z",
        [AlarmIcon.Automation] =
            "M800-705v189q0 33-5 65.5T780-386q-4 12-13 20t-20 10q-11 2-22.5-.5T703-369L316-758q-6-6-9-13t-3-15q0-12 "
            + "6.5-22.5T330-824l122-45q14-5 28-5t28 5l240 90q23 9 37.5 29t14.5 45ZM662-186q-33 35-72.5 59T505-88q-6 2-"
            + "12 3t-13 1q-4 0-25-4-135-45-215-166.5T160-516v-172l-76-76q-11-11-11-28t11-28q11-11 28-11t28 11l680 680q"
            + "11 11 11 28t-11 28q-11 11-28 11t-28-11L662-186Z",
    }.ToFrozenDictionary();

    static readonly FrozenDictionary<AlarmIcon, DrawPath> parsed =
        Paths.ToFrozenDictionary(p => p.Key, p => SVGPath.Parse(p.Value));

    /// <summary>The icons placed by <see cref="Place"/>, centred on <paramref name="cy"/>: each cuts a disc out of
    /// what's under it (a marker, the grid), then draws its ink 0.9 of the icon tall: the stop in the low red, the
    /// others in the soft ink.</summary>
    public static void Draw(
        Canvas ctx, IReadOnlyList<(double X, AlarmIcon Icon)> placed, double cy, GraphPalette pal, double d)
    {
        var s = IconDp * d;
        foreach (var (px, icon) in placed)
        {
            ctx.SaveGState();
            ctx.SetBlendMode(BlendMode.DestinationOut);
            ctx.SetFillColor(Color.Hex(0));
            var cut = s * 0.62;
            ctx.FillEllipse(new Rect(px - cut, cy - cut, 2 * cut, 2 * cut));
            ctx.RestoreGState();
            PumpIcons.Fitted(
                ctx, parsed[icon], new Point(px, cy), s * 0.9, icon == AlarmIcon.Stopped ? pal.Low : pal.InkSoft);
        }
    }
}

/// <summary>The treatment row's pump words, English and Spanish: a meal's size (drawn, words.json), what a screen
/// reader says of an unconfirmed bolus and of the alarm icons.</summary>
/// <param name="Unconfirmed">"bolus not confirmed, 1.5 units" (said).</param>
sealed record MarkWords(
    string Less, string Usual, string More, Func<string, string> Unconfirmed, string Stopped, string Signal,
    string Automation)
{
    public string Meal(MealSize s) => s switch
    {
        MealSize.Less => Less,
        MealSize.Usual => Usual,
        _ => More,
    };

    public string Alarm(AlarmIcon i) => i switch
    {
        AlarmIcon.Stopped => Stopped,
        AlarmIcon.Signal => Signal,
        _ => Automation,
    };

    public static readonly MarkWords En = new(
        Less: "less", Usual: "usual", More: "more", Unconfirmed: x => $"bolus not confirmed, {x}",
        Stopped: "pump alarm: insulin stopped", Signal: "pump alarm: sensor signal lost",
        Automation: "pump alarm: automation needs you");

    public static readonly MarkWords Es = new(
        Less: "menos", Usual: "normal", More: "más", Unconfirmed: x => $"bolo sin confirmar, {x}",
        Stopped: "alarma de la bomba: insulina parada", Signal: "alarma de la bomba: señal del sensor perdida",
        Automation: "alarma de la bomba: la automatización te necesita");
}

static class MarkCardWords
{
    extension(CardWords w)
    {
        /// <summary>The treatment row's pump words in this language.</summary>
        public MarkWords Marks => w.Language == "es" ? MarkWords.Es : MarkWords.En;
    }
}
