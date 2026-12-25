// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>A follower's alert kinds for the wearer's pump alarms (contracts/alerts/SPEC.md §8; Android's PumpAlertKind
/// the same): <c>Alarms</c> are the pump's alarms it rings for, <c>OnByDefault</c> the three that stop insulin (docs/50
/// E7).</summary>
public enum PumpAlertKind
{
    [Raw("pump_stopped")] Stopped,
    [Raw("pump_blocked")] Blocked,
    [Raw("pump_empty")] Empty,
    [Raw("pump_insulin_low")] InsulinLow,
    [Raw("pump_battery_low")] BatteryLow,
    [Raw("pump_automation")] Automation,
    [Raw("pump_bg")] Bg,
}

public static class PumpAlertKinds
{
    static readonly ValueList<PumpAlertKind> defaults =
        [PumpAlertKind.Stopped, PumpAlertKind.Blocked, PumpAlertKind.Empty];

    extension(PumpAlertKind kind)
    {
        public ValueList<AlarmKind> Alarms => kind switch
        {
            PumpAlertKind.Stopped =>
                [AlarmKind.DeliveryStopped, AlarmKind.BatteryEmpty, AlarmKind.PodExpired, AlarmKind.SiteDetached],
            PumpAlertKind.Blocked => [AlarmKind.Occlusion],
            PumpAlertKind.Empty => [AlarmKind.InsulinEmpty],
            PumpAlertKind.InsulinLow => [AlarmKind.InsulinLow],
            PumpAlertKind.BatteryLow => [AlarmKind.BatteryLow],
            PumpAlertKind.Automation => [AlarmKind.AutomationExit],
            _ => [AlarmKind.BgRequired],
        };

        public bool OnByDefault => defaults.Contains(kind);

        /// <summary>The kinds on by default (schema <c>alerts.pump</c>).</summary>
        public static ValueList<PumpAlertKind> Defaults => defaults;

        /// <summary>The kind that rings for the pump's <paramref name="alarm"/>, or null: not followed (a lost link,
        /// the sensor's signal, other).</summary>
        public static PumpAlertKind? Of(AlarmKind alarm)
        {
            foreach (var k in PumpAlertKind.AllCases)
                if (k.Alarms.Contains(alarm)) return k;
            return null;
        }

        /// <summary>As stored (<c>alerts.pump</c>): the kinds' ids comma-separated, in this order.</summary>
        public static string Encode(IEnumerable<PumpAlertKind> kinds) =>
            string.Join(",", kinds.AsSet().Select(k => k.RawValue));

        /// <summary>A stored list back; an id this app doesn't know is left out.</summary>
        public static ValueList<PumpAlertKind> Decode(string text) =>
            text.Split(',').Select(w => PumpAlertKind.FromRawValue(w.Trim())).OfType<PumpAlertKind>().AsSet();
    }
}

/// <summary>What the follower's pump alerts do (SPEC §8): ring, show again without sound, or take the notification
/// away. </summary>
public abstract record PumpAlertEffect
{
    PumpAlertEffect(PumpAlertKind kind) => Kind = kind;

    public PumpAlertKind Kind { get; }

    /// <summary>Rings once with <c>Cause</c>'s words (its start is when the alarm began).</summary>
    public sealed record Ring(PumpAlertKind Of, PumpAlarm Cause) : PumpAlertEffect(Of);
    /// <summary>On screen again without sound: another cause of the kind while it is up, or a restart's
    /// resume.</summary>
    public sealed record Show(PumpAlertKind Of, PumpAlarm Cause) : PumpAlertEffect(Of);
    public sealed record Clear(PumpAlertKind Of) : PumpAlertEffect(Of);
}

/// <summary>THE follower's pump alert rules (SPEC §8; Android's PumpAlerts the same), pure: <see cref="Feed"/> the
/// wearer's newest pump event (null = nothing heard yet in this run, which changes nothing), then
/// <see cref="Evaluate"/> with this device's kinds and its Mute all. Runs only on a device that follows someone; the
/// wearer's phone never does. </summary>
public sealed class PumpAlerts
{
    /// <summary>One kind up, as saved: the alarms open with it (<c>&lt;alarm id>@&lt;t></c>), the one its words name,
    /// whether it rang, swiped.</summary>
    public sealed record Saved
    {
        [JsonPropertyName("k")] public required string K { get; init; }
        [JsonPropertyName("open")]
        public required ValueList<string> Open { get; init; }
        [JsonPropertyName("cause")] public required string Cause { get; init; }
        [JsonPropertyName("code")] public string? Code { get; init; }
        [JsonPropertyName("rang")] public required bool Rang { get; init; }
        [JsonPropertyName("seen")] public required bool Seen { get; init; }
    }

    public sealed record State
    {
        [JsonPropertyName("up"), JsonRequired]
        public ValueList<Saved> Up { get; init; } = [];
    }

    readonly record struct Key(AlarmKind Alarm, long T)
    {
        public string Text => $"{Alarm.RawValue}@{T.ToString(CultureInfo.InvariantCulture)}";

        public static Key? Of(string text)
        {
            var at = text.LastIndexOf('@');
            return at > 0 && AlarmKind.FromRawValue(text[..at]) is { } alarm
                && long.TryParse(
                    text[(at + 1)..], NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out var t)
                ? new(alarm, t) : null;
        }
    }

