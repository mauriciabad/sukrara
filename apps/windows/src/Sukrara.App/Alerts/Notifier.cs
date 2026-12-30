// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What the alert controller asks of the notification layer.</summary>
interface AlertNotifying
{
    /// <summary>A follower's notification for the wearer's pump alarm (SPEC §8): <paramref name="kind"/>'s headline,
    /// <paramref name="cause"/>'s words; <paramref name="sound"/> false = shown again without sound (another cause, a
    /// relaunch).</summary>
    void PostPump(PumpAlertKind kind, PumpAlarm cause, bool sound);
    void ClearPump(PumpAlertKind kind);
    /// <summary><i>Sensor ended</i> (SPEC §10): <paramref name="sure"/> false = only that no readings come past the last
    /// end known; <paramref name="sound"/> false = shown again without sound (a relaunch).</summary>
    void PostSensorEnded(bool sure, bool sound);
    void ClearSensorEnded();
    /// <summary>The unexplained-high checklist (SPEC §9): <paramref name="sound"/> false = shown without sound (a
    /// relaunch, or her Alert sources quiet highs).</summary>
    void PostHighCheck(bool sound);
    void ClearHighCheck();
    /// <summary>Posts <paramref name="firing"/>, replacing its group's notification. <paramref name="sound"/> false = a
    /// silent re-show after a relaunch. <paramref name="escalated"/> (#39): the wearer's very low nobody answered there:
    /// "· no response", like an alarm.</summary>
    void Post(AlertFiring firing, bool sound, string category, bool escalated = false);
    void Clear(AlertGroup group);
    /// <summary>The silent "Lows muted / Until 10:42" note with Unmute (<paramref name="category"/>: with Treatment first
    /// or not, <see cref="AlertNotificationIDs.MutedCategory"/>).</summary>
    void PostMuted(AlertSide side, DateTimeOffset until, string category);
    void RemoveMuted(AlertSide side);
    /// <summary>Settings › Alerts › Send test alert: <paramref name="kind"/>'s notification with its sound and alarm
    /// level, titled "Test", with only <i>Stop</i> (it mutes nothing) and its own identifier (it never replaces a real
    /// alert). <paramref name="shown"/>: whether Windows took it; a refusal can also come after it did.</summary>
    void PostTest(AlertKind kind, Action<bool>? shown = null);
    /// <summary>One important notification without a sound, so that Windows asks the person now whether it may show them, and not at the
    /// first alert, maybe in the night.</summary>
    void AskImportant();
    /// <summary>An <see cref="AlertLog"/> line for the event log (a mute, an unmute, Mute all and its end…).</summary>
    void Log(string line);
    /// <summary>The passive "Sukrara stopped monitoring" note with why (<paramref name="reason"/>, the panel's line); null
    /// removes it.</summary>
    void MonitoringStopped(string? reason);
    /// <summary>The person answered the notification <paramref name="id"/> (<see cref="AlertNotificationIDs"/>), on it or
    /// anywhere else: its sound stops and it no longer stays on screen. The Mac needs no such call: there the notification
    /// plays the sound.</summary>
    void Answered(string id);
    /// <summary><i>Mute all</i>: nothing sounds on this PC any more, whatever it is for (SPEC §2). What stays up (a pump's
    /// alarm, <i>Sensor ended</i>, the checklist, a test) stays in the list.</summary>
    void SilenceAll();
}

/// <summary>How a notification comes (the Mac's <c>UNNotificationInterruptionLevel</c>).</summary>
enum InterruptionLevel
{
    /// <summary>Only in the notification center's list: never a banner.</summary>
    Passive,
    /// <summary>A banner for some seconds; <i>Do not disturb</i> holds it back.</summary>
    Active,
    /// <summary>The same as an important notification: through <i>Do not disturb</i>, if the person allows it.</summary>
    TimeSensitive,
    /// <summary>Like an alarm: on screen until it is answered, its sound again and again; Windows lets alarms through
    /// <i>Do not disturb</i>.</summary>
    Alarm,
}

/// <summary>What a notification says and how it comes (the Mac's <c>UNNotificationContent</c>).</summary>
sealed record NotificationContent(string Title, string Body, InterruptionLevel Level)
{
    /// <summary>Its buttons (<see cref="Notifier.Categories"/>); "" = none.</summary>
    public string Category { get; init; } = "";
    /// <summary>What an answer brings back: whose alert it is.</summary>
    public ValueMap<string, string> UserInfo { get; init; } = ValueMap<string, string>.Empty;
    /// <summary>What Windows sounds as it shows it; <see cref="AlertSound.None"/> also while Sukrara plays a sound of its
    /// own for it. Never an <see cref="AlertSound.Pack"/>.</summary>
    public AlertSound Sound { get; init; } = AlertSound.None;
    /// <summary>The lengths <i>Mute</i>'s list offers (minutes), the chosen one first; empty = no list.</summary>
    public ValueList<int> MuteChoices { get; init; } = [];
    public AlertPicture? Picture { get; init; }
}

