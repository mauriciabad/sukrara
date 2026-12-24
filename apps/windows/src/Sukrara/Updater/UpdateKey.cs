// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using NSec.Cryptography;

namespace Sukrara.Desktop;

/// <summary>Whether an update is Sukrara's: its Ed25519 signature, of the same kind as the Mac's and made with the same tool
/// (Sparkle's <c>sign_update</c>). A checksum in the feed would prove nothing: whoever changes the feed changes it too. The
/// private key never leaves the release computer, so neither the website nor GitHub can make an update alone.</summary>
static class UpdateKey
{
    /// <summary>The key's public half, as Sparkle's <c>generate_keys</c> prints it; null = it hasn't been made yet, and this
    /// version has no updater. Only the owner makes it (docs/66-windows-distribution.md).</summary>
    public static string? Public => null;

    /// <summary>An Ed25519 signature's length.</summary>
    public const int SignatureSize = 64;

    /// <summary>Whether <paramref name="signature"/> is the one <paramref name="key"/>'s owner made of all of
    /// <paramref name="data"/>.</summary>
    public static bool Signed(byte[] key, byte[] data, byte[] signature) =>
        PublicKey.TryImport(SignatureAlgorithm.Ed25519, key, KeyBlobFormat.RawPublicKey, out var known)
        && SignatureAlgorithm.Ed25519.Verify(known!, data, signature);
}
