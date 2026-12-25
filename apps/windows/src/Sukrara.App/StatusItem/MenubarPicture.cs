// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What the glucose on the taskbar has room for (docs/65-windows-look.md): first the mini graph goes, then the
/// arrow and what else stands beside the number, never the number.</summary>
enum MenubarRoom { All, NoSpark, ValueOnly }

/// <summary>The glucose on the taskbar as a picture (MenubarPicture.swift). On the Mac the button writes the title and
/// the picture goes beside it; here one picture has everything: the mute bell, the value or its pill, the trend arrow
/// or ring right after it, the sparkline in the person's layout (<see cref="MenubarTrend"/>), active insulin last, or
/// the symbol that stands for no value with its words. The pill is the battery's way (#258): a filled shape with the
/// value cut out, so the digits show the bar itself. The background is clear.
/// <para>Every measure is in points of a drawing <see cref="Unit"/> tall and grows with its height; the shapes stand on
/// whole pixels.</para></summary>
static class MenubarPicture
{
    /// <summary>The height the measures below are for: the drawing's on a taskbar of 48 points.</summary>
    const double Unit = 24;
    const double TextSize = 15, PillTextSize = 14.5, WordsSize = 13;
    public const double PillHeight = 20;
    /// <summary>The room between the digits and the pill's sides where they are straight; round ends add what their
    /// curve takes at the digits' height (<see cref="PillPadding"/>).</summary>
    public const double PillInset = 6;
    public const double ArrowSize = 17;
    public const double Gap = 5;
    /// <summary>Clear all around, so nothing touches the picture's edges: more than a point however small the drawing.
    /// </summary>
    static double Margin(double k) => 1.5 * Math.Max(1, k);
    /// <summary>The room the sparkline keeps past its end dot for its ray, cut off when it has none (beside the arrow).
    /// </summary>
    public const double RayRoom = 3.5;
    const double BellSize = 17, SymbolSize = 18;
    /// <summary>At the side of the screen: the most a line of words may take, the room between the lines, and the
    /// arrow's line (less than its square, which is mostly clear above and below it).</summary>
    const double SideWidth = 56, SideGap = 5, SideArrow = 13;

    /// <summary>One piece of the picture: active insulin is last, after everything that is the glucose's.</summary>
    public enum Part { Bell, Value, Pill, Mark, Spark, Iob, Symbol, Words }

    static DrawFont Font(double k) => DrawFont.Digits(TextSize * k, FontWeight.Semibold);
    /// <summary>The words beside a symbol: a time left as the value, what isn't a number smaller and lighter.</summary>
    static DrawFont WordsFont(string words, double k) => words.Length > 0 && char.IsAsciiDigit(words[0])
        ? Font(k) : Ink.Font(WordsSize * k, FontWeight.Regular);
    /// <summary>The digits cut out of the pill: bold, so the strokes stay open.</summary>
    static DrawFont PillFont(double k) => DrawFont.Digits(PillTextSize * k, FontWeight.Bold);

    /// <summary>The corner radius of each choice: square, rounded, round (a capsule).</summary>
    public static double PillRadius(MenubarCorners c) => c switch
    {
        MenubarCorners.Square => 0,
        MenubarCorners.Rounded => 6.5,
        _ => PillHeight / 2,
    };

    /// <summary>The room on each side of the digits: <see cref="PillInset"/> plus how far the corner's curve reaches in
    /// at the digits' top and bottom, so a capsule is only as much wider as its round ends need.</summary>
    public static double PillPadding(MenubarCorners c)
    {
        var r = PillRadius(c);
        var d = Math.Max(0, PillFont(1).CapHeight / 2 - (PillHeight / 2 - r));
        return Math.Ceiling((PillInset + r - Math.Sqrt(r * r - d * d)) * 2) / 2;
    }

    public static double PillWidth(string text, MenubarCorners c = MenubarCorners.Round) =>
        Ink.Width(text, PillFont(1)) + 2 * PillPadding(c);

    /// <summary>The words beside a symbol: the warm-up's time left, or what it stands for.</summary>
    public static string Words(MenubarTitle title) => title.Mark switch
    {
        MenubarMark.Symbol { Name: GlucoseCard.NoReadingsSymbol } => L10n.T("No readings"),
        MenubarMark.Symbol { Name: MenubarTitle.EndedSymbol } => title.Text,
        MenubarMark.Symbol => title.Value,
        _ => "",
    };