/// <summary>A notification to post, replacing the one with its <paramref name="Id"/>. <paramref name="At"/>: Windows shows
/// it then, also with Sukrara closed; null = now.</summary>
sealed record NotificationRequest(string Id, NotificationContent Content, DateTimeOffset? At = null);

/// <summary>Why Windows refused a notification: never anything of what it said.</summary>
sealed record NotificationError(string Domain, int Code)
{
    public NotificationError(Exception e) : this(e.GetType().Name, e.HResult) { }

    public override string ToString() => $"{Domain} 0x{Code:X8}";
}

/// <summary>The part of Windows' notifications the notifier uses (tests record requests instead of posting).</summary>
interface NotificationPosting
{
    /// <summary>Posts <paramref name="request"/>. <paramref name="done"/> gets Windows' answer on the UI thread: null =
    /// taken, else why it refused. A refusal can also come after a null: Windows takes some and only then says no.
    /// </summary>
    void Add(NotificationRequest request, Action<NotificationError?> done);
    /// <summary>Takes what these ids show away, from the screen too.</summary>
    void RemoveDelivered(params IReadOnlyList<string> ids);
    /// <summary>Calls off what is waiting for its time (<see cref="NotificationRequest.At"/>) under these ids.</summary>
    void RemoveScheduled(params IReadOnlyList<string> ids);
    /// <summary>What Windows does with a notification now, asked at each ring.</summary>
    NotificationState State { get; }
}

/// <summary>A button of a notification. <paramref name="Foreground"/>: it brings Sukrara forward.</summary>
sealed record NotificationAction(string Id, string Title, bool Foreground = false)
{
    /// <summary>An address Windows opens when it is pressed, without Sukrara: for a notice that comes when Sukrara can't run.
    /// null = the answer goes to Sukrara.</summary>
    public Uri? Link { get; init; }
}

/// <summary>A kind of notification by its buttons. <paramref name="Dismissal"/>: the person closing it reaches the
/// app.</summary>
sealed record NotificationCategory(string Id, ValueList<NotificationAction> Actions, bool Dismissal);

/// <summary>Builds the alert notifications: self-contained text in the person's language, the pack's sound, the actions'
/// category, like an alarm where the settings say so.
/// <para>Sukrara plays its own sounds (<see cref="AlertPlaying"/>) while the notification itself is silent, so an answer
/// stops them at once. Never two sounds for one alert: either Sukrara plays, or Windows does. And never none because
/// something failed: a sound that can't be played makes the notification ring with Windows' alarm.</para></summary>
sealed class Notifier : AlertNotifying
{
    public const string SideKey = "side";
    public const string FiringKey = "firing";
    /// <summary>A pump alarm's notification: its kind (<see cref="PumpAlertKind"/>).</summary>
    public const string PumpKey = "pump";
    /// <summary>The unexplained-high checklist's notification (SPEC §9): its value is
    /// <see cref="HighCheckSide"/>.</summary>
    public const string HighCheckKey = "highCheck";
    public const string HighCheckSide = "high_check";
    /// <summary><i>Sensor ended</i>'s notification (SPEC §10): its value is <see cref="SensorEndedSide"/>.</summary>
    public const string SensorEndedKey = "sensorEnded";
    public const string SensorEndedSide = "sensor_ended";
    /// <summary>The one "Sukrara stopped monitoring" note (a new one replaces it).</summary>
    public const string MonitoringStoppedID = "app.mauri.sukrara.monitoring-stopped";
    /// <summary>The maintenance heads-up's ids start with this (one per window, by its start).</summary>
    public const string MaintenanceID = "app.mauri.sukrara.maintenance-ahead";

    const string TestCategory = "app.mauri.sukrara.test";
    /// <summary><i>Sukrara stopped monitoring</i>, rung: Sukrara runs and plays its sound, so its × has to reach it.</summary>
    const string StoppedCategory = "app.mauri.sukrara.stopped";
    const string StoppedName = "stopped_monitoring";

    readonly NotificationPosting center;
    readonly AlertPlaying player;
    readonly AlertText text;
    readonly TimeSource clock;
    readonly Func<AlertSettings> settings;
    readonly Func<bool> throughFocus;
    readonly Func<GlucoseUnit> unit;
    readonly Func<Bands> bands;
    readonly Func<TimeZoneInfo> zone;

    /// <summary>Why no data comes now, when the source knows and it isn't an error (LibreView's maintenance): the no-data
    /// alert's words say it (contracts/alerts/copy.json <c>why</c>); its timing never changes. Set by the app
    /// model.</summary>
    public Func<AlertText.Why?> Why { get; set; } = () => null;
    /// <summary>The age the newest reading turns old at (<c>GraphReading.Stale</c>, null = 5 min): the body's value ages as
    /// the card's. Set by the alert controller with each reading.</summary>
    public double? Stale { get; set; }
    /// <summary>The bug-report log: which alert was posted or cleared, never a value.</summary>
    public Action<string>? EventLog { get; init; }
    /// <summary>The notification under this id rings, by whose sound: nothing is told of a ring that nobody can
    /// hear.</summary>
    public Action<string, HeardBy>? OnHeard { get; init; }
    /// <summary>The notification under this id, told as heard for its turn was certain, didn't sound after all. Windows is
    /// about to ring it instead, which <see cref="OnHeard"/> tells.</summary>
    public Action<string>? OnTurnLost { get; init; }
    /// <summary><see cref="FailedSteps"/> changed: the panel's "An alert couldn't be shown".</summary>
    public Action<ValueSet<string>>? OnFailedSteps { get; init; }

