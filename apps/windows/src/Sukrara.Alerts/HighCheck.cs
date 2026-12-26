// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>The wearer's pump as the check needs it: she uses one, and when the set went in (<c>Start</c>, null = not
/// known).</summary>
public sealed record PumpSetNow(DateTimeOffset? Start);

/// <summary>What the check does (SPEC §9): ask (without sound when her Alert sources quiet highs), show again, take it
/// away.</summary>
public abstract record HighCheckEffect
{
    HighCheckEffect() { }

    public sealed record Ask(bool Quiet) : HighCheckEffect;
    /// <summary>On screen again without sound after a restart (unless swiped away).</summary>
    public sealed record Resume : HighCheckEffect;
    public sealed record Clear : HighCheckEffect;
}

/// <summary>THE unexplained-high checklist (contracts/alerts/SPEC.md §9, docs/50 "Alerts and prompts"; Android's
/// HighCheck the same), pure: a pump wearer's high that isn't coming down some time after a bolus she gave, on a set
/// past day 1, asks once per high to check the site, the tubing and ketones. Never a dose. Runs on her own device
/// only.</summary>
public sealed class HighCheck(HighCheck.State? saved = null)
{
    /// <summary>At or above this (or a HI): ISPAD's 14 mmol/L, pump makers' and clinics' "unexplained 250" (SPEC §9).
    /// </summary>
    public const double HighMgdl = 250.0;
    /// <summary>Her newest bolus at least this long ago (rapid insulin works within 1–2 h) …</summary>
    public const double AfterS = 90 * 60;
    /// <summary>… and at most this long ago (a rapid dose's action is over by then).</summary>
    public const double WithinS = 4 * 3600;
    /// <summary>The set's day from which it asks: day 0 is the day it went in (contracts/pump "Set days").</summary>
    public const long FromDay = 2;
    /// <summary>Coming down: at least this much lower than <see cref="FallS"/> before (a reading 10–20 min before).
    /// </summary>
    public const double FallMgdl = 10.0;
    public const double FallS = 15 * 60;
    public const double FallFromS = 10 * 60;
    public const double FallToS = 20 * 60;

    /// <summary>The check as saved: asked in this high, up on screen, swiped away, when it asked, its own recent
    /// readings. </summary>
    public sealed record State
    {
        [JsonPropertyName("asked"), JsonRequired] public bool Asked { get; init; }
        [JsonPropertyName("up"), JsonRequired] public bool Up { get; init; }
        [JsonPropertyName("seen"), JsonRequired] public bool Seen { get; init; }
        /// <summary><see cref="DateTimeOffset.MinValue"/> = never (Swift's <c>.distantPast</c>).</summary>
        [JsonPropertyName("askedAt"), JsonRequired]
        public DateTimeOffset AskedAt { get; init; } = DateTimeOffset.MinValue;
        [JsonPropertyName("recent"), JsonRequired]
        public ValueList<GlucoseSample> Recent { get; init; } = [];
    }

    /// <summary>What to save (Swift's <c>state</c>).</summary>
    public State Saved { get; private set; } = saved ?? new();

    /// <summary>Its notification is up now.</summary>
    public bool Showing => Saved is { Up: true, Seen: false };

    /// <summary>A new reading (an older one is kept too: it may be the reference a fall is read from).</summary>
    public void Reading(GlucoseSample r)
    {
        var all = Saved.Recent.Where(x => x.At != r.At).Append(r).OrderBy(x => x.At).ToList();
        var newest = all[^1].At;
        Saved = Saved with { Recent = [.. all.Where(x => newest.TimeIntervalSince(x.At) <= FallToS)] };
    }

