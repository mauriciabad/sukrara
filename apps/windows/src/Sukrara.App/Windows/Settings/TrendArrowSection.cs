// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Readings › Trend arrow (#204, #295, #315; contracts/trend; TrendArrowSection.swift): where every
/// arrow, spoken trend and the fast alerts take the trend from, and how the arrow looks. <i>Same as your pump</i> / <i>Same
/// as your sensor's app</i> is the parent of both (on with a pump that sends its arrow until she chooses): while it is on,
/// the choices under it are greyed with the ones in use picked; off, her own come back. On top a value and its arrow, an
/// example rising or her newest. Outside Custom everything is greyed, like the other mirrored settings.</summary>
static class TrendArrowSection
{
    public static ValueList<SettingsSection> Of(SettingsModel model)
    {
        bool pump = model.PumpArrows(), same = model.TrendSame;
        var theirs = model.Mirrored;
        var under = theirs ?? Greyed.Unless(!same, SameReason(pump));
        var newest = model.NewestReading();
        // on with no arrow arriving: the calculation that stands in for it is the one picked below, and the line says so
        var missing = same && !model.ArrowArrives();
        var shown = missing ? model.Trend : model.UsedTrend;
        var yours = model.PreviewsYours && newest != null;
        var sample = yours ? TrendPreview.Of(newest!, shown, model.Unit) : TrendPreview.Example(shown, model.Unit);
        return
        [
            SharedSections.Preview(new PreviewRow(
                TrendPreview.Picture(sample, model.Unit, model.Arrows), yours, on => model.PreviewsYours = on)
            {
                YoursGreyed = Greyed.Unless(newest != null, L10n.T("No readings yet")),
            }) with { Title = L10n.T("Trend arrow"), Greyed = theirs },
            new SettingsSection(
            [
                new SwitchRow(SameTitle(pump), same, on => model.TrendSame = on)
                {
                    Id = "same",
                    Detail = missing
                        ? L10n.T("No arrow arrives now, so the trend comes from the last readings.")
                        : SameLine(model, pump, same),
                    // on with nothing to take, it can still be turned off
                    Greyed = theirs ?? Greyed.Unless(
                        model.ArrowArrives() || pump || same, L10n.T("Your sensor doesn't send its arrow")),
                    Says = theirs is null, Settings = ["glucose.trendSame"],
                },
                OptionsRow.Of(
                    L10n.T("How the trend is calculated"), TrendSetting.Own, s => new RowOption(Name(s, pump))
                    {
                        Detail = Line(s, pump), Mark = s == TrendSetting.OwnStandard ? L10n.T("Recommended") : null,
                    }, model.Trend, s => model.Trend = s) with
                {
                    Greyed = under, Says = false, Settings = ["glucose.trend"],
                },
                OptionsRow.Of(
                    L10n.T("How the arrow looks"), ArrowStyle.AllCases, a => new RowOption(Name(a))
                    {
                        Detail = Line(a), Mark = a == ArrowStyle.Standard ? L10n.T("Recommended") : null,
                        // the moment the preview shows, in each look
                        Pictures = TrendPreview.Mark(sample, model.Unit, a) is { } mark ? [mark] : [],
                    }, model.Arrows, a => model.Arrows = a) with
                {
                    Greyed = under, Says = false, Before = true, Settings = ["graph.arrowStyle"],
                },
            ])
            {
                Id = "trend",
                Footer = L10n.T("The alerts Falling fast and Rising fast, and the spoken trend, use the same calculation."),
            },
        ];
    }

    static string SameTitle(bool pump) => pump ? L10n.T("Same as your pump") : L10n.T("Same as your sensor's app");

    /// <summary>Why the choices under it can't be used while it is on.</summary>
    internal static string SameReason(bool pump) =>
        pump ? L10n.T("“Same as your pump” is on") : L10n.T("“Same as your sensor's app” is on");

    static string SameLine(SettingsModel model, bool pump, bool on)
    {
        if (pump)
            return (model.PumpName, on) switch
            {
                (null, true) => L10n.T("The arrows you see on your pump. Turn it off to choose yours."),
                (null, false) => L10n.T("Turn it on for the arrows of your pump."),
                ({ } name, true) => L10n.F($"The arrows you see on your {name}. Turn it off to choose yours."),
                ({ } name, false) => L10n.F($"Turn it on for the arrows of your {name}."),
            };
        return (model.Source.Running?.Kind, on) switch
        {
            (SourceKind.DexcomShare, true) => L10n.T("The arrow you see in the Dexcom app. Turn it off to choose yours."),
            (SourceKind.DexcomShare, false) => L10n.T("Turn it on for the arrow of the Dexcom app."),
            (SourceKind.LibreLinkUp, true) => L10n.T("The arrow you see in the Libre app. Turn it off to choose yours."),
            (SourceKind.LibreLinkUp, false) => L10n.T("Turn it on for the arrow of the Libre app."),
            (_, true) => L10n.T("The arrow you see in your sensor's app. Turn it off to choose yours."),
            _ => L10n.T("Turn it on for the arrow of your sensor's app."),
        };
    }