    readonly Dictionary<AlertKind, int> lastVariant = [];
    /// <summary>The alert posts Windows refused on their last try, each with its error (<c>Show:level COMException
    /// 0x…</c>, the plain re-post <c>Plain:level …</c>; never a value), until an alert of that group is posted.</summary>
    readonly Dictionary<string, string> failed = [];

    /// <summary>What each notification id shows now. <c>Turn</c> counts its posts and clears: Windows' answer to an older
    /// one never re-posts over what came since.</summary>
    sealed class Shown
    {
        public int Turn;
        /// <summary>Its last post; null = cleared.</summary>
        public NotificationRequest? Last;
        /// <summary>Counts its rings: a sound that fails late rings again only for the ring it was for.</summary>
        public int Ring;
        /// <summary>It rang and nobody has answered it yet.</summary>
        public bool Unanswered;
        /// <summary>It rang like an alarm and nobody has answered: it stays on screen, also when its value is
        /// updated.</summary>
        public bool Standing;
        /// <summary>How it last rang, to ring so again on speakers that come later.</summary>
        public (AlertSound Sound, AlertTurn Turn, InterruptionLevel Level, Answer Done)? Rang;
        /// <summary>Sukrara's own sound for it couldn't be played.</summary>
        public bool Unheard;
    }

    readonly Dictionary<string, Shown> shown = [];

    /// <param name="center">Windows' notifications.</param>
    /// <param name="player">Plays Sukrara's own sounds.</param>
    /// <param name="settings">The alert settings now.</param>
    /// <param name="text">The words; null = the person's language.</param>
    /// <param name="clock">The time; null = the PC's.</param>
    /// <param name="unit">The glucose unit now (<c>general.unit</c>): the body writes the value in it.</param>
    /// <param name="bands">The person's glucose ranges now: the picture's colour.</param>
    /// <param name="throughFocus">The person lets every alert through <i>Do not disturb</i> (schema
    /// <c>alerts.throughFocus</c>, #184): read at each post.</param>
    /// <param name="zone">The time zone now, where the night alerts' hours are read; null = this PC's.</param>
    public Notifier(
        NotificationPosting center, AlertPlaying player, Func<AlertSettings> settings, AlertText? text = null,
        TimeSource? clock = null, Func<GlucoseUnit>? unit = null, Func<Bands>? bands = null,
        Func<bool>? throughFocus = null, Func<TimeZoneInfo>? zone = null)
    {
        (this.center, this.player, this.settings) = (center, player, settings);
        this.text = text ?? AlertText.Preferred();
        this.clock = clock ?? new SystemClock();
        this.unit = unit ?? (() => GlucoseUnit.Mgdl);
        this.bands = bands ?? (() => new Bands());
        this.throughFocus = throughFocus ?? (() => false);
        this.zone = zone ?? (() => TimeZoneInfo.Local);
        player.OutputFound += RingUnheard;
    }

    // MARK: ringing

    Shown Of(string id) => shown.TryGetValue(id, out var s) ? s : shown[id] = new Shown();

    /// <summary>Posts <paramref name="request"/>, ringing <paramref name="sound"/>: Sukrara's own sound with a silent
    /// notification, or the notification with Windows' sound.</summary>
    void Ring(NotificationRequest request, AlertSound sound, AlertTurn turn, Answer done)
    {
        var id = request.Id;
        var level = request.Content.Level;
        var s = Of(id);
        s.Unanswered = true;
        s.Standing = level == InterruptionLevel.Alarm;
        (s.Rang, s.Unheard) = ((sound, turn, level, done), false);
        var ring = ++s.Ring;
        // the last ring's, if it still sounds
        player.Stop(id);
        var windows = sound is AlertSound.Pack ? AlertSound.System : sound;
        if (sound is AlertSound.Pack { Name: var name } && center.State.OursSounds(level))
        {
            string? atOnce = null;
            var posted = false;
            windows = AlertSound.None;
            player.Play(
                id, name, s.Standing, turn, heard: () => OnHeard?.Invoke(id, HeardBy.Sukrara), failed: unplayed =>
                {
                    EventLog?.Invoke($"sound not played, Windows rings: {unplayed.Why}");
                    s.Unheard |= s.Ring == ring;
                    if (unplayed.Told) OnTurnLost?.Invoke(id);
                    if (posted) LetWindowsRing(id, ring, done);
                    else atOnce = unplayed.Why;
                });
            if (atOnce != null) windows = AlertSound.Alarm;
            posted = true;
        }
        // the person chose no sound for it: it is told by being shown
        Add(request with { Content = request.Content with { Sound = windows } }, done, tells: sound is AlertSound.NoSound);
    }

