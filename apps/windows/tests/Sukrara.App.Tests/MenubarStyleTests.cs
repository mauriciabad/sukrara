// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;
using static Sukrara.App.MenubarPicture;

namespace Sukrara.App.Tests;

/// <summary>The styles of the glucose on the taskbar (the Mac's MenubarStyleTests; #258 the pill, #219 the sparkline):
/// which values are a pill, the colour switch, the trend as a sparkline, the picture each draws, and that Narrator says
/// the same in every style.</summary>
public class MenubarStyleTests
{
    static MenubarTitle Title(double mgdl, double minutesAgo = 1, double? rate = -1.2, MenubarStyle? style = null) =>
        Titles.Of(Titles.Hours(mgdl, minutesAgo, rate), style);

    static SKBitmap Drawn(MenubarTitle t, bool dark = false, double height = 24, double scale = 2) =>
        Draw(t, height, scale, dark, MenubarRoom.All, vertical: false);

    /// <summary>In the mixed style the pill is for urgent low and very high (extremely high too); low and high stay
    /// text. </summary>
    [Fact]
    public void MixedIsAPillOnlyWhenVeryLowOrVeryHigh() =>
        Assert.Equal(
            [true, false, false, false, true, true],
            new[] { 50, 62, 112, 210, 276, 320 }.Select(v => Title(v).Pill));

    [Fact]
    public void TextIsNeverAPillAndPillAlwaysIs()
    {
        foreach (var v in new[] { 50, 62, 112, 210, 276, 320 })
        {
            Assert.False(Title(v, style: new(MenubarValue.Text)).Pill);
            Assert.True(Title(v, style: new(MenubarValue.Pill)).Pill);
        }
    }

    /// <summary>A pill is a current reading: a stale one is struck-through text in every style.</summary>
    [Fact]
    public void AStaleValueIsNeverAPill()
    {
        foreach (var value in MenubarValue.AllCases)
        {
            var t = Title(50, minutesAgo: 12, style: new(value));
            Assert.True(t.Strike && !t.Pill && t.Tint is MenubarTint.Grey);
        }
    }

    /// <summary>Off: the bar's own ink, like every other icon; the tooltip still names the range.</summary>
    [Fact]
    public void ColourOffUsesTheBarsInk()
    {
        var t = Title(276, style: new(Color: false));
        Assert.Equal(new MenubarTint.Plain(), t.Tint);
        Assert.Contains("Very high", t.Tooltip);
        foreach (var dark in new[] { false, true })
        {
            Assert.Equal(MenubarInk.Plain(dark), Inks(t, dark).Ink);
            Assert.NotEqual(MenubarInk.Plain(dark), Inks(Title(276), dark).Ink);
        }
    }

    [Fact]
    public void SparklineAloneHasItsRay()
    {
        var t = Title(112, style: new(Trend: MenubarTrend.SparkRight));
        Assert.Equal(new MenubarMark.None(), t.Mark);
        Assert.False(t.SparkLeft);
        Assert.Equal((-1.2, true, 37), (t.Spark!.Rate, t.Spark.Ray, t.Spark.Readings.Count));
        // without a rate: the line with a hollow dot and no ray
        var none = Title(112, rate: null, style: new(Trend: MenubarTrend.SparkRight));
        Assert.NotNull(none.Spark);
        Assert.Null(none.Spark.Rate);
        Assert.Null(Title(112, style: new(Trend: MenubarTrend.Arrow)).Spark);
    }

    /// <summary>Every layout puts the value's arrow right after it, as text or as a pill.</summary>
    [Fact]
    public void EveryLayoutKeepsTheArrowBesideTheValue()
    {
        foreach (var (mgdl, value) in new[] { (50, Part.Pill), (112, Part.Value) })
            foreach (var (trend, want) in new Dictionary<MenubarTrend, Part[]>
            {
                [MenubarTrend.ArrowSparkRight] = [value, Part.Mark, Part.Spark],
                [MenubarTrend.ArrowSparkLeft] = [Part.Spark, value, Part.Mark],
                [MenubarTrend.Arrow] = [value, Part.Mark],
                [MenubarTrend.SparkRight] = [value, Part.Spark],
                [MenubarTrend.SparkLeft] = [Part.Spark, value],
            })
                Assert.Equal(want, Parts(Title(mgdl, style: new(Trend: trend))));
    }

    /// <summary>Narrator reads the same sentence in every style: the pill, the colour and the line add nothing to it.
    /// </summary>
    [Fact]
    public void NarratorSaysTheSameInEveryStyle()
    {
        foreach (var v in new[] { 50, 112, 276 })
            foreach (var style in Styles())
                Assert.Equal(Title(v).AccessibilityLabel, Title(v, style: style).AccessibilityLabel);
    }

    static IEnumerable<MenubarStyle> Styles() =>
        from value in MenubarValue.AllCases
        from color in new[] { true, false }
        from trend in MenubarTrend.AllCases
        select new MenubarStyle(value, Color: color, Trend: trend);

