// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>Which rules run here: all of them, or only <c>no_data</c> (a follower mirroring the wearer checks its own
/// link).</summary>
public enum AlertScope { All, NoDataOnly }

/// <summary>Everything outside the engine the rules read: settings, the treatment log, the sensor, the newest reading.
/// </summary>
public sealed record AlertContext
{
    public AlertSettings Settings { get; init; } = new();
    public ValueList<AlertTreatment> Treatments { get; init; } = [];
    public SensorWindow? Sensor { get; init; }
    public GlucoseSample? Latest { get; init; }
    public AlertScope Scope { get; init; } = AlertScope.All;
    /// <summary>When the reading source started (following someone, Juggluco reached; null = none): until it delivers a
    /// reading no data counts from it (or from a newer reading), so a source that never delivers a first reading alerts
    /// too.</summary>
    public DateTimeOffset? SourceStart { get; init; }
    /// <summary>This PC's time zone: the night alerts' window is read in it (SPEC §1 "Night alerts").</summary>
    public TimeZoneInfo TimeZone { get; init; } = TimeZoneInfo.Local;
    /// <summary>The run is the wearer's own phone's: carbs may quiet very low there only (#2, SPEC §2). The PC never
    /// is. </summary>
    public bool WearersOwn { get; init; }
}

/// <summary>What happens to the engine. Every input re-evaluates the rules at once.</summary>
public abstract record AlertInput
{
    AlertInput() { }

    /// <summary>A reading (older than the newest one: ignored, but the rules still run).</summary>
    public sealed record Reading(GlucoseSample Sample) : AlertInput;
    /// <summary>A reading the source had stored from before Sukrara opened (a follow shows them before the wearer is
    /// heard): only no data counts from it (<c>AlertEngine.Kept</c>).</summary>
    public sealed record Kept(GlucoseSample Sample) : AlertInput;
    /// <summary>The treatment log changed (live carbs / rapid insulin entries, no deleted ones).</summary>
    public sealed record Treatments(ValueList<AlertTreatment> List) : AlertInput;
    public sealed record Sensor(SensorWindow? Window) : AlertInput;
    /// <summary>The reading source started then (null = none any more). <c>Last</c>: the last reading known from before
    /// Sukrara started again (<c>TakeSource</c>); no data counts from it too, but the source hasn't delivered it since
    /// (<c>AlertEngine.Kept</c>). <c>Closed</c>: for how long (s) Sukrara was closed before this run (null = the source
    /// wasn't read before): it is asked first (<c>AlertEngine.Asking</c>).</summary>
    public sealed record Source(DateTimeOffset? Since, GlucoseSample? Last = null, double? Closed = null) : AlertInput;
    public sealed record Settings(AlertSettings Now) : AlertInput;
    public sealed record Scope(AlertScope Now) : AlertInput;
    /// <summary>The timer (<c>Schedule</c>), a wake from sleep, or anything else that only needs a re-check.</summary>
    public sealed record Tick : AlertInput;
    /// <summary>The notification's <i>Mute…</i> for <c>Minutes</c> on a side (on a muted side: Change).</summary>
    public sealed record Mute(AlertSide Side, int Minutes) : AlertInput;
    /// <summary><i>Remind less</i>: repeats at least every <c>NotificationActions.RelaxMin</c>.</summary>
    public sealed record RemindLess(AlertSide Side) : AlertInput;
    /// <summary><i>Unmute</i> / <i>Alert me anyway</i>.</summary>
    public sealed record Unmute(AlertSide Side) : AlertInput;
    /// <summary><i>Remind as usual</i>.</summary>
    public sealed record RemindAsUsual(AlertSide Side) : AlertInput;
    /// <summary><i>Mute all</i> until then (<c>Mutes.MuteAllForever</c> = until turned off).</summary>
    public sealed record MuteAll(DateTimeOffset Until) : AlertInput;
    public sealed record UnmuteAll : AlertInput;
}

/// <summary>What the shell must do, in order.</summary>
public abstract record AlertEffect
{
    AlertEffect() { }

    /// <summary>Post a notification (sound, Time Sensitive if <c>Alarm</c>), replacing the group's previous
    /// one.</summary>
    public sealed record Fire(AlertFiring Firing) : AlertEffect;
    /// <summary>Remove the notification of that firing.</summary>
    public sealed record Clear(AlertFiring Firing) : AlertEffect;
    /// <summary>After a relaunch: show that firing again without sound (it was up before).</summary>
    public sealed record Resume(AlertFiring Firing) : AlertEffect;
    /// <summary>Show that firing without sound (SPEC §1 "Showing an alert"): the episode's alert on screen again
    /// between its alerts, after a reading back in range for a moment or a change to a milder kind of its
    /// side.</summary>
    public sealed record Show(AlertFiring Firing) : AlertEffect;
    /// <summary>The side's Mute / Remind less ended because glucose is back by the margin (history line).</summary>
    public sealed record Back(AlertSide Side) : AlertEffect;
    /// <summary>Wake the engine with <c>Tick</c> at this time (null = no timer needed). Always the last
    /// effect.</summary>
    public sealed record Schedule(DateTimeOffset? At) : AlertEffect;
}

