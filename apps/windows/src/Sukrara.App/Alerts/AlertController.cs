// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>Runs the alert rules on this PC (<c>Sukrara.Alerts</c>) and shows what they decide through the
/// <see cref="Notifier"/>. Used on the UI thread.
/// <list type="bullet">
/// <item>Own rules, or (<see cref="Mirroring"/>) the wearer's alerts through <see cref="AlertMirror"/> plus this PC's own
/// no-data rule.</item>
/// <item>The no-data rule is timed by the engine's <c>Schedule</c> effect (a wake), never by the next reading, and
/// re-checked on wake from sleep and clock changes (<see cref="Tick"/>). No data counts from the last reading or the
/// source's start (<see cref="SourceStarted"/>), whichever is newer: a PC with nothing set up never rings, a source that is
/// set up but never delivers a reading does, also after a relaunch (#353).</item>
/// <item>Every change is saved (<see cref="AlertStateStoring"/>), so a relaunch resumes the alerts that were up, silently,
/// and keeps the mutes.</item>
/// <item>Should Sukrara itself die, <see cref="LastWord"/> tells (Windows only).</item>
/// </list></summary>
sealed class AlertController
{
    /// <summary>The alerts' state for the panel and the taskbar (bell, quiet lines, countdowns).</summary>
    public AlertUIState UI { get; private set; } = AlertUIState.Idle;
    /// <summary>When the engine wants its next check (null = no timer).</summary>
    public DateTimeOffset? NextWake { get; private set; }
    public bool Mirroring { get; private set; }
    /// <summary>The alert posts Windows refused on their last try (<c>Show:level COMException 0x…</c>; the notifier's):
    /// the panel's "An alert couldn't be shown" with <i>Copy report</i>, until an alert of that group is posted.</summary>
    public ValueSet<string> FailedSteps
    {
        get;
        set
        {
            if (value.Equals(field)) return;
            field = value;
            Changed?.Invoke();
        }
    } = [];
    /// <summary><see cref="UI"/> or <see cref="FailedSteps"/> changed (an alert came up or ended, a mute started or ran
    /// out).</summary>
    public event Action? Changed;
    /// <summary>Whether this PC can add treatments now (following with <i>Can add treatments</i>): the notifications then
    /// offer <i>Treatment</i> (elsewhere Add treatment couldn't open; the click already opens the panel).</summary>
    public Func<bool> CanLog { get; set; } = () => false;
    /// <summary><i>Treatment</i> was chosen on the side's alert: Add treatment answering it.</summary>
    public Action<AlertSide>? OpenAddTreatment { get; set; }
    /// <summary>Whether her <i>Alert sources</i> answer still holds (<c>PumpRings</c>): while its pump isn't the one in use
    /// or its data stopped, every alert rings as set.</summary>
    public Func<AlertSettings, bool> RingsHold { get; set; } = _ => true;

    AlertEngine engine;
    AlertMirror mirror = new();
    readonly TimeSource clock;
    readonly AlertStateStoring store;
    readonly AlertNotifying notifier;
    readonly WakeScheduling wake;
    readonly LastWord? lastWord;
    /// <summary>The time zone now: the night alerts' hours are read in it.</summary>
    readonly Func<TimeZoneInfo> zone;
    readonly bool wearersOwn;

    /// <summary>When Mute all ends as last seen (null = off): its end by itself gets one "Alerts back on" log
    /// line.</summary>
    DateTimeOffset? muteAllSeen;
    /// <summary>#128: readings stamped at or before this don't feed the rules (set when monitoring ends, gone when a source
    /// starts).</summary>
    DateTimeOffset? fence;
    /// <summary>The source read when Sukrara ended (#353), until the app says what is set up now
    /// (<see cref="SourceStarted"/>).</summary>
    SourceBefore? before;
    /// <summary>For how long (s) Sukrara was closed before this run, and when this run began.</summary>
    readonly double closed;
    readonly DateTimeOffset opened;
    /// <summary>How long (s) after saying so the PC may take to sleep. Windows doesn't say when a sleep was called
    /// off.</summary>
    const double SleepsWithin = 120;
    /// <summary>The PC said that it goes to sleep: for how long it had slept and been awake by then (s). The notice for a
    /// stopped Sukrara stays away until it has slept, is said to be awake, or <see cref="SleepsWithin"/> is over; null = it
    /// isn't going to.</summary>
    (double Asleep, double Awake)? sleeping;
    double Awake => (clock.Monotonic ?? clock.Now.TimeIntervalSince1970) - (clock.Asleep ?? 0);
    /// <summary>Sukrara ended while it read a source, and nothing has ended that since: a follow whose key can't be read
    /// yet still counts.</summary>
    public bool ResumesSource { get; private set; }
    /// <summary>Whose readings no data counts for, across relaunches (<see cref="AlertState.Source"/>).</summary>
    string? source;
    /// <summary>The source in use was set up anew then (picked, another person, back in one used before) and hasn't
    /// answered since, also across relaunches: a sensor it kept that had ended by then is an earlier one's.</summary>
    public DateTimeOffset? Anew { get; private set; }
    /// <summary>The newest reading judged, with the source's own time: the engine's moves back with this PC's clock (#353,
    /// #355).</summary>
    GlucoseSample? heard;
    /// <summary><see cref="heard"/> as it was when Sukrara ended, for the source that goes on
    /// (<see cref="Knew"/>).</summary>
    GlucoseSample? heardBefore;
    /// <summary>How long the PC had slept in all at the last input (null = not known).</summary>
    double? asleep;
    /// <summary>#195 (SPEC §1 "Showing an alert"): the newest reading (what an alert up shows), what each group's
    /// notification says about it (its look when last posted), when each group last rang, and the groups the person
    /// dismissed or clicked away: those stay away until the next ring (an update or a silent show never brings them
    /// back).</summary>
    GlucoseSample? latest;
    /// <summary>The age <see cref="latest"/> turns old at (<c>GraphReading.Stale</c>, null = 5 min): the shown value ages as
    /// the card's (#216).</summary>
    double? stale;
    readonly Dictionary<AlertGroup, AlertLiveValue.Shown> shownLook = [];
    readonly Dictionary<AlertGroup, DateTimeOffset> rangAt = [];
    readonly HashSet<AlertGroup> dismissed = [];
    /// <summary>The engine's own next check (the wake is this or a shown value's next freshness step, the
    /// earlier).</summary>
    DateTimeOffset? engineWake;
    /// <summary>An update held back by the guard after a ring: when it may be posted (the PC wakes then).</summary>
    DateTimeOffset? deferredAt;
    /// <summary>SPEC §8: the wearer's pump alarms on this follower (<see cref="PumpAlarms"/>), and whether this PC follows
    /// someone now (only then do they run).</summary>
    readonly PumpAlerts pumpAlerts;
    bool pumpFollowing;
    /// <summary>SPEC §10: <i>Sensor ended</i> on this PC, and what its source last said of the sensor's end (null = nothing
    /// now).</summary>
    readonly SensorEndedNotice sensorEnded;
    SensorEndNow? sensorEnd;
    /// <summary>The sensor's life as the source says it, and as last given to the rules: with whether its end is
    /// disproved.</summary>
    SensorWindow? window;
    SensorWindow? judged;
    /// <summary>When the PC last woke, for a moment too (Windows wakes by itself): the readings get their time from
    /// there.</summary>
    long? wokeAt;
    /// <summary>When the newest reading came, on this PC's clock as it is now: <see cref="latest"/> keeps the source's own
    /// time, which is ahead of a clock set back since.</summary>
    DateTimeOffset? newest;
    /// <summary>SPEC §9: the unexplained-high checklist on her own PC, and her pump's set (null = she uses no
    /// pump).</summary>
    readonly HighCheck highCheck;
    PumpSetNow? pumpSet;
    /// <summary>Whether <see cref="pumpSet"/> was heard since launch: until then the checklist keeps what it showed instead
    /// of reading "no pump" and taking it away (a relaunch's readings can come before the pump).</summary>
    bool pumpSetHeard;
    /// <summary>The glucose this PC alerts on is someone else's: her <i>Alert sources</i> and the unexplained-high checklist
    /// are her own glucose's only (SPEC §2 "Alert sources", §9).</summary>
    public bool FollowsSomeoneElse { get; private set; }
    /// <summary>The wearer's newest firing per group, shown here or not (Unmute / Repeat as usual shows it
    /// again).</summary>
    ValueMap<AlertGroup, AlertFiring> mirrored = ValueMap<AlertGroup, AlertFiring>.Empty;

