// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

// THE pump hub's rules (contracts/pump/README.md "The hub"; cases/hub.json): what each attached source said (PumpFeed),
// which one is read (PumpPick), how fresh it is (PumpFresh) and what the renderer reads (PumpState, PumpNow). The app's
// model runs them.

/// <summary>Pump freshness, by the source's own cadence and delay: struck apart from glucose (its own time).</summary>
public static class PumpFresh
{
    /// <summary>Never old before 5 min (glucose's floor).</summary>
    public const long FloorS = 300;
    /// <summary>A status on time never turns old before the next arrives (glucose's margin, contracts/graph/freshness).
    /// </summary>
    public const long MarginS = 60;
    /// <summary>Lost from 1 h (Nightscout's urgent "Last Clock"), or twice the old step for a slow source.</summary>
    public const long LostS = 3600;

    public static long StaleAfterS(long everyS, long delayS) => Math.Max(FloorS, everyS + delayS + MarginS);
    public static long LostAfterS(long staleS) => Math.Max(LostS, 2 * staleS);

    /// <summary>The link of a status last heard at <paramref name="t"/>: fresh, old from <see cref="StaleAfterS"/>,
    /// lost from <see cref="LostAfterS"/>.</summary>
    public static PumpLink Link(long now, long t, PumpSourceInfo info)
    {
        var stale = StaleAfterS(info.EveryS, info.DelayS);
        var age = now - t;
        return age >= LostAfterS(stale) ? PumpLink.Lost : age >= stale ? PumpLink.Old : PumpLink.Fresh;
    }
}

/// <summary>Everything one source said, kept for <see cref="KeepS"/>, only what its <see cref="PumpCaps"/> can
/// say.</summary>
public sealed record PumpFeed(PumpSourceInfo Info, PumpStatus? Status = null)
{
    /// <summary>15 days: her typical peak looks 14 days back, her usual 7.</summary>
    public const long KeepS = 15 * 86_400;

    public ValueList<IobPoint> Iob { get; init; } = [];
    public ValueList<AutoDose> Doses { get; init; } = [];
    public ValueList<DeliveryInterval> Intervals { get; init; } = [];
    public ValueList<PumpMode> Modes { get; init; } = [];
    public ValueList<PumpPart> Parts { get; init; } = [];
    public ValueList<PumpAlarm> Alarms { get; init; } = [];
    public double? MaxBasal { get; init; }
    public ValueList<PumpBolusDetail> Boluses { get; init; } = [];

    /// <summary><paramref name="u"/> merged in (its keys replace, <c>Covers</c> clears its span first), older than
    /// <see cref="KeepS"/> dropped.</summary>
    public PumpFeed Apply(PumpUpdate u, long now) => Merge(Accept(u)).Window(now);

    /// <summary><paramref name="u"/> as this source can say it (<see cref="PumpCaps"/>): what the hub merges and the
    /// stores keep (contracts/pump/README.md "The stores"). Accepting an accepted update changes nothing.</summary>
    public PumpUpdate Accept(PumpUpdate u) => u with
    {
        Status = u.Status == null ? null : Said(u.Status),
        Iob = Info.Caps.SendsIob ? [.. u.Iob.Select(p => p with { Units = Minus(p.Units) })] : [],
        // two doses of one kind at one time in a batch are one (a source without the split: basal and bolus add up)
        Doses =
        [
            .. u.Doses.Select(Said).OfType<AutoDose>().GroupBy(d => (d.T, d.Bolus))
                .Select(g => new AutoDose(g.Key.T, g.Sum(d => d.Units), g.Key.Bolus)),
        ],
        Intervals = [.. u.Intervals.Select(Said)],
        MaxBasal = Info.Caps.SendsMax ? u.MaxBasal : null,
    };

