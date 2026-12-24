// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Alerts.Tests;

/// <summary>One timeline of <c>contracts/alerts/scenarios/*.txt</c> (format and driver: SPEC §7), the same files every
/// app runs.</summary>
/// <param name="Shows"><c>shows</c>: also compare the silent shows (<c>show &lt;headline></c>, SPEC §1 "Showing an
/// alert") and the clears of what they showed; without it the timeline is the ringing alerts and their clears
/// only.</param>
/// <param name="At"><c>at HH:MM</c>: the wearer's local time (UTC) at minute 0, in minutes after midnight; null =
/// 08:54. </param>
/// <param name="Wrist"><c>wrist</c>: also compare what each phone's watches say (<c>wrist &lt;kinds></c> / <c>wrist
/// none</c>, SPEC §1 "On the wrist").</param>
/// <param name="Sound"><c>sound</c>: also compare how each of the wearer's rings sounds (SPEC §2 "Alert sources"):
/// <c>&lt;headline> (alarm)</c> like an alarm, <c>&lt;headline> (silent)</c> shown without sound, the bare headline at
/// notification volume.</param>
/// <param name="Own"><c>mirror own</c>: that follower runs its own rules (the wearer's settings), its no data too (SPEC
/// §7).</param>
/// <param name="Ended"><c>ended</c>: also a follower's phone's, or any Mac's or PC's, own <i>Sensor ended</i> (SPEC
/// §10), with or without <c>mirror</c>.</param>
public sealed record Scenario(
    string File, string Title, IReadOnlyList<string> Settings, IReadOnlyList<Scenario.Line> Lines, int End, bool Mirror,
    bool Shows = false, int? At = null, bool Wrist = false, bool Sound = false, bool Own = false, bool Ended = false)
{
    public sealed record Line(int Minute, int Second, IReadOnlyList<string> Events, IReadOnlyList<string> Expect);

    public override string ToString() => $"{File}: {Title}";

    internal static int? Int(string text) =>
        int.TryParse(text, NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out var i) ? i : null;

    internal static double? Number(string text) =>
        double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var d) ? d : null;

    /// <summary>"22:05" → minutes after midnight.</summary>
    internal static int? ClockMinutes(string text) =>
        text.Trim().Split(':') is [var h, var m] ? Int(h) * 60 + Int(m) : null;

    public static string Directory => Contracts.Url("alerts/scenarios");

    /// <summary>Every scenario of every file, in file order.</summary>
    public static IEnumerable<Scenario> All() =>
        System.IO.Directory.GetFiles(Directory, "*.txt").OrderBy(f => f, StringComparer.Ordinal)
            .SelectMany(f => Parse(Path.GetFileName(f), System.IO.File.ReadAllText(f)));

    internal static string[] Words(string text) => text.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);

    public static List<Scenario> Parse(string file, string text)
    {
        var all = new List<Scenario>();
        var lines = new List<Line>();
        Scenario? sc = null;
        int? end = null;
        void Flush()
        {
            var last = end ?? lines.Select(l => l.Minute).DefaultIfEmpty(0).Max();
            if (sc != null) all.Add(sc with { Lines = lines, End = last });
            lines = [];
            end = null;
        }
        foreach (var raw in text.Split('\n'))
        {
            var l = raw.Split('#', 2)[0].Trim();
            if (l.Length == 0) continue;
            if (l.StartsWith("scenario ", StringComparison.Ordinal))
            {
                Flush();
                sc = new Scenario(file, l[9..].Trim(), [], [], 0, false);
                continue;
            }
            if (sc == null) throw new FormatException($"{file}: a line before the first scenario: {l}");
            if (l.StartsWith("settings ", StringComparison.Ordinal)) sc = sc with { Settings = Words(l[9..]) };
            else if (l.StartsWith("end ", StringComparison.Ordinal)) end = Int(l[4..].Trim());
            else if (l == "mirror") sc = sc with { Mirror = true };
            else if (l == "mirror own") sc = sc with { Mirror = true, Own = true };
            else if (l == "ended") sc = sc with { Ended = true };
            else if (l == "shows") sc = sc with { Shows = true };
            else if (l == "wrist") sc = sc with { Wrist = true };
            else if (l == "sound") sc = sc with { Sound = true };
            else if (l.StartsWith("at ", StringComparison.Ordinal)) sc = sc with { At = ClockMinutes(l[3..]) };
            else
            {
                static string[] List(string s, char by) =>
                    s.Split(by, StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
                var arrow = l.IndexOf("=>", StringComparison.Ordinal);
                var (left, right) = arrow < 0 ? (l, "") : (l[..arrow].Trim(), l[(arrow + 2)..]);
                var time = left.Split(' ')[0];
                var ms = time.Split(':').Select(x => Int(x) ?? 0).ToArray();
                var at = ms[0] * 60 + (ms.Length > 1 ? ms[1] : 0);
                lines.Add(new Line(
                    at / 60, at, List(left[time.Length..], ','), [.. List(right, ';').Where(x => x != "nothing")]));
            }
        }
        Flush();
        return all;
    }
}

