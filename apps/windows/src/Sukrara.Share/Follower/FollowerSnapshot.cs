// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Share;

// What the windows read of the follower. On the Mac these are in FollowerService.swift, FollowerSession.swift
// (FollowUpdate) and NearbyCentral.swift (NearbyState); the follower itself isn't ported.

/// <summary>What the menu, panel, widget feed and follow window see of the follower (one value, replaced on every
/// change).</summary>
public sealed record FollowerSnapshot
{
    public LinkState Link { get; init; } = new LinkState.NotFollowing();
    /// <summary>The last 24 hours of readings, oldest first.</summary>
    public ValueList<Reading> Readings { get; init; } = [];
    public WearerSensor? Sensor { get; init; }
    /// <summary>Visible treatments, newest first.</summary>
    public ValueList<Treatment> Treatments { get; init; } = [];
    /// <summary>Treatments this PC wrote that no relay confirmed yet (warn before "Stop following").</summary>
    public int UnsentTreatments { get; init; }
    /// <summary>How far each treatment this PC wrote has got, by id (the Treatments window's per-entry
    /// state).</summary>
    public ValueMap<string, TreatmentDelivery> Deliveries { get; init; } = ValueMap<string, TreatmentDelivery>.Empty;
    public MirroredSettings? WearerSettings { get; init; }
    /// <summary>Files that were unreadable and moved aside.</summary>
    public ValueList<StoreIssue> StoreIssues { get; init; } = [];
    /// <summary>Null when the Bluetooth path isn't running.</summary>
    public NearbyState? Nearby { get; init; }
    /// <summary>The relays connected now; null until the pool has said (not following, or just started).</summary>
    public int? RelaysConnected { get; init; }
    /// <summary>A phone nearby offering to pair (while not following).</summary>
    public NearbyOffer? NearbyOffer { get; init; }
    /// <summary>The follower key can't be read (<see cref="Link"/> is <c>Broken</c> with the reason) and the follower
    /// keeps trying. This PC still follows the wearer: <see cref="Readings"/> are still theirs, and the app keeps
    /// alerting on them (the no-data alarm fires if it doesn't recover) instead of treating it as "not
    /// following".</summary>
    public bool KeyUnreadable { get; init; }
    /// <summary>How this PC appears to the wearer (the name and picture sent with the request and in profile
    /// updates).</summary>
    public Profile? Me { get; init; }
    /// <summary>The wearer's name and picture (from the invite, then the roster), null before any.</summary>
    public Profile? Wearer { get; init; }
    /// <summary>This PC stopped following and no relay or the wearer's phone took its <c>leave</c> yet: the wearer's name
    /// ("" when unknown), null when nothing waits (PROTOCOL-v2 "Leave").</summary>
    public string? UntoldLeave { get; init; }
    /// <summary>The wearer's identity key while a follow record exists (whose history the stores hold).</summary>
    public string? Identity { get; init; }
    /// <summary>The wearer's events are of another version (THE VERSION RULE): which app to update; null while they
    /// match.</summary>
    public FollowUpdate? Update { get; init; }
    /// <summary>The wearer's newest source status (PROTOCOL-v2 "Source status", #265); null before the first or not
    /// following.</summary>
    public WearerStatus? WearerStatus { get; init; }

    public static readonly FollowerSnapshot Empty = new();
}

/// <summary>THE VERSION RULE (docs/48 "When versions differ"): the wearer's events are of another version, so the app to
/// update is this one (theirs is newer) or the wearer's.</summary>
public enum FollowUpdate
{
    [Raw("this")] ThisApp,
    Wearer,
}

/// <summary>"Pair nearby" open on a wearer's phone in Bluetooth range. Only a name and a picture until both devices show
/// the same pairing code.</summary>
/// <param name="Commit">The wearer's commitment to its pairing nonce.</param>
/// <param name="Update">The offer is of another version (docs/48 "When versions differ"): which side updates; it can't be
/// joined.</param>
public sealed record NearbyOffer(Invite Invite, string Commit, FollowUpdate? Update = null)
{
    public string? WearerName => Profile.ShownName(Invite.Profile?.Name);
    public Avatar? WearerAvatar => Invite.Profile?.Avatar;
}

/// <summary>How the Bluetooth path is.</summary>
public abstract record NearbyState
{
    NearbyState() { }

    /// <summary>Bluetooth is off (the person can turn it on; following continues over the internet).</summary>
    public sealed record Off : NearbyState;
    /// <summary>Windows doesn't let the app use Bluetooth (Settings › Privacy &amp; security).</summary>
    public sealed record Unauthorized : NearbyState;
    public sealed record Searching : NearbyState;
    public sealed record Connected(string Phone) : NearbyState;
}
