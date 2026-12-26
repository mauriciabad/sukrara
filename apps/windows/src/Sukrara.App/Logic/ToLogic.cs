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

    /// <summary>The PC sounds again: nothing in its settings keeps a ring silent any more, and what nobody heard is due.</summary>
    public sealed record Audible : ToLogic;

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
    /// <param name="History">Whose log it is for, as in <see cref="Choose"/>: another's by then = <c>changed</c>, and it
    /// isn't in it.</param>
    public sealed record Log(Treatment Entry, int? History) : Ask;
    /// <summary>The answer to <i>Is this Ana's pump?</i>.</summary>
    public sealed record PumpIs(AccountPump Asked, bool Same) : Ask;
    /// <summary>The stored readings from then on, a piece of them: <see cref="LogicAnswer.Stored"/>.</summary>
    public sealed record Stored(long Since, int? History) : Ask;

    // MARK: the source

    // A question that somebody answers has `History`: the number of the last `readings` taken when they answered, null before
    // the first. Another one by now, and the logic changes nothing (`changed`).

    /// <param name="Person"><c>yours</c> / <c>theirs</c>.</param>
    /// <param name="Same">The same person: the history goes on. False = someone else; null = nobody was asked.</param>
    public sealed record Choose(string Person, SourceKind Kind, bool? Same, int? History = null) : Ask;
    /// <summary>Not done, it says why by <see cref="SourceRefusal"/>'s names.</summary>
    /// <param name="Account">null, like the two after it: signed in on the source's own page.</param>
    /// <param name="RedirectedTo">The address that page ended at (<see cref="SignInPage"/>); null = by account.</param>
    public sealed record SignIn(
        AccountKind Kind, string? Account, string? Password, string? Region, string? RedirectedTo = null) : Ask
    {
        public override string ToString() => Hidden;
    }
    /// <summary>Takes back a <see cref="SignIn"/> on its way, also one just done: the account is as it was before it. The one on
    /// its way is answered <c>cancelled</c>.</summary>
    public sealed record CancelSignIn(AccountKind Kind) : Ask;
    /// <summary>For a source one signs in to on its own web page: its address,
    /// <see cref="LogicAnswer.SignInPage"/>.</summary>
    /// <param name="Region">Where the account lives, by the service's own name.</param>
    public sealed record SignInPage(AccountKind Kind, string? Region) : Ask;
    public sealed record SignOut(AccountKind Kind) : Ask;
    /// <summary>Asks the source again now, and whom the account follows.</summary>
    public sealed record Retry(AccountKind Kind) : Ask;
    /// <summary>Whom to read: one of the account's, or the one that waits (<see cref="LogicSource.Waits"/>).</summary>
    /// <param name="Id">null = the one that waits is forgotten.</param>
    /// <param name="Same">The same person as before; null = nobody was asked.</param>
    public sealed record Patient(AccountKind Kind, string? Id, bool? Same, int? History = null) : Ask;
    /// <summary>Where a source is read: a Nightscout site, or a phone with Juggluco on this network.</summary>
    /// <param name="Token">null = the one it has stays; empty = none from now on.</param>
    /// <param name="Treatments">Both ways; false = only read.</param>
    /// <param name="Same">As in <see cref="Patient"/>: the site moved, or it is someone else's.</param>
    public sealed record Site(
        AccountKind Kind, string Url, string? Token, bool Treatments, bool? Same, int? History = null) : Ask
    {
        public override string ToString() => Hidden;
    }

    /// <summary>Looks once for the phones of a source on this PC's network (<see cref="LogicSource.Found"/>); <c>ok</c> = it has
    /// looked everywhere.</summary>
    public sealed record Look(AccountKind Kind) : Ask;
    /// <summary><i>Bring back your history</i>, and <i>Stop</i>.</summary>
    public sealed record BringBack(AccountKind Kind, bool On) : Ask;
    /// <summary>Deletes the kept history <paramref name="Id"/> (<see cref="LogicKept"/>).</summary>
    public sealed record DeleteKept(string Id) : Ask;

    // MARK: following

    /// <summary>What an invite is: <see cref="LogicAnswer.Invite"/>. It only reads: nobody hears of it. Not found out, it says
    /// <c>notAnInvite</c>, <c>notFound</c>, <c>expired</c>, <c>used</c>, <c>mismatch</c>, <c>offline</c>, <c>following</c>,
    /// <c>updateThis</c>, <c>updateWearer</c> or <c>cancelled</c>.</summary>
    public sealed record Invite(string Link) : Ask
    {
        public override string ToString() => Hidden;
    }
    /// <summary>Asks whoever sent the last <see cref="Invite"/> answered to be followed, as <paramref name="Name"/>. Done =
    /// asked. Else what <see cref="Invite"/> says, <c>noInvite</c>, <c>key</c> (it couldn't be stored) or <c>whose</c>. A source in
    /// use goes on until <see cref="FromLogic.Link"/> says <c>following</c>.</summary>
    /// <param name="Same">They are the person whose history is here: it goes on. False = someone else: it goes at the change of
    /// the source, never before. null = nobody was asked.</param>
    public sealed record Join(string Name, JsonElement? Avatar, bool? Same, int? History = null) : Ask;
    /// <summary>Takes back what <see cref="Invite"/>, <see cref="Join"/> or <see cref="JoinNearby"/> began, also while the
    /// wearer hasn't answered, and forgets one that ended before anybody was followed. What the PC reads goes on.</summary>
    public sealed record CancelJoin : Ask;
    /// <summary>Whether to look for phones nearby that offer to be followed (<see cref="FromLogic.Offers"/>): while the page
    /// that shows them is on screen.</summary>
    public sealed record SearchNearby(bool On) : Ask;
    /// <summary>Asks the phone of <see cref="LogicOffer"/> <paramref name="Id"/> to be followed; the code to compare comes in
    /// <see cref="FromLogic.Link"/>. Not done, it says what <see cref="Join"/> does.</summary>
    /// <param name="Same">As in <see cref="Join"/>.</param>
    public sealed record JoinNearby(
        string Id, string Name, JsonElement? Avatar, bool? Same, int? History = null) : Ask;
    /// <summary>What the person said of the two codes. <paramref name="Code"/>: the one they saw here; another by now isn't
    /// confirmed (<c>changed</c>). Not the <paramref name="Same"/> = the join ends, and nothing is shared.</summary>
    public sealed record SameCode(string Code, bool Same) : Ask;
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