    /// <summary>Accepted <paramref name="u"/> merged in with no age limit (the stores keep everything, as readings):
    /// its keys replace, its <c>Covers</c> clears the span's doses, intervals and bolus details it lacks first
    /// (<see cref="PumpSpan"/>); an imported history's, everything there (its report lists all of it, so importing
    /// again leaves no row placed at another time).</summary>
    public PumpFeed Merge(PumpUpdate u)
    {
        bool Out(long t) => u.Covers is not { } c || t < c.From || t > c.To;
        bool Stays(long t) => Info.Rank != PumpRank.Imported || Out(t);
        return this with
        {
            Status = u.Status ?? Status,
            Iob = Upsert(Iob.Where(p => Stays(p.T)), u.Iob, p => p.T, p => p.T),
            Doses = Upsert(Doses.Where(d => Out(d.T)), u.Doses, d => (d.T, d.Bolus), d => d.T),
            Intervals = Upsert(Intervals.Where(i => Out(i.Start)), u.Intervals, i => i.Start, i => i.Start),
            Modes = Upsert(Modes.Where(m => Stays(m.Start)), u.Modes, m => m.Id, m => m.Start),
            Parts = Upsert(Parts.Where(p => Stays(p.Start)), u.Parts, p => (p.Kind, p.Start), p => p.Start),
            Alarms = Upsert(Alarms.Where(a => Stays(a.T)), u.Alarms, a => (a.Kind, a.T), a => a.T),
            MaxBasal = Info.Caps.SendsMax ? u.MaxBasal ?? MaxBasal : null,
            Boluses = Upsert(Boluses.Where(b => Out(b.T)), u.Boluses, b => b.Record, b => b.T),
        };
    }

    /// <summary>What the hub keeps at <paramref name="now"/>: <see cref="KeepS"/> of rows, intervals, modes and alarms
    /// still running or ending inside it, each part kind's newest session.</summary>
    public PumpFeed Window(long now)
    {
        var from = now - KeepS;
        return this with
        {
            Iob = [.. Iob.Where(p => p.T >= from)],
            Doses = [.. Doses.Where(d => d.T >= from)],
            Intervals = [.. Intervals.Where(i => (i.End ?? now) >= from)],
            Modes = [.. Modes.Where(m => (m.End ?? now) >= from)],
            Parts = KeepParts(Parts, from),
            Alarms = [.. Alarms.Where(a => (a.Cleared ?? now) >= from)],
            Boluses = [.. Boluses.Where(b => b.T >= from)],
        };
    }

    /// <summary>This feed as one update: the stores' replay, which <see cref="Apply"/> turns back into the same feed.
    /// </summary>
    public PumpUpdate ToUpdate() =>
        new(Status, Iob, Doses, Intervals, Modes, Parts, Alarms, MaxBasal, Boluses: Boluses);

    /// <summary>No minus unless the source sends one.</summary>
    double Minus(double units) => Info.Caps.SendsMinus ? units : Math.Max(0, units);

    PumpStatus Said(PumpStatus s)
    {
        var caps = Info.Caps;
        return s with
        {
            Delivery = caps.LiveRate || s.Delivery == null ? s.Delivery : s.Delivery with { Rate = null },
            Iob = caps.SendsIob && s.Iob is { } iob ? iob with { Units = Minus(iob.Units) } : null,
            Bolus = !caps.LiveBolus && s.Bolus?.Phase is BolusPhase.Starting or BolusPhase.Delivering or BolusPhase.Extended
                ? null : s.Bolus,
        };
    }

    /// <summary>A rate source's auto basal is in its rates, never also in slots; without the split every dose is basal.
    /// </summary>
    AutoDose? Said(AutoDose d)
    {
        var bolus = d.Bolus && Info.Caps.SeparatesAutoBoluses;
        return Info.Caps.LiveRate && !bolus ? null : d with { Bolus = bolus };
    }

    /// <summary>A dose-only source's intervals say the kind only: its insulin is in the slots.</summary>
    DeliveryInterval Said(DeliveryInterval i) =>
        Info.Caps.LiveRate ? i : i with { Rate = null, Percent = null, Units = null };

    internal static ValueList<T> Upsert<T, K>(
        IEnumerable<T> old, ValueList<T> added, Func<T, K> key, Func<T, long> time) where K : notnull
    {
        if (added.Count == 0) return [.. old];
        var at = new Dictionary<K, int>();
        var rows = new List<T>();
        foreach (var x in old.Concat(added))
        {
            if (at.TryGetValue(key(x), out var i)) rows[i] = x;
            else
            {
                at[key(x)] = rows.Count;
                rows.Add(x);
            }
        }
        return [.. rows.OrderBy(time)];
    }