    /// <param name="settings">The rules in use now.</param>
    /// <param name="clock">The time.</param>
    /// <param name="store">What survives a relaunch.</param>
    /// <param name="notifier">Shows and rings.</param>
    /// <param name="wake">Its timer.</param>
    /// <param name="lastWord">Tells when Sukrara itself died; null = nobody does.</param>
    /// <param name="zone">The time zone now; null = this PC's.</param>
    /// <param name="wearersOwn">The rules are the wearer's own phone's (SPEC §2): never on a PC, only in the contracts'
    /// timelines.</param>
    public AlertController(
        AlertSettings settings, TimeSource clock, AlertStateStoring store, AlertNotifying notifier, WakeScheduling wake,
        LastWord? lastWord = null, Func<TimeZoneInfo>? zone = null, bool wearersOwn = false)
    {
        (this.clock, this.store, this.notifier, this.wake) = (clock, store, notifier, wake);
        this.lastWord = lastWord;
        this.zone = zone ?? (() => TimeZoneInfo.Local);
        this.wearersOwn = wearersOwn;
        opened = clock.Now;
        var saved = store.Load();
        (engine, var effects) = AlertEngine.Restore(
            saved?.Engine, Context(settings), clock.Now);
        before = engine.TakeSource();
        if (saved?.Engine.LastNow is { } last) closed = Math.Max(0, clock.Now.TimeIntervalSince(last));
        ResumesSource = before != null;
        source = saved?.Source;
        Anew = saved?.Anew;
        heard = saved?.Heard ?? saved?.Engine.Recent?.LastOrDefault();
        heardBefore = heard;
        if (saved?.Mirror is { } m)
        {
            mirror = new AlertMirror(m);
            mirror.Sanitize(clock.Now);
            mirrored = saved.Mirrored;
        }
        fence = saved?.Fence;
        latest = engine.Context.Latest;
        newest = latest?.At;
        dismissed = [.. saved?.Dismissed ?? []];
        pumpAlerts = new PumpAlerts(saved?.Pump);
        // what was up was a follow's: it ends only when the follow's state says this PC no longer follows
        pumpFollowing = saved?.Pump?.Up.Count > 0;
        sensorEnded = new SensorEndedNotice(saved?.SensorEnded);
        highCheck = new HighCheck(saved?.HighCheck);
        lastWord?.Opened();
        Run(effects);
        // what was up shows again without sound (unless dismissed), an alarm nobody had answered too
        PresentPump(pumpAlerts.Resume());
        if (engine.MovedBack > 0) sensorEnded.ShiftBack((long)engine.MovedBack);
        PresentSensorEnded(sensorEnded.Resume());
        PresentHigh(highCheck.Resume());
    }

    AlertContext Context(AlertSettings settings) =>
        new() { Settings = settings, TimeZone = zone(), WearersOwn = wearersOwn };

    public AlertSettings Settings => engine.Settings;

    /// <summary>The groups whose alert the person dismissed (#195).</summary>
    public ValueList<AlertGroup> DismissedGroups => dismissed.AsSet();

    /// <summary>The settings an alert rings with here: her <i>Alert sources</i> only on her own glucose; following someone
    /// else every alert rings as the rules decide (SPEC §2 "Alert sources"), and so with an answer that no longer holds
    /// (<see cref="RingsHold"/>).</summary>
    public AlertSettings RingSettings
    {
        get
        {
            var s = engine.Settings;
            return FollowsSomeoneElse || s.Rings.Count > 0 && !RingsHold(s) ? s with { Rings = [] } : s;
        }
    }

    /// <summary>Whether the glucose this PC alerts on is someone else's now: the alerts ring as the rules decide and the
    /// checklist goes (SPEC §2 "Alert sources", §9).</summary>
    public void SetFollowsSomeoneElse(bool on)
    {
        if (on == FollowsSomeoneElse) return;
        FollowsSomeoneElse = on;
        EvaluateHigh();
    }

    // MARK: inputs

