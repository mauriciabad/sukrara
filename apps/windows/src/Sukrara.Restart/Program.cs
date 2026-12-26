// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using Sukrara.Core;

namespace Sukrara.Restart;

/// <summary>Starts Sukrara for Windows again when it stops by its own fault (#321). Sukrara starts this helper with
/// itself (<c>StopKeeper</c>) and it waits, using no processor, until Sukrara says it is quitting, and ends before it,
/// or until Sukrara ends: a fault → it does what <see cref="RestartRule"/> says. It registers nothing with Windows and
/// never outlives a quit, so it needs no permission and leaves nothing behind.</summary>
static class Program
{
    /// <summary>How long a Sukrara just opened has to take the stop (s), its first act. One that ends before never
    /// started: a missing file, a .NET that doesn't load.</summary>
    const double Opening = 60;

    static RestartOrder order = null!;
    static StopFiles files = null!;
    static AppStop stop = null!;
    /// <summary><see cref="stop"/> is on the disk: every start takes it away (<see cref="IsTaken"/>).</summary>
    static bool saved;

    [STAThread]
    static int Main(string[] args)
    {
        if (args is not [var json] || Coding.Decode<RestartOrder>(json) is not { } given) return 2;
        order = given;
        files = new StopFiles(order.Directory);
        // the app may have run for days before a helper that took another's place
        var already = Math.Max(0, DateTimeOffset.Now.TimeIntervalSince(order.Started));
        var since = Environment.TickCount64;
        var (end, reason) = WaitForEnd();
        var at = DateTimeOffset.Now;
        if (end == AppEnd.Quit) return 0;
        var (step, inARow) = RestartRule.Next(end, order.InARow, already + (Environment.TickCount64 - since) / 1000.0);
        stop = new AppStop(
            at, inARow > 1 ? order.First ?? at : at, inARow, reason, Restarts: step is RestartRule.Step.Restart);
        saved = files.Save(stop);
        switch (step)
        {
            case RestartRule.Step.Restart(var wait):
                if (OpenedWithin(wait)) break;
                // or uninstalled
                if (File.Exists(order.App) && !Open()) AskToOpen(order.Words.CannotOpenTitle, order.Words.CannotOpenText);
                break;
            case RestartRule.Step.GiveUp:
                AskToOpen(order.Words.Title, order.Words.Text);
                break;
        }
        return 0;
    }

    /// <summary>Waits until the app says it is quitting, or for its end: how, and what Windows said.</summary>
    static (AppEnd End, string Reason) WaitForEnd()
    {
        // "q" comes, or the app's end of the pipe closes with it. Heard while the app still runs: its last act at an
        // update is to wait for this helper, which runs from the folder that is replaced
        var quit = Task.Run(() => Console.OpenStandardInput().ReadByte() == RestartOrder.Quitting);
        int? code = null;
        // it ended before this helper could look: a start that failed at once
        var gone = false;
        try
        {
            using var process = Process.GetProcessById(order.Pid);
            // held from here on: its exit code stays with it, and its number isn't given to another
            _ = process.SafeHandle;
            if (process.StartTime == order.Started)
            {
                // for whoever reads it (the tests): whatever ends the app from now on is seen
                Console.WriteLine(RestartOrder.Watching);
                var ended = process.WaitForExitAsync();
                if (Task.WaitAny(ended, quit) == 1 && quit.Result) return (AppEnd.Quit, "");
                ended.Wait();
                code = process.ExitCode;
            }
            else gone = true;
        }
        catch (Exception e) when (e is ArgumentException or InvalidOperationException) { gone = true; }
        // any other refusal: not known, so nothing that could be a wish to close it is undone
        catch (Win32Exception) { }
        if (code is { } c) return (AppEnd.Of(c, quit.Result, files.HasCrash), AppStop.ReasonOf(c));
        return (quit.Result ? AppEnd.Quit : gone ? AppEnd.Fault : AppEnd.Closed, "unknown");
    }

    /// <summary>Waits <paramref name="seconds"/>, the time asleep too; true = Sukrara was opened meanwhile.</summary>
    static bool OpenedWithin(double seconds)
    {
        for (var until = Environment.TickCount64 + (long)(seconds * 1000); Environment.TickCount64 < until;)
        {
            if (IsOpened()) return true;
            Thread.Sleep((int)Math.Clamp(until - Environment.TickCount64, 0, 1000));
        }
        return IsOpened();
    }

    /// <summary>Sukrara was opened since it stopped: then it is no longer this helper's to open.</summary>
    static bool IsOpened() => IsTaken() || IsRunning();

    /// <summary>A start took the stop, also when Sukrara was quit again.</summary>
    static bool IsTaken() => saved && !files.Holds(stop);

    /// <summary>Another run of the app is there: what is left to know when the disk took no stop, or lets nobody take
    /// it.</summary>
    static bool IsRunning()
    {
        using var me = Process.GetCurrentProcess();
        var session = me.SessionId;
        return Process.GetProcessesByName(Path.GetFileNameWithoutExtension(order.App)).Any(p =>
        {
            using (p)
                try
                {
                    return p.Id != order.Pid && p.SessionId == session && !p.HasExited
                        && string.Equals(p.MainModule?.FileName, order.App, StringComparison.OrdinalIgnoreCase);
                }
                // it has ended since, or it is another person's
                catch (Exception e) when (e is Win32Exception or InvalidOperationException) { return false; }
        });
    }

    /// <summary>Opens Sukrara (it shows no window by itself, so the person's keyboard stays where it is). false =
    /// Windows couldn't, or it ended before it began.</summary>
    static bool Open()
    {
        try
        {
            using var process = Process.Start(new ProcessStartInfo(order.App)
            {
                UseShellExecute = false,
                WorkingDirectory = Path.GetDirectoryName(order.App),
            })!;
            for (var until = Environment.TickCount64 + (long)(Opening * 1000); Environment.TickCount64 < until;)
            {
                if (IsTaken()) return true;
                // once more: it may have begun, and ended, in between (its own helper sees to that), or left the work
                // to one that was there already
                if (process.WaitForExit(250)) return IsOpened();
            }
            return true; // it runs, only slowly
        }
        catch (Win32Exception) { return false; }
    }

    /// <summary>Asks to open Sukrara, again while Windows can't.</summary>
    static void AskToOpen(string title, string text)
    {
        while (Alert.Ask(title, text, order.Words, IsOpened) && !Open())
            (title, text) = (order.Words.CannotOpenTitle, order.Words.CannotOpenText);
    }
}
