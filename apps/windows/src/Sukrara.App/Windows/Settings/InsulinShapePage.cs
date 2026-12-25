// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What the shape's pictures draw and count with (Android <c>ShapeData</c>).</summary>
/// <param name="Iob">Active insulin now; null = not sent.</param>
/// <param name="Rate">What goes in now; null = not sent.</param>
/// <param name="Usual">Her average insulin rate, over the days her scale counts; null under a day of data.</param>
/// <param name="Typical">Her typical daily peak, over the same days.</param>
sealed record ShapeData(double? Iob, double? Rate, double? Usual, double Typical)
{
    public static readonly ShapeData Example =
        new(ExampleCard.Iob, ExampleCard.Rate, ExampleCard.Rate, ExampleCard.Peak);

    /// <summary>The connected pump's own numbers now; null = none yet.</summary>
    public static ShapeData? Of(SettingsModel model) =>
        PumpCard.Of(model.PumpState(), DateTimeOffset.Now.ToUnixTimeSeconds(), model.PumpParams()) is { } c
            ? new ShapeData(c.Iob, c.Rate, c.Usual, c.Peak) : null;

    /// <summary>The shape alone, no state over it.</summary>
    public PumpCard Card(double? iob = null, double? rate = null) => PumpPreview.Card(
        now: 0, iob: iob ?? Iob, rate: rate ?? Rate, usual: Usual ?? ExampleCard.Rate) with
    { Peak = Typical };
}

/// <summary>Active insulin shape (from a metric that shows it; InsulinShapePage.swift): drop or cookie, each as the card
/// draws it; <i>How to read it</i>, the shape across active insulin and the insulin rate; its <i>Scale</i>; and the insulin
/// rate under the number: the time it averages and whether automatic corrections count. The shape is this PC's own, the rest
/// the wearer's.</summary>
static class InsulinShapePage
{
    /// <summary>"Drop · insulin rate over 30 min": its row.</summary>
    internal static string Summary(PumpLook look) => L10n.F(
        $"{Name(look.Shape)} · insulin rate over {NumberSettingRow.Word(SettingsSpec.RateWindow, look.WindowMin)}");

    /// <summary>An insulin rate as this page writes it, to the cent: "1.14u/h".</summary>
    internal static string Rate(double uh) => Cents(uh) + "u/h";

    static string Cents(double x) => x.ToString("0.##", AppLanguage.Current.Locale);

    internal static string Units(double u) => PumpAmount.Units(u, AppLanguage.Current.Locale);

    static string Name(PumpShapeKind k) => k == PumpShapeKind.Drop ? L10n.T("Drop") : L10n.T("Cookie");

    /// <summary><i>How to read it</i>'s lines: no insulin rate, her average and the highest, from low to high.</summary>
    internal static ValueList<(double Rate, string Word)> Lines(PumpScale scale, ShapeData data)
    {
        var usual = data.Usual ?? ExampleCard.Rate;
        return
        [
            .. new (double Rate, string Word)[]
            {
                (0, L10n.T("none")), (usual, L10n.T("your average")),
                (scale.Tip(usual) ?? 2 * usual, L10n.T("maximum")),
            }.OrderBy(l => l.Rate),
        ];
    }

    public static SettingsForm Form(SettingsModel model)
    {
        var needs = model.InsulinNeeds;
        var data = model.PreviewsYours && needs is null && ShapeData.Of(model) is { } own ? own : ShapeData.Example;
        return new SettingsForm(
        [
            model.Preview(new ExampleCard.Picture.Header(Pump: true, All: false), yoursGreyed: needs),
            .. SharedSections.ChoosePump(model),
            Shape(model, data, needs),
            HowToRead(model, data),
            Scale(model, needs),
            .. Tops(model, data, needs),
            RateUnderTheNumber(model, needs),
        ]);
    }

    static SettingsSection Shape(SettingsModel model, ShapeData data, Greyed? needs) => new(
    [
        OptionsRow.Of(L10n.T("Shape"), PumpShapeKind.AllCases, k => new RowOption(Name(k))
        {
            Pictures = [new RowPicture.Shape(data.Card(), k, model.Graph.Pump.Scale, Wide: 72)],
        }, model.PumpShape, k => model.PumpShape = k) with
        {
            Titled = false, Greyed = needs, Says = false, Before = true, Settings = ["pump.shape"],
        },
    ])
    { Title = L10n.T("Shape") };

