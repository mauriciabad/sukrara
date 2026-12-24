// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Buffers;
using System.Buffers.Text;

namespace Sukrara.Share;

/// <summary>Lowercase hex, one of the two byte encodings on the wire.</summary>
public static class Hex
{
    public static string Encode(ReadOnlySpan<byte> bytes) => Convert.ToHexStringLower(bytes);

    /// <summary>Null unless <paramref name="text"/> is an even number of hex digits.</summary>
    public static byte[]? Decode(string text)
    {
        var bytes = new byte[text.Length / 2];
        return Convert.FromHexString(text, bytes, out _, out _) == OperationStatus.Done ? bytes : null;
    }

    /// <summary>A 32-byte key in lowercase hex.</summary>
    public static bool IsKey(string text) => text.Length == 64 && text.All(char.IsAsciiHexDigitLower);
}

/// <summary>Unpadded base64url, the other one.</summary>
public static class Base64URL
{
    public static string Encode(ReadOnlySpan<byte> bytes) => Base64Url.EncodeToString(bytes);

    /// <summary>Null unless <paramref name="text"/> is base64url and nothing else (no spaces, no padding).</summary>
    public static byte[]? Decode(string text)
    {
        if (!text.All(IsDigit) || text.Length % 4 == 1) return null;
        var bytes = new byte[Base64Url.GetMaxDecodedLength(text.Length)];
        return Base64Url.TryDecodeFromChars(text, bytes, out var written) ? bytes[..written] : null;
    }

    internal static bool IsDigit(char c) => char.IsAsciiLetterOrDigit(c) || c is '-' or '_';
}
