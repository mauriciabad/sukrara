// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using static Sukrara.App.MenubarPicture;

namespace Sukrara.App.Tests;

/// <summary>What only Windows' one picture has to hold: its size is what it draws, in little room the number stays, and
/// the words beside a symbol.</summary>
public class MenubarPictureTests
{
    /// <summary>Every state there is, each in the layouts that change what is drawn.</summary>
    internal static IEnumerable<(string Name, MenubarTitle Title)> States()
    {
        var mute = Titles.Muted(Mutes.MuteAllForever);
        var pump = new PumpCard { T = (long)Titles.T - 60, Iob = 2.4, Rate = 0.85, Stale = 600, Lost = 3600 };
        var pumped = new MenubarStyle(PumpIob: true);
        yield return ("in range", Titles.Of(Titles.Hours(118, rate: 0.4)));
        yield return ("low", Titles.Of(Titles.Hours(64, rate: -1.6)));
        yield return ("very low", Titles.Of(Titles.Hours(48, rate: -2.4)));
        yield return ("high", Titles.Of(Titles.Hours(214, rate: 1.5)));
        yield return ("very high", Titles.Of(Titles.Hours(268, rate: 3.4)));
        yield return ("LO", Titles.Of(Titles.Hours(30, rate: -3.4)));
        yield return ("old", Titles.Of(Titles.Hours(143, minutesAgo: 9)));
        yield return ("no trend", Titles.Of(Titles.Hours(112, rate: null)));
        yield return ("no readings", Titles.Of(Titles.Reading(30)));
        yield return ("muted", Titles.Of(Titles.Hours(118, rate: 0.4), alerts: mute));
        yield return ("muted, very low", Titles.Of(Titles.Hours(48), alerts: mute));
        yield return ("warming up", Titles.Of(Titles.Reading(null, sensor: Titles.Warming(42))));
        yield return ("almost ready", Titles.Of(Titles.Reading(null, sensor: Titles.Warming(-1))));
        yield return ("ended", Titles.Of(Titles.Reading(
            30, sensor: new SensorInfo(Titles.T - 15 * 86400, Titles.T - 3600, Titles.T - 14 * 86400))));
        yield return ("nothing yet", Titles.Of(Titles.Reading(null)));
        yield return ("mmol/L", Titles.Of(Titles.Hours(118, rate: 0.4), unit: GlucoseUnit.Mmol));
        yield return ("mmol/L, very high", Titles.Of(Titles.Hours(268, rate: 3.4), unit: GlucoseUnit.Mmol));
        yield return ("insulin", Titles.Of(Titles.Hours(124, rate: 0.2, pump: pump), pumped));
        yield return ("old insulin", Titles.Of(
            Titles.Hours(124, rate: 0.2, pump: pump with { T = pump.T - 900 }), pumped));
        foreach (var trend in MenubarTrend.AllCases)
            yield return ($"{trend}", Titles.Of(Titles.Hours(118, rate: 0.4), new MenubarStyle(Trend: trend)));
        foreach (var corners in MenubarCorners.AllCases)
            yield return ($"{corners}", Titles.Of(Titles.Hours(118, rate: 0.4), new(MenubarValue.Pill, corners)));
    }

    /// <summary>In every state, height and scale the picture is as large as <c>SizeOf</c> says and nothing drawn
    /// reaches its edges, where it would be cut.</summary>
    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public void ThePictureHoldsAllItDraws(bool vertical)
    {
        var wrong = new List<string>();
        var states = States().ToList();
        foreach (var (name, title) in states)
            foreach (var room in MenubarRoom.AllCases)
                foreach (var height in new[] { 12.0, 20, 22, 24, 44, 64 })
                    foreach (var scale in new[] { 1, 1.25, 1.5, 1.75, 2, 3 })
                    {
                        var size = SizeOf(title, height, room, vertical);
                        using var img = Draw(title, height, scale, dark: false, room, vertical);
                        var where = $"{name}, {room}, {height} at {scale}";
                        if ((img.Width, img.Height) != (Pixels(size.Width, scale), Pixels(size.Height, scale)))
                            wrong.Add($"{where}: {img.Width} × {img.Height}, said {size}");
                        if (!vertical && size.Height != height) wrong.Add($"{where}: {size.Height} tall");
                        // a round end that only touches the edge leaves a trace of itself there
                        if (EdgeInk(img) is > 10 and var a) wrong.Add($"{where}: ink {a} at the edge");
                        if (!img.Pixels.Any(p => p.Alpha > 60)) wrong.Add($"{where}: nothing drawn");
                    }
        Assert.True(wrong.Count == 0, $"{wrong.Count} wrong:\n{string.Join("\n", wrong.Take(20))}");
    }

