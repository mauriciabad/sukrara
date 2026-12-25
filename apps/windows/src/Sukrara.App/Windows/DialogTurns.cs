// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>Whose turn it is to show a dialog in a window: WinUI ends the app at a second one at once, and its alerts with
/// it. One that a click opens isn't opened again by a second click; a question waits until the dialog before it closed, so
/// none is lost and no answer reaches another question. Used on the UI thread.</summary>
sealed class DialogTurns
{
    /// <summary>What is shown or waits, in order.</summary>
    readonly List<string> asked = [];
    /// <summary>Done once the last of them has closed.</summary>
    Task last = Task.CompletedTask;

    /// <summary>A dialog shows, or waits to.</summary>
    public bool Busy => asked.Count > 0;

    /// <summary>Shows it unless something shows already; done when it is closed.</summary>
    /// <returns>Whether it was shown.</returns>
    public async Task<bool> Alone(Func<Task> show) => !Busy && await InTurn("", show);

    /// <summary>Shows it once those before it have closed; done when it is closed itself. The same question, still open or
    /// waiting, isn't asked twice: the one there stands for both.</summary>
    /// <param name="what">The question's words.</param>
    /// <returns>Whether it was shown.</returns>
    public async Task<bool> InTurn(string what, Func<Task> show)
    {
        if (asked.Contains(what)) return false;
        asked.Add(what);
        var (before, closed) = (last, new TaskCompletionSource());
        last = closed.Task;
        try
        {
            await before;
            await show();
            return true;
        }
        finally
        {
            // also after an error: the next one must not wait for ever
            asked.Remove(what);
            closed.SetResult();
        }
    }
}