/// <summary>The alert rules of <c>contracts/alerts/SPEC.md</c> §1–§2 as a pure state machine: no I/O, no clock, no
/// globals.
/// <para>Three groups (level, rate, no data), each with at most one <see cref="Episode"/>. Within an episode: the first
/// match alerts at once, a more severe kind of the side at once, then every <c>RepeatMin</c> from the last alert (0 =
/// once). A treatment that answers it quiets it for its window and alerts at once when the window ends if it still
/// matches; the falling-high and rising-low quiets (<see cref="TrendRate"/>) only postpone. This device's <i>Mute</i> /
/// <i>Remind less</i> act on one side, outlive the episode and end at their time or back by the margin; <i>Mute all</i>
/// quiets everything. The ways out (<c>Unmute</c>, <c>RemindAsUsual</c>, <c>UnmuteAll</c>) alert at once when something
/// still matches.</para>
/// A value on the Mac, one machine here: what it keeps is read as a value (<see cref="TakeSnapshot"/>).</summary>
public sealed partial class AlertEngine
{
    /// <summary>Readings older than this never alert (backfill, a late chunk).</summary>
    public const double Freshness = 15 * 60;

    public AlertContext Context { get; private set; }
    readonly Dictionary<AlertGroup, Episode> episodes = [];
    public SideSnoozes Snoozes { get; private set; } = SideSnoozes.None;
    /// <summary><i>Mute all</i> until then (null = off, <c>Mutes.MuteAllForever</c> = until turned off).</summary>
    public DateTimeOffset? MuteAllUntil { get; private set; }
    /// <summary>The device's clock as last seen: a clock set back moves every time kept here back with it.</summary>
    ClockWatch clock = new();
    /// <summary>How far the clock had been set back while Sukrara was closed (s, 0 = not), as <c>Restore</c> found it:
    /// what the app keeps beside this engine moves by as much.</summary>
    public double MovedBack { get; private set; }
    /// <summary>A reading came since the source started: no data counts from the readings alone (also an old first
    /// one). </summary>
    bool sourceDelivered;
    /// <summary>The last reading from before Sukrara opened. Only no data counts from it and names it. The other rules
    /// never judge it: at the opening nobody knows yet what was logged or whose alerts these are, and a value rang when
    /// it came (#353).</summary>
    public GlucoseSample? Kept { get; private set; }
    /// <summary>The last reading judged before Sukrara ended, until one of this run comes: what was up then stays up
    /// over it, as long as it would have with Sukrara running, and nothing rings from it (<c>Step</c>'s
    /// <c>opening</c>). </summary>
    GlucoseSample? resumed;
    /// <summary>No data fell due while nobody could hear the source (the PC slept, Sukrara was closed): it is asked
    /// first (SPEC §1 "A source that must be asked"). Null = nothing to wait for. Swift's <c>asking</c>.</summary>
    public Asking? AskingNow { get; private set; }
    /// <summary>The readings of the last few minutes, ascending: the falling / rising quiet read their trend from them
    /// (<see cref="TrendRate"/>).</summary>
    public ValueList<GlucoseSample> Recent { get; private set; } = [];

    /// <summary>How long the source is waited for, awake, before no data rings (s).</summary>
    public const double Asks = 2 * 60;

    /// <summary>The shortest time awake in which it can answer (s). A PC asleep wakes by itself for some seconds many
    /// times a night: those never count, and none of them, nor the real waking after them, rings before the source had
    /// this long.</summary>
    public const double Answers = 30;

    /// <summary>Since when it is being asked, and the time awake (s) before that which counts too: a PC opened for a
    /// minute at a time rings all the same.</summary>
    /// <param name="Since">What no data counted from then: something newer, and it has answered.</param>
    public sealed record Asking(
        [property: JsonPropertyName("from")] DateTimeOffset From,
        [property: JsonPropertyName("awake")] double Awake,
        [property: JsonPropertyName("since")] DateTimeOffset Since);

    public AlertEngine(AlertContext context)
    {
        Context = context;
        inForce = context.Settings with { WearersOwn = context.WearersOwn };
    }

    public AlertSettings Settings => Context.Settings;

