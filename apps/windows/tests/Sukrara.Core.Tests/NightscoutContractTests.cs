// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>The Nightscout source's pure parts against contracts/sources (health.json and nightscout/*.json), the cases
/// Android's source passes too.</summary>
public class NightscoutContractTests
{
    static Json File(string name) => Contracts.Object("sources/nightscout/" + name);

    static IEnumerable<JsonElement> Documents(Json c) => c.Array("site").Select(d => d.Element);

    [Fact]
    public void HealthIsTheContractsStateForEveryCase()
    {
        var check = new Check();
        var health = Contracts.Object("sources/health.json");
        check.Equal(health.Number("late_after_s"), SourceHealth.LateAfter, "late_after_s");
        check.Equal(health.Number("silent_after_s"), SourceHealth.SilentAfter, "silent_after_s");
        check.Same(health.Strings("states"), SourceHealth.State.AllCases.Select(s => s.RawValue), "states");
        foreach (var c in health.Array("cases"))
        {
            var outcome = c.Raw<SourceHealth.Outcome>("outcome");
            check.Equal(c.String("outcome"), outcome?.RawValue, $"{c.Name}: the outcome");
            var state = SourceHealth.Of(
                outcome, c.Bool("online") ?? true, c.Number("newestAge_s"), c.Bool("warmingUp") ?? false);
            check.Equal(c.String("state"), state.RawValue, c.Name);
        }
        check.Done(atLeast: 20);
    }

    [Fact]
    public void PollWaitsWhatTheContractSays()
    {
        var check = new Check();
        var poll = File("poll.json");
        foreach (var (key, ours) in new[]
                 {
                     ("min_s", NightscoutPoll.MinWait), ("upload_lag_s", NightscoutPoll.UploadLag),
                     ("min_cadence_s", NightscoutPoll.MinCadence), ("max_cadence_s", NightscoutPoll.MaxCadence),
                     ("overdue_s", NightscoutPoll.Overdue), ("late_s", NightscoutPoll.Late),
                     ("late_after_s", NightscoutPoll.LateAfter), ("refused_s", NightscoutPoll.RefusedWait),
                 }) check.Equal(poll.Number(key), ours, key);
        check.Same(poll.Array("backoff_s").Select(b => b.Element.GetDouble()), NightscoutPoll.Backoff, "backoff_s");
        foreach (var c in poll.Array("cases"))
        {
            var wait = NightscoutPoll.Wait(
                c.Number("now") ?? 0, c.Number("newest"), c.Number("previous"), c.Int("failures") ?? 0,
                c.Number("retryAfter_s"), c.Bool("refused") ?? false);
            check.Equal(c.Number("wait_s"), wait, c.Name);
        }
        check.Done(atLeast: 15);
    }

    [Fact]
    public void SitesParseAndCompareAsTheContractSays()
    {
        var check = new Check();
        var sites = File("sites.json");
        foreach (var c in sites.Array("parse"))
        {
            var typed = c.Text("input");
            var site = NightscoutSite.Parse(typed);
            check.Equal(c.String("root"), site.Root, $"{typed}: root");
            check.Equal(c.String("token"), site.Token, $"{typed}: token");
            check.Equal(c.String("problem"), site.Problem?.RawValue, $"{typed}: problem");
        }
        foreach (var c in sites.Array("same").Select(c => c.Items))
            check.Equal(c[2].GetBoolean(), NightscoutSite.Same(c[0].Str!, c[1].Str!), $"{c[0]} {c[1]}");
        check.Done(atLeast: 50);
    }

    /// <summary>Whoever owns example.org would get it.</summary>
    [Theory]
    [InlineData("http://127.example.org")]
    [InlineData("http://localhost.example.org")]
    public void ANameThatOnlyLooksLikeThisPcNeverGetsTheTokenInTheClear(string typed)
    {
        var site = NightscoutSite.Parse(typed);
        Assert.Equal(NightscoutSiteProblem.Https, site.Problem);
        Assert.Null(site.Url);
    }

    [Fact]
    public void EntriesBecomeTheContractsReadings()
    {
        var check = new Check();
        foreach (var c in KotlinsAlone.KnownCases(File("entries.json")))
        {
            var got = NightscoutEntries.Parse(c["body"] ?? default, c.String("device"));
            var want = c.Array("readings").Select(r => r.Items).ToList();
            check.Equal(want.Count, got.Count, $"{c.Name}: how many");
            foreach (var (w, g) in want.Zip(got))
            {
                check.Equal((w[0].GetDouble(), w[1].GetInt32()), (g.T, g.Mgdl), c.Name);
                check.Near(w[2].Num, g.Rate, $"{c.Name}: rate", 1e-9);
            }
        }
        check.Done(atLeast: 20);
    }

