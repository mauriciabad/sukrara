// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary><c>SourceKind</c>, <see cref="SourceSpec"/> and <see cref="ReadingRank"/> against contracts/sources. The
/// contract says <c>mac</c> for the computers' sources.</summary>
public class SourcesTests
{
    static readonly Json sources = Contracts.Object("sources/sources.json");
    static readonly Json dedup = Contracts.Object("sources/dedup.json");

    static bool OnMac(Json s) => s.Strings("platforms").Contains("mac");

    [Fact]
    public void EverySourceDeclaresWhatTheContractSays()
    {
        var check = new Check();
        var mac = sources.Array("sources").Where(OnMac).ToList();
        Assert.Equal(mac.Select(s => s.Text("id")).ToValueSet(), SourceKind.AllCases.Select(k => k.RawValue).ToValueSet());
        foreach (var s in mac)
        {
            var kind = s.Enum<SourceKind>("id");
            // its own fields, or for a source with `channels` (MiniMed) what the channels it offers here give: offline
            // = any, the smallest delay, backfill = any, the readings' union
            var channels = s.Array("channels").Where(OnMac).ToList();
            List<Json> from = channels.Count == 0 ? [s] : channels;
            var offline = from.Any(c => c.Bool("offline") == true);
            check.Equal(s.Bool("firstHand"), kind.FirstHand, $"{kind}");
            check.Equal(offline, kind.Offline, $"{kind}");
            check.Equal(
                channels.Count == 0 ? s.String("group") : offline ? "offline" : "online", kind.Group.RawValue, $"{kind}");
            check.Equal(from.Min(c => c.Int("delay_s")), kind.DelaySeconds, $"{kind}");
            check.Equal(from.Min(c => c.Int("start_every_s")), kind.StartEverySeconds, $"{kind}");
            check.Equal(from.Any(c => c.Bool("backfill") == true), kind.Backfill, $"{kind}");
            check.Equal(from.SelectMany(c => c.Strings("readings")).ToValueSet(), kind.Readings, $"{kind}");
            check.Equal(s.String("life"), kind.Life.RawValue, $"{kind}");
            check.Equal(s.String("wear"), kind.Wear?.Id, $"{kind}");
        }
        check.Done();
        Assert.Equal(sources.Strings("persons"), Person.AllCases.Select(p => p.RawValue));
    }

    /// <summary>A computer doesn't ask whose glucose: each source (and <i>Settings from</i>) gets what <c>macKeying</c>
    /// says, and none owns anyone's glucose (it never uploads, shares or reminds).</summary>
    [Fact]
    public void EachSourceGetsTheBehaviourTheKeyingSays()
    {
        var keying = sources.Array("macKeying").ToList();
        foreach (var c in keying)
        {
            var spec = new SourceSpec(c.Enum<SourceKind>("source"));
            Assert.False(c.Bool("owner"));
            Assert.Equal(c.Bool("stream"), spec.Stream);
            Assert.Equal(c.String("alertRole"), spec.AlertRole(c.String("settingsFrom") == "wearer").RawValue);
        }
        Assert.Equal(SourceKind.AllCases.ToValueSet(), keying.Select(c => c.Enum<SourceKind>("source")).ToValueSet());
    }

