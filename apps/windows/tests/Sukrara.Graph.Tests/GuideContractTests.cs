// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The card guide's sections and items are THE guide's (contracts/guide/guide.json, Android's and the Mac's
/// GuideContractTests the same): the same ids in the same order, each with its part, width and pump flag, a symbol with
/// a name, and an example the renderer draws.</summary>
public class GuideContractTests
{
    [Fact]
    public void SectionsAndItemsAreTheContracts()
    {
        var sections = Contracts.Object("guide/guide.json").Array("sections").ToList();
        Assert.Equal(sections.Select(s => s.String("id")), Guide.AllSections.Select(s => s.Id));
        foreach (var (s, section) in sections.Zip(Guide.AllSections))
        {
            var items = s.Array("items").ToList();
            Assert.Equal(items.Select(o => o.String("id")), section.Items.Select(i => i.Id));
            foreach (var (o, item) in items.Zip(section.Items))
                Assert.Equal(
                    (item.Id, o.String("part"), o.Number("slots"), o.Bool("pump"), o.Has("name")),
                    (item.Id, item.Part.Raw(), item.Slots, item.Pump, item.Part.Symbol));
        }
    }

    /// <summary>Without a pump: no pump item, and no section left empty.</summary>
    [Fact]
    public void SectionsWithoutAPumpLeaveThePumpOut()
    {
        var shown = Guide.Sections(pump: false);
        Assert.DoesNotContain(shown.SelectMany(s => s.Items), i => i.Pump);
        Assert.DoesNotContain(shown, s => s.Items.Count == 0);
        Assert.Equal(Guide.Items.Count, Guide.Sections(pump: true).Sum(s => s.Items.Count));
    }

    /// <summary>Every item's example draws through the <c>guide</c> surface: a picture whose layout has elements, at
    /// its size.</summary>
    [Fact]
    public void EveryItemDraws()
    {
        foreach (var item in Guide.Items)
        {
            var size = Guide.Size(item);
            CardLayout? lay = null;
            using (GlucoseCard.Paint(1, 1, 2, ctx => lay = Guide.Layout(item, ctx))) { }
            Assert.True(lay is null == item.Part.Card is null, item.Id);
            if (lay != null)
            {
                Assert.True(lay.Elements.Count > 0, $"{item.Id} draws nothing");
                Assert.Equal(CardSurface.Guide, lay.Surface);
            }
            foreach (var dark in new[] { false, true })
            {
                using var img = Guide.Image(
                    item, new GraphConfig(), GlucoseUnit.Mgdl, dark, CardSurface.Guide, scale: 2, words: CardWords.En);
                Assert.Equal((item.Id, size.Width * 2, size.Height * 2), (item.Id, (double)img.Width, (double)img.Height));
                // something stands on the card's ground
                Assert.True(img.Pixels.Any(p => p != img.GetPixel(0, 0)), $"{item.Id} draws nothing");
            }
        }
    }
}
