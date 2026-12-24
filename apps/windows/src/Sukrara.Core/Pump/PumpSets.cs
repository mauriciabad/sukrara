// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>The reservoir-jump prompt's first button (<c>first</c> in contracts/pump/cases/sets.json).</summary>
public enum RefillFirst { Site, Reservoir }

/// <summary>How a set sits on the body, in the lists' words (contracts/pump/sets.json <c>kind</c>); <c>Look</c> = its
/// badge on the card.</summary>
public enum SetKind
{
    Straight,
    Angled,
    /// <summary>A steel needle that stays in.</summary>
    Steel,
    /// <summary>A 12 cm tube, for a Mobi worn on the body.</summary>
    Short,
    /// <summary>A patch pump beside its set (Kaleido).</summary>
    ShortPatch,
    /// <summary>No tube: the pump clips onto it and stays.</summary>
    Tubeless,
    /// <summary>No tube, thrown away whole.</summary>
    Pod,
    /// <summary>No tube, a part of it is used again.</summary>
    Patch,
}

public static class SetKinds
{
    extension(SetKind kind)
    {
        public SiteLook Look => kind is SetKind.Pod or SetKind.Patch ? SiteLook.Pod : SiteLook.Set;
    }
}

/// <summary><c>Ended</c>: no longer sold, only the search finds it; <c>Upcoming</c>: announced, in no list.</summary>
public enum SetStatus { Current, Ended, Upcoming }

/// <summary>A set of the catalogue (<see cref="SetCatalog"/>): <paramref name="Days"/> as its maker says,
/// <paramref name="Look"/> = its drawing, <paramref name="Pumps"/> = the model ids it fits.</summary>
public sealed record CatalogSet(
    string Id, string Brand, string Name, int Days, SetKind Kind, string Look, ValueList<string> Pumps, SetStatus Status);

/// <summary>A set she uses (<i>My infusion sets</i>, <c>pump.sets</c>): <paramref name="Id"/> = the catalogue's, or a
/// custom one's (<c>own-…</c>), what a <i>Set changed</i> entry keeps as its <c>St</c>; <paramref name="Days"/> it
/// lasts her.
/// <paramref name="Name"/> and <paramref name="Look"/> only for a custom one.</summary>
public sealed record MySet(string Id, int Days, string? Name = null, string? Look = null);

/// <summary>Her set settings: <paramref name="Sets"/> in her order; empty = none added yet.</summary>
public sealed record SetConfig(ValueList<MySet>? Sets = null)
{
    /// <summary>A custom set's name, at most.</summary>
    public const int NameMax = 40;

    public ValueList<MySet> Sets { get; init; } = Sets ?? [];

    sealed record Wire(string Id, int? Days = null, string? Name = null, string? Look = null);

    /// <summary><c>pump.sets</c> as stored (the Mac's <c>init(json:)</c>). What isn't a set is left out, one by one: an
    /// id nobody knows, a custom one without a name, the same one twice.</summary>
    public static SetConfig FromJson(string json)
    {
        var seen = new HashSet<string>(StringComparer.Ordinal);
        return new SetConfig(
            [.. (Coding.Decode<Wire[]>(json) ?? []).Select(Read).OfType<MySet>().Where(s => seen.Add(s.Id))]);
    }

    static MySet? Read(Wire w)
    {
        var known = PumpSets.Set(w.Id);
        var own = w.Days >= SettingsSpec.SetDays.Min && w.Days <= SettingsSpec.SetDays.Max ? w.Days : null;
        if ((own ?? known?.Days) is not { } days) return null;
        if (known != null) return new MySet(known.Id, days);
        var name = PumpSets.Prefix((w.Name ?? "").Trim(), NameMax);
        if (name.Length == 0 || !PumpSets.IsCustom(w.Id)) return null;
        var look = w.Look is { } l && SetCatalog.CustomLooks.Contains(l) ? l : SetCatalog.CustomLooks[0];
        return new MySet(w.Id, days, name, look);
    }

    /// <summary>What <c>pump.sets</c> keeps ("" = none).</summary>
    public string Json => Sets.Count == 0 ? "" : Coding.Encode(Sets);
}

/// <summary>What a new set change records for her now: the <paramref name="Sets"/> to pick from (hers; with none, the
/// ones the log says, newest first) and the one it starts with, <paramref name="Next"/> (null = no set known: the
/// change has no length).</summary>
public sealed record SetChoice(ValueList<MySet>? Sets = null, string? Next = null)
{
    public ValueList<MySet> Sets { get; init; } = Sets ?? [];

