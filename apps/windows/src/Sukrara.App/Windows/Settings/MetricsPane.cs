// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Why a metric isn't on the card (docs/44 Appendix G §4, the owner's Q3; Android <c>MetricNeed</c>;
/// MetricsPane.swift): its readings cover <paramref name="Have"/> of the last <paramref name="Window"/>, and the renderer
/// draws a metric from <paramref name="Need"/> on (its 25 %: <c>SlotNumbers.Need</c>). Settings › Metrics says it in the
/// metric's summary; the card stays the renderer's and says nothing. All in seconds.</summary>
sealed record MetricNeed(double Have, double Window, double Need)
{
    /// <summary><i>Needs more readings: 12 h of the last 7 days, 42 h needed</i>.</summary>
    public string Text => L10n.F(
        $"Needs more readings: {Duration(Have)} of the last {Period(Window)}, {Duration(Need)} needed");

    /// <summary>A coverage as the person reads it: whole hours up to three days (<i>12 h</i>, <i>42 h</i>), then days (<i>8
    /// days</i>).</summary>
    static string Duration(double seconds)
    {
        var hours = Num.Int(seconds / 3600);
        return hours < 72 ? Durations.Text(hours * 60) : Days(seconds);
    }

    /// <summary>The metric's window: hours under a day (<i>12 h</i>), else days (<i>7 days</i>).</summary>
    public static string Period(double seconds) =>
        seconds < 86_400 ? Durations.Text(Num.Int(seconds / 60)) : Days(seconds);

    static string Days(double seconds) => SetTypeLook.Days(Num.Int(seconds / 86_400));
}

/// <summary>The metrics, each with options of its own (docs/39): always three (Android's <c>MetricSlot</c>).</summary>
enum MetricSlot { Main, Second, Third }

static class MetricSlots
{
    extension(MetricSlot slot)
    {
        public string Title => slot switch
        {
            MetricSlot.Main => L10n.T("Main metric"),
            MetricSlot.Second => L10n.T("Second metric"),
            _ => L10n.T("Third metric"),
        };

        /// <summary>What choosing active insulin on another metric's page says while this one has it.</summary>
        public string Swap => slot switch
        {
            MetricSlot.Main => L10n.T("It's the main metric now: choosing it here swaps the two"),
            MetricSlot.Second => L10n.T("It's the second metric now: choosing it here swaps the two"),
            _ => L10n.T("It's the third metric now: choosing it here swaps the two"),
        };

        /// <summary>The main metric is never dimmed: it's the one at full strength.</summary>
        public bool Dims => slot != MetricSlot.Main;

        /// <summary>Why a period can't be another metric's: this one, of its kind, shows it.</summary>
        public string Taken => slot switch
        {
            MetricSlot.Main => L10n.T("Your main metric shows this already"),
            MetricSlot.Second => L10n.T("Your second metric shows this already"),
            _ => L10n.T("Your third metric shows this already"),
        };
    }

    extension(GraphConfig g)
    {
        /// <summary>These metrics (by the pump while not chosen) with the one at <paramref name="slot"/> replaced by
        /// <paramref name="r"/>. Active insulin is one of them once: choosing it where another has it swaps the two (Android
        /// <c>withMetric</c>).</summary>
        public GraphConfig WithMetric(MetricSlot slot, RingSpec r, bool sendsIob)
        {
            RingSpec[] all = [.. g.Metrics(sendsIob)];
            var had = r.Kind == SlotKind.Iob ? Array.FindIndex(all, x => x.Kind == SlotKind.Iob) : -1;
            if (had >= 0) all[had] = all[(int)slot];
            all[(int)slot] = r;
            return g with { Slots = [.. all] };
        }
    }

    extension(ValueList<RingSpec> metrics)
    {
        /// <summary>The metric at <paramref name="slot"/> showing <paramref name="kind"/>. A period the kind can't have
        /// becomes its default (a GMI needs a week at least), and one another metric shows already the first of the usual ones
        /// that is free: a metric is never there twice.</summary>
        public RingSpec Showing(SlotKind kind, MetricSlot slot)
        {
            if (kind == SlotKind.Iob) return RingSpec.Insulin;
            var r = metrics[(int)slot];
            var format = GraphConfig.WindowSpec(kind);
            double[] windows =
            [
                r.Window, format.Default, .. GraphConfig.DefaultSlots.Select(s => s.Window), .. format.Presets,
            ];
            return r with
            {
                Kind = kind,
                Window = windows.Where(format.Valid).FirstOrDefault(
                    w => metrics.Shows(kind, w, but: slot) is null, format.Default),
            };
        }

        /// <summary>The metric other than <paramref name="but"/> that shows <paramref name="kind"/> over
        /// <paramref name="window"/>.</summary>
        public MetricSlot? Shows(SlotKind kind, double window, MetricSlot but)
        {
            foreach (var slot in MetricSlot.AllCases)
                if (slot != but && metrics[(int)slot] is var m && m.Kind == kind && m.Window == window) return slot;
            return null;
        }
    }

    extension(SettingsModel model)
    {
        /// <summary>The three metrics in use, by rank.</summary>
        public ValueList<RingSpec> Metrics => model.Graph.Metrics(model.SendsIob);

        public void SetMetric(MetricSlot slot, RingSpec r)
        {
            var sends = model.SendsIob;
            model.UpdateGraph(g => g.WithMetric(slot, r, sends));
        }
    }
}

/// <summary>The words the metrics share.</summary>
static class MetricWords
{
    /// <summary>"Time in range · 1 day"; active insulin is always now: its name alone.</summary>
    public static string Summary(RingSpec r) =>
        r.Kind == SlotKind.Iob ? Name(SlotKind.Iob) : $"{Name(r.Kind)} · {MetricNeed.Period(r.Window)}";

