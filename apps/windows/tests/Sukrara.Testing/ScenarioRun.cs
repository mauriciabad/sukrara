// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.Testing;

/// <summary>SPEC §1 "On the wrist", for one phone: the alerts up on it (by group), the ones swiped away until their next
/// ring, the ones whose last ring found it locked with no unlock since, whether it is locked (it starts so: in a pocket)
/// and what its watches were last told. A restart changes none of it (a resume is no ring). Neither the Mac nor the PC has
/// a watch link of its own; the timelines hold the rule every phone's watches follow.</summary>
sealed class WristShade
{
    readonly Dictionary<AlertGroup, AlertKind> up = [];
    readonly HashSet<AlertGroup> swiped = [];
    readonly HashSet<AlertGroup> onWrist = [];
    bool locked = true;
    public ValueList<AlertKind> Said { get; set; } = [];

    public void Rang(AlertKind k)
    {
        swiped.Remove(k.Group);
        up[k.Group] = k;
        if (locked) onWrist.Add(k.Group);
        else onWrist.Remove(k.Group);
    }

    public void Shown(AlertKind k)
    {
        if (!swiped.Contains(k.Group)) up[k.Group] = k;
    }

    public void Gone(AlertKind k)
    {
        up.Remove(k.Group);
        onWrist.Remove(k.Group);
    }

    public void Swipe(AlertKind k)
    {
        swiped.Add(k.Group);
        Gone(k);
    }

    public void Lock(bool on)
    {
        locked = on;
        if (!on) onWrist.Clear(); // unlocked: the person saw it
    }

    public ValueList<AlertKind> Now => up.Where(p => onWrist.Contains(p.Key)).Select(p => p.Value).AsSet();
}

/// <summary>One run of a timeline (driver: SPEC §7): the wearer's phone and a follower's device, whatever they are made
/// of, and between them what the wearer's phone sends.</summary>
public sealed class ScenarioRun
{
    /// <summary>SPEC §1 "Imported readings": after so long (s) an imported reading goes out even if the source is
    /// silent.</summary>
    const int ImportedHold = 5 * 3600;
    const long PumpEveryS = 60;
    /// <summary>What the follower's lines begin with.</summary>
    const string FollowerSays = "follower ";

    readonly Scenario sc;
    readonly long t0;
    AlertSettings s = new();
    // the *Trend arrow* setting (`trend=`, #204) and whether the readings are a pump's (`source=`, #289): not alert
    // settings, they decide the readings' trend
    TrendSetting? trend; // null = nothing chosen
    bool pump;
    // the timeline's time (the monotonic clock); the wearer's own clock is `clock`, moved by `clock back` and `clock forward`,
    // the follower's is FollowerClock, moved by `follower clock back` and `follower clock forward`
    DateTimeOffset clock;
    DateTimeOffset real;
    double offset, followerOffset;
    DateTimeOffset FollowerClock => real.AddSeconds(followerOffset);
    // `follower offline|online`: nothing of the wearer's comes; `follower asleep|awake`: nor does it wake for anything
    bool offline, asleep;
    bool Reached => !offline && !asleep;
    // `follower alerts off|on`: its own switch, beside the wearer's
    bool followerOn = true;
    readonly List<(TreatmentKind Kind, DateTimeOffset At, bool Deleted)> treatments = [];
    readonly Dictionary<int, List<string>> got = [];

    readonly ScenarioDevice wearersApp;
    /// <summary><c>closed</c>: her app has no process until <c>restart</c>, so it hears nothing and nobody hears of it.</summary>
    bool closed;
    ScenarioDevice wearer => closed ? NoProcess.One : wearersApp;
    readonly ScenarioDevice follower;
    readonly Teller wearerTells;
    readonly Teller followerTells;
    // mirror: the rules the wearer's phone runs for its followers (no notification actions: what it publishes), with its
    // escalation of an unanswered very low (#39)
    AlertEngine shared;
    readonly EscalationWatch watch = new();

    // SPEC §1 "Imported readings": what Import history brought back on the wearer's phone that it hasn't sent yet, and
    // the time of the source's own newest reading
    readonly List<(long T, double Mgdl)> imports = [];
    long ownNewest;

