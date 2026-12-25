// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>This device's notification actions on one side (SPEC §2): muted until <c>Until</c> (null = not muted),
/// repeats relaxed to <c>RelaxMin</c> (0 = not relaxed). <c>BackSince</c>: when the side was first back by the margin
/// without crossing out again.</summary>
public sealed record Snooze(
    [property: JsonPropertyName("relaxMin")] int RelaxMin,
    [property: JsonPropertyName("until")] DateTimeOffset? Until = null,
    [property: JsonPropertyName("backSince")] DateTimeOffset? BackSince = null)
{
    public bool IsRelaxed => RelaxMin > 0;
    public bool IsMuted(DateTimeOffset t) => Until > t;
}

/// <summary>The sides' Mute / Remind less on one device. They outlive episodes and end at their time (Mute) or once the
/// side is back by the margin for <c>backMin</c> minutes (both). One implementation for the engine and the mirroring
/// follower. A value: what changes it returns the changed one.</summary>
[JsonConverter(typeof(SideSnoozesJson))]
public sealed record SideSnoozes
{
    public static readonly SideSnoozes None = new();

    readonly ValueMap<AlertSide, Snooze> bySide = ValueMap<AlertSide, Snooze>.Empty;

    public Snooze? this[AlertSide side] => bySide.GetValueOrDefault(side);

    /// <summary>The sides with an action in force at <paramref name="t"/>, an expired Mute's <c>Until</c> cleared.
    /// </summary>
    public ValueMap<AlertSide, Snooze> Active(DateTimeOffset t) =>
        bySide.Where(p => p.Value.IsMuted(t) || p.Value.IsRelaxed)
            .ToValueMap(p => p.Key, p => p.Value.Until <= t ? p.Value with { Until = null } : p.Value);

    public ValueMap<AlertSide, Snooze> All => bySide;

    /// <summary>The side's Mute end in force at <paramref name="t"/>, or null.</summary>
    public DateTimeOffset? MuteEnd(AlertSide side, DateTimeOffset t) =>
        this[side]?.Until is { } until && until > t ? until : null;

    public int RelaxMin(AlertSide side) => this[side]?.RelaxMin ?? 0;

    /// <summary><paramref name="side"/> muted until <paramref name="until"/> (a new Mute on a muted side changes its
    /// end).</summary>
    public SideSnoozes Mute(AlertSide side, DateTimeOffset until) =>
        With(side, (this[side] ?? new(0)) with { Until = until, BackSince = null });

    public SideSnoozes Relax(AlertSide side, int relaxMin) =>
        With(side, (this[side] ?? new(0)) with { RelaxMin = relaxMin, BackSince = null });

    /// <summary>Ends the side's Mute; <paramref name="was"/> = it was muted at <paramref name="t"/>.</summary>
    public SideSnoozes Unmute(AlertSide side, DateTimeOffset t, out bool was)
    {
        was = this[side]?.IsMuted(t) == true;
        return was ? Put(side, this[side]! with { Until = null }) : this;
    }

    /// <summary>Ends the side's Remind less; <paramref name="was"/> = it was relaxed.</summary>
    public SideSnoozes Unrelax(AlertSide side, out bool was)
    {
        was = this[side]?.IsRelaxed == true;
        return was ? Put(side, this[side]! with { RelaxMin = 0 }) : this;
    }

