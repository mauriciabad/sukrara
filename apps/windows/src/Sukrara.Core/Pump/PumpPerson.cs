// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;

namespace Sukrara.Core;

/// <summary>What says whose pump a pump source reads (contracts/sources/sources.json <c>pumps</c> <c>of</c>).</summary>
public enum PumpOf
{
    /// <summary>It comes with the glucose source (the same account, site or stream): the same person's.</summary>
    Source,
    /// <summary>An app on the phone: the person's whose phone it is.</summary>
    Device,
    /// <summary>A separate account that follows someone: shown once somebody says it is the person shown
    /// (<see cref="WhosePump"/>).</summary>
    Account,
    /// <summary>Import history: your own.</summary>
    Import,
}

/// <summary>The answer to <i>Is this Lucía's pump?</i> (<see cref="PumpPerson"/>): <paramref name="Same"/> = it is the
/// pump of the person shown then (<paramref name="Shown"/>), else someone else's. It holds for that person
/// alone.</summary>
public sealed record WhosePump(string Shown, bool Same);

/// <summary>Whose glucose shows now, as the pump rule reads it.</summary>
/// <param name="Person">The person (null on a computer, which doesn't ask).</param>
/// <param name="Source">Where it comes from.</param>
/// <param name="Site">The pump id of the Nightscout site read now (null = none).</param>
/// <param name="Shown">The id of the person shown (on a computer the source's own: the wearer's, the account's; null =
/// it can't tell one person from the next, so nothing said of a pump holds).</param>
/// <param name="Answers">The answers given, by pump source id.</param>
public sealed record PumpGlucose(
    Person? Person, SourceKind Source, string? Site = null, string? Shown = null,
    ValueMap<string, WhosePump>? Answers = null)
{
    public ValueMap<string, WhosePump> Answers { get; init; } = Answers ?? ValueMap<string, WhosePump>.Empty;

    public PumpGlucose(
        SourceKind source, string? site = null, string? shown = null, ValueMap<string, WhosePump>? answers = null)
        : this(null, source, site, shown, answers) { }
}

/// <summary>THE rule of whose pump shows (contracts/sources/sources.json <c>pumps</c>, <c>pumpKeying</c>): people act
/// on active insulin, so a pump shows only when it is known to be the person's whose glucose shows. Not known = not
/// shown. <c>PumpHub.State</c> asks it for every source, so no surface can show or alert on another person's.</summary>
public static class PumpPerson
{
    const string Nightscout = "nightscout";
    /// <summary>The followed wearer's pump.</summary>
    public const string Followed = "sukrara";

    /// <summary>A pump source's id before the <c>:</c>.</summary>
    internal static string Base(string pump) => pump.Split(':')[0];

    /// <summary>What says whose pump source <paramref name="pump"/> reads; null = an id the rule doesn't know (never
    /// shown). </summary>
    public static PumpOf? Of(string pump) => Source(pump) != null ? PumpOf.Source : Base(pump) switch
    {
        "aaps" or "omnipod5" => PumpOf.Device,
        "medtrum" => PumpOf.Account,
        "tidepool" or "tandem-source" or "carelink" => PumpOf.Import,
        _ => null,
    };

    /// <summary>The glucose source pump source <paramref name="pump"/> comes with; null = none.</summary>
    public static SourceKind? Source(string pump) => Base(pump) switch
    {
        "minimed" => SourceKind.MiniMed,
        Nightscout => SourceKind.Nightscout,
        Followed => SourceKind.Sukrara,
        _ => null,
    };

    /// <summary>Whether pump source <paramref name="pump"/> is known to be the person's whose glucose shows (null =
    /// nobody's).</summary>
    public static bool Shows(string pump, PumpGlucose? glucose) => glucose != null && Of(pump) switch
    {
        PumpOf.Source => Source(pump) == glucose.Source && (Base(pump) != Nightscout || pump == glucose.Site),
        PumpOf.Import => glucose.Person == Person.Yours,
        PumpOf.Device => glucose.Answers.ContainsKey(pump) ? Said(pump, glucose) == true : glucose.Person == Person.Yours,
        PumpOf.Account => Keyed(pump) && Said(pump, glucose) == true,
        _ => false,
    };

    /// <summary>What was said of <paramref name="pump"/> about the person shown now: theirs (true), someone else's
    /// (false); null = nothing.</summary>
    public static bool? Said(string pump, PumpGlucose glucose) =>
        glucose.Answers.GetValueOrDefault(pump) is { Shown.Length: > 0 } a && a.Shown == glucose.Shown ? a.Same : null;

    /// <summary>Whether Sukrara asks whose pump source <paramref name="pump"/> is (sources.json <c>pumpKeying</c>
    /// <c>asks</c>): an account's until someone answers for the person shown; a pump app's of the phone only when it
    /// was said to be another person's than its owner's and somebody else shows now. It stays hidden
    /// meanwhile.</summary>
    public static bool Asks(string pump, PumpGlucose? glucose) =>
        glucose?.Shown != null && Said(pump, glucose) == null && Of(pump) switch
        {
            PumpOf.Account => Keyed(pump),
            PumpOf.Device => glucose.Answers.ContainsKey(pump),
            _ => false,
        };

    /// <summary><paramref name="answers"/> once somebody says pump source <paramref name="pump"/> is the one's shown
    /// (<paramref name="same"/>) or someone else's. A pump app of the phone that is its owner's keeps no answer: that
    /// is what it is until somebody says otherwise.</summary>
    public static ValueMap<string, WhosePump> Answered(
        ValueMap<string, WhosePump> answers, string pump, Person? person, string shown, bool same) =>
        Of(pump) == PumpOf.Device && same == (person == Person.Yours)
            ? answers.Without(pump) : answers.With(pump, new WhosePump(shown, same));

    /// <summary>A source id that names what it reads (<c>medtrum:1a2b3c4d</c>): the bare id could be
    /// anyone's.</summary>
    static bool Keyed(string pump) => pump.Contains(':') && !pump.EndsWith(':');

    /// <summary>Source <paramref name="source"/>'s id for what it reads (<paramref name="what"/>: a site's root, an
    /// account and whom it follows): one per person, so another's rows never mix into this one's. <c>source:</c> +
    /// FNV-1a 32 of
    /// <paramref name="what"/>, hex.</summary>
    public static string Id(string source, string what)
    {
        var h = 0x811c_9dc5u;
        foreach (var b in Encoding.UTF8.GetBytes(what)) h = unchecked((h ^ b) * 0x0100_0193);
        return $"{source}:{h:x8}";
    }

    /// <summary>Whether a follower takes the wearer's pump of source <paramref name="src"/> (sources.json
    /// <c>relayed</c>): an account's only by the id that says the wearer answered for it (an older version shares the
    /// bare one, unasked). </summary>
    public static bool Relayed(string src) => Of(src) != PumpOf.Account || Keyed(src);
}
