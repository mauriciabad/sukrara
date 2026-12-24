// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A source's own treatment log as its state keeps it: every entry by id, tombstones included.</summary>
public static class TreatmentEntries
{
    extension(ValueMap<string, Treatment> entries)
    {
        /// <summary>The live entries, oldest first (ties by id, so the order is stable).</summary>
        public ValueList<Treatment> Live =>
            [.. entries.Values.Where(t => !t.Del).OrderBy(t => t.T).ThenBy(t => t.Id, StringComparer.Ordinal)];
    }
}
