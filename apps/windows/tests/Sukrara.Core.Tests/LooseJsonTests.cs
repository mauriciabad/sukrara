// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;

namespace Sukrara.Core.Tests;

/// <summary>What a service sends is read or it isn't there: nothing it sends may throw into a source's loop.</summary>
public class LooseJsonTests
{
    [Theory]
    [InlineData("")]
    [InlineData("<html>502</html>")]
    [InlineData("{\"a\": 1")]
    [InlineData("{\"a\": \"\\ud83d\"}")]
    [InlineData("{\"\\uDC00\": 1}")]
    public void WhatIsNotJsonIsNothing(string text) => Assert.Null(LooseJson.Parse(text));

    [Fact]
    public void BytesAreUtf8WithOrWithoutAMark()
    {
        Assert.Equal("ñ", LooseJson.Parse("{\"a\": \"ñ\"}"u8)?.String("a"));
        Assert.Equal(1, LooseJson.Parse([.. Encoding.UTF8.Preamble, .. "{\"a\": 1}"u8])?.Number("a"));
        Assert.Null(LooseJson.Parse([(byte)'"', 0xFF, (byte)'"']));
    }

    [Fact]
    public void AValueOfAnotherKindIsNothing()
    {
        var o = LooseJson.Parse(
            """{"text": "7", "number": 7, "yes": true, "none": null, "list": [1], "object": {"a": 1}, "huge": 1e999}""")!.Value;
        Assert.Equal(("7", null), (o.String("text"), o.Number("text")));
        Assert.Equal((7, null), (o.Number("number"), o.String("number")));
        // a bool is never 1, nor 1 a bool
        Assert.Equal((true, null, null), (o.Bool("yes"), o.Number("yes"), o.Bool("number")));
        Assert.Null(o.Get("none"));
        Assert.Null(o.Get("missing"));
        Assert.Null(o.Number("huge"));
        Assert.Equal(1, o.Object("object")?.Number("a"));
        Assert.Equal(1, o.List("list")?.Count);
        Assert.Null(o.Object("list"));
        Assert.Null(o.List("object"));
        // asked of something that isn't an object
        Assert.Null(o.Get("text")?.Get("a"));
    }

    [Fact]
    public void AListOfObjectsHoldsNothingElse()
    {
        Assert.Equal(2, LooseJson.Parse("[{}, {}]")?.AsObjects?.Count);
        Assert.Null(LooseJson.Parse("[{}, 1]")?.AsObjects);
        Assert.Null(LooseJson.Parse("{}")?.AsObjects);
    }

    [Theory]
    [InlineData("120", "120")]
    [InlineData("5.5", "5.5")]
    [InlineData("1.0", "1")]
    [InlineData("\"120\"", null)]
    [InlineData("true", null)]
    public void ANumbersTextIsSwifts(string json, string? text) => Assert.Equal(text, LooseJson.Parse(json)?.NumberText);

    [Theory]
    [InlineData("142.6", 142.6)]
    [InlineData("-3", -3.0)]
    [InlineData("1e3", 1000.0)]
    [InlineData("1,5", null)]
    [InlineData(" 1", null)]
    [InlineData("NaN", null)]
    [InlineData("", null)]
    public void ANumberInATextIsReadWhateverThePcsLanguage(string text, double? number) =>
        Assert.Equal(number, LooseJson.NumberIn(text));
}