    /// <summary>The PC is in another time zone (a journey): the night is where it is now (SPEC §1 "Night alerts": local time
    /// of the device), from the next input on. The Mac keeps the zone it was opened in (2026-12-24); Android reads it each
    /// time, as this does.</summary>
    public void Moved(TimeZoneInfo zone) => Context = Context with { TimeZone = zone };

    /// <summary>The rules in force at the moment being handled: the night set inside its window (SPEC §1 "Night
    /// alerts"). </summary>
    AlertSettings inForce;

    /// <summary>The settings with the rules in force at <paramref name="t"/>.</summary>
    public AlertSettings SettingsInForce(DateTimeOffset t) =>
        Context.Settings.At(t, Context.TimeZone) with { WearersOwn = Context.WearersOwn };

    /// <summary>Handles <paramref name="input"/> at <paramref name="now"/> (<paramref name="monotonic"/>: a clock that
    /// never jumps, in s, so a clock set back is measured exactly); firing ids come from <paramref name="rng"/> (null =
    /// the system's).</summary>
    public ValueList<AlertEffect> Handle(
        AlertInput input, DateTimeOffset now, double? monotonic = null, Func<ulong>? rng = null)
    {
        var o = new List<AlertEffect>();
        ObserveClock(now, monotonic);
        inForce = SettingsInForce(now);
        Apply(input, now);
        inForce = SettingsInForce(now);
        Evaluate(now, rng ?? SystemRandom, o);
        o.Add(new AlertEffect.Schedule(NextCheck(now)));
        return o.ToValueList();
    }

    static ulong SystemRandom() => BitConverter.ToUInt64(RandomNumberGenerator.GetBytes(sizeof(ulong)));

    /// <summary>Notes <paramref name="now"/> (<see cref="ClockWatch"/>): a clock set back (beyond NTP noise) moves
    /// every time this engine keeps back with it, so a repeat, a window, a Mute or Mute all stays as far away as it was
    /// and the last reading keeps its age (a forward jump needs nothing: what came due alerts at once). Returns how far
    /// it was set back (0 = not), so the caller moves its own kept times too (the follower's mirror).</summary>
    public double ObserveClock(DateTimeOffset now, double? monotonic)
    {
        var back = clock.Observe(now, monotonic);
        if (back > 0) ShiftBack(back);
        return back;
    }

    void ShiftBack(double d)
    {
        GlucoseSample? Moved(GlucoseSample? r) => r is null ? null : r with { At = r.At.Adding(-d) };

        foreach (var (g, e) in episodes.ToArray()) episodes[g] = e.ShiftBack(d);
        Snoozes = Snoozes.ShiftBack(d);
        MuteAllUntil = MuteAllUntil?.ShiftedBack(d);
        Context = Context with
        {
            Latest = Moved(Context.Latest),
            SourceStart = Context.SourceStart?.ShiftedBack(d),
            Sensor = Context.Sensor is { Says: SensorWindow.Word.Asked { At: { } at } } w
                ? w with { Says = new SensorWindow.Word.Asked(at.Adding(-d)) } : Context.Sensor,
        };
        Kept = Moved(Kept);
        resumed = Moved(resumed);
        Recent = [.. Recent.Select(r => Moved(r)!)];
        if (AskingNow is { } a) AskingNow = a with { From = a.From.Adding(-d), Since = a.Since.Adding(-d) };
    }

    /// <summary>The open episode of <paramref name="g"/>, or null.</summary>
    Episode? Open(AlertGroup g) => episodes.GetValueOrDefault(g);

    void Put(AlertGroup g, Episode? e)
    {
        if (e == null) episodes.Remove(g);
        else episodes[g] = e;
    }

    /// <summary>The newest reading known, from before the opening or since: what no data counts from and
    /// names.</summary>
    GlucoseSample? LastKnown => Kept is { } k && !(Context.Latest?.At > k.At) ? k : Context.Latest;

    /// <summary>The sensor whose end or warm-up can keep no data quiet: not one that readings of another have outlived.
    /// </summary>
    SensorWindow? Sensor => Context.Sensor is { } w && !w.IsOutlived(LastKnown?.At) ? w : null;

    /// <summary>Since when no data counts: the newer of the last reading and the source's start; null = nothing to
    /// count from.</summary>
    public DateTimeOffset? NoDataSince =>
        sourceDelivered ? LastKnown?.At : Newest(LastKnown?.At, Context.SourceStart);

    /// <summary>The PC slept <paramref name="d"/> seconds until <paramref name="t"/>: nothing could be heard. No data
    /// that fell due in that time waits until the source was asked (<see cref="AskingNow"/>).</summary>
    public void Slept(double d, DateTimeOffset t) => Ask(d, t, early: Asks);

