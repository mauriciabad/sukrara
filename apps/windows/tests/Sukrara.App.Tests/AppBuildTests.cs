// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>What the build is (docs/DEVELOPMENT.md › Development and release builds): only <c>SukraraBuild</c> = "release"
/// is a release; a development build (any local build, no such value at all) says so wherever the version shows and never
/// with the release wording. Android: AppBuildTest, VersionSummaryTest.</summary>
public sealed class AppBuildTests : IDisposable
{
    static readonly AppBuild dev = new AppBuild.Development(23, "d744fd74", "2026-11-14");
    static readonly CultureInfo gb = CultureInfo.GetCultureInfo("en-GB");

    public AppBuildTests() => AppLanguage.Forced = AppLanguage.En;
    public void Dispose() => AppLanguage.Forced = null;

    [Fact]
    public void OnlyTheExactReleaseValueIsARelease()
    {
        Assert.Equal(AppBuild.Release, AppBuild.Of("release"));
        Assert.Equal(AppBuild.Release, AppBuild.Of(" release\n"));
        foreach (var value in new[]
                 {
                     null, "", "development", "releases", "release 1", "Release", "$(SukraraBuild)",
                 })
            Assert.Equal(new AppBuild.Development(null, null, null), AppBuild.Of(value));
        Assert.Equal(dev, AppBuild.Of("development 23 d744fd74 2026-11-14"));
        Assert.Equal(
            new AppBuild.Development(null, "d744fd74", "2026-11-14"), AppBuild.Of("development ? d744fd74 2026-11-14"));
        Assert.Equal(new AppBuild.Development(0, "abc", null), AppBuild.Of("development 0 abc not-a-date"));
    }

    [Fact]
    public void ReportsSayDevelopmentBuild()
    {
        Assert.Equal("0.14.5", AppBuild.Release.Report("0.14.5"));
        Assert.Equal("0.14.5 development build +23 d744fd74 2026-11-14", dev.Report("0.14.5"));
        Assert.StartsWith(
            "Sukrara 0.14.5 development build +23 d744fd74 2026-11-14 · Windows 10.0.26200",
            AlertReport.Text(["post"], dev.Report("0.14.5"), "10.0.26200"));
    }

    [Fact]
    public void ADevelopmentBuildSaysSo()
    {
        static string? Text(int? commits) =>
            new AppBuild.Development(commits, "d744fd74", "2026-11-14").DevelopmentText("0.14.5", gb);
        Assert.Equal("Development build · 0.14.5 + 23 commits · d744fd74 · 14 Nov", Text(23));
        Assert.Equal("Development build · 0.14.5 + 1 commit · d744fd74 · 14 Nov", Text(1));
        // the release commit's own source built here, and a bare build: still not the release
        Assert.Equal("Development build · 0.14.5 · d744fd74 · 14 Nov", Text(0));
        Assert.Equal("Development build · 0.14.5", AppBuild.Of(null).DevelopmentText("0.14.5", gb));
        Assert.Null(AppBuild.Release.DevelopmentText("0.14.5"));
    }

    /// <summary>The tests' own build says nothing of itself: a development build, never a release.</summary>
    [Fact]
    public void WithoutAValueItIsADevelopmentBuild() => Assert.False(AppBuild.Current.IsRelease);
}