    /// <summary>The newest reading the PC has (also an old one at launch: "no data" is measured from it), old from
    /// <paramref name="stale"/> (its <c>GraphReading.Stale</c>: the source's cadence and delay; null = 5 min), which only the
    /// shown value's look reads. <paramref name="answered"/>: the source said it in this run; false = it may be the one
    /// stored from before (a follow's, shown before the wearer is heard). One this PC had judged before it opened rings
    /// nothing again: only no data counts from it (#353).</summary>
    public void Reading(Reading r, double? stale = null, bool answered = true)
    {
        // still on its way from a follow or source that ended: it can't arm no data again (#128)
        if (r.T <= fence) return;
        var sample = new GlucoseSample(r);
        NoteClock();
        // also what only the rules take for the newest: they move their times back with this PC's clock, and the alert they
        // ring for a reading must not name the value from before (the Mac still does, 2026-12-24: don't "correct" this back)
        if (!(sample.At < latest?.At) || !(sample.At < engine.Context.Latest?.At))
        {
            latest = sample;
            this.stale = stale;
            if (notifier is Notifier n) n.Stale = stale;
        }
        if (!answered && engine.Kept is { } kept && Knew(sample))
        {
            newest = Newer(newest, kept.At);
            Handle(new AlertInput.Kept(kept));
            RefreshValues();
            return;
        }
        // later than this PC's clock (set back since) a reading counts as taken now, but not the same one again: a follow
        // hands on its last with every change
        if (engine.Context.Latest != null && sample.At > clock.Now && sample.At == heard?.At && sample.Mgdl == heard.Mgdl)
        {
            Handle(new AlertInput.Tick());
            RefreshValues();
            return;
        }
        if (!(sample.At < heard?.At)) heard = sample;
        // one dated after now counts as taken now (SPEC §1 "The clock")
        newest = Newer(newest, sample.At < clock.Now ? sample.At : clock.Now);
        if (Mirroring)
            foreach (var side in mirror.Reading(sample, Settings, clock.Now)) BackInRange(side);
        Handle(new AlertInput.Reading(sample));
        RefreshValues();
    }

    static DateTimeOffset Newer(DateTimeOffset? a, DateTimeOffset b) => a > b ? a.Value : b;

    /// <summary><paramref name="r"/> is no news to the rules: not newer than the last reading from before Sukrara opened,
    /// nor that one corrected. By the source's own times: this PC's clock set back since moved the engine's, and the stored
    /// one would pass for new.</summary>
    bool Knew(GlucoseSample r) =>
        heardBefore is { } last && (r.At < last.At || r.At == last.At && r.Mgdl == last.Mgdl);

    public void Treatments(ValueList<AlertTreatment> list) => Handle(new AlertInput.Treatments(list));

    public void Sensor(SensorWindow? window)
    {
        this.window = window;
        Judge();
    }

    /// <summary>The rules get the sensor's life, and that another sensor is on once its readings have shown it
    /// (<c>SensorEndedNotice.Disproves</c>).</summary>
    void Judge()
    {
        var w = window is null ? null : window with { Disproved = sensorEnded.Disproves(sensorEnd, NewestRead) };
        judged = w;
        Handle(new AlertInput.Sensor(w));
    }

    /// <summary>The reading source started (following someone, a source set up on this PC, whether or not it has answered):
    /// no data counts from now until a reading, also with none ever. A source already running keeps its start, across
    /// relaunches too (<c>AlertEngine.SourceStart</c>); <see cref="ResetMonitoring"/> forgets it.
    /// <paramref name="who"/>: the source and whose readings (null = not known yet: the account can't be read); what was
    /// kept of another one before a relaunch (its mutes, its last reading) is never this one's.</summary>
    public void SourceStarted(string? who = null)
    {
        if (who != null && source != null && source != who) ResetMonitoring();
        source = who ?? source;
        // a new source (a join, Juggluco reached): its backfill counts, so no fence (#128)
        fence = null;
        if (engine.Context.SourceStart != null) return;
        if (before == null) Anew = clock.Now;
        var since = engine.SourceStart(before, clock.Now);
        var last = before?.Last;
        // the source is asked before no data rings; the time from this run's start on is the source's to answer
        double? closed = before == null ? null : this.closed;
        before = null;
        Handle(new AlertInput.Source(since, last, closed));
    }

    /// <summary>The source in use has answered with a reading or a sensor: what it says of its sensor is now's.</summary>
    public void SourceAnswered()
    {
        if (Anew == null) return;
        Anew = null;
        Save();
    }

    /// <summary>The rules in use changed (Swift's <c>settings(_:)</c>).</summary>
    public void SetSettings(AlertSettings s)
    {
        if (s == engine.Settings) return;
        Handle(new AlertInput.Settings(s));
        EvaluatePump();
    }

    /// <summary>Following a wearer whose alerts this PC mirrors (settings source "wearer"): only no-data runs
    /// here.</summary>
    public void SetMirroring(bool on)
    {
        if (on == Mirroring) return;
        Mirroring = on;
        if (!on)
        {
            foreach (var g in AlertGroup.AllCases)
                if (g != AlertGroup.NoData && mirror.IsShowing(g)) Remove(g);
            mirror.ForgetShown();
            mirrored = ValueMap<AlertGroup, AlertFiring>.Empty;
        }
        Handle(new AlertInput.Scope(on ? AlertScope.NoDataOnly : AlertScope.All));
        // after a relaunch: the wearer's alerts that were up show again without sound, as this PC's own do, and follow the
        // readings again; else they stay with the value from before (the Mac still leaves them, 2026-12-24)
        if (on)
            foreach (var g in ValueGroups)
                if (mirror.IsShowing(g) && mirrored.GetValueOrDefault(g) is { } f)
                    Present(f, sound: false, Category(f.Kind), mirror.IsEscalated(g));
    }

    // MARK: the unexplained-high checklist (SPEC §9)

    /// <summary>Her pump's set (null = she uses no pump): from <i>I use an insulin pump</i>, the pump and the set
    /// log.</summary>
    public void SetPumpSet(PumpSetNow? p)
    {
        if (p == pumpSet && pumpSetHeard) return;
        pumpSet = p;
        pumpSetHeard = true;
        EvaluateHigh();
    }

    /// <summary>She dismissed or clicked it away: it stays away for the rest of the high.</summary>
    void HighCheckSeen()
    {
        highCheck.Seen();
        notifier.Answered(AlertNotificationIDs.HighCheckID);
        Save();
    }

    /// <summary>On this PC's own rules and her own glucose only (a PC that follows someone else, mirroring or not, never
    /// asks them about "your bolus, your set": SPEC §9): her boluses, its Mute all.</summary>
    void EvaluateHigh()
    {
        if (!pumpSetHeard) return;
        var boluses = engine.Context.Treatments.Where(t => t.Kind == TreatmentKind.RapidInsulin).Select(t => t.At);
        var effects = highCheck.Evaluate(
            RingSettings, Mirroring || FollowsSomeoneElse ? null : pumpSet, boluses,
            muteAllUntil: engine.MuteAllEnd(clock.Now), now: clock.Now, zone: zone());
        PresentHigh(effects);
        if (effects.Count > 0) Save();
    }

