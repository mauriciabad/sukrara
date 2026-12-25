// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using NSec.Cryptography;

namespace Sukrara.Desktop;

/// <summary>Whether an update is Sukrara's: its Ed25519 signature, of the same kind as the Mac's and made with the same tool
/// (Sparkle's <c>sign_update</c>). A checksum in the feed would prove nothing: whoever changes the feed changes it too. The
/// private key never leaves the release computer. That computer signs what GitHub built from the release commit, so an update
/// needs both: whoever has only the website or only the key makes none, and what a release's own run on GitHub built is
/// trusted.</summary>
static class UpdateKey
{
    /// <summary>The key's public half, as Sparkle's <c>generate_keys</c> prints it; null = this version has no updater. Made
    /// on the owner's Mac on 2026-12-25 (keychain account <c>sukrara-windows</c>), where the other half stays
    /// (docs/66-windows-distribution.md).</summary>
    public static string? Public => "P8C0f/IkSEYiYvmcora0943TP4k8IyHCan6FjbD/CGk=";

    /// <summary>An Ed25519 signature's length.</summary>
    public const int SignatureSize = 64;

    /// <summary>Whether <paramref name="signature"/> is the one <paramref name="key"/>'s owner made of all of
    /// <paramref name="data"/>.</summary>
    public static bool Signed(byte[] key, byte[] data, byte[] signature) =>
        PublicKey.TryImport(SignatureAlgorithm.Ed25519, key, KeyBlobFormat.RawPublicKey, out var known)
        && SignatureAlgorithm.Ed25519.Verify(known!, data, signature);
}
