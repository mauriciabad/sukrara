// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Readings (docs/35 §7; ReadingsPane.swift): how each reading is shown, judged and where it heads. The
/// unit (this PC's own, always editable), the six ranges (mirrored: read-only with where they come from outside Custom) with
/// the way to the alert levels, which stay separate in Alerts, and the trend arrow (mirrored): its parent, how it is
/// calculated and how it looks.</summary>
static class ReadingsPane
{
    public static SettingsForm Form(SettingsModel model) => new(
    [
        .. SharedSections.SettingsFrom(model),
        new SettingsSection(
        [
            OptionsRow.Of(
                L10n.T("Unit"), GlucoseUnit.AllCases, u => new RowOption(u.Symbol), model.Unit, u => model.Unit = u) with
            {
                Titled = false, Settings = ["general.unit"],
            },
        ])
        {
            Title = L10n.T("Unit"),
            Footer = L10n.T("This PC's own: every value, range and alert level on this PC shows in it."),
        },
        Ranges(model),
        .. TrendArrowSection.Of(model),
    ]);

    /// <summary>The six ranges, each with the values it makes count; read-only (with where they come from) outside Custom.
    /// </summary>
    static SettingsSection Ranges(SettingsModel model)
    {
        var bands = model.Graph.Bands;
        return new SettingsSection([.. WindowsSettings.Bands.Select((band, i) => new NumberRow(
            BandName(i), band.Format, model.Number(band), v => model.SetNumber(v, band))
        {
            Unit = model.Unit, From = model.Editable ? null : model.MirrorSource, Settings = [band.Id],
            // the number, then exactly which values it makes count ("Low: 56–69 mg/dL")
            Span = v => RangeSpans.Text(RangeSpans.OfBand(RangeSpans.Replacing(bands, i, v), i), model.Unit),
        })])
        {
            Id = "ranges",
            Title = L10n.F($"Ranges ({model.Unit.Symbol})"),
            Footer = L10n.T(
                "Used by the graph, the rings, the report and the colour on the taskbar, and kept in order. Alert levels are set apart, in Alerts."),
            Buttons =
            [
                .. model.Editable
                    ?
                    [
                        new Act(L10n.T("Reset ranges"), model.ResetRanges)
                        {
                            Greyed = Greyed.Unless(model.RangesChanged, L10n.T("Nothing to reset")),
                        },
                    ]
                    : Array.Empty<Act>(),
                new Act(L10n.T("Alert levels…"), () => model.Go(SettingsPane.Alerts)),
            ],
        };
    }

    static string BandName(int i) => i switch
    {
        0 => L10n.T("Very low up to"),
        1 => L10n.T("Low below"),
        2 => L10n.T("Very good up to"),
        3 => L10n.T("High from"),
        4 => L10n.T("Very high from"),
        _ => L10n.T("Extremely high from"),
    };

    /// <summary>"In range: 70–179 mg/dL": the target range in use, as Graph's <i>Ranges</i> row says it.</summary>
    internal static string TargetText(Bands b, GlucoseUnit unit) =>
        RangeSpans.Text([new RangeSpans.Span(RangeSpans.Name.InRange, b.Low, b.High - 1)], unit) ?? "";
}
