// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The active-insulin shape's body (Settings › Pump › Shape, not mirrored): the same states and layers, only
/// the outline differs (docs/50 "The active-insulin shape").</summary>
public enum PumpShapeKind { Drop, Cookie }

/// <summary><see cref="PumpShapeKind"/> as stored.</summary>
public static class PumpShapeKinds
{
    public static string Raw(this PumpShapeKind k) => k.RawValue;
    public static PumpShapeKind? Of(string? raw) => PumpShapeKind.FromRawValue(raw);
}

/// <summary>What the card's active-insulin shape shows: the renderer's pump input, decided by the caller from the pump
/// model (<see cref="Of"/>, Sukrara.Core <c>Pump/</c>), so the renderer reads no store (docs/54 G1).</summary>
public sealed record PumpCard
{
    /// <summary>A bolus going in: delivered of programmed (units), or only the share given (<c>Percent</c>, 0–100:
    /// AAPS's progress).</summary>
    public sealed record BolusNow(double Delivered, double Programmed, double? Percent = null)
    {
        /// <summary>The ring's share: the percent said, else delivered of programmed.</summary>
        public double Share => Percent / 100 ?? Delivered / Math.Max(Programmed, 0.01);
    }

    /// <summary>An extended bolus's slow part still going in: its end and its whole length (epoch s, s), and its units
    /// (null = unknown): what is still to come is the share of them its time left says.</summary>
    public sealed record ExtendedNow(long End, long Length, double? Units = null);

    /// <summary>The card with only the statuses she wants beside the glucose (<paramref name="on"/>,
    /// <c>pump.statusMetrics</c>): the others take no slot and the shape doesn't wear them. Insulin stopped always
    /// stays, and so does <see cref="Flow"/>: whatever is hidden, the shape never shows insulin going in while it
    /// isn't.</summary>
    internal PumpCard Showing(IReadOnlySet<OverrideKind> on) => this with
    {
        States =
        [
            .. States.Where(s => on.Contains(s.Kind) || s.Kind is OverrideKind.Stopped or OverrideKind.PauseOver),
        ],
        Bolus = on.Contains(OverrideKind.Bolus) ? Bolus : null,
        Extended = on.Contains(OverrideKind.Extended) ? Extended : null,
    };

    /// <summary>A state that takes a header slot (<see cref="PumpOverride"/>): since when, its set end (an end: a ring;
    /// none: a square), and a mode's own words: its <c>Name</c> as her system says it ("Temp Target", "Boost"), its
    /// <c>Target</c> (mg/dL) and its <c>Percent</c> of normal insulin (70, 135).</summary>
    public sealed record State(
        OverrideKind Kind, long? Since = null, long? End = null, string? Name = null, double? Target = null,
        double? Percent = null);

    /// <summary>A part she looks after, as the badge stack shows it (docs/50 "Badges and parts";
    /// <see cref="PumpBadges"/> decides the text, the colour and the order): the set or pod's whole days left (day 0 =
    /// the day it went in), insulin left and its time, a battery's level and time.</summary>
    /// <param name="Look">The site's icon: set D or Pod A.</param>
    /// <param name="Days">The site's whole days left ("3d" … "0d" … "−1d").</param>
    /// <param name="Units">Insulin left.</param>
    /// <param name="AtLeast">Only a floor the source says (">50u").</param>
    /// <param name="Pct">A battery's level (%).</param>
    /// <param name="LeftS">Time left (s): insulin's supply or own life, a battery's drop; null = not known.</param>
    /// <param name="Alarm">The pump's own level for it (its low / empty / expired alarm).</param>
    public sealed record Part(
        PartKind Kind, SiteLook? Look = null, int? Days = null, double? Units = null, double? AtLeast = null,
        double? Pct = null, bool Charging = false, long? LeftS = null, CareLevel? Alarm = null);