    sealed record Alert(HashSet<Key> Open, PumpAlarm Cause, bool Rang, bool Seen);

    readonly Dictionary<PumpAlertKind, Alert> up = [];
    PumpAlarmsNow? feedNow;

    public PumpAlerts(State? saved = null)
    {
        foreach (var s in saved?.Up ?? [])
        {
            if (PumpAlertKind.FromRawValue(s.K) is not { } kind || Key.Of(s.Cause) is not { } cause) continue;
            up[kind] = new Alert(
                Open: [.. s.Open.Select(Key.Of).OfType<Key>()],
                Cause: new PumpAlarm(cause.Alarm, Code: s.Code, T: cause.T), Rang: s.Rang, Seen: s.Seen);
        }
    }

    /// <summary>The kinds whose notification is up now (rang, not ended).</summary>
    public ValueList<PumpAlertKind> Showing =>
        up.Where(p => p.Value is { Rang: true, Seen: false }).Select(p => p.Key).AsSet();

    /// <summary>The wearer's newest pump event (null = not heard yet in this run: nothing changes).</summary>
    public void Feed(PumpAlarmsNow? now) => feedNow = now;

    /// <summary>The rules at <paramref name="now"/> with this device's <paramref name="kinds"/> (none while its alerts
    /// are off) and its Mute all (<paramref name="muteAllUntil"/>, 0 = off): what to ring, show and take
    /// away.</summary>
    public ValueList<PumpAlertEffect> Evaluate(IReadOnlyCollection<PumpAlertKind> kinds, long muteAllUntil, long now)
    {
        var o = new List<PumpAlertEffect>();
        var muted = muteAllUntil > now;
        var f = feedNow;
        foreach (var kind in PumpAlertKind.AllCases)
        {
            if (!kinds.Contains(kind) || f?.Pump == false)
            {
                End(kind, o);
                continue;
            }
            // old pump data (or none heard yet) never rings and never clears (SPEC §8)
            if (f == null || !f.Fresh(now)) continue;
            var open = f.Open.Where(a => a.Cleared == null && kind.Alarms.Contains(a.Kind) && a.T <= Math.Max(f.T, now))
                .OrderByDescending(a => a.T).ThenByDescending(a => a.Kind.RawValue, StringComparer.Ordinal).ToList();
            if (open.Count == 0)
            {
                End(kind, o);
                continue;
            }
            var keys = open.Select(a => new Key(a.Kind, a.T)).ToHashSet();
            var cause = open[0];
            if (up.GetValueOrDefault(kind) is { } st && st.Open.Overlaps(keys))
            {
                st = st with { Open = keys };
                if (!st.Rang && !muted)
                {
                    st = st with { Rang = true, Seen = false, Cause = cause };
                    o.Add(new PumpAlertEffect.Ring(kind, cause));
                }
                else if (cause != st.Cause)
                {
                    st = st with { Cause = cause };
                    if (st is { Rang: true, Seen: false }) o.Add(new PumpAlertEffect.Show(kind, cause));
                }
                up[kind] = st;
            }
            else
            {
                // a new alarm: none of those it rang for is still open
                if (up.GetValueOrDefault(kind)?.Rang == true && muted) o.Add(new PumpAlertEffect.Clear(kind));
                up[kind] = new Alert(keys, cause, Rang: !muted, Seen: false);
                if (!muted) o.Add(new PumpAlertEffect.Ring(kind, cause));
            }
        }
        return o.ToValueList();
    }

    /// <summary>The person swiped or clicked <paramref name="kind"/> away: it stays away until its next ring.</summary>
    public void Seen(PumpAlertKind kind)
    {
        if (up.GetValueOrDefault(kind) is { } st) up[kind] = st with { Seen = true };
    }

    /// <summary>After a restart: what is still up, shown again without sound (unless swiped away).</summary>
    public ValueList<PumpAlertEffect> Resume() =>
        [.. Showing.Select(k => new PumpAlertEffect.Show(k, up[k].Cause))];

    /// <summary>This device no longer follows that person: every notification goes, nothing is kept.</summary>
    public ValueList<PumpAlertEffect> ClearAll()
    {
        ValueList<PumpAlertEffect> gone =
            [.. up.Where(p => p.Value.Rang).Select(p => p.Key).AsSet().Select(k => new PumpAlertEffect.Clear(k))];
        up.Clear();
        feedNow = null;
        return gone;
    }

    /// <summary>When to evaluate again: the end of Mute all while an alarm waits for it to ring; null = only on new
    /// input. </summary>
    public long? NextCheckAt(long muteAllUntil, long now) =>
        muteAllUntil > now && muteAllUntil != long.MaxValue && up.Values.Any(a => !a.Rang) ? muteAllUntil : null;

    /// <summary>What to save.</summary>
    public State Snapshot => new()
    {
        Up =
        [
            .. up.Keys.AsSet().Select(k => new Saved
            {
                K = k.RawValue, Open = [.. up[k].Open.Select(x => x.Text).Order(StringComparer.Ordinal)],
                Cause = new Key(up[k].Cause.Kind, up[k].Cause.T).Text, Code = up[k].Cause.Code, Rang = up[k].Rang,
                Seen = up[k].Seen,
            }),
        ],
    };

    void End(PumpAlertKind kind, List<PumpAlertEffect> o)
    {
        if (up.Remove(kind, out var st) && st.Rang) o.Add(new PumpAlertEffect.Clear(kind));
    }
}