    static SettingsSection HowToRead(SettingsModel model, ShapeData data) => new(
    [
        new PictureRow(
            L10n.T("How to read it"), new RowPicture.ShapeTable(model.PumpShape, model.Graph.Pump.Scale, data),
            model.PumpShape == PumpShapeKind.Drop
                ? L10n.T(
                    "The more active insulin, the darker the drop. The higher the insulin rate, the longer its tip.")
                : L10n.T(
                    "The more active insulin, the darker the cookie. The higher the insulin rate, the deeper its waves.")),
    ])
    { Title = L10n.T("How to read it") };

    /// <summary><i>Scale</i>: Automatic, the main switch over the two highest values below it. Off, they start from the
    /// automatic ones.</summary>
    static SettingsSection Scale(SettingsModel model, Greyed? needs)
    {
        var scale = model.Graph.Pump.Scale;
        return new SettingsSection(
        [
            new SwitchRow(
                L10n.T("Automatic"), scale.Auto, on => model.UpdatePump(p => p with { Scale = new PumpScale(Auto: on) }))
            {
                Detail = model.PumpShape == PumpShapeKind.Drop
                    ? L10n.T("What the darkest colour and the longest tip mean")
                    : L10n.T("What the darkest colour and the deepest waves mean"),
                Greyed = needs ?? model.Mirrored, Says = false, Settings = ["pump.scaleAuto"],
            },
        ])
        {
            Title = L10n.T("Scale"),
            Footer = scale.Auto
                ? L10n.T("Adapts to your last 7 days. Turn it off to change what is below.")
                : L10n.T("Turn it on and it adapts to your last 7 days."),
        };
    }

    static ValueList<SettingsSection> Tops(SettingsModel model, ShapeData data, Greyed? needs)
    {
        var scale = model.Graph.Pump.Scale;
        var greyed = needs ?? model.Mirrored ?? Greyed.Unless(!scale.Auto, L10n.T("Needs Automatic off"));
        var colour = new Top(model, greyed)
        {
            Title = L10n.T("Darkest colour"),
            Value = L10n.F($"{Units(scale.Colour(data.Typical))} of active insulin"),
            Made = Made(
                scale.Used.ColourTimes, Units(data.Typical), scale.Used.ColourExtra, Units,
                L10n.T("your typical daily peak")),
            TimesOf = L10n.T("Times your typical daily peak"),
            Typical = data.Typical,
            Least = PumpScale.ColourLeast,
            LeastText = Units(PumpScale.ColourLeast),
            Times = new(SettingsSpec.ColourTimes, "pump.colourTimes", s => s.ColourTimes, (s, v) => s with { ColourTimes = v }),
            Days = new(
                SettingsSpec.ScaleDays, "pump.colourDays", s => s.ColourDays, (s, v) => s with { ColourDays = Num.Int(v) }),
            Extra = new(SettingsSpec.ColourExtra, "pump.colourExtra", s => s.ColourExtra, (s, v) => s with { ColourExtra = v }),
        };
        var tip = new Top(model, greyed)
        {
            Title = model.PumpShape == PumpShapeKind.Drop ? L10n.T("Longest tip") : L10n.T("Deepest waves"),
            Value = scale.Tip(data.Usual) is { } t
                ? L10n.F($"An insulin rate of {Rate(t)}") : L10n.T("Needs a day of pump data"),
            Made = data.Usual is { } usual
                ? Made(
                    scale.Used.TipTimes, Rate(usual), scale.Used.TipExtra, Rate, L10n.T("your average insulin rate"))
                : null,
            TimesOf = L10n.T("Times your average insulin rate"),
            Typical = data.Usual ?? ExampleCard.Rate,
            Least = PumpScale.TipLeast,
            LeastText = Rate(PumpScale.TipLeast),
            Times = new(SettingsSpec.TipTimes, "pump.tipTimes", s => s.TipTimes, (s, v) => s with { TipTimes = v }),
            Days = new(SettingsSpec.ScaleDays, "pump.tipDays", s => s.TipDays, (s, v) => s with { TipDays = Num.Int(v) }),
            Extra = new(SettingsSpec.TipExtra, "pump.tipExtra", s => s.TipExtra, (s, v) => s with { TipExtra = v }),
        };
        return [colour.Section, tip.Section];
    }