    /// <summary><paramref name="early"/>: also when it falls due that soon (s) after <paramref name="t"/>.</summary>
    void Ask(double after, DateTimeOffset t, double early)
    {
        if (AskingNow is { } a)
        {
            // still not heard: the time awake since then counts, so waking again and again never puts it off for good
            var awake = t.TimeIntervalSince(a.From) - after;
            AskingNow = a with { From = t, Awake = awake >= Answers ? a.Awake + awake : a.Awake };
            return;
        }
        if (SilentSince(t) is not { } since) return;
        // of one that is up, its next ring (null = none any more)
        var due = NoDataUp(t)
            ? Open(AlertGroup.NoData)?.Next : since.Adding(SettingsInForce(t)[AlertKind.NoData].Threshold * 60);
        if (due is { } at && t >= at.Adding(-early)) AskingNow = new Asking(From: t, Awake: 0, Since: since);
    }

    /// <summary>No data has rung and that isn't over: also while the app, just opened, hasn't said yet what is set up.
    /// </summary>
    bool NoDataUp(DateTimeOffset t) =>
        Open(AlertGroup.NoData) is { FiredAt: not null } e
        && (e.IsOn || t.TimeIntervalSince(e.LastIn) < e.HoldTime(SettingsInForce(t)));

    /// <summary>Until when the source is waited for (null = it isn't). With the last sensor known past its end, as long
    /// as for any silence: someone may well be between sensors.</summary>
    DateTimeOffset? AskedUntil(DateTimeOffset t)
    {
        if (AskingNow is not { } a) return null;
        var wait = Sensor?.MustAsk(t) == true
            ? Math.Max(Asks, SettingsInForce(t)[AlertKind.NoData].Threshold * 60) : Asks;
        return a.From.Adding(Math.Max(Answers, wait - a.Awake));
    }

    /// <summary>Since when the source has said nothing: no data counts from here. Its word that the sensor has ended
    /// counts as a reading does, until a reading of another sensor (<see cref="Sensor"/>): it answers on, and knows no
    /// better. </summary>
    DateTimeOffset? SilentSince(DateTimeOffset t)
    {
        if (NoDataSince is not { } since) return null;
        return Sensor is { } w && w.MustAsk(t) ? Newest(since, w.SaidEnded) : since;
    }

    /// <summary>The firing whose notification is up in <paramref name="group"/> (null = none).</summary>
    public AlertFiring? Showing(AlertGroup group) => Open(group)?.Shown;

    /// <summary>Mute all's end in force at <paramref name="t"/> (null = off).</summary>
    public DateTimeOffset? MuteAllEnd(DateTimeOffset t) => MuteAllUntil > t ? MuteAllUntil : null;

    /// <summary>The level kind <paramref name="reading"/> is in at <paramref name="t"/>, or null (stale, in range,
    /// alerts off). <c>AlertKind.Reaches</c>: low <c>&lt;</c>, very low <c>&lt;=</c>, highs <c>&gt;=</c>; a LO matches
    /// every low kind and a HI every high kind, whatever the thresholds (its real value is beyond them all).</summary>
    public static AlertKind? Level(GlucoseSample? reading, AlertSettings s, DateTimeOffset t)
    {
        if (reading is not { } r || !s.On || t.TimeIntervalSince(r.At) > Freshness) return null;
        foreach (var k in AlertKind.LevelsByPriority)
            if (s[k].On && ((k.IsLowSide ? r.IsLo : r.IsHi) || k.Reaches(r.Mgdl, s[k].Threshold))) return k;
        return null;
    }

    // MARK: inputs

