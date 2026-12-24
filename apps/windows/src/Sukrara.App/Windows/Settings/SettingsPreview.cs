// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What a picture is drawn for: the screen's pixels, the theme and what it stands on.</summary>
/// <param name="Scale">Pixels a point.</param>
/// <param name="Contrast">A contrast theme.</param>
/// <param name="Ground">What is behind it, opaque: the renderer erases around its marks with it.</param>
/// <param name="Ink">The colour of the text beside it.</param>
readonly record struct PictureLight(double Scale, bool Dark, bool Contrast, Color Ground, Color Ink);

/// <summary>A picture in the settings, always by the code that draws the real thing (docs/SETTINGS.md §3, "Previews are
/// real"; SettingsPreview.swift). Two that are equal look the same, so a page that changed redraws only what did.</summary>
abstract record RowPicture
{
    RowPicture() { }

    /// <summary>Its size, points.</summary>
    public abstract Size Size { get; }
    /// <summary>The room it is drawn in around that: a ring's flowers reach past the card.</summary>
    public virtual double Overflow => 0;
    /// <summary>The picture, <see cref="Overflow"/> larger on every side; null = nothing to draw. The caller disposes it.
    /// </summary>
    public abstract SKBitmap? Draw(PictureLight light);

    /// <summary>What Narrator says of it as a preview; null = nothing of its own.</summary>
    public virtual string? Spoken => null;

    /// <summary>The side of a row's picture.</summary>
    public const double InRow = 30;
    static Size Square(double side) => new(side, side);

    /// <summary>One of Windows' icon font: the windows draw it themselves.</summary>
    public sealed record Glyph(string Symbol) : RowPicture
    {
        public override Size Size => Square(20);
        public override SKBitmap? Draw(PictureLight light) => null;
    }

    /// <summary>One of the shared drawings (a set, a pump), sharp at any size: the windows draw it themselves.</summary>
    public sealed record Drawing(Picture Of, double Side = 40) : RowPicture
    {
        public override Size Size => Square(Side);
        public override SKBitmap? Draw(PictureLight light) => null;
    }

    /// <summary>Another app or service, by its own icon.</summary>
    public sealed record Service(AppService Of, double Side = InRow) : RowPicture
    {
        public override Size Size => Square(Side);

        public override SKBitmap Draw(PictureLight light)
        {
            var px = Math.Max(1, (int)Math.Ceiling(Side * light.Scale));
            var picture = new SKBitmap(new SKImageInfo(px, px, SKColorType.Rgba8888, SKAlphaType.Premul));
            using var canvas = new SKCanvas(picture);
            canvas.Clear(SKColors.Transparent);
            ServiceArt.Draw(canvas, Of, new Rect(0, 0, px, px));
            return picture;
        }
    }

    /// <summary>One the icon font has no picture of.</summary>
    public sealed record Pane(PaneIcon Icon) : RowPicture
    {
        public override Size Size => Square(20);
        public override SKBitmap Draw(PictureLight light) => Icon.Draw(20, light.Scale, light.Ink);
    }

    /// <summary>The example's day or the person's own (<paramref name="Own"/>), <paramref name="Width"/> points wide,
    /// everything in proportion, with their settings.</summary>
    public sealed record Example(
        ExampleCard.Picture Of, GraphConfig Config, GlucoseUnit Unit, ExampleCard.Quiet Quiet, double Width,
        CardData? Own = null) : RowPicture
    {
        double Factor => Width / Of.Size.Width;
        public override Size Size => new(Width, Of.Size.Height * Factor);
        public override double Overflow => Of is ExampleCard.Picture.Card or ExampleCard.Picture.Header
            ? GlucoseCard.OverflowRoom * Factor : 0;

        public override SKBitmap Draw(PictureLight light) => ExampleCard.Image(
            Of, CardSurface.SettingsExample, Config, Unit, light.Dark, light.Scale * Factor, Quiet, Own, light.Contrast,
            light.Ground).Image;

        /// <summary>What Narrator says of it; an example says that it is one.</summary>
        public override string Spoken
        {
            get
            {
                var card = ExampleCard.Describe(Of, CardSurface.SettingsExample, Config, Unit, Quiet, Own);
                return Own is null ? L10n.F($"Example: {card}") : card;
            }
        }
    }

    /// <summary>The infusion set's own icon (the card's), or a pod's, in the colour of the words beside it: the card's for how
    /// it is doing, else the text's.</summary>
    public sealed record SetGlyph(bool Pod, CareLevel Level = CareLevel.Ok, double Side = 18) : RowPicture
    {
        public override Size Size => Square(Side);

