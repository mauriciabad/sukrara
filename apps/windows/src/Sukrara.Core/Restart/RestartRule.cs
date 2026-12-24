// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>How Sukrara for Windows ended.</summary>
public enum AppEnd
{
    /// <summary>Quit: the menu, a sign-out, a restart of the PC, an update.</summary>
    Quit,
    /// <summary>Ended from outside without Sukrara's own quit: Task Manager's <i>End task</i>, <c>taskkill</c>. Someone
    /// wanted it closed.</summary>
    Closed,
    /// <summary>Its own fault: nobody asked for it.</summary>
    Fault,
}

public static class AppEnds
{
    /// <summary>Exit codes Windows' own ways of ending a program give it: Task Manager and <c>taskkill /f</c> (1),
    /// PowerShell's <c>Stop-Process</c> (-1), a console closed or Ctrl+C, a debugger or a session that ends. Sukrara
    /// never ends with one of them by itself.</summary>
    static readonly ValueSet<int> fromOutside = [1, -1, unchecked((int)0xc000013a), 0x40010004];

    extension(AppEnd)
    {
        /// <param name="exitCode">The process's exit code.</param>
        /// <param name="saidQuit">Sukrara said it was quitting (whatever happens after that is part of quitting).</param>
        /// <param name="wroteCrash">It wrote down a crash (<see cref="CrashRecord"/>), whatever its code is.</param>
        public static AppEnd Of(int exitCode, bool saidQuit, bool wroteCrash = false) =>
            saidQuit ? AppEnd.Quit
            : wroteCrash ? AppEnd.Fault
            : exitCode == 0 ? AppEnd.Quit
            : fromOutside.Contains(exitCode) ? AppEnd.Closed
            : AppEnd.Fault;
    }
}

/// <summary>THE decision of what happens after Sukrara for Windows ended (#321): start it again, how soon, or stop trying
/// and say so. Pure; <c>Sukrara.Restart</c> (the helper that outlives the app) does what it says.</summary>
public static class RestartRule
{
    public abstract record Step
    {
        Step() { }

        /// <summary>Nothing to do: it was closed on purpose.</summary>
        public sealed record Stay : Step;
        /// <param name="After">Seconds to wait first.</param>
        public sealed record Restart(double After) : Step;
        /// <summary>It stopped too many times in a row: say that nobody is monitoring, and leave it to the
        /// person.</summary>
        public sealed record GiveUp : Step;
    }

    /// <summary>How long to wait before each start in a row, in seconds. The first comes at once (a second, so that Windows
    /// has let the old process go), the last after a network or a service that caused it has had time to change.</summary>
    public static readonly ValueList<double> Waits = [1, 10, 60, 300];

    /// <summary>A run this long worked, in seconds: what stops it afterwards is a new problem, not the same loop.</summary>
    public const double Worked = 600;

    /// <param name="end">How it ended.</param>
    /// <param name="before">How many times in a row it had stopped before this run (0 = the person opened it).</param>
    /// <param name="ran">How long this run lasted, in seconds.</param>
    /// <returns>The step, and how many times in a row it has stopped now.</returns>
    public static (Step Step, int InARow) Next(AppEnd end, int before, double ran)
    {
        if (end != AppEnd.Fault) return (new Step.Stay(), 0);
        var inARow = (ran >= Worked ? 0 : Math.Max(0, before)) + 1;
        return (inARow <= Waits.Count ? new Step.Restart(Waits[inARow - 1]) : new Step.GiveUp(), inARow);
    }
}

/// <summary>What the helper writes down when Sukrara ended without quitting, for the next start.</summary>
/// <param name="At">When it ended.</param>
/// <param name="First">When the first stop of this row was (<paramref name="At"/> for a first one).</param>
/// <param name="InARow">How many in a row; 0 = closed from outside.</param>
/// <param name="Reason">What Windows said: "exit 0xc0000005 (access violation)".</param>
/// <param name="Restarts">The helper starts it again: the next run goes on counting.</param>
public sealed record AppStop(DateTimeOffset At, DateTimeOffset First, int InARow, string Reason, bool Restarts)
{
    public bool IsFault => InARow > 0;

    /// <summary>What the usual codes of a program's own fault mean.</summary>
    static readonly ValueMap<uint, string> faults = new Dictionary<uint, string>
    {
        [0xc0000005] = "access violation",
        [0xc0000017] = "no memory",
        [0xc000012d] = "no memory",
        [0xc00000fd] = "stack overflow",
        [0xc0000409] = "fail fast",
        [0xc000027b] = "error in a window",
        [0xe0434352] = ".NET error",
        [0x80131506] = ".NET fault",
        [0x80131623] = ".NET fail fast",
    }.ToValueMap();

    /// <summary>An exit code as <see cref="Reason"/> says it.</summary>
    public static string ReasonOf(int exitCode)
    {
        var code = "exit 0x" + exitCode.ToString("x", CultureInfo.InvariantCulture);
        return faults.TryGetValue(unchecked((uint)exitCode), out var fault) ? $"{code} ({fault})" : code;
    }
}

/// <summary>What the helper says when it gives up, in the app's language.</summary>
/// <param name="Title">After the last try.</param>
/// <param name="CannotOpenTitle">When Windows couldn't open Sukrara.</param>
public sealed record RestartWords(
    string Title, string Text, string CannotOpenTitle, string CannotOpenText, string Open, string Close);

/// <summary>What the helper needs to know, given to it at its start.</summary>
/// <param name="Pid">The app's process, with when it started: a number alone may be another program's by then.</param>
/// <param name="App">The app's .exe.</param>
/// <param name="Directory">Where it writes <see cref="AppStop"/> (<see cref="StopFiles"/>).</param>
/// <param name="InARow">How many times in a row Sukrara had stopped before this run.</param>
/// <param name="First">When the first of them was.</param>
public sealed record RestartOrder(
    int Pid, DateTimeOffset Started, string App, string Directory, int InARow, DateTimeOffset? First, RestartWords Words)
{
    /// <summary>The byte Sukrara sends the helper when it quits.</summary>
    public const byte Quitting = (byte)'q';

    /// <summary>The line the helper writes once it holds the app's process.</summary>
    public const string Watching = "watching";
}
