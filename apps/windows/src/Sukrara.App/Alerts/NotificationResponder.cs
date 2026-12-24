// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What each answer to a notification does (on the Mac a closure in <c>AppServices</c>). Whatever the answer, its
/// sound stops first, here: whoever closed an alarm must have silence, also when something goes wrong after.</summary>
sealed class NotificationResponder
{
    /// <summary>Plays the sounds that an answer stops.</summary>
    public Notifier? Notifier { get; set; }
    /// <summary>Tells the alert rules what the person answered.</summary>
    public Action<AlertAction> Ask { get; set; } = _ => { };
    /// <summary>The alert settings now, for <i>Mute</i>'s usual length; null = no alerts run.</summary>
    public Func<AlertSettings?> Settings { get; set; } = () => null;
    /// <summary>A click on a notification: the panel.</summary>
    public Action OpenPanel { get; set; } = () => { };
    /// <summary>A follower's <i>No data</i> alarm's <i>Update</i> (docs/48): what the panel's <i>Update…</i>
    /// does.</summary>
    public Action UpdateSukrara { get; set; } = () => { };
    /// <summary><i>Treatment</i> on a side's alert: Add treatment answering it.</summary>
    public Action<AlertSide> AddTreatment { get; set; } = _ => { };
    /// <summary>The unexplained-high checklist's <i>Set changed</i> (SPEC §9): logs a new set now.</summary>
    public Action LogSetChange { get; set; } = () => { };
    /// <summary>Its <i>Turn off</i>: the switch in Settings › Alerts.</summary>
    public Action HighCheckOff { get; set; } = () => { };

    /// <summary>On the UI thread.</summary>
    public void Respond(NotificationResponse r)
    {
        Notifier?.Answered(r.Id);
        var info = r.UserInfo;
        var side = AlertSide.FromRawValue(info.GetValueOrDefault(App.Notifier.SideKey));
        var clicked = r.ActionID == NotificationResponse.Default;
        if (clicked || r.ActionID == NotificationResponse.Dismiss)
        {
            // clicked or dismissed is seen: it stays away until its next ring (#195, SPEC §8, §10), the unexplained-high
            // checklist for the rest of the high (SPEC §9)
            if (info.ContainsKey(App.Notifier.HighCheckKey)) Ask(new AlertAction.HighCheckSeen());
            else if (info.ContainsKey(App.Notifier.SensorEndedKey)) Ask(new AlertAction.SensorEndedSeen());
            else if (PumpAlertKind.FromRawValue(info.GetValueOrDefault(App.Notifier.PumpKey)) is { } pump)
                Ask(new AlertAction.PumpSeen(pump));
            // the muted note names no firing: closing it changes nothing
            else if (side is { } seen && info.GetValueOrDefault(App.Notifier.FiringKey) is { } firing)
                Ask(new AlertAction.Dismissed(seen, firing));
            if (clicked) OpenPanel();
            return;
        }
        switch (r.ActionID)
        {
            case AlertNotificationIDs.HighCheckChangedAction: LogSetChange(); break;
            case AlertNotificationIDs.HighCheckOffAction: HighCheckOff(); break;
            case AlertNotificationIDs.UpdateAction: UpdateSukrara(); break;
            default:
                if (App.Notifier.Treatment(r.ActionID, side) is { } treated)
                {
                    Ask(new AlertAction.Treatment(treated));
                    AddTreatment(treated);
                }
                else if (Settings() is { } s && App.Notifier.Action(r.ActionID, side, r.Typed, s) is { } action)
                    Ask(action);
                break;
        }
    }
}