        public override SKBitmap Draw(PictureLight light)
        {
            using var shape = PumpPartLine.SetIcon(Pod, Side, light.Scale);
            var ink = PumpPartLine.Color(Level, light.Dark) ?? light.Ink;
            using var tint = SKColorFilter.CreateBlendMode(new SKColor(
                Byte(ink.R), Byte(ink.G), Byte(ink.B), Byte(ink.Alpha)), SKBlendMode.SrcIn);
            using var paint = new SKPaint { ColorFilter = tint };
            var picture = new SKBitmap(shape.Info);
            using var canvas = new SKCanvas(picture);
            canvas.Clear();
            canvas.DrawBitmap(shape, 0, 0, SKSamplingOptions.Default, paint);
            return picture;
        }

        static byte Byte(double part) => (byte)Num.Int(Math.Clamp(part, 0, 1) * 255);
    }

    /// <summary>A pump status' own icon, as beside the glucose.</summary>
    public sealed record StatusIcon(FloorKind Kind, double Side = 18) : RowPicture
    {
        public override Size Size => Square(Side);
        public override SKBitmap Draw(PictureLight light) => PumpPreview.Icon(Kind, Side, light.Scale, light.Dark);
    }

    /// <summary>A status on the pump status line.</summary>
    public sealed record Status(FloorKind Kind, bool Shaded) : RowPicture
    {
        public override Size Size => Square(InRow);
        public override SKBitmap Draw(PictureLight light) =>
            PumpPreview.Tile(Kind, Shaded, InRow, light.Scale, light.Ground, light.Dark, light.Contrast);
    }

    /// <summary>The icon beside the graph of a part's time left; null = the sensor's.</summary>
    public sealed record TimeLeft(PartKind? Part) : RowPicture
    {
        public override Size Size => Square(InRow);
        public override SKBitmap Draw(PictureLight light) =>
            PumpPartLine.Icon(Part, InRow, light.Dark, light.Ground, light.Scale);
    }

    /// <summary>The active insulin's shape, as the card draws it.</summary>
    public sealed record Shape(PumpCard Card, PumpShapeKind Kind, PumpScale Scale, double Wide = InRow) : RowPicture
    {
        public override Size Size => Square(Wide);
        public override SKBitmap? Draw(PictureLight light) => PumpPreview.Image(
            Card, Kind, Scale, now: 0, CardWords.Current, Wide, light.Scale, light.Ground, light.Dark);

        /// <summary>With the example's numbers.</summary>
        public static Shape Of(PumpLook look) => new(
            PumpPreview.Card(now: 0, iob: ExampleCard.Iob, rate: ExampleCard.Rate, usual: ExampleCard.Rate), look.Shape,
            look.Scale);
    }

    /// <summary>The example's reservoir or battery as the card writes it.</summary>
    public sealed record Badge(PartKind Part, BadgeFormat Format) : RowPicture
    {
        const double Tall = 13;
        public override Size Size
        {
            get
            {
                using var picture = ExampleCard.Badge(Part, Format, Tall, scale: 1, dark: false);
                return new Size(picture?.Width ?? 0, picture?.Height ?? Tall);
            }
        }
        public override SKBitmap? Draw(PictureLight light) =>
            ExampleCard.Badge(Part, Format, Tall, light.Scale, light.Dark);
    }

    /// <summary>The trend's mark in a look of its own.</summary>
    public sealed record Arrow(double Rate, int Band, ArrowStyle Look) : RowPicture
    {
        public override Size Size => Square(26);
        public override SKBitmap Draw(PictureLight light) =>
            GlucoseCard.TrendImage(Rate, Band, Look, 26, light.Ink, light.Scale);
    }

    /// <summary>A value and its arrow as the card shows them (<c>GlucoseCard.Face</c>, surface <c>trend-preview</c>), and
    /// under them where the trend comes from with its rate.</summary>
    public sealed record Trend(GlucoseLook Look, ArrowStyle Arrows, string Line, string Said) : RowPicture
    {
        const double Digits = 34, Mark = 26, Words = 13, Gap = 5;
        public override Size Size => new(440, 72);
        public override string Spoken => Said;