    /// <summary>The rules at <paramref name="now"/>: <paramref name="s"/> this device's alert settings,
    /// <paramref name="pump"/> the wearer's pump (null = not a pump wearer, or not her own device),
    /// <paramref name="boluses"/> the times of the boluses she gave (rapid treatments: never an automatic dose),
    /// <paramref name="muteAllUntil"/> this device's Mute all, <paramref name="zone"/> for the set's days.</summary>
    public ValueList<HighCheckEffect> Evaluate(
        AlertSettings s, PumpSetNow? pump, IEnumerable<DateTimeOffset> boluses, DateTimeOffset? muteAllUntil,
        DateTimeOffset now, TimeZoneInfo zone)
    {
        var o = new List<HighCheckEffect>();
        var r = Saved.Recent.LastOrDefault() is { } last && now.TimeIntervalSince(last.At) <= AlertEngine.Freshness
            ? last : null;
        if (pump == null || !s.On || !s.HighCheck)
        {
            Clear(o);
            return o.ToValueList();
        }
        // the high is over: back under the high alert's threshold (or 250 when that is higher)
        if (r is { IsHi: false } && r.Mgdl < Math.Min(s[AlertKind.High].Threshold, HighMgdl))
        {
            Clear(o);
            Saved = Saved with { Asked = false };
            return o.ToValueList();
        }
        // she changed the set since it asked: that was the answer
        if (Saved.Up && pump.Start > Saved.AskedAt) Clear(o);
        var muted = muteAllUntil > now;
        if (!Saved.Asked && r != null && !muted && Due(r, pump, boluses, s, now, zone))
        {
            Saved = Saved with { Asked = true, Up = true, Seen = false, AskedAt = now };
            o.Add(new HighCheckEffect.Ask(Quiet: s.Ring(AlertKind.High) == AlertRing.Silent));
        }
        return o.ToValueList();
    }

    bool Due(
        GlucoseSample r, PumpSetNow pump, IEnumerable<DateTimeOffset> boluses, AlertSettings s, DateTimeOffset now,
        TimeZoneInfo zone)
    {
        if (!r.IsHi && r.Mgdl < HighMgdl) return false;
        if (boluses.Where(b => b <= now).Select(b => (DateTimeOffset?)b).Max() is not { } bolus) return false;
        var since = now.TimeIntervalSince(bolus);
        if (since < AfterS || since > WithinS) return false;
        if (Falling(r) != false) return false;
        if (pump.Start is not { } start) return true;
        var day = PumpDays.DayOf((long)now.TimeIntervalSince1970, dayStartMin: s.Night.To, zone: zone)
            - PumpDays.DayOf((long)start.TimeIntervalSince1970, dayStartMin: s.Night.To, zone: zone);
        return day >= FromDay;
    }

    /// <summary>Whether the readings are coming down: the newest at least <see cref="FallMgdl"/> below the reading
    /// nearest <see cref="FallS"/> before it (one taken 10–20 min before); null = no such reading (a gap): can't tell,
    /// so it waits. </summary>
    bool? Falling(GlucoseSample r)
    {
        var reference = Saved.Recent
            .Where(x => r.At.TimeIntervalSince(x.At) is >= FallFromS and <= FallToS)
            .MinBy(x => Math.Abs(r.At.TimeIntervalSince(x.At) - FallS));
        return reference is null ? null : r.Mgdl <= reference.Mgdl - FallMgdl;
    }

    /// <summary>The person dismissed it: it stays away (it asks once per high). Swift's <c>seen()</c>.</summary>
    public void Seen() => Saved = Saved with { Seen = true };

    /// <summary>After a restart: still up, shown again without sound (unless dismissed).</summary>
    public ValueList<HighCheckEffect> Resume() => Showing ? [new HighCheckEffect.Resume()] : [];

    /// <summary>Not her own glucose any more: it goes, nothing is kept.</summary>
    public ValueList<HighCheckEffect> ClearAll()
    {
        var o = new List<HighCheckEffect>();
        Clear(o);
        Saved = new();
        return o.ToValueList();
    }

    void Clear(List<HighCheckEffect> o)
    {
        if (!Saved.Up) return;
        if (!Saved.Seen) o.Add(new HighCheckEffect.Clear());
        Saved = Saved with { Up = false, Seen = false };
    }
}
