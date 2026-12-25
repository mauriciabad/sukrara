// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>A stretch of the floor line (docs/50 "The chart"): only what isn't normal, each with its icon.
/// <see cref="Stopped"/> is also a pause that ran past its set end; <see cref="Flowing"/> is drawn only when
/// <i>Insulin flowing</i> is on (off by default).</summary>
public enum FloorKind { Flowing, Holding, Paused, Stopped, Limited, Manual, More, Less, Sleep }

/// <summary><see cref="FloorKind"/> as stored.</summary>
public static class FloorKinds
{
    public static string Raw(this FloorKind k) => k.RawValue;
    public static FloorKind? Of(string? raw) => FloorKind.FromRawValue(raw);
}

/// <summary>One segment of the floor line, <c>Start</c>…<c>End</c> epoch s. <c>Icon</c> = the state first shows here
/// (not a mode resuming after a pause inside it): its icon goes at its start. <c>Percent</c> = a manual temp basal's
/// share of the scheduled basal.</summary>
public readonly record struct FloorSegment(FloorKind Kind, long Start, long End, bool Icon, int? Percent = null);

/// <summary>An extended bolus's slow part: from its ▼ to the slow part's end (its set end while it runs, else where it
/// ended).</summary>
public readonly record struct ExtendedSpan(long Start, long End, bool Running);

/// <summary>One state's own time, <c>Start</c>…<c>End</c> epoch s: states overlap (a pause inside sport); the mode
/// bands pick one by rank (<see cref="PumpBands.Resolve"/>).</summary>
public readonly record struct StateSpan(FloorKind Kind, long Start, long End);

/// <summary>What the chart draws of the pump (docs/54 G3, G4, G5): the pump's own active insulin as stored (a gap stays
/// a gap), the floor line's segments, the extended boluses' stretches, every state's own spans (the mode bands), its
/// entries on the treatment row (an unconfirmed bolus, an announced meal) and the alarms with an icon there, decided
/// once from the hub's state (<see cref="PumpFloor.Chart"/>).</summary>
public sealed record PumpChart
{
    public ValueList<IobPoint> Iob { get; init; } = [];
    public ValueList<FloorSegment> Floor { get; init; } = [];
    public ValueList<ExtendedSpan> Extended { get; init; } = [];
    public ValueList<StateSpan> States { get; init; } = [];
    public ValueList<PumpEntry> Entries { get; init; } = [];
    public ValueList<ChartAlarm> Alarms { get; init; } = [];
}

/// <summary>THE floor line (contracts/graph/pump/floor.json): the hub's intervals, modes, automatic doses and status →
/// segments, and their layout on a plot.</summary>
public static class PumpFloor
{
    /// <summary>The pump holds basal back only from this long on (three whole empty 5-min slots:
    /// <c>PumpRate.HoldS</c>).</summary>
    internal const long HoldS = PumpRate.HoldS;

    public static PumpChart Chart(PumpState state, long now)
    {
        if (state.Status is not { } st)
            return new PumpChart { Iob = state.Iob, Alarms = PumpMarks.Alarms(state.Alarms, null) };
        var (floor, states) = Decide(st, state.Slots, state.Intervals, state.Modes, state.Iob, now);
        return new PumpChart
        {
            Iob = state.Iob,
            Floor = floor,
            Extended = Extended(st.Bolus, now, state.Boluses),
            States = states,
            Entries = PumpMarks.Entries(st, state.Boluses),
            Alarms = PumpMarks.Alarms(state.Alarms, st.Alarm),
        };
    }

    /// <summary>The extended boluses' slow parts: the status's (running, or finished with its slow part) and the older
    /// ones its stored bolus details say (from the bolus's time over its minutes; one at the status's bolus time is the
    /// status's).</summary>
    internal static ValueList<ExtendedSpan> Extended(
        PumpBolus? b, long now, IReadOnlyList<PumpBolusDetail>? boluses = null)
    {
        var stored = (boluses ?? []).Where(d => d.ExtMinutes > 0 && d.ExtUnits > 0 && d.T != b?.T).Select(d =>
        {
            var end = d.T + d.ExtMinutes!.Value * 60L;
            return new ExtendedSpan(d.T, end, d.Ended == null && end > now);
        });
        return [.. stored.Concat(Status(b, now)).OrderBy(s => s.Start)];
    }

