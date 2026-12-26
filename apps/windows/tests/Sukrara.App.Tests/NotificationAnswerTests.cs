// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Xml.Linq;
using SkiaSharp;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What Windows gets for an alert, and what an answer to it does: from the button in the XML to the rules.
/// </summary>
public sealed class NotificationAnswerTests
{
    readonly FakeClock clock = new(steady: true);
    readonly AlertRig rig;
    static readonly string level = AlertNotificationIDs.NotificationID(AlertGroup.Level);

    public NotificationAnswerTests() => rig = new AlertRig(clock);

    void Reads(int mgdl) => rig.Alerts.Reading(new(clock.Now, mgdl, -0.5));

    static XElement Xml(NotificationRequest r) => FakeCenter.Xml(r);

    // MARK: the notification (docs/65-windows-look.md, A4)

    [Fact]
    public void AVeryLowStaysOnScreenWithItsValueAListAndItsButtons()
    {
        rig.Alerts.CanLog = () => true;
        Reads(50);
        var toast = Xml(rig.Center.Up[level]);
        Assert.Equal("alarm", toast.Attribute("scenario")?.Value);
        Assert.Equal(["Very low", "50 mg/dL ○"], toast.Descendants("text").Select(t => t.Value));
        var picture = Assert.Single(toast.Descendants("image"));
        Assert.Equal("appLogoOverride", picture.Attribute("placement")?.Value);
        Assert.StartsWith("file:///", picture.Attribute("src")?.Value);
        var list = Assert.Single(toast.Descendants("input"));
        Assert.Equal(
            ("selection", "Mute for", "30"),
            (list.Attribute("type")?.Value, list.Attribute("title")?.Value, list.Attribute("defaultInput")?.Value));
        Assert.Equal(
            ["15 min", "30 min", "1 h", "2 h"], list.Elements("selection").Select(s => s.Attribute("content")!.Value));
        Assert.Equal(
            ["Treatment", "Repeat less", "Mute"], toast.Descendants("action").Select(a => a.Attribute("content")!.Value));
        // Sukrara plays it itself
        Assert.Equal("true", Assert.Single(toast.Elements("audio")).Attribute("silent")?.Value);
    }

    [Fact]
    public void AnOrdinaryAlertIsAnOrdinaryBanner()
    {
        Reads(62);
        Assert.Null(Xml(rig.Center.Up[level]).Attribute("scenario"));
        Assert.Equal(["Repeat less", "Mute"],
            Xml(rig.Center.Up[level]).Descendants("action").Select(a => a.Attribute("content")!.Value));
    }

    static XElement Of(NotificationContent c) =>
        XElement.Parse(ToastXml.Of(new("id", c), category: null, new AlertText(AppLanguage.En)));

    /// <summary>What Windows sounds and what goes through Do not disturb.</summary>
    [Fact]
    public void LevelsAndSoundsInWindowsWords()
    {
        static (string?, string?, string?, string?) Said(InterruptionLevel level, AlertSound sound)
        {
            var t = Of(new("t", "b", level) { Sound = sound });
            var audio = t.Element("audio")!;
            return (t.Attribute("scenario")?.Value, audio.Attribute("silent")?.Value, audio.Attribute("src")?.Value,
                audio.Attribute("loop")?.Value);
        }
        const string alarm = "ms-winsoundevent:Notification.Looping.Alarm";
        Assert.Equal(
            (null, null, "ms-winsoundevent:Notification.Default", "false"),
            Said(InterruptionLevel.Active, AlertSound.System));
        Assert.Equal(("urgent", "true", null, null), Said(InterruptionLevel.TimeSensitive, AlertSound.None));
        Assert.Equal(("alarm", null, alarm, "true"), Said(InterruptionLevel.Alarm, AlertSound.System));
        Assert.Equal(("alarm", null, alarm, "true"), Said(InterruptionLevel.Alarm, AlertSound.Alarm));
        Assert.Equal(("alarm", null, alarm, "false"), Said(InterruptionLevel.Alarm, AlertSound.AlarmOnce));
        Assert.Equal((null, null, alarm, "false"), Said(InterruptionLevel.Active, AlertSound.Alarm));
        Assert.Throws<ArgumentOutOfRangeException>(
            () => Said(InterruptionLevel.Active, new AlertSound.Pack("quest_low_1")));
    }

