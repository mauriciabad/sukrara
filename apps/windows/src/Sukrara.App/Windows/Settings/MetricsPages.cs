// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

// The pages inside Settings › Metrics (MetricsPages.swift).

/// <summary>A metric's page (Metrics › Main metric, …): <i>What it shows</i>, one click each, with its picture and what it is
/// (active insulin needs a pump that sends it; where another metric has it, choosing it swaps the two); <i>Only this
/// metric</i>: its period (the kind's own choices: a GMI from a week; never one another metric of its kind has; active
/// insulin is always now) and dimmed (never the main one); <i>How it looks</i>: the door to the looks all metrics
/// share.</summary>
static class MetricPage
{
    public static SettingsForm Form(SettingsModel model, MetricSlot slot)
    {
        // enough metrics to see this one, the third smaller than the panel would
        var g = model.Graph;
        var shown = g with
        {
            MetricsShown = Math.Max(g.MetricsShown, (int)slot + 1),
            MetricsSmaller = slot == MetricSlot.Third || g.MetricsSmaller,
        };
        var sections = new List<SettingsSection>
        {
            model.Preview(new ExampleCard.Picture.Card(model.SendsIob), shown, note: Note(model, slot)),
            Kind(model, slot),
            OnlyThis(model, slot),
        };
        // the report's numbers have no look to set
        if (model.Metrics[(int)slot].Kind is SlotKind.Iob or SlotKind.Tir) sections.Add(Looks(model, slot));
        return new SettingsForm([.. sections]);
    }

    /// <summary>Where it shows, when the panel doesn't show it.</summary>
    static string? Note(SettingsModel model, MetricSlot slot)
    {
        var g = model.Graph;
        if ((int)slot >= g.MetricsShown)
            return L10n.F(
                $"It doesn't show in the panel now. Metrics shown: {MetricWords.Shown(g.MetricsShown).Title}");
        var fits = ExampleCard.Fits(g, pump: model.SendsIob, CardSurface.SettingsExample);
        return slot == MetricSlot.Third && fits < MetricSlot.AllCases.Count && !g.MetricsSmaller
            ? L10n.F($"The panel fits {fits}. The third shows where there is room, as in the window.") : null;
    }

    static SettingsSection Kind(SettingsModel model, MetricSlot slot)
    {
        var all = model.Metrics;
        var now = all[(int)slot];
        var needs = model.InsulinNeeds;
        // the metric that has active insulin now, if another one does
        var swap = MetricSlot.AllCases.Where(s => s != slot && all[(int)s].Kind == SlotKind.Iob)
            .Select(s => s.Swap).FirstOrDefault();
        return new SettingsSection(
        [
            OptionsRow.Of(L10n.T("What it shows"), SlotKind.AllCases, k => new RowOption(MetricWords.Name(k))
            {
                Detail = k == SlotKind.Iob && needs is null && swap != null ? swap : MetricWords.Detail(k, model.Unit),
                Greyed = k == SlotKind.Iob ? needs : null,
                Pictures =
                [
                    model.MetricPicture(new ExampleCard.Picture.Metric(k == now.Kind ? now : all.Showing(k, slot))),
                ],
            }, now.Kind, k => model.SetMetric(slot, all.Showing(k, slot))) with
            {
                Titled = false, Greyed = model.Mirrored, Says = false, Before = true, Settings = ["graph.slots"],
            },
        ])
        { Title = L10n.T("What it shows") };
    }