        public override SKBitmap Draw(PictureLight light)
        {
            var picture = new SKBitmap(new SKImageInfo(
                (int)Math.Ceiling(Size.Width * light.Scale), (int)Math.Ceiling(Size.Height * light.Scale),
                SKColorType.Rgba8888, SKAlphaType.Premul));
            using var sk = new SKCanvas(picture);
            sk.Clear(SKColors.Transparent);
            var ctx = new Canvas(sk);
            ctx.ScaleBy(light.Scale, light.Scale);
            var ink = Look.Strike ? light.Ink.A(0.6) : light.Ink;
            var font = DrawFont.Rounded(Digits, FontWeight.Bold);
            var text = Look.Text ?? "";
            var marked = Look.Trend != null;
            var width = Ink.Width(text, font) + (marked ? Gap + Mark : 0);
            double x = (Size.Width - width) / 2, y = 34;
            Ink.Draw(ctx, text, x, y, font, ink, strike: Look.Strike);
            if (marked)
            {
                using var mark = GlucoseCard.TrendImage(
                    Look.Trend == TrendMark.Arrow ? Look.Rate : null, Look.Band, Arrows, Mark, ink, light.Scale);
                using var image = SKImage.FromBitmap(mark);
                ctx.Draw(image, new Rect(x + width - Mark, y - font.CapHeight / 2 - Mark / 2, Mark, Mark));
            }
            Ink.Draw(
                ctx, Line, Size.Width / 2, 62, DrawFont.System(Words, FontWeight.Regular), light.Ink.A(0.7), align: 0.5);
            sk.Flush();
            return picture;
        }
    }

    /// <summary>The glucose as the taskbar shows it, on a piece of one.</summary>
    public sealed record Taskbar(MenubarTitle Title) : RowPicture
    {
        const double Tall = 32, Pad = 8;
        double Wide => MenubarPicture.SizeOf(Title, Tall, MenubarRoom.All).Width;
        public override Size Size => new(Wide + 2 * Pad, Tall);

        public override SKBitmap Draw(PictureLight light)
        {
            var grey = (light.Dark ? MenubarInk.DarkBars : MenubarInk.LightBars)[1];
            using var title = MenubarPicture.Draw(
                Title, Tall, light.Scale, light.Dark, MenubarRoom.All, vertical: false);
            var picture = new SKBitmap(new SKImageInfo(
                title.Width + 2 * (int)Math.Round(Pad * light.Scale), title.Height, SKColorType.Rgba8888,
                SKAlphaType.Premul));
            using var sk = new SKCanvas(picture);
            sk.Clear(SKColors.Transparent);
            var ctx = new Canvas(sk);
            ctx.SetFillColor(new Color(grey, grey, grey));
            var r = 4 * light.Scale;
            ctx.Fill(DrawPath.RoundedRect(new Rect(0, 0, picture.Width, picture.Height), r, r));
            sk.DrawBitmap(
                title, (float)Math.Round(Pad * light.Scale), 0, new SKSamplingOptions(SKFilterMode.Nearest));
            sk.Flush();
            return picture;
        }
    }

    /// <summary>The time in range ring's rewards, as the card guide shows them.</summary>
    public sealed record Rewards(GraphConfig Config, GlucoseUnit Unit) : RowPicture
    {
        static Guide.Item Item => Guide.Items.First(i => i.Id == "metric-rewards");
        public override Size Size => Guide.Size(Item);
        public override SKBitmap Draw(PictureLight light) =>
            Guide.Image(Item, Config, Unit, light.Dark, CardSurface.Guide, light.Scale);
    }

    /// <summary>The chosen shape across active insulin (its colour, up to the darkest) and down the insulin rate (its tip or
    /// waves: none, her average, the longest).</summary>
    public sealed record ShapeTable(PumpShapeKind Kind, PumpScale Scale, ShapeData Data) : RowPicture
    {
        const double Cell = 54, Label = 96, Head = 40, Gap = 6;
        ValueList<double> Columns => PumpPreview.Columns(Scale.Colour(Data.Typical));
        ValueList<(double Rate, string Word)> Lines => InsulinShapePage.Lines(Scale, Data);
        public override Size Size => new(
            Label + Columns.Count * (Cell + Gap), Head + Lines.Count * (Cell + Gap));

