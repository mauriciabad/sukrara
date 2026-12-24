// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

// The logic's states: each is sent once before `ready` and again whole whenever it changes. Only `readings` adds.
abstract partial record FromLogic
{
    /// <summary>The newest reading and what is said of its source.</summary>
    /// <param name="Whose"><c>yours</c> / <c>theirs</c>.</param>
    /// <param name="Name">Their name, as the source says it.</param>
    /// <param name="Stale">The age (s) the reading turns old at; null = 5 min.</param>
    /// <param name="Start">When monitoring began.</param>
    /// <param name="Answered">The source's last answer in this run.</param>
    /// <param name="Awaits">A source is set up that should bring readings.</param>
    /// <param name="OwnLog">This PC keeps the treatment log itself.</param>
    /// <param name="PumpArrows">The readings bring a pump's own arrow (#289).</param>
    public sealed record Glucose(
        LogicReading? Reading, string? Whose, string? Name, double? Stale, long? Start, long? Answered, bool Awaits,
        bool OwnLog, bool SomeoneElse, bool PumpArrows) : FromLogic;

    /// <summary>Why there is no value, as facts: <see cref="LogicWhy"/> makes the reason of them.</summary>
    /// <param name="State">How the source is doing (contracts/sources/health.json), or the link (<see cref="Link"/>);
    /// <c>live</c> = there is nothing to say.</param>
    /// <param name="Problem">What is wrong with it, when more is known.</param>
    /// <param name="ClockBehind">Minutes this PC's clock is behind the readings.</param>
    /// <param name="Update">Whose Sukrara must update to go on: <c>this</c> or <c>wearer</c>.</param>
    /// <param name="Theirs">Which side of the followed person is quiet: <c>phone</c>, or their source
    /// (contracts/sources/status.json).</param>
    public sealed record Why(
        string State, string? Problem, long? Since, long? Until, int? ClockBehind, string? Update,
        [property: JsonPropertyName("wearer")] string? Theirs)
        : FromLogic;

    /// <summary>More of the history, oldest first. <paramref name="History"/>: another number = what came before no longer
    /// holds.</summary>
    public sealed record Readings(int History, ValueList<LogicRow> List) : FromLogic;

    /// <summary>The sensor; all null = none is known.</summary>
    /// <param name="Kind">Its family (contracts/sources/status.json <c>sensors</c>).</param>
    /// <param name="Says">Its end is said by who reads it (<c>holds</c>), or the source must be <c>asked</c>.</param>
    /// <param name="Ended">When its source said that it had ended.</param>
    /// <param name="Manual">The person typed its start.</param>
    public sealed record Sensor(
        string? Kind, string? Id, long? Start, long? End, long? WarmUntil, string? Says, long? Ended, bool Manual)
        : FromLogic;

    /// <summary><see cref="PumpState"/>, its members the message's own fields.</summary>
    public sealed record Pump(PumpState State) : FromLogic;

    /// <summary><see cref="TreatmentsNow"/>, its members the message's own fields.</summary>
    public sealed record Treatments(TreatmentsNow Log) : FromLogic;

    /// <summary>The alerts as they are.</summary>
    /// <param name="Active">The alerts whose condition holds now.</param>
    /// <param name="MuteAllUntil">0 = off, null = until turned off.</param>
    /// <param name="Lifted">By side: when <i>Alert me anyway</i> ended its quiet.</param>
    /// <param name="Rules">The settings in force, contracts/alerts/SPEC.md §3's JSON.</param>
    public sealed record Alerts(
        ValueMap<AlertGroup, LogicActive> Active, ValueList<LogicQuiet> Quiets, long? MuteAllUntil,
        ValueMap<AlertSide, long> Lifted, long? NightUntil, bool Mirroring, JsonElement Rules) : FromLogic;

