// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Reflection;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What the running build is (docs/DEVELOPMENT.md › Development and release builds): a published release, or a
/// development build (CI, every local build) of a commit after the release its version names. The assembly's metadata
/// <c>SukraraBuild</c> carries it, written by the release build from <c>tools/release/build-info.sh</c>; anything else is a
/// development build, so nothing claims to be a release by accident. Android: <c>AppBuild</c> in
/// <c>:core:model</c>.</summary>
abstract record AppBuild
{
    AppBuild() { }

    sealed record Published : AppBuild;

    /// <summary>A published release (Swift's <c>.release</c>).</summary>
    public static readonly AppBuild Release = new Published();

    /// <summary><c>Commits</c> since the release commit, <c>Commit</c> HEAD's short hash, <c>Date</c> its commit date
    /// (yyyy-mm-dd); null when unknown.</summary>
    public sealed record Development(int? Commits, string? Commit, string? Date) : AppBuild;

    /// <summary>The metadata's value: "release", or "development &lt;commits> &lt;commit> &lt;yyyy-mm-dd>" ("?" =
    /// unknown).</summary>
    public static AppBuild Of(string? infoValue)
    {
        var parts = (infoValue ?? "").Trim().Split(' ');
        if (parts is ["release"]) return Release;
        string? Part(int i) =>
            parts[0] == "development" && i < parts.Length && parts[i] is not ("?" or "") ? parts[i] : null;
        return new Development(
            Commits: int.TryParse(Part(1), NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out var n)
                ? n : null,
            Commit: Part(2) is { } c && c.All(char.IsLetterOrDigit) ? c : null,
            Date: Part(3) is { } d && Day(d) != null ? d : null);
    }

    /// <summary>This app's.</summary>
    public static AppBuild Current => Of(
        typeof(AppBuild).Assembly.GetCustomAttributes<AssemblyMetadataAttribute>()
            .FirstOrDefault(a => a.Key == "SukraraBuild")?.Value);

    /// <summary>The version the app has (<c>VERSION</c>), "0.1.0".</summary>
    public static string Version => typeof(AppBuild).Assembly.GetName().Version?.ToString(3) ?? "0.0.0";

    public bool IsRelease => this is Published;

    /// <summary>For reports (Copy report): "0.14.5", or "0.14.5 development build +23 d744fd74 2026-11-14" (what is
    /// known). The same as Android's.</summary>
    public string Report(string version) => this is not Development d ? version
        : string.Join(' ', new[]
        {
            $"{version} development build",
            d.Commits is { } n ? string.Create(CultureInfo.InvariantCulture, $"+{n}") : null, d.Commit, d.Date,
        }.OfType<string>());

    /// <summary>What a development build says where the version shows (About, Settings › General): "Development build ·
    /// 0.14.5 + 23 commits · d744fd74 · 14 Nov", whatever is known. Null for a release: it says its version and where it
    /// comes from instead.</summary>
    public string? DevelopmentText(string version, CultureInfo? locale = null)
    {
        if (this is not Development d) return null;
        var from = d.Commits switch
        {
            1 => L10n.F($"{version} + 1 commit"),
            > 1 and var n => L10n.F($"{version} + {n} commits"),
            _ => version,
        };
        var day = d.Date is { } date ? Day(date)?.ToString("d MMM", locale ?? CultureInfo.CurrentCulture) : null;
        return string.Join(" · ", new[] { L10n.T("Development build"), from, d.Commit, day }.OfType<string>());
    }

    static DateOnly? Day(string text) =>
        DateOnly.TryParseExact(text, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d)
            ? d : null;
}
