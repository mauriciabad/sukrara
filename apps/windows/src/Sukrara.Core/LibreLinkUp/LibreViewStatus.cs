// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>One of LibreView's maintenance windows for the account's region.</summary>
/// <param name="Start">When it begins.</param>
/// <param name="End">When it is planned to end.</param>
/// <param name="Live">Abbott marks it in progress.</param>
public sealed record MaintenanceWindow(DateTimeOffset Start, DateTimeOffset End, bool Live = false);

/// <summary>When a maintenance ahead is said (contracts/sources/librelinkup/status.json). The logic reads Abbott's page and
/// says which window is next (docs/67 <c>sources</c>).</summary>
public static class LibreViewStatus
{
    /// <summary>The panel says a window ahead from this long before its start (Settings › Source once known).</summary>
    public const double WarnHome = 43200;
    /// <summary>The one quiet notification goes this long before a window's start.</summary>
    public const double NotifyBefore = 3600;
}
