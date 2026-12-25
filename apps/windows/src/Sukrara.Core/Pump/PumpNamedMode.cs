// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A mode of one of the pumps Sukrara reads, by the pump's own name (contracts/pump/words.json <c>modes</c>;
/// Android <c>PumpModes</c>). A name the person gives belongs to the <c>Kind</c> (<c>pump.modeNames</c>), so it stays
/// when another pump comes.</summary>
public enum PumpNamedMode
{
    [Raw("temp_target")] TempTarget,
    Activity,
    Exercise,
    Hypo,
    [Raw("eating_soon")] EatingSoon,
    Sleep,
}

public static class PumpNamedModes
{
    /// <summary>AAPS's modes are AAPS's, whatever pump it drives.</summary>
    const string Aaps = "aaps";

    static readonly ValueList<OverrideKind> kinds = [OverrideKind.Less, OverrideKind.More, OverrideKind.Sleep];

    extension(PumpNamedMode mode)
    {
        public OverrideKind Kind => mode switch
        {
            PumpNamedMode.EatingSoon => OverrideKind.More,
            PumpNamedMode.Sleep => OverrideKind.Sleep,
            _ => OverrideKind.Less,
        };

        /// <summary>The models (or their family's start) and sources that have it.</summary>
        public ValueList<string> On => mode switch
        {
            PumpNamedMode.TempTarget => ["minimed_780g"],
            PumpNamedMode.Activity => ["omnipod_5", Aaps],
            PumpNamedMode.Exercise or PumpNamedMode.Sleep => ["tandem"],
            _ => [Aaps],
        };

        /// <summary>The modes of the pump <paramref name="source"/> reads, a <paramref name="model"/> when it says it;
        /// empty = not known (its modes' names arrive).</summary>
        public static ValueList<PumpNamedMode> Of(PumpSourceInfo source, string? model) =>
            PumpNamedMode.ReadsAaps(source)
                ? [.. PumpNamedMode.AllCases.Where(m => m.On.Contains(Aaps))]
                : [.. PumpNamedMode.AllCases.Where(
                    m => m.On.Any(id => id != Aaps && model?.StartsWith(id, StringComparison.Ordinal) == true))];

        /// <summary><paramref name="source"/> reads AAPS: its broadcast, or a site it feeds (the Mac's
        /// <c>reads(aaps:)</c>).</summary>
        public static bool ReadsAaps(PumpSourceInfo source) => source.Id == Aaps || source.System == Aaps;

        /// <summary>The kinds a name can be given to, in the page's order.</summary>
        public static ValueList<OverrideKind> Kinds => kinds;

        /// <summary>What source <paramref name="id"/> can say is left of (words.json <c>sources[].parts</c>); every
        /// part when the table doesn't say.</summary>
        public static ValueSet<PartKind> Parts(string id) => id == "omnipod5" ? [] : PartKind.AllCases.ToValueSet();
    }
}
