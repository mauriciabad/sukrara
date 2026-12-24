// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>Notification category and action identifiers for the alerts (used by the notifier), the Mac's own. Every
/// alert has <i>Remind less</i> / <i>Remind as usual</i> (SPEC §2) and <i>Mute</i> (text input; empty =
/// <c>MuteMin</c>), in that order; every kind a treatment answers (carbs on the low side, rapid insulin on the high
/// side: all but no data) and its side's muted note have <i>Treatment</i> first on a PC that can add entries: the same
/// category with <see cref="TreatmentSuffix"/>. No action title has an ellipsis (the owner's review,
/// 2026-11-14).</summary>
public static class AlertNotificationIDs
{
    /// <summary>An alert that Remind less would slow down.</summary>
    public const string AlertCategory = "app.mauri.sukrara.alert";
    /// <summary>An alert already relaxed (its second action is Remind as usual).</summary>
    public const string AlertRelaxedCategory = "app.mauri.sukrara.alert.relaxed";
    /// <summary>An alert whose repeat isn't faster than Remind less (only Mute).</summary>
    public const string AlertMuteOnlyCategory = "app.mauri.sukrara.alert.muteOnly";
    /// <summary>The silent "Low alerts muted / Until 10:42" note, with Unmute (the person unmutes and mutes again for a
    /// new length). Swift's <c>mutedCategory</c>.</summary>
    public const string MutedNoteCategory = "app.mauri.sukrara.muted";

    public const string MuteAction = "app.mauri.sukrara.alert.mute";
    public const string RemindLessAction = "app.mauri.sukrara.alert.remindLess";
    public const string RemindAsUsualAction = "app.mauri.sukrara.alert.remindAsUsual";
    public const string UnmuteAction = "app.mauri.sukrara.alert.unmute";
    /// <summary><i>Treatment</i>: opens Add Treatment as an answer to the side's alert (THE kinds' order then focuses
    /// its field).</summary>
    public const string TreatmentAction = "app.mauri.sukrara.alert.treatment";
    /// <summary>A category whose first action is <i>Treatment</i>.</summary>
    public const string TreatmentSuffix = ".treatment";
    /// <summary><i>Update</i>: a follower's no data while this PC reads an older version than the wearer's (docs/48
    /// "When versions differ").</summary>
    public const string UpdateAction = "app.mauri.sukrara.alert.update";
    /// <summary>A category whose first action is <i>Update</i> (no data has no <i>Treatment</i>, so the two never
    /// meet). </summary>
    public const string UpdateSuffix = ".update";

    /// <summary>One delivered notification per group (a new alert of the group replaces the previous one).</summary>
    public static string NotificationID(AlertGroup group) => $"app.mauri.sukrara.alert.{group.RawValue}";
    public static string MutedNotificationID(AlertSide side) => $"app.mauri.sukrara.muted.{side.RawValue}";
    /// <summary>A follower's notification for the wearer's pump alarm of <paramref name="kind"/> (SPEC §8): one per
    /// kind, no actions.</summary>
    public static string PumpNotificationID(PumpAlertKind kind) => $"app.mauri.sukrara.pump.{kind.RawValue}";
    /// <summary>The pump alarms' category: no actions, its dismissal reaches the app (dismissed = seen until its next
    /// ring). </summary>
    public const string PumpCategory = "app.mauri.sukrara.pump";
    /// <summary><i>Sensor ended</i> (SPEC §10): its one notification and its category (no actions, its dismissal
    /// reaches the app).</summary>
    public const string SensorEndedID = "app.mauri.sukrara.sensor-ended";
    public const string SensorEndedCategory = "app.mauri.sukrara.sensor-ended";
    /// <summary>The unexplained-high checklist (SPEC §9): its one notification, its category (<i>Set Changed</i>,
    /// <i>Turn Off</i>; its dismissal reaches the app) and its actions.</summary>
    public const string HighCheckID = "app.mauri.sukrara.high-check";
    public const string HighCheckCategory = "app.mauri.sukrara.high-check";
    public const string HighCheckChangedAction = "app.mauri.sukrara.high-check.changed";
    public const string HighCheckOffAction = "app.mauri.sukrara.high-check.off";

    /// <summary>The category an alert of <paramref name="kind"/> posts with; <paramref name="canLog"/> = this PC can
    /// add entries now.</summary>
    public static string Category(AlertKind kind, AlertSettings s, bool relaxed, bool canLog = false) =>
        Category(kind, relaxed, s.CanRelax(kind), canLog);

    /// <summary>The same where whoever runs the rules says whether <i>Repeat less</i> would slow it.</summary>
    public static string Category(AlertKind kind, bool relaxed, bool canRelax, bool canLog)
    {
        var plain = relaxed ? AlertRelaxedCategory : canRelax ? AlertCategory : AlertMuteOnlyCategory;
        return Logs(kind, canLog) ? plain + TreatmentSuffix : plain;
    }

    /// <summary>The category of <paramref name="side"/>'s muted note.</summary>
    public static string MutedCategory(AlertSide side, bool canLog) =>
        Logs(side.MainKind, canLog) ? MutedNoteCategory + TreatmentSuffix : MutedNoteCategory;

    /// <summary><i>Treatment</i> is offered: a treatment answers <paramref name="kind"/> (not no data) and this PC can
    /// add entries.</summary>
    static bool Logs(AlertKind kind, bool canLog) => canLog && kind.Treatment != null;
}