    /// <summary>The pump data's own time (its active insulin's), epoch s: struck separately from glucose.</summary>
    public required long T { get; init; }
    /// <summary>The pump's own active insulin (a minus only when the source sends one); null = no data.</summary>
    public double? Iob { get; init; }
    /// <summary>false = the source sends no active insulin (iLet): no shape, the rings take the places.</summary>
    public bool SendsIob { get; init; } = true;
    /// <summary>What goes in now, u/h (<c>PumpRate.Now</c>); null = no live rate (the neutral form, no rate line).
    /// </summary>
    public double? Rate { get; init; }
    public PumpFlow Flow { get; init; } = PumpFlow.Flowing;
    /// <summary>Her usual automatic delivery, u/h (<c>PumpUsual.Uh</c>); null under a day of data.</summary>
    public double? Usual { get; init; }
    /// <summary>Her typical daily peak of active insulin (<c>PumpPeak.Typical</c>): the fill's scale.</summary>
    public double Peak { get; init; } = PumpPeak.UntilWeek;
    public BolusNow? Bolus { get; init; }
    public ExtendedNow? Extended { get; init; }
    /// <summary>The states that take a header slot, most important first (<c>PumpOverrides.Active</c>), with their
    /// times and the mode's own words (<see cref="PumpSlots"/> draws them).</summary>
    public ValueList<State> States { get; init; } = [];
    /// <summary>The kinds of <see cref="States"/>, most important first.</summary>
    public IReadOnlyList<OverrideKind> Overrides => [.. States.Select(s => s.Kind)];
    /// <summary>The pump's alarm while not cleared (the action pills, <c>StatusBadge.Pump</c>).</summary>
    public AlarmKind? Alarm { get; init; }
    /// <summary>The age (s) from which the data is old: struck, "22m ago" (<c>PumpFresh.StaleAfterS</c>: the source's
    /// cadence).</summary>
    public long Stale { get; init; } = PumpFresh.FloorS;
    /// <summary>The age (s) from which it is lost: the shape says "no data" (<c>PumpFresh.LostAfterS</c>).</summary>
    public long Lost { get; init; } = PumpFresh.LostS;
    /// <summary>What the chart draws under its plot (<see cref="PumpChart"/>: the stored active insulin, the floor
    /// line); null = none.</summary>
    public PumpChart? Chart { get; init; }
    /// <summary>The automation level the source said (null = it says none) and its own time (null = <see cref="T"/>):
    /// while it is automatic, unsaid, unknown or old, the pump corrects highs itself or may, so the card hides
    /// <i>Take insulin</i> (<c>StatusBadge.Card</c>).</summary>
    public Automation? Automation { get; init; }
    public long? AutomationT { get; init; }
    /// <summary>The parts she looks after (the badge stack over the sensor badge, <see cref="PumpBadges"/>).</summary>
    public ValueList<Part> Parts { get; init; } = [];
    /// <summary>Active insulin's own time when it came after the rest (null = <see cref="T"/>): <see cref="NumberT"/>.
    /// </summary>
    public long? IobT { get; init; }

    /// <summary>Active insulin's own time: <see cref="IobT"/> when it is newer than the rest (<see cref="T"/>), else
    /// <see cref="T"/>. It alone decides whether the number is struck, gone or said old; the rate, the states and the
    /// bolus are live only by <see cref="T"/>. Last heard paused or stopped, the number never stands alone as fresh: it
    /// ages with the pause, so an old pause is never just left out.</summary>
    public long NumberT => Flow is PumpFlow.Flowing or PumpFlow.Holding ? Math.Max(T, IobT ?? T) : T;

    /// <summary>The card's pump input from the pump hub's state at <paramref name="now"/> (<c>PumpState.Now</c>: the
    /// rate and flow, her usual, her typical peak, the overrides, the bolus now, the source's freshness, the parts);
    /// null = no pump source, or nothing heard yet. <paramref name="boluses"/> = her boluses (time, units) of the last
    /// 7 days: insulin's time left counts them in her average daily dose; <paramref name="sites"/> = her <i>Set
    /// changed</i> entries (the site's clock, <c>PumpSets.Site</c>).</summary>
    public static PumpCard? Of(
        PumpState state, long now, PumpParams? parameters = null,
        IReadOnlyList<(long T, double Units)>? boluses = null, IReadOnlyList<SiteEntry>? sites = null)
    {
        var p = parameters ?? new PumpParams();
        if (state.Source is not { } src || state.Status is not { } st || state.Now(now, p) is not { } n) return null;
        var b = n.Bolus;
        var going = b?.Phase is BolusPhase.Starting or BolusPhase.Delivering;
        // a bolus with neither its dose nor its share (a follower of AAPS's: the wire carries no share) draws no ring
        var bolus = going && b is { } x && (x.Programmed != null || x.Percent != null)
            ? new BolusNow(x.Delivered ?? 0, x.Programmed ?? 0, x.Programmed == null ? x.Percent : null)
            : null;
        // a dual wave's slow part hasn't started: its whole length to come, from its end when the source says it
        ExtendedNow? extended = null;
        if (b is { ExtUnits: > 0, ExtMinutes: > 0 and var minutes })
        {
            var slow = (long)minutes * 60;
            if (b.Phase == BolusPhase.Extended && b.End is { } end) extended = new(end, slow, b.ExtUnits);
            else if (going) extended = new(b.End ?? now + slow, slow, b.ExtUnits);
        }
        var stale = PumpFresh.StaleAfterS(src.EveryS, src.DelayS);
        return new PumpCard
        {
            T = st.T,
            Iob = n.Iob?.Units,
            SendsIob = src.Caps.SendsIob,
            Rate = n.Rate.Uh,
            Flow = n.Rate.Flow,
            Usual = n.Usual,
            Peak = n.Peak,
            Bolus = bolus,
            Extended = extended,
            States = [.. n.Overrides.Select(o => StateOf(o, n.Modes, st.Automation?.Name))],
            Alarm = n.Alarm?.Kind,
            Stale = stale,
            Lost = PumpFresh.LostAfterS(stale),
            Chart = PumpFloor.Chart(state, now),
            Automation = st.Automation?.State,
            AutomationT = st.Automation?.T,
            Parts = PartsOf(state, now, p, boluses, sites),
        };
    }

