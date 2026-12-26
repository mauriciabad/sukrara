// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Share;

/// <summary>Alert body (kind 21079): an alert of the wearer's phone, for whoever follows it (PROTOCOL-v2
/// "Alerts").</summary>
/// <param name="Id">The firing's id; a clear repeats it.</param>
/// <param name="Kind">The alert kind's stored name ("very_low").</param>
/// <param name="Fires">State <c>fire</c>: it rings.</param>
/// <param name="At">When, epoch s.</param>
/// <param name="T">When the reading was taken, epoch s.</param>
/// <param name="Sgv">The reading, mg/dL.</param>
/// <param name="Rate">Its trend, mg/dL per minute.</param>
/// <param name="Threshold">The alert level that matched.</param>
/// <param name="Count">1 for the first firing of the episode, 2… for the next ones.</param>
/// <param name="Treatments">Answering treatments logged in the episode: 0, 1, or 2 for two or more.</param>
public sealed record AlertPayload(
    string Id, string Kind, bool Fires, int At, int? T = null, int? Sgv = null, double? Rate = null,
    double? Threshold = null, int Count = 1, int Treatments = 0)
{
    /// <summary>#39: the escalated very low <c>Id</c> was answered on the wearer's phone (state
    /// <c>answered</c>).</summary>
    public bool Answered { get; init; }
    /// <summary>State <c>show</c>: the firing is on screen again without sound (#195, a reading back in range for a moment
    /// or a milder kind of its side).</summary>
    public bool Shows { get; init; }
    /// <summary>#39 (<c>fire</c> of very low): nobody answered it on the wearer's phone for this many minutes; null = not
    /// escalated.</summary>
    public int? Esc { get; init; }
}