    /// <summary>The length a change of <paramref name="type"/> records; null = not known.</summary>
    public int? Days(string? type) => Sets.FirstOrDefault(s => s.Id == type)?.Days ?? PumpSets.Set(type)?.Days;
}

/// <summary>What the quick actions window's switch calls the set: <i>Set</i>, <i>Pod</i> or <i>Patch</i>
/// (<c>PumpSets.Word</c>).</summary>
public enum SetWord { Set, Pod, Patch }

/// <summary>The quick actions window's two sides (docs/FEATURES.md "Treatments").</summary>
public enum QuickSide { Treatment, Set }

/// <summary>A <i>Set changed</i> entry as the set's rules read it: <paramref name="T"/> epoch s, its type and length
/// (null = not said), <paramref name="Logged"/> = when its version was written (epoch s; 0 = not said).</summary>
public sealed record SiteEntry(
    long T, string? Type = null, int? Days = null, PartBy By = PartBy.Person, bool Deleted = false, long Logged = 0)
{
    /// <summary>A site treatment as an entry (<c>O</c> follower = a follower's tap); null for any other kind.</summary>
    public static SiteEntry? Of(Treatment t) =>
        t.K != Treatment.Kind.Site ? null
        : new(t.T, t.St, t.Sd, t.O == Treatment.Origin.Follower ? PartBy.Follower : PartBy.Person, t.Del, t.U / 1000);
}

/// <summary>The set's rules (contracts/pump/sets.json, cases/sets.json; docs/50 "The infusion set"): the catalogue, the
/// set a change records, the set the card counts from, and when to ask <i>New reservoir: new set too?</i>.</summary>
public static class PumpSets
{
    /// <summary>A custom set's id starts with it; the rest tells her custom sets apart.</summary>
    public const string Own = "own";

    /// <summary>6 h either side of a part the pump reported makes a tap the same change.</summary>
    public const long SameChangeS = 6 * 3600;
    /// <summary>A set started from the hour before a refill on went in with it.</summary>
    public const long WithRefillS = 3600;
    /// <summary>A refill this old is no longer asked about.</summary>
    public const long AskWithinS = 12 * 3600;
    /// <summary>Units rising this much between two statuses are a refill (a source with no refill event).</summary>
    public const double JumpU = 10;

    static readonly Dictionary<string, CatalogSet> byId = SetCatalog.Sets.ToDictionary(s => s.Id, StringComparer.Ordinal);

    /// <summary>The catalogue's set; null for a custom one or an id this version doesn't know.</summary>
    public static CatalogSet? Set(string? id) => id == null ? null : byId.GetValueOrDefault(id);

    public static bool IsCustom(string id) => id == Own || id.StartsWith(Own + "-", StringComparison.Ordinal);

    /// <summary>A new custom set's id (contracts/treatments SPEC <c>st</c>): it says nothing of the set, and no two are
    /// the same.</summary>
    public static string NewCustomId() => $"{Own}-{Guid.NewGuid().ToString("N")[..8]}";

    /// <summary>The first <paramref name="n"/> characters, as a person counts them.</summary>
    internal static string Prefix(string s, int n)
    {
        var starts = StringInfo.ParseCombiningCharacters(s);
        return starts.Length <= n ? s : s[..starts[n]];
    }

    /// <summary>The sets on sale for a pump of <paramref name="model"/>, a model id or a family's (<c>omnipod</c>: a
    /// source that can't tell which); none = the pump isn't known.</summary>
    public static ValueList<CatalogSet> ForPump(string? model) => model == null ? [] :
    [
        .. SetCatalog.Sets.Where(
            s => s.Status == SetStatus.Current
                && s.Pumps.Any(p => p == model || p.StartsWith(model + "_", StringComparison.Ordinal))),
    ];

    /// <summary>The one set a pump of <paramref name="model"/> can have (an Omnipod 5: its pod); null = several, or not
    /// known. </summary>
    public static CatalogSet? Only(string? model) => ForPump(model) is { Count: 1 } sets ? sets[0] : null;

    /// <summary>The sets on sale that aren't <see cref="ForPump"/>'s, by brand in the catalogue's order (<i>Other
    /// brands</i>). </summary>
    public static ValueList<(string Brand, ValueList<CatalogSet> Sets)> Brands(string? model)
    {
        var hers = ForPump(model);
        return [.. SetCatalog.Sets.Where(s => s.Status == SetStatus.Current && !hers.Contains(s))
            .GroupBy(s => s.Brand).Select(g => (g.Key, g.ToValueList()))];
    }