    // SPEC §8: the wearer's pump: its alarms, whether its events flow and how late
    readonly List<PumpAlarm> pumpAlarms = [];
    bool pumpFlow;
    bool pumpSaid;
    bool pumpGone;
    long pumpLate;
    long? nextPumpEvent;

    // SPEC §10: what the follower's source says of the sensor's end
    SensorEndNow? sensorNow;

    double glucose;
    /// <summary><c>moving</c>: mg/dL a minute from <c>movingFrom</c> (timeline s) on.</summary>
    double? moving;
    long movingFrom;
    double? rate;
    /// <summary>Every reading delivered (the wearer's stamps): the trend is worked out over them as the app
    /// does.</summary>
    readonly List<Reading> delivered = [];
    int age;
    bool sensorOn = true;
    int every = 1;
    long? nextReading;

    /// <summary>Runs <paramref name="sc"/> on the devices <paramref name="make"/> gives (null = the bare rules) and returns
    /// one line per minute that differs; empty when everything matches. <paramref name="clears"/> false: when an alert goes
    /// away isn't compared.</summary>
    public static List<string> Run(
        Scenario sc, Func<ScenarioSetup, ScenarioDevice>? make = null, bool clears = true) =>
        new ScenarioRun(sc, make ?? (setup => new MachineDevice(setup))).Run(clears);

    ScenarioRun(Scenario sc, Func<ScenarioSetup, ScenarioDevice> make)
    {
        this.sc = sc;
        const long day = 1_760_000_040; // a whole minute
        // `at HH:MM`: that time of the same day (UTC)
        t0 = sc.At is { } m ? day - day % 86400 + m * 60 : day;
        foreach (var kv in sc.Settings)
            if (!SetTrend(kv)) s = s.Applying(kv);
        real = clock = DateTimeOffset.FromUnixTimeSeconds(t0);
        shared = new AlertEngine(new AlertContext { Settings = s, TimeZone = TimeZoneInfo.Utc });
        wearerTells = new(this, "");
        followerTells = new(this, FollowerSays);
        wearersApp = make(new(ScenarioRole.Wearer, s, real, wearerTells));
        follower = make(new(
            sc.Own ? ScenarioRole.Own : sc.Mirror ? ScenarioRole.Mirror : ScenarioRole.Beside, s, real, followerTells));
    }

    static FormatException Bad(string what) => new(what);
    static FormatException Unknown(string ev) => new($"unknown event: {ev}");

    bool SetTrend(string kv)
    {
        if (kv.StartsWith("source=", StringComparison.Ordinal))
        {
            pump = kv[7..] switch { "pump" => true, "sensor" => false, _ => throw Bad($"bad setting {kv}") };
            return true;
        }
        if (!kv.StartsWith("trend=", StringComparison.Ordinal)) return false;
        trend = TrendSetting.FromRawValue(kv[6..]) ?? throw Bad($"bad setting {kv}");
        return true;
    }

    // MARK: what the devices do, in the timelines' words

    void Record(string what, bool late = false)
    {
        var minute = (int)(real.ToUnixTimeSeconds() / 60 - t0 / 60);
        if (!got.TryGetValue(minute, out var list)) got[minute] = list = [];
        list.Insert(late ? 0 : list.Count, what);
    }

    /// <summary>Writes down what a device does and what its watches say. The timelines name alerts in words of their own
    /// ("Low glucose · eat more", "No glucose data"), apart from the notification's copy (copy.json).</summary>
    sealed class Teller(ScenarioRun run, string prefix) : ScenarioReport
    {
        public readonly WristShade Wrist = new();
        /// <summary>The groups whose alert up was last shown without sound: without <c>shows</c> neither it nor its clear is
        /// compared.</summary>
        readonly HashSet<AlertGroup> silent = [];
        /// <summary>False for a follower of which only the pump and the sensor's end are compared.</summary>
        bool Alerts => prefix.Length == 0 || run.sc.Mirror;

        void Record(string what) => run.Record(prefix + what);

