// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using System.Text;

namespace Sukrara.Core;

/// <summary>What a pump says about one bolus beyond a treatment's units (docs/53 §4.3 "Boluses stay treatments"): a hub
/// row keyed by its <paramref name="Record"/> (<see cref="PumpRecord.Id"/>), so a bolus she gave keeps its marks beside
/// its
/// <paramref name="Treatment"/> (delivered of programmed, the extended part, how it ended) and a bolus the pump can't
/// say she gave (CareLink's <c>UNDETERMINED</c>) is drawn as <paramref name="Unconfirmed"/> without ever being a
/// treatment (null
/// <paramref name="Treatment"/>: never stored as one, never given to an alert).</summary>
/// <param name="Treatment">The read-only treatment it is (a bolus she gave), null = none (the pump's unconfirmed
/// bolus). </param>
/// <param name="Unconfirmed">Neither delivered nor known not to be: never shown as delivered.</param>
public sealed record PumpBolusDetail(
    string Record, long T, string? Treatment = null, double? Delivered = null, double? Programmed = null,
    double? ExtUnits = null, int? ExtMinutes = null, BolusEnd? Ended = null, bool Unconfirmed = false);

/// <summary>A pump record's id as stored and synced: hashed with its source, never the pump's own id (or a
/// serial).</summary>
public static class PumpRecord
{
    /// <summary>Lowercase hex of the first 16 bytes of SHA-256(<c>&lt;source&gt;:&lt;record&gt;</c>).</summary>
    public static string Id(string source, string record) =>
        Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes($"{source}:{record}")).AsSpan(0, 16));
}