    static ExtendedSpan[] Status(PumpBolus? b, long now)
    {
        if (b is not { ExtMinutes: > 0 and var min, End: { } end }) return [];
        var start = end - min * 60L;
        return b.Phase switch
        {
            BolusPhase.Extended => [new ExtendedSpan(start, end, end > now)],
            BolusPhase.Finished => [new ExtendedSpan(start, Math.Max(start, Math.Min(end, b.T)), false)],
            _ => [],
        };
    }

    /// <summary>What decides one piece of time: its kind, the start of the state behind it, a manual temp's percent.
    /// </summary>
    readonly record struct Piece(FloorKind? Kind, long Origin, int? Percent = null, bool Inferred = false);

    readonly record struct Run(long A, long B, Piece P);

    /// <summary>The floor line's segments, oldest first, from the first data to <paramref name="now"/> (the order:
    /// stopped, a pause past its set end, paused, limited, manual, more, less, sleep, holding from <see cref="HoldS"/>,
    /// flowing where data is known; nothing where nothing is known).</summary>
    internal static ValueList<FloorSegment> Segments(
        PumpStatus status, IReadOnlyList<AutoSlot> slots, IReadOnlyList<DeliveryInterval> intervals,
        IReadOnlyList<PumpMode> modes, IReadOnlyList<IobPoint> iob, long now) =>
        Decide(status, slots, intervals, modes, iob, now).Floor;

