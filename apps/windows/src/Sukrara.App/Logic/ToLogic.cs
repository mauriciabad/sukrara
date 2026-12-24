// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What this app says to the logic (<see cref="FromLogic"/> tells how a message is written).</summary>
abstract partial record ToLogic
{
    /// <summary>What a message with a password or a key in it says of itself, wherever it is written down.</summary>
    const string Hidden = "(not shown)";

    /// <summary>The first line of a run.</summary>
    /// <param name="Data">The folder it keeps its files in.</param>
    /// <param name="Where">The time zone, an IANA name.</param>
    /// <param name="Settings"><see cref="LogicSettings"/>.</param>
    public sealed record Start(
        int V, string Data, string Language, [property: JsonPropertyName("zone")] string Where,
        ValueMap<string, JsonElement> Settings, bool Online) : ToLogic;

    /// <summary>Who was heard for the ring <paramref name="Id"/>, in answer to its question.</summary>
    /// <param name="Why">For <c>nobody</c>.</param>
    public sealed record Rang(int Q, string Id, HeardBy Heard, Unheard? Why) : ToLogic;

    /// <summary>The Bluetooth way to a phone: <c>open</c> and <c>closed</c>, with <paramref name="Phone"/>, or why there is
    /// none (<see cref="NearbyState"/>).</summary>
    /// <param name="Phone">Its address of now: it names a connection, nobody.</param>
    /// <param name="Mtu">Of one that opened: the ATT MTU.</param>
    public sealed record Nearby(string State, string? Phone, int? Mtu) : ToLogic;

    /// <summary>A frame of <paramref name="Phone"/>'s.</summary>
    public sealed record Frame(string Phone, [property: JsonPropertyName("frame")] byte[] Bytes) : ToLogic;

    /// <summary>The oldest <see cref="FromLogic.Send"/> not answered yet reached the phone, or didn't. After <c>closed</c>
    /// none is answered.</summary>
    public sealed record Wrote(string Phone, bool Ok) : ToLogic;

    /// <summary>A question of the logic's that this version doesn't know.</summary>
    public sealed record Failed(int Q, string Why) : ToLogic;

    /// <summary>A message with an answer. <see cref="Q"/> is given to it as it leaves.</summary>
    public abstract record Ask : ToLogic
    {
        [JsonPropertyOrder(-1)]
        public int Q { get; init; }
    }

    // MARK: Windows

    /// <summary>The person quits: 2 s to save, and it ends.</summary>
    public sealed record Quit : Ask;
    /// <summary>Windows ends the session: the same in 1 s.</summary>
    public sealed record Ends : Ask;
    /// <summary>The PC goes to sleep: answered when saved, 1 s at most. It holds nothing back, for the PC may stay
    /// awake.</summary>
    public sealed record Sleeps : Ask;
    /// <param name="Slept">Only in a test, where no time passes: for how long (s). Else the logic knows.</param>
    public sealed record Awake(bool Online, long? Slept = null) : Ask;
    /// <summary>The clock was set.</summary>
    public sealed record Clock : Ask;
    /// <summary>The PC is in another time zone (an IANA name).</summary>
    public sealed record Zone(string Id) : Ask;
    /// <param name="Another">Another network, or back after none.</param>
    public sealed record Network(bool Online, [property: JsonPropertyName("again")] bool Another) : Ask;
    /// <summary>The settings that changed (<see cref="LogicSettings"/>).</summary>
    public sealed record Set(ValueMap<string, JsonElement> Settings) : Ask;
    /// <summary>A person opened the panel or the window: a ring nobody heard isn't tried again.</summary>
    public sealed record Opened : Ask;

    // MARK: the alerts

    public sealed record Mute(AlertSide Side, int Minutes) : Ask;
    public sealed record Unmute(AlertSide Side) : Ask;
    public sealed record RemindLess(AlertSide Side) : Ask;
    public sealed record RemindAsUsual(AlertSide Side) : Ask;
    /// <param name="Until">null = until turned off.</param>
    public sealed record MuteAll(long? Until) : Ask;
    public sealed record UnmuteAll : Ask;
    /// <summary>The notification in <paramref name="Slot"/> was dismissed or clicked: it stays away until its next
    /// ring.</summary>
    public sealed record Seen(string Slot, string Id) : Ask;