        public override SKBitmap Draw(PictureLight light)
        {
            var picture = new SKBitmap(new SKImageInfo(
                (int)Math.Ceiling(Size.Width * light.Scale), (int)Math.Ceiling(Size.Height * light.Scale),
                SKColorType.Rgba8888, SKAlphaType.Premul));
            using var sk = new SKCanvas(picture);
            sk.Clear(SKColors.Transparent);
            var ctx = new Canvas(sk);
            ctx.ScaleBy(light.Scale, light.Scale);
            DrawFont strong = DrawFont.System(13, FontWeight.Medium), small = DrawFont.System(12, FontWeight.Regular);
            var quiet = light.Ink.A(0.7);
            void Axis(string title, string detail, double x, double y, double align)
            {
                Ink.Draw(ctx, title, x, y, strong, light.Ink, align);
                Ink.Draw(ctx, detail, x, y + 14, small, quiet, align);
            }
            Axis(Kind == PumpShapeKind.Drop ? L10n.T("Tip") : L10n.T("Waves"), L10n.T("insulin rate"), 0, 12, 0);
            var middle = Label + (Size.Width - Label) / 2;
            Ink.Draw(ctx, $"{L10n.T("Colour")}: {L10n.T("active insulin")}", middle, 12, small, quiet, align: 0.5);
            for (var c = 0; c < Columns.Count; c++)
                Ink.Draw(
                    ctx, InsulinShapePage.Units(Columns[c]), Label + c * (Cell + Gap) + Cell / 2, 32, small, quiet,
                    align: 0.5);
            for (var l = 0; l < Lines.Count; l++)
            {
                var (rate, word) = Lines[l];
                var top = Head + l * (Cell + Gap);
                Axis(InsulinShapePage.Rate(rate), word, 0, top + Cell / 2 - 2, 0);
                for (var c = 0; c < Columns.Count; c++)
                {
                    using var shape = new Shape(Data.Card(Columns[c], rate), Kind, Scale, Cell).Draw(light);
                    if (shape is null) continue;
                    using var image = SKImage.FromBitmap(shape);
                    ctx.Draw(image, new Rect(Label + c * (Cell + Gap), top, Cell, Cell));
                }
            }
            sk.Flush();
            return picture;
        }
    }
}

/// <summary>The preview of a page: its picture with the example's data or the person's own, one click apart.</summary>
static class SettingsPreview
{
    extension(SettingsModel model)
    {
        /// <summary>The card's settings in use (or <paramref name="config"/>) as the previews draw them: with the pump's own
        /// arrow, when it sends one.</summary>
        public GraphConfig Drawn(GraphConfig? config = null) =>
            (config ?? model.Graph) with { PumpArrows = model.PumpArrows() };

        /// <summary>How long the example's treatments quiet the alerts: as the person's card draws theirs, by the rules in
        /// use.</summary>
        public ExampleCard.Quiet ExampleQuiet
        {
            get
            {
                var rules = model.ShownAlerts;
                double? Length(string k) => CardAlertsMapping.MuteEnd(new GraphMark(0, k, 0), rules);
                return new ExampleCard.Quiet(Length("rapid"), Length("carbs"));
            }
        }

        /// <summary>A metric, a status or the last treatment as the card draws it, in its row.</summary>
        public RowPicture MetricPicture(ExampleCard.Picture picture) =>
            new RowPicture.Example(picture, model.Graph, model.Unit, model.ExampleQuiet, 36);

        /// <summary>A header with <paramref name="config"/>, under its choice.</summary>
        public RowPicture HeaderPicture(ExampleCard.Picture picture, GraphConfig config, double width) =>
            new RowPicture.Example(picture, model.Drawn(config), model.Unit, model.ExampleQuiet, width);

        /// <summary>A page's preview: <paramref name="example"/>, a third larger than in the panel, every metric across the
        /// page.</summary>
        /// <param name="config">The settings to draw with when they aren't the ones in use.</param>
        /// <param name="yoursGreyed">Why there is nothing of theirs to show.</param>
        /// <param name="note">One line about it.</param>
        public SettingsSection Preview(
            ExampleCard.Picture example, GraphConfig? config = null, Greyed? yoursGreyed = null, string? note = null)
        {
            var own = model.CardData();
            var why = yoursGreyed ?? Greyed.Unless(own != null, L10n.T("No readings yet"));
            var yours = model.PreviewsYours && why is null;
            var width = example is ExampleCard.Picture.Header { All: true } ? 500 : 452;
            return SharedSections.Preview(new PreviewRow(
                new RowPicture.Example(
                    example, model.Drawn(config), model.Unit, model.ExampleQuiet, width, yours ? own : null),
                yours, on => model.PreviewsYours = on)
            { YoursGreyed = why, Note = note });
        }
    }
}
