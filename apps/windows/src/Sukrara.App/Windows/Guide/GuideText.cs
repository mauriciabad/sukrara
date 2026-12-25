// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>The <i>Graph and metrics</i> guide's words: THE guide's (contracts/guide/guide.json <c>en</c>, the Spanish
/// in the Mac's String Catalog; <c>GuideTextTests</c> holds both to it). They are shown as they are: a sentence may
/// hold a "%". </summary>
static class GuideText
{
    /// <summary>The page's title, and the panel's tip's about it.</summary>
    internal const string TitleEnglish = "Graph and metrics";
    public static string Title => L10n.T(TitleEnglish);
    internal const string IntroEnglish = "Made-up examples, with your units and ranges.";
    /// <summary>The page's first line.</summary>
    public static string Intro => L10n.T(IntroEnglish);
    internal const string SummaryEnglish = "Your glucose, and everything beside it and on the graph";
    /// <summary>What the page is (its row in Guides).</summary>
    public static string Summary => L10n.T(SummaryEnglish);
    internal const string TipEnglish =
        "Your glucose, and everything beside it and on the graph, with an example of each.";
    public static string Tip => L10n.T(TipEnglish);

    /// <summary>A section's heading.</summary>
    public static string Section(string id) => L10n.T(SectionEnglish(id));

    /// <summary>An item's sentence, or what a symbol means: Narrator reads it for the picture. null = the symbol's name
    /// says it all.</summary>
    public static string? Sentence(string id) => English(id) is { } key ? L10n.T(key) : null;

    /// <summary>A symbol's name; null = the item isn't a symbol.</summary>
    public static string? Name(string id) => NameEnglish(id) is { } key ? L10n.T(key) : null;

    /// <summary>What Narrator reads of an item: its name and its sentence.</summary>
    public static string Spoken(string id) => string.Join(". ", new[] { Name(id), Sentence(id) }.OfType<string>());

    internal static string SectionEnglish(string id) => id switch
    {
        "rules" => "How to read it",
        "value" => "The value",
        "slots" => "Beside the value",
        "shape" => "Active insulin",
        "chart" => "The graph",
        "marks" => "Treatments",
        "pump-chart" => "Your pump on the graph",
        "states" => "Pump status",
        "pump-marks" => "Marks from your pump",
        "left" => "Time left",
        _ => id,
    };

    /// <summary>A symbol's name in English, its row's in Settings where it has one.</summary>
    internal static string? NameEnglish(string id) => id switch
    {
        "metric-tir" => "Time in range",
        "metric-rewards" => "Rewards",
        "metric-gmi" => "GMI",
        "metric-average" => "Average glucose",
        "metric-cv" => "Variability",
        "metric-iob" => "Active insulin",
        "metric-last" => "Last treatment",
        "mark-rapid" => "Rapid insulin",
        "mark-long" => "Long-acting insulin",
        "mark-carbs" => "Carbs",
        "mark-note" => "Notes",
        "status-stopped" => "Insulin stopped",
        "status-paused" => "Insulin suspended",
        "status-holding" => "Basal at 0",
        "status-limited" => "Auto mode limited",
        "status-manual" => "Manual mode",
        "status-less" => "Less insulin",
        "status-more" => "More insulin",
        "status-sleep" => "Sleep mode",
        "metric-bolus" => "Bolus in progress",
        "metric-extended" => "Extended bolus",
        "mark-unconfirmed" => "Bolus not confirmed",
        "mark-meal-usual" => "Meal announced by size",
        "alarm-stopped" => "Pump alarm: insulin stopped",
        "alarm-signal" => "Pump alarm: no sensor signal",
        "alarm-automation" => "Pump alarm: auto mode needs you",
        "left-sensor" => "Sensor",
        "left-set" => "Infusion set",
        "left-reservoir" => "Reservoir",
        "left-battery" => "Pump battery",
        _ => null,
    };

    /// <summary>An item's sentence in English, or what a symbol means.</summary>
    internal static string? English(string id) => id switch
    {
        "rule-pill" => "A filled label under the value asks you to do something now.",
        "rule-colour" => "Colour never speaks alone: a word, an icon or a shape says the same.",
        "rule-ring" =>
            "A ring ends: it shows the time left. A filled square doesn't: it shows the time since it began.",
        "rule-fill" => "Blue fill is always active insulin: the more insulin, the deeper the blue.",
        "rule-octagon" => "An octagon: the pump isn't working as usual. The status beside it says why.",
        "value" => "Your newest glucose, in its range's colour.",
        "arrow" => "Where it's heading: the steeper the arrow, the faster.",
        "late" => "After a minute and a half, the reading's time shows under it.",
        "old" => "Old: struck through and grey, with a circle instead of the arrow.",
        "no-readings" => "No reading for 20 minutes: the time of the last one.",
        "metric-tir" => "A ring of the time in each range",
        "metric-rewards" => "Laurel from 90%, flowers from 95%, crown at 100%",
        "metric-gmi" => "The A1c your average points to · goal: under 7%",
        "metric-average" => "The mean of your readings",
        "metric-cv" => "How much your glucose swings · goal: 36% or less",
        "metric-iob" => "Insulin still working, as your pump counts it",
        "metric-last" => "How long ago it was and how much. The ring is what's left of its automatic mute.",
        "shape-rate" => "Under the number, what the pump gives now; the shape sharpens as it gives more.",
        "shape-holding" => "Round with 0/h: basal at 0. It's normal.",
        "shape-stopped" => "Insulin stopped: the label says what to fix.",
        "shape-old" => "Grey and struck through: the pump's data is old.",
        "chart-readings" => "Each dot is a reading in its range's colour; the bands are your ranges.",
        "chart-column" => "On the left, each range's share of the graph's hours, as piled dots.",
        "chart-treatments" => "Under it, your treatments. The line is how long alerts stay quiet.",
        "chart-insulin" => "The blue area is the active insulin graph: how much was still working at each moment.",
        "chart-floor" => "Under it, the pump status line shows each status while it lasts.",
        "chart-bands" => "A status can also shade the graph above the line.",
        "status-stopped" => "Something failed, such as a blockage",
        "status-paused" => "You told the pump to stop",
        "status-holding" => "Auto mode gives no basal for a while. It's normal",
        "status-limited" => "Auto mode is on but can't adjust to your glucose",
        "status-manual" => "Auto mode is off: you set the basal",
        "status-less" => "Such as Exercise, Activity or Temp Target",
        "status-more" => "Such as Eating Soon on AAPS",
        "status-sleep" => "For the night, as on Tandem pumps",
        "metric-bolus" => "How much has gone in so far",
        "metric-extended" => "How much is still to go in",
        "mark-unconfirmed" => "The pump didn't say whether it went in",
        "mark-meal-usual" => "The fuller the plate, the bigger the meal",
        "left-sensor" => "Until it ends, then past its end (−9m)",
        "left-set" => "Until you change it",
        "left-reservoir" => "Insulin left, and for how long",
        "left-battery" => "Charge left, and for how long",
        _ => null,
    };
}