    /// <summary>"2.5 × 4.4u, your typical daily peak, + 2u"; "A fixed maximum" with the multiplier at 0.</summary>
    static string Made(double times, string typical, double extra, Func<double, string> word, string name)
    {
        if (times <= 0) return L10n.T("A fixed maximum");
        var made = $"{Cents(times)} × {typical}, {name}";
        return extra > 0 ? $"{made}, + {word(extra)}" : made;
    }

    /// <summary>One number of the scale: its format, its setting, and where it is.</summary>
    sealed record Field(NumberSpec Format, string Setting, Func<PumpScale, double> Get, Func<PumpScale, double, PumpScale> Put);

    /// <summary>One of the two highest values: what it is, how it is made, and its three numbers. One that would make it too
    /// low is refused.</summary>
    sealed record Top(SettingsModel Model, Greyed? Greyed)
    {
        public required string Title { get; init; }
        public required string Value { get; init; }
        public required string? Made { get; init; }
        public required Field Times { get; init; }
        /// <summary>What the multiplier counts, in words and its number.</summary>
        public required string TimesOf { get; init; }
        public required double Typical { get; init; }
        public required Field Days { get; init; }
        public required Field Extra { get; init; }
        /// <summary>The least the highest value can be.</summary>
        public required double Least { get; init; }
        public required string LeastText { get; init; }

        public SettingsSection Section
        {
            get
            {
                var unused = Greyed.Unless(
                    Times.Get(Model.Graph.Pump.Scale) > 0, L10n.T("Not used with the multiplier at 0"));
                return new SettingsSection(
                [
                    new TextRow(Value) { Id = "value", Detail = Made },
                    Row(L10n.T("Multiplier"), TimesOf, Times) with { Refuse = TooLow(Times) },
                    Row(L10n.T("Days counted"), L10n.T("With more days it changes more slowly"), Days) with
                    {
                        Greyed = Greyed ?? unused, Says = Greyed is null,
                    },
                    Row(
                        L10n.T("Extra"), L10n.T("Added on top. With the multiplier at 0, it's all that counts"), Extra) with
                    {
                        Refuse = TooLow(Extra),
                    },
                ])
                { Title = Title };
            }
        }

        NumberRow Row(string label, string detail, Field f) => new(
            label, f.Format, f.Get(Model.Graph.Pump.Scale),
            v => Model.UpdatePump(p => p with { Scale = f.Put(p.Scale, v) }))
        {
            Detail = detail,
            Greyed = Greyed,
            Says = false,
            Settings = [f.Setting],
        };

        /// <summary>Why a number can't be <paramref name="f"/>'s: the highest value it makes would be too low.</summary>
        Func<double, string?> TooLow(Field f) => v =>
        {
            var s = f.Put(Model.Graph.Pump.Scale, v);
            return Times.Get(s) * Typical + Extra.Get(s) < Least ? L10n.F($"At least {LeastText}") : null;
        };
    }

    static SettingsSection RateUnderTheNumber(SettingsModel model, Greyed? needs)
    {
        var look = model.Graph.Pump;
        var told = model.PumpState().Source?.Caps.SeparatesAutoBoluses != false;
        return new SettingsSection(
        [
            new NumberRow(
                L10n.T("Time averaged"), SettingsSpec.RateWindow, look.WindowMin,
                v => model.UpdatePump(p => p with { WindowMin = Num.Int(v) }))
            {
                Detail = L10n.T("Pumps give it little by little: more time, steadier"), Greyed = needs ?? model.Mirrored,
                Says = false, Settings = ["pump.rateWindow"],
            },
            new SwitchRow(
                L10n.T("Automatic corrections"), look.Corrections,
                on => model.UpdatePump(p => p with { Corrections = on }))
            {
                Detail = L10n.T("They count in the rate, with the basal"),
                Greyed = needs ?? Greyed.Unless(told, L10n.T("Your pump doesn't send this")) ?? model.Mirrored,
                Says = needs is null && !told, Settings = ["pump.rateCorrections"],
            },
        ])
        { Title = L10n.T("Insulin rate, under the number") };
    }
}