    /// <summary>A name or a reason with anything in it: one odd character must not cost the notification.</summary>
    [Fact]
    public void AnyTextIsReadable()
    {
        var t = Of(new("a < b & \"c\"", "Ana\u0000\u001b 🩸 \ud800 <x/>", InterruptionLevel.Active));
        Assert.Equal(["a < b & \"c\"", "Ana 🩸  <x/>"], t.Descendants("text").Select(x => x.Value));
    }

    [Fact]
    public void WhatWindowsHandsBackIsReadBack()
    {
        var info = new[] { ("side", "low"), ("firing", "a&b=c 1") }.ToValueMap(p => p.Item1, p => p.Item2);
        var request = new NotificationRequest(level, new("t", "b", InterruptionLevel.Active) { UserInfo = info });
        var argument = NotificationResponse.Argument(request, AlertNotificationIDs.MuteAction);
        Assert.Equal(
            new NotificationResponse(level, AlertNotificationIDs.MuteAction, info, "60"),
            NotificationResponse.Of(argument, new Dictionary<string, string> { [ToastXml.MuteList] = "60" }));
        // another app's, or an old version's
        foreach (var other in new[] { "", "hello", "id=x", "action=y", "&&" })
            Assert.Null(NotificationResponse.Of(other, new Dictionary<string, string>()));
    }

    // MARK: the answers

    [Fact]
    public void MuteWithALengthFromTheList()
    {
        Reads(50);
        Assert.True(rig.Player.Going.ContainsKey(level));
        Assert.True(rig.Answers(level, AlertNotificationIDs.MuteAction, "60"));
        Assert.Empty(rig.Player.Going);
        Assert.False(rig.Center.Up.ContainsKey(level));
        Assert.Equal(new QuietReason.SideMuted(clock.Now.AddHours(1)), Assert.Single(rig.Alerts.UI.Quiets).Quiet);
        var note = rig.Center.Up[AlertNotificationIDs.MutedNotificationID(AlertSide.Low)];
        Assert.Equal("Lows muted", note.Content.Title);
        // and its way back
        Assert.True(rig.Answers(note.Id, AlertNotificationIDs.UnmuteAction));
        Assert.Empty(rig.Alerts.UI.Quiets);
        Assert.True(rig.Player.Going.ContainsKey(level)); // still very low: it rings at once
    }

    [Fact]
    public void RepeatLessStopsTheSoundAndLeavesTheAlertInTheList()
    {
        Reads(50);
        // slower than the very low's 5 min
        Assert.True(rig.Answers(level, AlertNotificationIDs.RemindLessAction));
        Assert.Empty(rig.Player.Going);
        var again = rig.Center.Up[level].Content;
        Assert.Equal(InterruptionLevel.Passive, again.Level);
        Assert.Equal(AlertNotificationIDs.AlertRelaxedCategory, again.Category);
        Assert.Equal(0, rig.PanelsOpened);
    }

    [Fact]
    public void AClickOpensThePanelAndTheAlertIsSeen()
    {
        Reads(50);
        Assert.True(rig.Answers(level, NotificationResponse.Default));
        Assert.Equal(1, rig.PanelsOpened);
        Assert.Empty(rig.Player.Going);
        Assert.Equal([AlertGroup.Level], rig.Alerts.DismissedGroups);
        clock.Advance(60);
        Reads(48);
        Assert.False(rig.Center.Up.ContainsKey(level)); // until its next ring
        clock.Advance(240);
        Reads(47);
        Assert.True(rig.Player.Going.ContainsKey(level));
    }

    [Fact]
    public void ItsCrossStopsTheSoundAndOpensNothing()
    {
        Reads(50);
        Assert.True(rig.Answers(level, NotificationResponse.Dismiss));
        Assert.Equal((0, 0), (rig.PanelsOpened, rig.Player.Going.Count));
        Assert.Equal([AlertGroup.Level], rig.Alerts.DismissedGroups);
    }

