// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>What a follower needs to ask for access: identity, token, expiry, relays and the wearer's profile. Reading an
/// invite link and opening its gift wrap (the rest of the Mac's <c>Invite.swift</c>) aren't ported.</summary>
public sealed record Invite(string Identity, string Token, int Expiry, ValueList<string> Relays, Profile? Profile)
{
    /// <summary>Without the token: whoever holds it can ask.</summary>
    public override string ToString() => $"Invite({Identity}, expires {Expiry})";
}