    public static string Name(SlotKind k) => k switch
    {
        SlotKind.Iob => L10n.T("Active insulin"),
        SlotKind.Tir => L10n.T("Time in range"),
        SlotKind.Gmi => L10n.T("GMI"),
        SlotKind.Average => L10n.T("Average glucose"),
        _ => L10n.T("Variability"),
    };

    /// <summary>One line on what a kind is, with its goal (the gauge's tick).</summary>
    public static string Detail(SlotKind k, GlucoseUnit unit) => k switch
    {
        SlotKind.Iob => L10n.T("Insulin still working, as your pump counts it"),
        SlotKind.Tir => L10n.T("A ring of the time in each range"),
        SlotKind.Gmi => L10n.F($"The A1c your average points to · goal: under {Percent.Text(7)}"),
        // the consensus goal the gauge's tick marks (`Goal.Average`, 154 mg/dL)
        SlotKind.Average => L10n.F($"The mean of your readings · goal: under {unit.Format(154)} {unit.Symbol}"),
        _ => L10n.F($"How much your glucose swings · goal: {Percent.Text(36)} or less"),
    };

    /// <summary><i>Metrics shown</i>'s choices: none to all three.</summary>
    public static readonly ValueList<int> Choices = [.. Enumerable.Range(0, MetricSlot.AllCases.Count + 1)];

    /// <summary>One of them by its number, with what it leaves.</summary>
    public static (string Title, string Detail) Shown(int n) => n switch
    {
        0 => (L10n.T("None"), L10n.T("Only your glucose")),
        1 => (L10n.T("Only 1"), L10n.T("The main one")),
        2 => (L10n.T("Up to 2"), L10n.T("The main and the second")),
        _ => (L10n.T("Up to 3"), L10n.T("All of them")),
    };

    /// <summary><i>Metrics shown</i>'s row: "Up to 3, as many as fit".</summary>
    public static string ShownRow(GraphConfig g)
    {
        var name = Shown(g.MetricsShown).Title;
        return g.MetricsShown switch
        {
            < 1 => Shown(0).Detail,
            1 => name,
            _ => g.MetricsSmaller ? L10n.F($"{name}, smaller when they don't fit") : L10n.F($"{name}, as many as fit"),
        };
    }

    /// <summary><i>Metrics order</i>'s row.</summary>
    public static string OrderRow(GraphConfig g) => (g.MainLeft, g.TemporaryBefore) switch
    {
        (false, false) => L10n.T("Main on the right, temporary ones after it"),
        (false, true) => L10n.T("Main on the right, temporary ones before it"),
        (true, false) => L10n.T("Main on the left, temporary ones after it"),
        _ => L10n.T("Main on the left, temporary ones before it"),
    };
}

/// <summary>Settings › Metrics (Android's Metrics page, the same rows in the same order): what stands beside the glucose on
/// every card. The preview; the main, second and third metric; the temporary ones, the pump's status and the last treatment;
/// how many show and in which order. Each row has its picture, by the renderer, and opens its page.</summary>
static class MetricsPane
{
    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        return new SettingsForm(
        [
            model.Preview(new ExampleCard.Picture.Card(model.SendsIob)),
            .. SharedSections.SettingsFrom(model),
            new SettingsSection([.. MetricSlot.AllCases.Select(slot =>
            {
                var r = model.Metrics[(int)slot];
                return SharedSections.Link(model, new SettingsPage.Metric(slot), Summary(model, r)) with
                {
                    Picture = model.MetricPicture(new ExampleCard.Picture.Metric(r, Rank: (int)slot)),
                };
            })]) { Title = L10n.T("Your metrics") },
            Temporary(model),
            new SettingsSection(
            [
                SharedSections.Link(model, new SettingsPage.MetricsShown(), MetricWords.ShownRow(model.Graph)),
                SharedSections.Link(model, new SettingsPage.MetricsOrder(), MetricWords.OrderRow(model.Graph)),
            ]) { Title = L10n.T("All metrics") },
            SharedSections.Reset(
                L10n.T("Reset metrics…"),
                model.Mirrored ?? Greyed.Unless(model.MetricsChanged, L10n.T("Nothing to reset")),
                () => host.Ask(new Question(
                    L10n.T("Reset the metrics?"),
                    L10n.T(
                        "The metrics, which ones show and in which order, the last treatment and the time in range ring go back to their defaults. Your ranges stay."),
                    [new Question.Answer(L10n.T("Reset"), model.ResetMetrics, Destructive: true)]))),
        ]);
    }

    /// <summary>What a metric shows and its period, and why the card doesn't draw it while its readings are too few.
    /// </summary>
    static string Summary(SettingsModel model, RingSpec r) =>
        r.Kind != SlotKind.Iob && model.Need(r.Window) is { } n
            ? $"{MetricWords.Summary(r)}\n{new MetricNeed(n.Have, r.Window, n.Need).Text}" : MetricWords.Summary(r);

    static SettingsSection Temporary(SettingsModel model) => new(
    [
        SharedSections.Link(model, new SettingsPage.PumpStatus(), L10n.T("Insulin suspended or stopped, and modes")) with
        {
            Greyed = model.PumpNeeds, Picture = model.MetricPicture(new ExampleCard.Picture.Status(OverrideKind.Paused)),
        },
        SharedSections.Link(
            model, new SettingsPage.LastTreatment(), model.SendsIob
                ? L10n.T("For a while after you log carbs") : L10n.T("For a while after you log insulin or carbs")) with
        {
            Value = NumberSettingRow.OnOff(model.Graph.LastOn),
            Picture = model.MetricPicture(new ExampleCard.Picture.LastLogged(model.SendsIob)),
        },
    ])
    { Title = L10n.T("Temporary metrics") };
}