    /// <summary>The picture's pieces, left to right (<paramref name="vertical"/>: top to bottom, for a taskbar at the
    /// side). The arrow (or ring) always follows the value.</summary>
    public static List<Part> Parts(MenubarTitle title, MenubarRoom room = MenubarRoom.All, bool vertical = false)
    {
        var parts = new List<Part>();
        var beside = room != MenubarRoom.ValueOnly;
        if (title.Muted && beside) parts.Add(Part.Bell);
        if (title.Mark is MenubarMark.Symbol)
        {
            parts.Add(Part.Symbol);
            var words = Words(title);
            // the time left is this state's number: it stays; a line too long for the side is in the tooltip
            if (words.Length > 0 && (beside || title.Value.Length > 0)
                && !(vertical && Ink.Width(words, WordsFont(words, 1)) > SideWidth))
                parts.Add(Part.Words);
            return parts;
        }
        var spark = title.Spark != null && room == MenubarRoom.All && !vertical;
        if (spark && title.SparkLeft) parts.Add(Part.Spark);
        parts.Add(title.Pill ? Part.Pill : Part.Value);
        if (beside && title.Mark is MenubarMark.Arrow or MenubarMark.Ring) parts.Add(Part.Mark);
        if (spark && !title.SparkLeft) parts.Add(Part.Spark);
        if (beside && title.Iob != null) parts.Add(Part.Iob);
        return parts;
    }

    /// <summary>The sparkline's width: without its ray it leaves out the room the ray takes.</summary>
    public static double SparkWidth(MenubarSpark s) => GlucoseCard.SparkSize.Width - (s.Ray ? 0 : RayRoom);

    /// <summary>A piece's room in points of a drawing <see cref="Unit"/> tall.</summary>
    static Size Measure(Part part, MenubarTitle title) => part switch
    {
        Part.Bell => MenubarSymbols.InkSize(MenubarSymbols.Bell, BellSize),
        Part.Value => new(Ink.Width(title.Value, Font(1)), Font(1).CapHeight),
        Part.Pill => new(PillWidth(title.Value, title.Corners), PillHeight),
        Part.Mark => new(ArrowSize, ArrowSize),
        Part.Spark => new(title.Spark is { } s ? SparkWidth(s) : 0, GlucoseCard.SparkSize.Height),
        Part.Iob => new(Ink.Width(title.Iob ?? "", Font(1)), Font(1).CapHeight),
        Part.Symbol => MenubarSymbols.InkSize(((MenubarMark.Symbol)title.Mark).Name, SymbolSize),
        _ => Words(title) is var words && WordsFont(words, 1) is var font
            ? new(Ink.Width(words, font), font.CapHeight) : default,
    };

    /// <summary>Where each piece goes, in points, and the picture's size in whole ones.</summary>
    static (Size Size, List<(Part Part, Rect Box)> Boxes) Layout(
        MenubarTitle title, double height, MenubarRoom room, bool vertical)
    {
        var k = height / Unit;
        var parts = Parts(title, room, vertical).ConvertAll(p => (Part: p, Size: Measure(p, title)));
        var boxes = new List<(Part, Rect)>(parts.Count);
        var margin = Margin(k);
        if (vertical)
        {
            var width = Math.Ceiling(parts.Max(p => p.Size.Width) * k + 2 * margin);
            // a round digit reaches over its line, a decimal comma under it
            var y = 2 * margin;
            foreach (var (part, size) in parts)
            {
                var h = (part == Part.Mark ? SideArrow : size.Height) * k;
                boxes.Add((part, new Rect((width - size.Width * k) / 2, y, size.Width * k, h)));
                y += h + SideGap * k;
            }
            return (new Size(width, Math.Ceiling(y - SideGap * k + 3 * margin)), boxes);
        }
        var x = margin;
        foreach (var (part, size) in parts)
        {
            boxes.Add((part, new Rect(x, (height - size.Height * k) / 2, size.Width * k, size.Height * k)));
            x += (size.Width + Gap) * k;
        }
        return (new Size(Math.Ceiling(x - Gap * k + margin), height), boxes);
    }

    /// <summary>The size in points of <paramref name="title"/> drawn <paramref name="height"/> tall. Standing
    /// (<paramref name="vertical"/>), <paramref name="height"/> says how large its pieces are, as on a taskbar below,
    /// and the picture is as tall as they need.</summary>
    public static Size SizeOf(MenubarTitle title, double height, MenubarRoom room, bool vertical = false) =>
        Layout(title, height, room, vertical).Size;

    /// <summary>The bar's own ink and the value's.</summary>
    public static (Color Bar, Color Ink) Inks(MenubarTitle title, bool dark)
    {
        var bar = MenubarInk.Plain(dark);
        return (bar, MenubarInk.Rgb(title.Tint, dark) ?? bar);
    }

