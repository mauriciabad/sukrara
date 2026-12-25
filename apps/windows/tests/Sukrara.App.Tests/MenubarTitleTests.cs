// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The titles these tests look at: made-up readings at a fixed moment, in English whatever the PC's language.
/// </summary>
static class Titles
{
    public static readonly DateTimeOffset Now = DateTimeOffset.FromUnixTimeSeconds(1_790_000_000);
    public static double T => Now.TimeIntervalSince1970;

    public static MenubarTitle Of(
        CardData data, MenubarStyle? style = null, AlertUIState? alerts = null, GraphConfig? config = null,
        GlucoseUnit unit = GlucoseUnit.Mgdl, string? reason = null)
    {
        // of this test's flow only
        CultureInfo.CurrentUICulture = CultureInfo.CurrentCulture = CultureInfo.GetCultureInfo("en-US");
        config ??= new GraphConfig();
        return MenubarTitle.Of(
            GlucoseCard.Face(data, unit, CardSurface.MenubarTitle), data, config, style ?? new MenubarStyle(),
            GlucoseCard.AccessibilityLabel(data, unit, CardSurface.MenubarTitle, config), alerts ?? AlertUIState.Idle,
            reason);
    }

    /// <summary>One reading, <paramref name="minutesAgo"/> old (null = none).</summary>
    public static CardData Reading(
        double? minutesAgo, double mgdl = 112, double? rate = -1.2, int? band = null,
        SensorInfo? sensor = null) => new()
        {
            Readings = minutesAgo is { } m ? [new GraphReading(T - m * 60, mgdl, rate, band)] : [],
            Sensor = sensor,
            Now = T,
        };

    /// <summary>Three hours of readings that come down to <paramref name="mgdl"/>.</summary>
    public static CardData Hours(
        double mgdl, double minutesAgo = 1, double? rate = -1.2, PumpCard? pump = null) => new()
        {
            Readings =
        [
            .. Enumerable.Range(0, 37).Select(i => 180.0 - 5 * i)
                .Select(m => new GraphReading(T - (minutesAgo + m) * 60, mgdl + m / 4, rate)),
        ],
            Now = T,
            Pump = pump,
        };

    public static SensorInfo Warming(double minutes) => new(T - 600, T + 14 * 86400, T + minutes * 60);

    public static AlertUIState Muted(DateTimeOffset until)
    {
        var engine = new AlertEngine(new AlertContext());
        engine.Handle(new AlertInput.MuteAll(until), Now);
        return engine.UIState(Now);
    }
}

/// <summary>What the glucose on the taskbar says (the Mac's MenubarTitleTests).</summary>
public class MenubarTitleTests
{
    static MenubarTitle Title(
        double? minutesAgo, double mgdl = 112, double? rate = -1.2, AlertUIState? alerts = null,
        SensorInfo? sensor = null) =>
        Titles.Of(Titles.Reading(minutesAgo, mgdl, rate, sensor: sensor), alerts: alerts);

    [Fact]
    public void FreshValueWithArrow()
    {
        var t = Title(1);
        Assert.Equal("112 ↘", t.Text);
        Assert.False(t.Strike || t.Muted);
        Assert.Contains("112", t.AccessibilityLabel);
    }

    /// <summary>Same trend, same arrow on every text place: the title writes the arrow of contracts/trend/bands.json
    /// for each band (the card draws it from the same <c>TrendAngle</c>).</summary>
    [Fact]
    public void ItWritesTheFixturesArrow()
    {
        var cases = Contracts.Object("trend/bands.json").Array("arrows").ToList();
        Assert.Equal(8, cases.Count);
        foreach (var c in cases)
        {
            int? band = c.Number("band") is { } b ? (int)b : null;
            var t = Titles.Of(Titles.Reading(0.5, 64, band * 0.5, band));
            Assert.Equal($"64 {c.String("text")}", t.Text);
        }
    }

    /// <summary>Every ink the title can have: each range's, the grey and the bar's own.</summary>
    static IEnumerable<MenubarTint> Inks =>
        [.. RangeState.AllCases.Select(r => new MenubarTint.Range(r)), new MenubarTint.Grey()];

