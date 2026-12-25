// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App.Tests;

/// <summary>A relaunch keeps the wearer's firing for Unmute, settings changes reach the rules, a relaunch re-shows
/// silently, a damaged state is kept aside. (The file log's own tests: <c>FileLogTests</c>.)</summary>
public sealed class AlertReviewFixTests : AlertControllerWorld
{
    [Fact]
    public void UnmuteAfterARelaunchShowsTheWearersAlertStillUp()
    {
        var c = Controller();
        c.SetMirroring(true);
        c.Perform(new AlertAction.Mute(AlertSide.Low, 60));
        c.WearerAlert(new("w1", "low", Fires: true, NowS, NowS, Sgv: 60, Threshold: 70)); // muted: not shown
        var relaunched = Controller();
        relaunched.SetMirroring(true);
        Notifier.Calls.Clear();
        relaunched.Perform(new AlertAction.Unmute(AlertSide.Low));
        Assert.Contains(Notifier.Posts, p => p is { Kind: AlertKind.Low, Id: "w1", Sound: true });
    }

    [Fact]
    public void TurningAlertsOffStopsThemAtOnce()
    {
        var c = Controller();
        c.SetSettings(new() { On = false });
        Notifier.Calls.Clear();
        c.Reading(new(Clock.Now, 55, -1));
        Assert.Empty(Notifier.Posts);
    }

    [Fact]
    public void ARelaunchReshowsTheOpenAlertSilently()
    {
        var c = Controller();
        c.Reading(new(Clock.Now, 60, -0.5));
        Clock.Advance(30);
        Notifier.Calls.Clear();
        _ = Controller();
        var post = Assert.Single(Notifier.Posts);
        Assert.Equal((AlertKind.Low, false), (post.Kind, post.Sound));
    }

    /// <summary>An unreadable alert state starts fresh (alerts on, nothing muted) and is copied aside first.</summary>
    [Fact]
    public void AnUnreadableAlertStateIsKeptAside()
    {
        var root = Directory.CreateTempSubdirectory("sukrara-alerts-");
        try
        {
            var file = new AlertStateFile(new SukraraPaths(root.FullName));
            Directory.CreateDirectory(Path.GetDirectoryName(file.Url)!);
            File.WriteAllText(file.Url, "{not json");
            Assert.Null(file.Load(DateTimeOffset.FromUnixTimeSeconds(1_800_000_000)));
            Assert.Equal("{not json", File.ReadAllText($"{file.Url}.corrupt-1800000000"));
        }
        finally { root.Delete(recursive: true); }
    }

    /// <summary>All it keeps comes back from the file as it was, and as the Mac writes it: a new release that can't read
    /// the old one's state would ring everything again.</summary>
    [Fact]
    public void TheWholeStateComesBackFromItsFile()
    {
        var root = Directory.CreateTempSubdirectory("sukrara-alerts-");
        try
        {
            var c = Controller();
            c.SetMirroring(true);
            c.SetPumpFollowing(true);
            c.SourceStarted("libreLinkUp/ana");
            c.Reading(new(Clock.Now, 60, -0.5));
            c.WearerAlert(new("w1", "low", Fires: true, NowS, NowS, Sgv: 60, Threshold: 70));
            c.Perform(new AlertAction.Dismissed(AlertSide.Low, "w1"));
            c.Perform(new AlertAction.Mute(AlertSide.High, 45));
            c.PumpAlarms(new(NowS, 300, [new(AlarmKind.Occlusion, T: NowS)]));
            var state = Store.State!;
            Assert.NotNull(state.Dismissed);
            Assert.NotNull(state.Pump);
            Assert.NotEmpty(state.Mirrored);
            var file = new AlertStateFile(new SukraraPaths(root.FullName));
            file.Save(state);
            Assert.Equal(state, file.Load());
            var text = Encoding.UTF8.GetString(File.ReadAllBytes(file.Url));
            Assert.StartsWith("{\"anew\":", text, StringComparison.Ordinal);
            Assert.Contains("\"dismissed\":[\"level\"]", text, StringComparison.Ordinal);
            Assert.Contains("\"mirrored\":[\"level\",{", text, StringComparison.Ordinal);
            Assert.EndsWith("\"v\":1}", text, StringComparison.Ordinal);
            // damaged: a time no clock has, in an otherwise whole file. It is kept aside, and the alerts begin anew
            Assert.True(StoreFiles.MakesSense(Encoding.UTF8.GetBytes(text)));
            var odd = text.Replace($"{(long)NowS}", "9e300", StringComparison.Ordinal);
            Assert.NotEqual(text, odd);
            File.WriteAllText(file.Url, odd);
            Assert.Null(file.Load());
            Assert.Single(Directory.GetFiles(Path.GetDirectoryName(file.Url)!, "alert-state.json.corrupt-*"));
        }
        finally { root.Delete(recursive: true); }
    }
}