    void Apply(AlertInput input, DateTimeOffset t)
    {
        // dated after now (the source's clock ahead, or this PC's set back): counts as taken now, else it would hide
        // every reading until the clock caught up
        GlucoseSample Taken(GlucoseSample r) => r.At > t ? r with { At = t } : r;

        switch (input)
        {
            case AlertInput.Reading i:
                {
                    var r = Taken(i.Sample);
                    // an older one (a late or backfilled reading) still fills the trend's window
                    Recent = TrendRate.Keep(Recent, r);
                    // the newest one sent again with another value (a corrected one: MiniMed's value from before, then the
                    // new one, at one time) is judged at once unless it would alert less (the next reading clears it); the
                    // episodes, their repeats and the Mutes go on
                    if (Context.Latest is not { } was || r.At > was.At
                        || r.At == was.At && r.Mgdl != was.Mgdl && !IsMilder(r, was, t))
                        Context = Context with { Latest = r };
                    resumed = null;
                    sourceDelivered = true;
                    break;
                }
            case AlertInput.Kept i:
                {
                    var r = Taken(i.Sample);
                    if (Kept is not { } known || r.At > known.At) Kept = r;
                    sourceDelivered = true;
                    break;
                }
            case AlertInput.Treatments i: Context = Context with { Treatments = i.List }; break;
            case AlertInput.Sensor i: Context = Context with { Sensor = i.Window }; break;
            case AlertInput.Source i:
                if (i.Last != null) Kept = i.Last;
                // the start already known changes nothing
                if (i.Since == Context.SourceStart) return;
                Context = Context with { SourceStart = i.Since };
                sourceDelivered = false;
                // back in a moment (a crash): the count just goes on
                if (i.Closed is { } closed) Ask(closed, t, early: closed > 60 ? Asks : 0);
                break;
            case AlertInput.Settings i: Context = Context with { Settings = i.Now }; break;
            case AlertInput.Scope i: Context = Context with { Scope = i.Now }; break;
            case AlertInput.Tick: break;
            case AlertInput.Mute i:
                if (i.Minutes > 0) Snoozes = Snoozes.Mute(i.Side, t.Adding(i.Minutes * 60.0));
                break;
            case AlertInput.RemindLess i:
                Snoozes = Snoozes.Relax(i.Side, Settings.NotificationActions.RelaxMin);
                break;
            case AlertInput.Unmute i:
                {
                    Snoozes = Snoozes.Unmute(i.Side, t, out var muted);
                    var group = i.Side.MainKind.Group;
                    if (Open(group) is not { } e || e.Side != i.Side) return;
                    var quiet = e.Quiet != null || Cover(e, e.Kind, t) != null;
                    if (muted || quiet) episodes[group] = e with { LiftedAt = t, LiftPending = true };
                    break;
                }
            case AlertInput.RemindAsUsual i: Snoozes = Snoozes.Unrelax(i.Side, out _); break;
            case AlertInput.MuteAll i:
                if (i.Until > t) MuteAllUntil = i.Until;
                break;
            case AlertInput.UnmuteAll:
                if (MuteAllEnd(t) == null) return;
                MuteAllUntil = null;
                // every episode was quiet under Mute all, as when it ends at its time: the next match alerts at once
                foreach (var (g, e) in episodes.ToArray()) episodes[g] = e with { LiftPending = true };
                break;
            default: throw new ArgumentOutOfRangeException(nameof(input), input, null);
        }
    }

    /// <summary><paramref name="r"/> would alert less than <paramref name="was"/>, taken at the same time: no level
    /// kind, or a milder one of the same side.</summary>
    bool IsMilder(GlucoseSample r, GlucoseSample was, DateTimeOffset t)
    {
        if (Level(was, inForce, t) is not { } had) return false;
        if (Level(r, inForce, t) is not { } has) return true;
        return has.Side == had.Side && has.Severity < had.Severity;
    }

    // MARK: rules

    /// <summary>No reading is expected now: the sensor has ended for sure, or warms up.</summary>
    bool ExpectsNoReading(DateTimeOffset t) => Sensor?.ExpectsNoReading(t, LastKnown?.At) ?? false;

    void Evaluate(DateTimeOffset t, Func<ulong> rng, List<AlertEffect> o)
    {
        var s = inForce;
        if (!s.On)
        {
            foreach (var g in AlertGroup.AllCases)
                if (Open(g) is { } e) Hide(e, t, o);
            episodes.Clear();
            return;
        }
        // no reading of this run yet: the one from before only decides whether what was up stays up
        var opening = Context.Latest == null;
        var r = Context.Latest ?? resumed;
        var fresh = r != null && t.TimeIntervalSince(r.At) <= Freshness;
        var nd = s[AlertKind.NoData];
        var since = SilentSince(t);
        var silent = since is { } from && t.TimeIntervalSince(from) >= nd.Threshold * 60;
        // it answered: the next time nobody can hear it starts anew
        if (AskingNow is { } a && !silent && since > a.Since) AskingNow = null;
        var held = t < AskedUntil(t);
        // one that is up stays up; only its next ring waits (`Step`)
        var noData = nd.On && silent && !ExpectsNoReading(t) && (!held || NoDataUp(t));
        // once no data holds, the last reading is no longer now: the level and rate alerts go (no data's own alert says
        // the last value and its time; SPEC §1 "Showing an alert")
        var rules = Context.Scope == AlertScope.All && !noData;
        AlertKind? rate = null;
        if (rules && fresh && r?.Held is { } v)
        {
            if (s[AlertKind.FallingFast].On && v <= -s[AlertKind.FallingFast].Threshold) rate = AlertKind.FallingFast;
            else if (s[AlertKind.RisingFast].On && v >= s[AlertKind.RisingFast].Threshold) rate = AlertKind.RisingFast;
        }
        // a Mute over by its time: an alert of its side from before it comes at once (SPEC §2), also when the repeat is
        // later (`Due` can't read the end once `Advance` clears it)
        foreach (var (g, e) in episodes.ToArray())
            if (Snoozes[e.Side]?.Until is { } u && u <= t && e.FiredAt < u) episodes[g] = e with { LiftPending = true };
        Snoozes = Snoozes.Advance(
            t, s.NotificationActions.BackMin,
            side => side == AlertSide.NoData ? !noData
                : !fresh || opening ? null
                : side is AlertSide.Low or AlertSide.High ? Mutes.IsBackByMargin(side, r!, s) ?? false
                : r!.Held == null ? null : rate?.Side != side, // not held: can't tell
            out var backSides);
        o.AddRange(backSides.Select(side => new AlertEffect.Back(side)));
        var level = rules ? Level(r, s, t) : null;
        // back over the threshold but not yet by the margin: the level episode holds (SPEC §1 #37)
        var holding = level == null && !noData
            && Open(AlertGroup.Level) is { } open && Mutes.IsOutOfRange(open.Side, r, s, t);
        Step(AlertGroup.Level, level, t, rng, o, holding: holding, opening: opening);
        // a fresh reading without a held rate is no sign the fast change stopped: the rate episode stays (its repeat
        // due, its hold not running down, a Mute holds); one without any trend (a LO / HI has none) also takes its
        // notification away: at a LO the very low is the message, a "falling 3 mg/dL/min" left up beside it misleads
        // (#127, SPEC §1); a trend not held 5 min yet (after a gap or a LO) changes nothing
        if (!(rules && fresh) || r?.Held != null)
            Step(AlertGroup.Rate, rate, t, rng, o, opening: opening);
        else if (r?.Rate == null && Open(AlertGroup.Rate) is { } e)
            episodes[AlertGroup.Rate] = Hide(e, t, o);
        Step(AlertGroup.NoData, noData ? AlertKind.NoData : null, t, rng, o);
    }