    /// <summary>The sound of the ring number <paramref name="ring"/> of <paramref name="id"/> failed after its notification
    /// was posted: the notification comes again as it is now, with Windows' alarm. Not once it was answered or is gone:
    /// then nothing has to sound any more.</summary>
    void LetWindowsRing(string id, int ring, Answer done)
    {
        var s = Of(id);
        if (s.Ring != ring || !s.Unanswered || s.Last is not { } last) return;
        // a value update since then was silent: it rings now
        var level = last.Content.Level == InterruptionLevel.Passive ? InterruptionLevel.Active : last.Content.Level;
        Add(last with { Content = last.Content with { Sound = AlertSound.Alarm, Level = level } }, done);
    }

    /// <summary>There are speakers, or other ones: an alarm that nobody has answered and that couldn't be heard rings there,
    /// for it sounds until it is answered. So does one that Windows sounds: posted while there were none, it may never have
    /// sounded. An alert that sounds once had its moment and never comes late.</summary>
    void RingUnheard()
    {
        foreach (var s in shown.Values.ToList())
        {
            if (s is not { Standing: true, Last: { } up, Rang: var (sound, turn, level, done) }) continue;
            if (s.Unheard || up.Content.Sound != AlertSound.None)
                Ring(up with { Content = up.Content with { Level = level } }, sound, turn, done);
        }
    }

    /// <summary>A post without a sound of its own. Under an alarm that nobody has answered it stays on screen, and Windows'
    /// sound, if that is what sounds, stays with it: a silent notification in its place would end it.</summary>
    NotificationRequest AsItStands(NotificationRequest request) =>
        Of(request.Id) is { Standing: true, Last.Content: var up }
            ? request with { Content = request.Content with { Level = up.Level, Sound = up.Sound } } : request;

    /// <summary>Windows' answer to a post. <paramref name="current"/>: nothing else was posted or cleared under its id
    /// since.</summary>
    delegate void Answer(NotificationError? error, bool current);

    /// <summary>Posts <paramref name="request"/> as it is, and remembers it as what its id shows.</summary>
    /// <param name="tells">Its being shown is a ring, also without a sound of Windows'.</param>
    void Add(NotificationRequest request, Answer done, bool tells = false)
    {
        var s = Of(request.Id);
        s.Last = request;
        var turn = ++s.Turn;
        center.Add(request, error =>
        {
            if (error == null && (tells || request.Content.Sound != AlertSound.None)
                && center.State.Sounds)
                OnHeard?.Invoke(request.Id, HeardBy.Windows);
            done(error, s.Turn == turn);
        });
    }

    /// <summary>A post whose refusal only goes to the event log (the test alert, the muted and stopped notes).</summary>
    Answer Noted(string what) => (error, _) =>
    {
        if (error != null) EventLog?.Invoke($"{what} not posted: {error}");
    };

    /// <summary>The notification <paramref name="id"/> goes, with its sound.</summary>
    void Remove(string id)
    {
        Quiet(id);
        var s = Of(id);
        s.Last = null;
        s.Turn++;
        center.RemoveDelivered(id);
    }

    void Quiet(string id)
    {
        player.Stop(id);
        var s = Of(id);
        (s.Unanswered, s.Standing) = (false, false);
    }

    public void Answered(string id)
    {
        if (Of(id).Unanswered) EventLog?.Invoke("answered: its sound stops");
        Quiet(id);
    }

    public void SilenceAll()
    {
        foreach (var id in shown.Keys.ToList()) Silence(id);
    }

    /// <summary>The notification <paramref name="id"/> sounds no more, whoever sounds it, and stays in the list. For an answer
    /// given elsewhere than on it: one that was given there (<see cref="Answered"/>) has ended it already, and it must not
    /// come back.</summary>
    public void Silence(string id)
    {
        var s = Of(id);
        if (!s.Unanswered) return;
        Quiet(id);
        // Windows' own sound ends only with another notification in its place, and an alarm leaves the screen
        if (s.Last is { } up && (up.Content.Level == InterruptionLevel.Alarm || up.Content.Sound != AlertSound.None))
            Add(up with
            {
                Content = up.Content with { Level = InterruptionLevel.Passive, Sound = AlertSound.None },
            }, Noted("silenced"));
    }

    /// <summary>How an alert that rings comes: like an alarm, important when the person lets every alert through
    /// <i>Do not disturb</i>, else as any notification (#184).</summary>
    InterruptionLevel Ringing(bool alarm) =>
        alarm ? InterruptionLevel.Alarm
        : throughFocus() && center.State.TimeSensitive is TimeSensitive.On or TimeSensitive.NotAsked ? InterruptionLevel.TimeSensitive
        : InterruptionLevel.Active;

    AlertSound SoundOf(AlertKind kind, AlertSettings s)
    {
        var sound = SoundLibrary.Pick(kind, s, last: lastVariant.TryGetValue(kind, out var n) ? n : null);
        if (sound is AlertSound.Pack { Name: var name }) lastVariant[kind] = name[^1] - '0';
        return sound;
    }

    static AlertTurn TurnOf(AlertKind kind) => kind switch
    {
        AlertKind.VeryLow => AlertTurn.VeryLow,
        AlertKind.Low => AlertTurn.Low,
        AlertKind.NoData => AlertTurn.NoData,
        _ => AlertTurn.Other,
    };

