// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// Notification category and action identifiers for the alerts (used by the notifier). Every alert has *Remind less* /
/// *Remind as usual* (SPEC §2) and *Mute* (text input; empty = `muteMin`), in that order; every kind a treatment
/// answers (carbs on the low side, rapid insulin on the high side: all but no data) and its side's muted note have
/// *Treatment* first on a Mac that can add entries: the same category with `treatmentSuffix`. No action title has an
/// ellipsis (the owner's review, 2026-11-14).
public enum AlertNotificationIDs {
    /// An alert that Remind less would slow down.
    public static let alertCategory = "app.mauri.sukrara.alert"
    /// An alert already relaxed (its second action is Remind as usual).
    public static let alertRelaxedCategory = "app.mauri.sukrara.alert.relaxed"
    /// An alert whose repeat isn't faster than Remind less (only Mute).
    public static let alertMuteOnlyCategory = "app.mauri.sukrara.alert.muteOnly"
    /// The silent "Low alerts muted / Until 10:42" note, with Unmute (the person unmutes and mutes again for a new length).
    public static let mutedCategory = "app.mauri.sukrara.muted"

    public static let muteAction = "app.mauri.sukrara.alert.mute"
    public static let remindLessAction = "app.mauri.sukrara.alert.remindLess"
    public static let remindAsUsualAction = "app.mauri.sukrara.alert.remindAsUsual"
    public static let unmuteAction = "app.mauri.sukrara.alert.unmute"
    /// *Treatment*: opens Add Treatment as an answer to the side's alert (THE kinds' order then focuses its field).
    public static let treatmentAction = "app.mauri.sukrara.alert.treatment"
    /// A category whose first action is *Treatment*.
    public static let treatmentSuffix = ".treatment"
    /// *Update*: a follower's no data while this Mac reads an older version than the wearer's (docs/48 "When versions
    /// differ"): Sparkle's check, or the App Store page.
    public static let updateAction = "app.mauri.sukrara.alert.update"
    /// *Ana allows you now* (#392): *Follow* makes the change, *Not Now* closes the note (the offer stays in Settings › Source).
    public static let followCategory = "app.mauri.sukrara.follow-allowed"
    public static let followAction = "app.mauri.sukrara.follow"
    public static let notNowAction = "app.mauri.sukrara.follow.not-now"
    /// A category whose first action is *Update* (no data has no *Treatment*, so the two never meet).
    public static let updateSuffix = ".update"

    /// One delivered notification per group (a new alert of the group replaces the previous one).
    public static func notificationID(_ group: AlertGroup) -> String { "app.mauri.sukrara.alert.\(group.rawValue)" }
    public static func mutedNotificationID(_ side: AlertSide) -> String { "app.mauri.sukrara.muted.\(side.rawValue)" }
    /// A follower's notification for the wearer's pump alarm of `kind` (SPEC §8): one per kind, no actions.
    public static func pumpNotificationID(_ kind: PumpAlertKind) -> String { "app.mauri.sukrara.pump.\(kind.rawValue)" }
    /// The pump alarms' category: no actions, its dismissal reaches the app (dismissed = seen until its next ring).
    public static let pumpCategory = "app.mauri.sukrara.pump"
    /// *Sensor ended* (SPEC §10): its one notification and its category (no actions, its dismissal reaches the app).
    public static let sensorEndedID = "app.mauri.sukrara.sensor-ended"
    public static let sensorEndedCategory = "app.mauri.sukrara.sensor-ended"
    /// The unexplained-high checklist (SPEC §9): its one notification, its category (*Set Changed*, *Turn Off*; its
    /// dismissal reaches the app) and its actions.
    public static let highCheckID = "app.mauri.sukrara.high-check"
    public static let highCheckCategory = "app.mauri.sukrara.high-check"
    public static let highCheckChangedAction = "app.mauri.sukrara.high-check.changed"
    public static let highCheckOffAction = "app.mauri.sukrara.high-check.off"

    /// The category an alert of `kind` posts with; `canLog` = this Mac can add entries now.
    public static func category(for kind: AlertKind, _ s: AlertSettings, relaxed: Bool, canLog: Bool = false) -> String
    {
        let base = relaxed ? alertRelaxedCategory : s.canRelax(kind) ? alertCategory : alertMuteOnlyCategory
        return logs(kind, canLog) ? base + treatmentSuffix : base
    }

    /// The category of `side`'s muted note.
    public static func mutedCategory(_ side: AlertSide, canLog: Bool) -> String {
        logs(side.mainKind, canLog) ? mutedCategory + treatmentSuffix : mutedCategory
    }

    /// *Treatment* is offered: a treatment answers `kind` (not no data) and this Mac can add entries.
    private static func logs(_ kind: AlertKind, _ canLog: Bool) -> Bool { canLog && kind.treatment != nil }
}
