// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Graph;

// What the alert rules decided, as the card draws it (CardAlerts.swift): the badge under the value, the last-treatment
// slot and the mute lines on the chart. The card never decides these itself: the app's model computes them with the
// alert engine's rules (Sukrara.Alerts) and hands them in, so the badge and the alerts can't disagree and this library
// needs no alert settings.

/// <summary>What the alert rules say about the latest reading, for the badge under the value.</summary>
[JsonPolymorphic(TypeDiscriminatorPropertyName = "status")]
[JsonDerivedType(typeof(Quiet), "none")]
[JsonDerivedType(typeof(Needed), "needed")]
[JsonDerivedType(typeof(Taken), "taken")]
[JsonDerivedType(typeof(Paused), "paused")]
[JsonDerivedType(typeof(Muted), "muted")]
public abstract record AlertStatus
{
    AlertStatus() { }

    /// <summary>The side of a level alert, which decides the badge's colour (carbs answer lows, insulin
    /// highs).</summary>
    public enum Side { Low, High }

    /// <summary>The case of <see cref="None"/>.</summary>
    public sealed record Quiet : AlertStatus;

    /// <summary>Out of range and nothing logged that covers it: tell the user what to do.</summary>
    public sealed record Needed(Side Side) : AlertStatus
    {
        public new Side Side { get; init; } = Side;
    }

    /// <summary>Out of range, but <c>Treatment</c>'s mute window covers it until <c>Until</c> (epoch s).</summary>
    public sealed record Taken(Side Side, GraphMark Treatment, double Until) : AlertStatus
    {
        public new Side Side { get; init; } = Side;
    }

    /// <summary>Out of range, muted on this device (the side's Mute, or Mute all) until <c>Until</c> (<c>Never</c> =
    /// until turned back on).</summary>
    public sealed record Paused(Side Side, double Until) : AlertStatus
    {
        public new Side Side { get; init; } = Side;
    }

    /// <summary>In range (or no current reading) while Mute all is on, until <c>Until</c> (<c>Never</c> = until turned
    /// back on).</summary>
    public sealed record Muted(double Until) : AlertStatus;

    /// <summary>In range, stale, or alerts off: no badge.</summary>
    public static readonly AlertStatus None = new Quiet();

    /// <summary>Mute all without an end: far in the future, finite so it encodes in JSON (the alert engine's NEVER;
    /// Swift's <c>Date.distantFuture</c>, 1 January 4001).</summary>
    public const double Never = 64_092_211_200;

    /// <summary>When the decision's mute ends, for the kinds that have one (<c>AlertStatus.until</c>).</summary>
    internal double? MuteEnd => this switch
    {
        Taken s => s.Until,
        Paused s => s.Until,
        Muted s => s.Until,
        _ => null,
    };

    /// <summary>Whether this decision still holds at <paramref name="now"/>: a mute that has run out (an old widget
    /// snapshot drawn later) no longer says anything, rather than counting "0m left" or guessing what the alert engine
    /// would say now.</summary>
    internal AlertStatus Current(double now) => MuteEnd is { } until && until <= now ? None : this;
}

/// <summary>The entry in the last-treatment slot beside the value.</summary>
public static class LastTreatment
{
    /// <param name="Tr">The treatment.</param>
    /// <param name="Until">Its mute's end (epoch s); null = its kind mutes nothing in the settings.</param>
    /// <param name="Carbs">While <c>Tr</c> is rapid insulin whose mute runs: the newest recent carbs (drawn concentric
    /// where there's room).</param>
    public sealed record Info(GraphMark Tr, double? Until, Companion? Carbs = null)
    {
        /// <summary>Share of the mute window left at <paramref name="now"/>, 0 when over or none.</summary>
        internal double Left(double now) =>
            Until is { } u ? Math.Min(Math.Max((u - now) / Math.Max(u - Tr.T, 1), 0), 1) : 0;
    }

    /// <summary>The carbs drawn with running insulin (an <see cref="LastTreatment.Info"/> without a companion of its
    /// own). </summary>
    public sealed record Companion(GraphMark Tr, double? Until)
    {
        internal Info Info => new(Tr, Until);
    }
}

/// <summary>Everything alert-related a card draws. <c>None</c> = alerts off or not known yet: no badge, no slot entry,
/// no mute lines.</summary>
public sealed record CardAlerts
{
    public AlertStatus Status { get; init; } = AlertStatus.None;
    public LastTreatment.Info? Last { get; init; }
    /// <summary>Each treatment's mute end (epoch s) by <c>GraphMark.Id</c>; a treatment missing here mutes nothing (no
    /// mute line).</summary>
    public ValueMap<string, double> MuteEnds { get; init; } = ValueMap<string, double>.Empty;
    /// <summary><c>Status</c> is paused by a trend (a high falling back into range): its end moves with every reading, unlike a
    /// Mute's. Only for the app that decides it; a widget's file leaves it out.</summary>
    [JsonIgnore]
    public bool ByTrend { get; init; }

    public CardAlerts() { }

    public CardAlerts(
        AlertStatus? status = null, LastTreatment.Info? last = null, ValueMap<string, double>? muteEnds = null) =>
        (Status, Last, MuteEnds) = (status ?? AlertStatus.None, last, muteEnds ?? ValueMap<string, double>.Empty);

    public static readonly CardAlerts None = new();

    internal double? MuteUntil(GraphMark m) => MuteEnds.TryGetValue(m.Id, out var until) ? until : null;
}

/// <summary>The badge's mute wording (contracts/alerts/copy.json <c>pill</c>, en + es; the words are
/// <see cref="CardWords"/>).</summary>
static class BadgeCopy
{
    /// <summary>Whole minutes left of <paramref name="seconds"/>, partial minutes rounded up ("1 min" until it is
    /// over). </summary>
    public static int LeftMin(double seconds) => ((int)Math.Max(0, seconds) + 59) / 60;

    /// <summary>The pill while Mute all runs in range: "Muted · 1h 12m" / "Silenciadas · 1 h 12 min".</summary>
    public static string Pill(int leftMin, CardWords w) => w.Drawn.MutedFor(Durations.Compact(leftMin, w.Drawn.Durations));
}

/// <summary>The treatment-mark options of the settings schema (<c>contracts/settings/settings.json</c> "options":
/// markKind, markPart, markParts.*, markDefault.*). Replaced by the generated <c>SettingsSpec</c> once it carries
/// options.</summary>
static class MarkSchema
{
    public static readonly ValueList<string> Kinds = ["rapid", "long", "carbs", "note"];
    public static readonly ValueList<string> Parts = ["point", "line", "amount", "time"];

    public static readonly IReadOnlyDictionary<string, ValueList<string>> PartsOf =
        new Dictionary<string, ValueList<string>>
        {
            ["rapid"] = ["point", "line", "amount", "time"],
            ["long"] = ["point", "amount", "time"],
            ["carbs"] = ["point", "line", "amount", "time"],
            ["note"] = ["point"],
        };

    public static readonly IReadOnlyDictionary<string, ValueList<string>> DefaultsOf =
        new Dictionary<string, ValueList<string>>
        {
            ["rapid"] = ["point", "line", "amount", "time"],
            ["long"] = ["point", "amount", "time"],
            ["carbs"] = ["point"],
            ["note"] = ["point"],
        };
}