    void PresentHigh(IEnumerable<HighCheckEffect> effects)
    {
        foreach (var e in effects)
        {
            switch (e)
            {
                case HighCheckEffect.Ask { Quiet: var quiet }: notifier.PostHighCheck(sound: !quiet); break;
                case HighCheckEffect.Resume: notifier.PostHighCheck(sound: false); break;
                case HighCheckEffect.Clear: notifier.ClearHighCheck(); break;
            }
        }
    }

    // MARK: *Sensor ended* (SPEC §10)

    /// <summary>What the source says now of its sensor's end (null = nothing, which changes nothing), with every change of
    /// the sensor, the source or the wearer's status.</summary>
    public void SensorEnd(SensorEndNow? now)
    {
        if (now is { SourceStart: { } start } && wokeAt > start) now = now with { SourceStart = wokeAt };
        if (now == sensorEnd) return;
        sensorEnd = now;
        EvaluateSensorEnded();
    }

    /// <summary>The person dismissed or clicked it away: it stays away until it rings again.</summary>
    void SensorEndedSeen()
    {
        sensorEnded.Seen();
        notifier.Answered(AlertNotificationIDs.SensorEndedID);
        Save();
    }

    /// <summary>Until when it is held without sound: no data is off now, by the night rule or by the day's alone (0 = it
    /// isn't).</summary>
    long NoDataOffUntil => Settings.NoDataOffUntil(clock.Now, zone());

    static long Epoch(DateTimeOffset t) => (long)t.TimeIntervalSince1970;

    /// <summary>With every input (a reading, Mute all, the settings, the timer) and every word of the source.</summary>
    void EvaluateSensorEnded()
    {
        var was = sensorEnded.Saved;
        PresentSensorEnded(sensorEnded.Evaluate(
            sensorEnd, NewestRead, on: Settings.On && Settings.SensorEnded, muteAllUntil: PumpMuteAll,
            now: Epoch(clock.Now), quietUntil: NoDataOffUntil));
        if (sensorEnd != null || was != null) ScheduleWake();
        if (sensorEnded.Saved != was) Save();
        if (judged is { } j && j.Disproved != sensorEnded.Disproves(sensorEnd, NewestRead)) Judge();
    }

    /// <summary>Also the last one from before Sukrara opened (<c>AlertEngine.Kept</c>): this PC has read that
    /// sensor.</summary>
    long? NewestRead => new[] { newest, engine.Kept?.At }.Max() is { } at ? Epoch(at) : null;

    void PresentSensorEnded(SensorEndedNotice.Effect? effect)
    {
        var sure = sensorEnded.Saved?.Sure ?? true;
        switch (effect)
        {
            case SensorEndedNotice.Effect.Ring: notifier.PostSensorEnded(sure, sound: true); break;
            case SensorEndedNotice.Effect.Show: notifier.PostSensorEnded(sure, sound: false); break;
            case SensorEndedNotice.Effect.Clear: notifier.ClearSensorEnded(); break;
        }
    }

    // MARK: the wearer's pump alarms (SPEC §8)

    /// <summary>Whether this PC follows a Sukrara now: only then do the wearer's pump alarms ring here. Stopping (or another
    /// person, <see cref="ResetMonitoring"/>) takes every one away.</summary>
    public void SetPumpFollowing(bool on)
    {
        if (on == pumpFollowing) return;
        pumpFollowing = on;
        if (!on) PresentPump(pumpAlerts.ClearAll());
        Save();
    }

    /// <summary>The wearer's newest pump event as alarms open now (<c>NoPump</c>: the wearer has no pump any
    /// more).</summary>
    public void PumpAlarms(PumpAlarmsNow now)
    {
        if (!pumpFollowing) return;
        pumpAlerts.Feed(now);
        EvaluatePump();
    }

    /// <summary>The person dismissed or clicked away the pump alarm of <paramref name="kind"/>: it stays away until its next
    /// ring.</summary>
    void PumpSeen(PumpAlertKind kind)
    {
        pumpAlerts.Seen(kind);
        notifier.Answered(AlertNotificationIDs.PumpNotificationID(kind));
        Save();
    }

    /// <summary>The kinds this PC sounds now (none while its alerts are off), with its Mute all.</summary>
    void EvaluatePump()
    {
        if (!pumpFollowing) return;
        PresentPump(pumpAlerts.Evaluate(Settings.On ? Settings.Pump : [], PumpMuteAll, now: Epoch(clock.Now)));
        ScheduleWake();
        Save();
    }

    /// <summary>This PC's Mute all end as epoch s (0 = off; <c>long.MaxValue</c> = until turned off), the rules' or the
    /// mirror's.</summary>
    long PumpMuteAll =>
        new[] { engine.MuteAllEnd(clock.Now), mirror.MuteAllEnd(clock.Now) }.Max() is not { } end ? 0
        : end >= Mutes.MuteAllForever ? long.MaxValue : Epoch(end);

    void PresentPump(IEnumerable<PumpAlertEffect> effects)
    {
        foreach (var e in effects)
        {
            switch (e)
            {
                case PumpAlertEffect.Ring { Cause: var cause }: notifier.PostPump(e.Kind, cause, sound: true); break;
                case PumpAlertEffect.Show { Cause: var cause }: notifier.PostPump(e.Kind, cause, sound: false); break;
                case PumpAlertEffect.Clear: notifier.ClearPump(e.Kind); break;
            }
        }
    }

    // MARK: the wearer's alerts

