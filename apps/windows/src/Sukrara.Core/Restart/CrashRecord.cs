// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using System.Text;

namespace Sukrara.Core;

/// <summary>Writes what stopped Sukrara while it is ending (the Mac's <c>SukraraCrash</c>, in C there), for the next start
/// (<see cref="StopFiles.Collect"/>). Its file is open from the start, so a full disk or a lost folder still takes it.
/// <para>Only the errors .NET sees come here: a fault in Windows' own code, or a stack that ran out, ends the process with
/// no word, and the exit code the helper reads is what is known of it.</para></summary>
public sealed class CrashRecord : IDisposable
{
    readonly FileStream file;
    readonly string about;
    readonly TimeSource clock;
    readonly long started = Environment.TickCount64;
    readonly Lock gate = new();
    bool written;

    /// <param name="path">Where it writes (<see cref="StopFiles.Raw"/>): emptied now.</param>
    /// <param name="about">What a report may say of this Sukrara and this PC, in lines.</param>
    /// <param name="clock">The time it is.</param>
    public CrashRecord(string path, string about, TimeSource? clock = null)
    {
        file = new FileStream(path, FileMode.Create, FileAccess.Write, FileShare.ReadWrite | FileShare.Delete);
        this.about = about;
        this.clock = clock ?? new SystemClock();
    }

    /// <summary>Writes <paramref name="error"/>; only the first one counts, what follows is its doing. Whoever comes
    /// second waits here until the first is on the disk: the process ends when the handler returns.</summary>
    public void Write(Exception error, bool onMainThread)
    {
        lock (gate)
        {
            if (written) return;
            written = true;
            var text = $"at: {clock.Now.ToUnixTimeSeconds()}\nup: {(Environment.TickCount64 - started) / 1000} s\n{about}"
                + $"thread: {(onMainThread ? "main" : "background")}\n{Describe(error)}\n";
            file.Write(Encoding.UTF8.GetBytes(text));
            file.Flush(flushToDisk: true);
        }
    }

    public void Dispose() => file.Dispose();

    const int Frames = 60;

    /// <summary>An error as a report may hold it: its kind, its code and the functions it went through, and the same of
    /// what caused it. Never its own words: they may quote a glucose value, a name or an address.</summary>
    public static string Describe(Exception error)
    {
        var lines = new List<string>();
        var left = Frames;
        for (var e = error; e != null; e = e.InnerException)
        {
            lines.Add($"{(e == error ? CrashRaw.Error : "caused by: ")}{e.GetType()} 0x{e.HResult:x8}");
            foreach (var frame in new StackTrace(e, fNeedFileInfo: false).GetFrames().Take(left))
            {
                left--;
                var function = frame.GetMethod() is { } m ? $"{m.DeclaringType}.{m.Name}" : "?";
                lines.Add($"  at {function} +0x{frame.GetILOffset():x}");
            }
        }
        return string.Join('\n', lines);
    }
}
