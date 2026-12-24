// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Whose glucose a source brings in contracts/sources/sources.json (<c>persons</c>) and the sensor-life
/// contract: Android's <i>Whose glucose</i> question. This app doesn't ask it, as the Mac (it never uploads, shares or
/// reminds, so the answer would only change words): its sources are keyed by kind alone (<see cref="SourceSpec"/>),
/// names come from the source.</summary>
public enum Person { Yours, Theirs }

/// <summary>How the source picker groups a source (contracts/sources/sources.json <c>group</c>).</summary>
public enum SourceGroup { Offline, Network, Online, Sukrara }

/// <summary>Where the glucose comes from (schema <c>source.kind</c>), with what it declares in
/// contracts/sources/sources.json: whether this PC gets the data itself (<c>FirstHand</c>) or another Sukrara relays
/// it, whether it works offline, the picker's group, the usual delay and the reading ids it stores. Rules and screens
/// read these, never the id (<c>SourcesTests</c>). The computers' sources only; Android's are its own.</summary>
public enum SourceKind
{
    /// <summary>Sukrara on a phone shares it (over the internet, or Bluetooth nearby): a Sukrara stream.</summary>
    Sukrara,
    /// <summary>Juggluco's web server on the home network (plain http, private addresses).</summary>
    LanJuggluco,
    /// <summary>A Nightscout site (https): glucose and treatments both ways, about 2 minutes late.</summary>
    Nightscout,
    /// <summary>LibreLinkUp, Abbott's follower service the Libre app uploads to (https): glucose about 30 s late and
    /// the sensor's life; no treatments (this PC keeps its own).</summary>
    LibreLinkUp,
    /// <summary>A MiniMed 780G's glucose through CareLink, Medtronic's cloud MiniMed Mobile uploads to (https;
    /// sources.json <c>channels</c>: on a computer only its <c>careLink</c> channel): about 90 s late, 24 h back,
    /// boluses, meals and the sensor's time left (life <c>MaybeEnd</c>).</summary>
    MiniMed,
    /// <summary>Dexcom Share, the server the Dexcom app uploads to for its followers (https, the Dexcom account of the
    /// phone with the sensor): glucose every 5 minutes, about 90 s late, the last 24 hours; nothing of the sensor or
    /// treatments (this PC keeps its own).</summary>
    DexcomShare,
}

public static class SourceKinds
{
    static readonly ValueList<SourceKind> offered = SourceKind.AllCases.Where(k => k.Offered).ToValueList();

    extension(SourceKind kind)
    {
        /// <summary>The picker offers it (every source this app reads).</summary>
        public bool Offered => true;

        /// <summary>The sources the pickers list, in their order.</summary>
        public static ValueList<SourceKind> OfferedCases => offered;

        public bool FirstHand => kind != SourceKind.Sukrara;
        public bool Offline => kind == SourceKind.LanJuggluco;

        public SourceGroup Group => kind switch
        {
            SourceKind.Sukrara => SourceGroup.Sukrara,
            SourceKind.LanJuggluco => SourceGroup.Network,
            _ => SourceGroup.Online,
        };

        public int DelaySeconds => kind switch
        {
            SourceKind.Nightscout => 120,
            SourceKind.LibreLinkUp or SourceKind.MiniMed or SourceKind.DexcomShare => 90,
            _ => 60,
        };

        /// <summary>How often its readings come, declared (sources.json <c>start_every_s</c>; MiniMed: its
        /// <c>careLink</c> channel's), null = none: the cadence a value turns old by until its readings show
        /// it.</summary>
        public int? StartEverySeconds => kind is SourceKind.MiniMed or SourceKind.DexcomShare ? 300 : null;

        public bool Backfill => true;

        public ValueSet<string> Readings => kind switch
        {
            SourceKind.Sukrara => ["relay", "nearby"],
            SourceKind.LanJuggluco => ["juggluco-lan"],
            SourceKind.Nightscout => ["nightscout"],
            SourceKind.LibreLinkUp => ["librelinkup", "librelinkup-graph"],
            SourceKind.MiniMed => ["carelink"],
            _ => ["dexcom-share"],
        };