    /// <summary>Each kind's newest session always stays (a 7-day set started long ago still counts its days).</summary>
    static ValueList<PumpPart> KeepParts(ValueList<PumpPart> parts, long from)
    {
        var newest = parts.GroupBy(p => p.Kind).ToDictionary(g => g.Key, g => g.Max(p => p.Start));
        return [.. parts.Where(p => p.Start >= from || newest[p.Kind] == p.Start)];
    }
}

/// <summary>Which source the hub reads: the highest-ranked fresh one; with none fresh, the one heard last. An imported
/// history (<see cref="PumpRank.Imported"/>) is never read on its own: it fills the time before the read source's data
/// (<see cref="PumpHistory"/>).</summary>
public static class PumpPick
{
    public static PumpFeed? Pick(long now, IEnumerable<PumpFeed> all)
    {
        var feeds = all.Where(f => f.Info.Rank != PumpRank.Imported).ToList();
        var heard = feeds.Where(f => f.Status != null).ToList();
        return heard.Where(f => PumpFresh.Link(now, f.Status!.T, f.Info) == PumpLink.Fresh)
                .OrderBy(f => f.Info.Rank).ThenByDescending(f => f.Status!.T).FirstOrDefault()
            ?? heard.OrderByDescending(f => f.Status!.T).ThenBy(f => f.Info.Rank).FirstOrDefault()
            ?? feeds.MinBy(f => f.Info.Rank);
    }
}

/// <summary>An imported pump history (Android's Import history from Tidepool, rank <c>imported</c>) under the source
/// the hub reads (contracts/pump/README.md "Imported history"; cases/hub.json <c>history</c>): its rows from before the
/// read source's first insulin row (<see cref="Cut"/>: active insulin, automatic doses, delivery intervals, bolus
/// details) fill that time, an interval crossing it ends there. After it only the read source speaks, so nothing counts
/// twice; a read source with no insulin rows yet takes the whole history.</summary>
public static class PumpHistory
{
    static IEnumerable<long> Rows(PumpFeed f) =>
        f.Iob.Select(p => p.T).Concat(f.Doses.Select(d => d.T)).Concat(f.Intervals.Select(i => i.Start))
            .Concat(f.Boluses.Select(b => b.T));

    /// <summary>Where the read source's own insulin data starts; null = it has none.</summary>
    public static long? Cut(PumpFeed f) => Rows(f).Min(t => (long?)t);

    /// <summary>Where <paramref name="f"/>'s insulin data ends: its newest insulin row; null = it has none.</summary>
    internal static long? Reach(PumpFeed f) => Rows(f).Max(t => (long?)t);

    /// <summary><paramref name="read"/> with <paramref name="imported"/> histories' rows before its <see cref="Cut"/>
    /// under it, every series oldest first. Two histories of one pump (Tidepool's and Tandem Source's) never both speak
    /// for a moment: the one reaching later goes first, each next one only before what is already there.</summary>
    public static PumpFeed Under(PumpFeed read, IEnumerable<PumpFeed> imported) =>
        imported.OrderByDescending(f => Reach(f) ?? long.MinValue).ThenBy(f => f.Info.Id, StringComparer.Ordinal)
            .Aggregate(read, Layer);

    /// <summary><paramref name="read"/> with <paramref name="h"/>'s rows before its <see cref="Cut"/> under it, an
    /// interval or mode crossing the cut ending there.</summary>
    internal static PumpFeed Layer(PumpFeed read, PumpFeed h)
    {
        var cut = Cut(read) ?? long.MaxValue;
        long Ends(long? end) => Math.Min(end ?? cut, cut);
        ValueList<T> Add<T>(ValueList<T> own, IEnumerable<T> theirs, Func<T, long> time) =>
            [.. own.Concat(theirs.Where(x => time(x) < cut)).OrderBy(time)];
        return read with
        {
            Iob = Add(read.Iob, h.Iob, p => p.T),
            Doses = Add(read.Doses, h.Doses, d => d.T),
            Intervals = Add(read.Intervals, h.Intervals.Select(i => i with { End = Ends(i.End) }), i => i.Start),
            Modes = Add(read.Modes, h.Modes.Select(m => m with { End = Ends(m.End) }), m => m.Start),
            Parts = Add(read.Parts, h.Parts, p => p.Start),
            Alarms = Add(read.Alarms, h.Alarms, a => a.T),
            Boluses = Add(read.Boluses, h.Boluses, b => b.T),
        };
    }
}

