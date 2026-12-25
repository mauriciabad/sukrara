// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Why following can't continue (<c>LinkState.Broken</c>): a reason the app words in the person's language,
/// never text the follower runtime wrote in English (#77).</summary>
public enum LinkProblem
{
    /// <summary>The PC's secret store doesn't give the follower key (often for a while: Sukrara keeps
    /// trying).</summary>
    KeyUnreadable,
    /// <summary>The stored follower state can't be read: stop following and join again.</summary>
    StateDamaged,
    /// <summary>Stop following couldn't remove the follower key.</summary>
    KeyNotRemoved,
}
