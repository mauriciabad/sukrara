// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>Real notifications and real sounds of made-up alerts, by hand from the tray icon's menu of a dev run: what no
/// test can see (docs/QA.md). The whole delivery is the real one; only the readings are made up, and nothing is kept.
/// Every answer and every state is said in the terminal.</summary>
sealed class AlertTryout
{
    sealed class NoStore : AlertStateStoring
    {
        public AlertState? Load() => null;
        public void Save(AlertState state) { }
    }

    readonly SystemNotificationCenter center;
    readonly AlertPlayer player;
    readonly AlertController alerts;
    readonly AlertText text = AlertText.Preferred();
    int mgdl = 90;

    /// <summary>On the UI thread.</summary>
    /// <param name="paths">The dev run's own folder.</param>
    public AlertTryout(SukraraPaths paths)
    {
        var responder = new NotificationResponder { OpenPanel = () => Say("a click: the panel opens") };
        center = new(new NotificationActivator(paths), paths, answer =>
        {
            Say($"answer: {answer.ActionID} {answer.Typed} on {answer.Id}");
            responder.Respond(answer);
        });
        // a dev run's mode, and the person asked for this sound
        player = new(new SystemSoundOutput(new LaunchMode.Normal()));
        AlertController? controller = null;
        var fast = new AlertSettings();
        var settings = fast.With(AlertKind.FallingFast, fast[AlertKind.FallingFast] with { On = true });
        var notifier = new Notifier(center, player, () => controller?.RingSettings ?? settings) { EventLog = Say };
        controller = alerts = new(settings, new SystemClock(), new NoStore(), notifier, new TaskWake());
        responder.Notifier = notifier;
        responder.Ask = alerts.Perform;
        responder.Settings = () => alerts.Settings;
        alerts.CanLog = () => true;
        alerts.OpenAddTreatment = side => Say($"Add treatment opens for {side}");
        alerts.SourceStarted("tryout");
        // Windows drops what is scheduled by an app that never showed anything
        new LastWord(center, new SystemClock(), text).Opened();
    }

    static void Say(string line) => Console.Error.WriteLine($"{Clock.Time(DateTimeOffset.Now)} alerts: {line}");

    void Reads(int value, double? rate = null)
    {
        mgdl = value;
        var read = new Reading(DateTimeOffset.Now, value, rate);
        alerts.Reading(TrendRate.Annotate([read], TrendSetting.Sensor)[0]);
    }

    /// <summary>Its line in the tray icon's menu.</summary>
    public MenuItem Menu => new("Real alerts")
    {
        Children =
        [
            new("Low (62)", () => Reads(62)),
            new("Very low (50): stays and rings until answered", () => Reads(50)),
            new("One lower, without a sound", () => Reads(mgdl - 1)),
            new("Back in range (110): it goes", () => Reads(110)),
            new("Extremely high (320)", () => Reads(320)),
            new("Mute all for 1 h", () => alerts.Perform(new AlertAction.MuteAll(DateTimeOffset.Now.AddHours(1)))),
            new("Unmute all", () => alerts.Perform(new AlertAction.UnmuteAll())),
            new("Test alert (very low)", () => alerts.SendTest(AlertKind.VeryLow)),
            new("Windows' own alarm, as when our sound fails", () => center.Add(
                new("tryout-alarm", new("Windows' alarm", "This is what rings when Sukrara can't play a sound.",
                    InterruptionLevel.Active) { Sound = AlertSound.Alarm }), Posted)),
            new("Sukrara stopped, in 1 minute (also if you end it now)", () => center.Add(
                LastWord.Request(text, DateTimeOffset.Now.AddMinutes(1), alarm: false), Posted)),
            new("Not any more", () => center.RemoveScheduled(LastWord.Id)),
            new("What Windows says", () => Say($"{center.State}, sound {PcSound.State}")),
        ],
    };

    static void Posted(NotificationError? error) => Say(error == null ? "Windows took it" : $"Windows refused it: {error}");
}
#endif