        static string Label(AlertKind kind, int treated)
        {
            var level = kind.Group == AlertGroup.Level;
            var words = level ? $"{kind.Title} glucose" : kind == AlertKind.NoData ? "No glucose data" : kind.Title;
            if (treated <= 0 || !level) return words;
            if (kind.IsLowSide) return words + (treated == 1 ? " · eat more" : " · eat more again");
            return words + (treated == 1 ? " · still high after insulin" : " · still high after more insulin");
        }

        public void Rang(AlertKind kind, int treated, AlertRing ring, bool escalated = false)
        {
            if (!Alerts) return;
            silent.Remove(kind.Group);
            if (ring == AlertRing.Silent) Wrist.Shown(kind);
            else Wrist.Rang(kind);
            // the follower's rings stay bare
            var how = !run.sc.Sound || prefix.Length > 0 ? ""
                : ring switch { AlertRing.Silent => " (silent)", AlertRing.Alarm => " (alarm)", _ => "" };
            Record(Label(kind, treated) + how + (escalated ? " · no response" : ""));
        }

        public void Shown(AlertKind kind, int treated)
        {
            if (!Alerts) return;
            silent.Add(kind.Group);
            Wrist.Shown(kind);
            if (run.sc.Shows) Record($"show {Label(kind, treated)}");
        }

        public void Resumed(AlertKind kind)
        {
            if (!Alerts) return;
            Wrist.Shown(kind);
            if (run.sc.Shows || !silent.Contains(kind.Group)) Record($"resume {kind.RawValue}");
        }

        public void Cleared(AlertKind kind)
        {
            if (!Alerts) return;
            Wrist.Gone(kind);
            if (run.sc.Shows || !silent.Contains(kind.Group)) Record($"clear {kind.RawValue}");
            silent.Remove(kind.Group);
        }

        public void Back(AlertSide side, bool late = false)
        {
            if (Alerts) run.Record($"{prefix}back {side.RawValue}", late);
        }

        public void Answered(AlertKind kind)
        {
            Wrist.Shown(kind);
            Record($"answered {kind.RawValue}");
        }

        public void CheckAsked(bool quiet) => Record("Set check" + (run.sc.Sound && quiet ? " (silent)" : ""));
        public void CheckResumed() => Record("resume set_check");
        public void CheckCleared() => Record("clear set_check");

        public void SensorEndedRang() => Ended("Sensor ended");
        public void SensorEndedShown() => Ended("resume sensor_ended");
        public void SensorEndedCleared() => Ended("clear sensor_ended");

        void Ended(string what)
        {
            if (run.sc.Ended) Record(what);
        }

        static string Headline(PumpAlertKind k) => k switch
        {
            PumpAlertKind.Stopped => "Insulin stopped",
            PumpAlertKind.Blocked => "Insulin flow blocked",
            PumpAlertKind.Empty => "No insulin left",
            PumpAlertKind.InsulinLow => "Insulin low",
            PumpAlertKind.BatteryLow => "Pump battery low",
            PumpAlertKind.Automation => "Automation off",
            _ => "Fingerstick needed",
        };

        public void PumpRang(PumpAlertKind kind) => Record(Headline(kind));

        public void PumpShown(PumpAlertKind kind)
        {
            if (run.sc.Shows) Record($"show {Headline(kind)}");
        }

        public void PumpResumed(PumpAlertKind kind) => Record($"resume {kind.RawValue}");
        public void PumpCleared(PumpAlertKind kind) => Record($"clear {kind.RawValue}");

        public void TellWrist()
        {
            if (!run.sc.Wrist || !Alerts) return;
            var now = Wrist.Now;
            if (now.Equals(Wrist.Said)) return;
            Wrist.Said = now;
            Record($"wrist {(now.Count == 0 ? "none" : string.Join("+", now.Select(k => k.RawValue)))}");
        }
    }

    // MARK: the wearer's phone and what it sends

    double Mono => real.TimeIntervalSince1970;

    ValueList<AlertTreatment> Live() =>
        [.. treatments.Where(x => !x.Deleted).Select(x => new AlertTreatment(x.Kind, x.At))];