    /// <summary>The search: every word of <paramref name="text"/> in a set's brand or name ("quickset" finds
    /// <i>Quick-set</i>); ended ones last.</summary>
    public static ValueList<CatalogSet> Search(string text)
    {
        static string Squash(string s) => string.Concat(s.ToLowerInvariant().Where(char.IsLetterOrDigit));
        var words = text.Split(' ').Select(Squash).Where(w => w.Length > 0).ToList();
        if (words.Count == 0) return [];
        var found = SetCatalog.Sets.Where(s =>
        {
            var names = Squash(s.Brand) + " " + Squash(s.Name);
            return s.Status != SetStatus.Upcoming && words.All(w => names.Contains(w, StringComparison.Ordinal));
        }).ToList();
        return [.. found.Where(s => s.Status == SetStatus.Current), .. found.Where(s => s.Status == SetStatus.Ended)];
    }

    /// <summary>The badge's icon for a set <paramref name="id"/>, a custom one by its drawing (<c>MySet.Look</c>); null
    /// = an id nobody knows here.</summary>
    public static SiteLook? Look(string? id, SetConfig? config = null)
    {
        if (Set(id) is { } known) return known.Kind.Look;
        return config?.Sets.FirstOrDefault(s => s.Id == id)?.Look is { } drawing
            ? SetCatalog.Sets.FirstOrDefault(s => s.Look == drawing)?.Kind.Look : null;
    }

    /// <summary>The sets her log says, newest first, each with the days it had last.</summary>
    static ValueList<MySet> Logged(IEnumerable<SiteEntry> entries)
    {
        var seen = new HashSet<string>(StringComparer.Ordinal);
        var o = new List<MySet>();
        foreach (var e in entries.Where(e => !e.Deleted).OrderByDescending(e => e.T))
            if (e is { Type: { } type, Days: { } days } && seen.Add(type)) o.Add(new MySet(type, days));
        return [.. o];
    }

    /// <summary>What a change records now for <paramref name="config"/>, after <paramref name="entries"/>: the set used
    /// last if it's one of them, else the first.</summary>
    public static SetChoice Choice(SetConfig config, IReadOnlyList<SiteEntry> entries)
    {
        var sets = config.Sets.Count == 0 ? Logged(entries) : config.Sets;
        var last = entries.Where(e => !e.Deleted).MaxBy(e => e.T)?.Type;
        return new SetChoice(sets, (sets.FirstOrDefault(s => s.Id == last) ?? sets.FirstOrDefault())?.Id);
    }

    /// <summary>The set the card counts from at <paramref name="now"/>: the newest of the source's site
    /// <paramref name="parts"/> and her <paramref name="entries"/>; an entry within <see cref="SameChangeS"/> of a part
    /// the pump reported is that change (the pump's time; her type and length when the entry says a type). Who says no
    /// type has the one a change would record now (<see cref="Choice"/>), if it is of the part's look. Its days: the
    /// entry's own; a part's are hers for that set, else the part's, else the last ones logged or the maker's. No type
    /// and no days: nothing to count to (<c>PumpPart.LifeDays</c> null).</summary>
    public static PumpPart? Site(
        IReadOnlyList<PumpPart> parts, IReadOnlyList<SiteEntry> entries, long now, SetConfig? config = null)
    {
        var hers = config ?? new SetConfig();
        var sites = parts.Where(p => p.Kind == PartKind.Site && p.Start <= now).ToList();
        var mine = entries.Where(e => !e.Deleted && e.T <= now).ToList();
        var part = sites.MaxBy(p => p.Start);
        var entry = mine.MaxBy(e => e.T);
        PumpPart? p;
        SiteEntry? e;
        if (entry != null && (part == null || entry.T >= part.Start))
        {
            p = sites.Where(x => x.By == PartBy.Pump && Math.Abs(x.Start - entry.T) <= SameChangeS).MaxBy(x => x.Start)
                ?? sites.FirstOrDefault(x => x.Start == entry.T);
            e = entry;
        }
        else if (part != null)
        {
            p = part;
            e = part.By == PartBy.Pump
                ? mine.Where(x => Math.Abs(x.T - part.Start) <= SameChangeS).MaxBy(x => x.T) : null;
        }
        else
        {
            return null;
        }
        var choice = Choice(hers, mine);
        var said = e?.Type ?? p?.Type;
        var type = said ?? Guess(p?.Look, choice, hers);
        var days = e?.Days ?? hers.Sets.FirstOrDefault(s => s.Id == type)?.Days ?? (e?.Type == null ? p?.LifeDays : null)
            ?? (type == null ? null : choice.Days(type));
        // a pod that names no type keeps its look
        var look = Look(said, hers) ?? p?.Look ?? Look(type, hers) ?? SiteLook.Set;
        return new PumpPart(PartKind.Site, p?.Start ?? e!.T, look, type, days, p?.By ?? e!.By);
    }