        /// <summary>What it says of the sensor's life (sources.json <c>life</c>): its start and length, the start only,
        /// a start only when one is logged (a Nightscout site's Sensor Start), or nothing.</summary>
        public SensorLives.Life Life => kind switch
        {
            SourceKind.Sukrara => SensorLives.Life.Full,
            SourceKind.LanJuggluco or SourceKind.LibreLinkUp => SensorLives.Life.Start,
            SourceKind.Nightscout => SensorLives.Life.MaybeStart,
            SourceKind.MiniMed => SensorLives.Life.MaybeEnd,
            _ => SensorLives.Life.None,
        };

        /// <summary>The setting holding the wear length of a source that doesn't say it (sources.json <c>wear</c>; null
        /// = it says it).</summary>
        public WindowsSettings.Number? Wear => kind switch
        {
            SourceKind.LanJuggluco => WindowsSettings.JugglucoWear,
            SourceKind.Nightscout => WindowsSettings.NightscoutWear,
            SourceKind.LibreLinkUp => WindowsSettings.LibreLinkUpWear,
            SourceKind.MiniMed => WindowsSettings.MiniMedWear,
            SourceKind.DexcomShare => WindowsSettings.DexcomWear,
            _ => null,
        };
    }
}

/// <summary>The alert engine's role a <see cref="SourceSpec"/> runs as (Android <c>AlertRole</c>).</summary>
public enum SourceAlertRole
{
    [Raw("WEARER")] Wearer,
    [Raw("FOLLOWER_MIRROR")] FollowerMirror,
    [Raw("FOLLOWER_OWN")] FollowerOwn,
}

/// <summary>THE choice of where the glucose comes from (docs/44), keyed as contracts/sources/sources.json
/// <c>macKeying</c> says. A computer never owns anyone's glucose (it never uploads, shares or reminds), so a source is
/// keyed by its kind alone: <c>Stream</c> = another Sukrara (<i>Settings from</i>, the follow, the mirrored alerts and
/// escalation); every other source runs this PC's own settings and rules.</summary>
public sealed record SourceSpec(SourceKind Kind)
{
    /// <summary>A stored answer; null = not answered.</summary>
    public static SourceSpec? Of(SourceKind? kind) => kind is { } k ? new(k) : null;

    public bool Stream => Kind == SourceKind.Sukrara;

    /// <summary>The alert role: a stream mirrors the wearer's alerts with <i>Settings from: Their settings</i>; every
    /// other case runs this PC's own rules.</summary>
    public SourceAlertRole AlertRole(bool mirrorsWearer) =>
        Stream && mirrorsWearer ? SourceAlertRole.FollowerMirror : SourceAlertRole.FollowerOwn;

    /// <summary>Another Sukrara: what following is.</summary>
    public static readonly SourceSpec Sukrara = new(SourceKind.Sukrara);

    /// <summary>The stored answer (<c>sourceKind</c>); null = not answered (an unknown id too).</summary>
    public static SourceSpec? Stored(SettingsStoring store) =>
        Of(SourceKind.FromRawValue(store.Value(WindowsSettings.SourceKind)));

    /// <summary>Stores the answer; another source clears the manual sensor start (it was set for that source's sensor).
    /// </summary>
    public void Store(SettingsStoring store)
    {
        if (Stored(store)?.Kind != Kind) store.Set(0.0, WindowsSettings.ManualStart);
        store.Set(Kind.RawValue, WindowsSettings.SourceKind);
    }

    /// <summary>No source (left a link with nothing picked): this PC reads nothing until one is picked.</summary>
    public static void Clear(SettingsStoring store) => store.Set("", WindowsSettings.SourceKind);

    /// <summary>What this PC runs on: the answer, else what it is already set up to read (following someone → another
    /// Sukrara), so monitoring never stops for the answer.</summary>
    public static SourceSpec? Running(SettingsStoring store, bool following) =>
        Stored(store) ?? (following ? Sukrara : null);
}