    // MARK: the glucose alerts

    AlertText Words => text with { Unit = unit(), Stale = Stale };

    public void Post(AlertFiring f, bool sound, string category, bool escalated = false)
    {
        // the rules in force now, the night's at night, and of those like an alarm only where her Alert sources leave it
        // (SPEC §1, §2): in this order, for the night's rules know nothing of her sources
        var s = settings().At(clock.Now, zone()).Ringing();
        var why = Why();
        var group = f.Kind.Group;
        var id = AlertNotificationIDs.NotificationID(group);
        var alarm = s[f.Kind].Alarm || escalated;
        var content = Plain(f, sound, alarm, escalated, why) with
        {
            // this PC is the one to update: *Update* comes first (copy.json `why: update`)
            Category = f.Kind == AlertKind.NoData && why is AlertText.Why.Update { ThisApp: true }
                ? category + AlertNotificationIDs.UpdateSuffix : category,
            UserInfo = Info((SideKey, f.Kind.Side.RawValue), (FiringKey, f.Id)),
            MuteChoices = s.MuteChoices,
            Picture = f.Reading is { } r
                ? new(AlertText.Look(r, clock.Now, Stale, unit()), Num.Int(r.Mgdl), bands()) : null,
        };
        var request = new NotificationRequest(id, content);
        void Done(NotificationError? error, bool current)
        {
            if (error == null)
            {
                Posted(group.RawValue);
                return;
            }
            NotPosted("Show", group.RawValue, error);
            if (current) PostPlain(f, sound, alarm, escalated);
        }
        if (sound) Ring(request, SoundOf(f.Kind, s), TurnOf(f.Kind), Done);
        else Add(AsItStands(request), Done);
        EventLog?.Invoke($"alert {f.Kind.RawValue} n={f.N} {(sound ? "posted" : "resumed silently")}");
    }

    /// <summary>The words of <paramref name="f"/> and how it comes, without what could be refused. A post without sound
    /// (its value updated, shown again silently, after an action or a relaunch, #195) never presents a banner again:
    /// passive, it only replaces what the list shows. But one that stands on screen until it is answered stays there with
    /// its new value.</summary>
    NotificationContent Plain(AlertFiring f, bool sound, bool alarm, bool escalated, AlertText.Why? why)
    {
        var words = Words;
        return new(
            words.Title(f, escalated, why), words.Body(f, clock.Now, why),
            sound ? Ringing(alarm)
            : Of(AlertNotificationIDs.NotificationID(f.Kind.Group)).Standing ? InterruptionLevel.Alarm
            : InterruptionLevel.Passive);
    }

    /// <summary>Windows refused the alert (0.14.1 on Android: an alert that failed was dropped silently): the same words
    /// again, plain, in the same place and with the same urgency, without what could have been refused (actions, picture).
    /// Refused too: listed, and the next alert of the group tries again. Its sound: Sukrara's own goes on, for it doesn't
    /// need the notification; when Windows was to sound it, it is Windows' again.</summary>
    void PostPlain(AlertFiring f, bool sound, bool alarm, bool escalated)
    {
        var id = AlertNotificationIDs.NotificationID(f.Kind.Group);
        var refused = Of(id).Last?.Content;
        var content = Plain(f, sound, alarm, escalated, Why()) with { Sound = refused?.Sound ?? AlertSound.None };
        Add(new NotificationRequest(id, content), (error, _) =>
        {
            if (error != null) NotPosted("Plain", f.Kind.Group.RawValue, error);
            else EventLog?.Invoke($"alert {f.Kind.RawValue} posted plain");
        });
    }

    /// <summary>An alert of the group <paramref name="of"/> (or that notice) was posted: what failed for it before
    /// goes.</summary>
    void Posted(string of)
    {
        var gone = failed.Remove($"Show:{of}") | failed.Remove($"Plain:{of}");
        if (gone) OnFailedSteps?.Invoke(FailedSteps);
    }

    /// <summary><paramref name="step"/> of the group or notice <paramref name="of"/> refused: written to the event log and
    /// listed (the step and Windows' error, never a value).</summary>
    void NotPosted(string step, string of, NotificationError error)
    {
        failed[$"{step}:{of}"] = error.ToString();
        EventLog?.Invoke($"alert {of} {(step == "Show" ? "not posted" : "plain not posted")}: {error}");
        OnFailedSteps?.Invoke(FailedSteps);
    }

    public ValueSet<string> FailedSteps => failed.Select(p => $"{p.Key} {p.Value}").ToValueSet();

    static ValueMap<string, string> Info(params IEnumerable<(string Key, string Value)> of) =>
        of.ToValueMap(p => p.Key, p => p.Value);

    public void Clear(AlertGroup group)
    {
        EventLog?.Invoke($"alert {group.RawValue} cleared");
        Remove(AlertNotificationIDs.NotificationID(group));
    }

