// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>One of LibreView's maintenance windows for the account's region.</summary>
/// <param name="Start">When it begins.</param>
/// <param name="End">When it is planned to end.</param>
/// <param name="Live">Abbott marks it in progress.</param>
public sealed record MaintenanceWindow(DateTimeOffset Start, DateTimeOffset End, bool Live = false);

/// <summary>LibreView's maintenance windows from Abbott's public status page (contracts/sources/librelinkup/status.json;
/// Android <c>LibreViewStatus</c>): which windows are the account's region's, the end of the one it is in and the next one
/// ahead. Pure: <c>LibreLinkUpSource</c> fetches the page. A 911 from LibreLinkUp is what says maintenance; the page only
/// adds times.</summary>
public static partial class LibreViewStatus
{
    public static readonly Uri Url = new("https://status.freestyle.abbott/api/v2/summary.json");
    /// <summary>For the windows ahead, while LibreLinkUp is a signed-in source.</summary>
    public const double Every = 21600;
    /// <summary>While LibreLinkUp is in maintenance, for its end.</summary>
    public const double MaintenanceEvery = 600;
    public const double Timeout = 15;
    /// <summary>The panel says a window ahead from this long before its start (Settings › Source once known).</summary>
    public const double WarnHome = 43200;
    /// <summary>The one quiet notification goes this long before a window's start.</summary>
    public const double NotifyBefore = 3600;

    /// <summary>LibreLinkUp's region (the login's redirect) → the page's region components (eu2 is the UK's).</summary>
    public static readonly ValueMap<string, ValueList<string>> Regions = new Dictionary<string, ValueList<string>>
    {
        ["us"] = ["United States"],
        ["eu"] = ["Europe, Middle East, Africa"],
        ["eu2"] = ["UK & Ireland"],
        ["de"] = ["Germany"],
        ["fr"] = ["France"],
        ["jp"] = ["Japan"],
        ["ap"] = ["Other Asia"],
        ["au"] = ["Australia, New Zealand"],
        ["ae"] = ["United Arab Emirates"],
        ["ca"] = ["Canada"],
        ["la"] = ["Latin America"],
        ["ru"] = ["Russia"],
        ["cn"] = ["China"],
    }.ToValueMap();

    /// <summary>The component groups that are LibreLinkUp's and LibreView's servers (others list stray
    /// regions).</summary>
    public static readonly ValueList<string> Groups = ["LibreLinkUp Mobile App", "LibreView Web App"];

    static readonly ValueSet<string> liveStatuses = ["in_progress", "verifying"];

    [GeneratedRegex(
        @"\A(2[0-9]{3})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2}):([0-9]{2})(?:\.[0-9]+)?(?:Z|([+-])([0-9]{2}):([0-9]{2}))\z")]
    private static partial Regex Stamp();

    /// <summary>A status page time (<c>2026-11-18T13:00:00.000-08:00</c>, or <c>Z</c>); null when it isn't one.</summary>
    public static DateTimeOffset? Time(string? text)
    {
        if (text == null || Stamp().Match(text.Trim()) is not { Success: true } m) return null;
        int Part(int i) => int.Parse(m.Groups[i].ValueSpan, CultureInfo.InvariantCulture);
        if (LibreLinkUp.Utc(Part(1), Part(2), Part(3), Part(4), Part(5), Part(6)) is not { } local) return null;
        if (!m.Groups[7].Success) return local;
        var zone = Part(8) * 3600.0 + Part(9) * 60;
        return local.AddingTimeInterval(m.Groups[7].Value == "+" ? -zone : zone);
    }

    /// <summary>Whether <paramref name="body"/> is the status page's answer.</summary>
    public static bool Understands(JsonElement body) => body.List("scheduled_maintenances") != null;

    /// <summary>The maintenance windows the page (<paramref name="body"/>, its whole object) lists for LibreLinkUp's
    /// <paramref name="region"/> (null = not known: none), sorted by start.</summary>
    public static ValueList<MaintenanceWindow> Windows(JsonElement body, string? region)
    {
        if (region == null || !Regions.TryGetValue(region, out var names)) return [];
        var groupNames = new Dictionary<string, string>();
        foreach (var c in body.List("components") ?? [])
            if (c.Bool("group") == true && c.String("id") is { } id && c.String("name") is { } name) groupNames[id] = name;
        bool Ours(JsonElement c) =>
            c.String("name") is { } name && names.Contains(name)
            && c.String("group_id") is { } id && groupNames.TryGetValue(id, out var group) && Groups.Contains(group);

        var windows = new List<MaintenanceWindow>();
        foreach (var m in body.List("scheduled_maintenances") ?? [])
        {
            if (m.String("status") is not { } status || status != "scheduled" && !liveStatuses.Contains(status)) continue;
            if (Time(m.String("scheduled_for")) is not { } start || Time(m.String("scheduled_until")) is not { } end
                || end <= start)
                continue;
            if ((m.List("components") ?? []).Any(Ours))
                windows.Add(new MaintenanceWindow(start, end, liveStatuses.Contains(status)));
        }
        return windows.OrderBy(w => w.Start).ThenBy(w => w.End).ToValueList();
    }

    /// <summary>The end of the window the region is in at <paramref name="now"/> (live, or its start has come), the
    /// latest of several; null = none known (no window, or one past its planned end: no time is made up).</summary>
    public static DateTimeOffset? Until(ValueList<MaintenanceWindow> windows, DateTimeOffset now) =>
        windows.Where(w => now < w.End && (w.Live || w.Start <= now)).Max(w => (DateTimeOffset?)w.End);

    /// <summary>The next window that hasn't begun (the warn-ahead), null = none listed.</summary>
    public static MaintenanceWindow? Upcoming(ValueList<MaintenanceWindow> windows, DateTimeOffset now) =>
        windows.FirstOrDefault(w => w.Start > now && !w.Live);
}
