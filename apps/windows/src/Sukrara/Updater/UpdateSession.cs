// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Desktop;

/// <summary>What the updater's window shows, and what the person answers there: the website's version's
/// (<see cref="FeedUpdater"/>) and the Microsoft Store's (<see cref="StoreUpdater"/>).</summary>
interface UpdateSession
{
    UpdateStep Step { get; }
    event Action? Changed;

    void Install();
    void Skip();
    /// <summary>Quits Sukrara for the update.</summary>
    void Restart();
    void CheckForUpdates();
    /// <summary>The window's × and every way out that changes nothing.</summary>
    void Close();
}