    /// <summary>The floor line's segments (<see cref="Segments"/>) and every state's own spans
    /// (contracts/graph/pump/bands.json "states"): a piece of time lists each state running in it, in the floor's
    /// order; the floor takes the first, the bands every one (holding only where the floor shows it: 15 min and more,
    /// nothing else running).</summary>
    internal static (ValueList<FloorSegment> Floor, ValueList<StateSpan> States) Decide(
        PumpStatus status, IReadOnlyList<AutoSlot> slots, IReadOnlyList<DeliveryInterval> intervals,
        IReadOnlyList<PumpMode> modes, IReadOnlyList<IobPoint> iob, long now)
    {
        long[] times =
        [
            .. iob.Select(p => p.T), .. slots.Select(s => s.Start), .. intervals.Select(i => i.Start),
            .. modes.Select(m => m.Start),
        ];
        if (times.Length == 0) return ([], []);
        var oldest = times.Min();
        if (oldest >= now) return ([], []);
        // at most what the hub keeps: a state that began long ago and never ended (a source's wrong clock, an end that
        // never came) would otherwise cost a piece per 5 minutes since then, at every start (#315)
        var first = Math.Max(oldest, now - PumpFeed.KeepS);
        var last = Math.Max(first, Math.Min(now, status.T));
        var auto = status.Automation;
        SortedSet<long> cuts = [first, now, last];
        for (var s = PumpRate.SlotOf(first) + PumpRate.SlotS; s < now; s += PumpRate.SlotS) cuts.Add(s);
        void Cut(long? t)
        {
            if (t is { } x && x > first && x < now) cuts.Add(x);
        }
        foreach (var m in modes)
        {
            Cut(m.Start);
            Cut(m.End);
            Cut(m.ExpectedEnd);
        }
        foreach (var i in intervals)
        {
            Cut(i.Start);
            Cut(i.End);
            Cut(i.ExpectedEnd);
        }
        Cut(auto?.Since);
        var bySlot = new Dictionary<long, AutoSlot>();
        foreach (var sl in slots) bySlot[sl.Start] = sl;
        var iobSlots = iob.Select(p => PumpRate.SlotOf(p.T)).ToHashSet();
        var ivs = intervals.OrderBy(i => i.Start).ToArray();
        var next = 0;
        var active = new List<DeliveryInterval>();
        var seenInsulin = false;
        var pieces = new List<Run>();
        var spans = new Dictionary<FloorKind, List<StateSpan>>();
        long[] at = [.. cuts];
        for (var i = 0; i + 1 < at.Length; i++)
        {
            long a = at[i], b = at[i + 1];
            // the middle, doubled to stay whole
            var m2 = a + b;
            while (next < ivs.Length && 2 * ivs[next].Start <= m2) active.Add(ivs[next++]);
            active.RemoveAll(x => 2 * (x.End ?? now) <= m2);
            var running = modes.Where(m => 2 * m.Start <= m2 && 2 * ModeEnd(m, now) > m2).ToArray();
            var slot = PumpRate.SlotOf(m2 / 2);
            var counted = bySlot.TryGetValue(slot, out var dose);
            var insulin = counted && dose!.Units > 0
                || active.Any(x => x.Kind != DeliveryKind.Suspended && (x.Rate ?? 0) > 0);
            var known = 2 * last > m2
                && (iobSlots.Contains(slot) || counted
                    || active.Any(x => x.Rate != null || x.Kind == DeliveryKind.Suspended));
            var all = Classify(m2, running, active, auto, insulin, known, seenInsulin);
            if (insulin && known) seenInsulin = true;
            pieces.Add(new Run(a, b, all[0]));
            foreach (var k in all.Select(p => p.Kind).OfType<FloorKind>().Distinct())
            {
                if (k is FloorKind.Holding or FloorKind.Flowing) continue;
                if (!spans.TryGetValue(k, out var own)) spans[k] = own = [];
                if (own.Count > 0 && own[^1].End == a) own[^1] = own[^1] with { End = b };
                else own.Add(new StateSpan(k, a, b));
            }
        }
        // merge, then the holding rule: a hold shorter than HoldS is insulin flowing
        var segs = Merge(pieces);
        var runs = HoldRuns(segs);
        segs = Merge([
            .. segs.Select((r, i) => r.P.Kind == FloorKind.Holding && runs[i] < HoldS
                ? r with { P = r.P with { Kind = FloorKind.Flowing } } : r),
        ]);
        // each state wears its icon once, where it first shows: not where it resumes after a pause inside it, nor on a
        // new percent of the same manual stretch; a state that began hidden under another shows it where it appears
        var floor = new List<FloorSegment>();
        var shown = new HashSet<(FloorKind, long)>();
        for (var i = 0; i < segs.Count; i++)
        {
            var r = segs[i];
            if (r.P.Kind is not { } kind) continue;
            var resumes = i > 0 && segs[i - 1].B == r.A && segs[i - 1].P.Kind == kind;
            var icon = kind != FloorKind.Flowing && !resumes && shown.Add((kind, r.P.Origin));
            floor.Add(new FloorSegment(kind, r.A, r.B, icon, r.P.Percent));
        }
        var holds = floor.Where(s => s.Kind == FloorKind.Holding)
            .Select(s => new StateSpan(FloorKind.Holding, s.Start, s.End)).ToList();
        return (
            [.. floor],
            [.. PumpBands.Rank.SelectMany(k => k == FloorKind.Holding ? holds : spans.GetValueOrDefault(k) ?? [])]);
    }

    /// <summary>A mode runs until its end; a non-pause mode also stops at its set end; a running one until
    /// <paramref name="now"/>.</summary>
    static long ModeEnd(PumpMode m, long now) => m.End ?? (m.Kind != ModeKind.Pause ? m.ExpectedEnd : null) ?? now;

