// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>THE list of Sukrara's programs that run from its folder. All of them have to end before an update takes the
/// folder's place: each in its own way (the app's quit tells them), waited for here, with a limit. Velopack ends by force
/// whatever is left, wherever it is in the folder, so one that is missing here loses its last words, never the
/// update.</summary>
static class OwnPrograms
{
    /// <summary>Their file names without <c>.exe</c>. A new one goes here. <c>java</c>: the logic's (docs/67), of this folder like
    /// the others; whoever else runs Java isn't meant.</summary>
    public static readonly ValueList<string> Names = ["Sukrara", "Sukrara.Restart", "java"];

    /// <summary>How long the last one of them may take (s): less than the 60 s Velopack waits for the app itself.</summary>
    public const double Patience = 20;

    static readonly Log log = new("update");

    /// <summary>Sukrara quits for an update: its last act is to wait for the others.</summary>
    public static bool Awaited { get; set; }

    /// <summary>Waits until no other program of this folder runs; false = <paramref name="patience"/> ended first. The app
    /// calls it last of all when it quits for an update: Velopack begins when the app ends.</summary>
    /// <param name="running">Those that run now (tests give their own).</param>
    /// <param name="wait">Waits so many seconds.</param>
    public static bool WaitForTheOthers(
        double patience = Patience, Func<IReadOnlyList<string>>? running = null, Action<double>? wait = null)
    {
        const double look = 0.1;
        running ??= Others;
        wait ??= seconds => Thread.Sleep(TimeSpan.FromSeconds(seconds));
        for (var left = patience; ; left -= look)
        {
            var others = running();
            if (others.Count == 0) return true;
            if (left <= 0)
            {
                log.Error($"ended for an update with {string.Join(", ", others)} still running");
                return false;
            }
            wait(look);
        }
    }

    static List<string> Others()
    {
        var folder = AppContext.BaseDirectory;
        var o = new List<string>();
        foreach (var process in Names.SelectMany(Process.GetProcessesByName))
            using (process)
                try
                {
                    if (process.Id != Environment.ProcessId
                        && process.MainModule?.FileName.StartsWith(folder, StringComparison.OrdinalIgnoreCase) == true)
                        o.Add(process.ProcessName);
                }
                // it has ended since, or it is another person's
                catch (Exception e) when (e is Win32Exception or InvalidOperationException) { }
        return o;
    }
}