    static SettingsSection OnlyThis(SettingsModel model, MetricSlot slot)
    {
        var all = model.Metrics;
        var now = all[(int)slot];
        var insulin = now.Kind == SlotKind.Iob;
        var noDim = Greyed.Unless(slot.Dims, L10n.T("The main metric is never dimmed"))
            ?? Greyed.Unless(!insulin, L10n.T("Active insulin is never dimmed"));
        var detail = L10n.T("The days it counts, up to now");
        return new SettingsSection(
        [
            insulin
                ? new TextRow(L10n.T("Period"))
                {
                    Detail = detail, Value = "–", Greyed = new Greyed(L10n.T("Active insulin is always now")),
                }
                : new NumberRow(
                    L10n.T("Period"), GraphConfig.WindowSpec(now.Kind), now.Window,
                    w => model.SetMetric(slot, now with { Window = w }))
                {
                    Detail = detail, From = model.Editable ? null : model.MirrorSource,
                    Refuse = w => all.Shows(now.Kind, w, but: slot)?.Taken, Settings = ["graph.slots"],
                },
            new SwitchRow(
                L10n.T("Dimmed"), now.Faded && noDim is null, on => model.SetMetric(slot, now with { Faded = on }))
            {
                Detail = L10n.T("Lighter than the main metric"), Greyed = noDim ?? model.Mirrored, Says = noDim != null,
                Settings = ["graph.slots"],
            },
        ])
        { Title = L10n.T("Only this metric") };
    }

    /// <summary><i>How it looks</i>, after what the metric shows: the page its looks are on.</summary>
    static SettingsSection Looks(SettingsModel model, MetricSlot slot) => new(
    [
        model.Metrics[(int)slot].Kind == SlotKind.Iob
            ? SharedSections.Link(model, new SettingsPage.InsulinShape(), InsulinShapePage.Summary(model.Graph.Pump))
            : SharedSections.Link(model, new SettingsPage.Ring(), Shared(model, slot)),
    ])
    { Title = L10n.T("How it looks") };

    /// <summary>Which other metrics have the same ring.</summary>
    static string Shared(SettingsModel model, MetricSlot slot)
    {
        var all = model.Metrics;
        MetricSlot[] others = [.. MetricSlot.AllCases.Where(s => s != slot && all[(int)s].Kind == SlotKind.Tir)];
        return others switch
        {
            [] => L10n.T("Number, rewards and colours"),
            [MetricSlot.Main] => L10n.T("Number, rewards and colours. Your main metric has the same"),
            [MetricSlot.Second] => L10n.T("Number, rewards and colours. Your second metric has the same"),
            [_] => L10n.T("Number, rewards and colours. Your third metric has the same"),
            _ => L10n.T("Number, rewards and colours. The same for your three metrics"),
        };
    }
}

/// <summary>Metrics › Pump status: which of the pump's statuses show beside the glucose while they last, each with its
/// picture and what it means. Insulin stopped always shows; what the connected pump never sends is greyed under <i>On other
/// pumps</i>.</summary>
static class PumpStatusPage
{
    /// <summary>What every pump with an auto mode can say.</summary>
    static readonly ValueList<OverrideKind> first =
        [OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.Less];

    public static SettingsForm Form(SettingsModel model)
    {
        var needs = model.PumpNeeds;
        var source = model.PumpState().Source;
        var words = PumpWords.Of(source?.Model);
        var sent = source is null ? null : PumpWords.Sends(source);
        ValueList<OverrideKind> all = [.. first, .. PumpLook.StatusOptions.Where(k => !first.Contains(k))];
        var (mine, others) = (all.Where(k => sent?.Contains(k) ?? true), all.Where(k => sent?.Contains(k) == false));
        var why = new Greyed(PumpWords.NotSent(model.PumpName));
        var sections = new List<SettingsSection>
        {
            model.Preview(
                new ExampleCard.Picture.Card(Pump: true, ExampleCard.Moment.Suspended), yoursGreyed: needs),
        };
        sections.AddRange(SharedSections.ChoosePump(model));
        sections.Add(new SettingsSection(
        [
            Row(model, OverrideKind.Stopped, words, needs),
            .. mine.Select(k => Row(model, k, words, needs ?? model.Mirrored)),
        ])
        { Title = L10n.T("Shows beside your glucose while it lasts") });
        if (others.Any())
            sections.Add(new SettingsSection([.. others.Select(k => Row(model, k, PumpWords.Plain, why))])
            {
                Title = L10n.T("On other pumps"),
                Greyed = why,
            });
        sections.Add(SharedSections.SeeAlso(
            SharedSections.Link(model, new SettingsPage.MetricsOrder(), MetricsOrderPage.Temporary(model.Graph)),
            SharedSections.Link(model, SettingsPane.Graph, L10n.T("The same on the pump status line"))));
        return new SettingsForm([.. sections]);
    }

