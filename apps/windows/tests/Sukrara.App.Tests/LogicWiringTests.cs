// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>When the app runs over a logic, and that every answer to a notification does something.</summary>
public sealed class LogicWiringTests
{
    static LaunchPlan Plan(ServicesPlan services) => new(
        new LaunchMode.Normal(), services, DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-wiring")));

    [Fact]
    public void ALogicIsWhatLiesBesideTheApp()
    {
        var app = Directory.CreateTempSubdirectory("sukrara-installed-").FullName;
        try
        {
            Assert.Null(LogicCommand.Installed(app));
            var folder = Directory.CreateDirectory(Path.Combine(app, "logic")).FullName;
            // the folder says that it should be there: a program that is missing is said, not passed over
            var command = LogicCommand.Installed(app);
            Assert.Equal(folder, command?.Directory);
            Assert.StartsWith(folder, command?.Program);
        }
        finally { Directory.Delete(app, recursive: true); }
    }

    /// <summary>Until one is installed nothing changes for anyone; a dev run gets one only when it is told which.</summary>
    [Fact]
    public void WithoutOneTheAppSaysThatItCantRead()
    {
        Assert.Null(new AppServices(Plan(ServicesPlan.All)).Logic(_ => null));
        Assert.Null(new AppServices(Plan(ServicesPlan.None)).Logic(_ => null));
        var told = new AppServices(Plan(ServicesPlan.None)).Logic(name => name == "SUKRARA_LOGIC" ? LogicRig.Program : null);
        Assert.Equal(LogicRig.Program, told?.Program);
    }

    /// <summary>What the coordinator opens, counted.</summary>
    sealed class Windows : WindowOpening
    {
        public List<string> Did { get; } = [];
        public void Go(PageId page, string? where = null) => Did.Add($"{page}");
        public void OpenPanel() => Did.Add("panel");
        public void Show(AddTreatmentForm form) => Did.Add("add treatment");
        public void CloseAddTreatment() { }
        public void OpenFollow() => Did.Add("follow");
    }

    /// <summary>A button of a notification that nobody listens to would do nothing without a word.</summary>
    [Fact]
    public Task EveryAnswerToANotificationIsHeard() => LogicRig.Run(LogicRig.Works, async rig =>
    {
        await rig.IsReady();
        var windows = new Windows();
        new WindowCoordinator(rig.Model, windows).Follow(rig.Answers);
        // one that nobody set is what a new responder has
        var unset = new NotificationResponder();
        Assert.Empty(typeof(NotificationResponder).GetProperties()
            .Where(p => Equals(p.GetValue(rig.Answers), p.GetValue(unset))).Select(p => p.Name));

        rig.Answers.OpenPanel();
        rig.Answers.AddTreatment(AlertSide.Low);
        Assert.Equal(["panel", "add treatment"], windows.Did);
        rig.Answers.HighCheckOff();
        Assert.False(new AlertSettingsStore(rig.Settings).Settings.HighCheck);
        rig.Answers.LogSetChange();
        await MainThread.Until(() => windows.Did.Count > 2);
        Assert.Equal(3, windows.Did.Count);
    });

    /// <summary>The buttons themselves, from Windows' text to the logic: the sound ends at once, whatever it says.</summary>
    [Fact]
    public Task AButtonReachesTheLogic() => LogicRig.Run(LogicRig.Works + """

        say {"m":"ring","q":1,"id":"a","slot":"level","kind":"low","side":"low","sound":true,"alarm":true,"escalated":false,"treated":0,"n":1,"at":1798135200,"threshold":70,"reading":null,"who":null,"relaxed":0,"canRelax":true,"because":null,"sure":null}
        on rang
        on mute
        say {"m":"clear","slot":"level"}
        say {"m":"muted","side":"low","until":4000000000}
        """, async rig =>
    {
        var level = AlertNotificationIDs.NotificationID(AlertGroup.Level);
        await MainThread.Until(() => rig.Player.Going.ContainsKey(level));
        Assert.True(rig.Player.Going.ContainsKey(level));
        rig.Answers.Respond(rig.Center.Answer(level, AlertNotificationIDs.MuteAction, "30")!);
        Assert.Empty(rig.Player.Going);
        var note = AlertNotificationIDs.MutedNotificationID(AlertSide.Low);
        await MainThread.Until(() => rig.Center.Up.ContainsKey(note));
        Assert.True(rig.Center.Up.ContainsKey(note));
        Assert.False(rig.Center.Up.ContainsKey(level));
        Assert.False(rig.Model.AskFailed);
    });

    /// <summary>It didn't happen: the alert is there again, without a sound, and the panel says so.</summary>
    [Fact]
    public Task AMuteThatDidntHappenLeavesTheAlertThere() => LogicRig.Run(LogicRig.Works + """

        answer failed not_stored
        say {"m":"ring","q":1,"id":"a","slot":"level","kind":"low","side":"low","sound":true,"alarm":true,"escalated":false,"treated":0,"n":1,"at":1798135200,"threshold":70,"reading":null,"who":null,"relaxed":0,"canRelax":true,"because":null,"sure":null}
        """, async rig =>
    {
        var level = AlertNotificationIDs.NotificationID(AlertGroup.Level);
        await MainThread.Until(() => rig.Player.Going.ContainsKey(level));
        rig.Answers.Respond(rig.Center.Answer(level, AlertNotificationIDs.MuteAction, "30")!);
        await MainThread.Until(() => rig.Model.AskFailed);
        Assert.True(rig.Model.AskFailed);
        Assert.Equal(InterruptionLevel.Passive, rig.Center.Up[level].Content.Level);
        Assert.Single(rig.Player.Rings);
    });
}
#endif
