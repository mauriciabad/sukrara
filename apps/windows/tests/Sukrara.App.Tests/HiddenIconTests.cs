// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The panel's tip about the icon behind the ^ (docs/65 "Out of the ^").</summary>
public class HiddenIconTests
{
    const string Mine = @"C:\made-up\Sukrara.exe";

    static bool? Of(params HiddenIcon.Entry[] icons) => HiddenIcon.Of(icons, Mine);

    /// <summary>A new icon is behind the ^ until its switch is on; another program's, another icon of ours, or nothing written
    /// down says nothing.</summary>
    [Fact]
    public void WhatWindowsSays()
    {
        Assert.True(Of(new HiddenIcon.Entry(Mine, 1, null)));
        Assert.True(Of(new HiddenIcon.Entry(Mine.ToUpperInvariant(), 1, 0)));
        Assert.False(Of(new HiddenIcon.Entry(Mine, 1, 1)));
        // two written down: one in sight is enough to leave the person alone
        Assert.False(Of(new HiddenIcon.Entry(Mine, 1, null), new HiddenIcon.Entry(Mine, 1, 1)));
        Assert.Null(Of());
        // in one of Windows' own folders, as the Microsoft Store's version is, it is written by that folder's number
        const string Packaged = @"\WindowsApps\MauriciAbad.Sukrara_1.1.0.0_x64__0sjvswt6g0p1r\Sukrara.exe";
        const string Folder = "{6D809377-6AF0-444B-8957-A3773F02200E}";
        Assert.True(HiddenIcon.Of([new(Folder + Packaged, 1, null)], @"C:\Program Files" + Packaged));
        Assert.Null(HiddenIcon.Of([new(Folder + Packaged.Replace("1.1.0", "1.2.0"), 1, 1)], @"C:\Program Files" + Packaged));
        Assert.Null(Of(new HiddenIcon.Entry(@"C:\other\Sukrara.exe", 1, null), new HiddenIcon.Entry(Mine, 2, null),
            new HiddenIcon.Entry(null, null, null)));
    }

    /// <summary>The tip needs all three: only the icon chosen, Windows hiding it, and not closed before. A run that doesn't
    /// know (every test, Windows 10) has none.</summary>
    [Fact]
    public Task OnlyWhenNobodySeesANumber() => MainThread.Run(() =>
    {
        var model = new UnconnectedModel(
            new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(Path.GetTempPath())), new InMemorySettingsStore());
        model.Settings.Set(GlucosePlace.IconOnly.RawValue, WindowsSettings.GlucosePlace);
        Assert.False(model.ShowsIconTip);
        var hidden = true;
        var links = new AttentionLinks { Go = (_, _) => { }, OpenLink = _ => { }, CustomMute = () => { }, Copy = _ => { } };
        AppModel With(SettingsStoring settings) => new UnconnectedModel(model.Plan, settings) { Icon = new HiddenIcon(() => hidden) };
        var tip = With(model.Settings);
        Assert.True(tip.ShowsIconTip);
        var notice = AttentionContent.Of(tip, links, DateTimeOffset.Now).OfType<AttentionNotice>().Single(n => n.Id == "icon");
        Assert.Equal(["Taskbar settings…", "Not now"], notice.Content.Buttons.Select(b => b.Title));
        model.Settings.Set(GlucosePlace.Taskbar.RawValue, WindowsSettings.GlucosePlace);
        Assert.False(tip.ShowsIconTip);
        model.Settings.Set(GlucosePlace.IconOnly.RawValue, WindowsSettings.GlucosePlace);
        notice.Content.Buttons[1].Do();
        Assert.False(tip.ShowsIconTip);
        // for good
        Assert.False(With(model.Settings).ShowsIconTip);
        hidden = false;
        Assert.False(With(new InMemorySettingsStore()).ShowsIconTip);
    });
}