    static SwitchRow Row(SettingsModel model, OverrideKind kind, PumpWords words, Greyed? greyed)
    {
        var (title, detail) = words.Status(kind);
        var stopped = kind == OverrideKind.Stopped;
        var always = stopped && greyed is null ? new Greyed(L10n.T("Always shown: it needs you")) : null;
        return new SwitchRow(
            title, stopped || model.Graph.Pump.Statuses.Contains(kind), on => model.UpdatePump(p => p with
            {
                Statuses = on ? p.Statuses.With(kind) : p.Statuses.Without(kind),
            }))
        {
            Id = kind.RawValue,
            Detail = detail,
            Greyed = greyed ?? always,
            Says = always != null,
            Picture = model.MetricPicture(
                new ExampleCard.Picture.Status(kind, kind == OverrideKind.Less ? words.Less : null)),
            Settings = ["pump.statusMetrics"],
        };
    }
}

/// <summary>Metrics › Last treatment: its main switch, and how long rapid insulin and carbs show (greyed while it's off;
/// rapid insulin with a pump too: its boluses are in active insulin).</summary>
static class LastTreatmentPage
{
    public static SettingsForm Form(SettingsModel model)
    {
        var shown = model.Graph.LastShown;
        var off = model.Mirrored ?? Greyed.BySwitch(model.Graph.LastOn);
        var inPump = Greyed.Unless(!model.SendsIob, L10n.T("Your boluses are already in active insulin"));
        return new SettingsForm(
        [
            model.Preview(new ExampleCard.Picture.Card(model.SendsIob, ExampleCard.Moment.Treated)),
            new SettingsSection(
            [
                new SwitchRow(
                    L10n.T("Show the last treatment"), model.Graph.LastOn,
                    on => model.UpdateGraph(g => g with { LastOn = on }))
                {
                    Detail = L10n.T("How long ago it was and how much. The ring is what's left of its automatic mute."),
                    Greyed = model.Mirrored, Says = false, Settings = ["graph.last"],
                },
            ]) { Id = "main" },
            new SettingsSection(
            [
                new NumberRow(
                    L10n.T("Rapid insulin"), SettingsSpec.RapidHours, shown.Rapid / 3600,
                    h => model.UpdateGraph(g => g with { LastShown = g.LastShown with { Rapid = h * 3600 } }))
                {
                    Detail = L10n.T("About as long as it works"), Greyed = inPump ?? off, Says = inPump != null,
                    Settings = ["graph.lastRapidHours"],
                },
                new NumberRow(
                    L10n.T("Carbs"), SettingsSpec.CarbsHours, shown.Carbs / 3600,
                    h => model.UpdateGraph(g => g with { LastShown = g.LastShown with { Carbs = h * 3600 } }))
                {
                    Detail = L10n.T("At most: a small amount shows for less time"), Greyed = off, Says = false,
                    Settings = ["graph.lastCarbsHours"],
                },
            ])
            {
                Title = L10n.T("How long it shows"),
                Footer = L10n.T("Long-acting insulin and notes show on the graph, not here."),
            },
            SharedSections.SeeAlso(SharedSections.Link(
                model, new SettingsPage.MetricsOrder(), MetricsOrderPage.Temporary(model.Graph))),
        ]);
    }
}