    static Episode Hide(Episode e, DateTimeOffset t, List<AlertEffect> o)
    {
        if (e.Shown is not { } f) return e;
        o.Add(new AlertEffect.Clear(f with { At = t }));
        return e with { Shown = null };
    }

    /// <summary><paramref name="opening"/>: no reading has come since Sukrara opened. What was up stays up without a
    /// sound, and still goes when it is muted, answered by a treatment, turned off or too old; nothing rings or shows
    /// that wasn't up.</summary>
    void Step(
        AlertGroup g, AlertKind? wanted, DateTimeOffset t, Func<ulong> rng, List<AlertEffect> o, bool holding = false,
        bool opening = false)
    {
        var s = inForce;
        if (wanted is not { } want)
        {
            if (Open(g) is not { } was) return;
            was = Hide(was, t, o) with { IsOn = false, Quiet = null };
            if (holding)
            {
                // between the threshold and the margin: nothing alerts, but the episode holds and a wait keeps counting
                episodes[g] = was with { LastIn = t };
                return;
            }
            Put(g, t.TimeIntervalSince(was.LastIn) >= was.HoldTime(s) ? null : was with { OutSince = null });
            return;
        }
        var found = Open(g);
        if (found is { } old
            && (old.Side != want.Side || !old.IsOn && t.TimeIntervalSince(old.LastIn) >= old.HoldTime(s)))
        {
            Hide(old, t, o);
            found = null;
        }
        if (opening && found?.Shown == null)
        {
            Put(g, found is null ? null : found with { LastIn = t });
            return;
        }
        episodes[g] = Judge(g, found ?? Episode.Of(want, t), want, opening, t, rng, o);
    }

