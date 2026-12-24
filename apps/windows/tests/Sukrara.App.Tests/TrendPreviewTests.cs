// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App.Tests;

/// <summary>Settings › Readings › Trend arrow's preview (surface <c>trend-preview</c>) says what the card says.</summary>
public sealed class TrendPreviewTests
{
    [Theory]
    [InlineData(GlucoseUnit.Mgdl)]
    [InlineData(GlucoseUnit.Mmol)]
    public void ItShowsTheCardsValueAndArrow(GlucoseUnit unit)
    {
        var sample = TrendPreview.Example(TrendSetting.Sensor, unit);
        var picture = Assert.IsType<RowPicture.Trend>(TrendPreview.Picture(sample, unit, ArrowStyle.Turning));
        var data = new CardData { Readings = [sample.Reading], Now = sample.Reading.T + 60 };
        var card = GlucoseCard.Face(data, unit, CardSurface.MenubarCard);
        Assert.Equal(GlucoseCard.Face(data, unit, CardSurface.TrendPreview).Text, picture.Look.Text);
        Assert.Equal(card.Text, picture.Look.Text);
        Assert.Equal((card.Trend, card.Rate, card.Band, card.Strike), (picture.Look.Trend, picture.Look.Rate, picture.Look.Band, picture.Look.Strike));
        Assert.Contains(card.Text!, picture.Spoken, StringComparison.Ordinal);
    }
}