    /// <summary>#8: every ink passes 4.5:1 on every bar it can be drawn on, light or dark, plain or over a wallpaper.
    /// </summary>
    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public void InksAreReadableOnLightAndDarkBars(bool dark)
    {
        foreach (var g in dark ? MenubarInk.DarkBars : MenubarInk.LightBars)
        {
            var bar = new Color(g, g, g);
            foreach (var tint in Inks)
                Assert.True(
                    MenubarInk.Contrast(MenubarInk.Rgb(tint, dark)!.Value, bar) >= MenubarInk.MinContrast,
                    $"{tint} on {g}");
            Assert.True(MenubarInk.Contrast(MenubarInk.Plain(dark), bar) >= MenubarInk.MinContrast, $"plain on {g}");
        }
        Assert.True(MenubarInk.Contrast(new(1, 0.584, 0), new(1, 1, 1)) < MenubarInk.MinContrast, "an orange on white");
        Assert.Null(MenubarInk.Rgb(new MenubarTint.Plain(), dark));
    }

    /// <summary>#257: a value's ink is its range's colour on the card: the very colour where that reads on the bar,
    /// else the nearest deeper / paler shade of it.</summary>
    [Fact]
    public void InksAreTheCardsRangeColours()
    {
        static bool Near(Color a, Color b) =>
            Math.Abs(a.R - b.R) < 0.002 && Math.Abs(a.G - b.G) < 0.002 && Math.Abs(a.B - b.B) < 0.002;
        foreach (var dark in new[] { false, true })
            foreach (var r in RangeState.AllCases)
            {
                var card = MenubarInk.Card(r, dark);
                var ink = MenubarInk.Rgb(new MenubarTint.Range(r), dark)!.Value;
                if ((dark ? MenubarInk.DarkBars : MenubarInk.LightBars)
                    .All(g => MenubarInk.Contrast(card, new(g, g, g)) >= MenubarInk.MinContrast))
                {
                    Assert.True(Near(ink, card), $"{r} dark {dark}: the card's colour as it is");
                    continue;
                }
                // the same hue: every channel moved the same share of the way to black / white
                var t = dark ? (ink.R - card.R) / (1 - card.R) : 1 - ink.R / card.R;
                double Moved(double v) => dark ? v + (1 - v) * t : v * (1 - t);
                Assert.True(
                    t is > 0 and < 0.5 && Near(ink, new(Moved(card.R), Moved(card.G), Moved(card.B))),
                    $"{r} dark {dark}: {t}");
            }
        Assert.True(Near(MenubarInk.Rgb(new MenubarTint.Range(RangeState.VeryHigh), true)!.Value, Color.Hex(0xFF7A45)));
    }

    [Fact]
    public void StaleValueIsStruck()
    {
        var t = Title(10);
        Assert.True(t.Strike);
        Assert.StartsWith("112", t.Text, StringComparison.Ordinal);
    }

    [Fact]
    public void OldValueIsHidden() => Assert.Equal(GlucoseCard.NoValueText, Title(30).Text);

    [Fact]
    public void MuteAllShowsTheBellAndSaysSo()
    {
        var t = Title(1, alerts: Titles.Muted(Titles.Now.AddMinutes(10)));
        Assert.True(t.Muted);
        Assert.Contains("Alerts muted", t.AccessibilityLabel);
        Assert.Contains("Alerts muted · 10 min left", t.Tooltip);
    }

    /// <summary><i>Arrow style › Stacked arrows</i> (#295): the mark carries the style, the text arrow and the words
    /// stay the band's, and the title keeps its width when steady draws nothing.</summary>
    [Fact]
    public void StackedArrowsKeepTheTextAndTheWidth()
    {
        // the person's own look, not the pump's or the sensor app's
        var config = new GraphConfig { Arrows = ArrowStyle.Stacked, TrendSame = TrendSame.Off };
        MenubarTitle Stacked(double rate) => Titles.Of(Titles.Reading(1, rate: rate), config: config);
        static Size Size(MenubarTitle t) => MenubarPicture.SizeOf(t, 24, MenubarRoom.All);
        var falling = Stacked(-2.4);
        Assert.Equal(new MenubarMark.Arrow(-2.4, -2, ArrowStyle.Stacked), falling.Mark);
        Assert.Equal("112 ↓", falling.Text);
        var steady = Stacked(0.2);
        Assert.Equal("112 →", steady.Text);
        Assert.Equal(Size(falling), Size(steady));
        Assert.Equal(Size(Title(1)), Size(steady));
    }

