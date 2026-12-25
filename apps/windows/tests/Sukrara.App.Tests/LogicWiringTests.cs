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

    /// <summary>A dev run may use the real logic, but whatever it is told, it asks only servers of this PC.</summary>
    [Theory]
    [InlineData(null, null, "ws://127.0.0.1:9", "http://127.0.0.1:9")]
    [InlineData("ws://127.0.0.1:7447", "http://localhost:8766", "ws://127.0.0.1:7447", "http://localhost:8766")]
    [InlineData("wss://relay.example", "https://api.example", "ws://127.0.0.1:9", "http://127.0.0.1:9")]
    [InlineData("ws://127.0.0.1.example:7447", "http://127.0.0.1@api.example", "ws://127.0.0.1:9", "http://127.0.0.1:9")]
    [InlineData("7447", "", "ws://127.0.0.1:9", "http://127.0.0.1:9")]
    public void ADevRunsLogicAsksOnlyThisPC(string? relay, string? online, string asksRelay, string asks) =>
        WithLogic(null, folder => Assert.EndsWith(
            $" --relay {asksRelay} --llu {asks} --easyview {asks} --carelink {asks} --nightscout {asks} --dexcom {asks}",
            DevLogic(folder, relay, online)?.Arguments));

    /// <summary>The same of the phones of its made-up home network: one without a server of this PC isn't there.</summary>
    [Theory]
    [InlineData("192.168.1.23=http://127.0.0.1:8769", "192.168.1.23=http://127.0.0.1:8769")]
    [InlineData("192.168.1.23=http://127.0.0.1:8769,192.168.1.77=http://127.0.0.1:8770",
        "192.168.1.23=http://127.0.0.1:8769,192.168.1.77=http://127.0.0.1:8770")]
    [InlineData("192.168.1.23=http://192.168.1.23:17580,192.168.1.77=http://127.0.0.1:8770", "192.168.1.77=http://127.0.0.1:8770")]
    [InlineData("192.168.1.23", null), InlineData("phone=http://127.0.0.1:8769", null), InlineData("", null)]
    public void ItsHomeNetworkIsMadeUp(string told, string? phones) => WithLogic(null, folder =>
    {
        var arguments = DevLogic(folder, juggluco: told)!.Arguments;
        if (phones == null) Assert.DoesNotContain("--juggluco", arguments);
        else Assert.EndsWith($" --juggluco {phones}", arguments);
    });

    /// <summary>A release build takes no addresses: it would ask the real services.</summary>
    [Theory, InlineData("release", false), InlineData("another", false), InlineData("test", true)]
    public void ADevRunTakesOnlyATestBuild(string kind, bool takes) => WithLogic($$"""{"kind":"{{kind}}"}""", folder =>
    {
        if (takes) Assert.NotNull(DevLogic(folder));
        else Assert.Throws<InvalidOperationException>(() => DevLogic(folder));
    });

    static LogicCommand? DevLogic(string folder, string? relay = null, string? online = null, string? juggluco = null) =>
        new AppServices(Plan(ServicesPlan.None)).Logic(name => name switch
        {
            "SUKRARA_LOGIC" => folder,
            "SUKRARA_DEV_RELAY" => relay,
            "SUKRARA_DEV_JUGGLUCO" => juggluco,
            "SUKRARA_DEV_LIBRELINKUP" or "SUKRARA_DEV_EASYVIEW" or "SUKRARA_DEV_CARELINK" or "SUKRARA_DEV_NIGHTSCOUT"
                or "SUKRARA_DEV_DEXCOM" => online,
            _ => null,
        });

    static void WithLogic(string? build, Action<string> body)
    {
        var folder = Directory.CreateTempSubdirectory("sukrara-dev-logic-").FullName;
        try
        {
            var logic = Directory.CreateDirectory(Path.Combine(folder, "logic")).FullName;
            if (build != null) File.WriteAllText(Path.Combine(logic, "build.json"), build);
            body(folder);
        }
        finally { Directory.Delete(folder, recursive: true); }
    }

    sealed class Asked : Exception;

    /// <summary>Its glucose is made up: nobody near that PC hears or sees an alert of it, now or later.</summary>
    [Theory, InlineData(null, false), InlineData("0", false), InlineData("1", true)]
    public Task ADevRunsAlertsStayInIt(string? told, bool goOut) => MainThread.Run(() =>
    {
        var services = new AppServices(Plan(ServicesPlan.None), activation: () => throw new Asked());
        AppModel Model() => services.Model(new InMemorySettingsStore(), name => name switch
        {
            "SUKRARA_LOGIC" => LogicRig.Program,
            "SUKRARA_DEV_ALERTS" => told,
            _ => null,
        });
        if (goOut) Assert.Throws<Asked>(Model);
        else
        {
            Assert.IsType<LogicModel>(Model());
            Assert.IsType<DevAlerts.Notifications>(services.Notifications);
        }
    });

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
