// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;

namespace Sukrara.Alerts.Tests;

/// <summary>The mirroring follower's actions act on one side only (SPEC §2): a high's Mute never hides or quiets a low.
/// </summary>
public sealed class MirrorTests
{
    static DateTimeOffset At(int m) => DateTimeOffset.FromUnixTimeSeconds(1_760_650_020).AddMinutes(m);

    [Fact]
    public void MuteOfTheOtherSideKeepsTheShownAlert()
    {
        var m = new AlertMirror();
        Assert.True(m.Fire(AlertKind.Low, id: "a", at: At(0)));
        Assert.False(m.Mute(AlertSide.High, until: At(30)));
        Assert.True(m.IsShowing(AlertGroup.Level));
        Assert.True(m.Mute(AlertSide.Low, until: At(30)));
        Assert.False(m.IsShowing(AlertGroup.Level));
    }

    [Fact]
    public void UnmuteNeverShowsTheOtherSide()
    {
        var m = new AlertMirror();
        m.Mute(AlertSide.High, until: At(60));
        m.Mute(AlertSide.Low, until: At(60));
        Assert.False(m.Fire(AlertKind.High, id: "h", at: At(1)));
        Assert.Null(m.Unmute(AlertSide.Low, At(2))); // must not show the still-muted high
        Assert.False(m.IsShowing(AlertGroup.Level));
        Assert.Equal("h", m.Unmute(AlertSide.High, At(3)));
    }

    [Fact]
    public void RemindAsUsualShowsOnlyItsSide()
    {
        var m = new AlertMirror();
        m.RemindLess(AlertSide.Low, relaxMin: 30);
        Assert.True(m.Fire(AlertKind.Low, id: "l1", at: At(0)));
        Assert.False(m.Fire(AlertKind.Low, id: "l2", at: At(5))); // relaxed: the repeat is skipped
        Assert.Null(m.RemindAsUsual(AlertSide.High, At(6)));
        Assert.Equal("l2", m.RemindAsUsual(AlertSide.Low, At(6)));
    }

    [Fact]
    public void MuteSurvivesARelaunch()
    {
        var m = new AlertMirror();
        m.Fire(AlertKind.Low, id: "l1", at: At(0));
        m.Mute(AlertSide.Low, until: At(30));
        m.MuteAll(until: At(45));
        var back = new AlertMirror(AlertJson.Decode<AlertMirror.State>(AlertJson.Encode(m.Saved)));
        back.Sanitize(At(10));
        Assert.Equal(m.Saved, back.Saved);
        Assert.Equal(At(45), back.MuteAllEnd(At(10)));
        // still muted after the relaunch: the wearer's repeat doesn't show
        Assert.False(back.Fire(AlertKind.Low, id: "l2", at: At(11)));
    }

    /// <summary>The stored form is the Mac's (Swift writes a map by group as an array of keys and values).</summary>
    [Fact]
    public void ItIsWrittenAsTheMacWritesIt()
    {
        var m = new AlertMirror();
        m.Fire(AlertKind.VeryLow, id: "l1", at: At(0), escalated: true);
        m.MuteAll(until: Mutes.MuteAllForever);
        var json =
            """
            {"escalated":["level"],"lastShown":["level",{"at":1760650020,"kind":"very_low"}],"muteAllUntil":64092211200,
            "newest":["level",{"id":"l1","kind":"very_low"}],"newestCleared":[],"shown":[],"snoozes":{"sides":{}}}
            """.ReplaceLineEndings("");
        Assert.Equal(json, Encoding.UTF8.GetString(AlertJson.Encode(m.Saved)));
        Assert.Equal(m.Saved, AlertJson.Decode<AlertMirror.State>(Encoding.UTF8.GetBytes(json)));
        Assert.Null(AlertJson.Decode<AlertMirror.State>("""{"snoozes":{"sides":{}}}"""u8));
    }

    [Fact]
    public void SanitizeDropsAnEndedMuteAll()
    {
        var m = new AlertMirror();
        m.MuteAll(until: At(5));
        m.Sanitize(At(10));
        Assert.Null(m.MuteAllUntil);
    }
}