    /// <summary>The same answer in the panel, the notification still on screen: silence, and it leaves the
    /// screen.</summary>
    [Fact]
    public void AnAnswerInThePanelStopsTheSoundToo()
    {
        Reads(50);
        rig.Alerts.Perform(new AlertAction.RemindLess(AlertSide.Low));
        Assert.Empty(rig.Player.Going);
        Assert.Equal(InterruptionLevel.Passive, rig.Center.Up[level].Content.Level);
        clock.Advance(1800);
        Reads(50);
        Assert.True(rig.Player.Going.ContainsKey(level));
        rig.Alerts.Perform(new AlertAction.MuteAll(clock.Now.AddHours(1)));
        Assert.Empty(rig.Player.Going);
        Assert.False(rig.Center.Up.ContainsKey(level));
    }

    /// <summary>The sensor's end passed and its readings stopped; it rings as no data does here, like an alarm.</summary>
    AlertSettings SensorEnds(string pack = "quest")
    {
        var s = new AlertSettings { Sounds = new() { Pack = pack } };
        s = s.With(AlertKind.NoData, s[AlertKind.NoData] with { Alarm = true });
        rig.Open(s);
        rig.Alerts.SourceStarted("a");
        Reads(120);
        var now = clock.Now.ToUnixTimeSeconds();
        rig.Alerts.SensorEnd(new(End: now - 60, Start: now - 15 * 86_400, Id: "a"));
        clock.Advance(901);
        rig.Alerts.Tick();
        return s;
    }

    /// <summary><i>Mute all</i>: nothing sounds on this PC until then (SPEC §2). Not the sensor's end, a pump's alarm, the
    /// checklist or a test either, also when they only wait for their turn.</summary>
    [Fact]
    public void MuteAllEndsEverySound()
    {
        SensorEnds();
        rig.Notifier.PostTest(AlertKind.VeryLow);
        rig.Notifier.PostHighCheck(sound: true);
        rig.Notifier.PostPump(PumpAlertKind.Blocked, new(AlarmKind.Occlusion, T: 1), sound: true);
        string[] all =
        [
            AlertNotificationIDs.SensorEndedID, "test-very_low", AlertNotificationIDs.HighCheckID,
            AlertNotificationIDs.PumpNotificationID(PumpAlertKind.Blocked),
        ];
        Assert.Equal(all.Order(), rig.Player.Rings.Select(r => r.Id).Order());
        rig.Player.Stopped.Clear();
        rig.Alerts.Perform(new AlertAction.MuteAll(clock.Now.AddHours(1)));
        Assert.Empty(rig.Player.Going);
        Assert.Superset(all.ToHashSet(), rig.Player.Stopped.ToHashSet());
        // still there to read, and off the screen
        Assert.All(all, id => Assert.NotEqual(InterruptionLevel.Alarm, rig.Center.Up[id].Content.Level));
    }

    [Fact]
    public void MuteAllEndsWhatWindowsSoundsToo()
    {
        SensorEnds(pack: "system");
        Assert.Equal(AlertSound.System, rig.Center.Up[AlertNotificationIDs.SensorEndedID].Content.Sound);
        rig.Alerts.Perform(new AlertAction.MuteAll(clock.Now.AddHours(1)));
        var now = rig.Center.Up[AlertNotificationIDs.SensorEndedID].Content;
        Assert.Equal((AlertSound.None, InterruptionLevel.Passive), (now.Sound, now.Level));
    }

    // MARK: a crash

    /// <summary>Sukrara crashes while an alarm rings and nobody has answered: open again, it shows it without sound until its
    /// repeat (SPEC; the owner's decision, 2026-12-24: more ringing is at most an option, off at first).</summary>
    [Fact]
    public void AnAlarmIsSilentAfterACrash()
    {
        Reads(50);
        Assert.True(rig.Player.Going.ContainsKey(level));
        clock.Advance(5);
        rig.Open(new());
        Assert.Empty(rig.Player.Going);
        Assert.Equal(
            (AlertSound.None, InterruptionLevel.Passive),
            (rig.Center.Up[level].Content.Sound, rig.Center.Up[level].Content.Level));
    }

    [Fact]
    public void TheSensorsEndIsSilentAfterACrashToo()
    {
        var s = SensorEnds();
        Assert.True(rig.Player.Going.ContainsKey(AlertNotificationIDs.SensorEndedID));
        rig.Open(s);
        Assert.Empty(rig.Player.Going);
        Assert.True(rig.Center.Up.ContainsKey(AlertNotificationIDs.SensorEndedID));
    }

