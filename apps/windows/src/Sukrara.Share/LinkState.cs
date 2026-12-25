// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>Whether this PC follows a wearer, for the menu and the follow window. Every state has a visible exit:
/// <c>NotFollowing</c> → join; <c>Joining</c> → cancel; <c>Requested</c> → cancel request (= stop following);
/// <c>Following</c> → stop following; <c>Declined</c> / <c>InviteUsed</c> / <c>InviteExpired</c> / <c>Revoked</c> /
/// <c>Broken</c> → stop following, then join again.</summary>
public abstract record LinkState
{
    LinkState() { }

    /// <summary>Not following anyone (first run, or after "Stop following").</summary>
    public sealed record NotFollowing : LinkState;

    /// <summary>Looking up the invite on the relays.</summary>
    public sealed record Joining : LinkState;

    /// <summary>Access asked; the wearer allows it on their phone.</summary>
    /// <param name="Code">The match code a wearer may ask for after a leaked link.</param>
    /// <param name="Pairing">A nearby join's code comparison (null for a link).</param>
    public sealed record Requested(string Code, string? Wearer, PairingCheck? Pairing) : LinkState;

    /// <summary>Following.</summary>
    /// <param name="CanWrite">The wearer allowed this PC to add treatments.</param>
    public sealed record Following(string? Wearer, bool CanWrite) : LinkState;

    /// <summary>The wearer said no.</summary>
    public sealed record Declined : LinkState;

    /// <summary>Another device used this invite first.</summary>
    public sealed record InviteUsed : LinkState;

    /// <summary>The invite expired before the wearer answered (#181).</summary>
    public sealed record InviteExpired : LinkState;

    /// <summary>The wearer stopped sharing with this PC.</summary>
    public sealed record Revoked : LinkState;

    /// <summary>Following can't continue: why (the key can't be read, state damaged), worded by the app.</summary>
    public sealed record Broken(LinkProblem Problem) : LinkState;

    /// <summary>A nearby join waiting (PROTOCOL-v2 "Nearby pairing").</summary>
    /// <param name="Code">The 6 digits both devices show (null until the wearer's phone answered).</param>
    /// <param name="Confirmed">The person said the phone shows the same.</param>
    public sealed record PairingCheck(string? Code, bool Confirmed);

    /// <summary>Readings may be shown as the wearer's (only while following).</summary>
    public bool IsFollowing => this is Following;
}
