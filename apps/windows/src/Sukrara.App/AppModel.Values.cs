// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

// The plain values that cross AppModel and nothing else names.

/// <summary>The alerts now.</summary>
/// <param name="Ui">What is up, what is quiet and until when.</param>
/// <param name="Settings">The rules in use: this PC's own, or the wearer's while they are mirrored.</param>
/// <param name="Mirroring">The wearer's phone decides and this PC repeats its alerts; only <i>No data</i> is its own.
/// </param>
/// <param name="FailedSteps">The notifications Windows refused on their last try, each with its error and never a
/// value: the panel's <i>An alert couldn't be shown</i>, until one of its group is shown.</param>
sealed record AlertsNow(
    AlertUIState Ui, AlertSettings Settings, bool Mirroring = false, ValueSet<string>? FailedSteps = null)
{
    public ValueSet<string> FailedSteps { get; init; } = FailedSteps ?? [];
}

/// <summary>What the person asks of the alerts, from the panel, a menu or a notification.</summary>
abstract record AlertAction
{
    AlertAction() { }

    /// <summary>Nothing of <paramref name="Side"/> sounds here for <paramref name="Minutes"/>.</summary>
    public sealed record Mute(AlertSide Side, int Minutes) : AlertAction;
    public sealed record RemindLess(AlertSide Side) : AlertAction;
    /// <summary>Also <i>Alert me anyway</i> while a treatment keeps the side quiet.</summary>
    public sealed record Unmute(AlertSide Side) : AlertAction;
    public sealed record RemindAsUsual(AlertSide Side) : AlertAction;
    /// <summary>Nothing sounds on this PC until then, very low and no data included (<c>Mutes.MuteAllForever</c> =
    /// until turned off).</summary>
    public sealed record MuteAll(DateTimeOffset Until) : AlertAction;
    public sealed record UnmuteAll : AlertAction;
    /// <summary>Nothing changes, and <paramref name="Side"/>'s notification is shown again without sound: Windows took
    /// it away when a button on it was used.</summary>
    public sealed record Reshow(AlertSide Side) : AlertAction;
    /// <summary><i>Treatment</i> on <paramref name="Side"/>'s notification: Add treatment opens as an answer to the
    /// side's alert, and the notification is shown again without sound.</summary>
    public sealed record Treatment(AlertSide Side) : AlertAction;
    /// <summary>The person dismissed or clicked away the notification of <paramref name="Firing"/> (#195): it stays
    /// away until its next ring.</summary>
    public sealed record Dismissed(AlertSide Side, string Firing) : AlertAction;
    /// <summary>The same of the wearer's pump alarm of <paramref name="Kind"/> (SPEC §8).</summary>
    public sealed record PumpSeen(PumpAlertKind Kind) : AlertAction;
    /// <summary>The same of <i>Sensor ended</i> (SPEC §10).</summary>
    public sealed record SensorEndedSeen : AlertAction;
    /// <summary>The same of the unexplained-high checklist (SPEC §9), for the rest of the high.</summary>
    public sealed record HighCheckSeen : AlertAction;
}

/// <summary>The treatment log now.</summary>
sealed record TreatmentsNow
{
    /// <summary>The live entries: the wearer's, or this PC's own with the site's or the pump's among them.</summary>
    public ValueList<Treatment> Entries { get; init; } = [];
    /// <summary>How far each entry this PC wrote has got, by its id. One without isn't this PC's to change.</summary>
    public ValueMap<string, TreatmentDelivery> Deliveries { get; init; } = ValueMap<string, TreatmentDelivery>.Empty;
    /// <summary>This PC can add entries now.</summary>
    public bool CanWrite { get; init; }
    /// <summary>The entries that came from the Nightscout site: changed there.</summary>
    public ValueSet<string> Pulled { get; init; } = [];
    /// <summary>The pump's own boluses and meals: read-only.</summary>
    public ValueSet<string> FromPump { get; init; } = [];
    /// <summary>The site's token can only read: what is logged here stays on this PC.</summary>
    public bool TokenOnlyReads { get; init; }

    public static readonly TreatmentsNow None = new();
}

/// <summary>How readings reach this PC: Bluetooth names the path while it's connected, else the internet while
/// something answers there, else nothing can arrive.</summary>
enum LinkPath { Nearby, Internet, Offline }

/// <summary>The path of the source in use.</summary>
/// <param name="Site">The online source's name ("LibreLinkUp"); null = a followed phone.</param>
sealed record PathNow(LinkPath Path, string? Site = null);