    /// <summary>An alert event of the wearer's phone (PROTOCOL-v2 "Alerts"). No data is always this PC's own.</summary>
    public void WearerAlert(AlertPayload p)
    {
        if (!Mirroring || !Settings.On || AlertKind.FromRawValue(p.Kind) is not { } kind || kind == AlertKind.NoData)
            return;
        NoteClock();
        var at = DateTimeOffset.FromUnixTimeSeconds(p.At);
        if (p.Fires || p.Shows)
        {
            var firing = new AlertFiring(
                p.Id, kind, at, p.Threshold ?? Settings[kind].Threshold, N: p.Count, Treated: p.Treatments,
                Reading: p.Sgv is { } sgv
                    ? new GlucoseSample(DateTimeOffset.FromUnixTimeSeconds(p.T ?? p.At), sgv, p.Rate) : null);
            mirrored = mirrored.With(kind.Group, firing);
            // #39: the wearer's very low nobody answered there, when this PC takes escalations
            var escalated = p.Fires && p.Esc != null && Settings.Escalation.Follow;
            if (p.Fires && mirror.Fire(kind, p.Id, at, escalated))
            {
                if (escalated) notifier.Log(AlertLog.Escalated(kind));
                Present(firing, sound: true, Category(kind), escalated || mirror.IsEscalated(kind.Group));
            }
            // #195: the wearer's alert on screen again without sound (back out of range, a milder kind)
            else if (p.Shows && mirror.Show(kind, p.Id, at)) Present(firing, sound: false, Category(kind));
        }
        else if (p.Answered)
        {
            // answered on the wearer's phone: shown again plain, without sound
            if (mirror.Answered(kind) is { } id && mirrored.GetValueOrDefault(kind.Group) is { } f && f.Id == id)
            {
                notifier.Log(AlertLog.Answered(kind));
                notifier.Answered(AlertNotificationIDs.NotificationID(kind.Group));
                Present(f, sound: false, Category(kind));
            }
        }
        else if (mirror.Clear(kind, p.Id)) Remove(kind.Group);
        Save();
        ExpireMirror();
    }

    // MARK: the person's answers

    /// <summary>A person's action from a notification, the panel or the menu: the one way in for every
    /// answer.</summary>
    public void Perform(AlertAction action)
    {
        var now = clock.Now;
        NoteClock();
        if (LogLine(action, Settings, now) is { } line) notifier.Log(line);
        switch (action)
        {
            case AlertAction.Mute { Side: var side, Minutes: var minutes }:
                var until = now.AddingTimeInterval(minutes * 60);
                if (mirror.Mute(side, until)) Remove(side.MainKind.Group);
                Handle(new AlertInput.Mute(side, minutes));
                notifier.PostMuted(side, until, MutedCategory(side));
                break;
            case AlertAction.RemindLess { Side: var side }:
                mirror.RemindLess(side, Settings.NotificationActions.RelaxMin);
                Handle(new AlertInput.RemindLess(side));
                Reshow(side);
                break;
            case AlertAction.Unmute { Side: var side }:
                notifier.RemoveMuted(side);
                ShowAgain(mirror.Unmute(side, now));
                Handle(new AlertInput.Unmute(side));
                break;
            case AlertAction.RemindAsUsual { Side: var side }:
                var shownAgain = ShowAgain(mirror.RemindAsUsual(side, now));
                var fired = Handle(new AlertInput.RemindAsUsual(side))
                    .Any(e => e is AlertEffect.Fire { Firing: var f } && f.Kind.Side == side);
                if (!shownAgain && !fired) Reshow(side);
                break;
            case AlertAction.MuteAll { Until: var end }:
                foreach (var g in mirror.MuteAll(end)) Remove(g);
                Handle(new AlertInput.MuteAll(end));
                EvaluatePump();
                // also what these don't take away: nothing sounds on this PC until then (SPEC §2)
                notifier.SilenceAll();
                break;
            case AlertAction.UnmuteAll:
                foreach (var id in mirror.UnmuteAll(now)) ShowAgain(id);
                Handle(new AlertInput.UnmuteAll());
                // a pump alarm Mute all held rings now (SPEC §8)
                EvaluatePump();
                break;
            case AlertAction.Reshow { Side: var side }: Reshow(side); break;
            case AlertAction.Treatment { Side: var side }:
                Reshow(side);
                OpenAddTreatment?.Invoke(side);
                break;
            case AlertAction.Dismissed { Side: var side, Firing: var firing }: Dismissed(side, firing); break;
            case AlertAction.PumpSeen { Kind: var kind }: PumpSeen(kind); break;
            case AlertAction.SensorEndedSeen: SensorEndedSeen(); break;
            case AlertAction.HighCheckSeen: HighCheckSeen(); break;
            default: throw new ArgumentOutOfRangeException(nameof(action), action, null);
        }
    }

    /// <summary>The event log's line for <paramref name="action"/> (<see cref="AlertLog"/>); null for one that changes
    /// nothing (<c>Reshow</c>).</summary>
    public static string? LogLine(AlertAction action, AlertSettings settings, DateTimeOffset now) => action switch
    {
        AlertAction.Mute a => AlertLog.Muted(a.Side, a.Minutes),
        AlertAction.Unmute a => AlertLog.Unmuted(a.Side),
        AlertAction.RemindLess a => AlertLog.RemindLess(a.Side, settings.NotificationActions.RelaxMin),
        AlertAction.RemindAsUsual a => AlertLog.RemindAsUsual(a.Side),
        AlertAction.MuteAll a => AlertLog.AllMuted(a.Until, now),
        AlertAction.UnmuteAll => AlertLog.AllUnmuted,
        _ => null,
    };

    /// <summary>Shows <paramref name="side"/>'s notification again without sound, as it is now (SPEC §2: Windows removes a
    /// notification once one of its actions is used): the alert still up, in its current category (after <i>Repeat less</i>
    /// with <i>Repeat as usual</i>), this PC's own or the wearer's; with no alert up, the muted note while the side is
    /// muted.</summary>
    void Reshow(AlertSide side)
    {
        var group = side.MainKind.Group;
        // the person acted on it: its sound ends, and it is in the list
        notifier.Answered(AlertNotificationIDs.NotificationID(group));
        dismissed.Remove(group);
        if (engine.Showing(group) is { } own && own.Kind.Side == side)
            Present(own, sound: false, Category(own.Kind));
        else if (Mirroring && mirror.IsShowing(group) && mirrored.GetValueOrDefault(group) is { } f
            && f.Kind.Side == side)
            Present(f, sound: false, Category(f.Kind));
        else if (new[] { engine.Snoozes.MuteEnd(side, clock.Now), mirror.Snoozes.MuteEnd(side, clock.Now) }.Max()
            is { } muted)
            notifier.PostMuted(side, muted, MutedCategory(side));
    }

    /// <summary>The person dismissed or clicked away <paramref name="side"/>'s alert (#195; <paramref name="firing"/> = the
    /// notification's, null = whichever is up): it stays away until its next ring.</summary>
    void Dismissed(AlertSide side, string? firing)
    {
        var g = side.MainKind.Group;
        if (OnScreen(g) is not { } f || f.Kind.Side != side || firing != null && firing != f.Id) return;
        notifier.Answered(AlertNotificationIDs.NotificationID(g));
        dismissed.Add(g);
        ScheduleWake();
        Save();
    }

