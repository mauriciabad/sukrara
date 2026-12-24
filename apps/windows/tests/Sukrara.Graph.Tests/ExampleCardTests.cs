// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>The settings panes' example (surface <c>settings-example</c>, #315): every picture draws, and the day shows
/// what each setting changes.</summary>
public class ExampleCardTests
{
    static readonly ExampleCard.Picture[] pictures =
    [
        new ExampleCard.Picture.Card(true), new ExampleCard.Picture.Card(false),
        new ExampleCard.Picture.Card(true, ExampleCard.Moment.Suspended),
        new ExampleCard.Picture.Card(false, ExampleCard.Moment.Treated),
        new ExampleCard.Picture.Card(true, ExampleCard.Moment.Marks), new ExampleCard.Picture.Header(true),
        new ExampleCard.Picture.Header(true, ExampleCard.Moment.Suspended),
        new ExampleCard.Picture.Header(false, ExampleCard.Moment.Treated),
        new ExampleCard.Picture.Header(true, All: false), new ExampleCard.Picture.Metric(RingSpec.Insulin),
        new ExampleCard.Picture.Metric(new RingSpec(7 * 86_400)),
        new ExampleCard.Picture.Metric(new RingSpec(14 * 86_400, Kind: SlotKind.Gmi), Rank: 2),
        new ExampleCard.Picture.LastLogged(true), new ExampleCard.Picture.LastLogged(false),
        new ExampleCard.Picture.Status(OverrideKind.Stopped),
        .. PumpLook.StatusOptions.Select(k => new ExampleCard.Picture.Status(k)),
    ];

    static readonly ExampleCard.Quiet quiet = new(3600, 900);

    static CardLayout Layout(ExampleCard.Picture p) => GraphFixtures.Lay(
        ctx => ExampleCard.Draw(ctx, p, CardSurface.SettingsExample, new GraphConfig(), quiet));

    [Fact]
    public void EveryPictureDraws()
    {
        foreach (var p in pictures)
        {
            Assert.True(Layout(p).Elements.Any(e => e.Name.StartsWith("slot", StringComparison.Ordinal)), $"{p}");
            foreach (var dark in new[] { false, true })
            {
                var (image, room) = ExampleCard.Image(
                    p, CardSurface.SettingsExample, new GraphConfig(), GlucoseUnit.Mgdl, dark, scale: 1, quiet,
                    words: CardWords.Es);
                using (image)
                {
                    Assert.Equal(p.Size.Width + 2 * room, image.Width);
                    Assert.True(image.Ink(4) != null, $"{p} is empty");
                }
            }
        }
    }

    /// <summary>The day Android draws too: 108 now, 6.2u active, and time in range over 7 days at 88 %.</summary>
    [Fact]
    public void TheDayIsAndroids()
    {
        var card = Layout(new ExampleCard.Picture.Card(true));
        foreach (var says in new[] { "108", "6.2", "88" }) Assert.Contains(card.Elements, e => e.Info.Contains(says));
    }

    /// <summary>Each treatment mutes as long as the person's rules say (#342: rapid insulin always said 2 h), and not
    /// at all with its rule off (Android <c>ExampleQuietTest</c>).</summary>
    [Fact]
    public void TheExampleMutesAsLongAsTheirRules()
    {
        static string Ends(ExampleCard.Quiet q)
        {
            var d = ExampleCard.Data(new ExampleCard.Picture.Card(false, ExampleCard.Moment.Marks), q, CardWords.En);
            return string.Join(" ", d.Marks.Where(m => d.Alerts.MuteEnds.ContainsKey(m.Id))
                .Select(m => $"{m.K} {d.Alerts.MuteEnds[m.Id] - m.T}"));
        }
        Assert.Equal("rapid 5400 carbs 1200", Ends(new(5400, 1200)));
        Assert.Equal("carbs 900", Ends(new(Carbs: 900)));
        Assert.Equal("", Ends(new()));
    }

    /// <summary>The panel has room for two of the three, whatever <i>Metrics shown</i> says.</summary>
    [Fact]
    public void ThePanelFitsTwo()
    {
        foreach (var pump in new[] { true, false })
            foreach (var config in new[] { new GraphConfig(), new GraphConfig { MetricsShown = 1 } })
                Assert.Equal(2, ExampleCard.Fits(config, pump, CardSurface.SettingsExample));
    }

    /// <summary>The pictures about order show every metric and the temporary one.</summary>
    [Fact]
    public void TheOrderShowsThemAll()
    {
        Assert.Equal(4, Layout(new ExampleCard.Picture.Header(true, ExampleCard.Moment.Suspended)).All("slot").Count);
        Assert.Equal(4, Layout(new ExampleCard.Picture.Header(false, ExampleCard.Moment.Treated)).All("slot").Count);
        Assert.Equal(3, Layout(new ExampleCard.Picture.Header(true)).All("slot").Count);
    }

    /// <summary>The reservoir and the battery as each format writes them.</summary>
    [Fact]
    public void TheTimeLeftsPicturesDraw()
    {
        foreach (var kind in new[] { PartKind.Insulin, PartKind.Battery })
        {
            var widths = BadgeFormat.AllCases.Select(f =>
            {
                using var img = ExampleCard.Badge(kind, f, height: 14, scale: 2, dark: false, CardWords.En);
                return img?.Width ?? 0;
            }).ToList();
            Assert.All(widths, w => Assert.True(w > 28));
            // the amount alone is shorter than both
            Assert.True(widths[(int)BadgeFormat.Units] < widths[(int)BadgeFormat.Both]);
        }
    }
}
