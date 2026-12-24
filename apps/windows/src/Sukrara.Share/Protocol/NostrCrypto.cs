// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>The rumor inside a NIP-59 gift wrap and who sealed it (the authenticated sender).</summary>
public sealed record Rumor(string Sender, ushort Kind, string Content, int CreatedAt)
{
    /// <summary>Without the content: a key delivery's holds the read key.</summary>
    public override string ToString() => $"Rumor({Kind})";
}

/// <summary>A cryptographic operation failed. Says only which kind of failure: the library's own words can quote what it
/// was given, a key among it.</summary>
public sealed class CryptoError(CryptoError.Kind why) : Exception($"crypto: {why}")
{
    public enum Kind { BadKey, Failed }

    public Kind Why => why;
}

/// <summary>Every cryptographic operation the protocol needs, behind one seam. The app uses <see cref="NostrSDKCrypto"/>
/// (rust-nostr, the same core as Android and the Mac); protocol code never uses the library. Each member throws
/// <see cref="CryptoError"/> when it can't.</summary>
public interface NostrCrypto
{
    SecretKeyHex GenerateSecret();
    string PublicKey(SecretKeyHex of);
    /// <summary>The id matches the content and the BIP-340 signature is the author's.</summary>
    bool Verify(SignedEvent e);
    SignedEvent Sign(ushort kind, string content, IEnumerable<ValueList<string>> tags, int createdAt, SecretKeyHex with);
    string Nip44Encrypt(string plaintext, SecretKeyHex from, string to);
    string Nip44Decrypt(string payload, SecretKeyHex with, string from);
    /// <summary>NIP-59: rumor <paramref name="kind"/> / <paramref name="content"/> by <paramref name="from"/>, sealed by
    /// it, wrapped to <paramref name="to"/>, with an <b>absolute</b> NIP-40 expiration (NIP-59 backdates created_at by up
    /// to 2 days, so a relative one could arrive expired).</summary>
    SignedEvent GiftWrap(ushort kind, string content, SecretKeyHex from, string to, int expiration);
    /// <summary>Opens a gift wrap addressed to <paramref name="with"/>; throws if it isn't for that key or is
    /// malformed.</summary>
    Rumor Unwrap(SignedEvent wrap, SecretKeyHex with);
    SecretKeyHex NsecDecode(string nsec);
    string NsecEncode(SecretKeyHex secret);
}

static class NostrCryptoTrying
{
    /// <summary>Swift's <c>try?</c> over one operation: null when it fails.</summary>
    public static T? Try<T>(this NostrCrypto crypto, Func<NostrCrypto, T> body) where T : class
    {
        try { return body(crypto); }
        catch (CryptoError) { return null; }
    }
}
