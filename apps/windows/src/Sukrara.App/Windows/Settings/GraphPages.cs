// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

// The pages inside Settings › Graph (GraphPages.swift).

static class GraphPartWords
{
    extension(GraphPart part)
    {
        /// <summary>Its row's title in the Graph page.</summary>
        public string RowTitle => part switch
        {
            GraphPart.Iob => L10n.T("Active insulin graph"),
            GraphPart.Line => L10n.T("Pump status line"),
            GraphPart.Sensor => L10n.T("Sensor"),
            GraphPart.Set => L10n.T("Infusion set"),
            GraphPart.Reservoir => L10n.T("Reservoir"),
            _ => L10n.T("Pump battery"),
        };

        /// <summary>Its page's: where the plain name is another thing's, it says which one this is.</summary>
        public string PageTitle => part switch
        {
            GraphPart.Sensor => L10n.T("Sensor on the graph"),
            GraphPart.Set => L10n.T("Set on the graph"),
            _ => part.RowTitle,
        };

        /// <summary>What it is, in the Graph page.</summary>
        public string Detail => part switch
        {
            GraphPart.Iob => L10n.T("A blue area: how it went over these hours"),
            GraphPart.Line => L10n.T("Insulin suspended or stopped, and modes"),
            GraphPart.Sensor => L10n.T("Until it ends, then past its end (−9m)"),
            GraphPart.Set => L10n.T("Until you change it"),
            GraphPart.Reservoir => L10n.T("Insulin left, and for how long"),
            _ => L10n.T("Charge left, and for how long"),
        };

        /// <summary>Its main switch, and the line under it.</summary>
        public string SwitchTitle => part is GraphPart.Iob or GraphPart.Line
            ? L10n.T("Show it under the graph") : L10n.T("Show it beside the graph");

        public string Note => part switch
        {
            GraphPart.Iob => L10n.T("The blue area: how much insulin was still working at each moment."),
            GraphPart.Line => L10n.T("When insulin was suspended or stopped, and which mode was on."),
            GraphPart.Sensor => L10n.T("At the bottom left: how long until the sensor ends."),
            GraphPart.Set => L10n.T("At the bottom left: how long until you change it."),
            GraphPart.Reservoir => L10n.T("At the bottom left: the insulin left in the pump."),
            _ => L10n.T("At the bottom left: the charge left in the pump."),
        };

        /// <summary>The picture of its row: the card's own.</summary>
        public RowPicture PictureOf(GraphConfig g) => part switch
        {
            GraphPart.Iob => RowPicture.Shape.Of(g.Pump),
            GraphPart.Line => new RowPicture.Status(FloorKind.Paused, g.Pump.Bands.Contains(FloorKind.Paused)),
            GraphPart.Sensor => new RowPicture.TimeLeft(null),
            GraphPart.Set => new RowPicture.TimeLeft(PartKind.Site),
            GraphPart.Reservoir => new RowPicture.TimeLeft(PartKind.Insulin),
            _ => new RowPicture.TimeLeft(PartKind.Battery),
        };

        public bool NeedsPump => part != GraphPart.Sensor;
    }
}

/// <summary>Graph › Time shown: the panel's (mirrored) and the widgets'.</summary>
static class TimeShownPage
{
    public static SettingsForm Form(SettingsModel model) => new(
    [
        model.Preview(new ExampleCard.Picture.Card(model.SendsIob)),
        new SettingsSection(
        [
            new NumberRow(
                L10n.T("In the panel"), WindowsSettings.GraphHours.Format, model.Number(WindowsSettings.GraphHours),
                v => model.SetNumber(v, WindowsSettings.GraphHours))
            {
                Detail = L10n.T("The window's graph starts with it too"),
                From = model.Editable ? null : model.MirrorSource, Settings = ["graph.hours"],
            },
        ]) { Id = "panel" },
        WidgetsSection.Of(model, new NumberRow(
            L10n.T("Widgets"), GraphPlace.Widget.Hours.Format, model.PlaceHours(GraphPlace.Widget),
            v => model.SetPlaceHours(v, GraphPlace.Widget))
        {
            Follows = model.Graph.Hours, Settings = ["graph.hours.place"],
        }),
    ]);
}

/// <summary>Graph › Treatments: which parts of each kind's marks show under the graph, as one table (check boxes: the
/// options are independent), with what each column is.</summary>
static class TreatmentsOnGraphPage
{
    public static SettingsForm Form(SettingsModel model) => new(
    [
        model.Preview(new ExampleCard.Picture.Card(model.SendsIob, ExampleCard.Moment.Marks)),
        new SettingsSection(
        [
            new MarksRow(L10n.T("What each one shows under the graph"), model.Graph.Marks,
                (kind, part, on) => model.UpdateGraph(g => g with { Marks = g.Marks.Setting(kind, part, on) }))
            {
                Greyed = model.Mirrored, Says = false, Settings = ["graph.marks"],
            },
        ])
        {
            Title = L10n.T("What each one shows under the graph"),
            Footer = string.Join("\n",
                $"{PartName("point")}: {L10n.T("at the time of the treatment")}",
                $"{PartName("line")}: {L10n.T("until its automatic mute ends")}",
                L10n.T("Applies to every graph, the widgets' too. Close treatments share one label.")),
        },
        SharedSections.Reset(
            L10n.T("Reset treatments"), model.Mirrored ?? Greyed.Unless(model.MarksChanged, L10n.T("Nothing to reset")),
            model.ResetMarks),
    ]);