    /// <summary>A follower's PC: the wearer's very low, shown again once the app has said whose alerts it shows.</summary>
    [Fact]
    public void TheWearersAlarmIsSilentAfterACrashToo()
    {
        rig.Alerts.SetMirroring(true);
        var now = (int)clock.Now.ToUnixTimeSeconds();
        rig.Alerts.WearerAlert(new("w1", "very_low", Fires: true, now, now, Sgv: 50, Threshold: 55));
        Assert.True(rig.Player.Going.ContainsKey(level));
        rig.Open(new());
        rig.Alerts.SetMirroring(true);
        Assert.Empty(rig.Player.Going);
        Assert.Equal(InterruptionLevel.Passive, rig.Center.Up[level].Content.Level);
    }

    /// <summary>Whatever goes wrong after, who closed an alarm has silence.</summary>
    [Fact]
    public void TheSoundStopsAlsoWhenTheRulesFail()
    {
        Reads(50);
        rig.Responder.Ask = _ => throw new InvalidOperationException("the logic is gone");
        Assert.Throws<InvalidOperationException>(() => rig.Answers(level, NotificationResponse.Dismiss));
        Assert.Empty(rig.Player.Going);
        // nobody there at all
        var alone = new AlertRig(clock);
        alone.Notifier.PostTest(AlertKind.VeryLow);
        alone.Responder.Settings = () => null;
        alone.Responder.Ask = _ => { };
        Assert.True(alone.Answers("test-very_low", NotificationResponse.Dismiss));
        Assert.Empty(alone.Player.Going);
    }

    /// <summary>The other notifications' answers go where they belong.</summary>
    [Fact]
    public void EachAnswerReachesItsOwn()
    {
        var asked = new List<AlertAction>();
        var (updated, logged, off, opened) = (0, 0, 0, 0);
        var responder = new NotificationResponder
        {
            Ask = asked.Add,
            Settings = () => new(),
            UpdateSukrara = () => updated++,
            LogSetChange = () => logged++,
            HighCheckOff = () => off++,
            OpenPanel = () => opened++,
        };
        void Answer(string action, string? typed, params (string, string)[] info) =>
            responder.Respond(new("id", action, info.ToValueMap(p => p.Item1, p => p.Item2), typed));
        var (check, ended, pump, low) = (
            (Notifier.HighCheckKey, Notifier.HighCheckSide), (Notifier.SensorEndedKey, Notifier.SensorEndedSide),
            (Notifier.PumpKey, "pump_blocked"), (Notifier.SideKey, "low"));
        Answer(NotificationResponse.Dismiss, null, check);
        Answer(NotificationResponse.Default, null, check);
        Answer(NotificationResponse.Dismiss, null, ended);
        Answer(NotificationResponse.Default, null, pump);
        Answer(NotificationResponse.Dismiss, null, low, (Notifier.FiringKey, "f1"));
        Assert.Equal(
            [
                new AlertAction.HighCheckSeen(), new AlertAction.HighCheckSeen(), new AlertAction.SensorEndedSeen(),
                new AlertAction.PumpSeen(PumpAlertKind.Blocked), new AlertAction.Dismissed(AlertSide.Low, "f1"),
            ],
            asked);
        Assert.Equal(2, opened);
        asked.Clear();
        Answer(AlertNotificationIDs.HighCheckChangedAction, null, check);
        Answer(AlertNotificationIDs.HighCheckOffAction, null, check);
        Answer(AlertNotificationIDs.UpdateAction, null, (Notifier.SideKey, "no_data"));
        Assert.Equal((1, 1, 1), (logged, off, updated));
        Assert.Empty(asked);
        Answer(AlertNotificationIDs.TreatmentAction, null, low);
        Answer(AlertNotificationIDs.MuteAction, "15", low);
        Answer(AlertNotificationIDs.UnmuteAction, null, (Notifier.SideKey, "sideways")); // no such side
        Answer(NotificationResponse.Default, null); // the note that monitoring stopped: only the panel
        Assert.Equal([new AlertAction.Treatment(AlertSide.Low), new AlertAction.Mute(AlertSide.Low, 15)], asked);
        Assert.Equal(3, opened);
    }