/// <summary>SPEC §1 "On the wrist", for one phone: the alerts up on it (by group), the ones swiped away until their
/// next ring, the ones whose last ring found it locked with no unlock since, whether it is locked (it starts so: in a
/// pocket) and what its watches were last told. A restart changes none of it (a resume is no ring). Neither the Mac nor
/// the PC has a watch link of its own; the timelines hold the rule every phone's watches follow.</summary>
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

    public void Gone(AlertKind k) => Gone(k.Group);

    public void Gone(AlertGroup g)
    {
        up.Remove(g);
        onWrist.Remove(g);
    }

    public void Gone(AlertSide side)
    {
        foreach (var (g, k) in up.ToArray())
            if (k.Side == side) Gone(g);
    }

    public void Swipe(AlertKind k)
    {
        swiped.Add(k.Group);
        Gone(k.Group);
    }

    public void Lock(bool on)
    {
        locked = on;
        if (!on) onWrist.Clear(); // unlocked: the person saw it
    }

    public ValueList<AlertKind> Now => up.Where(p => onWrist.Contains(p.Key)).Select(p => p.Value).AsSet();
}

/// <summary>Runs a timeline (driver: SPEC §7).</summary>
static class ScenarioDriver
{
    static FormatException Bad(string what) => new(what);

    /// <summary>One <c>key=value</c> of a <c>settings</c> line or <c>set</c> event on top of <paramref name="s"/>.
    /// </summary>
    internal static AlertSettings Applying(this AlertSettings s, string kv)
    {
        if (kv.Split('=', 2) is not [var k, var v]) throw Bad($"bad setting {kv}");
        var on = v == "on";
        double Number() => Scenario.Number(v) ?? throw Bad($"not a number: {kv}");
        int Int() => Scenario.Int(v) ?? throw Bad($"not a number: {kv}");
        int Clock() => Scenario.ClockMinutes(v) ?? throw Bad($"not a time: {kv}");
        QuietRule Quiet(QuietRule now) => v == "off" ? now with { On = false } : new(On: true, Min: Number());

        switch (k)
        {
            case "alerts": return s with { On = on };
            case "carbs.mute": return s with { MuteAfterCarbs = Quiet(s.MuteAfterCarbs) };
            case "insulin.mute": return s with { MuteAfterInsulin = Quiet(s.MuteAfterInsulin) };
            case "falling.mute": return s with { MuteFallingHigh = Quiet(s.MuteFallingHigh) };
            case "rising.mute": return s with { MuteRisingLow = Quiet(s.MuteRisingLow) };
            case "mute.min": return s with { NotificationActions = s.NotificationActions with { MuteMin = Int() } };
            case "relax.min": return s with { NotificationActions = s.NotificationActions with { RelaxMin = Int() } };
            case "back.mgdl": return s with { NotificationActions = s.NotificationActions with { BackMgdl = Int() } };
            case "back.min": return s with { NotificationActions = s.NotificationActions with { BackMin = Int() } };
            case "persist.low": return s with { Persistence = s.Persistence with { LowMin = Int() } };
            case "persist.high": return s with { Persistence = s.Persistence with { HighMin = Int() } };
            case "persist.margin": return s with { Persistence = s.Persistence with { MarginMgdl = Int() } };
            case "escalate" when v == "off": return s with { Escalation = s.Escalation with { On = false } };
            case "escalate": return s with { Escalation = s.Escalation with { On = true, Min = Int() } };
            case "follower.escalate": return s with { Escalation = s.Escalation with { Follow = on } };
            case "night": return s with { Night = s.Night with { On = on } };
            case "night.from": return s with { Night = s.Night with { From = Clock() } };
            case "night.to": return s with { Night = s.Night with { To = Clock() } };
            // SPEC §9: the unexplained-high checklist (Settings, or the notification's Turn Off)
            case "highcheck": return s with { HighCheck = on };
            // SPEC §10: *Sensor ended* on a follower's phone, on every Mac and on every PC
            case "sensor.ended": return s with { SensorEnded = on };
            // SPEC §2 "Alert sources": where her alarms ring, joined by `+` (`none` = not answered)
            case "rings":
                return s with
                {
                    Rings = v == "none" ? []
                        : [.. v.Split('+').Select(w => AlertRinger.FromRawValue(w) ?? throw Bad($"unknown rings {kv}"))],
                };
        }
        // a follower's pump alarm kind (SPEC §8): `pump_blocked=off`
        if (PumpAlertKind.FromRawValue(k) is { } pump)
        {
            return v switch
            {
                "on" => s with { Pump = [.. s.Pump, pump] },
                "off" => s with { Pump = [.. s.Pump.Where(x => x != pump)] },
                _ => throw Bad($"unknown setting {kv}"),
            };
        }
        var night = k.StartsWith("night.", StringComparison.Ordinal);
        var parts = (night ? k[6..] : k).Split('.', 2);
        if (AlertKind.FromRawValue(parts[0]) is not { } kind) throw Bad($"unknown setting {kv}");
        var r = night ? s.Night[kind] : s[kind];
        r = parts switch
        {
            [_] when v is "on" or "off" => r with { On = on },
            [_] => r with { Threshold = Number() },
            [_, "repeat"] => r with { RepeatMin = Int() },
            [_, "alarm"] => r with { Alarm = on },
            _ => throw Bad($"unknown setting {kv}"),
        };
        return night ? s with { Night = s.Night.With(kind, r) } : s.With(kind, r);
    }