    /// <summary>Every state running at <paramref name="m2"/> (doubled), in the floor's order: its first is the floor
    /// line's piece.</summary>
    static List<Piece> Classify(
        long m2, PumpMode[] modes, List<DeliveryInterval> ivs, PumpAutomation? auto, bool insulin, bool known,
        bool seenInsulin)
    {
        PumpMode? Mode(ModeKind k) => modes.FirstOrDefault(m => m.Kind == k);
        DeliveryInterval? Suspended(params SuspendWhy?[] why) =>
            ivs.FirstOrDefault(i => i.Kind == DeliveryKind.Suspended && why.Contains(i.Why));
        long? Over(long? expected) => expected is { } e && 2 * e <= m2 ? e : null;
        static int? Pct(double? v) => v is { } x ? Num.Int(x) : null;
        var pieces = new List<Piece>();
        if (Mode(ModeKind.Stopped) is { } stop) pieces.Add(new Piece(FloorKind.Stopped, stop.Start));
        if (Suspended(SuspendWhy.Fault) is { } fault) pieces.Add(new Piece(FloorKind.Stopped, fault.Start));
        var pause = Mode(ModeKind.Pause);
        var byHer = Suspended(SuspendWhy.Person, null);
        long? pauseOver = Over(pause?.ExpectedEnd), byHerOver = Over(byHer?.ExpectedEnd);
        if (pauseOver is { } e1) pieces.Add(new Piece(FloorKind.Stopped, e1));
        if (byHerOver is { } e2) pieces.Add(new Piece(FloorKind.Stopped, e2));
        if (pause != null && pauseOver == null) pieces.Add(new Piece(FloorKind.Paused, pause.Start));
        if (byHer != null && byHerOver == null) pieces.Add(new Piece(FloorKind.Paused, byHer.Start));
        // the automation's state now, where it had begun
        var state = auto?.Since is { } since && 2 * since <= m2 ? auto.State : (Automation?)null;
        if (Mode(ModeKind.Limited) is { } limited) pieces.Add(new Piece(FloorKind.Limited, limited.Start));
        if (state == Automation.Limited) pieces.Add(new Piece(FloorKind.Limited, auto!.Since!.Value));
        var temp = ivs.FirstOrDefault(i => i.Kind == DeliveryKind.Temp && i.Percent != null);
        if (Mode(ModeKind.Manual) is { } manual)
            pieces.Add(new Piece(FloorKind.Manual, manual.Start, Pct(manual.Percent ?? temp?.Percent)));
        if (state is Automation.Manual or Automation.Off)
            pieces.Add(new Piece(FloorKind.Manual, auto!.Since!.Value, Pct(temp?.Percent)));
        if (Mode(ModeKind.More) is { } more) pieces.Add(new Piece(FloorKind.More, more.Start));
        if (Mode(ModeKind.Less) is { } less) pieces.Add(new Piece(FloorKind.Less, less.Start));
        if (Mode(ModeKind.Sleep) is { } sleep) pieces.Add(new Piece(FloorKind.Sleep, sleep.Start));
        if (Suspended(SuspendWhy.Low, SuspendWhy.Controller) is { } held)
            pieces.Add(new Piece(FloorKind.Holding, held.Start));
        // automatic at this time: the state now since it began, else (before it) assumed automatic
        var automatic = auto?.State == Automation.Automatic || auto?.Since is { } began && 2 * began > m2;
        if (known && !insulin && automatic && seenInsulin)
            pieces.Add(new Piece(FloorKind.Holding, 0, Inferred: true));
        pieces.Add(new Piece(known ? FloorKind.Flowing : null, 0));
        return pieces;
    }

    static List<Run> Merge(List<Run> pieces)
    {
        var merged = new List<Run>();
        foreach (var r in pieces)
        {
            if (merged.Count > 0 && merged[^1] is var l && l.B == r.A && l.P.Kind == r.P.Kind
                && l.P.Percent == r.P.Percent
                && (l.P.Origin == r.P.Origin || r.P.Kind is FloorKind.Holding or FloorKind.Flowing or null))
                merged[^1] = l with { B = r.B };
            // a hold the pump didn't state starts where the run starts
            else merged.Add(r.P.Inferred ? r with { P = r.P with { Origin = r.A } } : r);
        }
        return merged;
    }