    /// <summary>What the followers get after a wearer's input: the shared run's <paramref name="effects"/>,
    /// <paramref name="answer"/> = an answer on the wearer's phone.</summary>
    void Share(IEnumerable<AlertEffect> effects, bool answer)
    {
        if (!sc.Mirror || sc.Own) return;
        foreach (var e in watch.Step(
            effects, answer: answer, newest: shared.Showing(AlertGroup.Level), s.Escalation, clock))
            if (Reached) follower.Hears(e);
    }

    /// <summary>A wearer's own action (never shared): <paramref name="answer"/> = it answers a very low on the wearer's
    /// phone.</summary>
    void WearerDo(AlertInput input, bool answer = false)
    {
        wearer.Do(input);
        Share([], answer);
    }

    /// <summary>What the wearer's phone learns, its rules for the followers too, and a follower with rules of its own as
    /// far as the phone shares it.</summary>
    void Both(AlertInput input)
    {
        wearer.Do(input);
        if (input is AlertInput.Settings) FollowersOwn(FollowerRules);
        if (closed) return;
        // a treatment holds back what a mirroring one would ring too (SPEC §4)
        if (Reached && (sc.Mirror && input is AlertInput.Treatments || sc.Own && input is AlertInput.Sensor))
            follower.Do(input);
        if (!sc.Mirror || sc.Own) return;
        var answer = input is AlertInput.Treatments { List: var list } && watch.AnsweredBy(list);
        Share(shared.Handle(input, clock, Mono), answer);
    }

    AlertInput.Settings FollowerRules => new(s with { On = s.On && followerOn });

    /// <summary>What the follower's own person or system does on it.</summary>
    void FollowersOwn(AlertInput input)
    {
        if (!asleep) follower.Do(input);
    }

    void FollowerTicks()
    {
        if (!asleep) follower.Tick();
    }

    /// <summary>The wearer's log, which comes whole.</summary>
    void FollowerHearsTheLog()
    {
        if (sc.Mirror && Reached) follower.Do(new AlertInput.Treatments(Live()));
    }

    static int? Minutes(string[] w, int from)
    {
        if (w.Length <= from) return null;
        var t = string.Join(" ", w[from..]);
        return Durations.Parse(t) ?? throw Bad($"not a duration: {t}");
    }

    static DateTimeOffset AllEnd(string[] w, int from, DateTimeOffset now) =>
        w.Length > from && w[from] == "never" ? Mutes.MuteAllForever
        : now.AddMinutes(Minutes(w, from) ?? throw Bad("mute all needs a length"));

    /// <summary>How far (s) <c>back 1h</c> or <c>forward 5</c> moves a clock.</summary>
    static double ClockChange(string[] w, int from, string ev)
    {
        if (w.Length <= from + 1 || w[from] is not ("back" or "forward")) throw Unknown(ev);
        var by = Minutes(w, from + 1)!.Value * 60.0;
        return w[from] == "back" ? -by : by;
    }

    /// <summary>"+02:00", "-01:30".</summary>
    static TimeZoneInfo? ZoneOf(string text) =>
        text is ['+' or '-', ..] && Scenario.ClockMinutes(text[1..]) is { } m
            ? TimeZoneInfo.CreateCustomTimeZone(text, TimeSpan.FromMinutes(text[0] == '-' ? -m : m), text, text) : null;

    static AlertSide Side(string name) => (AlertKind.FromRawValue(name) ?? throw Bad($"unknown kind {name}")).Side;

    /// <summary>The wearer's pump event reaching the follower now: the alarms the pump had at its <c>t</c>.</summary>
    void PumpSend(long t)
    {
        var at = t - pumpLate * 60;
        if (Reached) follower.Pump(pumpGone ? PumpAlarmsNow.NoPump : new PumpAlarmsNow(
            at, PumpFresh.StaleAfterS(everyS: PumpEveryS, delayS: 0),
            [.. pumpAlarms.Where(a => a.T <= at && (a.Cleared ?? long.MaxValue) > at).Select(a => a with { Cleared = null })]));
        nextPumpEvent = pumpFlow && !pumpGone ? t + PumpEveryS : null;
    }