    public void PostTest(AlertKind kind, Action<bool>? shown = null)
    {
        var s = settings();
        var f = TestFiring(kind, s[kind].Threshold, clock.Now);
        var id = $"test-{kind.RawValue}";
        void Done(NotificationError? error, bool current)
        {
            // it is nowhere on screen: nothing may go on sounding for it
            if (error != null && current) Quiet(id);
            if (error != null) EventLog?.Invoke($"test alert not posted: {error}");
            shown?.Invoke(error == null);
        }
        Ring(
            new NotificationRequest(id, new(
                text.TestTitle(f), L10n.T("This is how this alert looks and sounds. Nothing was muted or logged."),
                Ringing(s[kind].Alarm))
            { Category = TestCategory }),
            SoundOf(kind, s), AlertTurn.Other, Done);
        EventLog?.Invoke($"alert {kind.RawValue} test posted");
    }

    public void AskImportant() => Add(
        new NotificationRequest("ask-important", new(
            L10n.T("Allow important notifications for Sukrara"), L10n.T("Then its alerts come through Do not disturb."),
            InterruptionLevel.TimeSensitive)),
        Noted("ask-important"));

    /// <summary>The test notification's firing: a value just past the alert level, labelled as a test by its
    /// title.</summary>
    internal static AlertFiring TestFiring(AlertKind kind, double threshold, DateTimeOffset now)
    {
        (double Mgdl, double? Rate) at = kind switch
        {
            AlertKind.VeryLow or AlertKind.Low => (threshold - 6, -0.6),
            AlertKind.High or AlertKind.VeryHigh or AlertKind.ExtremelyHigh => (threshold + 12, 0.8),
            AlertKind.FallingFast => (120, -(threshold + 0.6)),
            AlertKind.RisingFast => (150, threshold + 0.4),
            _ => (110, null),
        };
        var read = kind == AlertKind.NoData ? now.AddingTimeInterval(-threshold * 60 - 300) : now;
        return new AlertFiring(
            "test", kind, now, threshold, N: 1, Treated: 0, Reading: new GlucoseSample(read, at.Mgdl, at.Rate));
    }

    public void Log(string line) => EventLog?.Invoke(line);

    // MARK: the notes