    /// <summary>For each segment, the length of the run of holding segments it is in.</summary>
    static long[] HoldRuns(List<Run> segs)
    {
        var lengths = new long[segs.Count];
        for (var i = 0; i < segs.Count; i++)
        {
            if (segs[i].P.Kind != FloorKind.Holding) continue;
            var j = i;
            while (j + 1 < segs.Count && segs[j + 1].P.Kind == FloorKind.Holding && segs[j + 1].A == segs[j].B) j++;
            for (var k = i; k <= j; k++) lengths[k] = segs[j].B - segs[i].A;
            i = j;
        }
        return lengths;
    }

    // MARK: layout

    /// <summary>The icon's slot (dp): its box is this square, sitting on the line.</summary>
    internal const double IconDp = 10;
    /// <summary>The line's thickness (dp).</summary>
    internal const double ThickDp = 2.5;

    /// <summary>A drawn segment: <c>A</c>…<c>B</c> pt, its icon's left edge (null = none).</summary>
    internal readonly record struct Drawn(
        FloorKind Kind, double A, double B, int? Percent = null, double? IconX = null);

    /// <summary>A drawn extended stretch: <c>A</c>…<c>B</c> pt; <c>Running</c> = a chevron at <c>B</c>, else a tick.
    /// </summary>
    internal readonly record struct Stretch(double A, double B, bool Running);

    /// <summary>The segments of the window <paramref name="from"/>…<paramref name="end"/> on a plot
    /// <paramref name="left"/>…<paramref name="right"/>: clipped to the plot, a pause or stop at least 2.5 dp wide,
    /// each icon at its start or pushed right past the one before (never past its own end); a segment cut by the
    /// window's start shows its icon there. Insulin flowing isn't drawn.</summary>
    internal static IReadOnlyList<Drawn> Layout(
        IEnumerable<FloorSegment> segs, long from, long end, double left, double right, double d)
    {
        double span = Math.Max(1, end - from);
        double X(long t) => left + (t - from) / span * (right - left);
        var gh = IconDp * d;
        var lastEnd = double.NegativeInfinity;
        var drawn = new List<Drawn>();
        foreach (var s in segs)
        {
            if (s.End <= from || s.Start >= end || s.Kind == FloorKind.Flowing || X(s.End) <= left + 0.5 * d) continue;
            double a = Math.Max(left, X(s.Start)), b = Math.Min(right, X(s.End));
            if (s.Kind is FloorKind.Paused or FloorKind.Stopped && b - a < 2.5 * d)
            {
                var m = (a + b) / 2;
                a = Math.Max(left, m - 1.25 * d);
                b = Math.Min(right, m + 1.25 * d);
            }
            double? iconX = null;
            if (s.Icon || s.Start < from)
            {
                var gx = a - gh * 0.1;
                if (gx < lastEnd + 1 * d) gx = lastEnd + 1 * d;
                if (gx < b)
                {
                    iconX = gx;
                    lastEnd = gx + gh;
                }
            }
            drawn.Add(new Drawn(s.Kind, a, b, s.Percent, iconX));
        }
        return drawn;
    }

    /// <summary>The extended stretches of the window: from the ▼ to the plot's edge while it runs past the window, else
    /// its end.</summary>
    internal static IReadOnlyList<Stretch> Stretches(
        IEnumerable<ExtendedSpan> spans, long from, long end, double left, double right, double d)
    {
        double span = Math.Max(1, end - from);
        double X(long t) => left + (t - from) / span * (right - left);
        var stretches = new List<Stretch>();
        foreach (var e in spans.Where(e => e.End > from && e.Start < end))
        {
            var running = e.Running && e.End > end;
            double a = Math.Max(left, X(e.Start)), b = running ? right : Math.Min(right, X(e.End));
            if (b - a > 1 * d) stretches.Add(new Stretch(a, b, running));
        }
        return stretches;
    }
}
