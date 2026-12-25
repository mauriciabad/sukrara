// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Share;

/// <summary>What the windows know of CGM-over-Nostr (contracts/protocol): how an invite's link begins (PROTOCOL-identity "Short
/// invites"), the web's and the app's own scheme. Everything else of it is the logic's.</summary>
public static class Wire
{
    public const string InviteBase = "https://sukrara.mauri.app/join#";
    public const string InviteScheme = "sukrara:join#";
}
