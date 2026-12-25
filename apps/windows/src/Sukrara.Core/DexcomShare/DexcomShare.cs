// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Where a Dexcom Share account lives (contracts/sources/dexcomshare/regions.json), for the sign-in's choice. What each
/// one's server is asked is the logic's.</summary>
public static class DexcomShare
{
    /// <summary>By the country its owner said they live in.</summary>
    public enum Region { Us, Jp, Ous }

    extension(Region region)
    {
        /// <summary>The one offered first, from this PC's own country (an ISO code; null = unknown).</summary>
        public static Region Of(string? country) => country?.ToUpperInvariant() switch
        {
            "US" or "PR" or "GU" or "VI" or "AS" or "MP" => Region.Us,
            "JP" => Region.Jp,
            _ => Region.Ous,
        };
    }
}