    void Happens(string ev, long t)
    {
        var w = Scenario.Words(ev);
        string? After(string key) => Array.IndexOf(w, key) is > 0 and var i && i + 1 < w.Length ? w[i + 1] : null;
        double? NumberAfter(string key) => After(key) is { } x ? Scenario.Number(x) : null;

        switch (w[0])
        {
            case "glucose":
                glucose = Scenario.Number(w[1]) ?? 0;
                moving = NumberAfter("moving");
                movingFrom = t;
                rate = NumberAfter("rate");
                age = (int)(NumberAfter("age") ?? 0);
                nextReading ??= t;
                break;
            case "readings": every = Scenario.Int(w[2]) ?? 1; break;
            case "sensor": SensorEvent(w[1], t); break;
            case "source":
                if (w is not ["source", "started", ..]) throw Unknown(ev);
                Both(new AlertInput.Source(clock));
                break;
            case "import":
                // a PC imports nothing: the wearer's rules never get it, a follower as the wearer's phone sends it
                if (w is not [_, var value, "age", var old]) throw Unknown(ev);
                imports.Add((
                    t - (Scenario.Int(old) ?? throw Unknown(ev)) * 60, Scenario.Number(value) ?? throw Unknown(ev)));
                break;
            case "clock":
                var by = ClockChange(w, 1, ev);
                offset += by;
                clock = real.AddSeconds(offset);
                wearer.Now(clock, Mono);
                // what is remembered moves back with it; set forward, nothing moves (SPEC §1 "The clock")
                if (by < 0) watch.ShiftBack(-by);
                Both(new AlertInput.Tick()); // the system's clock-change notice (the app ticks the alerts)
                break;
            case "zone":
                var zone = (w is [_, var there] ? ZoneOf(there) : null) ?? throw Unknown(ev);
                wearer.Zone(zone);
                shared.Moved(zone);
                Both(new AlertInput.Tick()); // the system's notice
                break;
            case "carbs" or "insulin":
                treatments.Add((w[0] == "carbs" ? TreatmentKind.Carbs : TreatmentKind.RapidInsulin, clock, false));
                Both(new AlertInput.Treatments(Live()));
                break;
            case "pump" when w is [_, "on" or "stops" or "late" or "none", ..]: PumpFlows(w, ev, t); break;
            // the wearer's pump raises or clears an alarm (SPEC §8): sent at once while its events flow
            case "alarm": PumpAlarmed(w, ev, t); break;
            case "pump":
                // `pump <u> <source> [<field>=<value>…]`: an insulin record from a pump or a loop through the
                // automatic-dose guard: a bolus she gave is logged as rapid insulin, an automatic dose never reaches
                // the treatment log (SPEC §2 "Automatic doses")
                if (w.Length <= 2) throw Unknown(ev);
                var fields = w.Skip(3).Select(f => f.Split('=', 2))
                    .ToDictionary(kv => kv[0], kv => kv.Length > 1 ? kv[1].Replace('_', ' ') : "");
                if (!AutomaticDose.Of(source: w[2], fields: fields))
                {
                    treatments.Add((TreatmentKind.RapidInsulin, clock, false));
                    Both(new AlertInput.Treatments(Live()));
                }
                break;
            case "delete":
                var deleted = w[1] == "carbs" ? TreatmentKind.Carbs : TreatmentKind.RapidInsulin;
                if (treatments.FindLastIndex(x => x.Kind == deleted && !x.Deleted) is >= 0 and var last)
                    treatments[last] = treatments[last] with { Deleted = true };
                Both(new AlertInput.Treatments(Live()));
                break;
            // the wearer's phone locks or unlocks; the person swipes its alert away (SPEC §1 "On the wrist")
            case "lock" or "unlock": wearerTells.Wrist.Lock(w[0] == "lock"); break;
            case "swipe" when w is [_, "check", ..]: wearer.SwipeCheck(); break;
            case "swipe":
                var swiped = (w.Length > 1 ? AlertKind.FromRawValue(w[1]) : null) ?? throw Unknown(ev);
                wearerTells.Wrist.Swipe(swiped);
                wearer.Swipe(swiped);
                break;
            // the wearer taps, swipes or opens the alert: an answer on the wearer's phone (#39)
            case "ack": Share([], answer: Side(w[1]) == AlertSide.Low); break;
            case "follower": FollowerDoes(w, ev, t); break;
            case "set" when w is [_, "day", var n, ..]:
                wearer.PumpSet(new PumpSetNow(clock.AddDays(-(Scenario.Number(n) ?? throw Unknown(ev)))));
                break;
            case "set" when w is [_, "changed", ..]: wearer.PumpSet(new PumpSetNow(clock)); break;
            case "set" when w is [_, "unknown", ..]: wearer.PumpSet(new PumpSetNow(null)); break;
            case "set":
                foreach (var kv in w.Skip(1))
                    if (!SetTrend(kv)) s = s.Applying(kv);
                Both(new AlertInput.Settings(s));
                break;
            case "closed": closed = true; break;
            case "restart":
                closed = false;
                wearer.Now(clock, Mono);
                wearer.Restart();
                // the followers' alerts stay as they are, but for what is over
                (shared, var over) = AlertEngine.Restore(
                    AlertEngine.Snapshot.Decode(shared.TakeSnapshot().Encoded()), shared.Context, clock);
                Share(over, answer: false);
                break;
            default:
                if (Action(w, clock) is not { } action) throw Unknown(ev);
                WearerDo(
                    action,
                    answer: action switch
                    {
                        AlertInput.MuteAll or AlertInput.UnmuteAll => true,
                        AlertInput.Mute a => a.Side == AlertSide.Low,
                        AlertInput.RemindLess a => a.Side == AlertSide.Low,
                        AlertInput.Unmute a => a.Side == AlertSide.Low,
                        AlertInput.RemindAsUsual a => a.Side == AlertSide.Low,
                        _ => false,
                    });
                break;
        }
    }