    /// <summary><c>Step</c>'s second half: the open episode <paramref name="e"/> with <paramref name="want"/> matching
    /// now, as it goes on.</summary>
    Episode Judge(
        AlertGroup g, Episode e, AlertKind want, bool opening, DateTimeOffset t, Func<ulong> rng, List<AlertEffect> o)
    {
        var s = inForce;
        e = e with
        {
            // out of range again: a waiting first alert counts from here
            OutSince = e.OutSince ?? t,
            IsOn = true,
            LastIn = t,
            Kind = want,
            // a last alert in the future (the clock was set back) counts as now, so repeats never stall
            FiredAt = e.FiredAt > t ? t : e.FiredAt,
        };
        if (e.Shown is { } sh && sh.Kind != want) e = Hide(e, t, o);

        if (s.QuietedBy(want) is { } by && Cover(e, want, t) is { } tc)
        {
            var until = tc.Adding(s.QuietDuration(by));
            return Hide(e, t, o) with { Quiet = new QuietReason.Treatment(by, At: tc, Until: until), Next = until };
        }
        // the trend quiets have no end of their own: re-judged on every reading and when it goes stale
        if (e.LiftedAt == null && FallingBackMinutes(want, t) is { } falling)
            return Hide(e, t, o) with { Quiet = new QuietReason.FallingBack(falling), Next = null };
        if (e.LiftedAt == null && RisingBackMinutes(want, e, t) is { } rising)
            return Hide(e, t, o) with { Quiet = new QuietReason.RisingBack(rising), Next = null };
        var all = MuteAllEnd(t);
        if (Newest(Snoozes.MuteEnd(e.Side, t), all) is { } q)
        {
            return Hide(e, t, o) with
            {
                Quiet = q == all ? new QuietReason.AllMuted(q) : new QuietReason.SideMuted(q),
                Next = q,
            };
        }
        e = e with { Quiet = null };
        if (opening) return e with { Next = null };
        // the episode's first alert waits until the side has been out of range long enough (never very low, #37)
        var waitUntil = (e.OutSince ?? t).Adding(s.Persistence.WaitMin(want, Context.Latest) * 60.0);
        if (e.FiredAt == null && t < waitUntil) return e with { Next = waitUntil };
        e = e with { Next = Due(e, want, t) };
        if (g == AlertGroup.NoData && AskedUntil(t) is { } asked && e.Next < asked) e = e with { Next = asked };

        AlertFiring Firing() => new(
            Id: AlertFiring.NewId(rng), Kind: want, At: t, Threshold: s[want].Threshold, N: e.N,
            Treated: Treated(e, want, t), Reading: want == AlertKind.NoData ? LastKnown : Context.Latest);

        if (!(t >= e.Next))
        {
            // between its alerts the episode's alert stays on screen: after a reading back in range for a moment or a
            // change to a milder kind it is shown again at once, without sound (its sound waits for the repeat)
            if (e.Shown == null && e.FiredAt != null)
            {
                e = e with { Shown = Firing() };
                o.Add(new AlertEffect.Show(e.Shown));
            }
            return e;
        }
        e = e with { N = e.N + 1, FiredAt = t, FiredKind = want, LiftPending = false };
        // what waited has rung: the next sleep waits for the source again
        if (g == AlertGroup.NoData) AskingNow = null;
        var f = Firing();
        o.Add(new AlertEffect.Fire(f));
        return e with { Shown = f, Next = Due(e, want, t) };
    }

    IEnumerable<DateTimeOffset> Times(TreatmentKind k) => Context.Treatments.Where(x => x.Kind == k).Select(x => x.At);

    /// <summary>The newest treatment that quiets <paramref name="k"/> in <paramref name="e"/> at <paramref name="t"/>
    /// (logged after an <i>Alert me anyway</i>), or null.</summary>
    DateTimeOffset? Cover(Episode e, AlertKind k, DateTimeOffset t)
    {
        var s = inForce;
        if (s.QuietedBy(k) is not { } tk) return null;
        return Latest(Times(tk).Where(
            x => x <= t && t.TimeIntervalSince(x) < s.QuietDuration(tk) && !(x <= e.LiftedAt)));
    }

    static DateTimeOffset? Latest(IEnumerable<DateTimeOffset> times) => times.Select(x => (DateTimeOffset?)x).Max();

    /// <summary>When <paramref name="e"/> alerts next for <paramref name="k"/> (null = never).</summary>
    DateTimeOffset? Due(Episode e, AlertKind k, DateTimeOffset t)
    {
        var s = inForce;
        if (e.FiredAt is not { } fired) return e.Start;
        if (k.Side == e.FiredKind.Side && k.Severity > e.FiredKind.Severity) return t;
        if (e.LiftPending) return t;
        // a treatment, the side's Mute or Mute all after the last alert: at once when its window ends
        var ends = new List<DateTimeOffset>();
        if (s.QuietedBy(k) is { } by
            && Latest(Times(by).Where(x => x >= fired && x <= t && !(x <= e.LiftedAt))) is { } tc)
            ends.Add(tc.Adding(s.QuietDuration(by)));
        if (Snoozes[e.Side]?.Until is { } q && q > fired) ends.Add(q);
        if (MuteAllUntil is { } a && a > fired && a != Mutes.MuteAllForever) ends.Add(a);
        if (Latest(ends) is { } end) return Newest(end, fired.Adding(1));
        var every = s[k].RepeatMin;
        var relax = Snoozes.RelaxMin(e.Side);
        var interval = relax > 0 && every > 0 ? Math.Max(every, relax) : every;
        return interval > 0 ? fired.Adding(interval * 60.0) : null;
    }

    /// <summary>Entries of the answering treatment logged in the episode or within the quiet length before it: 0, 1, 2
    /// (2+).</summary>
    int Treated(Episode e, AlertKind k, DateTimeOffset t)
    {
        if (k.Group != AlertGroup.Level || k.Treatment is not { } tk) return 0;
        var from = e.Start.Adding(-inForce.QuietDuration(tk));
        return Math.Min(2, Times(tk).Count(x => x >= from && x <= t));
    }