    static NightscoutTreatments.Entry Entry(Json e) => new(
        e.Text("id"), e.Enum<Treatment.Kind>("k"), e.Number("a") ?? 0, e.Long("t")!.Value, e.String("n") ?? "");

    /// <summary>The list of what only the Kotlin reads names no case that is gone.</summary>
    [Fact]
    public void TheCasesLeftToTheKotlinAreThere()
    {
        var names = new[] { "entries.json", "treatments.json" }.SelectMany(f => File(f).Array("cases")).Select(c => c.Name);
        Assert.Empty(KotlinsAlone.SourceCases.Except(names));
    }

    [Fact]
    public void TheTreatmentSyncPlansWhatTheContractSays()
    {
        var check = new Check();
        var file = File("treatments.json");
        var window = file.Array("window").Select(w => w.Element.GetInt64()).ToList();
        foreach (var c in KotlinsAlone.KnownCases(file))
        {
            var local = c.Array("local").Select(Entry).Zip(
                c.Array("local"), (e, l) => new Treatment(
                    e.K, e.A, e.T, l.Long("u") ?? 0, Treatment.Origin.Mac, e.N, l.Bool("del") ?? false, e.Id));
            var pushed = c.Child("ledger").Child("pushed");
            var ledger = new NightscoutTreatments.Ledger(
                c.Child("ledger").Strings("pulled").ToValueSet(), pushed.Keys.ToValueMap(k => k, k => pushed.Long(k)!.Value));
            var plan = NightscoutTreatments.PlanOf(
                Documents(c), local, ledger, file.Text("device"), window[0], window[1]);
            check.Same(c.Expect.Array("upsert").Select(Entry), plan.Upsert, $"{c.Name}: upsert");
            check.Same(c.Expect.Strings("delete"), plan.Delete, $"{c.Name}: delete");
            check.Same(c.Expect.Strings("push"), plan.Push, $"{c.Name}: push");
            check.Same(c.Expect.Strings("remove"), plan.Remove, $"{c.Name}: remove");
        }
        check.Done(atLeast: 40);
    }

    [Fact]
    public void TheSensorsLifeIsTheContractsForEveryCase()
    {
        var check = new Check();
        var file = File("sensor-life.json");
        var now = file.Number("now")!.Value;
        var defaults = Contracts.Object("sensor/life.json");
        check.Equal(defaults.Number("defaultWearMin") * 60, SensorTiming.DefaultWear, "defaultWearMin");
        check.Equal(defaults.Number("defaultWarmupMin") * 60, SensorTiming.DefaultWarmup, "defaultWarmupMin");
        foreach (var c in file.Array("cases"))
        {
            var life = NightscoutSensorLife.LifeOf(Documents(c), now);
            var want = c.Object("expect");
            check.Equal(
                want is { } w
                    ? new NightscoutSensorLife.Life(
                        w.Text("id"), w.Int("start")!.Value, w.Int("warmupEnd")!.Value, w.Int("end")!.Value) : null,
                life, c.Name);
            if (life != null)
                check.Equal(
                    want?.String("state"), NightscoutSensorLife.State(life, c.Number("latest"), now).RawValue,
                    $"{c.Name}: state");
        }
        check.Done(atLeast: 15);
    }

    /// <summary>What this PC writes reads back as the same entry (the own-loop guard's other half).</summary>
    [Fact]
    public void ADocumentThisPcWritesReadsBackAsTheSameEntry()
    {
        const long at = 1_792_000_000;
        static Treatment Of(Treatment.Kind k, double a, long t, string n = "") => new(k, a, t, 1, Treatment.Origin.Mac, n);
        Treatment[] entries =
        [
            Of(Treatment.Kind.Rapid, 2.5, at, "lunch"), Of(Treatment.Kind.Long, 12, at),
            Of(Treatment.Kind.Long, 7.5, at, "morning"), Of(Treatment.Kind.Carbs, 40, at + 60),
            Of(Treatment.Kind.Note, 0, at + 120, "run"),
        ];
        foreach (var t in entries)
        {
            // through JSON, as the site stores it
            var doc = LooseJson.Parse(
                NightscoutTreatments.Document(t, "Sukrara-1a2b3c", TimeZoneInfo.Utc).ToJsonString())!.Value;
            Assert.Equal(
                (t.Id, NightscoutTime.Iso(t.T), "Sukrara-1a2b3c"),
                (doc.String("identifier"), doc.String("created_at"), doc.String("device")));
            var read = Assert.Single(NightscoutTreatments.Entries(doc));
            Assert.Equal((t.K, t.A, t.T, t.N), (read.K, read.A, read.T, read.N));
            Assert.True(NightscoutTreatments.Says(doc, t));
        }
    }

    [Fact]
    public void IdsAreNightscoutsUuidV5() => Assert.Equal(
        "f82c3205-e406-5214-8b9b-43eb147eab36", NightscoutTreatments.Id("a1", NightscoutTreatments.Field.Insulin));
}