    /// <summary>What the person asks with <c>mute</c>, <c>relax</c>, <c>unmute</c>, <c>unrelax</c>; null = another
    /// event.</summary>
    AlertInput? Action(string[] w, DateTimeOffset now) => w switch
    {
        ["mute", "all", ..] => new AlertInput.MuteAll(AllEnd(w, 2, now)),
        ["mute", var k, ..] => new AlertInput.Mute(Side(k), Minutes(w, 2) ?? s.NotificationActions.MuteMin),
        ["relax", var k, ..] => new AlertInput.RemindLess(Side(k)),
        ["unmute", "all", ..] => new AlertInput.UnmuteAll(),
        ["unmute", var k, ..] => new AlertInput.Unmute(Side(k)),
        ["unrelax", var k, ..] => new AlertInput.RemindAsUsual(Side(k)),
        _ => null,
    };

    void SensorEvent(string what, long t)
    {
        const int life = 15 * 86400;
        switch (what)
        {
            case "ended":
                sensorOn = false;
                Ends(new SensorEndNow(End: t, Start: t - life));
                Both(new AlertInput.Sensor(
                    new SensorWindow(clock.AddSeconds(-life), clock, clock.AddSeconds(-life + 3600))));
                break;
            case "started":
                sensorOn = false;
                Ends(new SensorEndNow(End: t + life, Start: t));
                Both(new AlertInput.Sensor(new SensorWindow(clock, clock.AddSeconds(life), clock.AddSeconds(3600))));
                break;
            // SPEC §10: the wearer's phone (or the source) says now that the sensor has ended
            case "said":
                if (sensorNow != null) Ends(sensorNow with { EndedAt = t });
                break;
            case "warming":
                // MiniMed Mobile's message, which only the wearer's Android phone reads: a warm-up without its end
                sensorOn = false;
                Ends(null);
                Both(new AlertInput.Sensor(new SensorWindow(clock, Mutes.MuteAllForever, clock.AddHours(2))));
                break;
            default:
                sensorOn = what == "on";
                if (sensorOn) nextReading = t;
                break;
        }
    }

    void Ends(SensorEndNow? now)
    {
        sensorNow = now;
        if (sc.Ended) follower.SensorEnd(now);
    }