    /// <summary>Advanced to <paramref name="t"/>: a Mute whose time is over ends; a side judged back by the margin
    /// (<paramref name="isBack"/> true; null = nothing to judge by, e.g. no fresh reading) for
    /// <paramref name="backMin"/> minutes in a row loses its Mute and Remind less. <paramref name="ended"/>: those
    /// sides, in side order.</summary>
    public SideSnoozes Advance(
        DateTimeOffset t, int backMin, Func<AlertSide, bool?> isBack, out ValueList<AlertSide> ended)
    {
        var over = new List<AlertSide>();
        var now = this;
        foreach (var side in bySide.Keys.InSideOrder(s => s))
        {
            if (now[side] is not { } cur) continue;
            if (cur.Until <= t) now = now.Put(side, cur with { Until = null });
            if (now[side] is not { } sn || isBack(side) is not { } back) continue;
            if (!back)
            {
                now = now.With(side, sn with { BackSince = null });
                continue;
            }
            var since = sn.BackSince ?? t;
            if (t.TimeIntervalSince(since) >= backMin * 60.0)
            {
                now = now.Without(side);
                over.Add(side);
            }
            else
            {
                now = now.With(side, sn with { BackSince = since });
            }
        }
        ended = over.ToValueList();
        return now;
    }

    /// <summary>The times a timer should wake for: a Mute ending, the margin's time running out.</summary>
    public IEnumerable<DateTimeOffset> WakeTimes(DateTimeOffset t, int backMin)
    {
        foreach (var sn in bySide.Values)
        {
            if (sn.Until is { } u && u > t) yield return u;
            if (sn.BackSince is { } b) yield return b.Adding(backMin * 60.0);
        }
    }

    /// <summary>Without what a restored snapshot can't be trusted with: Mutes longer than the longest a Mute accepts
    /// (clamped), relax intervals outside the schema. A Mute that ended meanwhile keeps its end until the next look: what it
    /// held back is due (#406).</summary>
    internal SideSnoozes Sanitize(DateTimeOffset t)
    {
        var longest = t.Adding(SettingsSpec.ActionMute.Max * 60);
        var now = this;
        foreach (var (side, was) in bySide)
        {
            var sn = was;
            if (sn.Until is { } u) sn = sn with { Until = u < longest ? u : longest };
            if (sn.RelaxMin != 0) sn = sn with { RelaxMin = (int)SettingsSpec.ActionRelax.Coerce(sn.RelaxMin) };
            if (sn.BackSince > t) sn = sn with { BackSince = null };
            now = now.Put(side, sn);
        }
        return now;
    }

    /// <summary>The clock was set back by <paramref name="d"/>: every Mute's end and margin count move with it (a Mute
    /// keeps its length).</summary>
    internal SideSnoozes ShiftBack(double d) =>
        new(bySide.ToValueMap(
            p => p.Key,
            p => p.Value with
            {
                Until = p.Value.Until?.ShiftedBack(d),
                BackSince = p.Value.BackSince?.ShiftedBack(d),
            }));

    public SideSnoozes() { }
    internal SideSnoozes(ValueMap<AlertSide, Snooze> bySide) => this.bySide = bySide;

    SideSnoozes With(AlertSide side, Snooze sn) => new(bySide.With(side, sn));
    SideSnoozes Without(AlertSide side) => new(bySide.Without(side));
    SideSnoozes Put(AlertSide side, Snooze sn) => sn.Until == null && sn.RelaxMin == 0 ? Without(side) : With(side, sn);
}

/// <summary><c>{"sides": {"low": {…}}}</c>; a side this version doesn't know is left out.</summary>
public sealed class SideSnoozesJson : JsonConverter<SideSnoozes>
{
    public override SideSnoozes Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options)
    {
        using var doc = JsonDocument.ParseValue(ref reader);
        if (doc.RootElement.ValueKind != JsonValueKind.Object
            || !doc.RootElement.TryGetProperty("sides", out var sides) || sides.ValueKind != JsonValueKind.Object)
            throw new JsonException("no sides");
        var all = ValueMap<AlertSide, Snooze>.Empty;
        foreach (var p in sides.EnumerateObject())
        {
            var sn = p.Value.Deserialize<Snooze>(options) ?? throw new JsonException("no snooze");
            if (AlertSide.FromRawValue(p.Name) is { } side) all = all.With(side, sn);
        }
        return new SideSnoozes(all);
    }

    public override void Write(Utf8JsonWriter writer, SideSnoozes value, JsonSerializerOptions options)
    {
        writer.WriteStartObject();
        writer.WriteStartObject("sides");
        foreach (var (side, sn) in value.All.InSideOrder(p => p.Key))
        {
            writer.WritePropertyName(side.RawValue);
            JsonSerializer.Serialize(writer, sn, options);
        }
        writer.WriteEndObject();
        writer.WriteEndObject();
    }
}