/// <summary>THE rank rule (contracts/sources/dedup.json; Android <c>ReadingRank</c>): one reading per measurement
/// whichever sources brought it. Readings of two sources within <see cref="Window"/> (either way) are the same
/// measurement, and so are two of a MiniMed pump's or a Dexcom's (<see cref="FiveMinutes"/>: one reading every 5
/// minutes) within <see cref="Slot"/> with one value (<see cref="SameMgdl"/>), also of one same source: a pump's clock
/// is set by hand, so one reading can be minutes apart (#315). Another value is another reading: the newest is never
/// dropped for an older one. The higher rank wins; equal ranks keep what is stored first; a source re-sending its own
/// time replaces itself, or goes when a better one has that measurement; any other source never merges with itself. A
/// lower reading only fills gaps: none between two better ones at most <see cref="Gap"/> apart.</summary>
public static class ReadingRank
{
    public const double Window = 120;
    /// <summary>dedup.json <c>slot_s</c> and <c>slotSources</c>.</summary>
    public const double Slot = 150;
    public static readonly ValueSet<string> FiveMinutes =
        ["minimed", "carelink", "import-carelink", "dexcom-app", "dexcom-share"];
    /// <summary>dedup.json <c>slot_mgdl</c>: one value, whatever unit it was shown in (mmol/L rounds to
    /// this).</summary>
    public const int SameMgdl = 1;
    /// <summary>dedup.json <c>gap_s</c>.</summary>
    public const double Gap = 330;

    /// <summary>Highest first (dedup.json <c>rank</c>).</summary>
    public enum Rank { Sensor, PhoneApp, Network, Online, OnlineHistory, Sukrara, Imported }

    static readonly Dictionary<string, Rank> ranks = new(StringComparer.Ordinal)
    {
        ["libre3"] = Rank.Sensor,
        ["dexcom-g7"] = Rank.Sensor,
        ["dexcom-g6"] = Rank.Sensor,
        ["accu-chek-smartguide"] = Rank.Sensor,
        ["aidex-x"] = Rank.Sensor,
        ["juggluco"] = Rank.PhoneApp,
        ["minimed"] = Rank.PhoneApp,
        ["dexcom-app"] = Rank.PhoneApp,
        ["juggluco-lan"] = Rank.Network,
        ["nightscout"] = Rank.Online,
        ["librelinkup"] = Rank.Online,
        ["carelink"] = Rank.Online,
        ["dexcom-share"] = Rank.Online,
        ["librelinkup-graph"] = Rank.OnlineHistory,
        ["relay"] = Rank.Sukrara,
        ["nearby"] = Rank.Sukrara,
        ["import-libreview"] = Rank.Imported,
        ["import-tidepool"] = Rank.Imported,
        ["import-file"] = Rank.Imported,
        ["import-carelink"] = Rank.Imported,
        ["import-tandem"] = Rank.Imported,
    };

    /// <summary><paramref name="source"/>'s rank; an id no source declares ranks as a sensor.</summary>
    public static Rank Of(string source) => ranks.GetValueOrDefault(source, Rank.Sensor);

    /// <summary>One reading with where it came from.</summary>
    public sealed record Sourced(DateTimeOffset T, int Mgdl, string Source);

    static double Apart(Sourced a, Sourced b) => Math.Abs(a.T.TimeIntervalSince(b.T));

    /// <summary><paramref name="a"/> and <paramref name="b"/> are one measurement.</summary>
    public static bool Same(Sourced a, Sourced b) =>
        FiveMinutes.Contains(a.Source) && FiveMinutes.Contains(b.Source)
            ? Apart(a, b) <= Slot && Math.Abs(a.Mgdl - b.Mgdl) <= SameMgdl
            : a.Source != b.Source && Apart(a, b) <= Window;

