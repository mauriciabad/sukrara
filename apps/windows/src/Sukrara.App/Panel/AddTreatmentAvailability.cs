// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>Whether <i>Add treatment</i> can open, and why not in words (PanelView.swift): each follow state names what
/// would change it.</summary>
abstract record AddTreatmentAvailability
{
    AddTreatmentAvailability() { }

    public sealed record Available : AddTreatmentAvailability;
    /// <summary>Following nobody: there's no wearer to log for.</summary>
    public sealed record NotFollowing : AddTreatmentAvailability;
    /// <summary>Access asked, the wearer hasn't allowed this PC yet.</summary>
    public sealed record Waiting(string? Wearer) : AddTreatmentAvailability;
    /// <summary>Following, but the wearer hasn't turned on "Can add treatments" for this PC.</summary>
    public sealed record NotWriter(string? Wearer) : AddTreatmentAvailability;
    /// <summary>The wearer stopped sharing with this PC.</summary>
    public sealed record Revoked : AddTreatmentAvailability;
    /// <summary>The link is over (declined, invite used elsewhere, broken): a new invite is needed.</summary>
    public sealed record Ended : AddTreatmentAvailability;
    /// <summary>Windows won't give the key to follow them (retrying): nothing can be signed until it does.</summary>
    public sealed record KeyUnreadable : AddTreatmentAvailability;

    /// <summary>This PC's own log with a source of its own, else the link, or the key being read again.</summary>
    public static AddTreatmentAvailability Of(AppModel model) =>
        model.OwnLogActive ? new Available() : model.KeychainUnreadable ? new KeyUnreadable() : Of(model.Link);

    public static AddTreatmentAvailability Of(LinkState link) => link switch
    {
        LinkState.Following f => f.CanWrite ? new Available() : new NotWriter(f.Wearer),
        LinkState.Requested r => new Waiting(r.Wearer),
        LinkState.Joining => new Waiting(null),
        LinkState.Revoked => new Revoked(),
        LinkState.Declined or LinkState.InviteUsed or LinkState.InviteExpired or LinkState.Broken => new Ended(),
        _ => new NotFollowing(),
    };

    public bool IsAvailable => this is Available;

    public string? Reason => this switch
    {
        NotFollowing => L10n.T("Follow someone to add treatments."),
        Waiting { Wearer: { } w } => L10n.F($"Waiting for {w} to approve this PC"),
        Waiting => L10n.T("Waiting for them to approve this PC"),
        NotWriter { Wearer: { } w } => L10n.F($"{w} hasn't turned on “Can add treatments” for this PC"),
        NotWriter => L10n.T("They haven't turned on “Can add treatments” for this PC"),
        Revoked => L10n.T("They stopped sharing with this PC"),
        Ended => L10n.T("Not following anyone: ask for a new invite"),
        KeyUnreadable => L10n.T("Can't add treatments until the key to follow them can be read"),
        _ => null,
    };
}
