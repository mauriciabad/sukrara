// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>The v3 short invite link (PROTOCOL-identity "Short invites"):
/// <c>https://sukrara.mauri.app/join#&lt;32&gt;</c> or the app's own <c>sukrara:join#&lt;32&gt;</c>. What is in it is the
/// logic's: here it is only told from any other text, so that nothing else ever leaves this PC.</summary>
public static class InviteLink
{
    /// <summary>The wearer's fingerprint and the secret, in base64url.</summary>
    const int Length = 32;

    /// <summary>The invite link that <paramref name="text"/> is, without what is around it; null = it is none.</summary>
    public static string? Of(string text)
    {
        var link = text.Trim();
        var code = link.StartsWith(Wire.InviteBase, StringComparison.Ordinal) ? link[Wire.InviteBase.Length..]
            : link.StartsWith(Wire.InviteScheme, StringComparison.Ordinal) ? link[Wire.InviteScheme.Length..] : "";
        // 32 characters of base64url are always 24 bytes
        return code.Length == Length && code.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_') ? link : null;
    }
}

/// <summary>What a follower needs to ask for access: identity, token, expiry, relays and the wearer's profile. Opening an
/// invite's gift wrap (the rest of the Mac's <c>Invite.swift</c>) isn't ported.</summary>
public sealed record Invite(string Identity, string Token, int Expiry, ValueList<string> Relays, Profile? Profile)
{
    /// <summary>Without the token: whoever holds it can ask.</summary>
    public override string ToString() => $"Invite({Identity}, expires {Expiry})";
}