/// <summary>One pump read by two sources (contracts/pump/README.md "One pump, two sources"; cases/hub.json <c>kin</c>):
/// AAPS's broadcast on an Android phone and the Nightscout site it uploads to (<c>PumpSourceInfo.System</c>). The hub
/// reads one of them (<see cref="PumpPick"/>); its kin only fills what the read one doesn't say, so nothing counts
/// twice: the kin's rows from before the read source's first insulin row (<see cref="PumpHistory.Cut"/>), a series the
/// read source has no row of at all whole, and its status's empty parts. A computer never holds two sources of one
/// system today; the rule is the same. </summary>
public static class PumpKin
{
    public static bool Same(PumpFeed a, PumpFeed b) => a.Info.System != null && a.Info.System == b.Info.System;

    /// <summary><paramref name="read"/> with its <paramref name="kin"/>'s rows and status parts where it says
    /// none.</summary>
    public static PumpFeed With(PumpFeed read, IReadOnlyList<PumpFeed> kin)
    {
        if (kin.Count == 0) return read;
        var cut = PumpHistory.Cut(read) ?? long.MaxValue;
        ValueList<T> Fill<T>(Func<PumpFeed, ValueList<T>> all, Func<T, long> time)
        {
            var theirs = kin.SelectMany(all);
            var own = all(read);
            return [.. (own.Count == 0 ? theirs : theirs.Where(x => time(x) < cut).Concat(own)).OrderBy(time)];
        }
        return read with
        {
            Iob = Fill(f => f.Iob, p => p.T),
            Doses = Fill(f => f.Doses, d => d.T),
            Intervals = read.Intervals.Count == 0
                ? Fill(f => f.Intervals, i => i.Start)
                :
                [
                    .. kin.SelectMany(f => f.Intervals).Where(i => i.Start < cut)
                        .Select(i => i.End is { } e && e <= cut ? i : i with { End = cut })
                        .Concat(read.Intervals).OrderBy(i => i.Start),
                ],
            Modes = Fill(f => f.Modes, m => m.Start),
            Parts = Fill(f => f.Parts, p => p.Start),
            Alarms = Fill(f => f.Alarms, a => a.T),
            MaxBasal = read.MaxBasal ?? kin.Select(f => f.MaxBasal).FirstOrDefault(m => m != null),
            Boluses = Fill(f => f.Boluses, b => b.T),
            Status = read.Status is { } s && kin.Select(f => f.Status).OfType<PumpStatus>().MaxBy(x => x.T) is { } k
                ? Filled(s, k) : read.Status,
        };
    }

    static PumpStatus Filled(PumpStatus s, PumpStatus kin)
    {
        PumpAutomation? a = s.Automation, b = kin.Automation;
        var known = b is { State: not Automation.Unknown };
        return s with
        {
            Automation = a is null or { State: Automation.Unknown } ? known ? b : a ?? b : known && b!.T > a.T ? b : a,
            Model = s.Model ?? kin.Model,
            Insulin = s.Insulin ?? kin.Insulin,
            Battery = s.Battery ?? kin.Battery,
            Controller = s.Controller ?? kin.Controller,
            Alarm = s.Alarm ?? kin.Alarm,
        };
    }
}

/// <summary>The pump logic's settings.</summary>
public sealed record PumpParams
{
    /// <summary>The rate's window, minutes.</summary>
    public int WindowMin { get; init; } = 30;
    /// <summary>Automatic boluses count in the rate and her usual.</summary>
    public bool Corrections { get; init; } = true;
    /// <summary>The shape's scale, with the days her usual and her typical peak count.</summary>
    public PumpScale Scale { get; init; } = new();
    /// <summary>When a day starts, minutes after midnight (<c>alerts.night.to</c>).</summary>
    public int DayStartMin { get; init; } = 420;
    public TimeZoneInfo Zone { get; init; } = TimeZoneInfo.Local;
    /// <summary>Her set settings: the site badge's type and length (<see cref="PumpSets"/>).</summary>
    public SetConfig Sets { get; init; } = new();
}