    /// <summary><paramref name="title"/> for a dark or light bar, <paramref name="scale"/> pixels a point: RGBA,
    /// premultiplied, on nothing. The caller disposes it.</summary>
    public static SKBitmap Draw(
        MenubarTitle title, double height, double scale, bool dark, MenubarRoom room, bool vertical)
    {
        var (size, boxes) = Layout(title, height, room, vertical);
        var picture = new SKBitmap(new SKImageInfo(
            Pixels(size.Width, scale), Pixels(size.Height, scale), SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(picture);
        sk.Clear(SKColors.Transparent);
        // from here on in pixels
        var ctx = new Canvas(sk);
        var k = height / Unit * scale;
        var (bar, ink) = Inks(title, dark);
        foreach (var (part, points) in boxes)
        {
            var box = new Rect(points.X * scale, points.Y * scale, points.Width * scale, points.Height * scale);
            switch (part)
            {
                case Part.Bell:
                    MenubarSymbols.Draw(sk, MenubarSymbols.Bell, box, BellSize * k, MenubarInk.Grey(dark));
                    break;
                case Part.Value: Line(ctx, title.Value, Font(k), box, ink, title.Strike); break;
                case Part.Pill:
                    Pill(ctx, title.Value, PillFont(k), box, ink, PillRadius(title.Corners) / PillHeight);
                    break;
                case Part.Mark:
                    using (var mark = Mark(title.Mark, (int)(ArrowSize * k + 1e-6), ink))
                        Put(sk, mark, box, box.MidX - (mark?.Width ?? 0) / 2.0);
                    break;
                case Part.Spark:
                    // the line in the bar's ink (grey when stale), its tip and end dot in the value's
                    var s = title.Spark!;
                    using (var line = GlucoseCard.Sparkline(
                        s.Readings, s.Now, s.Bands, s.Rate, stale: title.Strike,
                        title.Tint is MenubarTint.Grey ? ink : bar, dot: ink, s.Ray, scale: k))
                        Put(sk, line, box, box.MinX);
                    break;
                case Part.Iob: Line(ctx, title.Iob!, Font(k), box, bar, title.IobStruck); break;
                case Part.Symbol:
                    MenubarSymbols.Draw(
                        sk, ((MenubarMark.Symbol)title.Mark).Name, box, SymbolSize * k, MenubarInk.Grey(dark));
                    break;
                case Part.Words:
                    var words = Words(title);
                    Line(ctx, words, WordsFont(words, k), box, MenubarInk.Grey(dark), strike: false);
                    break;
            }
        }
        sk.Flush();
        return picture;
    }

    /// <summary>The pixels that hold <paramref name="points"/>.</summary>
    public static int Pixels(double points, double scale) => (int)Math.Ceiling(points * scale - 1e-6);

    /// <summary>One line of text centred in <paramref name="box"/> on its cap height, its feet on a whole pixel; struck
    /// through while old.</summary>
    static void Line(Canvas ctx, string text, DrawFont font, Rect box, Color ink, bool strike)
    {
        var width = Ink.Width(text, font);
        double x = box.MidX - width / 2, y = Num.Rounded(box.MidY + font.CapHeight / 2);
        Ink.Draw(ctx, text, x, y, font, ink);
        if (!strike) return;
        var h = Math.Max(1, Num.Rounded(font.Size / 13));
        ctx.SetFillColor(ink);
        ctx.Fill(new Rect(x, Num.Rounded(y - font.CapHeight / 2 - h / 2), width, h));
    }

    /// <summary>The filled pill with <paramref name="text"/> cut out of it (the bar shows through the
    /// digits).</summary>
    static void Pill(Canvas ctx, string text, DrawFont font, Rect box, Color fill, double corner)
    {
        double x = Num.Rounded(box.MinX), h = Num.Rounded(box.Height);
        var rect = new Rect(x, Num.Rounded(box.MidY - h / 2), Num.Rounded(box.MaxX) - x, h);
        ctx.SetFillColor(fill);
        ctx.Fill(DrawPath.RoundedRect(rect, corner * h, corner * h));
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.DestinationOut);
        Line(ctx, text, font, rect, fill, strike: false);
        ctx.RestoreGState();
    }

    static SKBitmap? Mark(MenubarMark mark, int size, Color ink) => mark switch
    {
        MenubarMark.Arrow a => GlucoseCard.TrendImage(a.Rate, a.Band, a.Arrows, size, ink, scale: 1),
        MenubarMark.Ring => GlucoseCard.TrendImage(null, null, ArrowStyle.Turning, size, ink, scale: 1),
        _ => null,
    };

    /// <summary><paramref name="picture"/> from <paramref name="x"/>, centred by <paramref name="box"/>'s height, pixel
    /// on pixel.</summary>
    static void Put(SKCanvas sk, SKBitmap? picture, Rect box, double x)
    {
        if (picture is null) return;
        sk.DrawBitmap(
            picture, (float)Num.Rounded(x), (float)Num.Rounded(box.MidY - picture.Height / 2.0),
            new SKSamplingOptions(SKFilterMode.Nearest));
    }
}

/// <summary>The Material Symbols (Apache 2.0; viewBox 0 -960 960 960) Android draws where the Mac has an SF Symbol, by
/// the SF Symbol's name.</summary>
static class MenubarSymbols
{
    public const string Bell = "bell.slash";