    void PumpFlows(string[] w, string ev, long t)
    {
        pumpSaid = true;
        switch (w[1])
        {
            case "on":
                pumpFlow = true;
                pumpLate = 0;
                break;
            case "late":
                pumpFlow = true;
                pumpLate = (w.Length > 2 ? Scenario.Int(w[2]) : null) ?? throw Unknown(ev);
                break;
            case "stops":
                pumpFlow = false;
                nextPumpEvent = null;
                break;
            default:
                pumpFlow = false;
                pumpGone = true;
                break;
        }
        if (pumpFlow || pumpGone) PumpSend(t);
    }

    void PumpAlarmed(string[] w, string ev, long t)
    {
        var kind = (w.Length > 1 ? AlarmKind.FromRawValue(w[1]) : null) ?? throw Bad($"unknown pump alarm: {ev}");
        if (w is [_, _, "cleared", ..])
        {
            var i = pumpAlarms.FindLastIndex(a => a.Kind == kind && a.Cleared == null);
            if (i < 0) throw Bad($"no open alarm to clear: {ev}");
            pumpAlarms[i] = pumpAlarms[i] with { Cleared = t };
        }
        else
        {
            var ago = w is [_, _, "started", var m, ..] ? Scenario.Int(m) ?? 0 : 0;
            pumpAlarms.Add(new PumpAlarm(kind, Code: kind.RawValue, T: t - ago * 60));
        }
        if (!pumpSaid)
        {
            pumpSaid = true;
            pumpFlow = true;
        }
        if (pumpFlow) PumpSend(t);
    }

    void FollowerDoes(string[] w, string ev, long t)
    {
        switch (w[1], w.Length > 2 ? w[2] : "")
        {
            // its own clock is changed; what comes from the wearer keeps the times her phone gave it
            case ("clock", _):
                followerOffset += ClockChange(w, 2, ev);
                follower.Now(FollowerClock, Mono);
                FollowerTicks();
                break;
            case ("offline" or "online", _):
                offline = w[1] == "offline";
                FollowerHearsTheLog();
                break;
            case ("asleep" or "awake", _):
                asleep = w[1] == "asleep";
                if (!asleep) follower.Now(FollowerClock, Mono);
                FollowerTicks();
                FollowerHearsTheLog();
                break;
            case ("alerts", "on" or "off"):
                followerOn = w[2] == "on";
                FollowersOwn(FollowerRules);
                break;
            // its process restarts, and its source starts again too (SPEC §8, §10)
            case ("restart", _):
                follower.Restart();
                if (sensorNow != null) Ends(sensorNow with { SourceStart = t });
                break;
            case ("swipe", "sensor_ended"): follower.SwipeSensorEnded(); break;
            case ("swipe", var k) when PumpAlertKind.FromRawValue(k) is { } kind: follower.Swipe(kind); break;
            case ("swipe", var k):
                var swiped = AlertKind.FromRawValue(k) ?? throw Unknown(ev);
                followerTells.Wrist.Swipe(swiped);
                follower.Swipe(swiped);
                break;
            case ("lock" or "unlock", _): followerTells.Wrist.Lock(w[1] == "lock"); break;
            default: FollowersOwn(Action(w[1..], FollowerClock) ?? throw Unknown(ev)); break;
        }
    }

    void Reads(long t)
    {
        // stamped by the wearer's clock; the follower gets it with the wearer's own time
        // ⌊mg/dL + moving × minutes since + 0.5⌋ (SPEC §7)
        var mgdl = moving is { } m ? Math.Floor(glucose + m * (t - movingFrom) / 60 + 0.5) : glucose;
        var stamp = clock.AddMinutes(-age);
        delivered.Add(new Reading(stamp, (int)mgdl, SensorRate: rate));
        // a choice of the person's own is *Same as…* off with it; `trend=pump` and nothing chosen: the pump's arrow
        var same = trend switch { null => TrendSame.Auto, TrendSetting.Pump => TrendSame.On, _ => TrendSame.Off };
        var own = trend is { } chosen and not TrendSetting.Pump ? chosen : TrendSetting.OwnStandard;
        var read = TrendRate.Annotate(delivered, same.Use(own, pump: pump)).Last(r => r.T == stamp);
        wearer.Reads(read);
        if (sc.Mirror && !sc.Own) Share(shared.Handle(new AlertInput.Reading(new(read)), clock, Mono), answer: false);
        if (Reached) follower.Reads(read with { T = read.T.AddSeconds(-offset) });
        ownNewest = Math.Max(ownNewest, t - age * 60);
        nextReading = t + every * 60;
    }