/// <summary>Metrics › Metrics shown: how many, what happens when they don't fit, and the widgets' own.</summary>
static class MetricsShownPage
{
    public static SettingsForm Form(SettingsModel model)
    {
        var iob = model.SendsIob;
        var g = model.Graph;
        return new SettingsForm(
        [
            model.Preview(new ExampleCard.Picture.Card(iob)),
            new SettingsSection(
            [
                OptionsRow.Of(L10n.T("In the panel"), MetricWords.Choices, n => new RowOption(MetricWords.Shown(n).Title)
                {
                    Detail = MetricWords.Shown(n).Detail,
                    Pictures =
                    [
                        model.HeaderPicture(
                            new ExampleCard.Picture.Header(iob), g with { MetricsShown = n, MetricsSmaller = false }, 320),
                    ],
                }, g.MetricsShown, n => model.UpdateGraph(x => x with { MetricsShown = n })) with
                {
                    Titled = false, Greyed = model.Mirrored, Says = false, Settings = ["graph.metricsCount"],
                },
            ]) { Title = L10n.T("In the panel") },
            new SettingsSection(
            [
                OptionsRow.Of(L10n.T("When they don't fit"), [false, true], smaller => new RowOption(
                    smaller ? L10n.T("Make them smaller") : L10n.T("Show fewer"))
                {
                    Detail = smaller
                        ? L10n.T("All show, with your glucose smaller too") : L10n.T("Your glucose stays big"),
                    Mark = smaller ? null : L10n.T("Recommended"),
                    Pictures =
                    [
                        model.HeaderPicture(
                            new ExampleCard.Picture.Header(iob, All: false),
                            g with { MetricsShown = 3, MetricsSmaller = smaller }, 220),
                    ],
                }, model.MetricsSmaller, smaller => model.MetricsSmaller = smaller) with
                {
                    Titled = false, Settings = ["graph.metricsFit"],
                },
            ]) { Title = L10n.T("When they don't fit") },
            WidgetsSection.Of(
                model, MetricWords.Choices, n => MetricWords.Shown(n).Title, g.MetricsShown, model.WidgetsMetrics,
                n => model.WidgetsMetrics = n, "graph.metricsCount.place"),
        ]);
    }
}

/// <summary>Metrics › Metrics order: the main metric on the right or beside the glucose, the temporary ones after it or
/// before it. The preview shows them all at once, with a temporary one, whatever fits on the card: the order is what it is
/// about.</summary>
static class MetricsOrderPage
{
    /// <summary>Where the temporary metrics stand now, for the rows that lead here.</summary>
    internal static string Temporary(GraphConfig g) =>
        g.TemporaryBefore ? L10n.T("Before the main metric") : L10n.T("After the main metric");

    public static SettingsForm Form(SettingsModel model)
    {
        var iob = model.SendsIob;
        var picture = new ExampleCard.Picture.Header(
            iob, iob ? ExampleCard.Moment.Suspended : ExampleCard.Moment.Treated);
        var fits = ExampleCard.Fits(model.Graph, pump: iob, CardSurface.SettingsExample);
        var everything = model.Graph with { MetricsShown = MetricSlot.AllCases.Count };
        return new SettingsForm(
        [
            model.Preview(
                picture, everything, note: fits < MetricSlot.AllCases.Count
                    ? L10n.F($"All of them, to see the order. The panel fits {fits}.")
                    : L10n.T("All of them, to see the order.")),
            new SettingsSection(
            [
                OptionsRow.Of(L10n.T("Main metric"), [false, true], left => new RowOption(
                    left ? L10n.T("On the left") : L10n.T("On the right"))
                {
                    Detail = left
                        ? L10n.T("Beside your glucose, the others to its right") : L10n.T("The others to its left"),
                    Pictures = [model.HeaderPicture(picture, everything with { MainLeft = left }, 360)],
                }, model.Graph.MainLeft, left => model.UpdateGraph(g => g with { MainLeft = left })) with
                {
                    Titled = false, Greyed = model.Mirrored, Says = false, Settings = ["graph.metricsSide"],
                },
            ]) { Title = L10n.T("Main metric") },
            new SettingsSection(
            [
                OptionsRow.Of(L10n.T("Temporary metrics"), [false, true], before => new RowOption(
                    before ? L10n.T("Before the main metric") : L10n.T("After the main metric"))
                {
                    Detail = before
                        ? L10n.T("The main one moves aside while it lasts") : L10n.T("Between the main and the second"),
                    Pictures = [model.HeaderPicture(picture, everything with { TemporaryBefore = before }, 360)],
                }, model.Graph.TemporaryBefore,
                    before => model.UpdateGraph(g => g with { TemporaryBefore = before })) with
                {
                    Titled = false, Greyed = model.Mirrored, Says = false, Settings = ["graph.temporaryPlace"],
                },
            ])
            {
                Title = L10n.T("Temporary metrics"),
                Footer = model.HasPump
                    ? L10n.T(
                        "Temporary metrics are your pump's status and your last treatment. When there's no room for all, they take the place of the last metric, never of active insulin.")
                    : L10n.T(
                        "The temporary metric is your last treatment. When there's no room for all, it takes the place of the last metric."),
            },
        ]);
    }
}

