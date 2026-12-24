// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>THE mute / remind-less state lines (SPEC §2 "Copy"): every case of <c>contracts/alerts/copy.json</c>,
/// English and Spanish (<c>l</c>: the language the app speaks, null = <c>AppLanguage.Current</c>; the log passes
/// <c>En</c>). Durations only through <see cref="Durations"/>. Lines are sentence case; the Mac's menu items are
/// title-style. The card's pill ("Muted · 1h 12m") is the renderer's (<c>CardWords</c>).</summary>
public static class MuteCopy
{
    static bool Es(AppLanguage? l) => (l ?? AppLanguage.Current) == AppLanguage.Es;

    /// <summary>The side's name ("low" covers very low, "high" very high and extremely high), short and plural (the
    /// owner, 2026-11-14: "'Low alerts muted' can simply be 'Lows muted'"): "Lows" / "Bajas"; Spanish plural nouns, so
    /// "silenciadas" agrees ("Alertas sin datos").</summary>
    public static string SideName(AlertSide side, AppLanguage? l = null) => (side, Es(l)) switch
    {
        (AlertSide.Low, false) => "Lows",
        (AlertSide.High, false) => "Highs",
        (AlertSide.FallingFast, false) => "Falling fast",
        (AlertSide.RisingFast, false) => "Rising fast",
        (_, false) => "No data",
        (AlertSide.Low, true) => "Bajas",
        (AlertSide.High, true) => "Altas",
        (AlertSide.FallingFast, true) => "Bajadas rápidas",
        (AlertSide.RisingFast, true) => "Subidas rápidas",
        (_, true) => "Alertas sin datos",
    };

    /// <summary>"12 min left" / "quedan 12 min" ("queda" for a single unit of 1: "queda 1 h").</summary>
    static string Left(int min, AppLanguage? l)
    {
        var d = Durations.Text(min);
        if (!Es(l)) return $"{d} left";
        var m = Math.Max(0, min);
        return ((m >= 60 && m % 60 == 0 ? m / 60 : m) == 1 ? "queda " : "quedan ") + d;
    }

    /// <summary>"Lows muted" / "Bajas silenciadas".</summary>
    static string SideAlertsMuted(AlertSide side, AppLanguage? l) =>
        Es(l) ? $"{SideName(side, l)} silenciadas" : $"{SideName(side, l)} muted";

    /// <summary>"Lows muted · 12 min left".</summary>
    public static string SideMuted(AlertSide side, int leftMin, AppLanguage? l = null) =>
        $"{SideAlertsMuted(side, l)} · {Left(leftMin, l)}";

    /// <summary>"Lows muted after carbs · 12 min left", "Highs muted after insulin · 1 h left".</summary>
    public static string SideAfter(AlertSide side, TreatmentKind treatment, int leftMin, AppLanguage? l = null)
    {
        var carbs = treatment == TreatmentKind.Carbs;
        var after = Es(l) ? carbs ? "tras los hidratos" : "tras la insulina" : carbs ? "after carbs" : "after insulin";
        return $"{SideAlertsMuted(side, l)} {after} · {Left(leftMin, l)}";
    }

    /// <summary>"Highs muted while falling back into range" (no end of its own).</summary>
    public static string SideFalling(AlertSide side, AppLanguage? l = null) =>
        $"{SideAlertsMuted(side, l)} " + (Es(l) ? "mientras baja hacia el rango" : "while falling back into range");

    /// <summary>"Lows muted while rising back into range" (#193; no end of its own).</summary>
    public static string SideRising(AlertSide side, AppLanguage? l = null) =>
        $"{SideAlertsMuted(side, l)} " + (Es(l) ? "mientras sube hacia el rango" : "while rising back into range");

    /// <summary>"Lows: remind every 30 min".</summary>
    public static string SideLess(AlertSide side, int intervalMin, AppLanguage? l = null) =>
        Es(l) ? $"{SideName(side, l)}: avisar cada {Durations.Text(intervalMin)}"
            : $"{SideName(side, l)}: remind every {Durations.Text(intervalMin)}";

    /// <summary>Mute all for a time: "Alerts muted · 1 h 12 min left".</summary>
    public static string AllTimed(int leftMin, AppLanguage? l = null) =>
        (Es(l) ? "Alertas silenciadas · " : "Alerts muted · ") + Left(leftMin, l);
    public static string AllForever(AppLanguage? l = null) =>
        Es(l) ? "Alertas silenciadas hasta que lo desactives" : "Alerts muted until you turn it off";

    /// <summary>The silent notification while a side is muted (it can't count down: it says the end).</summary>
    public static string NotificationTitle(AlertSide side, AppLanguage? l = null) => SideAlertsMuted(side, l);
    public static string NotificationText(string until, AppLanguage? l = null) =>
        Es(l) ? $"Hasta las {until}" : $"Until {until}";

    /// <summary>While the night alerts apply (#38): "Night alerts until 7:00" (<paramref name="until"/>: the clock time
    /// they end).</summary>
    public static string NightUntil(string until, AppLanguage? l = null) =>
        Es(l) ? $"Alertas de noche hasta las {until}" : $"Night alerts until {until}";

    /// <summary>A Mute choice: "For 30 min", "For 1 h".</summary>
    public static string Choice(int minutes, AppLanguage? l = null) =>
        (Es(l) ? "Durante " : "For ") + Durations.Text(minutes);
    public static string ChoiceForever(AppLanguage? l = null) =>
        Es(l) ? "Hasta que lo desactives" : "Until you turn it off";
    /// <summary>The menu item (title case in English, as on the Mac).</summary>
    public static string MenuForever(AppLanguage? l = null) =>
        Es(l) ? "Hasta que lo desactives" : "Until You Turn It Off";

    /// <summary>The line for Mute all ending at <paramref name="until"/> (<c>Mutes.MuteAllForever</c> = indefinite),
    /// null once it is over.</summary>
    public static string? AllLine(DateTimeOffset until, DateTimeOffset now, AppLanguage? l = null) =>
        until <= now ? null
        : until >= Mutes.MuteAllForever ? AllForever(l) : AllTimed(LeftAt(until, now), l);

    /// <summary>The line for a quiet reason on <paramref name="side"/>, counting down at <paramref name="now"/>; null
    /// once a timed one is over (never claims a quiet that has ended).</summary>
    public static string? Line(QuietReason reason, AlertSide side, DateTimeOffset now, AppLanguage? l = null) =>
        reason switch
        {
            QuietReason.Treatment q => q.Until <= now ? null : SideAfter(side, q.Kind, LeftAt(q.Until, now), l),
            QuietReason.FallingBack => SideFalling(side, l),
            QuietReason.RisingBack => SideRising(side, l),
            QuietReason.SideMuted q => q.Until <= now ? null : SideMuted(side, LeftAt(q.Until, now), l),
            QuietReason.AllMuted q => AllLine(q.Until, now, l),
            _ => null,
        };

    static int LeftAt(DateTimeOffset until, DateTimeOffset now) => Durations.MinutesLeft(until.TimeIntervalSince(now));
}