    // MARK: treatments, pump, history

    /// <summary>A new entry, a changed one or a deleted one; <c>ok</c> = it is in the log on the disk.</summary>
    public sealed record Log(Treatment Entry) : Ask;
    /// <summary>The answer to <i>Is this Ana's pump?</i>.</summary>
    public sealed record PumpIs(AccountPump Asked, bool Same) : Ask;
    /// <summary>Every stored reading from then on: <see cref="LogicAnswer.Stored"/>.</summary>
    public sealed record Stored(long Since) : Ask;
    /// <summary><see cref="LogicAnswer.Report"/>.</summary>
    public sealed record Report : Ask;

    // MARK: the source

    /// <param name="Person"><c>yours</c> / <c>theirs</c>.</param>
    /// <param name="Same">Still the same person: the history stays.</param>
    public sealed record Choose(string Person, SourceKind Kind, bool Same) : Ask;
    /// <summary>Not done, it says <c>refused</c>, <c>offline</c>, <c>unreachable</c>, <c>terms</c>, <c>rateLimited</c>,
    /// <c>noOne</c> (nobody shares with this account), <c>stopped</c> or <c>maintenance</c>.</summary>
    /// <param name="Account">null, like the two after it: signed in on the source's own page.</param>
    /// <param name="RedirectedTo">The address that page ended at (<see cref="SignInPage"/>); null = by account.</param>
    public sealed record SignIn(
        SourceKind Kind, string? Account, string? Password, string? Region, string? RedirectedTo = null) : Ask
    {
        public override string ToString() => Hidden;
    }
    /// <summary>For a source one signs in to on its own web page: its address,
    /// <see cref="LogicAnswer.SignInPage"/>.</summary>
    public sealed record SignInPage(SourceKind Kind) : Ask;
    public sealed record SignOut(SourceKind Kind) : Ask;
    /// <summary>Asks the source again now.</summary>
    public sealed record Retry(SourceKind Kind) : Ask;
    /// <summary>Whom of the account.</summary>
    public sealed record Patient(SourceKind Kind, string Id) : Ask;
    /// <summary>The Nightscout site.</summary>
    /// <param name="Token">null = none.</param>
    /// <param name="Treatments">Both ways; false = only read.</param>
    public sealed record Site(string Url, string? Token, bool Treatments) : Ask
    {
        public override string ToString() => Hidden;
    }

    // MARK: following

    /// <summary>What an invite is: <see cref="LogicAnswer.Invite"/>.</summary>
    public sealed record Invite(string Link) : Ask
    {
        public override string ToString() => Hidden;
    }
    /// <summary>Follows whoever sent the invite, as <paramref name="Name"/>.</summary>
    public sealed record Join(string Name, JsonElement? Avatar) : Ask;
    /// <param name="Keep">What was received stays as that person's kept history.</param>
    public sealed record Leave(bool Keep) : Ask;
    /// <summary>How this PC appears to the wearer.</summary>
    public sealed record Profile(string Name, JsonElement? Avatar) : Ask;
}

/// <summary>Who was heard when an alert rang.</summary>
enum HeardBy
{
    /// <summary>Sukrara's own sound.</summary>
    Sukrara,
    /// <summary>Windows' sound with the notification, also one that <i>Do not disturb</i> holds back until it is over: the
    /// person wants it so, and nothing is to ring again for that.</summary>
    Windows,
    Nobody,
}

/// <summary>Why nobody was.</summary>
enum Unheard
{
    [Raw("notifications_off")] NotificationsOff,
    /// <summary>No speakers or headphones.</summary>
    [Raw("no_device")] NoDevice,
    /// <summary>The PC's sound is off, or Sukrara's in Windows' settings.</summary>
    Muted,
    Error,
}
