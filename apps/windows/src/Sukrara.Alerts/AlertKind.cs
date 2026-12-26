// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>The alert kinds of <c>contracts/alerts/SPEC.md</c> §1; the raw values are the <c>k</c> of the settings and
/// the <c>alert</c> event.</summary>
public enum AlertKind
{
    [Raw("very_low")] VeryLow,
    Low,
    High,
    [Raw("very_high")] VeryHigh,
    [Raw("extremely_high")] ExtremelyHigh,
    [Raw("falling_fast")] FallingFast,
    [Raw("rising_fast")] RisingFast,
    [Raw("no_data")] NoData,
}

/// <summary>One notification per group: a new alert of the group replaces the previous one.</summary>
public enum AlertGroup { Level, Rate, [Raw("no_data")] NoData }

/// <summary>What a Mute / Remind less / an episode acts on: lows (low, very low), highs (high, very high, extremely
/// high), falling fast, rising fast, no data. A high's Mute never quiets a low.</summary>
public enum AlertSide
{
    Low,
    High,
    [Raw("falling_fast")] FallingFast,
    [Raw("rising_fast")] RisingFast,
    [Raw("no_data")] NoData,
}

/// <summary>The treatments that quiet alerts: carbs (lows, falling fast) and rapid insulin (highs, rising fast).
/// </summary>
public enum TreatmentKind { Carbs, [Raw("rapid")] RapidInsulin }

/// <summary>The members of the kinds (Swift keeps them inside).</summary>
public static class AlertKinds
{
    extension(AlertKind kind)
    {
        /// <summary>Level kinds by priority: the first that matches wins.</summary>
        public static ValueList<AlertKind> LevelsByPriority => levels;

        public AlertGroup Group => kind switch
        {
            AlertKind.FallingFast or AlertKind.RisingFast => AlertGroup.Rate,
            AlertKind.NoData => AlertGroup.NoData,
            _ => AlertGroup.Level,
        };

        /// <summary>The side a Mute / Remind less and an episode act on.</summary>
        public AlertSide Side => kind switch
        {
            AlertKind.VeryLow or AlertKind.Low => AlertSide.Low,
            AlertKind.High or AlertKind.VeryHigh or AlertKind.ExtremelyHigh => AlertSide.High,
            AlertKind.FallingFast => AlertSide.FallingFast,
            AlertKind.RisingFast => AlertSide.RisingFast,
            _ => AlertSide.NoData,
        };

        /// <summary>Very low and low: the kinds below the range.</summary>
        public bool IsLowSide => kind is AlertKind.VeryLow or AlertKind.Low;

        /// <summary><paramref name="mgdl"/> is in this level kind at <paramref name="threshold"/> (SPEC §1; the card's
        /// ranges, contracts/graph/range/bands.json): low strictly below it (low 70 alerts at 69, 70 is in range), very
        /// low at or below it (very low 55 alerts at 55), the highs at or above it. False for the other
        /// kinds.</summary>
        public bool Reaches(double mgdl, double threshold) => kind switch
        {
            AlertKind.Low => mgdl < threshold,
            AlertKind.VeryLow => mgdl <= threshold,
            AlertKind.High or AlertKind.VeryHigh or AlertKind.ExtremelyHigh => mgdl >= threshold,
            _ => false,
        };

        /// <summary>Severity within a side: moving to a more severe kind alerts at once.</summary>
        public int Severity => kind switch
        {
            AlertKind.VeryLow or AlertKind.VeryHigh => 2,
            AlertKind.ExtremelyHigh => 3,
            _ => 1,
        };

        /// <summary>The treatment that answers it, whatever the mute settings; null for no data.</summary>
        public TreatmentKind? Treatment => kind switch
        {
            AlertKind.VeryLow or AlertKind.Low or AlertKind.FallingFast => TreatmentKind.Carbs,
            AlertKind.NoData => null,
            _ => TreatmentKind.RapidInsulin,
        };

        public string Title => kind switch
        {
            AlertKind.VeryLow => "Very low",
            AlertKind.Low => "Low",
            AlertKind.High => "High",
            AlertKind.VeryHigh => "Very high",
            AlertKind.ExtremelyHigh => "Extremely high",
            AlertKind.FallingFast => "Falling fast",
            AlertKind.RisingFast => "Rising fast",
            _ => "No data",
        };

        /// <summary>The notification headline (SPEC §1): the kind alone, never "glucose" (the owner, 2026-11-14: "it's
        /// obvious it's glucose"). Level alerts acknowledge the answering treatments logged in the episode
        /// (<paramref name="treated"/> 1, or 2 for two or more); highs never suggest more insulin.</summary>
        public string Headline(int treated = 0)
        {
            var title = kind.Title;
            if (treated <= 0 || kind.Group != AlertGroup.Level) return title;
            if (kind.IsLowSide) return title + (treated == 1 ? " · eat more" : " · eat more again");
            return title + (treated == 1 ? " · still after insulin" : " · still after more insulin");
        }
    }

    extension(AlertSide side)
    {
        /// <summary>The side's main kind (a Mute / Remind less shown without an episode).</summary>
        public AlertKind MainKind => side switch
        {
            AlertSide.Low => AlertKind.Low,
            AlertSide.High => AlertKind.High,
            AlertSide.FallingFast => AlertKind.FallingFast,
            AlertSide.RisingFast => AlertKind.RisingFast,
            _ => AlertKind.NoData,
        };
    }

    /// <summary>Sides are processed in raw-value order, so effects in one evaluation come in a fixed order on every
    /// platform (Swift's <c>AlertSide</c> <c>&lt;</c>).</summary>
    public static IEnumerable<T> InSideOrder<T>(this IEnumerable<T> items, Func<T, AlertSide> side) =>
        items.OrderBy(x => side(x).RawValue, StringComparer.Ordinal);

    static readonly ValueList<AlertKind> levels =
        [AlertKind.VeryLow, AlertKind.ExtremelyHigh, AlertKind.VeryHigh, AlertKind.Low, AlertKind.High];
}