    /// <summary>A calculation's name; the rate that comes with each reading is the pump's with one that sends its arrow.
    /// </summary>
    internal static string Name(TrendSetting s, bool pump) => s switch
    {
        TrendSetting.Quick => L10n.T("Quick"),
        TrendSetting.Balanced => L10n.T("Balanced"),
        TrendSetting.Smooth => L10n.T("Smooth"),
        _ => pump ? L10n.T("By your pump") : L10n.T("By your sensor"),
    };

    static string Line(TrendSetting s, bool pump) => s switch
    {
        TrendSetting.Quick => L10n.T("Reacts soonest, moves more"),
        TrendSetting.Balanced => L10n.T("Steady, about 4 min behind"),
        TrendSetting.Smooth => L10n.T("Calmest, about 6 min behind"),
        _ => pump ? L10n.T("Comes with each reading") : L10n.T("Comes with each reading, often late"),
    };

    static string Name(ArrowStyle a) => a switch
    {
        ArrowStyle.Turning => L10n.T("Precise angle"),
        ArrowStyle.Stepped => L10n.T("45° steps"),
        _ => L10n.T("Number of arrows"),
    };

    static string Line(ArrowStyle a) => a switch
    {
        ArrowStyle.Turning => L10n.T("One arrow that turns with the trend"),
        ArrowStyle.Stepped => L10n.T("One arrow at 0°, 45° or 90°, as on FreeStyle Libre"),
        _ => L10n.T("0 to 3 straight arrows by speed, as on MiniMed pumps"),
    };
}

/// <summary>What the trend arrow's preview shows: a reading as the card has it, and where its trend comes from.</summary>
static class TrendPreview
{
    public sealed record Sample(GraphReading Reading, string Line);

    /// <summary>The person's newest reading.</summary>
    public static Sample Of(Reading r, TrendSetting setting, GlucoseUnit unit) =>
        new(new GraphReading(r), Detail(r, setting, unit));

    /// <summary>Made up: 162, rising 2.4 a minute, as <paramref name="setting"/> would say it.</summary>
    public static Sample Example(TrendSetting setting, GlucoseUnit unit)
    {
        const double rate = 2.4;
        var from = setting switch
        {
            TrendSetting.Pump => TrendFrom.Pump,
            TrendSetting.Sensor => TrendFrom.Sensor,
            _ => TrendFrom.Readings,
        };
        return new Sample(
            new GraphReading(DateTimeOffset.Now.TimeIntervalSince1970 - 60, 162, rate, TrendRate.PlainBand(rate)),
            Line(rate, from, unit));
    }

    /// <summary><paramref name="sample"/>'s value and arrow as the card shows them, with its line under them.</summary>
    public static RowPicture Picture(Sample sample, GlucoseUnit unit, ArrowStyle arrows)
    {
        var data = Data(sample);
        var spoken = GlucoseCard.AccessibilityLabel(data, unit, CardSurface.TrendPreview, new GraphConfig());
        return new RowPicture.Trend(Look(sample, unit), arrows, sample.Line, $"{spoken}. {sample.Line}");
    }

    /// <summary>Its arrow alone, in one of the looks; null = it has no trend.</summary>
    public static RowPicture? Mark(Sample sample, GlucoseUnit unit, ArrowStyle arrows) =>
        Look(sample, unit) is { Trend: TrendMark.Arrow, Rate: { } rate, Band: { } band }
            ? new RowPicture.Arrow(rate, band, arrows) : null;

    static CardData Data(Sample sample) =>
        new() { Readings = [sample.Reading], Now = DateTimeOffset.Now.TimeIntervalSince1970 };

    static GlucoseLook Look(Sample sample, GlucoseUnit unit) =>
        GlucoseCard.Face(Data(sample), unit, CardSurface.TrendPreview);

    /// <summary>"+1.0 mg/dL/min" in the unit.</summary>
    static string RateText(double rate, GlucoseUnit unit) =>
        (rate < 0 ? "−" : "+") + unit.RateText(Math.Abs(rate)) + " " + unit.RateSymbol;

    /// <summary>"+2.4 mg/dL/min · from your pump".</summary>
    static string Line(double rate, TrendFrom from, GlucoseUnit unit)
    {
        var text = RateText(rate, unit);
        return from switch
        {
            TrendFrom.Pump => L10n.F($"{text} · from your pump"),
            TrendFrom.Sensor => L10n.F($"{text} · from your sensor"),
            _ => L10n.F($"{text} · from the last readings"),
        };
    }

    /// <summary>Where the newest reading's trend came from, with its rate and what the sensor says.</summary>
    internal static string Detail(Reading r, TrendSetting setting, GlucoseUnit unit)
    {
        if (r.Trend is not { } t)
            return setting == TrendSetting.Sensor
                ? L10n.T("No trend: the sensor sent no rate.") : L10n.T("No trend yet: too few readings.");
        if (t.From == TrendFrom.Pump || t.From == TrendFrom.Sensor && setting == TrendSetting.Sensor)
            return Line(t.Rate, t.From, unit);
        if (t.From == TrendFrom.Sensor)
            return L10n.F($"Too few readings: the sensor's rate, {RateText(t.Rate, unit)}");
        var own = Line(t.Rate, TrendFrom.Readings, unit);
        if (TrendRate.SensorSays(r) is not { } sensor) return own;
        var (mark, rate) = (TrendAngle.Text(TrendRate.PlainBand(sensor)), RateText(sensor, unit));
        return own + " · " + L10n.F($"the sensor says {mark} {rate}");
    }
}