    /// <summary>Every state the title can be in, its value, mark, ink and tooltip.</summary>
    [Fact]
    public void TitleStateMatrix()
    {
        var fresh = Title(1);
        Assert.Equal("112", fresh.Value);
        Assert.Equal(new MenubarMark.Arrow(-1.2, -1), fresh.Mark);
        Assert.Equal(new MenubarTint.Plain(), fresh.Tint);
        Assert.False(fresh.Strike);
        Assert.StartsWith("Sukrara · reading at ", fresh.Tooltip, StringComparison.Ordinal);
        Assert.Equal(new MenubarMark.Ring(), Title(1, rate: null).Mark);
        var late = Title(3);
        Assert.Equal(("112", false, new MenubarTint.Plain()), (late.Value, late.Strike, late.Tint));
        var stale = Title(10, 60);
        Assert.True(stale.Strike);
        Assert.Equal(new MenubarTint.Grey(), stale.Tint);
        foreach (var (mgdl, range) in new[]
        {
            (60, RangeState.Low), (240, RangeState.High), (276, RangeState.VeryHigh), (320, RangeState.ExtremelyHigh),
        })
            Assert.Equal(new MenubarTint.Range(range), Title(1, mgdl).Tint);
        // the range in words too, never by colour alone (#26)
        var low = Title(1, 60);
        Assert.StartsWith("Sukrara · Low · reading at ", low.Tooltip, StringComparison.Ordinal);
        Assert.Contains(", low,", low.AccessibilityLabel);
        Assert.StartsWith("Sukrara · Very high · reading at ", Title(1, 262).Tooltip, StringComparison.Ordinal);
        var none = Title(30);
        Assert.Equal(("", new MenubarMark.Symbol(GlucoseCard.NoReadingsSymbol)), (none.Value, none.Mark));
        Assert.StartsWith("Sukrara · no reading since ", none.Tooltip, StringComparison.Ordinal);
        Assert.StartsWith("Glucose: no reading since ", none.AccessibilityLabel, StringComparison.Ordinal);
        var warm = Title(null, sensor: Titles.Warming(42));
        Assert.Equal(
            ("42m", new MenubarTint.Grey(), new MenubarMark.Symbol(MenubarTitle.WarmupSymbol)),
            (warm.Value, warm.Tint, warm.Mark));
        Assert.StartsWith("Sukrara · ready at ", warm.Tooltip, StringComparison.Ordinal);
        var waiting = Title(null, sensor: Titles.Warming(-1));
        Assert.Equal(("Almost ready", "Sukrara · waiting for the first reading"), (waiting.Value, waiting.Tooltip));
        var past = new SensorInfo(Titles.T - 15 * 86400, Titles.T - 60, Titles.T);
        var ended = Title(16, sensor: past);
        Assert.Equal(("", new MenubarMark.Symbol(MenubarTitle.EndedSymbol)), (ended.Value, ended.Mark));
        Assert.Equal("Sensor ended — replace sensor", ended.Tooltip);
        // past its end but still sending (#343): the value, and never that it ended
        var sending = Title(1, sensor: past);
        Assert.Equal("112", sending.Value);
        Assert.DoesNotContain("ended", sending.Tooltip);
        Assert.StartsWith("Sukrara · ", sending.Tooltip, StringComparison.Ordinal);
        Assert.EndsWith(
            "\nSensor 1 min past its end. Readings can stop at any moment.", sending.Tooltip, StringComparison.Ordinal);
        Assert.EndsWith(
            "Sensor 1 min past its end. Replace sensor", sending.AccessibilityLabel, StringComparison.Ordinal);
        var muted = Title(1, alerts: Titles.Muted(Mutes.MuteAllForever));
        Assert.True(muted.Muted);
        Assert.EndsWith("Alerts muted until you turn it off", muted.Tooltip, StringComparison.Ordinal);
    }

    [Fact]
    public void WarmingUpSaysSo() =>
        Assert.StartsWith("Warming up", Title(null, sensor: Titles.Warming(30)).Text, StringComparison.Ordinal);

    [Fact]
    public void WithoutAValueTheReasonIsSaid()
    {
        var t = Titles.Of(Titles.Reading(null), reason: "Not set up");
        Assert.Equal((GlucoseCard.NoValueText, "Not set up", "Not set up"), (t.Value, t.Tooltip, t.AccessibilityLabel));
    }

    [Fact]
    public void ASampleIsAReadingOfNow()
    {
        var t = MenubarTitle.Sample(214, 1.5, GlucoseUnit.Mgdl, new MenubarStyle(), now: Titles.Now);
        Assert.Equal(("214", new MenubarTint.Range(RangeState.High)), (t.Value, t.Tint));
        Assert.Equal(37, t.Spark?.Readings.Count);
    }
}