    /// <summary>Shows the wearer's firing <paramref name="id"/> with sound (Unmute / Repeat as usual on a mirrored alert):
    /// true = posted.</summary>
    bool ShowAgain(string? id)
    {
        if (!Mirroring || id == null || mirrored.Values.FirstOrDefault(f => f.Id == id) is not { } f) return false;
        Present(f, sound: true, Category(f.Kind));
        return true;
    }

    // MARK: what the app tells beside the readings

    /// <summary>A line in <i>Recent activity</i>.</summary>
    public void Note(string line) => notifier.Log(line);

    /// <summary>Settings › Alerts › Send test alert: a real notification titled "Test" (the engine and its mutes don't see
    /// it).</summary>
    /// <param name="shown">Whether Windows took it; a refusal can also come after it did.</param>
    public void SendTest(AlertKind kind, Action<bool>? shown = null) => notifier.PostTest(kind, shown);

    /// <summary>Why no data comes now (LibreView's maintenance, from the app model): the no-data alert's words say it; its
    /// timing never changes (docs/45).</summary>
    public void SetWhy(Func<AlertText.Why?> why)
    {
        if (notifier is Notifier n) n.Why = why;
    }

    /// <summary>A LibreView maintenance window ahead: its one quiet heads-up an hour before
    /// (<see cref="Notifier.ScheduleMaintenance"/>).</summary>
    public void ScheduleMaintenance(MaintenanceWindow w, DateTimeOffset now) =>
        (notifier as Notifier)?.ScheduleMaintenance(w, now);

    /// <summary>Monitoring dropped without the person stopping it (the wearer stopped sharing, the follow broke): a passive
    /// notification says why. null = monitoring is back (or the person ended it): the note goes.</summary>
    public void MonitoringStopped(string? reason) => notifier.MonitoringStopped(reason);

    /// <summary>Stopped following, following someone new, or moved between a wearer and Juggluco: the readings this PC
    /// watches are someone else's (#6), so it starts fresh: nothing measures "no data" from the old readings, their alerts
    /// go, and this PC's Mute all and side mutes end too (a "Mute all until you turn it off" set for one person must not
    /// silence the next one's very lows). A <i>Settings from</i> change is the same person: <see cref="SetMirroring"/>
    /// keeps them.</summary>
    public void ResetMonitoring()
    {
        foreach (var g in AlertGroup.AllCases) Remove(g);
        foreach (var side in AlertSide.AllCases) notifier.RemoveMuted(side);
        rangAt.Clear();
        dismissed.Clear();
        latest = null;
        newest = null;
        before = null;
        ResumesSource = false;
        source = null;
        Anew = null;
        heard = null;
        heardBefore = null;
        var now = clock.Now;
        if (engine.MuteAllEnd(now) != null || mirror.MuteAllEnd(now) != null || engine.Snoozes.Active(now).Count > 0
            || mirror.Snoozes.Active(now).Count > 0)
            notifier.Log(AlertLog.FreshState);
        var snapshot = new AlertEngine.Snapshot
        {
            Episodes = [],
            Snoozes = SideSnoozes.None,
            LastNow = engine.TakeSnapshot().LastNow,
        };
        (engine, var effects) = AlertEngine.Restore(
            snapshot, Context(Settings) with { Scope = engine.Context.Scope }, now);
        PresentPump(pumpAlerts.ClearAll());
        PresentSensorEnded(sensorEnded.Clear());
        sensorEnd = null;
        window = null;
        judged = null;
        mirror = new AlertMirror();
        mirrored = ValueMap<AlertGroup, AlertFiring>.Empty;
        muteAllSeen = null;
        // what is still on its way from the old source can't arm no data again (#128); the next source's start clears it
        fence = now;
        Run(effects);
    }

    /// <summary>The timer fired, the PC woke, or the clock changed.</summary>
    public void Tick()
    {
        Handle(new AlertInput.Tick());
        RefreshValues();
        EvaluatePump();
    }

    /// <summary>The PC goes to sleep: Sukrara isn't dead while it can't run, so nothing may say so. What still comes in the
    /// second or two until it sleeps doesn't schedule it again; waking does.</summary>
    public void WillSleep()
    {
        sleeping = (clock.Asleep ?? 0, Awake);
        lastWord?.Remove();
        ScheduleWake();
    }

    /// <summary>The PC is awake.</summary>
    public void DidWake()
    {
        sleeping = null;
        Tick();
    }

    /// <summary>It has slept since it said so, or doesn't sleep after all.</summary>
    void NoteWaking()
    {
        if (sleeping is not { } since) return;
        if (clock.Asleep - since.Asleep > 1 || Math.Abs(Awake - since.Awake) >= SleepsWithin) sleeping = null;
    }

    /// <summary>Quitting: no timer outlives the controller, and until when it ran is kept (<see cref="closed"/>). Without
    /// Sukrara nothing alerts, which the person knows who quits it.</summary>
    public void Stop()
    {
        SessionEnds();
        wake.Schedule(null, () => { });
        lastWord?.Closed();
    }

    /// <summary>Windows ends Sukrara: the person signs out, or the PC shuts down or restarts (an update at night). The
    /// notice for a stopped Sukrara stays: a PC that comes back without it must not look as if someone were
    /// watching.</summary>
    public void SessionEnds()
    {
        NoteClock();
        Save();
    }

    // MARK: engine

    ValueList<AlertEffect> Handle(AlertInput input)
    {
        NoteClock();
        var effects = engine.Handle(input, clock.Now, clock.Monotonic);
        if (input is AlertInput.Reading { Sample: var r }) highCheck.Reading(r);
        Run(effects);
        ExpireMirror();
        EvaluateHigh();
        EvaluateSensorEnded();
        return effects;
    }

    /// <summary>A clock set back moves the engine's kept times and this PC's mutes on the wearer's alerts alike; another
    /// time zone moves the night.</summary>
    void NoteClock()
    {
        if (zone() is var here && !here.Equals(engine.Context.TimeZone)) engine.Moved(here);
        var back = engine.ObserveClock(clock.Now, clock.Monotonic);
        if (back > 0)
        {
            mirror.ShiftBack(back);
            newest = newest?.AddingTimeInterval(-back);
            sensorEnded.ShiftBack((long)back);
            if (sensorEnd is { SaidAt: { } said } && said != long.MaxValue)
                sensorEnd = sensorEnd with { SaidAt = said - (long)back };
            Anew = Anew?.AddingTimeInterval(-back);
        }
        NoteWaking();
        NoteSleep();
    }