    static readonly Dictionary<string, Lazy<(SKPath Path, SKRect Ink)>> all = new()
    {
        // notifications_off
        [Bell] = Glyph(
            "M160-200v-80h80v-280q0-33 8.5-65t25.5-61l60 60q-7 16-10.5 32.5T320-560v280h248L56-792l56-56 736 736-"
            + "56 56-146-144H160Zm560-154-80-80v-126q0-66-47-113t-113-47q-26 0-50 8t-44 24l-58-58q20-16 43-28t49-18"
            + "v-28q0-25 17.5-42.5T480-880q25 0 42.5 17.5T540-820v28q80 20 130 84.5T720-560v206Zm-276-50Zm36 324q-3"
            + "3 0-56.5-23.5T400-160h160q0 33-23.5 56.5T480-80Zm33-481Z"),
        // hourglass_top
        [MenubarTitle.WarmupSymbol] = Glyph(
            "M320-160h320v-120q0-66-47-113t-113-47q-66 0-113 47t-47 113v120ZM160-80v-80h80v-120q0-61 28.5-114.5T3"
            + "48-480q-51-32-79.5-85.5T240-680v-120h-80v-80h640v80h-80v120q0 61-28.5 114.5T612-480q51 32 79.5 85.5T"
            + "720-280v120h80v80H160Z"),
        // sports_score
        [MenubarTitle.EndedSymbol] = Glyph(
            "M360-720h80v-80h-80v80Zm160 0v-80h80v80h-80ZM360-400v-80h80v80h-80Zm320-160v-80h80v80h-80Zm0 160v-80"
            + "h80v80h-80Zm-160 0v-80h80v80h-80Zm160-320v-80h80v80h-80Zm-240 80v-80h80v80h-80ZM200-160v-640h80v80h8"
            + "0v80h-80v80h80v80h-80v320h-80Zm400-320v-80h80v80h-80Zm-160 0v-80h80v80h-80Zm-80-80v-80h80v80h-80Zm16"
            + "0 0v-80h80v80h-80Zm80-80v-80h80v80h-80Z"),
        // sensors_off
        [GlucoseCard.NoReadingsSymbol] = Glyph(
            "M791-55 325-521q-2 10-3.5 20t-1.5 21q0 33 12.5 62t34.5 51l-57 57q-32-33-51-76.5T240-480q0-28 6-54t17"
            + "-49l-59-59q-21 36-32.5 76.5T160-480q0 67 25 125t69 101l-57 57q-54-55-85.5-127.5T80-480q0-62 17.5-117"
            + "T146-700l-91-91 57-57 736 736-57 57Zm23-205-58-58q21-36 32.5-76.5T800-480q0-67-25-125t-69-101l57-57q"
            + "54 54 85.5 126.5T880-480q0 61-17.5 116.5T814-260ZM697-377l-62-62q2-10 3.5-20t1.5-21q0-33-12.5-62T593"
            + "-593l57-57q32 32 51 75.5t19 94.5q0 28-6 54t-17 49Z"),
    };

    static Lazy<(SKPath, SKRect)> Glyph(string data) => new(() =>
    {
        var path = SKPath.ParseSvgPathData(data);
        return (path, path.TightBounds);
    });

    /// <summary>What <paramref name="name"/> shows at <paramref name="size"/>, without the symbol's padding.</summary>
    public static Size InkSize(string name, double size)
    {
        var ink = all[name].Value.Ink;
        return new Size(ink.Width * size / 960, ink.Height * size / 960);
    }

    /// <summary><paramref name="name"/> <paramref name="size"/> square, what it shows centred in
    /// <paramref name="box"/>. </summary>
    public static void Draw(SKCanvas sk, string name, Rect box, double size, Color ink)
    {
        var (path, shown) = all[name].Value;
        var k = (float)(size / 960);
        using var paint = new SKPaint
        {
            IsAntialias = true,
            ColorF = new SKColorF((float)ink.R, (float)ink.G, (float)ink.B, (float)ink.Alpha),
        };
        sk.Save();
        sk.Translate((float)box.MidX - shown.MidX * k, (float)box.MidY - shown.MidY * k);
        sk.Scale(k);
        sk.DrawPath(path, paint);
        sk.Restore();
    }
}
