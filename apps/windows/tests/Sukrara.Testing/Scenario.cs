// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.Testing;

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

    public static int? Int(string text) =>
        int.TryParse(text, NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out var i) ? i : null;

    public static double? Number(string text) =>
        double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var d) ? d : null;

    /// <summary>"22:05" → minutes after midnight.</summary>
    public static int? ClockMinutes(string text) =>
        text.Trim().Split(':') is [var h, var m] ? Int(h) * 60 + Int(m) : null;

    public static string Directory => Contracts.Url("alerts/scenarios");

    /// <summary>Every scenario the C# engine runs, in file order: all but <see cref="KotlinsAlone"/>'s.</summary>
    public static IEnumerable<Scenario> All() => InTheContracts().Where(s => !KotlinsAlone.Timelines.Contains(s.Title));

    /// <summary>Every scenario of every file that a PC can have.</summary>
    public static IEnumerable<Scenario> InTheContracts() =>
        System.IO.Directory.GetFiles(Directory, "*.txt").OrderBy(f => f, StringComparer.Ordinal)
            .SelectMany(f => Parse(Path.GetFileName(f), System.IO.File.ReadAllText(f))).Where(s => !s.IsAPhones);

    /// <summary>Somebody scans the sensor that the device reads itself: a PC reads none, and nothing there tells the rules of a scan
    /// (docs/67 "Tests").</summary>
    bool IsAPhones => Lines.Any(l => l.Events.Contains("sensor scanned"));

    public static string[] Words(string text) => text.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);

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

/// <summary>The settings a timeline changes (SPEC §7 "Settings keys").</summary>
public static class ScenarioSettings
{
    static FormatException Bad(string what) => new(what);

    /// <summary>One <c>key=value</c> of a <c>settings</c> line or <c>set</c> event on top of <paramref name="s"/>.
    /// </summary>
    public static AlertSettings Applying(this AlertSettings s, string kv)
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
            // as the settings do it: the first time, a copy of the day (SPEC §1 "The first night")
            case "night": return s.TurnNight(on);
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
        var r = night ? s.NightOrDay[kind] : s[kind];
        r = parts switch
        {
            [_] when v is "on" or "off" => r with { On = on },
            [_] => r with { Threshold = Number() },
            [_, "repeat"] => r with { RepeatMin = Int() },
            [_, "alarm"] => r with { Alarm = on },
            _ => throw Bad($"unknown setting {kv}"),
        };
        return night ? s.ChangeNight(kind, _ => r) : s.With(kind, r);
    }
}
