// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A place's own value of a switch the panel sets for every place (schema option <c>placeOverride</c>,
/// docs/38): <c>Same</c> follows the panel's, <c>On</c> / <c>Off</c> are the place's own.</summary>
public enum PlaceOverride { Same, On, Off }

public static class PlaceOverrides
{
    extension(PlaceOverride place)
    {
        /// <summary>The place's own value; null = the panel's.</summary>
        public bool? Own => place switch
        {
            PlaceOverride.On => true,
            PlaceOverride.Off => false,
            _ => null,
        };

        public static PlaceOverride FromOwn(bool? own) => own switch
        {
            true => PlaceOverride.On,
            false => PlaceOverride.Off,
            null => PlaceOverride.Same,
        };

        /// <summary>A stored name; unknown = <c>Same</c>.</summary>
        public static PlaceOverride FromStored(string? stored) => PlaceOverride.FromRawValue(stored) ?? PlaceOverride.Same;
    }
}
