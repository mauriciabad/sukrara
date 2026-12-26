// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A LibreView maintenance window ahead, in words, for the panel and Settings › Source (the Mac's
/// <c>MaintenanceAhead</c>, LibreLinkUpRows.swift).</summary>
static class MaintenanceAhead
{
    /// <summary>"LibreView maintenance today, 22:00–23:00: LibreLinkUp sends no glucose then".</summary>
    public static string Text(MaintenanceWindow w, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var range = $"{Clock.Time(w.Start)}–{Clock.Time(w.End)}";
        return L10n.F(
            $"LibreView maintenance {Day(w.Start, now, zone)}, {range}: LibreLinkUp sends no glucose then");
    }

    /// <summary>"today", "tomorrow", else a short weekday and date ("Thu 3 Dec").</summary>
    public static string Day(DateTimeOffset d, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        zone ??= TimeZoneInfo.Local;
        var day = TimeZoneInfo.ConvertTime(d, zone).Date;
        var today = TimeZoneInfo.ConvertTime(now, zone).Date;
        if (day == today) return L10n.T("today");
        if (day == today.AddDays(1)) return L10n.T("tomorrow");
        var pattern = AppLanguage.Current == AppLanguage.Es ? "ddd, d MMM" : "ddd d MMM";
        return day.ToString(pattern, AppLanguage.Current.Locale);
    }

    /// <summary>The panel's line about the window <paramref name="w"/>: from <c>LibreViewStatus.WarnHome</c> before its
    /// start until it starts (null otherwise).</summary>
    public static string? Panel(MaintenanceWindow w, DateTimeOffset now) =>
        w.Start > now && w.Start.TimeIntervalSince(now) <= LibreViewStatus.WarnHome ? Text(w, now) : null;
}