    /// <summary>Between two better readings of <paramref name="pool"/> at most <see cref="Gap"/> apart.</summary>
    static bool FillsNothing(Sourced r, List<Sourced> pool)
    {
        DateTimeOffset? before = null, after = null;
        foreach (var x in pool)
        {
            if (Of(x.Source) >= Of(r.Source) || Apart(x, r) > Gap) continue;
            if (x.T <= r.T && (before is not { } b || x.T > b)) before = x.T;
            if (x.T >= r.T && (after is not { } a || x.T < a)) after = x.T;
        }
        return before is { } from && after is { } to && to.TimeIntervalSince(from) <= Gap;
    }

    /// <summary>What a store keeps of <paramref name="stored"/> and <paramref name="incoming"/> (a batch, in time
    /// order). </summary>
    public static ValueList<Sourced> Merge(IEnumerable<Sourced> stored, IEnumerable<Sourced> incoming)
    {
        var pool = stored.ToList();
        foreach (var r in incoming.OrderBy(r => r.T).ThenBy(r => Of(r.Source)).ThenBy(r => r.Source, StringComparer.Ordinal))
        {
            bool Again(Sourced x) => x.Source == r.Source && x.T == r.T;
            var rank = Of(r.Source);
            var own = pool.Any(Again);
            var near = pool.Where(x => Same(x, r) && !Again(x)).ToList();
            if (near.Any(x => Of(x.Source) < rank) || FillsNothing(r, pool))
            {
                // sent again, and a copy of a better one: the stored one shouldn't be there either
                pool.RemoveAll(Again);
                // nor a copy its source sent at another time: what wouldn't be stored today
                var copies = pool.Where(
                    c => c.Source == r.Source && Apart(c, r) <= Slot
                        && (FillsNothing(c, pool) || pool.Any(x => Of(x.Source) < Of(c.Source) && Same(x, c)))).ToList();
                pool.RemoveAll(copies.Contains);
                continue;
            }
            // its own re-send replaces it whatever equal is near
            var equals = near.Where(x => Of(x.Source) == rank).ToList();
            // relay and nearby carry the same reading: another value at its very time is the wearer's phone correcting
            // it
            var corrected = rank == Rank.Sukrara && equals.Any(x => x.T == r.T && x.Mgdl != r.Mgdl)
                ? equals.Where(x => x.T == r.T).ToList() : [];
            if (!own && equals.Count > 0 && corrected.Count == 0) continue;
            pool.RemoveAll(p => Again(p) || Of(p.Source) > rank && near.Contains(p) || corrected.Contains(p));
            pool.Add(r);
            // what filled a gap this one closes
            var closed = pool.Where(x => Of(x.Source) > rank && Apart(x, r) <= Gap && FillsNothing(x, pool)).ToList();
            pool.RemoveAll(closed.Contains);
        }
        return [.. pool.OrderBy(r => r.T).ThenBy(r => r.Source, StringComparer.Ordinal)];
    }

    /// <summary>The readings of <paramref name="incoming"/> (one <see cref="FiveMinutes"/> source's, oldest first) that
    /// aren't in <paramref name="stored"/> (the same source's) yet: a reading read again on a clock placed another way
    /// stays the one stored, another value is another reading. A re-send of a stored time passes.</summary>
    public static ValueList<Reading> FreshSlots(IEnumerable<Reading> stored, IEnumerable<Reading> incoming)
    {
        Reading[] held = [.. stored.OrderBy(r => r.T)];
        return incoming.Where(r =>
        {
            DateTimeOffset from = r.T.AddingTimeInterval(-Slot), to = r.T.AddingTimeInterval(Slot);
            int lo = 0, hi = held.Length;
            while (lo < hi)
            {
                var mid = (lo + hi) / 2;
                if (held[mid].T < from) lo = mid + 1;
                else hi = mid;
            }
            var near = held.Skip(lo).TakeWhile(x => x.T <= to).ToList();
            return near.Any(x => x.T == r.T) || !near.Any(x => Math.Abs(x.Mgdl - r.Mgdl) <= SameMgdl);
        }).ToValueList();
    }
}