    /// <summary>The next moment after <paramref name="now"/> a card of <paramref name="card"/> changes by itself
    /// without new pump data: the data turning old (struck, "22m ago") and then lost ("no data"), a state reaching its
    /// set end while the data is fresh (a pause turning into <i>Pause over</i>, a mode ending), an extended bolus's
    /// end. The widget's timeline carries these moments (<c>WidgetTimeline</c>), so it strikes old pump data by its own
    /// age; null = nothing will change.</summary>
    public static long? NextChangeAt(PumpCard? card, long now)
    {
        if (card is null) return null;
        var old = card.T + card.Stale;
        List<long> times = [old, card.NumberT + card.Stale, card.NumberT + card.Lost];
        // a state shows only while the data is fresh: an end after that changes nothing drawn
        times.AddRange(card.States.Where(s => s.End < old).Select(s => s.End!.Value));
        if (card.Extended?.End is { } e && e < old) times.Add(e);
        return times.Where(t => t > now).Select(t => (long?)t).Min();
    }

    /// <summary>The set she wears at <paramref name="now"/>: <c>PumpSets.Site</c> over the source's parts and
    /// <paramref name="sites"/>, with her own sets. Through another Sukrara the pump's part comes with the wearer's own
    /// set and days (<c>PumpSets.Told</c>), so this PC's list says nothing.</summary>
    public static PumpPart? Site(PumpState state, long now, PumpParams parameters, IReadOnlyList<SiteEntry>? sites) =>
        PumpSets.Site(
            state.Parts, sites ?? [], now,
            state.Source?.Rank == PumpRank.Sukrara ? new SetConfig() : parameters.Sets);

    /// <summary>The set or pod as its badge shows it (<see cref="PartsOf"/>'s site; the quick actions window's
    /// <i>Set</i> badge too, also without a live pump): its days left and the pump's own level; null = no set known, or
    /// no length.</summary>
    public static Part? SitePart(PumpState state, long now, PumpParams parameters, IReadOnlyList<SiteEntry>? sites) =>
        Site(state, now, parameters, sites) is not { LifeDays: { } life } site
            ? null
            : new Part(
                PartKind.Site, site.Look ?? SiteLook.Set,
                Days: PumpDays.Left(site.Start, life, now, parameters.DayStartMin, parameters.Zone),
                Alarm: AlarmLevel(state, now, [AlarmKind.PodExpired, AlarmKind.SiteDetached], []));

    /// <summary>The pump's own level for a part: one of its <paramref name="error"/> or <paramref name="warning"/>
    /// alarms not cleared at <paramref name="now"/>.</summary>
    static CareLevel? AlarmLevel(PumpState state, long now, AlarmKind[] error, AlarmKind[] warning)
    {
        var alarms = state.Alarms.Where(a => a.Cleared == null && a.T <= now).Select(a => a.Kind).ToHashSet();
        return error.Any(alarms.Contains) ? CareLevel.Error
            : warning.Any(alarms.Contains) ? CareLevel.Warning
            : null;
    }

