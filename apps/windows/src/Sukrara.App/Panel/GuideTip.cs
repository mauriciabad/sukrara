// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>THE rule of the panel's card guide tip (#303, <i>Graph and metrics</i>; Android's
/// <c>BannerKind.LearnTheCard</c>): one day after Sukrara was first used on this PC (<see cref="After"/>; its data
/// folder's creation date, which an update keeps), while the card shows, setup is done, no alert is under way and no
/// other notice is in the panel (a fix always comes first: notices never stack between the person and their glucose).
/// <i>See examples</i> or <i>Not now</i> closes it for good (<c>general.guideTipClosed</c>); the guide stays in the
/// window's Guides.</summary>
static class GuideTip
{
    /// <summary>How long after the first use (s): a day of the card seen, setup's own steps first.</summary>
    public const double After = 24 * 3600;

    public sealed record Facts
    {
        /// <summary>When Sukrara was first used here; null = not known (never shown).</summary>
        public DateTimeOffset? FirstUse { get; init; }
        public bool Closed { get; init; }
        /// <summary>An alert episode is under way.</summary>
        public bool Alerting { get; init; }
        /// <summary>Another notice is in the panel (notifications, the alert sources tip, a blocked feature, an alert
        /// not shown, an update).</summary>
        public bool OtherNotice { get; init; }
        public bool SetupDone { get; init; } = true;
        /// <summary>The card shows (monitoring, a value or its reason not in its place).</summary>
        public bool CardShown { get; init; } = true;
    }

    public static bool Shows(Facts f, DateTimeOffset now) =>
        !f.Closed && f.FirstUse is { } first && now.TimeIntervalSince(first) >= After
        && f.SetupDone && f.CardShown && !f.Alerting && !f.OtherNotice;

    /// <summary>When Sukrara was first used on this PC: its data folder's creation date (<c>SukraraPaths.Root</c>, made
    /// on the first launch and kept by every update); null when it doesn't exist yet.</summary>
    public static DateTimeOffset? FirstUse(SukraraPaths paths) =>
        Directory.Exists(paths.Root) ? new DateTimeOffset(Directory.GetCreationTimeUtc(paths.Root)) : null;
}