    /// <summary>The PC slept since the last input: the source is only asked again now, and no data waits for it (#353,
    /// <c>AlertEngine.Slept</c>). Read from the clocks and not from the wake notice, which can come after the timer that was
    /// due meanwhile.</summary>
    void NoteSleep()
    {
        if (clock.Asleep is not { } slept) return;
        var was = asleep;
        asleep = slept;
        if (!(slept - was > 60)) return;
        // nor does a sensor past its end have ended because no reading came meanwhile (#343)
        wokeAt = Epoch(clock.Now);
        if (sensorEnd != null) sensorEnd = sensorEnd with { SourceStart = wokeAt };
        engine.Slept(slept - was!.Value, clock.Now);
    }

    /// <summary>This PC's Mute all on the wearer's alerts ran out (the timer, or any input that comes first): the wearer's
    /// newest alerts still up show at once.</summary>
    void ExpireMirror()
    {
        var shown = mirror.Expire(clock.Now);
        foreach (var id in shown) ShowAgain(id);
        if (shown.Count > 0) Save();
    }

    void Run(IReadOnlyList<AlertEffect> effects)
    {
        // a timed Mute all that ran out by itself, logged before what it lets ring (Unmute all ends it early: no line)
        var allEnd = engine.MuteAllEnd(clock.Now);
        if (muteAllSeen <= clock.Now && allEnd == null) notifier.Log(AlertLog.AllBack);
        muteAllSeen = allEnd;
        var scheduled = false;
        foreach (var effect in effects)
        {
            switch (effect)
            {
                case AlertEffect.Fire { Firing: var f }: Present(f, sound: true, Category(f.Kind)); break;
                case AlertEffect.Resume { Firing: var f }: Present(f, sound: false, Category(f.Kind)); break;
                // the episode's alert on screen again without sound, unless the person dismissed it (then the next ring)
                case AlertEffect.Show { Firing: var f }: Present(f, sound: false, Category(f.Kind)); break;
                case AlertEffect.Clear { Firing: var f }: Remove(f.Kind.Group); break;
                // while mirroring, this PC's Mute of the wearer's alerts is the mirror's to end: the rules here run only no
                // data, and would take a fall they don't judge for one that is over (the Mac still does, 2026-12-24: don't
                // "correct" this back)
                case AlertEffect.Back { Side: var side } when !Mirroring || side == AlertSide.NoData:
                    BackInRange(side);
                    break;
                case AlertEffect.Schedule { At: var at }:
                    engineWake = at;
                    scheduled = true;
                    break;
            }
        }
        if (scheduled) ScheduleWake();
        RefreshUI();
        Save();
        FollowUp();
    }

    /// <summary><paramref name="side"/>'s Mute / Repeat less ended by the margin.</summary>
    void BackInRange(AlertSide side)
    {
        notifier.Log(AlertLog.Back(side));
        notifier.RemoveMuted(side);
    }

    /// <summary>While the app hasn't said what is set up, the last run's source counts for as long as any source has to
    /// answer: a crash right after opening must not go unnoticed, and a PC with nothing set up must not ring.</summary>
    DateTimeOffset? UnnamedUntil =>
        before != null && opened.AddingTimeInterval(LastWord.Margin) is var end && end > clock.Now ? end : null;

    /// <summary>Moves the notice for a stopped Sukrara to where it belongs now.</summary>
    void FollowUp()
    {
        if (sleeping == null) lastWord?.Follow(engine, UnnamedUntil == null ? null : before, closed);
    }

    /// <summary>Wakes at the engine's next check, or earlier at a shown value's next freshness step (its time, then the
    /// ring).</summary>
    void ScheduleWake()
    {
        var now = Epoch(clock.Now);
        var values = ValueGroups.Any(g => shownLook.ContainsKey(g) && !dismissed.Contains(g));
        var step = values && latest is { } r ? AlertLiveValue.NextStep(r, clock.Now, stale) : null;
        var held = deferredAt > clock.Now ? deferredAt : null;
        // a pump alarm held by Mute all rings when it ends (SPEC §8)
        var pump = pumpAlerts.NextCheckAt(PumpMuteAll, now);
        // the readings stop without a word: the moment *Sensor ended* can be told (SPEC §10)
        var ended = Settings.On && Settings.SensorEnded
            ? sensorEnded.NextCheckAt(sensorEnd, NewestRead, PumpMuteAll, now, NoDataOffUntil) : null;
        // the sleep it spoke of never came: the notice for a stopped Sukrara is put back
        DateTimeOffset? stays = sleeping is { } since
            ? clock.Now.AddingTimeInterval(Math.Max(0, SleepsWithin - Math.Abs(Awake - since.Awake))) : null;
        static DateTimeOffset? Date(long? t) => t is { } s ? DateTimeOffset.FromUnixTimeSeconds(s) : null;
        var at = new[]
        {
            engineWake, step, held, Date(pump), Date(ended), stays, lastWord == null ? null : UnnamedUntil,
        }.Min();
        NextWake = at;
        wake.Schedule(at, Tick);
    }

    /// <summary>The groups whose alert shows the newest reading (#195).</summary>
    static readonly ValueList<AlertGroup> ValueGroups = [AlertGroup.Level, AlertGroup.Rate];

    /// <summary>Posts <paramref name="f"/> (<paramref name="sound"/> false: a resume, a silent show or an action's re-post):
    /// a silent one never brings back what the person dismissed; a ring does. A level or rate alert shows the newest reading
    /// (#195).</summary>
    void Present(AlertFiring f, bool sound, string category, bool escalated = false)
    {
        var g = f.Kind.Group;
        if (!sound && dismissed.Contains(g)) return;
        if (sound) dismissed.Remove(g);
        // her Alert sources (SPEC §2): a ring they quiet is a new alert shown without sound
        var rings = sound && RingSettings.At(clock.Now, zone()).Ring(f.Kind) != AlertRing.Silent;
        if (rings) rangAt[g] = clock.Now;
        // Sukrara lives and says it itself
        if (rings && f.Kind == AlertKind.NoData) lastWord?.Remove();
        var shown = g != AlertGroup.NoData && latest is { } r && !(f.Reading?.At >= r.At) ? f with { Reading = r } : f;
        notifier.Post(shown, rings, category, escalated);
        if (shown.Reading is { } of) shownLook[g] = AlertLiveValue.Look(of, clock.Now, stale);
        else shownLook.Remove(g);
    }

    /// <summary><paramref name="g"/>'s alert goes (the rules ended it, a Mute, a reset).</summary>
    void Remove(AlertGroup g)
    {
        notifier.Clear(g);
        shownLook.Remove(g);
    }

