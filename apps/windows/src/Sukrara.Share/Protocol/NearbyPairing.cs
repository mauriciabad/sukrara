// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;

namespace Sukrara.Share;

/// <summary><i>Pair nearby</i> numeric comparison (PROTOCOL-v2 "Nearby pairing"): the wearer commits to <c>nb</c> in its
/// offer, the follower sends <c>na</c> with its request, the wearer opens <c>nb</c> to the request that claimed the
/// invite, and both devices show the same 6-digit code. Vectors:
/// <c>contracts/protocol/ble/nearby-pairing.json</c>.</summary>
public static class NearbyPairing
{
    /// <summary>An offer lasts 10 minutes; one that claims more (plus clock skew) is ignored.</summary>
    public const int OfferSeconds = 600;
    public const int SkewSeconds = 120;

    /// <summary><c>c</c> = lowercase hex SHA-256 of <c>"cgm2:pair-c:" + nonce</c>.</summary>
    public static string Commit(string nonce) => Hex.Encode(Wire.Sha256($"cgm2:pair-c:{nonce}"));

    /// <summary>Whether an offer expiring at <paramref name="expiry"/> may be listed at <paramref name="now"/>: not
    /// expired, no later than 10 min + skew.</summary>
    public static bool OfferExpiryOK(int expiry, int now) => expiry > now && expiry <= now + OfferSeconds + SkewSeconds;

    /// <summary><c>int(SHA-256("cgm2:pair-code:" + I + ":" + F + ":" + t + ":" + na + ":" + nb)) mod 10^6</c>,
    /// zero-padded.</summary>
    public static string Code(
        string identity, string follower, string token, string followerNonce, string wearerNonce) =>
        Wire.Digits($"cgm2:pair-code:{identity}:{follower}:{token}:{followerNonce}:{wearerNonce}", 6);

    /// <summary><c>482913</c> → <c>482 913</c> (what the screens show).</summary>
    public static string Spaced(string code) => code.Length == 6 ? $"{code[..3]} {code[3..]}" : code;

    /// <summary>A fresh 32-byte nonce, lowercase hex, from the system's cryptographic generator.</summary>
    public static string Nonce() => Hex.Encode(RandomNumberGenerator.GetBytes(32));
}
