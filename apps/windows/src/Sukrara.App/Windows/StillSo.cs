// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>THE rule for a question that stays open while the world goes on (somebody allows this PC, an account is signed out,
/// another person's history is here): an answer counts only for what was true when it was asked.</summary>
static class StillSo
{
    /// <summary>What an answer does. It looks again in the very turn in which it sends something.</summary>
    /// <param name="about">What the question is about, compared by value; read now, as it is asked.</param>
    /// <param name="act">While that is still so.</param>
    /// <param name="again">Else: asks about what is so by then, or does nothing if nothing is left to ask.</param>
    public static Action Answer<T>(Func<T> about, Func<Task> act, Action again)
    {
        var asked = about();
        return () => MainActor.Start(async () =>
        {
            if (EqualityComparer<T>.Default.Equals(about(), asked)) await act();
            else again();
        });
    }
}