    void SendImports(long t)
    {
        bool Goes((long T, double Mgdl) i) => i.T <= ownNewest || t - i.T >= ImportedHold;
        foreach (var i in imports.Where(Goes).OrderBy(i => i.T).ToList())
            if (sc.Mirror && Reached) follower.Reads(new Reading(DateTimeOffset.FromUnixTimeSeconds(i.T), (int)i.Mgdl));
        imports.RemoveAll(Goes);
    }

    List<string> Run(bool clears)
    {
        // when each device asked to be woken, on the timeline's time
        long? timer = null;
        long? followerTimer = null;
        if (sc.Lines.DistinctBy(l => l.Minute).Count() != sc.Lines.Count)
            throw Bad($"{sc}: two lines for the same minute");
        var byTime = sc.Lines.ToDictionary(l => t0 + l.Second);
        var stop = t0 + (sc.End + 1) * 60;
        for (var t = t0; t < stop;)
        {
            real = DateTimeOffset.FromUnixTimeSeconds(t);
            clock = real.AddSeconds(offset);
            wearer.Now(clock, Mono);
            // the follower is another device
            if (!asleep) follower.Now(FollowerClock, Mono);
            foreach (var ev in byTime.GetValueOrDefault(t)?.Events ?? []) Happens(ev, t);
            if (nextPumpEvent <= t) PumpSend(t);
            if (sensorOn && nextReading <= t)
            {
                if (closed) nextReading = t + every * 60; // nobody heard it
                else Reads(t);
            }
            else if (timer <= t)
            {
                Both(new AlertInput.Tick());
                FollowerTicks();
            }
            else if (followerTimer <= t)
            {
                FollowerTicks();
            }
            SendImports(t);
            wearer.Settle();
            if (!asleep) follower.Settle();
            wearerTells.TellWrist();
            followerTells.TellWrist();

            long? OnTimeline(DateTimeOffset? d, double offset = 0) =>
                d is { } at ? (long)Math.Ceiling(at.TimeIntervalSince1970 - offset) : null;
            timer = closed ? null : OnTimeline(new[]
            {
                wearer.NextCheck, sc.Mirror && !sc.Own ? shared.NextCheck(clock) : null,
                sc.Mirror && watch.Due(s.Escalation) is { } answer && answer > clock ? answer : null,
            }.Min(), offset);
            followerTimer = OnTimeline(follower.NextCheck, followerOffset);
            var next = new[]
            {
                byTime.Keys.Where(x => x > t).Select(x => (long?)x).Min(), sensorOn ? nextReading : null, timer,
                followerTimer, nextPumpEvent, imports.Select(i => (long?)i.T + ImportedHold).Min(),
            }.Where(x => x > t).Min();
            if (next is not { } following) break;
            t = following;
        }
        return Differences(clears);
    }

    List<string> Differences(bool clears)
    {
        // the wearer's and the follower's actions are compared apart (their order within a minute is free)
        List<string> Split(IEnumerable<string> l) =>
        [
            .. l.Where(x => clears || !Scenario.Words(x).Contains("clear"))
                .OrderBy(x => x.StartsWith(FollowerSays, StringComparison.Ordinal)),
        ];
        static string Said(List<string> l) => l.Count == 0 ? "[nothing]" : $"[{string.Join(", ", l)}]";
        var expected = sc.Lines.ToDictionary(l => l.Minute, l => l.Expect);
        var diffs = new List<string>();
        for (var m = 0; m <= sc.End; m++)
        {
            var want = Split(expected.GetValueOrDefault(m) ?? []);
            var have = Split(got.GetValueOrDefault(m) ?? []);
            if (!want.SequenceEqual(have)) diffs.Add($"minute {m}: expected {Said(want)}, got {Said(have)}");
        }
        return diffs;
    }
}