/// <summary>What the hub reads now: the chosen source and its data, every series oldest first.</summary>
public sealed record PumpState
{
    public PumpSourceInfo? Source { get; init; }
    public PumpStatus? Status { get; init; }
    public ValueList<IobPoint> Iob { get; init; } = [];
    public ValueList<AutoDose> Doses { get; init; } = [];
    /// <summary><see cref="Doses"/> grouped (<see cref="PumpRate.Slots"/>).</summary>
    public ValueList<AutoSlot> Slots { get; init; } = [];
    public ValueList<DeliveryInterval> Intervals { get; init; } = [];
    public ValueList<PumpMode> Modes { get; init; } = [];
    public ValueList<PumpPart> Parts { get; init; } = [];
    public ValueList<PumpAlarm> Alarms { get; init; } = [];
    public double? MaxBasal { get; init; }
    /// <summary>Every attached source id, the chosen one first.</summary>
    public ValueList<string> Attached { get; init; } = [];
    /// <summary>The bolus details of the chosen source (its boluses' marks: delivered of programmed, extended,
    /// unconfirmed). </summary>
    public ValueList<PumpBolusDetail> Boluses { get; init; } = [];

    public static readonly PumpState None = new();

    /// <summary><paramref name="s"/> with the newest active insulin <paramref name="f"/> knows: a point of the series
    /// newer than the status's own wins, with its own time (MiniMed Mobile's notification says the number every 5 min,
    /// the rest comes from CareLink: #315). The status's <c>T</c> stays: the rate, the modes and the parts are as old
    /// as they are.</summary>
    static PumpStatus NewestIob(PumpStatus s, PumpFeed f) =>
        f.Iob.Count > 0 && f.Iob[^1] is { } p && s.Iob is { } own && p.T > own.T
            ? s with { Iob = new PumpIob(p.Units, own.Counts, p.T) } : s;

    /// <summary>The state of the feed <see cref="PumpPick"/> chooses at <paramref name="now"/>.</summary>
    public static PumpState Of(long now, IReadOnlyList<PumpFeed> feeds)
    {
        if (PumpPick.Pick(now, feeds) is not { } read) return None;
        var kin = PumpKin.With(
            read, [.. feeds.Where(x => x != read && x.Info.Rank != PumpRank.Imported && PumpKin.Same(x, read))]);
        var f = PumpHistory.Under(kin, feeds.Where(x => x.Info.Rank == PumpRank.Imported));
        return new PumpState
        {
            Source = f.Info,
            Status = f.Status is { } s ? NewestIob(s, f) : null,
            Iob = f.Iob,
            Doses = f.Doses,
            Slots = PumpRate.Slots(f.Doses),
            Intervals = f.Intervals,
            Modes = f.Modes,
            Parts = f.Parts,
            Alarms = f.Alarms,
            MaxBasal = f.MaxBasal,
            Boluses = f.Boluses,
            Attached = [f.Info.Id, .. feeds.Where(x => x.Info.Id != f.Info.Id).OrderBy(x => x.Info.Rank).Select(x => x.Info.Id)],
        };
    }

    /// <summary>The link now; null = nothing heard yet.</summary>
    public PumpLink? Link(long now) =>
        Source is { } source && Status is { } status ? PumpFresh.Link(now, status.T, source) : null;

    /// <summary>The logic on this state at <paramref name="now"/>; null = no source, or nothing heard yet.</summary>
    public PumpNow? Now(long now, PumpParams? parameters = null, PumpOverride? treatment = null)
    {
        if (Source is not { } src || Status is not { } st) return null;
        var p = parameters ?? new PumpParams();
        // a follower's `sukrara` source carries the wearer's usual and peak: a week it may not have (cases/hub.json
        // `said`)
        var usual = st.Usual ?? PumpUsual.Uh(now, Slots, Intervals, p.Corrections, p.Scale.Used.TipDays);
        return new PumpNow(
            PumpFresh.Link(now, st.T, src), now - st.T, Rate(now, st, src, p), usual, p.Scale.Tip(usual),
            st.Peak ?? PumpPeak.Typical(Iob, now, p.DayStartMin, p.Zone, p.Scale.Used.ColourDays),
            PumpOverrides.Active(now, st, Modes, treatment),
            [.. Modes.Where(m => m.Start <= now && (m.End is not { } e || e > now))], st.Bolus, st.Iob,
            st.Alarm is { Cleared: null } alarm ? alarm : null);
    }