    /// <summary>Whose pump (<see cref="PumpPerson"/>, sources.json <c>pumps</c>, <c>pumpKeying</c>,
    /// <c>relayed</c>).</summary>
    [Fact]
    public void APumpShowsOnlyWithItsOwnPersonsGlucose()
    {
        var check = new Check();
        foreach (var p in sources.Array("pumps"))
        {
            check.Equal(p.String("of"), PumpPerson.Of(p.Text("id"))?.RawValue, p.Text("id"));
            check.Equal(p.String("source"), PumpPerson.Source(p.Text("id"))?.RawValue, p.Text("id"));
        }
        Assert.Null(PumpPerson.Of("unknown"));
        var run = 0;
        foreach (var c in sources.Array("pumpKeying"))
        {
            // Android's own sources (the sensor, Juggluco on the phone) don't exist here
            if (c.String("source") is { } id && SourceKind.FromRawValue(id) == null) continue;
            run++;
            var glucose = c.Raw<SourceKind>("source") is { } source
                ? new PumpGlucose(
                    c.Raw<Person>("person"), source, c.String("site"), c.String("shown"),
                    c.Child("answers").Keys.ToValueMap(k => k, k =>
                    {
                        var a = c.Child("answers").Child(k);
                        return new WhosePump(a.Text("shown"), a.Bool("same") == true);
                    })) : null;
            foreach (var pump in c.Strings("shows")) check.True(PumpPerson.Shows(pump, glucose), $"{c.Name}: {pump} shows");
            foreach (var pump in c.Strings("hides")) check.True(!PumpPerson.Shows(pump, glucose), $"{c.Name}: {pump} hides");
            if (c["asks"] != null)
                check.Same(
                    c.Strings("asks"),
                    c.Strings("shows").Concat(c.Strings("hides")).Where(p => PumpPerson.Asks(p, glucose)), $"{c.Name}: asks");
        }
        Assert.True(run > 10);
        foreach (var id in sources.Child("relayed").Strings("takes")) check.True(PumpPerson.Relayed(id), $"takes {id}");
        foreach (var id in sources.Child("relayed").Strings("refuses")) check.True(!PumpPerson.Relayed(id), $"refuses {id}");
        check.Done();
    }

    [Fact]
    public void AnAnswerIsKeptForThePersonShown()
    {
        var check = new Check();
        foreach (var c in sources.Array("pumpAnswers"))
        {
            var pump = c.Text("pump");
            var kept = PumpPerson.Answered(
                ValueMap<string, WhosePump>.Empty.With(pump, new WhosePump("before", true)), pump, c.Raw<Person>("person"),
                "p1", c.Bool("same")!.Value);
            check.Equal(
                c.Bool("keeps") is { } same ? new WhosePump("p1", same) : null, kept.GetValueOrDefault(pump),
                c.Element.ToString());
        }
        check.Done(atLeast: 8);
    }

    /// <summary>A pump as a person chooses it (<see cref="PumpSystem"/>), and the ids every app makes.</summary>
    [Fact]
    public void ThePumpsToChooseFrom()
    {
        var systems = sources.Array("pumpSystems").ToList();
        Assert.Equal(systems.Select(c => c.Text("id")), PumpSystem.AllCases.Select(s => s.RawValue));
        foreach (var c in systems)
        {
            var s = c.Enum<PumpSystem>("id");
            Assert.Equal(c.String("glucose"), s.Glucose.RawValue);
            Assert.Equal(c.String("source"), s.Source?.RawValue);
            Assert.Equal(c.Strings("pumps"), s.Pumps);
        }
        Assert.All(sources.Array("pumps"), p => Assert.NotNull(PumpSystem.Of(p.Text("id"))));
        Assert.Equal(PumpSystem.Medtrum, PumpSystem.Of("medtrum:0000000a"));
        // the one in use: with the glucose, else the one chosen, else the one whose data shows (never "no pump" then)
        Assert.Equal(PumpSystem.MiniMed, PumpSystem.InUse("omnipod5", SourceKind.MiniMed, "minimed"));
        Assert.Equal(PumpSystem.MiniMed, PumpSystem.InUse("miniMed", SourceKind.LibreLinkUp, null));
        Assert.Equal(PumpSystem.Nightscout, PumpSystem.InUse("", SourceKind.Nightscout, "nightscout:0000000a"));
        Assert.Equal(PumpSystem.Medtrum, PumpSystem.InUse("", SourceKind.LibreLinkUp, "medtrum:0000000a"));
        Assert.Equal(PumpSystem.Sukrara, PumpSystem.InUse("omnipod5", SourceKind.Sukrara, "sukrara"));
        Assert.Null(PumpSystem.InUse("", SourceKind.LibreLinkUp, null));
        Assert.Null(PumpSystem.InUse(PumpSystem.None, SourceKind.LibreLinkUp, null));
        // FNV-1a 32's published values
        Assert.Equal("medtrum:811c9dc5", PumpPerson.Id("medtrum", ""));
        Assert.Equal("medtrum:e40c292c", PumpPerson.Id("medtrum", "a"));
    }

