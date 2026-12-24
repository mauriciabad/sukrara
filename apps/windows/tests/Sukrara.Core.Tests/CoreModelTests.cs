// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;
using System.Text.Json;
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

public class ReadingCodingTests
{
    static readonly DateTimeOffset T = DateTimeOffset.FromTimeIntervalSince1970(1_800_000_000.123);

    [Fact]
    public void EncodesEpochMilliseconds()
    {
        var json = Coding.Encode(new Reading(T, 104, -1.5));
        Assert.Equal("""{"t":1800000000123,"mgdl":104,"rate":-1.5}""", json);
        Assert.Equal(new Reading(T, 104, -1.5), Coding.Decode<Reading>(json));
        // whatever the options
        Assert.Equal(json, JsonSerializer.Serialize(new Reading(T, 104, -1.5)));
    }

    [Fact]
    public void RateIsOptional() =>
        Assert.Equal(new Reading(DateTimeOffset.UnixEpoch, 70), Coding.Decode<Reading>("""{"t":0,"mgdl":70}"""));

    [Fact]
    public void WhatIsntAReadingIsRefused()
    {
        Assert.Null(Coding.Decode<Reading>("""{"t":0}"""));
        Assert.Null(Coding.Decode<Reading>("""{"t":"x","mgdl":70}"""));
        Assert.Null(Coding.Decode<Reading>("[]"));
    }
}

public class SettingsStoreTests
{
    [Fact]
    public void SettingsFallBackToTheSpecDefault()
    {
        var store = new InMemorySettingsStore();
        var spec = new SettingSpec<double>("graphHours", 12);
        Assert.Equal(12, store.Value(spec));
        store.Set(6, spec);
        Assert.Equal(6, store.Value(spec));
        // a value of another type is none
        Assert.Equal("x", store.Value(new SettingSpec<string>("graphHours", "x")));
    }
}

public class SystemClockTests
{
    [Fact]
    public void TheSteadyClockGoesOnAndTheTimeAsleepIsKnown()
    {
        var clock = new SystemClock();
        var before = clock.Monotonic!.Value;
        Assert.True(before > 0 && clock.Monotonic >= before);
        Assert.InRange(clock.Asleep!.Value, 0, before);
        Assert.InRange((DateTimeOffset.UtcNow - clock.Now).TotalSeconds, -5, 5);
    }
}

public class ValueTests
{
    [Fact]
    public void ListsSetsAndMapsAreEqualByWhatTheyHold()
    {
        Assert.Equal<ValueList<int>>([1, 2], [1, 2]);
        Assert.NotEqual<ValueList<int>>([1, 2], [2, 1]);
        ValueSet<string> a = ["low", "high"], b = ["high", "low"];
        Assert.Equal(a, b);
        Assert.Equal(a.GetHashCode(), b.GetHashCode());
        var m = ValueMap<string, int>.Empty.With("a", 1).With("b", 2);
        Assert.Equal(m, ValueMap<string, int>.Empty.With("b", 2).With("a", 1));
        Assert.Equal(ValueMap<string, int>.Empty.With("b", 2), m.Without("a"));
        Assert.Equal(2, m.Count);
    }

    // `==` on them: without operators of their own it would ask for the same object, and nothing would warn about it

    [Fact]
    public void ListsCompareByWhatTheyHoldWithTheOperatorToo()
    {
        ValueList<int> a = [1, 2], same = [1, 2], other = [2, 1];
        ValueList<int>? none = null;
        Assert.True(a == same && !(a != same));
        Assert.True(a != other && !(a == other));
        Assert.True(a != none && none != a && !(a == none) && !(none == a));
        Assert.True(none == null && !(none != null));
    }

    [Fact]
    public void SetsCompareByWhatTheyHoldWithTheOperatorToo()
    {
        ValueSet<string> a = ["low", "high"], same = ["high", "low"], other = ["low"];
        ValueSet<string>? none = null;
        Assert.True(a == same && !(a != same));
        Assert.True(a != other && !(a == other));
        Assert.True(a != none && none != a && !(a == none) && !(none == a));
        Assert.True(none == null && !(none != null));
    }

