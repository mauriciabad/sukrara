// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Numerics;
using System.Security.Cryptography;
using System.Text;
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>Constants and tag derivations of CGM-over-Nostr protocol v2 (contracts/protocol/PROTOCOL-v2.md). Changing
/// anything here breaks following an existing wearer (pinned by the OGS vectors).</summary>
public static class Wire
{
    // Event kinds.
    public const ushort KindLive = 21078;
    public const ushort KindAlert = 21079;
    public const ushort KindData = 30078;
    public const ushort KindWrap = 1059;
    public const ushort KindToOwner = 30500;
    public const ushort KindToFollower = 30501;
    public const ushort KindInvite = 30502;
    public const ushort KindAuth = 22242;
    public const ushort KindBleId = 21080;

    /// <summary>Version inside every content body: the sharing format's (contracts/apps/formats.json; 5 since #315's
    /// settings; 4 added the pump, docs/54 P1). Treatments and invites carry their own.</summary>
    public const int Version = 5;
    /// <summary>3: the infusion sets, #315.</summary>
    public const int TreatmentVersion = 3;
    /// <summary>The invite rumor's <c>v</c> (PROTOCOL-identity "Short invites").</summary>
    public const int InviteVersion = 3;

    /// <summary>What this app calls its device in Bluetooth's HELLO proof (PROTOCOL-v2 "BLE identity"). A wearer's phone
    /// that doesn't know the name still sends this PC everything; it only can't say which follower the link is.</summary>
    public const string Device = "windows";

    // Gift-wrap TTLs (absolute expiration = now + TTL), seconds.
    public const int TtlRequest = 7 * 86_400;
    public const int TtlHistory = 86_400;
    /// <summary>A follower's <c>version</c> notice (PROTOCOL-v2 "Version notice"): a week, sent again at most daily while
    /// it lasts.</summary>
    public const int TtlVersion = 7 * 86_400;
    public const int TtlTreatment = 30 * 86_400;
    /// <summary>A follower's <c>leave</c> (PROTOCOL-v2 "Leave"): a year on the relays, so a wearer's phone off for long
    /// still gets it.</summary>
    public const int TtlLeave = 365 * 86_400;
    /// <summary>The wearer's source status (PROTOCOL-v2 "Source status"): a week.</summary>
    public const int TtlStatus = 7 * 86_400;
    /// <summary>The wearer's pump (PROTOCOL-v2 "Pump"): a week.</summary>
    public const int TtlPump = 7 * 86_400;

    /// <summary>A follower drops an alert whose <c>at</c> is older than this (seconds).</summary>
    public const int AlertMaxAge = 600;
    /// <summary>A reading further than this in the future is refused (seconds).</summary>
    public const int FutureTolerance = 300;
    /// <summary>One rekey request per unknown epoch per this many seconds.</summary>
    public const int RekeyInterval = 300;

    /// <summary>The only default relays (measured 2026-10-17: they take new keys' events and serve gift wraps).</summary>
    public static readonly ValueList<string> DefaultRelays =
        ["wss://nos.lol", "wss://relay.primal.net", "wss://nostr.mom", "wss://relay.snort.social"];

    /// <summary>Invite link prefixes (PROTOCOL-identity "Short invites"): the web link and the app's own
    /// scheme.</summary>
    public const string InviteBase = "https://sukrara.mauri.app/join#";
    public const string InviteScheme = "sukrara:join#";

    /// <summary><c>H(x) = hex(sha256(x))[:32]</c>.</summary>
    public static string H(string text) => Hex.Encode(Sha256(text))[..32];

    /// <summary><c>gk = hex(sha256(G.pub bytes))[:8]</c>, the epoch name in tags.</summary>
    public static string Gk(string groupPublicKey) =>
        Hex.Encode(SHA256.HashData(Hex.Decode(groupPublicKey) ?? []))[..8];

    public static string RosterD(string sid) => H($"cgm2:roster:{sid}");
    public static string GlucoseC(string sid) => H($"cgm2:glucose:{sid}");
    public static string ChunkD(string sid, int hour) => H(Text.Of($"cgm2:h:{sid}:{hour}"));
    public static string TreatmentsC(string sid) => H($"cgm2:treatments:{sid}");
    public static string TreatmentD(string sid, string id) => H($"cgm2:tr:{sid}:{id}");
    public static string SettingsD(string sid) => H($"cgm2:settings:{sid}");
    public static string StatusD(string sid) => H($"cgm2:status:{sid}");
    public static string PumpD(string sid) => H($"cgm2:pump:{sid}");
    public static string BackupD(string identity) => H($"cgm2:backup:{identity}");

    /// <summary><c>int(sha256(F.pub_hex + token)) mod 10000</c>, zero-padded: what the wearer types when other devices
    /// tried the invite too.</summary>
    public static string MatchCode(string followerPublicKey, string token) => Digits(followerPublicKey + token, 4);

    /// <summary>The last <paramref name="count"/> decimal digits of SHA-256(<paramref name="text"/>) read as one
    /// number.</summary>
    internal static string Digits(string text, int count) =>
        (new BigInteger(Sha256(text), isUnsigned: true, isBigEndian: true) % BigInteger.Pow(10, count))
        .ToString(Text.Culture).PadLeft(count, '0');

    internal static byte[] Sha256(string text) => SHA256.HashData(Encoding.UTF8.GetBytes(text));
}
