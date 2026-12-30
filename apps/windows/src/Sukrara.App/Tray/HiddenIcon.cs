// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.Win32;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Whether Windows keeps Sukrara's icon behind the ^ (docs/65 "Out of the ^"). Windows 11 writes down each program's
/// icons under <c>Control Panel\NotifyIconSettings</c>, with what the person chose; only read here: the choice is theirs, and
/// Windows' page for it is one button away. Windows 10 writes nothing: then nobody knows.</summary>
/// <param name="ask">Reads what Windows says now (a test gives its own).</param>
sealed class HiddenIcon(Func<bool?> ask, TimeSource? clock = null)
{
    const string Icons = @"Control Panel\NotifyIconSettings";
    /// <summary>How long (s) an answer holds: the panel asks each time it draws.</summary>
    const double Holds = 10;

    static readonly Log log = new("tray");

    /// <summary>Of <paramref name="program"/>, by Windows' registry.</summary>
    public HiddenIcon(string program) : this(() => Of(Read(), program)) { }

    readonly TimeSource clock = clock ?? new SystemClock();
    (DateTimeOffset At, bool? Hidden)? last;

    /// <summary>An icon as Windows wrote it down. <paramref name="Shown"/>: the person's switch; null = never touched.
    /// </summary>
    internal readonly record struct Entry(string? Program, int? Id, int? Shown);

    /// <summary>true = behind the ^, false = in sight, null = Windows doesn't say.</summary>
    public bool? Now
    {
        get
        {
            if (last is { } was && Math.Abs(clock.Now.TimeIntervalSince(was.At)) < Holds) return was.Hidden;
            bool? hidden = null;
            try { hidden = ask(); }
            catch (Exception e) { log.Error($"where the icon is wasn't read ({e.GetType().Name})"); }
            last = (clock.Now, hidden);
            return hidden;
        }
    }

    /// <summary>A new icon goes behind the ^ and stays there until its switch is on.</summary>
    internal static bool? Of(IEnumerable<Entry> icons, string program)
    {
        var ours = icons.Where(i => i.Id == TrayIcon.Id && IsOf(i.Program, program)).ToList();
        return ours.Count == 0 ? null : ours.All(i => i.Shown is null or 0);
    }

    /// <summary>Windows writes a program under one of its own folders as <c>{the folder's GUID}\the rest</c>: the Microsoft Store's
    /// version is in Program Files.</summary>
    static bool IsOf(string? written, string program) =>
        written is ['{', ..] && written.IndexOf('}') is > 0 and var end
            ? program.EndsWith(written[(end + 1)..], StringComparison.OrdinalIgnoreCase)
            : string.Equals(written, program, StringComparison.OrdinalIgnoreCase);

    static List<Entry> Read()
    {
        List<Entry> all = [];
        using var icons = Registry.CurrentUser.OpenSubKey(Icons);
        foreach (var name in icons?.GetSubKeyNames() ?? [])
        {
            using var icon = icons!.OpenSubKey(name);
            all.Add(new(
                icon?.GetValue("ExecutablePath") as string, icon?.GetValue("UID") as int?, icon?.GetValue("IsPromoted") as int?));
        }
        return all;
    }
}