    [Fact]
    public void MapsCompareByWhatTheyHoldWithTheOperatorToo()
    {
        var a = ValueMap<string, int>.Empty.With("a", 1).With("b", 2);
        var same = ValueMap<string, int>.Empty.With("b", 2).With("a", 1);
        var other = a.With("b", 3);
        ValueMap<string, int>? none = null;
        Assert.True(a == same && !(a != same));
        Assert.True(a != other && !(a == other));
        Assert.True(a != none && none != a && !(a == none) && !(none == a));
        Assert.True(none == null && !(none != null));
    }

    [Fact]
    public void AWearersSettingsCompareSoToo()
    {
        static WearerSettings? Of(int low) => WearerSettings.Of($"{{\"graph\":{{\"low\":{low}}}}}", "Marta");
        Assert.True(Of(70) == Of(70) && Of(70) != Of(72) && Of(70) != null);
    }

    [Fact]
    public void RawValuesGoBothWays()
    {
        Assert.Equal("risingVeryFast", Trend.RisingVeryFast.RawValue);
        Assert.Equal("past_end", SensorPhase.PastEnd.RawValue);
        Assert.Equal(SensorPhase.PastEnd, SensorPhase.FromRawValue("past_end"));
        Assert.Null(SensorPhase.FromRawValue("pastEnd"));
        Assert.Null(SensorPhase.FromRawValue(null));
        Assert.Equal([SensorPhase.Warming, SensorPhase.Active, SensorPhase.Ended, SensorPhase.PastEnd], SensorPhase.AllCases);
    }

    /// <summary>A millisecond comes back exactly, though a double of epoch seconds can't hold it.</summary>
    [Fact]
    public void DatesAreExactToTheMillisecond()
    {
        for (var ms = 1_800_000_000_000; ms < 1_800_000_001_000; ms++)
        {
            var d = DateTimeOffset.FromUnixTimeMilliseconds(ms);
            Assert.Equal(d, DateTimeOffset.FromTimeIntervalSince1970(d.TimeIntervalSince1970));
        }
        Assert.Equal(-1.5, DateTimeOffset.UnixEpoch.AddingTimeInterval(-1.5).TimeIntervalSince1970);
    }
}

public class TreatmentTests
{
    static Treatment Entry(long u, Treatment.Origin o, double a = 1, bool del = false) =>
        new(Treatment.Kind.Rapid, a, 100, u, o, Del: del, Id: "x");

    /// <summary>contracts/treatments/merge.json (SPEC §1): the greater (u, o) wins in either arrival order.</summary>
    [Fact]
    public void TheContractsMergeCases()
    {
        var check = new Check();
        foreach (var c in Contracts.Cases("treatments/merge.json"))
        {
            Treatment Version(string key) =>
                Entry(c.Child(key).Long("u")!.Value, c.Child(key).Enum<Treatment.Origin>("o"), c.Child(key).Number("a")!.Value);
            Treatment cur = Version("cur"), inc = Version("inc");
            var wins = c.String("wins");
            // both arrival orders keep the same version (`same`: an equal (u, o), the second changes nothing)
            foreach (var (first, second) in new[] { (cur, inc), (inc, cur) })
            {
                var winner = wins == "same" ? first : wins == "inc" ? inc : cur;
                check.Equal(winner, TreatmentMerge.Winner(first, second), c.Name);
                var log = new TreatmentLog([first]).Merge([second], out var changed);
                check.Equal(wins == "same" || winner == first, changed.Count == 0, c.Name);
                check.Equal(winner, log.Entries["x"], c.Name);
            }
        }
        check.Done();
    }

    [Fact]
    public void ADeletionIsANewerVersion()
    {
        var log = new TreatmentLog([Entry(1, Treatment.Origin.Mac)])
            .Merge([Entry(2, Treatment.Origin.Mac, del: true)], out var changed);
        Assert.Single(changed);
        Assert.Empty(log.Live);
        // an older copy arriving later doesn't bring it back
        Assert.Same(log, log.Merge([Entry(1, Treatment.Origin.Phone)], out changed));
        Assert.Empty(changed);
        Assert.Empty(log.Live);
    }