    /// <summary>The parts as the badge stack shows them (docs/50 "Badges and parts"; the Mac's <c>PumpCard.parts</c>):
    /// the site's days (its type's life from the day it went in, <c>PumpDays</c>), insulin left with the sooner of her
    /// supply at her average daily dose and its own life (a cartridge's, else a pod's), the pump's battery with its
    /// drop since the part's start (a new or charged battery is full), the controller phone's battery; each with the
    /// pump's own level from its uncleared alarms. Insulin's and the battery's time count from the status's own time.
    /// The site is <c>PumpSets.Site</c> over the source's site parts and her <paramref name="sites"/> entries (a <i>Set
    /// changed</i> resets it).</summary>
    public static ValueList<Part> PartsOf(
        PumpState state, long now, PumpParams? parameters = null,
        IReadOnlyList<(long T, double Units)>? boluses = null, IReadOnlyList<SiteEntry>? sites = null)
    {
        const long day = 86_400;
        if (state.Status is not { } st) return [];
        var ps = parameters ?? new PumpParams();
        var newest = new Dictionary<PartKind, PumpPart>();
        foreach (var p in state.Parts)
            if (p.Start <= now && p.Start >= (newest.GetValueOrDefault(p.Kind)?.Start ?? long.MinValue))
                newest[p.Kind] = p;
        CareLevel? Own(AlarmKind error, AlarmKind warning) => AlarmLevel(state, now, [error], [warning]);
        long? End(PumpPart? p) => p?.LifeDays is { } life ? p.Start + life * day : null;
        var parts = new List<Part>();
        var site = Site(state, now, ps, sites);
        if (SitePart(state, now, ps, sites) is { } set) parts.Add(set);
        if (st.Insulin is { } ins)
        {
            var ownEnd = End(newest.GetValueOrDefault(PartKind.Insulin))
                ?? (site?.Look == SiteLook.Pod ? End(site) : null);
            var daily = PumpUsual.Daily(now, state.Slots, state.Intervals, boluses ?? []);
            var left = PumpTimeLeft.Insulin(ins.Units, daily, ownEnd, ins.T);
            parts.Add(new Part(
                PartKind.Insulin, Units: ins.Units, AtLeast: ins.AtLeast, LeftS: Since(left, ins.T),
                Alarm: Own(AlarmKind.InsulinEmpty, AlarmKind.InsulinLow)));
        }
        if (st.Battery is { } b)
        {
            var charging = b.Charging == true;
            // the drop since it was new or charged (full then), read as a straight line inside the 72 h it looks back
            var look = b.T - PumpTimeLeft.BatteryLookbackS + 60;
            List<(long T, double Pct)> readings = [];
            if (newest.GetValueOrDefault(PartKind.Battery) is { } p && p.Start < b.T && b.Pct < 100)
            {
                var t0 = Math.Max(p.Start, look);
                readings.Add((t0, 100 - (100 - b.Pct) * (t0 - p.Start) / (b.T - p.Start)));
            }
            readings.Add((b.T, b.Pct));
            parts.Add(new Part(
                PartKind.Battery, Pct: b.Pct, Charging: charging,
                LeftS: Since(PumpTimeLeft.Battery(readings, b.T, charging, null), b.T),
                Alarm: Own(AlarmKind.BatteryEmpty, AlarmKind.BatteryLow)));
        }
        if (st.Controller is { } c) parts.Add(new Part(PartKind.Controller, Pct: c.Pct, Charging: c.Charging == true));
        return [.. parts];

        long? Since(long? left, long t) => left is { } l ? Math.Max(0, l - Math.Max(0, now - t)) : null;
    }

    /// <summary>A slot's state with the running mode's own words (its name, target, percent) when one of its kind runs.
    /// </summary>
    static State StateOf(PumpOverride o, IReadOnlyList<PumpMode> modes, string? automation)
    {
        ModeKind? mk = o.Kind switch
        {
            OverrideKind.Limited => ModeKind.Limited,
            OverrideKind.Manual => ModeKind.Manual,
            OverrideKind.More => ModeKind.More,
            OverrideKind.Less => ModeKind.Less,
            OverrideKind.Sleep => ModeKind.Sleep,
            _ => null,
        };
        var m = mk is { } k ? modes.LastOrDefault(x => x.Kind == k) : null;
        var name = m?.Name ?? (o.Kind == OverrideKind.Limited ? automation : null);
        return new State(o.Kind, o.Since, o.End, name, m?.Target, m?.Percent);
    }
}
