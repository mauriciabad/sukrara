// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The pump of a separate account (EasyView), which can't say whose it is (<c>PumpPerson</c>), beside the
/// glucose shown now: what <i>Is this Ana's pump?</i> asks about, and what was said. Android <c>WhosePumpState</c>.
/// </summary>
/// <param name="Id">The pump source's id: one per account and person it follows.</param>
/// <param name="Follows">Whom the account follows, as it names them.</param>
/// <param name="Shown">The id of the person whose glucose shows; null = this PC can't tell (Juggluco on the network):
/// nothing is asked, and the pump stays hidden.</param>
/// <param name="ShownName">Their name, as their source says it.</param>
/// <param name="Site">The site their glucose comes from, when that is all that is known of them.</param>
/// <param name="Said">Theirs (true), someone else's (false); null = nobody said it of the person shown now.</param>
public sealed record AccountPump(
    string Id, string? Follows = null, string? Shown = null, string? ShownName = null, string? Site = null,
    bool? Said = null)
{
    /// <summary>Sukrara asks whose it is now.</summary>
    public bool Asks => Shown != null && Said == null;
}

/// <summary>Why a chosen pump doesn't show; it must never look in use (Android <c>PumpHeld</c>).</summary>
public enum PumpHeld
{
    /// <summary>Nobody has said whose pump it is, or another person's glucose shows now.</summary>
    NotSaid,
    /// <summary>Somebody said it is someone else's.</summary>
    SomeoneElses,
    /// <summary>This PC can't tell whose glucose it shows, so it can't ask.</summary>
    CantTell,
    /// <summary>It brings its own glucose, and the glucose comes from elsewhere.</summary>
    OwnGlucose,
}

/// <summary>What Settings › Source knows of the glucose and the pump now (Android <c>SourceNow</c>): the hubs' own
/// answers, never what was only chosen. The map (<see cref="Flow"/>) and the rows are made of it, so a pump that
/// doesn't show never looks as if it arrived.</summary>
public sealed record SourceNow
{
    /// <summary>Where the glucose comes from; null = nothing chosen.</summary>
    public SourceKind? Kind { get; init; }
    /// <summary>The person's name, as the source says it.</summary>
    public string? Name { get; init; }
    /// <summary>The Nightscout site's host, for its glucose alone.</summary>
    public string? Site { get; init; }
    /// <summary>The newest reading's time; null = none yet.</summary>
    public DateTimeOffset? Latest { get; init; }
    /// <summary>How the glucose comes (<see cref="GlucoseOf"/>).</summary>
    public FlowNow Glucose { get; init; } = FlowNow.Waiting;
    /// <summary>The pump in use (<c>PumpSystem.InUse</c>).</summary>
    public PumpSystem? Pump { get; init; }
    /// <summary>The pump hub's answer.</summary>
    public PumpState PumpState { get; init; } = PumpState.None;
    /// <summary>EasyView's pump; null = not signed in, or nobody picked yet.</summary>
    public AccountPump? Account { get; init; }
    /// <summary>The followed phone is connected and its own source gives nothing (sources/status.json).</summary>
    public bool OtherStopped { get; init; }
    /// <summary>Where the followed phone gets the glucose; null = it hasn't said.</summary>
    public FlowSource? OtherSource { get; init; }

    /// <summary>The pump comes with the glucose: one service brings both, so one row.</summary>
    public bool Together => Pump?.Source is { } source && source == Kind;

    /// <summary>The hub reads this pump's own source.</summary>
    bool Reads => Pump is { } pump && PumpState.Source is { } source && PumpSystem.Of(source.Id) == pump;

    /// <summary>When the pump last spoke (epoch s); null = nothing of it shows.</summary>
    public long? PumpAt => Reads ? PumpState.Status?.T : null;

    public PumpLink? PumpLink(long now) => Reads && PumpState.Status != null ? PumpState.Link(now) : null;

    /// <summary>Why the pump doesn't show; null = it does, or only its data is missing.</summary>
    public PumpHeld? Held =>
        Pump is not { } pump || Kind == null ? null
        : pump.Apart(Kind) ? PumpHeld.OwnGlucose
        : pump != PumpSystem.Medtrum ? null
        : Account switch
        {
            null => PumpHeld.NotSaid,
            { Shown: null } => PumpHeld.CantTell,
            { Said: true } => null,
            { Said: false } => PumpHeld.SomeoneElses,
            _ => PumpHeld.NotSaid,
        };

    /// <summary>The map's state at <paramref name="now"/> (epoch s).</summary>
    public FlowState Flow(long now)
    {
        var links = new Dictionary<FlowLink, FlowNow>();
        void Link(FlowLink link, FlowNow how) { if (how != FlowNow.Works) links[link] = how; }
        switch (Kind)
        {
            case null: break;
            case SourceKind.LanJuggluco: Link(FlowLink.Juggluco, Glucose); break;
            case SourceKind.Nightscout or SourceKind.LibreLinkUp or SourceKind.DexcomShare:
                Link(FlowLink.Account, Glucose);
                break;
            case SourceKind.MiniMed: Link(FlowLink.CareLink, Glucose); break;
            case SourceKind.Sukrara:
                if (OtherStopped) Link(FlowLink.OtherSource, FlowNow.Broken);
                else Link(FlowLink.Other, Glucose);
                break;
            default: throw new InvalidOperationException($"{Kind} has no way on the map");
        }
        if (Pump is { } pump && !Together && !pump.Unread && Held == null) Link(FlowLink.PumpApp, PumpNow(now));
        return new FlowState
        {
            Source = Kind is { } kind ? FlowSource.Of(kind) : null,
            Pump = FlowPump,
            Name = Name,
            PumpHeld = Held != null,
            PumpSaid = Account?.Said == true,
            OtherSource = Kind == SourceKind.Sukrara ? OtherSource : null,
            Links = links.ToValueMap(),
        };
    }

    FlowNow PumpNow(long now) =>
        PumpAt == null ? FlowNow.Waiting : PumpLink(now) == Core.PumpLink.Fresh ? FlowNow.Works : FlowNow.Broken;

    /// <summary>A pump that only comes with the glucose is drawn once it speaks, or was chosen; a site without one
    /// draws none.</summary>
    FlowPump? FlowPump => Pump switch
    {
        null => null,
        PumpSystem.Nightscout => Reads || Held != null ? Core.FlowPump.Nightscout : null,
        PumpSystem.Tandem or PumpSystem.TandemMobi => Core.FlowPump.Tandem,
        { } pump => Core.FlowPump.FromRawValue(pump.RawValue),
    };

    /// <summary>How an online source's glucose comes, by its state (sources/health.json): only <c>Works</c> may look as
    /// if data came, and nothing is broken before the first reading unless the source says so.</summary>
    public static FlowNow GlucoseOf(SourceHealth.State health, bool hasReadings) => health switch
    {
        SourceHealth.State.Connecting => FlowNow.Waiting,
        SourceHealth.State.Live or SourceHealth.State.Late or SourceHealth.State.WarmingUp =>
            hasReadings ? FlowNow.Works : FlowNow.Waiting,
        SourceHealth.State.NoNewReadings => hasReadings ? FlowNow.Broken : FlowNow.Waiting,
        _ => FlowNow.Broken,
    };
}