    /// <summary>Whatever sounds, its × ends it: on every notification Sukrara can ring, with every set of buttons.</summary>
    [Fact]
    public void TheCrossOfEveryNotificationThatSoundsStopsIt()
    {
        var alarms = new AlertSettings();
        foreach (var kind in AlertKind.AllCases) alarms = alarms.With(kind, alarms[kind] with { On = true, Alarm = true });
        var (center, player) = (new FakeCenter(), new FakePlayer());
        var notifier = new Notifier(center, player, () => alarms, new(AppLanguage.En), clock);
        var responder = new NotificationResponder { Notifier = notifier, Settings = () => alarms };
        void Rings(string what, Action post)
        {
            var before = player.Rings.Count;
            post();
            Assert.True(player.Rings.Count == before + 1, $"{what} doesn't ring");
            var id = player.Rings[^1].Id;
            player.Stopped.Clear();
            if (center.Answer(id, NotificationResponse.Dismiss) is { } answer) responder.Respond(answer);
            Assert.True(player.Stopped.Contains(id) && !player.Going.ContainsKey(id), $"{what} goes on after its ×");
        }
        foreach (var kind in AlertKind.AllCases)
        {
            foreach (var category in Notifier.Categories(new(AppLanguage.En)).Select(c => c.Id)
                         .Where(id => id.StartsWith(AlertNotificationIDs.AlertCategory, StringComparison.Ordinal)))
                Rings($"{kind} {category}", () => notifier.Post(
                    new("f", kind, clock.Now, 70, N: 1, Treated: 0, new(clock.Now, 62)), sound: true, category));
            Rings($"a test of {kind}", () => notifier.PostTest(kind));
        }
        foreach (var kind in PumpAlertKind.AllCases)
            Rings($"{kind}", () => notifier.PostPump(kind, new(AlarmKind.Occlusion, T: 1), sound: true));
        Rings("Sensor ended", () => notifier.PostSensorEnded(sure: true, sound: true));
        Rings("the checklist", () => notifier.PostHighCheck(sound: true));
        Rings("Sukrara stopped monitoring", () => notifier.RingStopped("It is starting again.", sound: true));
    }

    // MARK: the picture

    static AlertPicture Picture(double mgdl, double age = 0, GlucoseUnit unit = GlucoseUnit.Mgdl)
    {
        var now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
        return new(AlertText.Look(new(now.AddSeconds(-age), mgdl), now, unit: unit), (int)mgdl, new Bands());
    }

    /// <summary>The value on its range's colour; an old one on grey, in range on black. Always readable (4.5:1), and
    /// inside the square.</summary>
    [Fact]
    public void TheValueLargeOnItsRangesColour()
    {
        Assert.Equal(RangeState.VeryLow.Color(dark: false), Picture(50).Fill);
        Assert.Equal(RangeState.Low.Color(dark: false), Picture(62).Fill);
        Assert.Equal(RangeState.ExtremelyHigh.Color(dark: false), Picture(320).Fill);
        var fills = new[] { Picture(50).Fill, Picture(62).Fill, Picture(120).Fill, Picture(50, age: 400).Fill };
        Assert.Equal(4, fills.Distinct().Count());
        foreach (var (mgdl, unit) in new[]
                 {
                     (39, GlucoseUnit.Mgdl), (50, GlucoseUnit.Mgdl), (120, GlucoseUnit.Mgdl), (401, GlucoseUnit.Mgdl),
                     (398, GlucoseUnit.Mgdl), (398, GlucoseUnit.Mmol),
                 })
        {
            using var drawn = SKBitmap.Decode(Picture(mgdl, unit: unit).Png());
            Assert.Equal((AlertPicture.Pixels, AlertPicture.Pixels), (drawn.Width, drawn.Height));
            Assert.Equal(0, drawn.GetPixel(0, 0).Alpha); // round corners
            var fill = drawn.GetPixel(AlertPicture.Pixels / 2, 3);
            // the ink never reaches the edge: a margin all around in the fill's colour alone
            for (var y = 20; y < 76; y++)
                foreach (var x in new[] { 3, AlertPicture.Pixels - 4 }) Assert.Equal(fill, drawn.GetPixel(x, y));
            Assert.True(Enumerable.Range(8, 80).Any(x => drawn.GetPixel(x, 48) != fill), $"{mgdl}: no ink");
        }
        Assert.Null(Picture(62, age: 3600).Png()); // too old to be a value at all
    }
}