    /// <summary>Runs <paramref name="sc"/> and returns one line per minute that differs; empty when everything matches.
    /// A <c>mirror</c> scenario also runs a follower mirroring the wearer: <see cref="AlertMirror"/> over a second
    /// engine that gets everything but the wearer's notification actions (what the wearer publishes, SPEC
    /// §2).</summary>
    public static List<string> Run(Scenario sc) => new ScenarioRun(sc).Run();
}

/// <summary>One run: on the Mac the locals of <c>runScenario</c>.</summary>
sealed class ScenarioRun
{
    const string FollowerSays = "follower ";
    /// <summary>SPEC §1 "Imported readings": after so long (s) an imported reading goes out even if the source is
    /// silent. </summary>
    const int ImportedHold = 5 * 3600;
    const long PumpEveryS = 60;

    readonly Scenario sc;
    readonly long t0;
    readonly TimeZoneInfo utc = TimeZoneInfo.Utc;
    AlertSettings s = new();
    // the *Trend arrow* setting (`trend=`, #204) and whether the readings are a pump's (`source=`, #289): not alert
    // settings, they decide the readings' trend
    TrendSetting? trend; // null = nothing chosen
    bool pump;
    // the scenario's time (the monotonic clock); the wearer's own clock is `clock`, moved by `clock back`
    DateTimeOffset clock;
    DateTimeOffset real;
    double offset;
    readonly List<(TreatmentKind Kind, DateTimeOffset At, bool Deleted)> treatments = [];
    readonly Dictionary<int, List<string>> got = [];
    readonly AlertMirror follower = new();
    readonly Dictionary<string, AlertFiring> published = [];

    // the firings shown without sound (per device): without `shows` neither they nor their clears are compared
    readonly HashSet<string> silent = [];
    readonly WristShade wearerWrist = new();
    readonly WristShade followerWrist = new();
    // the wearer's run for the followers, with its escalation of an unanswered very low (#39)
    readonly EscalationWatch watch = new();

    AlertEngine wearer;
    // mirror: the wearer's shared engine (no notification actions: what it publishes), feeding `follower`
    AlertEngine shared;
    // `mirror own`: a follower with its own rules, on what the wearer's phone shares as it is; no `alert` event
    readonly AlertEngine ownRules;

    // SPEC §1 "Imported readings": what Import history brought back on the wearer's phone that it hasn't sent yet, and
    // the time of the source's own newest reading
    readonly List<(long T, double Mgdl)> imports = [];
    long ownNewest;

    // SPEC §8: the wearer's pump (its alarms, whether its events flow and how late) and the follower's pump alerts, run
    // in every scenario that has an `alarm` or `pump` line (its own Mute all: `follower mute all`)
    readonly List<PumpAlarm> pumpAlarms = [];
    bool pumpFlow;
    bool pumpSaid;
    bool pumpGone;
    long pumpLate;
    long? nextPumpEvent;
    long pumpMuteAll;
    PumpAlerts pumpAlerts = new();
    // SPEC §10 (`ended`): the follower's *Sensor ended*, what its source says of the sensor's end and its newest
    // reading
    SensorEndedNotice sensorEnded = new();
    SensorEndNow? sensorNow;
    long? newestRead;
    bool disproved;

    // SPEC §9: the unexplained-high checklist on her own device, and her pump's set (`set day N`, `set changed`,
    // `set unknown`)
    HighCheck highCheck = new();
    PumpSetNow? pumpSet;

    double glucose;
    /// <summary><c>moving</c>: mg/dL a minute from <c>movingFrom</c> (scenario s) on.</summary>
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

