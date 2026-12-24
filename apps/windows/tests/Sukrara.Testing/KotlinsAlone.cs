// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Testing;

/// <summary>The C# alert engine is only the way back until the Kotlin logic has the rules for a PC that sleeps, has passed a
/// night on a real PC and the card is settled (docs/67); then it is deleted. <b>Going back to it means catching up with this
/// list first.</b>
/// <para>It stopped with the timelines of 670673308 (2026-12-24). Every later one is Android's Kotlin's alone and is named
/// here: one that isn't fails <c>ScenarioTests</c>, so leaving a rule out is decided each time.</para></summary>
public static class KotlinsAlone
{
    /// <summary>How many timelines the C# engine runs: those of the day it stopped.</summary>
    public const int Before = 308;

    public static readonly IReadOnlySet<string> Timelines = new HashSet<string>
    {
        // #359: insulin and carbs keep their age whatever the clock does
        "The clock set back an hour after insulin: the highs stay quiet for the rest of its hour",
        "The clock set back an hour after carbs: a low an hour later isn't quiet for them",
        "Carbs an hour old, then the clock set back an hour: they don't pass for new",
        "The clock set back, then a restart: the insulin from before still counts from when it was taken",
        "The clock set back an hour, then right again: insulin from before counts where it was",
        "The clock set back twice: insulin from before still counts from when it was taken",
        "The clock set back an hour and put forward by a little: carbs from before quiet no low when their time comes again",
        "The clock an hour ahead for some minutes, then right: insulin just taken quiets the highs for its hour",
        "The clock an hour ahead for some minutes, then right: carbs just eaten quiet a low for their 15 minutes",
        "Insulin logged while the clock is an hour ahead: right again, it counts from when it was taken",
        "Insulin logged on a clock an hour behind, then put right: it doesn't look an hour old",
        "The date set back by a day: yesterday's dinner at about this time doesn't pass for just eaten",
        "The date set back by a day: nor does yesterday's insulin pass for just taken",
        "Alert me anyway while the clock is set back: right again, the same carbs don't quiet the low any more",
    };
}
