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
        /// <summary>What a real player plays on; <see cref="Player"/> isn't used then.</summary>
        public readonly Speakers Speakers = new();
        /// <summary>What the logic was told.</summary>
        public readonly List<ToLogic.Rang> Rang = [];
        /// <summary>How often it was told that the PC sounds again.</summary>
        public int Audible;
        public PcSoundState Sound = PcSoundState.On;
        public AlertSettings Rules = new();
        /// <summary>The words <i>No data</i>'s maintenance ends with.</summary>
        long At => Time.Clock.Now.ToUnixTimeSeconds();

        /// <param name="speaks">With the real player, over <see cref="Speakers"/>.</param>
        public Rig(bool speaks = false)
        {
            Center = new FakeCenter(Time.Clock);
            AlertPlaying player = speaks ? new AlertPlayer(Speakers, Clip, Time.Sleep) : Player;
            var model = new UnconnectedModel(
                new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(Path.GetTempPath())),
                new InMemorySettingsStore());
            Rings = new LogicRings(
                new(Center, player, () => Sound, new AlertText(AppLanguage.En)), model, () => Rules,
                m =>
                {
                    if (m is ToLogic.Audible) Audible++;
                    else Rang.Add(Assert.IsType<ToLogic.Rang>(m));
                }, Time.Clock, Time.Sleep,
                () => TimeZoneInfo.Utc, _ => { });
        }

        public FromLogic.Ring Low(int? q, string id = "a", int mgdl = 62) => new(
            q, id, "level", "low", AlertSide.Low, Sound: q != null, Alarm: false, Escalated: false, Treated: 0, N: 1, At, 70,
            new(At, mgdl, null, -1.2, -1, TrendFrom.Readings), null, 0, CanRelax: true, null, null);

        public FromLogic.Ring NoData(int? q, LogicBecause? because = null) => new(
            q, "n", "no_data", "no_data", AlertSide.NoData, q != null, false, false, 0, 1, At, 20, null, null, 0, false,
            because, null);

        /// <summary>Told apart by their length (s): 1 very low, 2 low, 3 no data, 4 another.</summary>
        static SoundClip Clip(string name) => new([], name switch
        {
            _ when name.Contains("very_low", StringComparison.Ordinal) => 1,
            _ when name.Contains("_low", StringComparison.Ordinal) => 2,
            _ when name.Contains("no_data", StringComparison.Ordinal) => 3,
            _ => 4,
        });

        public FromLogic.Ring Fast(int? q) =>
            Low(q, "f") with { Slot = "rate", Kind = "falling_fast", Side = AlertSide.FallingFast };

        /// <summary>The sound that plays starts, and plays to its end; then the next one's turn.</summary>
        public async Task PlaysToItsEnd()
        {
            var played = Speakers.Played.Count;
            Speakers.Started!();
            Speakers.Ended!(null);
            await MainThread.Until(() => Time.Pending.Contains(AlertPlayer.Pause));
            Time.Pass(AlertPlayer.Pause);
            await MainThread.Until(() => Speakers.Played.Count > played);
        }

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

    /// <summary>A PC that is muted, has no speakers or no notifications is no fault that passes: the logic waits until it hears that it
    /// sounds, once, also hours later.</summary>
    [Theory]
    [InlineData("muted")]
    [InlineData("off")]
    [InlineData("speakers")]
    public Task ThePCSoundsAgain(string how) => On(async rig =>
    {
        async Task Looks()
        {
            await MainThread.Until(() => rig.Time.Pending.Contains(LogicRings.Look));
            rig.Time.Pass(LogicRings.Look);
        }
        if (how == "off") rig.Center.State = new(NotificationPermission.Denied, TimeSensitive.On);
        else rig.Sound = how == "muted" ? PcSoundState.Off : PcSoundState.NoOutput;
        if (how == "speakers") rig.Player.Fails = "nothing plays";
        rig.Rings.Ring(rig.Low(7));
        await WaitForTheAnswer(rig);
        for (var i = 0; i < 3; i++) await Looks();
        Assert.Equal(0, rig.Audible);
        (rig.Center.State, rig.Sound, rig.Player.Fails) = (new(NotificationPermission.Allowed, TimeSensitive.On), PcSoundState.On, null);
        await Looks();
        await MainThread.Until(() => rig.Audible == 1);
        rig.Time.Pass(60);
        Assert.Equal((1, 1), (rig.Audible, rig.Rang.Count));
    });

    /// <summary>What the person answered, or is over, waits for no sound.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public Task ThePCSoundsAgainForNothing(bool closes) => On(async rig =>
    {
        rig.Sound = PcSoundState.Off;
        rig.Rings.Ring(rig.Low(7));
        await WaitForTheAnswer(rig);
        if (closes) Assert.True(rig.Rings.Seen("level", "a"));
        else rig.Rings.Clear("level");
        rig.Sound = PcSoundState.On;
        await MainThread.Until(() => rig.Time.Pending.Contains(LogicRings.Look));
        rig.Time.Pass(60);
        Assert.Equal(0, rig.Audible);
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

    /// <summary>A sound takes a moment to start: until then nobody was heard, and it is said once.</summary>
    [Fact]
    public Task ASoundIsHeardOnceItStarts() => On(rig =>
    {
        rig.Player.Later = true;
        rig.Rings.Ring(rig.Low(7));
        Assert.Empty(rig.Rang);
        rig.Player.Rings[0].Heard();
        Assert.Equal(new ToLogic.Rang(7, "a", HeardBy.Sukrara, null), rig.Answer);
        rig.Player.Rings[0].Heard();
        Assert.Single(rig.Rang);
    });

    /// <summary>Speakers over Bluetooth, a PC that just woke: nobody was heard in time, and it is told once more when somebody
    /// is, or the logic would ring again.</summary>
    [Fact]
    public Task ASoundThatStartsTooLateIsToldOnceItDoes() => On(async rig =>
    {
        rig.Player.Later = true;
        rig.Rings.Ring(rig.Low(7));
        await WaitForTheAnswer(rig);
        Assert.Equal((7, HeardBy.Nobody), (rig.Answer.Q, rig.Answer.Heard));
        rig.Player.Rings[0].Heard();
        Assert.Equal(new ToLogic.Rang(7, "a", HeardBy.Sukrara, null), rig.Rang[^1]);
        rig.Player.Rings[0].Heard();
        Assert.Equal(2, rig.Rang.Count);
    });

    /// <summary>The same for one that is over, was answered, gave way to another or sounds for nobody: there is nothing to
    /// say.</summary>
    [Theory, InlineData("over"), InlineData("closed"), InlineData("another"), InlineData("muted")]
    public Task ASoundThatIsTooLateForAnybody(string how) => On(async rig =>
    {
        rig.Player.Later = true;
        rig.Rings.Ring(rig.Low(7));
        await WaitForTheAnswer(rig);
        if (how == "over") rig.Rings.Clear("level");
        else if (how == "closed") rig.Rings.Seen("level", "a");
        else if (how == "another") rig.Rings.Ring(rig.Low(null, "b"));
        else rig.Sound = PcSoundState.Off;
        rig.Rang.Clear();
        rig.Player.Rings[0].Heard();
        // one without a sound changes only what it says: what sounds is still the ring before it
        Assert.Equal(how == "another" ? 1 : 0, rig.Rang.Count);
    });

    /// <summary>The person closes it, or mutes it, before it sounds: they have seen it, and it needn't ring again for
    /// that.</summary>
    [Theory, InlineData(true), InlineData(false)]
    public Task OneAnsweredBeforeItSoundsWasNoticed(bool closes) => On(async rig =>
    {
        rig.Player.Later = true;
        rig.Rings.Ring(rig.Low(7));
        if (closes) rig.Rings.Seen("level", "a");
        else rig.Rings.Quiet(AlertSide.Low);
        await WaitForTheAnswer(rig);
        Assert.Equal((7, HeardBy.Windows, null), (rig.Answer.Q, rig.Answer.Heard, rig.Answer.Why));
    });

    // MARK: several at once

    static Task Speaks(Func<Rig, Task> test) => MainThread.Run(() => test(new Rig(speaks: true)));

    /// <summary>Two alerts at once, one sound after the other: the second is sure of its turn as soon as the first sounds, and
    /// that is long after the logic has given up waiting.</summary>
    [Fact]
    public Task WhatWaitsBehindASoundIsHeardToo() => Speaks(async rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.Fast(8));
        Assert.Empty(rig.Rang);
        rig.Speakers.Started!();
        Assert.Equal([(7, HeardBy.Sukrara), (8, HeardBy.Sukrara)], rig.Rang.Select(r => (r.Q, r.Heard)));
        await WaitForTheAnswer(rig);
        // and one more, while it sounds
        rig.Rings.Ring(rig.NoData(9));
        Assert.Equal((9, HeardBy.Sukrara), (rig.Rang[^1].Q, rig.Rang[^1].Heard));
        Assert.Equal(3, rig.Rang.Count);
    });

    /// <summary>The headphones come out before its turn: what was said is taken back.</summary>
    [Fact]
    public Task ATurnThatNeverComesIsTakenBack() => Speaks(rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.Fast(8));
        rig.Rings.Ring(rig.NoData(9));
        rig.Speakers.Started!();
        Assert.Equal(3, rig.Rang.Count);
        // this one the person has answered: that is no failure
        rig.Rings.Quiet(AlertSide.NoData);
        (rig.Speakers.Plays, rig.Sound) = (false, PcSoundState.NoOutput);
        rig.Speakers.ChangeOutput();
        // the first one had sounded
        Assert.Equal(new ToLogic.Rang(8, "f", HeardBy.Nobody, Unheard.NoDevice), Assert.Single(rig.Rang.Skip(3)));
        return Task.CompletedTask;
    });

    /// <summary>Nor is anything said of one that was over by then.</summary>
    [Fact]
    public Task ATurnLostOfAnAlertThatIsOverIsNobodysBusiness() => Speaks(async rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.Fast(8));
        await rig.PlaysToItsEnd();
        // Windows shows nothing in its place either, so it isn't known at once
        rig.Center.State = new(NotificationPermission.Denied, TimeSensitive.On);
        for (var i = 0; i < 2; i++) rig.Speakers.Ended!("no such format");
        rig.Rings.Clear("rate");
        rig.Time.Pass(10);
        Assert.Equal(2, rig.Rang.Count);
    });

    /// <summary>It can't be played after all, and Windows sounds it: then it was heard, as was said.</summary>
    [Fact]
    public Task ATurnThatWindowsTakesOverWasHeard() => Speaks(async rig =>
    {
        rig.Rings.Ring(rig.Low(7));
        rig.Rings.Ring(rig.Fast(8));
        await rig.PlaysToItsEnd();
        for (var i = 0; i < 2; i++) rig.Speakers.Ended!("no such format");
        Assert.Equal(AlertSound.Alarm, rig.Up(AlertNotificationIDs.NotificationID(AlertGroup.Rate))?.Sound);
        rig.Time.Pass(10);
        Assert.Equal(2, rig.Rang.Count);
    });

    /// <summary>The more serious one first: very low before anything, then like an alarm before once, then low, no data and
    /// the rest.</summary>
    [Fact]
    public Task TheMoreSeriousOneSoundsFirst() => Speaks(async rig =>
    {
        rig.Rings.Ring(rig.Fast(1));
        rig.Speakers.Started!();
        FromLogic.Ring Pump(int q, string slot) =>
            rig.Low(q, slot) with { Slot = slot, Kind = "occlusion", Side = null, Reading = null, Threshold = null };
        rig.Rings.Ring(Pump(2, "pump_blocked") with { Kind = "occlusion" });
        rig.Rings.Ring(rig.NoData(3));
        rig.Rings.Ring(rig.Low(4, "l") with { Slot = "level" });
        for (var i = 0; i < 3; i++) await rig.PlaysToItsEnd();
        // the rest, low, no data, a pump's (with no data's sound)
        Assert.Equal([4d, 2, 3, 3], rig.Speakers.Played);
    });

    [Fact]
    public Task VeryLowGoesBeforeAnything() => Speaks(async rig =>
    {
        rig.Rings.Ring(rig.Fast(1));
        rig.Speakers.Started!();
        rig.Rings.Ring(rig.NoData(2) with { Alarm = true });
        rig.Rings.Ring(rig.Low(3) with { Kind = "very_low" });
        await rig.PlaysToItsEnd();
        await rig.PlaysToItsEnd();
        // the no data goes on until it is answered, the very low rang once
        Assert.Equal([4d, 1, 3], rig.Speakers.Played);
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

    /// <summary>Windows' own alarm sounds, until the notification is another one: answered in the panel it is silent at
    /// once. Answered on the notification, Windows has taken it away, and it must not come back.</summary>
    [Fact]
    public Task AnsweredInThePanelWindowsOwnAlarmEndsToo() => On(rig =>
    {
        rig.Rules = new() { Sounds = new() { Pack = "system" } };
        rig.Rings.Ring(rig.Low(7) with { Alarm = true });
        Assert.Equal(AlertSound.System, rig.Up()?.Sound);
        rig.Rings.Quiet(AlertSide.Low);
        Assert.Equal((AlertSound.None, InterruptionLevel.Passive), (rig.Up()?.Sound, rig.Up()?.Level));
        rig.Rings.Ring(rig.Low(8) with { Alarm = true });
        rig.Center.Up.Remove(Level);
        rig.Rings.Notifier.Answered(Level);
        rig.Rings.Quiet(AlertSide.Low);
        Assert.Null(rig.Up());
    });

    /// <summary>Sukrara crashed: "Very low, 50" of the last run is still on screen, and this one has never heard of it.
    /// </summary>
    [Fact]
    public Task WhatTheLastRunLeftOnScreenGoes() => On(rig =>
    {
        var others = new Rig();
        others.Rings.Ring(rig.Low(1) with { Kind = "very_low", Alarm = true });
        others.Rings.Ring(rig.NoData(2));
        // and two notes: one of a Mute that has ended since, one of a side that is still quiet
        foreach (var side in new[] { AlertSide.Low, AlertSide.High })
            others.Rings.Muted(new(side, rig.Time.Clock.Now.AddMinutes(5).ToUnixTimeSeconds()));
        foreach (var (id, up) in others.Center.Up) rig.Center.Up[id] = up;
        rig.Rings.Resumed([AlertGroup.NoData], [AlertSide.High]);
        Assert.Null(rig.Up());
        Assert.NotNull(rig.Up(AlertNotificationIDs.NotificationID(AlertGroup.NoData)));
        Assert.Null(rig.Up(AlertNotificationIDs.MutedNotificationID(AlertSide.Low)));
        Assert.NotNull(rig.Up(AlertNotificationIDs.MutedNotificationID(AlertSide.High)));
    });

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
        Assert.True(rig.Rings.Seen("level", "a"));
        Assert.Equal(new ToLogic.Seen("level", "a"), rig.Rings.StillSeen("level"));
        Assert.Empty(rig.Player.Going);
        // a new value that crossed with the answer
        rig.Rings.Ring(rig.Low(null, mgdl: 60));
        Assert.Null(rig.Up());
        rig.Rings.Ring(rig.Low(8));
        Assert.NotNull(rig.Up());
        Assert.Null(rig.Rings.StillSeen("level"));
        // and one of an alert that has given way says nothing of the one that is up
        Assert.False(rig.Rings.Seen("level", "older"));
        Assert.Null(rig.Rings.StillSeen("level"));
        // one Windows kept from before this run is the logic's to know
        Assert.True(rig.Rings.Seen("rate", "last run's"));
        Assert.Equal(new ToLogic.Seen("rate", "last run's"), rig.Rings.StillSeen("rate"));
    });

    /// <summary>A pump's notification of a Sukrara before this one: which alarm it was of, the logic says.</summary>
    [Fact]
    public Task DismissedBeforeTheLogicSaidWhatIsUp() => On(rig =>
    {
        const string pump = "pump_stopped", sensor = LogicSlot.SensorEnded;
        var id = AlertNotificationIDs.PumpNotificationID(PumpAlertKind.Stopped);
        var ring = rig.Low(null) with { Id = "p", Slot = pump, Kind = "delivery_stopped", Side = null };
        Assert.True(rig.Rings.Seen(pump) && rig.Rings.Seen(sensor));
        rig.Rings.Ring(ring);
        rig.Rings.Ring(ring);
        Assert.Null(rig.Up(id));
        Assert.Equal(new ToLogic.Seen(pump, "p"), rig.Rings.StillSeen(pump));
        // over meanwhile: nothing to say, and the next one isn't taken for it
        Assert.Null(rig.Rings.StillSeen(sensor));
        rig.Rings.Ring(ring with { Id = "s", Slot = sensor, Kind = "sensor_ended" });
        Assert.NotNull(rig.Up(AlertNotificationIDs.SensorEndedID));
        // another alarm than the one dismissed
        rig.Rings.Ring(ring with { Id = "q" });
        Assert.NotNull(rig.Up(id));
        Assert.Null(rig.Rings.StillSeen(pump));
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
        rig.Rings.Resumed([AlertGroup.NoData], []);
        Assert.Null(rig.Up());
        Assert.NotNull(rig.Up(AlertNotificationIDs.NotificationID(AlertGroup.NoData)));
    });
}
#endif
