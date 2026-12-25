// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Graph (Android's Graph page, the same rows in the same order; GraphPane.swift): the preview, the
/// ranges in use with the way to Readings and the time shown; what stands under the graph, the treatments last; the time left
/// beside it; the column and its crown; the lines across it. A part opens its page, where the widgets can have their own
/// (docs/38). What needs a pump is greyed without one, and everything mirrored while the settings come from the
/// wearer.</summary>
static class GraphPane
{
    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        return new SettingsForm(
        [
            model.Preview(new ExampleCard.Picture.Card(model.SendsIob)),
            .. SharedSections.SettingsFrom(model),
            Basics(model),
            UnderTheGraph(model),
            TimeLeft(model),
            Beside(model),
            Lines(model),
            SharedSections.Reset(
                L10n.T("Reset graph settings…"),
                model.Mirrored ?? Greyed.Unless(model.GraphChanged, L10n.T("Nothing to reset")),
                () => host.Ask(new Question(
                    L10n.T("Reset the graph settings?"),
                    L10n.T(
                        "What shows under and beside the graph, its lines, time shown and treatments go back to their defaults. Your ranges and metrics stay."),
                    [new Question.Answer(L10n.T("Reset"), model.ResetGraph, Destructive: true)]))),
        ]);
    }

    static SettingsSection Basics(SettingsModel model)
    {
        var hours = model.Graph.Hours;
        var own = model.PlaceHours(GraphPlace.Widget);
        static string Word(int h) => NumberSettingRow.Word(SettingsSpec.GraphHours, h);
        string?[] shown =
        [
            L10n.F($"The last {Word(hours)}"), PlaceSummary.Line(hours, own > 0 ? (int)own : null, Word),
        ];
        return new SettingsSection(
        [
            // the ranges live in Readings (they colour more than the graph); here, the one in use and the way there
            new PageRow(L10n.T("Ranges"), () => model.Go(SettingsPane.Readings))
            {
                Detail = L10n.F($"{ReadingsPane.TargetText(model.Graph.Bands, model.Unit)} · in Readings"),
            },
            SharedSections.Link(model, new SettingsPage.TimeShown(), string.Join(" · ", shown.OfType<string>())) with
            {
                Spoken = NumberSettingRow.Spoken(SettingsSpec.GraphHours, hours),
            },
        ])
        { Title = L10n.T("Glucose graph") };
    }

    /// <summary>A part of the graph in the page: what it is, whether it shows (and on the widgets, where they differ), its
    /// page.</summary>
    static PageRow PartRow(SettingsModel model, GraphPart part)
    {
        var on = model.Shows(part);
        string?[] detail = [part.Detail, PlaceSummary.Line(on, model.WidgetsShow(part), NumberSettingRow.OnOff)];
        return new PageRow(part.RowTitle, () => model.Open(new SettingsPage.Part(part)))
        {
            Detail = string.Join(" · ", detail.OfType<string>()),
            Value = NumberSettingRow.OnOff(on),
            Greyed = part.NeedsPump ? model.PumpNeeds : null,
            Picture = part.PictureOf(model.Graph),
        };
    }

    static SettingsSection UnderTheGraph(SettingsModel model) => new(
    [
        PartRow(model, GraphPart.Iob), PartRow(model, GraphPart.Line),
        SharedSections.Link(model, new SettingsPage.Treatments(), L10n.T("Their mark, amount and time")),
    ])
    { Title = L10n.T("Under the graph") };

    static SettingsSection TimeLeft(SettingsModel model) => new(
    [
        PartRow(model, GraphPart.Sensor), PartRow(model, GraphPart.Set), PartRow(model, GraphPart.Reservoir),
        PartRow(model, GraphPart.Battery),
    ])
    { Title = L10n.T("Time left") };

    static SettingsSection Beside(SettingsModel model) => new(
    [
        new SwitchRow(L10n.T("Time in range"), model.Graph.Side, on => model.UpdateGraph(g => g with { Side = on }))
        {
            Detail = L10n.T("A column with each range's share"), Greyed = model.Mirrored, Says = false,
            Settings = ["graph.side"],
        },
        new SwitchRow(
            L10n.F($"Crown at {Percent.Text(100)}"), model.Graph.ColumnCrown,
            on => model.UpdateGraph(g => g with { ColumnCrown = on }))
        {
            Detail = L10n.T("On the column, when all of it is in range"),
            Greyed = model.Mirrored ?? Greyed.BySwitch(model.Graph.Side), Says = false,
            Settings = ["graph.columnCrown"],
        },
    ])
    { Title = L10n.T("Beside the graph"), Greyed = model.Mirrored };

    static SettingsSection Lines(SettingsModel model)
    {
        var lines = model.Graph.Lines;
        var most = SettingsSpec.Line.MaxItems;
        var next = SettingsSpec.Line.Presets.Append(SettingsSpec.Line.Default).FirstOrDefault(
            v => !lines.Contains((int)v), SettingsSpec.Line.Default);
        var line = model.NewLine ?? next;
        var full = model.Mirrored ?? Greyed.Unless(lines.Count < most, L10n.T("Remove a line to add another"));
        return new SettingsSection(
        [
            .. lines.Select(l =>
            {
                var level = $"{model.Unit.Format(l)} {model.Unit.Symbol}"; /* card-ok: a setting's level (a line), not a reading */
                return new TextRow(level)
                {
                    Buttons = [new Act(L10n.T("Remove"), () => model.RemoveLine(l))
                        { Spoken = L10n.F($"Remove the line at {level}"), Greyed = model.Mirrored }],
                    Settings = ["graph.lines"],
                };
            }),
            // *Line*: the one number input with the line format, and Add
            new NumberRow(L10n.T("Line"), SettingsSpec.Line, line, v => model.NewLine = v)
            {
                Detail = L10n.F($"Dashed, at the glucose you choose · up to {most}"), Unit = model.Unit, Greyed = full,
                Draft = model.LineDraft,
                Settings = ["graph.lines"],
                Button = new Act(L10n.T("Add"), () => model.AddLine(line))
                {
                    Greyed = full ?? Greyed.Unless(!lines.Contains((int)line), L10n.T("That line is already there")),
                },
            },
            new NumberRow(
                L10n.T("Vertical lines"), WindowsSettings.GridHours.Format, model.Number(WindowsSettings.GridHours),
                v => model.SetNumber(v, WindowsSettings.GridHours))
            {
                Detail = L10n.T("Further apart when they don't fit"),
                From = model.Editable ? null : model.MirrorSource, Settings = ["graph.gridHours"],
            },
        ])
        { Title = L10n.T("Lines across the graph") };
    }
}

/// <summary>"90%" / "90 %": a percentage as the language writes it (a literal % in a catalog key would be read as a mark).
/// </summary>
static class Percent
{
    public static string Text(int n) => AppLanguage.Current == AppLanguage.Es ? $"{n}\u00A0%" : $"{n}%";
}