    internal static string KindName(string k) => k switch
    {
        "rapid" => L10n.T("Rapid insulin"),
        "long" => L10n.T("Long-acting insulin"),
        "carbs" => L10n.T("Carbs"),
        _ => L10n.T("Notes"),
    };

    internal static string PartName(string p) => p switch
    {
        "point" => L10n.T("Mark"),
        "line" => L10n.T("Mute line"),
        "amount" => L10n.T("Amount"),
        _ => L10n.T("How long ago"),
    };
}

/// <summary>Graph › Active insulin graph, Sensor, Infusion set, Reservoir, Pump battery: its main switch, what it shows (the
/// reservoir's and the battery's, each choice as the card writes it), the sensor's countdown, the widgets' own, and where
/// else the same thing is.</summary>
static class GraphPartPage
{
    public static SettingsForm Form(SettingsModel model, GraphPart part)
    {
        var needs = part.NeedsPump ? model.PumpNeeds : null;
        var sections = new List<SettingsSection>
        {
            model.Preview(new ExampleCard.Picture.Card(part.NeedsPump || model.SendsIob), yoursGreyed: needs),
        };
        if (part.NeedsPump) sections.AddRange(SharedSections.ChoosePump(model));
        sections.Add(Main(model, part, needs));
        if (part == GraphPart.Reservoir)
            sections.Add(Format(
                model, part, PartKind.Insulin, needs, model.Graph.Pump.Reservoir, "pump.reservoirFormat",
                (p, f) => p with { Reservoir = f }));
        if (part == GraphPart.Battery)
            sections.Add(Format(
                model, part, PartKind.Battery, needs, model.Graph.Pump.Battery, "pump.batteryFormat",
                (p, f) => p with { Battery = f }));
        if (part == GraphPart.Sensor) sections.Add(Countdown(model));
        sections.Add(Widgets(model, part));
        if (part == GraphPart.Iob)
            sections.Add(SharedSections.SeeAlso(SharedSections.Link(
                model, SettingsPane.Metrics, L10n.T("Active insulin: the number beside your glucose"))));
        else if (part != GraphPart.Sensor)
            sections.Add(SharedSections.SeeAlso(SharedSections.Link(model, SettingsPane.Pump, model.PumpName is { } name
                ? L10n.F($"Your {name}") : L10n.T("Infusion set, reservoir, battery, modes"))));
        return new SettingsForm([.. sections]);
    }

    /// <summary>The first group of a part's page: its main switch, with what it is.</summary>
    internal static SettingsSection Main(SettingsModel model, GraphPart part, Greyed? needs) => new(
    [
        new SwitchRow(part.SwitchTitle, model.Shows(part), on => model.Show(part, on))
        {
            Detail = part.Note, Greyed = needs ?? (part.Own is null ? model.Mirrored : null), Says = false,
            Settings = [part.SchemaId],
        },
    ])
    { Id = "main" };

    /// <summary>The widgets' own switch of a part, at its page's end.</summary>
    internal static SettingsSection Widgets(SettingsModel model, GraphPart part) => WidgetsSection.Of(
        model, [true, false], NumberSettingRow.OnOff, model.Shows(part), model.WidgetsShow(part),
        own => model.SetWidgetsShow(part, own), $"{part.SchemaId}.place");

    static readonly ValueList<BadgeFormat> formats =
        [BadgeFormat.Both, BadgeFormat.TimeFirst, BadgeFormat.Units, BadgeFormat.Time];

    /// <summary><i>What it shows</i>: the amount, the time left or both, each as the card writes the example's.</summary>
    static SettingsSection Format(
        SettingsModel model, GraphPart part, PartKind kind, Greyed? needs, BadgeFormat now, string setting,
        Func<PumpLook, BadgeFormat, PumpLook> put) => new(
    [
        OptionsRow.Of(L10n.T("What it shows"), formats, f => new RowOption(Name(f, kind == PartKind.Insulin))
        {
            Pictures = [new RowPicture.Badge(kind, f)],
        }, now, f => model.UpdatePump(p => put(p, f))) with
        {
            Titled = false, Greyed = needs ?? model.Mirrored ?? Greyed.BySwitch(model.Shows(part)), Says = false,
            Settings = [setting],
        },
    ])
        { Title = L10n.T("What it shows") };

    static string Name(BadgeFormat f, bool insulin) => (f, insulin) switch
    {
        (BadgeFormat.Both, true) => L10n.T("Insulin and time left"),
        (BadgeFormat.Both, false) => L10n.T("Charge and time left"),
        (BadgeFormat.TimeFirst, true) => L10n.T("Time left and insulin"),
        (BadgeFormat.TimeFirst, false) => L10n.T("Time left and charge"),
        (BadgeFormat.Units, true) => L10n.T("Insulin"),
        (BadgeFormat.Units, false) => L10n.T("Charge"),
        _ => L10n.T("Time left"),
    };