    /// <summary>The set that went in when nobody said which: the next one of <paramref name="choice"/>, of the
    /// <paramref name="look"/> the pump said.</summary>
    static string? Guess(SiteLook? look, SetChoice choice, SetConfig config) =>
        choice.Sets.Select(s => (string?)s.Id).Prepend(choice.Next).OfType<string>()
            .FirstOrDefault(id => look == null || Look(id, config) == look);

    /// <summary><paramref name="parts"/> as a follower gets them: the set she wears now with the type and days her own
    /// settings gave it (<see cref="Site"/>), because a follower's device doesn't have them. Every device then counts
    /// to the same day. </summary>
    public static ValueList<PumpPart> Told(
        IReadOnlyList<PumpPart> parts, IReadOnlyList<SiteEntry> entries, long now, SetConfig config) =>
        Site(parts, entries, now, config) is not { } worn ? parts.ToValueList()
        : [.. parts.Select(p => p.Kind == PartKind.Site && p.Start == worn.Start && p.By == worn.By ? worn : p)];

    /// <summary>Ask <i>New reservoir: new set too?</i> about the <paramref name="refill"/> (epoch s) at
    /// <paramref name="now"/>: newer than the one <paramref name="asked"/> about, no set started from the hour before
    /// it on (<paramref name="site"/> = the set's start), and under 12 h old.</summary>
    public static bool RefillAsk(long now, long refill, long? site, long? asked) =>
        (asked is not { } a || refill > a) && (site is not { } s || s < refill - WithRefillS)
        && now - refill < AskWithinS;

    /// <summary>Which of <paramref name="entries"/> the quick actions window's <i>Set</i> side corrects at
    /// <paramref name="now"/> instead of logging a second change by mistake: the newest one that went in by now, under
    /// <see cref="SameChangeS"/> after it went in or was logged; null = a new one.</summary>
    public static int? Correct(IReadOnlyList<SiteEntry> entries, long now)
    {
        int? newest = null;
        for (var i = 0; i < entries.Count; i++)
        {
            if (entries[i].Deleted || entries[i].T > now) continue;
            if (newest is not { } n || entries[i].T > entries[n].T) newest = i;
        }
        return newest is { } at && now - Math.Max(entries[at].T, entries[at].Logged) < SameChangeS ? at : null;
    }

    /// <summary>The side the window opens on: <i>Set</i> only for a new reservoir nobody answered about
    /// (<paramref name="refill"/>), with no change to correct, glucose not <paramref name="low"/>, no alert
    /// <paramref name="ringing"/>, and not opened for a <paramref name="treatment"/>. A due set never opens
    /// it.</summary>
    public static QuickSide Opens(bool refill, bool correcting, bool low, bool ringing, bool treatment) =>
        refill && !correcting && !low && !ringing && !treatment ? QuickSide.Set : QuickSide.Treatment;

    /// <summary>What the switch calls the set: by the pump's <paramref name="model"/>, else by the
    /// <paramref name="look"/> of what is on.</summary>
    public static SetWord Word(string? model, SiteLook? look)
    {
        if (model == null) return look == SiteLook.Pod ? SetWord.Pod : SetWord.Set;
        bool Is(string family) => model.StartsWith(family, StringComparison.Ordinal);
        return Is("omnipod") ? SetWord.Pod : Is("medtrum") || Is("minimed_fit") ? SetWord.Patch : SetWord.Set;
    }

    /// <summary>The prompt's first button: <i>Set changed too</i> on a set of 3 days or less, or with a day or less
    /// <paramref name="left"/>.</summary>
    public static RefillFirst First(int? typeDays, int? left) =>
        typeDays is not { } days || left is not { } l || days <= 3 || l <= 1 ? RefillFirst.Site : RefillFirst.Reservoir;

    /// <summary>A source with no refill event: units rising by <see cref="JumpU"/> or more between two
    /// statuses.</summary>
    public static bool Jumped(double? before, double? after) => after - before >= JumpU;
}
