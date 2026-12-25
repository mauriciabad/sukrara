// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Whose word it is (contracts/pump/words.json; Android <c>PumpWords</c>): the connected pump's own name for its
/// auto mode and for its mode with less insulin. A title is the same for everybody, in the glossary's words; never another
/// pump's.</summary>
enum PumpWords { MiniMed, Omnipod, Tandem, Plain }

static class PumpWordsOf
{
    static readonly ValueMap<FloorKind, OverrideKind> statusOf = new[]
    {
        (FloorKind.Stopped, OverrideKind.Stopped), (FloorKind.Paused, OverrideKind.Paused),
        (FloorKind.Limited, OverrideKind.Limited), (FloorKind.Manual, OverrideKind.Manual),
        (FloorKind.Less, OverrideKind.Less), (FloorKind.More, OverrideKind.More), (FloorKind.Sleep, OverrideKind.Sleep),
    }.ToValueMap(p => p.Item1, p => p.Item2);

    /// <summary>What a source sends, where its table says less than its capabilities allow.</summary>
    static readonly ValueMap<string, ValueSet<OverrideKind>> table = new Dictionary<string, ValueSet<OverrideKind>>
    {
        ["minimed"] = [OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less],
        ["omnipod5"] = [OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less],
    }.ToValueMap();

    extension(PumpWords words)
    {
        /// <summary>The model id, or what its family's ids start with.</summary>
        string? Model => words switch
        {
            PumpWords.MiniMed => "minimed_780g",
            PumpWords.Omnipod => "omnipod_5",
            PumpWords.Tandem => "tandem",
            _ => null,
        };

        public static PumpWords Of(string? model)
        {
            foreach (var w in PumpWords.AllCases)
                if (w.Model is { } family && model?.StartsWith(family, StringComparison.Ordinal) == true) return w;
            return PumpWords.Plain;
        }

        /// <summary>Its auto mode, as a sentence starts with it.</summary>
        public string Auto => words switch
        {
            PumpWords.MiniMed => L10n.T("SmartGuard"),
            PumpWords.Omnipod => L10n.T("Automated Mode"),
            PumpWords.Tandem => L10n.T("Control-IQ"),
            _ => L10n.T("Auto mode"),
        };

        /// <summary>Its mode with less insulin; null = the plain row.</summary>
        public string? Less => words switch
        {
            PumpWords.MiniMed => L10n.T("Temp Target"),
            PumpWords.Omnipod => L10n.T("Activity"),
            PumpWords.Tandem => L10n.T("Exercise"),
            _ => null,
        };

        /// <summary>A status's name and what it means.</summary>
        public (string Title, string Detail) Status(OverrideKind kind) => kind switch
        {
            OverrideKind.Stopped => (L10n.T("Insulin stopped"), L10n.T("Something failed, such as a blockage")),
            OverrideKind.Paused => (L10n.T("Insulin suspended"), L10n.T("You told the pump to stop")),
            OverrideKind.Limited =>
                (L10n.T("Auto mode limited"), L10n.F($"{words.Auto} is on but can't adjust to your glucose")),
            OverrideKind.Manual => (L10n.T("Manual mode"), L10n.F($"{words.Auto} is off: you set the basal")),
            OverrideKind.Less => words.Less is { } less
                ? (less, L10n.T("A higher glucose goal for a while, as for exercise"))
                : (L10n.T("Less insulin"), L10n.T("Such as Exercise, Activity or Temp Target")),
            OverrideKind.Bolus => (L10n.T("Bolus in progress"), L10n.T("How much has gone in so far")),
            OverrideKind.Extended => (L10n.T("Extended bolus"), L10n.T("How much is still to go in")),
            OverrideKind.More => (L10n.T("More insulin"), L10n.T("Such as Eating Soon on AAPS")),
            _ => (L10n.T("Sleep mode"), L10n.T("For the night, as on Tandem pumps")),
        };

        /// <summary>The same on the pump status line, with <i>Basal at 0</i>, the line's alone.</summary>
        public (string Title, string Detail) Line(FloorKind kind) => statusOf.TryGetValue(kind, out var status)
            ? words.Status(status)
            : (L10n.T("Basal at 0"), L10n.F($"{words.Auto} gives no basal for a while. It's normal"));

        /// <summary>The statuses <paramref name="source"/> can send beside the glucose: what its table says, else any its
        /// capabilities allow.</summary>
        public static ValueSet<OverrideKind> Sends(PumpSourceInfo source)
        {
            var all = table.GetValueOrDefault(source.Id) ?? PumpLook.StatusOptions.ToValueSet();
            return source.Caps.LiveBolus
                ? all : all.Where(k => k is not (OverrideKind.Bolus or OverrideKind.Extended)).ToValueSet();
        }

        /// <summary>The line's it can send: those, and <i>Basal at 0</i>, which Sukrara sees in its doses.</summary>
        public static ValueSet<FloorKind> OnLine(PumpSourceInfo source)
        {
            var sent = PumpWords.Sends(source);
            return [.. statusOf.Where(p => sent.Contains(p.Value)).Select(p => p.Key), FloorKind.Holding];
        }

        /// <summary>"Your MiniMed 780G doesn't send these".</summary>
        public static string NotSent(string? name) => name is { } n
            ? L10n.F($"Your {n} doesn't send these") : L10n.T("Your pump doesn't send these");
    }
}