    /// <summary>The sensor's last hours, around the main metric.</summary>
    static SettingsSection Countdown(SettingsModel model) => new(
    [
        new NumberRow(
            L10n.T("Sensor countdown (last hours)"), WindowsSettings.CountdownHours.Format,
            model.Number(WindowsSettings.CountdownHours), v => model.SetNumber(v, WindowsSettings.CountdownHours))
        {
            Detail = L10n.T(
                "A ring over the main ring counts down the sensor's last hours. The warm-up and Sensor ended show either way."),
            From = model.Editable ? null : model.MirrorSource, Settings = ["sensor.countdownHours"],
        },
    ])
    { Id = "countdown" };
}

/// <summary>Graph › Pump status line: its main switch, then every status with its picture, what it means and how it shows;
/// what the connected pump never sends is greyed under <i>On other pumps</i>. One list per status has the three choices the
/// phone has as a switch and a dialog.</summary>
static class StatusLinePage
{
    /// <summary>What every pump with an auto mode can say, then what only some send.</summary>
    static readonly ValueList<FloorKind> all =
    [
        FloorKind.Paused, FloorKind.Holding, FloorKind.Limited, FloorKind.Manual, FloorKind.Less, FloorKind.More,
        FloorKind.Sleep,
    ];

    /// <summary>How a status shows on the line.</summary>
    enum Look { Shaded, Line, Off }

    public static SettingsForm Form(SettingsModel model)
    {
        var needs = model.PumpNeeds;
        var off = needs ?? Greyed.BySwitch(model.Shows(GraphPart.Line));
        var source = model.PumpState().Source;
        var words = PumpWords.Of(source?.Model);
        var sent = source is null ? null : PumpWords.OnLine(source);
        var (mine, others) = (all.Where(k => sent?.Contains(k) ?? true), all.Where(k => sent?.Contains(k) == false));
        var why = new Greyed(PumpWords.NotSent(model.PumpName));
        var sections = new List<SettingsSection>
        {
            model.Preview(new ExampleCard.Picture.Card(Pump: true), yoursGreyed: needs),
        };
        sections.AddRange(SharedSections.ChoosePump(model));
        sections.Add(GraphPartPage.Main(model, GraphPart.Line, needs));
        sections.Add(new SettingsSection([Stopped(off), .. mine.Select(k => Row(model, k, words, off ?? model.Mirrored))])
        {
            Title = L10n.T("What it shows"),
            Footer = L10n.T("With the shading, the graph above the line is shaded too."),
        });
        // another pump's: the plain words, not this one's
        if (others.Any())
            sections.Add(new SettingsSection([.. others.Select(k => Row(model, k, PumpWords.Plain, why))])
            {
                Title = L10n.T("On other pumps"),
                Greyed = why,
            });
        sections.Add(GraphPartPage.Widgets(model, GraphPart.Line));
        sections.Add(SharedSections.SeeAlso(SharedSections.Link(
            model, SettingsPane.Metrics, L10n.T("Pump status beside your glucose"))));
        return new SettingsForm([.. sections]);
    }

    /// <summary>In the order of <see cref="Look"/>.</summary>
    static ValueList<string> Choices => [L10n.T("Line and shading"), L10n.T("Only the line"), L10n.T("Off")];

    static PickerRow Row(SettingsModel model, FloorKind kind, PumpWords words, Greyed? greyed)
    {
        var look = model.Graph.Pump;
        var shaded = look.Bands.Contains(kind);
        var (title, detail) = words.Line(kind);
        return new PickerRow(
            title, Choices, (int)(!look.Line.Contains(kind) ? Look.Off : shaded ? Look.Shaded : Look.Line),
            i => model.UpdatePump(p => Put(p, kind, (Look)i)))
        {
            Id = kind.RawValue,
            Detail = detail,
            Picture = new RowPicture.Status(kind, shaded),
            Greyed = greyed,
            Says = false,
            Settings = ["pump.lineKinds", "pump.bands"],
        };
    }

    /// <summary>Off keeps the shading as it was for when it comes back.</summary>
    static PumpLook Put(PumpLook p, FloorKind kind, Look to) => p with
    {
        Line = to == Look.Off ? p.Line.Without(kind) : p.Line.With(kind),
        Bands = to switch
        {
            Look.Shaded => p.Bands.With(kind),
            Look.Line => p.Bands.Without(kind),
            _ => p.Bands,
        },
    };

    /// <summary><i>Insulin stopped</i>: always on the line and shaded.</summary>
    static PickerRow Stopped(Greyed? greyed)
    {
        var (title, detail) = PumpWords.Plain.Line(FloorKind.Stopped);
        return new PickerRow(title, Choices, 0, _ => { })
        {
            Detail = detail,
            Picture = new RowPicture.Status(FloorKind.Stopped, Shaded: true),
            Greyed = greyed ?? new Greyed(L10n.T("Always shown: it needs you")),
            Says = greyed is null,
        };
    }
}