    /// <summary>A pill's digits are cut out (the bar shows through them, the battery's way) and its fill is the range's
    /// ink.</summary>
    [Fact]
    public void APillsDigitsAreCutOut()
    {
        var t = Title(50, style: new(MenubarValue.Pill, Trend: MenubarTrend.Arrow));
        using var img = Drawn(t);
        var ink = MenubarInk.Rgb(new MenubarTint.Range(RangeState.VeryLow), dark: false)!.Value;
        // the fill near the pill's left edge, mid height
        var fill = img.GetPixel(6, img.Height / 2);
        Assert.Equal(255, fill.Alpha);
        Assert.InRange(fill.Red / 255.0 - ink.R, -0.02, 0.02);
        Assert.InRange(fill.Green / 255.0 - ink.G, -0.02, 0.02);
        var pad = PillPadding(t.Corners);
        var clear = 0;
        for (var x = (int)((1.5 + pad) * 2); x < (1.5 + PillWidth(t.Value) - pad) * 2; x++)
            if (img.GetPixel(x, img.Height / 2).Alpha < 26) clear++;
        Assert.True(clear > 4, $"{clear} clear");
    }

    /// <summary>Square, rounded or round (the default). A capsule's round ends take only the room their curve needs at
    /// the digits' height, and its digits never touch the curve.</summary>
    [Fact]
    public void PillCornersKeepTheDigitsClearOfTheEnds()
    {
        Assert.Equal(MenubarCorners.Round, new MenubarStyle().Corners);
        Assert.Equal((0, PillHeight / 2), (PillRadius(MenubarCorners.Square), PillRadius(MenubarCorners.Round)));
        foreach (var text in new[] { "51", "276", "2.8", "13.9", "LO" })
        {
            double square = PillWidth(text, MenubarCorners.Square), round = PillWidth(text);
            Assert.InRange(round - square, 0.5, 5);
            Assert.InRange(PillWidth(text, MenubarCorners.Rounded) - square, 0, 1);
        }
        // where a digit's top corner sits (cap height), the capsule's edge is at least the straight sides' room away
        double r = PillHeight / 2, cap = Ink.Font(14.5, FontWeight.Bold).CapHeight;
        Assert.True(PillPadding(MenubarCorners.Round) - (r - Math.Sqrt(r * r - cap * cap / 4)) >= PillInset - 0.01);
    }

    /// <summary>The arrow and the line by default, in the order value, arrow, sparkline; the line without its ray (the
    /// arrow says it).</summary>
    [Fact]
    public void BothDrawTheArrowBesideTheValueThenTheSparkline()
    {
        Assert.Equal(MenubarTrend.ArrowSparkRight, new MenubarStyle().Trend);
        var t = Title(112);
        Assert.IsType<MenubarMark.Arrow>(t.Mark);
        Assert.Equal((-1.2, false), (t.Spark!.Rate, t.Spark.Ray));
        var arrow = SizeOf(Title(112, style: new(Trend: MenubarTrend.Arrow)), 24, MenubarRoom.All).Width;
        Assert.InRange(
            SizeOf(t, 24, MenubarRoom.All).Width - arrow - Gap - (GlucoseCard.SparkSize.Width - RayRoom), -1, 1);
        // with a pill: the arrow right after it, the line after the arrow
        var p = Title(276, rate: 1.2, style: new(MenubarValue.Pill));
        using var img = Drawn(p);
        int Inked(double from, double to)
        {
            var n = 0;
            for (var x = (int)(from * 2); x < Math.Min(img.Width, to * 2); x++)
                for (var y = 0; y < img.Height; y++)
                    if (img.GetPixel(x, y).Alpha > 127) n++;
            return n;
        }
        var pill = 1.5 + PillWidth(p.Value);
        Assert.True(Inked(pill + Gap, pill + Gap + ArrowSize) > 40);
        Assert.True(Inked(pill + 2 * Gap + ArrowSize, img.Width) > 40);
    }

    /// <summary>The line's tip (the ray) is in the end dot's colour.</summary>
    [Fact]
    public void TheRayIsInTheDotsColour()
    {
        using var img = Drawn(Title(276, rate: 0, style: new(MenubarValue.Text, Trend: MenubarTrend.SparkRight)));
        var ink = MenubarInk.Rgb(new MenubarTint.Range(RangeState.VeryHigh), dark: false)!.Value;
        // a flat ray: the last thing on the right
        for (var x = img.Width - 1; x >= 0; x--)
            for (var y = 0; y < img.Height; y++)
            {
                var c = img.GetPixel(x, y);
                if (c.Alpha < 128) continue;
                Assert.InRange(c.Red / 255.0 - ink.R, -0.05, 0.05);
                Assert.InRange(c.Green / 255.0 - ink.G, -0.05, 0.05);
                return;
            }
        Assert.Fail("nothing drawn");
    }

    [Fact]
    public void StyleReadsTheStoredChoices()
    {
        var store = new InMemorySettingsStore();
        Assert.Equal(new MenubarStyle(), new MenubarStyle(store));
        store.Set("pill", WindowsSettings.MenubarValue);
        store.Set(false, WindowsSettings.MenubarColor);
        store.Set("sparkLeft", WindowsSettings.MenubarTrend);
        store.Set("square", WindowsSettings.MenubarPillCorners);
        Assert.Equal(
            new MenubarStyle(MenubarValue.Pill, MenubarCorners.Square, false, MenubarTrend.SparkLeft),
            new MenubarStyle(store));
        store.Set("nonsense", WindowsSettings.MenubarValue);
        Assert.Equal(MenubarValue.Mixed, new MenubarStyle(store).Value);
    }
}