    public ScenarioRun(Scenario sc)
    {
        this.sc = sc;
        const long day = 1_760_000_040; // a whole minute
        // `at HH:MM`: that time of the same day (UTC)
        t0 = sc.At is { } m ? day - day % 86400 + m * 60 : day;
        foreach (var kv in sc.Settings)
            if (!SetTrend(kv)) s = s.Applying(kv);
        real = clock = DateTimeOffset.FromUnixTimeSeconds(t0);
        var context = new AlertContext { Settings = s, TimeZone = utc };
        wearer = new AlertEngine(context with { WearersOwn = true });
        shared = new AlertEngine(context);
        ownRules = new AlertEngine(context);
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

    /// <summary>The scenarios' own words for a firing ("Low glucose · eat more", "No glucose data"), as Android's
    /// driver writes them: the timelines name alerts in words of their own, apart from the notification's copy
    /// (copy.json). </summary>
    static string Label(AlertFiring f)
    {
        var level = f.Kind.Group == AlertGroup.Level;
        var words = level ? $"{f.Kind.Title} glucose" : f.Kind == AlertKind.NoData ? "No glucose data" : f.Kind.Title;
        if (f.Treated <= 0 || !level) return words;
        if (f.Kind.IsLowSide) return words + (f.Treated == 1 ? " · eat more" : " · eat more again");
        return words + (f.Treated == 1 ? " · still high after insulin" : " · still high after more insulin");
    }

    void Record(string what)
    {
        var minute = (int)(real.ToUnixTimeSeconds() / 60 - t0 / 60);
        if (!got.TryGetValue(minute, out var list)) got[minute] = list = [];
        list.Add(what);
    }

    ValueList<AlertTreatment> Live() =>
        [.. treatments.Where(x => !x.Deleted).Select(x => new AlertTreatment(x.Kind, x.At))];

    void Shown(AlertFiring f, string prefix)
    {
        silent.Add(prefix + f.Id);
        if (sc.Shows) Record($"{prefix}show {Label(f)}");
    }

    void Cleared(AlertFiring f, string prefix)
    {
        if (sc.Shows || !silent.Contains(prefix + f.Id)) Record($"{prefix}clear {f.Kind.RawValue}");
    }

    void TellWrist()
    {
        if (!sc.Wrist) return;
        foreach (var (prefix, w) in new[] { ("", wearerWrist), (FollowerSays, followerWrist) })
        {
            if (prefix.Length > 0 && !sc.Mirror) continue;
            var now = w.Now;
            if (now.Equals(w.Said)) continue;
            w.Said = now;
            Record($"{prefix}wrist {(now.Count == 0 ? "none" : string.Join("+", now.Select(k => k.RawValue)))}");
        }
    }

    void WearerEffects(IEnumerable<AlertEffect> effects)
    {
        foreach (var e in effects)
        {
            switch (e)
            {
                case AlertEffect.Fire { Firing: var f }:
                    // her own device rings as her Alert sources ask (SPEC §2): a quiet one is shown without sound
                    var ring = s.At(clock, utc).Ring(f.Kind);
                    if (ring == AlertRing.Silent) wearerWrist.Shown(f.Kind);
                    else wearerWrist.Rang(f.Kind);
                    Record(Label(f) + (!sc.Sound ? ""
                        : ring switch { AlertRing.Silent => " (silent)", AlertRing.Alarm => " (alarm)", _ => "" }));
                    break;
                case AlertEffect.Show { Firing: var f }:
                    wearerWrist.Shown(f.Kind);
                    Shown(f, "");
                    break;
                case AlertEffect.Clear { Firing: var f }:
                    wearerWrist.Gone(f.Kind);
                    Cleared(f, "");
                    break;
                case AlertEffect.Back { Side: var side }: Record($"back {side.RawValue}"); break;
                case AlertEffect.Resume { Firing: var f }:
                    wearerWrist.Shown(f.Kind);
                    if (sc.Shows || !silent.Contains(f.Id)) Record($"resume {f.Kind.RawValue}");
                    break;
            }
        }
    }

    void PublishedEvents(IEnumerable<EscalationWatch.Event> events)
    {
        foreach (var e in events)
        {
            switch (e)
            {
                case EscalationWatch.Event.Fire { Firing: var f, Esc: var esc }:
                    published[f.Id] = f;
                    var escalated = esc != null && s.Escalation.Follow;
                    if (follower.Fire(f.Kind, id: f.Id, at: f.At, escalated: escalated))
                    {
                        followerWrist.Rang(f.Kind);
                        Record($"follower {Label(f)}{(escalated ? " · no response" : "")}");
                    }
                    break;
                case EscalationWatch.Event.Show { Firing: var f }:
                    published[f.Id] = f;
                    if (follower.Show(f.Kind, id: f.Id, at: f.At))
                    {
                        followerWrist.Shown(f.Kind);
                        Shown(f, FollowerSays);
                    }
                    break;
                case EscalationWatch.Event.Clear { Firing: var f }:
                    if (follower.Clear(f.Kind, id: f.Id))
                    {
                        followerWrist.Gone(f.Kind);
                        Cleared(f, FollowerSays);
                    }
                    break;
                case EscalationWatch.Event.Answered { Kind: var kind }:
                    if (follower.Answered(kind) != null)
                    {
                        followerWrist.Shown(kind);
                        Record($"follower answered {kind.RawValue}");
                    }
                    break;
            }
        }
    }

    double Mono => real.TimeIntervalSince1970;

    void FollowerOwn(AlertInput input)
    {
        if (!sc.Own) return;
        foreach (var e in ownRules.Handle(input, real, Mono))
        {
            switch (e)
            {
                case AlertEffect.Fire { Firing: var f }:
                    followerWrist.Rang(f.Kind);
                    Record($"follower {Label(f)}");
                    break;
                case AlertEffect.Show or AlertEffect.Resume:
                    var up = e is AlertEffect.Show sh ? sh.Firing : ((AlertEffect.Resume)e).Firing;
                    followerWrist.Shown(up.Kind);
                    Shown(up, FollowerSays);
                    break;
                case AlertEffect.Clear { Firing: var f }:
                    followerWrist.Gone(f.Kind);
                    Cleared(f, FollowerSays);
                    break;
                case AlertEffect.Back { Side: var side }: Record($"follower back {side.RawValue}"); break;
            }
        }
    }

    /// <summary>What the followers get after a wearer input: the shared run's <paramref name="effects"/>,
    /// <paramref name="answer"/> = an answer on the wearer's phone.</summary>
    void Share(IEnumerable<AlertEffect> effects, bool answer)
    {
        if (!sc.Mirror || sc.Own) return;
        PublishedEvents(
            watch.Step(effects, answer: answer, newest: shared.Showing(AlertGroup.Level), s.Escalation, clock));
    }

    /// <summary>A wearer's own action (never shared): <paramref name="answer"/> = it answers a very low on the wearer's
    /// phone.</summary>
    void WearerDo(AlertInput input, bool answer = false)
    {
        WearerEffects(wearer.Handle(input, clock, Mono));
        Share([], answer);
    }

    void Both(AlertInput input)
    {
        WearerEffects(wearer.Handle(input, clock, Mono));
        if (!sc.Mirror) return;
        if (sc.Own)
        {
            if (input is AlertInput.Sensor or AlertInput.Treatments or AlertInput.Settings) FollowerOwn(input);
            return;
        }
        var answer = input is AlertInput.Treatments { List: var list } && watch.AnsweredBy(list);
        Share(shared.Handle(input, clock, Mono), answer);
    }

    // the follower is another device: its clock is the scenario's
    void FollowerReading(GlucoseSample? r)
    {
        if (!sc.Mirror || sc.Own) return;
        foreach (var side in follower.Reading(r, s, real)) Record($"follower back {side.RawValue}");
    }

    void FollowerShow(string? id)
    {
        if (id == null || !published.TryGetValue(id, out var f)) return;
        followerWrist.Rang(f.Kind);
        Record($"follower {Label(f)}");
    }

    /// <summary>The follower's Mute all ran out (its timer, or the input that came first).</summary>
    void FollowerExpire()
    {
        if (!sc.Mirror) return;
        foreach (var id in follower.Expire(real)) FollowerShow(id);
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

    static AlertSide Side(string name) => (AlertKind.FromRawValue(name) ?? throw Bad($"unknown kind {name}")).Side;

    AlertKind? NewestKind(AlertGroup g) =>
        published.Values.Where(f => f.Kind.Group == g).MaxBy(f => f.At)?.Kind;

    void EndedSaw(SensorEndedNotice.Effect? e)
    {
        switch (e)
        {
            case SensorEndedNotice.Effect.Ring: Record("follower Sensor ended"); break;
            case SensorEndedNotice.Effect.Show: Record("follower resume sensor_ended"); break;
            case SensorEndedNotice.Effect.Clear: Record("follower clear sensor_ended"); break;
        }
    }

    static string PumpHeadline(PumpAlertKind k) => k switch
    {
        PumpAlertKind.Stopped => "Insulin stopped",
        PumpAlertKind.Blocked => "Insulin flow blocked",
        PumpAlertKind.Empty => "No insulin left",
        PumpAlertKind.InsulinLow => "Insulin low",
        PumpAlertKind.BatteryLow => "Pump battery low",
        PumpAlertKind.Automation => "Automation off",
        _ => "Fingerstick needed",
    };

    void PumpEvaluate(long t)
    {
        foreach (var e in pumpAlerts.Evaluate(s.On ? s.Pump : [], muteAllUntil: pumpMuteAll, now: t))
        {
            switch (e)
            {
                case PumpAlertEffect.Ring: Record($"follower {PumpHeadline(e.Kind)}"); break;
                case PumpAlertEffect.Show:
                    if (sc.Shows) Record($"follower show {PumpHeadline(e.Kind)}");
                    break;
                case PumpAlertEffect.Clear: Record($"follower clear {e.Kind.RawValue}"); break;
            }
        }
    }

    /// <summary>The wearer's pump event reaching the follower now: the alarms the pump had at its <c>t</c>.</summary>
    void PumpSend(long t)
    {
        var at = t - pumpLate * 60;
        pumpAlerts.Feed(pumpGone ? PumpAlarmsNow.NoPump : new PumpAlarmsNow(
            at, PumpFresh.StaleAfterS(everyS: PumpEveryS, delayS: 0),
            [.. pumpAlarms.Where(a => a.T <= at && (a.Cleared ?? long.MaxValue) > at).Select(a => a with { Cleared = null })]));
        PumpEvaluate(t);
        nextPumpEvent = pumpFlow && !pumpGone ? t + PumpEveryS : null;
    }

    /// <summary>The follower's Mute all end as an epoch s (<c>MuteAllForever</c> = never ends).</summary>
    static long EpochOf(DateTimeOffset d) => d == Mutes.MuteAllForever ? long.MaxValue : d.ToUnixTimeSeconds();

    void HighSaw(IEnumerable<HighCheckEffect> effects)
    {
        foreach (var e in effects)
        {
            switch (e)
            {
                case HighCheckEffect.Ask { Quiet: var quiet }:
                    Record("Set check" + (sc.Sound && quiet ? " (silent)" : ""));
                    break;
                case HighCheckEffect.Resume: Record("resume set_check"); break;
                case HighCheckEffect.Clear: Record("clear set_check"); break;
            }
        }
    }

    void HighEvaluate() => HighSaw(
        highCheck.Evaluate(
            s, pumpSet, Live().Where(x => x.Kind == TreatmentKind.RapidInsulin).Select(x => x.At),
            muteAllUntil: wearer.MuteAllEnd(clock), now: clock, zone: utc));

    static AlertEngine Relaunched(AlertEngine e, DateTimeOffset at, out ValueList<AlertEffect> effects)
    {
        var saved = AlertEngine.Snapshot.Decode(e.TakeSnapshot().Encoded());
        Assert.NotNull(saved);
        (var back, effects) = AlertEngine.Restore(saved, e.Context, at);
        return back;
    }

    static T Reread<T>(T value) where T : class
    {
        var back = AlertJson.Decode<T>(AlertJson.Encode(value));
        Assert.Equal(value, back);
        return back!;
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
                // the PC imports nothing: the wearer's rules never get it, a follower as the wearer's phone sends it
                if (w is not [_, var value, "age", var old]) throw Unknown(ev);
                imports.Add((
                    t - (Scenario.Int(old) ?? throw Unknown(ev)) * 60, Scenario.Number(value) ?? throw Unknown(ev)));
                break;
            case "clock":
                if (w is not [_, "back", _, ..]) throw Unknown(ev);
                var back = Minutes(w, 2)!.Value * 60.0;
                offset -= back;
                clock = real.AddSeconds(offset);
                watch.ShiftBack(back);
                Both(new AlertInput.Tick()); // the system's clock-change notice (the app ticks the alerts)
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
            case "mute" when w[1] == "all": WearerDo(new AlertInput.MuteAll(AllEnd(w, 2, clock)), answer: true); break;
            case "mute":
                WearerDo(
                    new AlertInput.Mute(Side(w[1]), Minutes(w, 2) ?? s.NotificationActions.MuteMin),
                    answer: Side(w[1]) == AlertSide.Low);
                break;
            case "relax": WearerDo(new AlertInput.RemindLess(Side(w[1])), answer: Side(w[1]) == AlertSide.Low); break;
            case "unmute" when w[1] == "all": WearerDo(new AlertInput.UnmuteAll(), answer: true); break;
            case "unmute": WearerDo(new AlertInput.Unmute(Side(w[1])), answer: Side(w[1]) == AlertSide.Low); break;
            case "unrelax":
                WearerDo(new AlertInput.RemindAsUsual(Side(w[1])), answer: Side(w[1]) == AlertSide.Low);
                break;
            // the wearer's phone locks or unlocks; the person swipes its alert away (SPEC §1 "On the wrist")
            case "lock" or "unlock": wearerWrist.Lock(w[0] == "lock"); break;
            case "swipe" when w is [_, "check", ..]: highCheck.Seen(); break;
            case "swipe":
                wearerWrist.Swipe((w.Length > 1 ? AlertKind.FromRawValue(w[1]) : null) ?? throw Unknown(ev));
                break;
            // the wearer taps, swipes or opens the alert: an answer on the wearer's phone (#39)
            case "ack": Share([], answer: Side(w[1]) == AlertSide.Low); break;
            case "follower": FollowerDoes(w, ev, t); break;
            case "set" when w is [_, "day", var n, ..]:
                pumpSet = new PumpSetNow(clock.AddDays(-(Scenario.Number(n) ?? throw Unknown(ev))));
                break;
            case "set" when w is [_, "changed", ..]: pumpSet = new PumpSetNow(clock); break;
            case "set" when w is [_, "unknown", ..]: pumpSet = new PumpSetNow(null); break;
            case "set":
                foreach (var kv in w.Skip(1))
                    if (!SetTrend(kv)) s = s.Applying(kv);
                Both(new AlertInput.Settings(s));
                PumpEvaluate(t);
                break;
            case "restart":
                wearer = Relaunched(wearer, clock, out var resumed);
                WearerEffects(resumed);
                highCheck = new HighCheck(Reread(highCheck.Saved));
                HighSaw(highCheck.Resume());
                // the followers' alerts stay as they are
                shared = Relaunched(shared, clock, out _);
                break;
            default: throw Unknown(ev);
        }
    }

    void SensorEvent(string what, long t)
    {
        const int life = 15 * 86400;
        switch (what)
        {
            case "ended":
                sensorOn = false;
                sensorNow = new SensorEndNow(End: t, Start: t - life);
                Both(new AlertInput.Sensor(
                    new SensorWindow(clock.AddSeconds(-life), clock, clock.AddSeconds(-life + 3600))));
                break;
            case "started":
                sensorOn = false;
                sensorNow = new SensorEndNow(End: t + life, Start: t);
                Both(new AlertInput.Sensor(new SensorWindow(clock, clock.AddSeconds(life), clock.AddSeconds(3600))));
                break;
            // SPEC §10: the wearer's phone (or the source) says now that the sensor has ended
            case "said":
                if (sensorNow != null) sensorNow = sensorNow with { EndedAt = t };
                break;
            case "warming":
                // MiniMed Mobile's message, which only the wearer's Android phone reads: a warm-up without its end
                sensorOn = false;
                sensorNow = null;
                Both(new AlertInput.Sensor(new SensorWindow(clock, Mutes.MuteAllForever, clock.AddHours(2))));
                break;
            default:
                sensorOn = what == "on";
                if (sensorOn) nextReading = t;
                break;
        }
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
            // the follower's pump alerts (SPEC §8), also without `mirror`
            case ("restart", _):
                pumpAlerts = new PumpAlerts(Reread(pumpAlerts.Snapshot));
                foreach (var e in pumpAlerts.Resume()) Record($"follower resume {e.Kind.RawValue}");
                sensorEnded = new SensorEndedNotice(sensorEnded.Saved is { } kept ? Reread(kept) : null);
                if (sensorNow != null) sensorNow = sensorNow with { SourceStart = t };
                if (sc.Ended) EndedSaw(sensorEnded.Resume());
                break;
            case ("swipe", "sensor_ended"): sensorEnded.Seen(); break;
            case ("swipe", var k) when PumpAlertKind.FromRawValue(k) is { } kind: pumpAlerts.Seen(kind); break;
            case ("lock" or "unlock", _): followerWrist.Lock(w[1] == "lock"); break;
            case ("swipe", var k): followerWrist.Swipe(AlertKind.FromRawValue(k) ?? throw Unknown(ev)); break;
            // a follower with its own rules: the wearer's actions, on its own engine
            case ("mute", "all") when sc.Own: FollowerOwn(new AlertInput.MuteAll(AllEnd(w, 3, real))); break;
            case ("mute", var k) when sc.Own:
                FollowerOwn(new AlertInput.Mute(Side(k), Minutes(w, 3) ?? s.NotificationActions.MuteMin));
                break;
            case ("relax", var k) when sc.Own: FollowerOwn(new AlertInput.RemindLess(Side(k))); break;
            case ("unmute", "all") when sc.Own: FollowerOwn(new AlertInput.UnmuteAll()); break;
            case ("unmute", var k) when sc.Own: FollowerOwn(new AlertInput.Unmute(Side(k))); break;
            case ("unrelax", var k) when sc.Own: FollowerOwn(new AlertInput.RemindAsUsual(Side(k))); break;
            case ("mute", "all"):
                pumpMuteAll = EpochOf(AllEnd(w, 3, real));
                PumpEvaluate(t);
                foreach (var g in follower.MuteAll(AllEnd(w, 3, real)))
                {
                    followerWrist.Gone(g);
                    Record($"follower clear {NewestKind(g)?.RawValue ?? g.RawValue}");
                }
                break;
            case ("mute", var k):
                if (follower.Mute(Side(k), real.AddMinutes(Minutes(w, 3) ?? s.NotificationActions.MuteMin)))
                {
                    followerWrist.Gone(Side(k));
                    Record($"follower clear {k}");
                }
                break;
            case ("relax", var k): follower.RemindLess(Side(k), s.NotificationActions.RelaxMin); break;
            case ("unmute", "all"):
                pumpMuteAll = 0;
                PumpEvaluate(t);
                foreach (var id in follower.UnmuteAll(real)) FollowerShow(id);
                break;
            case ("unmute", var k): FollowerShow(follower.Unmute(Side(k), real)); break;
            case ("unrelax", var k): FollowerShow(follower.RemindAsUsual(Side(k), real)); break;
            default: throw Unknown(ev);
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
        var tr = TrendRate.Annotate(delivered, same.Use(own, pump: pump)).Last(r => r.T == stamp).Trend;
        var rd = new GlucoseSample(stamp, mgdl, Rate: tr?.Rate, Band: tr?.Band, Held: tr?.Held);
        Both(new AlertInput.Reading(rd));
        highCheck.Reading(rd);
        var fr = rd with { At = rd.At.AddSeconds(-offset) };
        FollowerReading(fr);
        FollowerOwn(new AlertInput.Reading(fr));
        ownNewest = Math.Max(ownNewest, t - age * 60);
        newestRead = ownNewest;
        nextReading = t + every * 60;
    }

    public List<string> Run()
    {
        // when each device asked to be woken, on the scenario's time
        long? timer = null;
        long? followerTimer = null;
        if (sc.Lines.DistinctBy(l => l.Minute).Count() != sc.Lines.Count) throw Bad($"{sc}: two lines for the same minute");
        var byTime = sc.Lines.ToDictionary(l => t0 + l.Second);
        var stop = t0 + (sc.End + 1) * 60;
        for (var t = t0; t < stop;)
        {
            real = DateTimeOffset.FromUnixTimeSeconds(t);
            clock = real.AddSeconds(offset);
            foreach (var ev in byTime.GetValueOrDefault(t)?.Events ?? []) Happens(ev, t);

            if (nextPumpEvent <= t) PumpSend(t);
            else if (pumpAlerts.NextCheckAt(pumpMuteAll, now: t - 1) <= t) PumpEvaluate(t);

            if (sensorOn && nextReading <= t)
            {
                Reads(t);
            }
            else if (timer <= t)
            {
                Both(new AlertInput.Tick());
                FollowerReading(wearer.Context.Latest);
                FollowerOwn(new AlertInput.Tick());
            }
            else if (sc.Mirror && followerTimer <= t)
            {
                FollowerReading(wearer.Context.Latest);
                FollowerOwn(new AlertInput.Tick());
            }
            bool Goes((long T, double Mgdl) i) => i.T <= ownNewest || t - i.T >= ImportedHold;
            var due = imports.Where(Goes).OrderBy(i => i.T).ToList();
            imports.RemoveAll(Goes);
            foreach (var i in due)
            {
                var r = new GlucoseSample(DateTimeOffset.FromUnixTimeSeconds(i.T), i.Mgdl);
                FollowerReading(r);
                FollowerOwn(new AlertInput.Reading(r));
            }
            FollowerExpire();
            HighEvaluate();
            if (sc.Ended)
            {
                EndedSaw(sensorEnded.Evaluate(
                    sensorNow, newestRead, on: s.On && s.SensorEnded, muteAllUntil: pumpMuteAll, now: t,
                    quietUntil: s.NoDataOffUntil(real, utc)));
                // SPEC §1 "A disproved end": the follower's own rules hear of it from its *Sensor ended*, as the apps'
                // do
                var now = sensorEnded.Disproves(sensorNow, newestRead);
                if (sc.Own && now != disproved && wearer.Context.Sensor is { } w)
                    FollowerOwn(new AlertInput.Sensor(w with { Disproved = now }));
                disproved = now;
            }
            TellWrist();

            long? OnScenarioTime(DateTimeOffset? d) =>
                d is { } at ? (long)Math.Ceiling(at.TimeIntervalSince1970 - offset) : null;
            timer = OnScenarioTime(new[]
            {
                wearer.NextCheck(clock), sc.Mirror && !sc.Own ? shared.NextCheck(clock) : null,
                sc.Mirror && watch.Due(s.Escalation) is { } answer && answer > clock ? answer : null,
            }.Min());
            var followerNext = sc.Own ? ownRules.NextCheck(real) : follower.NextCheck(real);
            followerTimer = sc.Mirror && followerNext is { } f ? (long)Math.Ceiling(f.TimeIntervalSince1970) : null;
            var next = new[]
            {
                byTime.Keys.Where(x => x > t).Select(x => (long?)x).Min(), sensorOn ? nextReading : null, timer,
                followerTimer, nextPumpEvent, pumpAlerts.NextCheckAt(pumpMuteAll, now: t),
                imports.Select(i => (long?)i.T + ImportedHold).Min(),
                sc.Ended
                    ? sensorEnded.NextCheckAt(
                        sensorNow, newestRead, muteAllUntil: pumpMuteAll, now: t, quietUntil: s.NoDataOffUntil(real, utc))
                    : null,
            }.Where(x => x > t).Min();
            if (next is not { } following) break;
            t = following;
        }
        // the wearer's and the follower's actions are compared apart (their order within a minute is free)
        static List<string> Split(IEnumerable<string> l) =>
            [.. l.OrderBy(x => x.StartsWith(FollowerSays, StringComparison.Ordinal))];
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
