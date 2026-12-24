// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.App;

/// <summary>Settings › General › About Sukrara (AboutView.swift), also in the right-click menu: the version (for a bug
/// report) and which one it is, the reminder that it isn't a medical device, the privacy policy, the website and the
/// source, Sukrara on other devices, the copyright and the licence.</summary>
static class AboutView
{
    public const string Website = "https://sukrara.mauri.app/";
    public const string Privacy = "https://sukrara.mauri.app/privacy";
    public const string Source = "https://github.com/mauriciabad/sukrara";

    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        TextRow Link(string title, string detail, string url) => new(title)
        {
            Detail = detail,
            Buttons = [new Act(L10n.T("Open"), () => host.OpenLink(url)) { Spoken = title, Hint = url }],
        };
        return new SettingsForm(
        [
            new SettingsSection(
            [
                new TextRow("Sukrara")
                {
                    Detail = BuildName(model.Distribution, model.Build, model.Version), Value = VersionLine(model.Version),
                },
                new NoticeRow(new NoticeContent(
                    L10n.T("Sukrara isn't a medical device"),
                    L10n.T(
                        "Values can be wrong, late or missing, and alerts may not ring. Check your sensor's app or a meter, and ask your doctor, before you decide on a treatment."),
                    NoticeTone.Note)),
            ]) { Id = "version" },
            new SettingsSection(
            [
                Link(L10n.T("Website"), L10n.T("What each app does, and help"), Website),
                Link(L10n.T("Privacy policy"), L10n.T("What stays on this PC and what leaves it"), Privacy),
                Link(L10n.T("Source code"), L10n.T("On GitHub, for anyone to read and change"), Source),
            ]) { Title = L10n.T("More about Sukrara") },
            new SettingsSection([.. OtherDevice.All.Select(d => Link(d.Name, d.Summary, d.Url))])
            {
                Title = L10n.T("On other devices"),
                Footer = "© 2026 Maurici Abad · " + L10n.T("Free software under the GNU GPL 3.0 or later"),
            },
        ]);
    }

    /// <summary>"Version 0.14.5".</summary>
    internal static string VersionLine(string version) => L10n.F($"Version {version}");

    /// <summary>Under the version: where a release comes from; for any other build "Development build · 0.14.5 + 23 commits ·
    /// d744fd74 · 14 Nov".</summary>
    internal static string BuildName(
        Distribution distribution, AppBuild build, string version, CultureInfo? locale = null) =>
        build.DevelopmentText(version, locale) ?? (distribution == Distribution.Github
            ? L10n.T("GitHub version") : L10n.T("Microsoft Store version"));
}