    int? FallingBackMinutes(AlertKind k, DateTimeOffset t) => FallingBackMinutes(k, Recent, inForce, t);

    /// <summary>Minutes until back below the high threshold, if the clear fall of the readings <paramref name="recent"/>,
    /// oldest first (<c>TrendRate.Clear</c>, never the sensor's lagging rate), gets there within the falling rule's window:
    /// <c>newest + slope × min &lt; high</c> (SPEC §2 <c>muteFallingHigh</c>).</summary>
    public static int? FallingBackMinutes(
        AlertKind k, IReadOnlyList<GlucoseSample> recent, AlertSettings s, DateTimeOffset t)
    {
        if (!s.MuteFallingHigh.On || k is not (AlertKind.High or AlertKind.VeryHigh)
            || TrendRate.Clear(recent, t, up: false) is not { } v) return null;
        var now = recent[^1].Mgdl;
        var high = s[AlertKind.High].Threshold;
        return now + v * s.MuteFallingHigh.Min < high ? Math.Max(1, (int)Math.Ceiling((now - high) / -v)) : null;
    }

    /// <summary>Minutes until back in range, if the readings' clear rise gets there within the rising rule's window:
    /// <c>newest + slope × min</c> matches no enabled low kind (SPEC §2 <c>muteRisingLow</c>, #193). Any low alert; a
    /// very low only on the wearer's own phone and only once a very low has alerted in <paramref name="e"/> (never its
    /// first alert nor the escalation to it; this PC is never the wearer's phone).</summary>
    int? RisingBackMinutes(AlertKind k, Episode e, DateTimeOffset t)
    {
        var s = inForce;
        var veryLowRepeat =
            k == AlertKind.VeryLow && s.WearersOwn && e.FiredAt != null && e.FiredKind == AlertKind.VeryLow;
        if (!s.MuteRisingLow.On || !(k == AlertKind.Low || veryLowRepeat)
            || TrendRate.Clear(Recent, t, up: true) is not { } v) return null;
        var now = Recent[^1].Mgdl;
        var predicted = now + v * s.MuteRisingLow.Min;
        if (AlertKind.AllCases.Any(x => x.IsLowSide && s[x].On && x.Reaches(predicted, s[x].Threshold))) return null;
        // range starts at the low threshold (or above very low's with low off)
        var floor = s[AlertKind.Low].On ? s[AlertKind.Low].Threshold : s[AlertKind.VeryLow].Threshold;
        return Math.Max(1, (int)Math.Ceiling((floor - now) / v));
    }

    /// <summary>When the next timer check is useful (no-data deadline, freshness end, a repeat, a mute ending, the
    /// margin), or null.</summary>
    public DateTimeOffset? NextCheck(DateTimeOffset now)
    {
        var s = SettingsInForce(now);
        if (!s.On) return null;
        var c = new List<DateTimeOffset>();
        // the rules switch at the night window's edges: what matches changes
        if (Context.Settings.Night.NextSwitch(now, Context.TimeZone) is { } edge) c.Add(edge);
        var nd = s[AlertKind.NoData];
        if (SilentSince(now) is { } since && nd.On && Open(AlertGroup.NoData)?.IsOn != true)
        {
            var due = since.Adding(nd.Threshold * 60);
            c.Add(AskedUntil(now) is { } asked && asked > due ? asked : due);
        }
        // the time awake is counted as it goes: it can end (a sleep, a crash) without a word
        if (AskedUntil(now) > now) c.Add(now.Adding(30));
        if ((Context.Latest ?? resumed) is { } r) c.Add(r.At.Adding(Freshness + 1));
        if (Context.Sensor is { } w && w.IsWarmingUp(now, LastKnown?.At))
            c.Add(w.WarmupEnd.Adding(SensorWindow.WarmupGrace));
        foreach (var e in episodes.Values)
            if (e.IsOn && e.Next is { } n && n < Mutes.MuteAllForever) c.Add(n);
        // a trend quiet ends once the newest reading is too old for a trend: a held alert comes then without readings
        if (episodes.Values.Any(e => e.IsOn && e.Quiet is QuietReason.FallingBack or QuietReason.RisingBack)
            && Recent.Count > 0) c.Add(Recent[^1].At.Adding(TrendRate.ClearMaxAge + 1));
        c.AddRange(Snoozes.WakeTimes(now, s.NotificationActions.BackMin));
        if (MuteAllUntil is { } a && a > now && a < Mutes.MuteAllForever) c.Add(a);
        return c.Where(x => x > now).Select(x => (DateTimeOffset?)x).Min();
    }
}
