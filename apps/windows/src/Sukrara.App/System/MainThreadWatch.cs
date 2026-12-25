// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Looks from outside whether the UI thread still takes work (Windows only). Every reading and every alert goes through
/// it, and it can stop without a crash: others saw WinUI's queue take work and never do it again after a PC's standby, with
/// the window still answering (microsoft/WindowsAppSDK#6797, the comment of 2026-10-24, Windows 11 26300). Sukrara would
/// look alive and alert nobody until Windows' own notice (<see cref="LastWord"/>), some 20 minutes later. So it ends as a crash does, and
/// is open again within seconds.</summary>
sealed class MainThreadWatch : IDisposable
{
    /// <summary>Between two looks (s).</summary>
    public const double Look = 15;
    /// <summary>So many looks without an answer, two minutes: no work of Sukrara's takes that long, nor does a PC that is busy.
    /// They are counted, not timed: a PC that slept, or froze Sukrara, looked at nothing meanwhile.</summary>
    public const int Most = 8;

    static readonly Log log = new("restart");

    readonly SynchronizationContext ui;
    readonly Action<Exception> stopped;
    readonly Func<double, CancellationToken, Task> sleep;
    readonly CancellationTokenSource closed = new();
    int answered;

    /// <param name="ui">The UI thread's.</param>
    /// <param name="stopped">It takes no work any more: called once, from another thread.</param>
    public MainThreadWatch(
        SynchronizationContext ui, Action<Exception> stopped, Func<double, CancellationToken, Task>? sleep = null)
    {
        (this.ui, this.stopped) = (ui, stopped);
        this.sleep = sleep ?? ((seconds, stop) => Task.Delay(TimeSpan.FromSeconds(seconds), stop));
        _ = Task.Run(Watch);
    }

    async Task Watch()
    {
        try
        {
            for (var question = 1; ; question++)
            {
                var mine = question;
                ui.Post(_ => Volatile.Write(ref answered, mine), null);
                for (var looks = 1; ; looks++)
                {
                    await sleep(Look, closed.Token).ConfigureAwait(false);
                    if (Volatile.Read(ref answered) == mine) break;
                    if (looks < Most) continue;
                    var hang = new TimeoutException($"the UI thread took no work for {Look * Most:0} s");
                    // told from a crash by its words, here and in the crash record
                    log.Error($"a hang: {hang.Message}");
                    stopped(hang);
                    return;
                }
            }
        }
        catch (OperationCanceledException) { }
    }

    public void Dispose() => closed.Cancel();
}