    /// <summary>Passive (no sound, no banner): a PC that stopped monitoring can't ring, so it says so once, in the
    /// notification center too. A click opens the panel (no actions), which shows the same line and its exits.</summary>
    public void MonitoringStopped(string? reason)
    {
        if (reason is null)
        {
            Remove(MonitoringStoppedID);
            return;
        }
        Add(
            new NotificationRequest(MonitoringStoppedID, new(
                L10n.T("Sukrara stopped monitoring"),
                $"{reason}\n{L10n.T("No glucose readings or alerts until it's back.")}", InterruptionLevel.Passive)),
            Noted("stopped note"));
        EventLog?.Invoke("monitoring stopped: notice posted");
    }

    /// <summary>The same note, rung as <i>No data</i> rings now: nobody alerts, and Sukrara couldn't mend it by
    /// itself.</summary>
    /// <param name="sound">False = every alert is muted: it is only shown.</param>
    public void RingStopped(string body, bool sound)
    {
        var s = settings().At(clock.Now, zone()).Ringing();
        var request = new NotificationRequest(MonitoringStoppedID, new(
            L10n.T("Sukrara stopped monitoring"), body,
            sound ? Ringing(s[AlertKind.NoData].Alarm) : InterruptionLevel.Passive)
        {
            Category = StoppedCategory,
        });
        PostNotice(request, sound, AlertKind.NoData, AlertTurn.NoData, s, StoppedName);
        EventLog?.Invoke($"monitoring stopped: {(sound ? "rung" : "notice posted")}");
    }

    public void PostMuted(AlertSide side, DateTimeOffset until, string category) => Add(
        new NotificationRequest(AlertNotificationIDs.MutedNotificationID(side), new(
            text.MutedTitle(side), text.MutedBody(Clock.Time(until)), InterruptionLevel.Passive)
        {
            Category = category,
            UserInfo = Info((SideKey, side.RawValue)),
        }),
        Noted("muted note"));

    public void RemoveMuted(AlertSide side) => Remove(AlertNotificationIDs.MutedNotificationID(side));

    /// <summary>The one quiet heads-up for a LibreView maintenance window ahead (docs/45;
    /// contracts/sources/librelinkup/status.json <c>notify_s</c>): scheduled <c>LibreViewStatus.NotifyBefore</c> before its
    /// start, passive and silent, under an id of its own per window so a window learned again replaces it (once per window,
    /// across restarts too). Only while that time is still ahead: a window learned later shows its line in the panel only.
    /// A click opens the panel.</summary>
    public void ScheduleMaintenance(MaintenanceWindow w, DateTimeOffset now)
    {
        var at = w.Start.AddingTimeInterval(-LibreViewStatus.NotifyBefore);
        if (at <= now) return;
        var (start, end) = (Clock.Time(w.Start), Clock.Time(w.End));
        Add(
            new NotificationRequest(
                MaintenanceNote(w),
                new(
                    L10n.F($"LibreView maintenance at {start}"),
                    L10n.F($"No glucose from LibreLinkUp from {start} to {end}. Readings come back by themselves after."),
                    InterruptionLevel.Passive),
                At: at),
            Noted("maintenance heads-up"));
        EventLog?.Invoke("maintenance heads-up scheduled");
    }

    static string MaintenanceNote(MaintenanceWindow w) => $"{MaintenanceID}.{w.Start.ToUnixTimeSeconds()}";

    /// <summary>The heads-up for <paramref name="w"/> doesn't come: it was moved, or its source isn't read any more.</summary>
    public void CallOffMaintenance(MaintenanceWindow w) => center.RemoveScheduled(MaintenanceNote(w));

    // MARK: the pump, the sensor's end, the checklist

    /// <summary>Posts one of the notices that ring with a pack's sound of <paramref name="kind"/>, or shows it again
    /// without sound. Refused, it is posted again plain, as an alert (<see cref="PostPlain"/>): only what is on screen can
    /// be answered. <paramref name="name"/>: in the list of what failed.</summary>
    void PostNotice(
        NotificationRequest request, bool sound, AlertKind kind, AlertTurn turn, AlertSettings s, string name)
    {
        void Done(NotificationError? error, bool current)
        {
            if (error == null)
            {
                Posted(name);
                return;
            }
            NotPosted("Show", name, error);
            if (!current || Of(request.Id).Last is not { Content: var c }) return;
            var plain = new NotificationContent(c.Title, c.Body, c.Level) { Sound = c.Sound };
            Add(new NotificationRequest(request.Id, plain), (again, _) =>
            {
                if (again != null) NotPosted("Plain", name, again);
                else EventLog?.Invoke($"alert {name} posted plain");
            });
        }
        if (sound) Ring(request, SoundOf(kind, s), turn, Done);
        else Add(AsItStands(request), Done);
    }

    /// <summary>A follower's notification for the wearer's pump alarm (SPEC §8): its own per kind, never through the
    /// glucose alerts' slots; the pack's no-data sound, no actions (the wearer acts on the pump); its dismissal reaches the
    /// app. The click opens the panel.</summary>
    public void PostPump(PumpAlertKind kind, PumpAlarm cause, bool sound)
    {
        PostNotice(
            new NotificationRequest(AlertNotificationIDs.PumpNotificationID(kind), new(
                text.PumpHeadline(kind), text.PumpBody(cause.Kind) ?? "",
                sound ? Ringing(alarm: false) : InterruptionLevel.Passive)
            {
                Category = AlertNotificationIDs.PumpCategory,
                UserInfo = Info((PumpKey, kind.RawValue)),
            }),
            sound, AlertKind.NoData, AlertTurn.Other, settings(), kind.RawValue);
        EventLog?.Invoke(
            $"pump alarm {kind.RawValue} {cause.Kind.RawValue} {(sound ? "posted" : "shown silently")}");
    }

    public void ClearPump(PumpAlertKind kind)
    {
        EventLog?.Invoke($"pump alarm {kind.RawValue} cleared");
        Remove(AlertNotificationIDs.PumpNotificationID(kind));
    }

    /// <summary><i>Sensor ended</i> (SPEC §10) rings as no data does on this PC, whose place it takes: its sound, and like
    /// an alarm if no data is; without sound when shown again or with no data off. No actions (a new sensor is started where
    /// it is read); the click opens the panel.</summary>
    public void PostSensorEnded(bool sure, bool sound)
    {
        // the night's own rule for no data holds here too
        var s = settings().At(clock.Now, zone()).Ringing();
        var rings = sound && s[AlertKind.NoData].On;
        PostNotice(
            new NotificationRequest(AlertNotificationIDs.SensorEndedID, new(
                text.SensorEnded(sure), text.SensorEndedBody(sure),
                rings ? Ringing(s[AlertKind.NoData].Alarm) : InterruptionLevel.Passive)
            {
                Category = AlertNotificationIDs.SensorEndedCategory,
                UserInfo = Info((SensorEndedKey, SensorEndedSide)),
            }),
            rings, AlertKind.NoData, AlertTurn.NoData, s, SensorEndedSide);
        EventLog?.Invoke($"sensor ended {(rings ? "posted" : "shown silently")}");
    }

    public void ClearSensorEnded()
    {
        EventLog?.Invoke("sensor ended cleared");
        Remove(AlertNotificationIDs.SensorEndedID);
    }

    /// <summary>The unexplained-high checklist (SPEC §9): at notification volume with the pack's high sound, or without
    /// sound; <i>Set changed</i> and <i>Turn off</i>; its dismissal reaches the app.</summary>
    public void PostHighCheck(bool sound)
    {
        PostNotice(
            new NotificationRequest(AlertNotificationIDs.HighCheckID, new(
                text.HighCheckTitle, text.HighCheckBody,
                sound ? InterruptionLevel.Active : InterruptionLevel.Passive)
            {
                Category = AlertNotificationIDs.HighCheckCategory,
                UserInfo = Info((HighCheckKey, HighCheckSide)),
            }),
            sound, AlertKind.High, AlertTurn.Other, settings(), HighCheckSide);
        EventLog?.Invoke($"high check {(sound ? "posted" : "shown silently")}");
    }

    public void ClearHighCheck()
    {
        EventLog?.Invoke("high check cleared");
        Remove(AlertNotificationIDs.HighCheckID);
    }

    // MARK: the buttons and their answers

    /// <summary>The categories (SPEC §2), actions in this order: <i>Repeat less</i> / <i>Repeat as usual</i>, then
    /// <i>Mute</i> (its length from a list); one whose repeats Repeat less wouldn't slow has Mute alone. The muted note:
    /// <i>Unmute</i> only (the person unmutes and mutes again for another length). Each also with <i>Treatment</i> first (a
    /// kind a treatment answers, on a PC that can add entries), which brings Sukrara forward with Add treatment, or with
    /// <i>Update</i> first (a follower's no data while this PC must update, docs/48). No title has an ellipsis (the owner's
    /// review, 2026-11-14).</summary>
    public static ValueList<NotificationCategory> Categories(AlertText text)
    {
        var treatment = new NotificationAction(AlertNotificationIDs.TreatmentAction, text.Treatment, Foreground: true);
        var update = new NotificationAction(AlertNotificationIDs.UpdateAction, text.Update, Foreground: true);
        var mute = new NotificationAction(AlertNotificationIDs.MuteAction, text.Mute);
        var less = new NotificationAction(AlertNotificationIDs.RemindLessAction, text.RemindLess);
        var usual = new NotificationAction(AlertNotificationIDs.RemindAsUsualAction, text.RemindAsUsual);
        var unmute = new NotificationAction(AlertNotificationIDs.UnmuteAction, text.Unmute);
        var open = new NotificationAction(NotificationResponse.Default, text.OpenSukrara, Foreground: true);

        // an alert's dismissal reaches the app (#195: dismissed, it stays away until its next ring)
        static IEnumerable<NotificationCategory> With(
            string id, bool dismissal, ValueList<NotificationAction> actions,
            params IEnumerable<(string Suffix, NotificationAction First)> firsts) =>
            firsts.Select(f => new NotificationCategory(id + f.Suffix, [f.First, .. actions], dismissal))
                .Prepend(new NotificationCategory(id, actions, dismissal));

        var treated = (AlertNotificationIDs.TreatmentSuffix, treatment);
        var updated = (AlertNotificationIDs.UpdateSuffix, update);
        return
        [
            .. With(AlertNotificationIDs.AlertCategory, true, [less, mute], treated, updated),
            .. With(AlertNotificationIDs.AlertRelaxedCategory, true, [usual, mute], treated, updated),
            .. With(AlertNotificationIDs.AlertMuteOnlyCategory, true, [mute], treated, updated),
            .. With(AlertNotificationIDs.MutedNoteCategory, false, [unmute], treated),
            // a pump alarm (SPEC §8) and *Sensor ended* (SPEC §10): no actions
            new(AlertNotificationIDs.PumpCategory, [], Dismissal: true),
            new(AlertNotificationIDs.SensorEndedCategory, [], Dismissal: true),
            new(
                AlertNotificationIDs.HighCheckCategory,
                [
                    new(AlertNotificationIDs.HighCheckChangedAction, text.HighCheckChanged),
                    new(AlertNotificationIDs.HighCheckOffAction, text.HighCheckOff),
                ],
                Dismissal: true),
            // a test: Windows keeps only an alarm with a button on screen, and its sound needs an end
            new(TestCategory, [new(NotificationResponse.Dismiss, text.Stop)], Dismissal: true),
            // Sukrara stopped (`LastWord`): its button starts it again, and Windows alone sounds it
            new(LastWord.Category, [open], Dismissal: false),
            new(StoppedCategory, [open], Dismissal: true),
            // an update that doesn't watch (`UpdateNotice`): its buttons need no Sukrara
            .. UpdateNotice.Categories(text),
        ];
    }

    /// <summary>The side whose <i>Treatment</i> was chosen (it opens Add treatment as an answer to the side's alert), or
    /// null for any other answer.</summary>
    public static AlertSide? Treatment(string actionID, AlertSide? side) =>
        actionID == AlertNotificationIDs.TreatmentAction ? side : null;

    /// <summary>The person's answer to a notification as an alert action, or null (a click on the body, no side).
    /// Mute without a length mutes for the default one; a length is clamped to the longest allowed; something that isn't a
    /// length changes nothing and shows the notification again (<see cref="AlertAction.Reshow"/>).</summary>
    public static AlertAction? Action(string actionID, AlertSide? side, string? typed, AlertSettings settings)
    {
        if (side is not { } of) return null;
        switch (actionID)
        {
            case AlertNotificationIDs.MuteAction:
                var input = typed?.Trim() ?? "";
                var minutes = input.Length == 0 ? settings.NotificationActions.MuteMin : Durations.Parse(input);
                return minutes is > 0 and var m
                    ? new AlertAction.Mute(of, Math.Min(m, (int)AlertLimits.LongestMuteMin)) : new AlertAction.Reshow(of);
            case AlertNotificationIDs.RemindLessAction: return new AlertAction.RemindLess(of);
            case AlertNotificationIDs.RemindAsUsualAction: return new AlertAction.RemindAsUsual(of);
            case AlertNotificationIDs.UnmuteAction: return new AlertAction.Unmute(of);
            default: return null;
        }
    }
}