/// <summary>Time in range ring (from a metric that shows one): how every time in range ring looks: what its number counts,
/// the rewards, the colour order (drag, with its own reset).</summary>
static class TirRingPage
{
    public static SettingsForm Form(SettingsModel model)
    {
        var g = model.Graph;
        return new SettingsForm(
        [
            model.Preview(new ExampleCard.Picture.Card(model.SendsIob), note: Users(model)),
            new SettingsSection(
            [
                OptionsRow.Of(L10n.T("Number in the ring"), [TirRange.InRange, TirRange.Tight], r => new RowOption(
                    r == TirRange.Tight ? L10n.T("Very good") : L10n.T("In range"))
                {
                    Detail = Span(g.Bands, r, model.Unit),
                }, g.RingRange, r => model.UpdateGraph(x => x with { RingRange = r })) with
                {
                    Titled = false, Greyed = model.Mirrored, Says = false, Settings = ["graph.ringRange"],
                },
            ]) { Title = L10n.T("Number in the ring") },
            new SettingsSection(
            [
                new SwitchRow(L10n.T("Rewards"), g.RingMarks, on => model.UpdateGraph(x => x with { RingMarks = on }))
                {
                    Detail = L10n.F(
                        $"Laurel from {Percent.Text(90)}, flowers from {Percent.Text(95)}, crown at {Percent.Text(100)}"),
                    Greyed = model.Mirrored, Says = false, Settings = ["graph.ringMarks"],
                },
                new PictureRow(L10n.T("Rewards"), new RowPicture.Rewards(g, model.Unit)) { Id = "rewards" },
            ]) { Id = "rewards" },
            new SettingsSection(
            [
                new OrderRow(L10n.T("Colour order"), g.RingOrder, o => model.UpdateGraph(x => x with { RingOrder = o }))
                {
                    Greyed = model.Mirrored, Says = false, Settings = ["graph.ringOrder"],
                },
            ])
            {
                Title = L10n.T("Colour order"),
                Footer = L10n.T(
                    "The ring's colours clockwise from 12 o'clock. Drag a range to move it, or right-click it for Move up and Move down."),
                Buttons =
                [
                    new Act(L10n.T("Reset order"), model.ResetRingOrder)
                    {
                        Greyed = model.Mirrored ?? Greyed.Unless(model.RingOrderChanged, L10n.T("Nothing to reset")),
                    },
                ],
            },
            SharedSections.SeeAlso(SharedSections.Link(model, SettingsPane.Readings, L10n.T("The ranges it counts"))),
        ]);
    }

    /// <summary>"70–179 mg/dL": the values the number counts.</summary>
    static string Span(Bands b, TirRange r, GlucoseUnit unit) =>
        $"{unit.Format(b.Low)}–{unit.Format(r == TirRange.Tight ? b.Tight : b.High - 1)} {unit.Symbol}";

    /// <summary>Whose ring it is.</summary>
    static string Users(SettingsModel model)
    {
        var all = model.Metrics;
        MetricSlot[] rings = [.. MetricSlot.AllCases.Where(s => all[(int)s].Kind == SlotKind.Tir)];
        return rings switch
        {
            [] => L10n.T("None of your metrics shows time in range now."),
            [MetricSlot.Main] => L10n.T("Your main metric uses it."),
            [MetricSlot.Second] => L10n.T("Your second metric uses it."),
            [_] => L10n.T("Your third metric uses it."),
            [MetricSlot.Main, MetricSlot.Second] =>
                L10n.T("Your main and second metrics use it: what you change here changes in both."),
            [MetricSlot.Main, _] =>
                L10n.T("Your main and third metrics use it: what you change here changes in both."),
            [_, _] => L10n.T("Your second and third metrics use it: what you change here changes in both."),
            _ => L10n.T("All your metrics use it: what you change here changes in the three."),
        };
    }
}