    [Fact]
    public void ReceiverRulesRejectBadPenEntries()
    {
        static Treatment? Decode(string more, string kind = "rapid") => Coding.Decode<Treatment>(
            $$"""{"id":"a","k":"{{kind}}","a":2,"t":1,"u":1,"o":"phone"{{more}}}""");
        Assert.Equal("", Decode("")?.N);
        Assert.Null(Decode(""","pr":-1"""));
        Assert.Null(Decode(""","pd":[{"t":5,"a":1},{"t":4,"a":1}]"""));
        Assert.Null(Decode(""","pd":[{"a":1}]"""));
        Assert.Null(Decode(""","sd":31"""));
        Assert.Null(Decode(""","pen":"123456789012345678901234567890123" """));
        Assert.Null(Decode("", "pizza"));
    }

    [Fact]
    public void AnEntryComesBackWhole()
    {
        var t = new Treatment(
            Treatment.Kind.Rapid, 4, 1, 2, Treatment.Origin.Phone, "ñ", Pr: 2, Pen: "P1",
            Pd: [new(1, 2, true), new(2, 4)]);
        Assert.Equal(t, Coding.Decode<Treatment>(Coding.Encode(t)));
        Assert.Matches("^[0-9a-f]{8}-[0-9a-f]{4}-4", t.Id);
        Assert.Equal(
            """{"id":"a","k":"site","a":0,"t":1,"n":"","u":2,"del":false,"o":"mac","st":"omnipod-5","sd":3}""",
            Coding.Encode(new Treatment(Treatment.Kind.Site, 0, 1, 2, Treatment.Origin.Mac, Id: "a", St: "omnipod-5", Sd: 3)));
    }

    [Fact]
    public void NotesAreCutToWholeCharactersWithin100Bytes()
    {
        static string Note(string s) => new Treatment(Treatment.Kind.Note, 0, 1, 1, Treatment.Origin.Mac, s).N;
        Assert.Equal(100, Encoding.UTF8.GetByteCount(Note(string.Concat(Enumerable.Repeat("é", 60)))));
        // a family is one character of 25 bytes: never cut inside
        Assert.Equal(100, Encoding.UTF8.GetByteCount(Note(string.Concat(Enumerable.Repeat("👨‍👩‍👧‍👦", 5)))));
    }
}

public class AmountTests
{
    /// <summary>contracts/treatments/amounts.json: insulin exactly as dosed, carbs in whole grams (the card
    /// adds their "g").</summary>
    [Fact]
    public void AmountsAreWrittenAsTheContractSays()
    {
        var check = new Check();
        foreach (var c in Contracts.Cases("treatments/amounts.json"))
            foreach (var language in AppLanguage.AllCases)
            {
                var a = c.Number("a")!.Value;
                var got = c.String("k") == "carbs"
                    ? AmountText.Grams(a) + "g" : AmountText.Units(a, CultureInfo.GetCultureInfo(language.RawValue));
                check.Equal(c.String(language.RawValue), got, $"{c.Name} {language.RawValue}");
            }
        check.Done(atLeast: 10);
    }
}

public class UnitAndTrendTests
{
    [Fact]
    public void TrendThresholdsMatchTheOtherApps()
    {
        Assert.Equal(
            [Trend.Steady, Trend.Steady, Trend.Rising, Trend.RisingFast, Trend.RisingVeryFast],
            new[] { 0.99, -0.99, 1, 2, 3 }.Select(r => Trend.FromRate(r)));
        Assert.Equal(
            [Trend.Falling, Trend.FallingFast, Trend.FallingVeryFast],
            new[] { -1.5, -2, -3 }.Select(r => Trend.FromRate(r)));
        Assert.Equal("trend unknown", Trend.WordsOf(null));
    }

    [Fact]
    public void LoAndHiAreStoredAsTheFlags()
    {
        var t = DateTimeOffset.FromUnixTimeSeconds(1000);
        Assert.Equal(new Reading(t, 39), GlucoseRange.Normalised(new Reading(t, 35, -2)));
        Assert.Equal(new Reading(t, 401), GlucoseRange.Normalised(new Reading(t, 450, 1)));
        Assert.Equal(new Reading(t, 120, 1), GlucoseRange.Normalised(new Reading(t, 120, 1)));
    }
}