    /// <summary>The alert of <paramref name="g"/> on screen now (this PC's own, or the wearer's mirrored one), or
    /// null.</summary>
    AlertFiring? OnScreen(AlertGroup g) =>
        engine.Showing(g) ?? (Mirroring && mirror.IsShowing(g) ? mirrored.GetValueOrDefault(g) : null);

    /// <summary>#195: every alert up shows the newest reading, posted again without sound when what it says changed enough
    /// (<see cref="AlertLiveValue"/>: the value, the arrow, LO / HI or the freshness step changed; never right after it
    /// rang). One the person dismissed stays away; no data keeps its last value (a new reading ends it).</summary>
    void RefreshValues()
    {
        if (latest is not { } r) return;
        var now = clock.Now;
        var held = deferredAt;
        deferredAt = null;
        foreach (var g in ValueGroups)
        {
            if (dismissed.Contains(g) || OnScreen(g) is not { } f || !shownLook.TryGetValue(g, out var shown)) continue;
            if (f.Reading?.At > r.At) continue;
            var next = AlertLiveValue.Look(r, now, stale);
            if (!AlertLiveValue.Changed(shown, next)) continue;
            DateTimeOffset? rang = rangAt.TryGetValue(g, out var t) ? t : null;
            if (!AlertLiveValue.Due(shown, next, rang, now))
            {
                // it just rang: the update waits for the end of the guard (a wake then, not the next step)
                var end = t.AddingTimeInterval(AlertLiveValue.AfterRing);
                if (!(deferredAt < end)) deferredAt = end;
                continue;
            }
            notifier.Post(
                f with { Reading = r }, sound: false, Category(f.Kind), escalated: Mirroring && mirror.IsEscalated(g));
            shownLook[g] = next;
        }
        if (deferredAt != held) ScheduleWake();
    }

    /// <summary>This PC's Mute of each side on the wearer's mirrored alerts, in force at
    /// <paramref name="t"/>.</summary>
    public ValueMap<AlertSide, DateTimeOffset> MirroredSideMutes(DateTimeOffset t) =>
        AlertSide.AllCases.Where(s => mirror.Snoozes.MuteEnd(s, t) != null)
            .ToValueMap(s => s, s => mirror.Snoozes.MuteEnd(s, t)!.Value);

    /// <summary>Recomputes <see cref="UI"/> (also from the panel's countdown, so an ended mute disappears).</summary>
    public void RefreshUI()
    {
        var state = engine.UIState(clock.Now);
        if (Mirroring)
            state = state with
            {
                MuteAllUntil = state.MuteAllUntil ?? mirror.MuteAllEnd(clock.Now),
                Quiets = [.. state.Quiets, .. MirroredQuiets(state.Quiets)],
            };
        if (state == UI) return;
        UI = state;
        Changed?.Invoke();
    }

    /// <summary>The sides of the wearer's alerts this PC mutes or repeats less, without a line in
    /// <paramref name="told"/>: what holds them is the mirror, whatever the rules here say.</summary>
    IEnumerable<AlertUIState.QuietSide> MirroredQuiets(ValueList<AlertUIState.QuietSide> told)
    {
        var rules = engine.SettingsInForce(clock.Now);
        return
            from p in mirror.Snoozes.All.InSideOrder(p => p.Key)
            let kind = p.Key.MainKind
            let muted = mirror.Snoozes.MuteEnd(p.Key, clock.Now) is { } until ? new QuietReason.SideMuted(until) : null
            where told.All(q => q.Side != p.Key) && (muted != null || p.Value.IsRelaxed)
            select new AlertUIState.QuietSide(
                kind, IsOn: false, muted, p.Value.RelaxMin, CanRelax: !p.Value.IsRelaxed && rules.CanRelax(kind));
    }

    string Category(AlertKind kind)
    {
        var relaxed = engine.Snoozes.RelaxMin(kind.Side) > 0 || mirror.Snoozes.RelaxMin(kind.Side) > 0;
        // the repeat in force now: at night the night's
        return AlertNotificationIDs.Category(kind, engine.SettingsInForce(clock.Now), relaxed, CanLog());
    }

    string MutedCategory(AlertSide side) => AlertNotificationIDs.MutedCategory(side, CanLog());

    void Save()
    {
        var snapshot = engine.TakeSnapshot();
        // ended again before the app said what is set up: the next run still knows
        if (snapshot.SourceStart == null && before is { } was)
            snapshot = snapshot with { SourceStart = was.Start, SourceDelivered = was.Delivered };
        store.Save(new AlertState
        {
            Engine = snapshot,
            Mirror = mirror.Saved,
            Mirrored = mirrored,
            Fence = fence,
            Dismissed = dismissed.Count == 0 ? null : [.. dismissed],
            Pump = pumpAlerts.Snapshot.Up.Count == 0 ? null : pumpAlerts.Snapshot,
            SensorEnded = sensorEnded.Saved,
            HighCheck = highCheck.Saved == new HighCheck.State() ? null : highCheck.Saved,
            Source = source,
            Anew = Anew,
            Heard = heard,
        });
    }
}

/// <summary>Wakes the alert engine at a time (<c>Schedule(null, …)</c> cancels). The app uses <see cref="TaskWake"/>; tests
/// record the date and call <c>Tick()</c> themselves.</summary>
interface WakeScheduling
{
    void Schedule(DateTimeOffset? at, Action fire);
}

/// <summary>One wait until the date. The clock is looked at every few seconds: it may be set, and .NET's own timers don't
/// count the time the PC sleeps (<see cref="Sleep.For"/> does), so an alert due "in 20 min" would come 20 minutes awake
/// later.</summary>
sealed class TaskWake(TimeSource? clock = null, Func<double, CancellationToken, Task>? sleep = null) : WakeScheduling
{
    const double MaxStep = 15;
    readonly TimeSource clock = clock ?? new SystemClock();
    readonly Func<double, CancellationToken, Task> sleep = sleep ?? Sleep.For;
    MainTask? task;

    public void Schedule(DateTimeOffset? at, Action fire)
    {
        task?.Cancel();
        task = null;
        if (at is not { } date) return;
        task = MainActor.Start(async stop =>
        {
            for (var left = date.TimeIntervalSince(clock.Now); left > 0; left = date.TimeIntervalSince(clock.Now))
                await sleep(Math.Min(MaxStep, left), stop);
            stop.ThrowIfCancellationRequested();
            fire();
        });
    }
}
