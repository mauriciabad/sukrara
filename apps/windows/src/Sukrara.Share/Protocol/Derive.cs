// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using System.Text;

namespace Sukrara.Share;

/// <summary>Key derivation of PROTOCOL-identity ("Derivation"): RFC 5869 HKDF-SHA256 (.NET's), retried with a counter
/// byte until the output is a valid secp256k1 secret (1 ≤ k &lt; n).</summary>
public static class Derive
{
    /// <summary>secp256k1 group order n, big endian.</summary>
    static readonly byte[] order =
        Convert.FromHexString("fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141");

    public static SecretKeyHex Scalar(ReadOnlySpan<byte> ikm, string salt, string info)
    {
        var key = new byte[32];
        for (var counter = 0; counter <= 255; counter++)
        {
            byte[] infoBytes = [.. Encoding.UTF8.GetBytes(info), .. counter == 0 ? [] : new[] { (byte)counter }];
            HKDF.DeriveKey(HashAlgorithmName.SHA256, ikm, key, Encoding.UTF8.GetBytes(salt), infoBytes);
            if (key.AsSpan().ContainsAnyExcept((byte)0) && key.AsSpan().SequenceCompareTo(order) < 0)
                return SecretKeyHex.Unchecked(Hex.Encode(key));
        }
        // 256 consecutive HKDF outputs ≥ n has probability ~2^-32768.
        throw new InvalidOperationException("HKDF never produced a secp256k1 scalar");
    }

    /// <summary>The key an invite's gift wrap is addressed to; anyone holding the link can derive it.</summary>
    public static SecretKeyHex InviteKey(ReadOnlySpan<byte> secret) =>
        Scalar(secret, "sukrara/invite/v3", "wrap-recipient");
}