    /// <summary><see cref="PumpRate.Now"/> with the rate's window at the last contact: old data shows the last rate
    /// known (struck, with its age), not a window emptied by the missing data; the flow stays at <paramref name="now"/>
    /// (a pause runs out by the clock).</summary>
    PumpRateNow Rate(long now, PumpStatus st, PumpSourceInfo src, PumpParams p)
    {
        var flow = PumpRate.Flow(now, st, Modes, Slots, Intervals);
        return flow != PumpFlow.Flowing ? new PumpRateNow(0, flow) : new PumpRateNow(
            PumpRate.Uh(
                Math.Min(now, st.T), st, Slots, p.WindowMin, p.Corrections, src.BolusWindowMin, src.Caps.LiveRate), flow);
    }
}

/// <summary>The logic at one moment: what every pump surface draws.</summary>
/// <param name="AgeS">Seconds since the source's last contact.</param>
/// <param name="Usual">Her usual, u/h; null = under a day of data.</param>
/// <param name="Full"><i>Full at</i>, u/h; null = no scale (the neutral form).</param>
/// <param name="Peak">Her typical peak, units (the fill's scale).</param>
/// <param name="Modes">The modes running now, oldest first.</param>
/// <param name="Alarm">The pump's alarm while not cleared.</param>
public sealed record PumpNow(
    PumpLink Link, long AgeS, PumpRateNow Rate, double? Usual, double? Full, double Peak, ValueList<PumpOverride> Overrides,
    ValueList<PumpMode> Modes, PumpBolus? Bolus = null, PumpIob? Iob = null, PumpAlarm? Alarm = null);

/// <summary>THE pump hub: every attached source's feed, and the state of the one <see cref="PumpPick"/> chooses. A
/// value: the app's model holds it, applies each source's updates and re-picks every minute.</summary>
public sealed record PumpHub
{
    public ValueMap<string, PumpFeed> Feeds { get; private init; } = ValueMap<string, PumpFeed>.Empty;
    /// <summary>The order sources were attached in (ties keep it).</summary>
    ValueList<string> Order { get; init; } = [];

    /// <summary>A source starts feeding: its earlier data, if the same id was attached, goes.</summary>
    public PumpHub Attach(PumpSourceInfo info) => this with
    {
        Feeds = Feeds.With(info.Id, new PumpFeed(info)),
        Order = [.. Order.Where(id => id != info.Id), info.Id],
    };

    /// <summary>A stored source replayed (at start, or as it attaches): its feed from the stores' rows.</summary>
    public PumpHub Seed(PumpSourceInfo info, PumpUpdate? u, long now) => this with
    {
        Feeds = Feeds.With(info.Id, u == null ? new PumpFeed(info) : new PumpFeed(info).Apply(u, now)),
        Order = Order.Contains(info.Id) ? Order : [.. Order, info.Id],
    };

    /// <summary><paramref name="u"/> from the source <paramref name="id"/>; nothing when it isn't attached.</summary>
    public PumpHub Apply(PumpUpdate u, string id, long now) =>
        Feeds.TryGetValue(id, out var f) ? this with { Feeds = Feeds.With(id, f.Apply(u, now)) } : this;

    public PumpHub Detach(string id) =>
        this with { Feeds = Feeds.Without(id), Order = [.. Order.Where(x => x != id)] };

    /// <summary>What every surface reads: only the pumps known to be the person's whose glucose shows
    /// (<see cref="PumpPerson"/>). <paramref name="madeUp"/>: a debug build's made-up pump, shown with
    /// anyone's.</summary>
    public PumpState State(long now, PumpGlucose? glucose, IReadOnlySet<string>? madeUp = null) =>
        PumpState.Of(
            now,
            [.. Order.Where(id => madeUp?.Contains(id) == true || PumpPerson.Shows(id, glucose)).Select(id => Feeds[id])]);
}
