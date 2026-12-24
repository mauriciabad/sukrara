// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;

namespace Sukrara.App;

/// <summary>Why a test alert just sent can't be seen or heard (#364: three were sent, silent, and Sukrara only said
/// <i>Sent</i>). Only what is known for sure.</summary>
abstract record TestAlertHold
{
    TestAlertHold() { }

    /// <summary>Notifications off for Sukrara, or its banners or sounds, in Windows' settings.</summary>
    public sealed record Notifications(NotificationPermission Permission) : TestAlertHold;
    /// <summary><i>Do not disturb</i> is on and holds this alert (the Mac doesn't tell which app it holds
    /// back).</summary>
    public sealed record DoNotDisturb : TestAlertHold;
    /// <summary><i>No sound</i> chosen in Sukrara for this alert.</summary>
    public sealed record NoSound : TestAlertHold;
    /// <summary>The PC or Sukrara muted, or nothing to hear it with.</summary>
    public sealed record Sound(PcSoundState State) : TestAlertHold;

    /// <summary>The first that applies, the most complete silence first; null: nothing known holds it.</summary>
    /// <param name="permission">What Windows allows Sukrara.</param>
    /// <param name="doNotDisturb">It is on.</param>
    /// <param name="alarm">The alert rings like an alarm, which goes through <i>Do not disturb</i>.</param>
    /// <param name="pack">Its sound pack.</param>
    /// <param name="sound">Whether the PC's sound can be heard.</param>
    public static TestAlertHold? Of(
        NotificationPermission permission, bool doNotDisturb, bool alarm, string pack, PcSoundState sound) =>
        permission != NotificationPermission.Allowed ? new Notifications(permission)
        : doNotDisturb && !alarm ? new DoNotDisturb()
        : pack == "none" ? new NoSound()
        : sound != PcSoundState.On ? new Sound(sound) : null;

    /// <summary>The panel's words for the same thing.</summary>
    public string Title => this switch
    {
        Notifications n => n.Permission.Title,
        DoNotDisturb => L10n.T("Do not disturb is on: this alert waits in the notification center."),
        NoSound => L10n.T("No sound is chosen"),
        Sound { State: PcSoundState.NoOutput } =>
            L10n.T("This PC has no speakers or headphones: alerts make no sound."),
        Sound { State: PcSoundState.SukraraOff } =>
            L10n.T("Sukrara is muted in Windows' volume mixer: alerts make no sound."),
        _ => L10n.T("This PC's sound is off: alerts make no sound."),
    };
}
