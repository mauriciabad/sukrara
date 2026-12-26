// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

/// <summary>What <see cref="Coding"/> writes it reads back: a kept file that can't be read again is lost.</summary>
public sealed class CodingTests
{
    sealed record Maps(ValueMap<SourceKind, int> ByCase, ValueMap<string, ValueList<Trend>> ByText);

    sealed record ByNumber(ValueMap<int, int> Map);

    [Fact]
    public void AMapByAnEnumReadsBackByItsStoredNames()
    {
        var maps = new Maps(
            ValueMap<SourceKind, int>.Empty.With(SourceKind.LanJuggluco, 2).With(SourceKind.MiniMed, 3),
            ValueMap<string, ValueList<Trend>>.Empty.With("Ana B", [Trend.AllCases[0], Trend.AllCases[^1]]));
        var json = Coding.Encode(maps);
        Assert.StartsWith("""{"byCase":{"lanJuggluco":2,"miniMed":3},"byText":{"Ana B":[""", json);
        Assert.Equal(maps, Coding.Decode<Maps>(json));
    }

    /// <summary>The log's entries can only be set by the log: they are kept all the same, deleted ones too.</summary>
    [Fact]
    public void ATreatmentLogKeepsItsEntries()
    {
        var log = new TreatmentLog([
            new Treatment(Treatment.Kind.Rapid, 4.5, 1_790_000_000, 1_790_000_100, Treatment.Origin.Mac, Id: "a"),
            new Treatment(Treatment.Kind.Carbs, 30, 1_790_000_300, 1_790_000_400, Treatment.Origin.Mac, Del: true, Id: "b"),
        ]);
        Assert.Equal(2, log.Entries.Count);
        Assert.Equal(log, Coding.Decode<TreatmentLog>(Coding.Encode(log)));
    }

    sealed record Private(int Given)
    {
        public int Kept { get; private init; } = 1;
        public int Twice => Kept * 2;
        public Private Set(int kept) => this with { Kept = kept };
    }

    [Fact]
    public void WhatOnlyTheTypeSetsIsKeptAndWhatIsWorkedOutIsNot()
    {
        var value = new Private(7).Set(5);
        Assert.Equal("""{"given":7,"kept":5}""", Coding.Encode(value));
        Assert.Equal(value, Coding.Decode<Private>(Coding.Encode(value)));
    }

    [Fact]
    public void ACaseNobodyKnowsIsNoMap() =>
        Assert.Null(Coding.Decode<Maps>("""{"byCase":{"fax":1},"byText":{}}"""));

    [Fact]
    public void AMapWithNoJsonFormIsAnErrorWhenWritten() =>
        Assert.Throws<NotSupportedException>(() => Coding.Encode(new ByNumber(ValueMap<int, int>.Empty.With(1, 2))));
}
