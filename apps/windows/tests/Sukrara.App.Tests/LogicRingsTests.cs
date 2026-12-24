// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The logic's rings through the real notifier: every one with a sound is answered once, with who was heard, and
/// nothing decided there is decided again here (docs/67 "Rings").</summary>
public sealed class LogicRingsTests
{
    const string Level = "app.mauri.sukrara.alert.level";

    /// <summary>The rings alone, without a process, over a simulated Windows and a time that is told.</summary>
    sealed class Rig
    {
        public readonly ToldTime Time = new();
        public readonly FakeCenter Center;
        public readonly FakePlayer Player = new();
        public readonly LogicRings Rings;
        /// <summary>What the logic was told.</summary>
        public readonly List<ToLogic.Rang> Rang = [];
        public PcSoundState Sound = PcSoundState.On;
        public AlertSettings Rules = new();
        /// <summary>The words <i>No data</i>'s maintenance ends with.</summary>
        long At => Time.Clock.Now.ToUnixTimeSeconds();

        public Rig()
        {
            Center = new FakeCenter(Time.Clock);
            var model = new UnconnectedModel(
                new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(Path.GetTempPath())),
                new InMemorySettingsStore());
            Rings = new LogicRings(
                new(Center, Player, () => Sound, new AlertText(AppLanguage.En)), model, () => Rules,
                m => Rang.Add(Assert.IsType<ToLogic.Rang>(m)), Time.Clock, Time.Sleep,
                () => TimeZoneInfo.Utc, _ => { });
        }

        public FromLogic.Ring Low(int? q, string id = "a", int mgdl = 62) => new(
            q, id, "level", "low", AlertSide.Low, Sound: q != null, Alarm: false, Escalated: false, Treated: 0, N: 1, At, 70,
            new(At, mgdl, null, -1.2, -1, TrendFrom.Readings), null, 0, CanRelax: true, null, null);

        public FromLogic.Ring NoData(int? q, LogicBecause? because = null) => new(
            q, "n", "no_data", "no_data", AlertSide.NoData, q != null, false, false, 0, 1, At, 20, null, null, 0, false,
            because, null);

        public NotificationContent? Up(string id = Level) => Center.Up.GetValueOrDefault(id)?.Content;

