// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>How far a treatment this PC wrote has got (PROTOCOL-v2 "Treatments": sending → sent → accepted).</summary>
public enum TreatmentDelivery
{
    /// <summary>Signed and handed to the relays / the phone; no relay confirmed it yet.</summary>
    Sending,
    /// <summary>A relay stored it (<c>OK true</c>).</summary>
    Sent,
    /// <summary>The wearer's phone merged it (its echo arrived with the same or a newer version).</summary>
    Accepted,
    /// <summary>Nobody took it; it can be sent again. Here the logic says so (docs/67 <c>treatments</c>), on the Mac the
    /// window by itself.</summary>
    Failed,
}

/// <summary>The followed wearer's treatments as this PC stores them (<c>treatments.json</c>, format <c>v</c> 1): each
/// entry with the key that created it (writer scope) and, for entries written here, their delivery.</summary>
/// <param name="Entries">By treatment id (tombstones included).</param>
public sealed record FollowedTreatments(
    int V = FollowedTreatments.FormatVersion, ValueMap<string, FollowedTreatments.Entry>? Entries = null)
{
    public const int FormatVersion = 1;

    /// <param name="Creator">The public key that created this id (only the creator may change it, the wearer always).
    /// </param>
    /// <param name="Delivery">Only for entries this PC wrote.</param>
    /// <param name="SentEventId">The event id of the last version this PC sent (matches a relay's <c>OK</c>).</param>
    public sealed record Entry(
        Treatment Treatment, string Creator, TreatmentDelivery? Delivery = null, string? SentEventId = null);

    public ValueMap<string, Entry> Entries { get; init; } = Entries ?? ValueMap<string, Entry>.Empty;

    /// <summary>The entries as the shared treatment log (merge rules, live entries) for the card and the
    /// windows.</summary>
    public TreatmentLog Log => new(Entries.Values.Select(e => e.Treatment));

    /// <summary>Entries this PC wrote that no relay has confirmed yet (shown before "Stop following").</summary>
    public int UnsentCount => Entries.Values.Count(e => e.Delivery == TreatmentDelivery.Sending);
}

/// <summary>The wearer's current sensor as their phone last reported it (Unix seconds).</summary>
public sealed record WearerSensor(int Start, int End, int WarmupEnd);

/// <summary>The newest settings the wearer's phone mirrored to followers (PROTOCOL-v2 "Settings"): <c>U</c> and the raw
/// payload.</summary>
public sealed record MirroredSettings(int U, string Json);
