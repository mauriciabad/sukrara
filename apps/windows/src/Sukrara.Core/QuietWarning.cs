// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>THE rule of the quiet-alerts warning (schema <c>alerts.quietHidden</c>; the same on Android and the Mac):
/// the system lets Sukrara's alerts through but turned some of them down (Windows: banners or sound off). The person
/// may hide the warning on purpose (another device next to them rings), for exactly what is down then. It shows again
/// when anything else goes down, and whatever comes back up leaves the hidden list, so turning it down again later (by
/// accident, say) warns again.</summary>
public static class QuietWarning
{
    /// <summary>The warning shows: something is down that the person didn't hide.</summary>
    public static bool Shown(IReadOnlySet<string> down, IReadOnlySet<string> hidden) => !down.IsSubsetOf(hidden);

    /// <summary>What stays hidden: only what is still down (stored again when it shrinks; empty once all is back up).
    /// </summary>
    public static ValueSet<string> Kept(IReadOnlySet<string> down, IReadOnlySet<string> hidden) =>
        hidden.Where(down.Contains).ToValueSet();

    /// <summary>The stored form: the parts, sorted, comma-separated ("" = nothing hidden).</summary>
    public static string Encode(IReadOnlySet<string> parts) => string.Join(",", parts.Order(StringComparer.Ordinal));

    public static ValueSet<string> Decode(string text) =>
        text.Split(',', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries).ToValueSet();
}