    [Fact]
    public void EveryReadingIdRanksAsTheContractSays()
    {
        Assert.Equal(dedup.Strings("rank"), ReadingRank.Rank.AllCases.Select(r => r.RawValue));
        var ranks = dedup.Child("readingRank");
        Assert.NotEmpty(ranks.Keys);
        Assert.All(ranks.Keys, id => Assert.Equal(ranks.String(id), ReadingRank.Of(id).RawValue));
        Assert.Equal(dedup.Number("window_s"), ReadingRank.Window);
        Assert.Equal(dedup.Number("slot_s"), ReadingRank.Slot);
        Assert.Equal(dedup.Int("slot_mgdl"), ReadingRank.SameMgdl);
        Assert.Equal(dedup.Strings("slotSources").ToValueSet(), ReadingRank.FiveMinutes);
        Assert.Equal(dedup.Number("gap_s"), ReadingRank.Gap);
    }

    [Fact]
    public void AMiniMedAnswerPlacedAnotherWayNeverDoublesTheStoredReadings()
    {
        static DateTimeOffset At(double s) => DateTimeOffset.FromTimeIntervalSince1970(1_000_000 + s);
        static List<Reading> Of(params double[] at) => [.. at.Select(s => new Reading(At(s), 100))];
        var stored = Of(0, 300, 900);
        var again = Of(60, 360, 660, 960, 1260);
        // 660 fills the missed slot, 1260 is new; a re-send of a stored time passes (the store keeps one per time)
        Assert.Equal([At(660), At(1260)], ReadingRank.FreshSlots(stored, again).Select(r => r.T));
        Assert.Single(ReadingRank.FreshSlots(stored, Of(300)));
        Assert.Equal(5, ReadingRank.FreshSlots([], again).Count);
        // another value is another reading, however near: the newest is never dropped
        Assert.Single(ReadingRank.FreshSlots(stored, [new Reading(At(1000), 52)]));
    }

    [Fact]
    public void TheRankRuleKeepsOneReadingPerMeasurement()
    {
        static IEnumerable<ReadingRank.Sourced> Readings(Json c, string key) => c.Array(key).Select(r =>
            new ReadingRank.Sourced(
                DateTimeOffset.FromTimeIntervalSince1970(r.Items[0].GetDouble()), r.Items[2].GetInt32(),
                r.Items[1].GetString()!));
        var check = new Check();
        foreach (var c in dedup.Array("cases"))
            check.Same(Readings(c, "kept"), ReadingRank.Merge(Readings(c, "stored"), Readings(c, "incoming")), c.Name);
        check.Done(atLeast: 20);
    }

    [Fact]
    public void AnUnansweredPCReadsWhatItFollows()
    {
        var store = new InMemorySettingsStore();
        Assert.Null(SourceSpec.Running(store, following: false));
        Assert.Equal(SourceSpec.Sukrara, SourceSpec.Running(store, following: true));
        store.Set(5.0, WindowsSettings.ManualStart);
        var juggluco = new SourceSpec(SourceKind.LanJuggluco);
        juggluco.Store(store);
        Assert.Equal(juggluco, SourceSpec.Stored(store));
        Assert.Equal(juggluco, SourceSpec.Running(store, following: true));
        // another source: the manual start was for the other one's sensor
        Assert.Equal(0, store.Value(WindowsSettings.ManualStart));
        SourceSpec.Clear(store);
        Assert.Null(SourceSpec.Stored(store));
    }

    /// <summary>This PC's clock behind its source's: only when the reading and the service both say so, and until the
    /// clock is moved.</summary>
    [Fact]
    public void AClockBehindItsSource()
    {
        var now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
        Assert.Equal(600, SourceClock.Behind(600, now.AddSeconds(590), now));
        Assert.Null(SourceClock.Behind(600, now.AddSeconds(200), now));
        Assert.Null(SourceClock.Behind(200, now.AddSeconds(590), now));
        Assert.Null(SourceClock.Behind(null, now.AddSeconds(590), now));
        Assert.Null(SourceClock.Behind(600, null, now));
        var seen = new SourceClock.Seen(600, now, 1000);
        Assert.Equal(600, seen.Left(now.AddSeconds(60), 1060));
        Assert.Null(seen.Left(now.AddSeconds(660), 1060));
        Assert.Equal(600, seen.Left(now.AddSeconds(660), null));
    }
}
