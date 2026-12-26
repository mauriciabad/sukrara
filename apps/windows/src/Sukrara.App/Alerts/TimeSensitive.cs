// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What the person allows Sukrara in Windows' notification settings, for the panel's warning row. (The Mac also
/// has <i>not asked yet</i>: Windows never asks, notifications are on until someone turns them off.)</summary>
/// <param name="Off">Notifications are off, for Sukrara or for every app: nothing shows or sounds.</param>
/// <param name="Down">On, but without these (<see cref="Banners"/>, <see cref="Sound"/>): alerts may go unnoticed
/// (<see cref="QuietWarning"/>).</param>
sealed record NotificationPermission(bool Off, ValueSet<string> Down)
{
    public const string Banners = "banners";
    public const string Sound = "sound";

    public static readonly NotificationPermission Allowed = new(false, []);
    public static readonly NotificationPermission Denied = new(true, []);

    /// <summary>Allowed, with banners and sound on or not.</summary>
    public static NotificationPermission Of(bool banners, bool sound) =>
        new(false, new[] { banners ? null : Banners, sound ? null : Sound }.OfType<string>().ToValueSet());

    /// <summary>The panel's warning shows: notifications off (never hidden), or something down the person didn't
    /// hide.</summary>
    public bool NeedsAttention(IReadOnlySet<string> hidden) => Off || QuietWarning.Shown(Down, hidden);

    /// <summary>What is off, in the warning's words (the Mac's <c>PanelView.notificationsTitle</c>).</summary>
    public string Title =>
        Off ? L10n.T("Notifications are off: alerts can't reach you.")
        : (Down.Contains(Banners), Down.Contains(Sound)) switch
        {
            (true, true) => L10n.T("Alert banners and sounds are off: alerts may go unnoticed."),
            (true, false) => L10n.T("Alert banners are off: alerts may go unnoticed."),
            _ => L10n.T("Alert sounds are off: alerts may go unnoticed."),
        };
}

/// <summary>Whether Windows lets Sukrara mark a notification as important ("urgent"), which <i>Do not disturb</i> lets
/// through once the person allows it (the Mac's Time Sensitive). Whether Sukrara uses it is the person's choice
/// (<see cref="FocusStatus"/>, #184).</summary>
enum TimeSensitive
{
    On,
    /// <summary>Windows hasn't asked the person yet, or got no answer: it asks at the first important one, and holds it back until
    /// they allow it.</summary>
    NotAsked,
    /// <summary>The person turned important notifications off for Sukrara (Windows' settings).</summary>
    TurnedOff,
    /// <summary>Windows 10 doesn't have them.</summary>
    Unavailable,
}

static class TimeSensitives
{
    /// <summary>The first Windows 11 whose notifications know <c>scenario="urgent"</c>.</summary>
    const int FirstBuild = 22546;

    extension(TimeSensitive)
    {
        /// <summary><paramref name="build"/>: Windows' build number. <paramref name="allowed"/>: what its settings say
        /// for Sukrara; null = nothing yet (it asks the person at the first important one).</summary>
        internal static TimeSensitive Of(int build, bool? allowed) =>
            build < FirstBuild ? TimeSensitive.Unavailable
            : allowed switch
            {
                true => TimeSensitive.On,
                false => TimeSensitive.TurnedOff,
                null => TimeSensitive.NotAsked,
            };
    }
}

/// <summary>What Windows does with Sukrara's notifications now. What it doesn't tell counts as let through: an alert is
/// never quiet because of a guess.</summary>
/// <param name="DoNotDisturb">It is on (Windows 11 tells; Windows 10's <i>Focus assist</i> doesn't: false).</param>
sealed record NotificationState(
    NotificationPermission Permission, TimeSensitive TimeSensitive, bool DoNotDisturb = false)
{
    /// <summary>Whether Sukrara plays its own sound for a notification of <paramref name="level"/>. Not when the person
    /// turned its notifications or their sound off, nor when <i>Do not disturb</i> may hold it back: the sound is then left
    /// to Windows, which plays it exactly when it shows the notification. An alarm goes through <i>Do not disturb</i> by
    /// Windows' own rule.</summary>
    public bool OursSounds(InterruptionLevel level) =>
        !Permission.Off && !Permission.Down.Contains(NotificationPermission.Sound)
        && (!DoNotDisturb || level == InterruptionLevel.Alarm);

    /// <summary>Whether Windows sounds what it is given, now or once <i>Do not disturb</i>, which holds it back as the person
    /// wants, is over.</summary>
    public bool Sounds => !Permission.Off && !Permission.Down.Contains(NotificationPermission.Sound);
}

/// <summary>Where Sukrara stands with <i>Do not disturb</i> (#184), the Mac's Focus. Windows lets alarms through by
/// itself, so an alert that rings like an alarm always comes; the others wait, like any app's. Letting every alert through
/// is the person's choice (schema <c>alerts.throughFocus</c>), through Windows' own exception.</summary>
enum FocusStatus
{
    /// <summary>The default: Do not disturb holds the alerts back that don't ring like an alarm.</summary>
    Respected,
    /// <summary>Let through: they are important notifications.</summary>
    Through,
    /// <summary>Let through, but the person hasn't answered Windows yet: they still wait.</summary>
    NotAsked,
    /// <summary>Let through, but important notifications are off for Sukrara in Windows: they still wait.</summary>
    TurnedOff,
    /// <summary>Windows 10: allowing Sukrara in Focus assist's list is the only way.</summary>
    Unavailable,
}

static class FocusStatuses
{
    extension(FocusStatus)
    {
        public static FocusStatus Of(bool through, TimeSensitive timeSensitive) => timeSensitive switch
        {
            TimeSensitive.Unavailable => FocusStatus.Unavailable,
            TimeSensitive.TurnedOff => through ? FocusStatus.TurnedOff : FocusStatus.Respected,
            TimeSensitive.NotAsked => through ? FocusStatus.NotAsked : FocusStatus.Respected,
            _ => through ? FocusStatus.Through : FocusStatus.Respected,
        };
    }

    extension(FocusStatus status)
    {
        /// <summary>Every alert of Sukrara's comes through.</summary>
        public bool AlertsThrough => status == FocusStatus.Through;

        /// <summary>The plain statement.</summary>
        public string Statement => status.AlertsThrough
            ? L10n.T("Sukrara alerts during Do not disturb")
            : L10n.T("Only alerts like an alarm come during Do not disturb");

        /// <summary>What it means, in the person's words.</summary>
        public string Detail => status switch
        {
            FocusStatus.Respected => L10n.T(
                "While Do not disturb is on, Windows shows alarms and holds Sukrara's other alerts back, without sound."),
            FocusStatus.Through => L10n.T(
                "All of Sukrara's alerts are important notifications, which Do not disturb lets through."),
            FocusStatus.NotAsked => L10n.T(
                "Windows asks you whether Sukrara may show important notifications. Until you allow it, Do not disturb holds its other alerts back."),
            FocusStatus.TurnedOff => L10n.T(
                "Important notifications are off for Sukrara, so Do not disturb still holds its other alerts back. Turn them on in Sukrara's notification settings."),
            _ => L10n.T(
                "Letting every alert through needs Windows 11. On Windows 10, add Sukrara to the priority list of Focus assist."),
        };
    }
}