        /// <summary>The only answer so far.</summary>
        public ToLogic.Rang Answer => Assert.Single(Rang);
    }

    static Task On(Action<Rig> test) => MainThread.Run(() => test(new Rig()));

    /// <summary>The same where the wait for the answer has to begin first.</summary>
    static Task On(Func<Rig, Task> test) => MainThread.Run(() => test(new Rig()));

    static async Task WaitForTheAnswer(Rig rig)
    {
        await MainThread.Until(() => rig.Time.Pending.Contains(LogicRings.AnswerWithin));
        rig.Time.Pass(3);
    }

    // MARK: who was heard

    [Fact]
    public Task SukrarasOwnSoundIsToldAtOnce() => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        Assert.Equal(new ToLogic.Rang(7, "a", HeardBy.Sukrara, null), rig.Answer);
        Assert.Equal("Low", rig.Up()?.Title);
        Assert.StartsWith("62 mg/dL", rig.Up()?.Body);
    });

    /// <summary>Its own can't be played, so the notification sounds.</summary>
    [Fact]
    public Task WindowsSoundInsteadIsToldToo() => On(rig =>
    {
        rig.Player.Fails = "no driver";
        rig.Rings.Ring(rig.Low(7));
        Assert.Equal((HeardBy.Windows, null), (rig.Answer.Heard, rig.Answer.Why));
    });

    /// <summary>Who chose no sound for it hears nothing, as they want: it was shown, which is all there is to it.</summary>
    [Fact]
    public Task WithNoSoundChosenItIsToldByBeingShown() => On(rig =>
    {
        rig.Rules = new() { Sounds = new() { Pack = "none" } };
        rig.Rings.Ring(rig.Low(7));
        Assert.Equal(HeardBy.Windows, rig.Answer.Heard);
    });

    /// <summary>The person asked Windows to hold it back: nothing is to ring again for that.</summary>
    [Fact]
    public Task HeldBackByDoNotDisturbItIsWindowsToSound() => On(rig =>
    {
        rig.Center.State = new(NotificationPermission.Allowed, TimeSensitive.On, DoNotDisturb: true);
        rig.Rings.Ring(rig.Low(7));
        Assert.Equal(HeardBy.Windows, rig.Answer.Heard);
        Assert.Empty(rig.Player.Rings);
    });

    [Theory]
    [InlineData("off", "notifications_off")]
    [InlineData("sound", "muted")]
    [InlineData("refused", "error")]
    [InlineData("muted", "muted")]
    [InlineData("speakers", "no_device")]
    public Task NobodyIsToldWithinThreeSeconds(string how, string why) => On(async rig =>
    {
        if (how == "off") rig.Center.State = new(NotificationPermission.Denied, TimeSensitive.On);
        if (how == "sound") rig.Center.State = new(NotificationPermission.Of(true, sound: false), TimeSensitive.On);
        if (how is "refused" or "speakers") rig.Player.Fails = "nothing plays";
        if (how == "refused") rig.Center.Refuse = 2;
        if (how == "muted") rig.Sound = PcSoundState.Off;
        if (how == "speakers") rig.Sound = PcSoundState.NoOutput;
        rig.Rings.Ring(rig.Low(7));
        await WaitForTheAnswer(rig);
        Assert.Equal((7, HeardBy.Nobody, why), (rig.Answer.Q, rig.Answer.Heard, rig.Answer.Why?.RawValue));
        // and never a second one
        rig.Time.Pass(10);
        Assert.Single(rig.Rang);
    });

    /// <summary>Nobody heard it, so the logic says it again a minute later; the logic started anew, so it says it once more:
    /// each is played and each answered.</summary>
    [Fact]
    public Task TheSameAlertRingsAsOftenAsItIsToldTo() => On(rig =>
    {
        foreach (var q in new[] { 7, 8, 1 }) rig.Rings.Ring(rig.Low(q));
        Assert.Equal([7, 8, 1], rig.Rang.Select(r => r.Q));
        Assert.Equal(3, rig.Player.Rings.Count);
        Assert.All(rig.Rang, r => Assert.Equal("a", r.Id));
    });

    [Fact]
    public Task OneThatAnotherTookThePlaceOfIsAnsweredToo() => On(rig =>
    {
        rig.Center.State = new(NotificationPermission.Denied, TimeSensitive.On);
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.Low(8, "b"));
        Assert.Equal((7, HeardBy.Nobody, Unheard.Error), (rig.Answer.Q, rig.Answer.Heard, rig.Answer.Why));
    });

    /// <summary>The next logic counts its questions from the start: an answer to the last one's isn't its.</summary>
    [Fact]
    public Task ALogicThatEndedIsToldNothingMore() => On(async rig =>
    {
        rig.Center.State = new(NotificationPermission.Denied, TimeSensitive.On);
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Forsaken();
        await WaitForTheAnswer(rig);
        Assert.Empty(rig.Rang);
    });

    // MARK: how it rings

    /// <summary>Its own settings would have the PC quiet, or like an alarm: the logic has already counted with them.</summary>
    [Fact]
    public Task ItRingsAsTheLogicSaysWhateverTheRulesHere() => On(rig =>
    {
        rig.Rules = new AlertSettings { Rings = [AlertRinger.Pump] }.With(AlertKind.Low, new(On: false, 70, 5));
        rig.Rings.Ring(rig.Low(7) with { Alarm = true });
        Assert.Equal(InterruptionLevel.Alarm, rig.Up()?.Level);
        Assert.True(rig.Player.Going.ContainsKey(Level));
        rig.Rings.Ring(rig.Low(8) with { Alarm = false });
        Assert.Equal(InterruptionLevel.Active, rig.Up()?.Level);
        Assert.False(rig.Player.Going.ContainsKey(Level));
    });

    [Fact]
    public Task WithoutASoundItOnlyChangesAndIsNoQuestion() => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.Low(null, mgdl: 58));
        Assert.Single(rig.Rang);
        Assert.Single(rig.Player.Rings);
        Assert.StartsWith("58 mg/dL", rig.Up()?.Body);
    });

    [Theory]
    [InlineData(0, true, AlertNotificationIDs.AlertCategory)]
    [InlineData(30, true, AlertNotificationIDs.AlertRelaxedCategory)]
    [InlineData(0, false, AlertNotificationIDs.AlertMuteOnlyCategory)]
    public Task ItsButtonsAreTheLogicsWord(int relaxed, bool canRelax, string category) => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7) with { Relaxed = relaxed, CanRelax = canRelax });
        Assert.Equal(category, rig.Up()?.Category);
    });

    [Fact]
    public Task NoDataSaysWhyNoneComes() => On(rig =>
    {
        const string id = "app.mauri.sukrara.alert.no_data";
        void Says(string title, LogicBecause? because)
        {
            rig.Rings.Ring(rig.NoData(7, because));
            Assert.Equal(title, rig.Up(id)?.Title);
        }
        Says("No data", null);
        Says("No data · LibreView maintenance", new("maintenance", 1_800_003_600, null, null));
        Says("No data · update Sukrara", new("update", null, "this", null));
        Assert.EndsWith(AlertNotificationIDs.UpdateSuffix, rig.Up(id)?.Category);
        Says("No data · their Sukrara needs an update", new("update", null, "wearer", null));
        Says("No data · nothing from their phone", new("wearer", null, null, "phone"));
        Says("No data · nothing from LibreLinkUp", new("wearer", null, null, "libreLinkUp"));
        // one this version doesn't know changes no word
        Says("No data", new("two_apps", null, null, null));
    });

    [Fact]
    public Task ThePumpsAlarmsTheSensorsEndAndTheChecklist() => On(rig =>
    {
        var low = rig.Low(7) with { Side = null, Reading = null, Threshold = null };
        rig.Rings.Ring(low with { Slot = "pump_blocked", Kind = "occlusion" });
        var blocked = AlertNotificationIDs.PumpNotificationID(PumpAlertKind.Blocked);
        Assert.Equal("Insulin flow blocked", rig.Up(blocked)?.Title);
        Assert.Equal("Check glucose and change the set or pod", rig.Up(blocked)?.Body);
        rig.Rules = rig.Rules.With(AlertKind.NoData, new(On: false, 20, 60)); // decided by the logic
        rig.Rings.Ring(low with { Slot = "sensor_ended", Kind = "sensor_ended", Sure = false, Q = 8, Alarm = true });
        Assert.Equal("No readings", rig.Up(AlertNotificationIDs.SensorEndedID)?.Title);
        Assert.Equal(InterruptionLevel.Alarm, rig.Up(AlertNotificationIDs.SensorEndedID)?.Level);
        rig.Rings.Ring(low with { Slot = "high_check", Kind = "high_check", Side = AlertSide.High, Q = 9 });
        Assert.Equal("Still high after your bolus", rig.Up(AlertNotificationIDs.HighCheckID)?.Title);
        Assert.Equal([7, 8, 9], rig.Rang.Where(r => r.Heard == HeardBy.Sukrara).Select(r => r.Q));
        foreach (var slot in new[] { "pump_blocked", "sensor_ended", "high_check" }) rig.Rings.Clear(slot);
        Assert.Empty(rig.Center.Up);
    });

    /// <summary>A kind this version has no words for: the logic hears that nobody was told.</summary>
    [Fact]
    public Task ARingItDoesntUnderstandIsAnsweredWithNobody() => On(async rig =>
    {
        rig.Rings.Ring(rig.Low(7) with { Slot = "level", Kind = "sideways" });
        await WaitForTheAnswer(rig);
        Assert.Equal(HeardBy.Nobody, rig.Answer.Heard);
    });

    // MARK: its end, and the person's answers

    [Fact]
    public Task ClearedItIsGoneWithItsSound() => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7) with { Alarm = true });
        rig.Rings.Clear("level");
        Assert.Null(rig.Up());
        Assert.Empty(rig.Player.Going);
    });

    [Fact]
    public Task DismissedItStaysAwayUntilItRingsAgain() => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7) with { Alarm = true });
        rig.Center.Up.Remove(Level); // Windows took it away
        Assert.Equal(new ToLogic.Seen("level", "a"), rig.Rings.Seen("level", "a"));
        Assert.Empty(rig.Player.Going);
        // a new value that crossed with the answer
        rig.Rings.Ring(rig.Low(null, mgdl: 60));
        Assert.Null(rig.Up());
        rig.Rings.Ring(rig.Low(8));
        Assert.NotNull(rig.Up());
        // and one of an alert that has given way says nothing of the one that is up
        Assert.Null(rig.Rings.Seen("level", "older"));
        // one Windows kept from before this run is the logic's to know
        Assert.Equal(new ToLogic.Seen("rate", "last run's"), rig.Rings.Seen("rate", "last run's"));
    });

    [Fact]
    public Task WhatWindowsTookAwayWithAButtonComesBackWithoutASound() => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7) with { Alarm = true });
        rig.Center.Up.Remove(Level);
        rig.Rings.Quiet(AlertSide.High); // another side's: it rings on
        Assert.NotEmpty(rig.Player.Going);
        rig.Rings.Quiet(AlertSide.Low);
        rig.Rings.Reshow(AlertSide.Low);
        Assert.Empty(rig.Player.Going);
        Assert.Equal(InterruptionLevel.Passive, rig.Up()?.Level);
        Assert.Single(rig.Rang);
    });

    [Fact]
    public Task TheMutedNote() => On(rig =>
    {
        var id = AlertNotificationIDs.MutedNotificationID(AlertSide.Low);
        rig.Rings.Muted(new(AlertSide.Low, rig.Time.Clock.Now.AddMinutes(30).ToUnixTimeSeconds()));
        Assert.Equal("Lows muted", rig.Up(id)?.Title);
        rig.Center.Up.Remove(id);
        rig.Rings.Reshow(AlertSide.Low); // Unmute was chosen, and didn't happen
        Assert.NotNull(rig.Up(id));
        rig.Rings.Muted(new(AlertSide.Low, null));
        Assert.Null(rig.Up(id));
    });

    /// <summary>The wearer's very low nobody had answered: answered on their phone, it stops here.</summary>
    [Fact]
    public Task AnsweredOnTheWearersPhoneItStopsSounding() => On(rig =>
    {
        var low = rig.Low(7) with { Kind = "very_low", Alarm = true, Escalated = true };
        rig.Rings.Ring(low);
        Assert.Equal("Very low · no response", rig.Up()?.Title);
        rig.Rings.Ring(low with { Q = null, Sound = false }); // only its value
        Assert.NotEmpty(rig.Player.Going);
        rig.Rings.Ring(low with { Q = null, Sound = false, Escalated = false });
        Assert.Empty(rig.Player.Going);
        Assert.Equal(("Very low", InterruptionLevel.Passive), (rig.Up()?.Title, rig.Up()?.Level));
    });

    /// <summary>It ended while the logic was gone: nobody will clear it any more.</summary>
    [Fact]
    public Task WhatIsOverSinceTheLastLogicGoes() => On(rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.NoData(8));
        rig.Rings.Resumed([AlertGroup.NoData]);
        Assert.Null(rig.Up());
        Assert.NotNull(rig.Up(AlertNotificationIDs.NotificationID(AlertGroup.NoData)));
    });
}
#endif