/// <summary>What Swift keeps beside the types: <c>muteAllForever</c>, <c>isBackByMargin</c>, <c>isOutOfRange</c>.
/// </summary>
public static class Mutes
{
    /// <summary><i>Mute all</i> without an end ("until you turn it off"): far in the future, finite so it encodes in
    /// JSON (Swift's <c>Date.distantFuture</c>, the same moment).</summary>
    public static readonly DateTimeOffset MuteAllForever = new(4001, 1, 1, 0, 0, 0, TimeSpan.Zero);

    /// <summary>The margin rule (SPEC §2): <paramref name="reading"/> is back in range by the margin for
    /// <paramref name="side"/>: moved <c>BackMgdl</c> further out it still matches no enabled kind of the side, so lows
    /// at least the margin above the low threshold (70 + 10: back from 80) and more than it above very low's when low
    /// is off (55 + 10: back from 66), highs below the high threshold minus it (180 − 10: back from 169); a rate side
    /// while its rate doesn't match; no data always (a reading came). Null = the reading can't tell: a rate side and a
    /// reading without a rate (a LO / HI is sent without one) is no sign the fast change stopped (SPEC §1).
    /// <paramref name="margin"/>: the notification actions' by default; a level episode's own end uses
    /// <c>Persistence.MarginMgdl</c> (<see cref="IsOutOfRange"/>).</summary>
    public static bool? IsBackByMargin(AlertSide side, GlucoseSample reading, AlertSettings s, int? margin = null)
    {
        double m = margin ?? s.NotificationActions.BackMgdl;
        bool Reaches(AlertKind k, double mgdl) => s[k].On && k.Reaches(mgdl, s[k].Threshold);
        switch (side)
        {
            // a LO / HI is beyond every threshold: never back in range, whatever the margin's edge
            case AlertSide.Low:
                if (reading.IsLo) return false;
                return !(Reaches(AlertKind.VeryLow, reading.Mgdl - m) || Reaches(AlertKind.Low, reading.Mgdl - m));
            case AlertSide.High:
                if (reading.IsHi) return false;
                return !(Reaches(AlertKind.High, reading.Mgdl + m) || Reaches(AlertKind.VeryHigh, reading.Mgdl + m)
                    || Reaches(AlertKind.ExtremelyHigh, reading.Mgdl + m));
            case AlertSide.FallingFast:
                return !s[AlertKind.FallingFast].On ? true
                    : reading.Held is { } falling ? falling > -s[AlertKind.FallingFast].Threshold : null;
            case AlertSide.RisingFast:
                return !s[AlertKind.RisingFast].On ? true
                    : reading.Held is { } rising ? rising < s[AlertKind.RisingFast].Threshold : null;
            default: return true;
        }
    }

    /// <summary><paramref name="reading"/> keeps a level episode of <paramref name="side"/> out of range (SPEC §1 "Back
    /// by the margin", #37): fresh, and not yet <c>Persistence.MarginMgdl</c> inside the side's threshold. No margin
    /// (0, the default): never, today's behaviour.</summary>
    public static bool IsOutOfRange(AlertSide side, GlucoseSample? reading, AlertSettings s, DateTimeOffset t) =>
        s.Persistence.MarginMgdl > 0 && s.On && reading is { } r
        && t.TimeIntervalSince(r.At) <= AlertEngine.Freshness
        && IsBackByMargin(side, r, s, s.Persistence.MarginMgdl) == false;
}
