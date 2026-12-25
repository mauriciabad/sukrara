// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary><i>Copy report</i> of the panel's "An alert couldn't be shown": the alert posts Windows refused (step and
/// error), the app's and Windows' versions; nothing personal. The same lines as the Android alert checklist's report. The
/// panel puts it on the clipboard.</summary>
static class AlertReport
{
    public static string Text(IEnumerable<string> failedSteps, string version, string os) =>
        $"Sukrara {version} · Windows {os}\n"
        + $"Alert steps failed: {string.Join(", ", failedSteps.Order(StringComparer.Ordinal))}";

    /// <summary>This PC's.</summary>
    public static string Text(IEnumerable<string> failedSteps) => Text(
        failedSteps, AppBuild.Current.Report(AppBuild.Version), Environment.OSVersion.Version.ToString(3));
}
