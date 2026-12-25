// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Testing;

/// <summary>The C# alert engine is only the way back until the Kotlin logic has the rules for a PC that sleeps, has passed a
/// night on a real PC and the card is settled (docs/67); then it is deleted. <b>Going back to it means catching up with this
/// list first.</b>
/// <para>It stopped with the timelines of 670673308 (2026-12-24). A later one that it plays as it is, it plays; every other is
/// Android's Kotlin's alone and is named here: one that is neither fails <c>ScenarioTests</c>, so leaving a rule out is decided
/// each time.</para></summary>
public static class KotlinsAlone
{
    /// <summary>How many timelines the C# engine runs: the 308 of the day it stopped, 9 later ones that asked nothing new
    /// of it (#385: the night's hours by day, by night and after a journey, a clock ahead; #382: a high from before the clock
    /// was set back), the 21 of a start after a while (#406, absence.txt) and the 7 of the first night (#405, night.txt), which it
    /// has learned.</summary>
    public const int Runs = 345;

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

        // #385: a follower's Mute counts by its own clock, whatever the wearer's says
        "The follower's clock set back an hour: its Mute lasts as long as it was set for",
        "The follower's clock 5 minutes ahead: its Mute ends when it says",

        // #382: what the unexplained-high checklist keeps moves with a clock that was set back
        "The clock set back two hours: a high that stays is asked about 90 min after the bolus all the same",

        // #395: how long a followed person's alert lasts here when the word that it is over was missed (missed.txt)
        "Their low ended while this device had no connection: the end of Mute all rings nothing",
        "They are still low when Mute all ends: it rings, though their phone rang only once",
        "This device sleeps past the end of Mute all: a low that lasts rings with the first glucose after",
        "This device sleeps past the end of their low and of Mute all: nothing rings",
        "Mute all ends without a connection: their low waits for a glucose that says it lasts",
        "Without a Mute, their low whose end was missed goes with the first glucose back in range",
        "A gap shorter than their repeats: their low stays up, and no ring is lost",
        "With alerts turned off here the end of Mute all rings nothing; turned on again, a low that lasts rings",
        "Their low ends while alerts are turned off here: turned on again, nothing rings",
        "A low of theirs that came while alerts were turned off here rings when they are turned on",
        "Sukrara starts again here: their low is up again without sound, and its repeats ring",
        "Sukrara starts again here with a glucose over 15 minutes old: their low goes",
        "Sukrara starts again here with a glucose over 15 minutes old: their low that lasts is there again once it is known",
        "Mute all ends just after Sukrara started here, with nothing heard yet: their low that is over never rings",
        "Mute all ends just after Sukrara started here, with nothing heard yet: their low that lasts rings once it is known",
        "Remind as usual rings nothing of a low whose end was missed",
        "Unmute rings nothing of a low whose end was missed",
        "Unmute without a connection: their low waits for a glucose that says it lasts",
        "Their low got worse while this device had no connection: the end of Mute all rings what it is now",
        "Their fast fall ended while this device had no connection: the end of Mute all rings nothing",
        "Insulin logged while this device had no connection: the high it quiets doesn't ring when Mute all ends",
        "Nobody answers their very low while alerts are turned off here: turned on again, it rings as that",
    };

    /// <summary>The same for contracts/sources: what a Nightscout site may answer is read by the logic, and the C# of it
    /// (<c>Sukrara.Core/Nightscout</c>) learns nothing new.</summary>
    public static readonly IReadOnlySet<string> SourceCases = new HashSet<string>
    {
        // #384: an answer that can't be what it says
        "something else among the entries is skipped",
        "a glucose, a time or a delta no number can be is none",
        "an amount or a time no number can be: no treatment",
        // #384: a note longer than Sukrara keeps, written on the site
        "a note of 101 bytes arrives cut to 100, never through a character",
        "a note of 101 bytes that comes back, another app's and one of Sukrara's made longer on the site: the same, nothing is written here or there",
    };

    /// <summary>The cases of a file under contracts/sources that the C# reads.</summary>
    public static IEnumerable<Json> KnownCases(Json file) =>
        file.Array("cases").Where(c => !SourceCases.Contains(c.Name));
}