    static int EdgeInk(SKBitmap img)
    {
        int most = 0, right = img.Width - 1, bottom = img.Height - 1;
        for (var x = 0; x <= right; x++)
            most = Math.Max(most, Math.Max(img.GetPixel(x, 0).Alpha, img.GetPixel(x, bottom).Alpha));
        for (var y = 0; y <= bottom; y++)
            most = Math.Max(most, Math.Max(img.GetPixel(0, y).Alpha, img.GetPixel(right, y).Alpha));
        return most;
    }

    /// <summary>First the mini graph goes, then the arrow, never the number; each step is narrower or the
    /// same.</summary>
    [Fact]
    public void LittleRoomNeverDropsTheNumber()
    {
        foreach (var (name, title) in States())
        {
            foreach (var vertical in new[] { false, true })
            {
                foreach (var room in MenubarRoom.AllCases)
                {
                    var parts = Parts(title, room, vertical);
                    Assert.True(parts.Any(p => p is Part.Value or Part.Pill or Part.Symbol), $"{name}, {room}");
                    Assert.False(room != MenubarRoom.All && parts.Contains(Part.Spark), $"{name}, {room}");
                }
                double Width(MenubarRoom room) => SizeOf(title, 24, room, vertical).Width;
                Assert.True(Width(MenubarRoom.All) >= Width(MenubarRoom.NoSpark), name);
                Assert.True(Width(MenubarRoom.NoSpark) >= Width(MenubarRoom.ValueOnly), name);
            }
            // the arrow stays beside the number as long as there is any
            Assert.Equal(
                Parts(title).Contains(Part.Mark), Parts(title, MenubarRoom.NoSpark).Contains(Part.Mark));
        }
        Assert.Equal([Part.Value], Parts(States().First().Title, MenubarRoom.ValueOnly));
        // the warm-up's number is its time left
        var warming = States().First(s => s.Name == "warming up").Title;
        Assert.Equal([Part.Symbol, Part.Words], Parts(warming, MenubarRoom.ValueOnly));
        Assert.Equal([Part.Symbol, Part.Words], Parts(warming, vertical: true));
    }

    /// <summary>At the side of the screen the arrow goes under the number, without the sparkline.</summary>
    [Fact]
    public void AtTheSideTheArrowGoesUnderTheNumber()
    {
        var title = States().First().Title;
        Assert.Equal([Part.Value, Part.Mark], Parts(title, vertical: true));
        var size = SizeOf(title, 24, MenubarRoom.All, vertical: true);
        Assert.InRange(size.Width, 20, 40);
        Assert.InRange(size.Height, 30, 44);
        foreach (var (name, state) in States())
            Assert.True(SizeOf(state, 24, MenubarRoom.All, vertical: true).Width <= 60, name);
    }

    /// <summary>A new value of as many digits never moves what stands beside it.</summary>
    [Fact]
    public void EveryDigitIsEquallyWide()
    {
        foreach (var weight in new[] { FontWeight.Medium, FontWeight.Semibold, FontWeight.Bold })
        {
            var widths = Enumerable.Range(0, 10).Select(d => Ink.Width($"{d}", DrawFont.Digits(100, weight))).ToList();
            Assert.All(widths, w => Assert.Equal(widths[0], w, 3));
        }
    }

    [Fact]
    public void ASymbolSaysWhatItIs()
    {
        string Of(string state) => Words(States().First(s => s.Name == state).Title);
        Assert.Equal(
            ("No readings", "Sensor ended", "42m", "Almost ready", ""),
            (Of("no readings"), Of("ended"), Of("warming up"), Of("almost ready"), Of("in range")));
    }
}
