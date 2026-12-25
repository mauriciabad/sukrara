// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A trend's text band (contracts/trend <c>bands.json</c>): one of Nightscout's direction bands (±1 / 2 / 3),
/// as <see cref="TrendRate"/> decides it for a reading (hysteresis, the doubled arrow's hold) or,
/// <c>Trend.FromRate</c>, for a rate with nothing before it. One arrow and one word per band: ↗ rising, ↑ rising fast,
/// ⇈ rising very fast (falling likewise).</summary>
public enum Trend { RisingVeryFast, RisingFast, Rising, Steady, Falling, FallingFast, FallingVeryFast }

public static class Trends
{
    extension(Trend trend)
    {
        /// <summary>mg/dL per minute from which the arrow doubles (⇈ / ⇊).</summary>
        public static double FullScale => 3.0;

        /// <summary>The plain band of a rate with nothing before it (<see cref="TrendRate.PlainBand"/>).</summary>
        public static Trend FromRate(double rate) => Trend.FromBand(TrendRate.PlainBand(rate));

        /// <summary>A band -3 … 3 (<see cref="ReadingTrend.Band"/>; clamped).</summary>
        public static Trend FromBand(int band) => band switch
        {
            >= 3 => Trend.RisingVeryFast,
            2 => Trend.RisingFast,
            1 => Trend.Rising,
            0 => Trend.Steady,
            -1 => Trend.Falling,
            -2 => Trend.FallingFast,
            _ => Trend.FallingVeryFast,
        };

        /// <summary>The band as a number: 3 (⇈) … 0 (→) … -3 (⇊).</summary>
        public int Step => 3 - (int)trend;

        /// <summary>What a screen reader says: "rising fast", "steady".</summary>
        public string Words => trend switch
        {
            Trend.RisingVeryFast => "rising very fast",
            Trend.RisingFast => "rising fast",
            Trend.Rising => "rising",
            Trend.Steady => "steady",
            Trend.Falling => "falling",
            Trend.FallingFast => "falling fast",
            _ => "falling very fast",
        };

        /// <summary>The words for an optional band: "trend unknown" without one.</summary>
        public static string WordsOf(int? band) => band is { } b ? Trend.FromBand(b).Words : "trend unknown";
    }
}
