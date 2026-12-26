// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Insulin pump › Mode names (#315; ModeNamesPage.swift): what she calls the modes of her pump, one field
/// per kind the pump has; below, greyed, the modes of the other pumps Sukrara reads, each saying which pump has it. Without a
/// pump, one list, all greyed.</summary>
static class ModeNamesPage
{
    /// <summary>The place for a mode beside the glucose is narrow: her names stay short.</summary>
    const int Longest = 16;

    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        var needs = model.PumpNeeds;
        var modes = Modes(host);
        List<SettingsSection> sections = [.. SharedSections.SettingsFrom(model), .. SharedSections.ChoosePump(model)];
        if (needs is null)
            sections.Add(new SettingsSection([.. Kinds(modes).Select(k => Own(host, k, modes))])
            {
                Id = "own",
                Footer = string.Join(" ",
                    L10n.T("Empty, it keeps the pump's name."),
                    L10n.T("Sukrara shows your name instead of the pump's."), Loop),
            });
        // a pump whose modes aren't known may have any of them: nothing is "another pump's"
        if (needs is null && modes.Count == 0) return new SettingsForm([.. sections]);
        var why = needs ?? NotHere(host);
        sections.Add(new SettingsSection(
            [.. PumpNamedMode.AllCases.Where(m => !modes.Contains(m)).Select(m => Other(m, why))])
        {
            Id = "others",
            Title = needs is null ? L10n.T("On other pumps") : null,
            Greyed = needs is null ? why : null,
            Footer = needs is null ? null : Loop,
        });
        return new SettingsForm([.. sections]);
    }

    /// <summary>With Loop and Trio there is nothing to name here.</summary>
    static string Loop => L10n.T("With Loop and Trio you already see the names you gave your presets there.");

    /// <summary>Her pump's modes; empty = no pump, or one whose modes aren't known.</summary>
    static ValueList<PumpNamedMode> Modes(SettingsHost host) =>
        host.Model.PumpState().Source is { } source ? PumpNamedMode.Of(source, host.PumpModel) : [];

    static IEnumerable<OverrideKind> Kinds(ValueList<PumpNamedMode> modes) =>
        PumpNamedMode.Kinds.Where(k => modes.Count == 0 || modes.Any(m => m.Kind == k));

    static string InWords(IEnumerable<PumpNamedMode> modes) => string.Join(", ", modes.Select(PumpPaneText.Mode));

    /// <summary>A kind as the pump calls its modes ("Activity, Hypo"); not known, what the kind does.</summary>
    static string Title(OverrideKind kind, ValueList<PumpNamedMode> modes)
    {
        var own = modes.Where(m => m.Kind == kind).ToList();
        if (own.Count > 0) return InWords(own);
        return kind switch
        {
            OverrideKind.More => L10n.T("More insulin"),
            OverrideKind.Sleep => L10n.T("Sleep mode"),
            _ => L10n.T("Less insulin"),
        };
    }

    static string Means(OverrideKind kind) => kind switch
    {
        OverrideKind.More => L10n.T("A lower glucose goal for a while, as before a meal"),
        OverrideKind.Sleep => L10n.T("For the night"),
        _ => L10n.T("A higher glucose goal for a while, as for exercise"),
    };

    /// <summary>The row <i>Mode names</i>: "Temp Target shows as Gym", else what can be named.</summary>
    public static string Summary(SettingsHost host)
    {
        var any = L10n.T("Your own names for Exercise, Activity, Sleep");
        if (host.Model.PumpState().Source is null) return any;
        var modes = Modes(host);
        var names = host.Model.Graph.Pump.ModeNames;
        foreach (var kind in Kinds(modes))
            if (names.TryGetValue(kind, out var name)) return L10n.F($"{Title(kind, modes)} shows as {name}");
        return modes.Count == 0 ? any : L10n.F($"Your own name for {InWords(modes)}");
    }

    /// <summary>Her name for a kind, saved as it is typed; one without a letter isn't kept and says why
    /// (<see cref="PumpLook.IsModeName"/>).</summary>
    static FieldRow Own(SettingsHost host, OverrideKind kind, ValueList<PumpNamedMode> modes)
    {
        var model = host.Model;
        var hers = model.Graph.Pump.ModeNames.GetValueOrDefault(kind);
        return new FieldRow(
            Title(kind, modes), hers ?? (model.Editable ? "" : L10n.T("As on your pump")),
            name => model.UpdatePump(p => p with { ModeNames = p.ModeNames.With(kind, name) }))
        {
            Id = kind.RawValue,
            Detail = modes.Count == 1 && host.PumpWhose is null
                ? L10n.F($"The only mode of your {PumpPaneText.Name(host.PumpModel, whose: null)}") : Means(kind),
            Picture = Icon(kind),
            Accepts = name => PumpSets.Prefix(name, Longest) == name,
            Wrong = name => string.IsNullOrWhiteSpace(name) || PumpLook.IsModeName(name)
                ? null : L10n.T("Use at least one letter"),
            From = model.Editable ? null : model.MirrorSource,
            Settings = ["pump.modeNames"],
        };
    }

    static TextRow Other(PumpNamedMode mode, Greyed why) => new(PumpPaneText.Mode(mode))
    {
        Id = mode.RawValue,
        Detail = Whose(mode),
        Picture = Icon(mode.Kind),
        Greyed = why,
        Says = false,
    };

    /// <summary>The mode's own icon in its own colour, as the Insulin pump page's top has it.</summary>
    static RowPicture? Icon(OverrideKind kind) => PumpPaneText.Icon(kind, 24);

    static string Whose(PumpNamedMode mode) => mode switch
    {
        PumpNamedMode.TempTarget => L10n.T("On the MiniMed 780G"),
        PumpNamedMode.Activity => L10n.T("On Omnipod 5 and AAPS"),
        PumpNamedMode.Exercise or PumpNamedMode.Sleep => L10n.T("On Tandem pumps"),
        _ => L10n.T("On AAPS"),
    };

    /// <summary>"Your MiniMed 780G doesn't have these"; AAPS's modes are its own, whatever pump it drives.</summary>
    static Greyed NotHere(SettingsHost host)
    {
        var aaps = host.Model.PumpState().Source is { } source && PumpNamedMode.ReadsAaps(source);
        var name = host.PumpModel is { } model ? SetCatalog.Pumps.GetValueOrDefault(model) : null;
        return new Greyed(name is null || host.PumpWhose != null || aaps
            ? L10n.T("Your pump doesn't have these") : L10n.F($"Your {name} doesn't have these"));
    }
}