    /// <summary>Whom this PC follows.</summary>
    /// <param name="State"><c>notFollowing</c>, <c>joining</c>, <c>requested</c>, <c>following</c>, <c>declined</c>,
    /// <c>inviteUsed</c>, <c>inviteExpired</c>, <c>revoked</c>, <c>broken</c>.</param>
    /// <param name="Code">While <c>requested</c>: the code the wearer may ask for.</param>
    /// <param name="Pairing">While <c>requested</c> nearby: the comparison.</param>
    /// <param name="Problem">While <c>broken</c>: why.</param>
    /// <param name="Site">The online source <paramref name="Path"/> is about; null = the followed phone.</param>
    /// <param name="Held">This PC holds readings or treatments received through the link; null = not known.</param>
    public sealed record Link(
        string State, string? Code, LinkState.PairingCheck? Pairing, LinkProblem? Problem, string? Name, LogicProfile? Me,
        bool CanWrite, LinkPath? Path, string? Site, bool? Held, long? HeldSince, bool KeysUnreadable) : FromLogic;

    /// <summary>The settings the followed phone shares, as <see cref="LogicSettings"/> writes them; null = none have
    /// arrived.</summary>
    public sealed record Wearer(ValueMap<string, JsonElement>? Settings) : FromLogic;

    /// <summary>Whose glucose and where from (<paramref name="Chosen"/>; null = not answered), and every source's account.
    ///</summary>
    public sealed record Sources(LogicChosen? Chosen, ValueList<LogicSource> List) : FromLogic;

    /// <summary>What the map of the glucose's way needs beside the other states (contracts/sources/flow.json).</summary>
    /// <param name="Name">The person's name.</param>
    /// <param name="Site">The Nightscout site's host.</param>
    /// <param name="Links">The pieces of the way that don't simply work.</param>
    /// <param name="OtherSource">Where the followed phone gets the glucose.</param>
    /// <param name="Account">The pump of an account of its own, which can't say whose it is.</param>
    public sealed record Flow(
        string? Name, string? Site, ValueMap<FlowLink, FlowNow> Links, FlowSource? OtherSource, AccountPump? Account)
        : FromLogic;

    /// <summary>When <i>No data</i> would ring if nothing new came; null = never.</summary>
    public sealed record Plan(long? NoData) : FromLogic;
}

/// <summary>A reading of the history, written <c>[t, mgdl, rate, band]</c>.</summary>
readonly record struct LogicRow(long T, int Mgdl, double? Rate, int? Band);

sealed record LogicActive(AlertKind Kind, long? FiredAt, int N);

/// <summary>An alert or a side that is quiet, or repeats less.</summary>
/// <param name="Kind">The alert it quiets, and no other of its side.</param>
/// <param name="On">Its condition holds now.</param>
/// <param name="Reason">null = it only repeats less.</param>
/// <param name="Relax">Minutes between repeats after <i>Repeat less</i>; 0 = as set.</param>
sealed record LogicQuiet(AlertKind Kind, bool On, LogicReason? Reason, int Relax, bool CanRelax);

/// <summary>Why it is quiet: <paramref name="What"/> = <c>treatment</c> (<paramref name="Kind"/> at <paramref name="At"/>,
/// until <paramref name="Until"/>), <c>muted</c> (<paramref name="Until"/>), <c>falling_back</c> or <c>rising_back</c> (in
/// range within <paramref name="Minutes"/>; null = not known).</summary>
sealed record LogicReason(string What, TreatmentKind? Kind, long? At, long? Until, int? Minutes);

/// <summary>Whose glucose (<paramref name="Person"/>: <c>yours</c> / <c>theirs</c>) and where from.</summary>
sealed record LogicChosen(string Person, SourceKind Kind);

/// <summary>A source as it is set up.</summary>
/// <param name="Account">As shown to the person, never a password.</param>
/// <param name="State">How it is doing (contracts/sources/health.json); null = not set up.</param>
/// <param name="People">Whom the account can show, to choose from.</param>
/// <param name="Last">Its newest reading.</param>
sealed record LogicSource(SourceKind Kind, string? Account, string? State, ValueList<LogicPerson> People, long? Last);

sealed record LogicPerson(string Id, string Name);

/// <summary>A name and a picture (contracts/protocol/identity/profile-v1.json).</summary>
sealed record LogicProfile(string Name, JsonElement? Avatar)
{
    public static LogicProfile Of(Profile p) => new(p.Name, p.Avatar?.Object);

    public Profile Profile => new(Name, Sukrara.Share.Avatar.FromWire(Avatar));
}
