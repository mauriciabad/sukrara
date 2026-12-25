// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

// How the glucose and the pump reach Sukrara, as a small map (#315; FlowLine.swift, Android's `FlowLine`): the sensor
// and the pump at the left, Sukrara where the ways meet. The picture is `FlowMap`'s, from what the app knows; where
// everything stands is `FlowLayout`'s, the same in every app. This file measures, times and draws it; the control is
// Sukrara/Flow/FlowLine.
//
// A whole line works without internet, a dashed one needs it, and each way has its sign. What stopped is red up to a
// broken link, what isn't on the card ends at a crossed-out eye, and a faint line carries nothing.

/// <summary>The names' font, measured as it is drawn.</summary>
/// <param name="Size">Windows' caption size with the person's text size.</param>
sealed record FlowFont(double Size) : FlowInk
{
    public DrawFont At(double scale) => DrawFont.System(Size * scale, FontWeight.Medium);

    public double LineHeight => Num.Rounded(Size * 1.36);
    public double Width(string text) => Math.Ceiling(Ink.Width(text, At(1)));
}

/// <summary>When the drops run: everywhere, or right after a change only where something new goes through; and their
/// loop.</summary>
static class FlowRuns
{
    /// <summary>How long Sukrara pops when a drop has reached it (ms).</summary>
    public const double Pop = 320;

    public enum Step { New, All, Rest }

    /// <summary>What a map does while it can be seen: after a change, what is new (<paramref name="fresh"/>: its ms,
    /// null = the page just opened); then every drop, each time for <paramref name="all"/> ms, with <c>FlowBeat</c>'s
    /// rest after it. It ends when <paramref name="stop"/> says so, or when nothing moves.</summary>
    /// <param name="sleep">Waits so many ms.</param>
    public static async Task Loop(
        double? fresh, double all, Func<double, CancellationToken, Task> sleep, Action<Step> show,
        CancellationToken stop)
    {
        async Task Once(Step step, double ran)
        {
            if (ran > 0)
            {
                show(step);
                await sleep(ran, stop);
                show(Step.Rest);
            }
            await sleep(FlowBeat.RestAfter(ran), stop);
        }
        try
        {
            if (fresh is { } first) await Once(Step.New, first);
            while (all > 0) await Once(Step.All, all);
        }
        catch (OperationCanceledException) when (stop.IsCancellationRequested) { }
    }

    /// <summary>When the last drop of <paramref name="runs"/> has stopped and Sukrara has popped (ms); 0 = nothing
    /// moves. </summary>
    public static double End(FlowPlan plan, ValueList<FlowRun> runs) =>
        runs.Count == 0 ? 0 : Math.Max(runs.Max(r => r.End), Lands(runs, plan) + Pop ?? 0);

    /// <summary>When the first drop reaches Sukrara; null = none does.</summary>
    static double? Lands(ValueList<FlowRun> runs, FlowPlan plan) =>
        runs.Where(r => plan.Tracks[r.Track].Way is { To: FlowPlace.Sukrara, Now: FlowNow.Works })
            .Min(r => (double?)r.End);

    /// <summary>The drops of <paramref name="to"/>; with the map before it, only where something goes through that
    /// didn't, the first at once.</summary>
    public static ValueList<FlowRun> Of(FlowPlan to, FlowPlan? since)
    {
        var all = to.Runs();
        if (since is null) return all;
        var fresh = all.Where(r =>
        {
            var t = to.Tracks[r.Track];
            return t.Way.Now == FlowNow.Works && since.Track(t.Way) is not { Way.Now: FlowNow.Works, Faint: false };
        }).ToList();
        var first = fresh.Count == 0 ? 0 : fresh.Min(r => r.Start);
        return [.. fresh.Select(r => r with { Start = r.Start - first, End = r.End - first })];
    }

    /// <summary>The way of a plan between the same stops as <paramref name="way"/>; null = there is none.</summary>
    public static FlowTrack? Track(this FlowPlan plan, FlowWay way) =>
        plan.Tracks.FirstOrDefault(t => t.Way.From == way.From && t.Way.To == way.To);

    /// <summary>Where <paramref name="run"/>'s drop is at <paramref name="clock"/> (ms); null = it isn't on its way.
    /// </summary>
    public static FlowPoint? Drop(FlowRun run, FlowPlan plan, double clock)
    {
        if (clock < run.Start || clock >= run.End) return null;
        var p = plan.Tracks[run.Track].Points;
        // at one speed, as it goes on through the stops
        var at = (clock - run.Start) / (run.End - run.Start) * run.Until;
        var i = Math.Min((int)at, p.Count - 2);
        return p[i] + (p[i + 1] - p[i]) * (at - i);
    }

    /// <summary>How large Sukrara is at <paramref name="clock"/>, 1 = as always: it pops when the first drop reaches
    /// it.</summary>
    public static double Popped(ValueList<FlowRun> runs, FlowPlan plan, double clock) =>
        Lands(runs, plan) is { } lands && clock >= lands && clock <= lands + Pop
            ? 1 + 0.12 * Math.Sin(Math.PI * (clock - lands) / Pop) : 1;
}

/// <summary>The map's colours, the window's own.</summary>
/// <param name="Ink">Its texts'.</param>
/// <param name="Soft">Its secondary texts'.</param>
/// <param name="Red">What stopped.</param>
/// <param name="Ground">What the map stands on, opaque.</param>
/// <param name="Strong">A contrast theme: nothing is only faint.</param>
sealed record FlowInks(Color Ink, Color Soft, Color Red, Color Ground, bool Strong);

/// <summary>The map at one moment, between <paramref name="From"/> and <paramref name="To"/> at
/// <paramref name="Progress"/> (0…1). Without the drops, which move over it, and without Sukrara's own circle, which
/// pops: both are the control's to move.</summary>
sealed record FlowCanvas(FlowPlan To, FlowPlan? From, double Progress, FlowFont Font, FlowInks Inks)
{
    const double Whole = 2, Thin = 1.25;
    /// <summary>A sign's side, and how far apart two are.</summary>
    const double Sign = 12, Apart = 14;

    /// <summary>The picture, <paramref name="scale"/> pixels per pt.</summary>
    public SKBitmap Picture(double scale) => Paint(To.Width, To.Height, scale, (ctx, sk) =>
    {
        Ways(ctx, sk);
        foreach (var spot in To.Spots)
            if (spot.Stop.Place != FlowPlace.Sukrara) Circle(ctx, sk, spot, spot.At + Shift(spot.Stop.Place));
        foreach (var t in To.Texts) Name(ctx, t);
    });

    /// <summary>Sukrara's circle, <c>2 × Radius</c> wide, on its own.</summary>
    public SKBitmap Sukrara(double scale)
    {
        var spot = Meeting;
        return Paint(
            2 * spot.Radius, 2 * spot.Radius, scale,
            (ctx, sk) => Circle(ctx, sk, spot, new FlowPoint(spot.Radius, spot.Radius)));
    }

    /// <summary>Where Sukrara's middle is now.</summary>
    public FlowPoint SukraraAt => Meeting.At + Shift(FlowPlace.Sukrara);

    FlowSpot Meeting => To.Spots.First(s => s.Stop.Place == FlowPlace.Sukrara);

    static SKBitmap Paint(double width, double height, double scale, Action<Canvas, SKCanvas> body)
    {
        var picture = new SKBitmap(new SKImageInfo(
            Math.Max(1, (int)Math.Ceiling(width * scale)), Math.Max(1, (int)Math.Ceiling(height * scale)),
            SKColorType.Bgra8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(picture);
        sk.Clear(SKColors.Transparent);
        sk.Scale((float)scale);
        body(new Canvas(sk), sk);
        return picture;
    }

    // MARK: colours

    /// <summary>How dark a way is: its line and its head are one drawing, so they don't darken each other where they
    /// meet.</summary>
    double Dark(bool faint) => faint ? Inks.Strong ? 0.45 : 0.22 : Inks.Strong ? 1 : 0.55;

    static Color Faded(Color c, double by) => c.WithAlpha(c.Alpha * by);

    Color Line => Inks.Strong ? Inks.Ink : Inks.Soft;

    // MARK: stops and names

    FlowSpot? Before(FlowPlace place) => From?.Spots.FirstOrDefault(s => s.Stop.Place == place);

    /// <summary>How far <paramref name="place"/> still is from where it goes.</summary>
    FlowPoint Shift(FlowPlace place) =>
        Before(place) is { } was ? (was.At - To.Spots.First(s => s.Stop.Place == place).At) * (1 - Progress) : default;

    /// <summary>A new stop fades in.</summary>
    double Shown(FlowPlace place) => From is null || Before(place) != null ? 1 : Progress;

    /// <summary>A stop: a device's sign in a grey disc, an app's icon, an account's icon with a small cloud.</summary>
    void Circle(Canvas ctx, SKCanvas sk, FlowSpot spot, FlowPoint at)
    {
        var place = spot.Stop.Place;
        var box = Around(at, spot.Radius);
        ctx.SaveGState();
        ctx.SetAlpha(Shown(place) * (!spot.Stop.Grey ? 1 : Inks.Strong ? 0.7 : 0.45));
        ctx.BeginTransparencyLayer();
        if (ServiceOf(place) is { } service)
        {
            ServiceArt.Draw(sk, service, box);
            if (place.Kind == FlowKind.Account)
            {
                var badge = Around(at + new FlowPoint(spot.Radius * 0.75, spot.Radius * 0.72), 8);
                ctx.SetFillColor(Inks.Ground);
                ctx.FillEllipse(badge);
                FlowGlyphs.Draw(ctx, sk, FlowGlyph.Cloud, badge.Inset(2, 2), Inks.Ink);
            }
        }
        else
        {
            ctx.SetFillColor(Faded(Inks.Ink, 0.1));
            ctx.FillEllipse(box);
            if (Inks.Strong)
            {
                ctx.SetStrokeColor(Inks.Soft);
                ctx.SetLineWidth(1);
                ctx.StrokeEllipse(box.Inset(0.5, 0.5));
            }
            var sign = Around(at, 10);
            if (place is FlowPlace.Sensor or FlowPlace.Pump)
                FlowGlyphs.Device(ctx, sign, place == FlowPlace.Sensor, Inks.Ink);
            else
                FlowGlyphs.Draw(
                    ctx, sk, place == FlowPlace.Account ? FlowGlyph.Cloud : FlowGlyph.Apps, sign, Inks.Ink);
        }
        ctx.EndTransparencyLayer();
        ctx.RestoreGState();
    }

    /// <summary>The app's or the account's own icon; null = a sign in a disc (Android's other apps too: a computer's
    /// map has none of them).</summary>
    static AppService? ServiceOf(FlowPlace place) => place switch
    {
        FlowPlace.Juggluco => AppService.Juggluco,
        FlowPlace.LibreApp => AppService.LibreApp,
        FlowPlace.MiniMed => AppService.MiniMed,
        FlowPlace.EasyPatch => AppService.EasyPatch,
        FlowPlace.CareLink => AppService.CareLink,
        FlowPlace.LibreLinkUp => AppService.LibreLinkUp,
        FlowPlace.DexcomApp or FlowPlace.DexcomShare => AppService.Dexcom,
        FlowPlace.Nightscout => AppService.Nightscout,
        FlowPlace.EasyView => AppService.EasyView,
        FlowPlace.Other or FlowPlace.Sukrara => AppService.Sukrara,
        _ => null,
    };

    void Name(Canvas ctx, FlowText t)
    {
        var grey = To.Spots.Any(s => s.Stop.Place == t.Place && s.Stop.Grey);
        var ink = (grey || t.Note) && !Inks.Strong ? Inks.Soft : Inks.Ink;
        var font = Font.At(To.TextScale);
        var at = new FlowPoint(t.X, t.Y) + Shift(t.Place);
        // the letters in the middle of their line
        var baseline = at.Y + (To.LineHeight + font.Ascent - font.Descent) / 2;
        Ink.Draw(ctx, t.Text, at.X, baseline, font, Faded(ink, Shown(t.Place)), align: t.Start ? 0 : 0.5);
    }

    // MARK: ways

    FlowTrack? Old(FlowTrack t) => From?.Track(t.Way);

    /// <summary>The points of <paramref name="t"/> now: on their way from where they were.</summary>
    IReadOnlyList<FlowPoint> Points(FlowTrack t)
    {
        if (Old(t) is not { } old || Progress >= 1) return t.Points;
        double last = t.Points.Count - 1;
        return
        [
            .. t.Points.Select((p, i) =>
            {
                var was = old.Points[Num.Int(i / last * (old.Points.Count - 1))];
                return was + (p - was) * Progress;
            }),
        ];
    }

    void Ways(Canvas ctx, SKCanvas sk)
    {
        if (From != null && Progress < 1)
            foreach (var gone in From.Tracks.Where(o => To.Track(o.Way) is null))
                Stroke(ctx, gone.Points, Faded(Inks.Ink, Dark(true) * (1 - Progress)), Thin, gone.Way.Via.Dashed);
        // faint ones first, so one that works stays on top where two meet
        var order = To.Tracks.OrderBy(t => t.Faint ? 0 : t.Way.Now == FlowNow.Works ? 2 : 1)
            .Select(t => (Track: t, Points: Points(t))).ToList();
        foreach (var (t, p) in order) Way(ctx, t, p);
        foreach (var (t, p) in order)
        {
            Disc(ctx, sk, t, p);
            Signs(ctx, sk, t);
        }
    }

    void Way(Canvas ctx, FlowTrack t, IReadOnlyList<FlowPoint> p)
    {
        var last = p.Count - 1;
        var was = Old(t);
        var dashed = t.Way.Via.Dashed;
        if (t.Faint || t.Way.Now == FlowNow.Works)
        {
            // drawn on from where it had stopped, or from its start when it is new
            var start = From is null ? last
                : was is null || !t.Faint && was.Faint ? 0
                : !t.Faint && was.Way.Now != FlowNow.Works ? (int)((double)was.Cut / (was.Points.Count - 1) * last)
                : last;
            var tip = Math.Clamp(start + Num.Int((last - start) * Progress), 1, last);
            if (tip < last && was != null) Stroke(ctx, p, Faded(Inks.Ink, Dark(true)), Thin, dashed);
            Arrow(ctx, p, 0, tip, Dark(t.Faint), t.Faint ? Thin : Whole, dashed);
            return;
        }
        if (t.Way.Now == FlowNow.Broken)
        {
            Arrow(ctx, p, t.Cut, last, Dark(true), Thin, false);
            var fresh = was is { Way.Now: FlowNow.Works, Faint: false };
            var red = fresh ? Math.Max(1, Num.Int(t.Cut * Progress)) : t.Cut;
            if (red < t.Cut) Stroke(ctx, Part(p, red, t.Cut), Faded(Inks.Ink, Dark(false)), Whole, dashed);
            Stroke(ctx, Part(p, 0, red), Inks.Red, Whole, false);
        }
        else Stroke(ctx, Part(p, 0, t.Cut), Faded(Inks.Ink, Dark(false)), Whole, dashed);
    }

    static IEnumerable<FlowPoint> Part(IReadOnlyList<FlowPoint> p, int from, int to) =>
        p.Skip(from).Take(to - from + 1);

    /// <summary>The way from the point <paramref name="start"/> to its head at <paramref name="tip"/>.</summary>
    void Arrow(
        Canvas ctx, IReadOnlyList<FlowPoint> p, int start, int tip, double dark, double width, bool dashed)
    {
        if (tip <= start + 1) return;
        ctx.SaveGState();
        ctx.SetAlpha(dark);
        ctx.BeginTransparencyLayer();
        Stroke(ctx, Part(p, start, tip), Inks.Ink, width, dashed);
        // a way just begun has no direction yet
        if (tip > 3) Head(ctx, p, tip, width);
        ctx.EndTransparencyLayer();
        ctx.RestoreGState();
    }

    static void Stroke(Canvas ctx, IEnumerable<FlowPoint> p, Color colour, double width, bool dashed)
    {
        ctx.SaveGState();
        ctx.SetStrokeColor(colour);
        ctx.SetLineWidth(width);
        ctx.SetLineCap(LineCap.Round);
        ctx.SetLineJoin(LineJoin.Round);
        if (dashed) ctx.SetLineDash(0, 3, 4.5);
        ctx.Stroke(new DrawPath().AddLines(p.Select(At)));
        ctx.RestoreGState();
    }

    /// <summary>The arrow's head at the point <paramref name="tip"/>, along the last pt of the way.</summary>
    void Head(Canvas ctx, IReadOnlyList<FlowPoint> p, int tip, double width)
    {
        var e = p[tip];
        var d = e - p[Math.Max(0, tip - 5)];
        var at = Math.Atan2(d.Y, d.X);
        FlowPoint Barb(double turn) => e + new FlowPoint(Math.Cos(at + turn), Math.Sin(at + turn)) * 6.4;
        Stroke(ctx, [Barb(2.36), e, Barb(-2.36)], Inks.Ink, width, dashed: false);
    }

    void Disc(Canvas ctx, SKCanvas sk, FlowTrack t, IReadOnlyList<FlowPoint> p)
    {
        static bool Stopped(FlowTrack? t) => t is { Faint: false, Way.Now: FlowNow.Broken or FlowNow.Held };
        var was = Old(t) is { } old && Stopped(old) ? old : null;
        var stopped = Stopped(t);
        if ((stopped ? t : was) is not { } shown) return;
        // it pops once the red has come to it, and shrinks away when the way goes on
        var size = From is null || stopped && was != null ? 1
            : stopped ? Math.Clamp((Progress - 0.6) / 0.4, 0, 1) : Math.Max(1 - Progress / 0.4, 0);
        if (size <= 0) return;
        var c = stopped ? p[t.Cut] : shown.Points[shown.Cut];
        var r = shown.Disc / 2 * size;
        // the line ends a little before the disc, on whatever the map stands on
        ctx.SaveGState();
        ctx.SetBlendMode(BlendMode.Clear);
        ctx.FillEllipse(Around(c, r + 1.5));
        ctx.RestoreGState();
        var broken = shown.Way.Now == FlowNow.Broken;
        ctx.SetFillColor(broken ? Inks.Red : Faded(Inks.Ink, 0.14));
        ctx.FillEllipse(Around(c, r));
        FlowGlyphs.Draw(
            ctx, sk, broken ? FlowGlyph.LinkOff : FlowGlyph.Hidden, Around(c, Sign / 2 * size * shown.Disc / 17),
            broken ? Inks.Ground : Inks.Ink);
    }

    void Signs(Canvas ctx, SKCanvas sk, FlowTrack t)
    {
        if (t.Sign is not { } at) return;
        // a sign goes with its way; one that had none fades in
        var was = Old(t)?.Sign;
        var c = was is { } from ? from + (at - from) * Progress : at;
        var ink = From != null && was is null ? Faded(Line, Progress) : Line;
        FlowGlyph[] signs = t.Way.Via switch
        {
            FlowVia.Bluetooth => [FlowGlyph.Bluetooth],
            FlowVia.Phone => [FlowGlyph.Phone],
            FlowVia.Network => [FlowGlyph.Network],
            FlowVia.Internet => [FlowGlyph.Internet],
            _ => [FlowGlyph.Bluetooth, FlowGlyph.Internet],
        };
        for (var i = 0; i < signs.Length; i++)
            FlowGlyphs.Draw(
                ctx, sk, signs[i], Around(c + new FlowPoint((i - (signs.Length - 1) / 2.0) * Apart, 0), Sign / 2), ink);
    }

    static Point At(FlowPoint p) => new(p.X, p.Y);

    static Rect Around(FlowPoint c, double radius) => new(c.X - radius, c.Y - radius, 2 * radius, 2 * radius);
}

/// <summary>The map's signs, Android's (Material Symbols, Apache 2.0).</summary>
enum FlowGlyph { Bluetooth, Phone, Network, Internet, LinkOff, Hidden, Cloud, Apps }

static class FlowGlyphs
{
    /// <summary>The side of the square they are written in; Material's stand above its bottom line.</summary>
    const float Side = 960;

    /// <summary>Draws <paramref name="glyph"/> filling <paramref name="box"/>.</summary>
    public static void Draw(Canvas ctx, SKCanvas sk, FlowGlyph glyph, Rect box, Color ink)
    {
        if (glyph == FlowGlyph.Bluetooth)
        {
            ctx.SetFillColor(ink);
            ctx.Fill(BluetoothGlyph.Path(box));
            return;
        }
        using var paint = new SKPaint
        {
            IsAntialias = true,
            ColorF = new SKColorF((float)ink.R, (float)ink.G, (float)ink.B, (float)ink.Alpha),
        };
        sk.Save();
        sk.Translate((float)box.X, (float)box.Y);
        sk.Scale((float)box.Width / Side, (float)box.Height / Side);
        sk.Translate(0, Side);
        sk.DrawPath(paths[glyph].Value, paint);
        sk.Restore();
    }

    /// <summary>The signs of a sensor and a pump (<c>ds_ic_dia_sensor</c>, <c>ds_ic_dia_pump</c>) filling
    /// <paramref name="box"/>.</summary>
    public static void Device(Canvas ctx, Rect box, bool sensor, Color ink)
    {
        static Rect Dot(double x, double y, double r) => new(x - r, y - r, 2 * r, 2 * r);
        ctx.SaveGState();
        ctx.TranslateBy(box.X, box.Y);
        ctx.ScaleBy(box.Width / Side, box.Height / Side);
        ctx.SetFillColor(ink);
        ctx.SetStrokeColor(ink);
        ctx.SetLineWidth(80);
        if (sensor)
        {
            ctx.StrokeEllipse(Dot(373, 587, 230));
            ctx.FillEllipse(Dot(373, 587, 80));
        }
        else
        {
            ctx.Stroke(DrawPath.RoundedRect(new Rect(160, 320, 560, 480), 80, 80));
            ctx.Fill(new Rect(280, 440, 240, 160));
            ctx.FillEllipse(Dot(620, 660, 40));
        }
        ctx.SetLineWidth(70);
        ctx.SetLineCap(LineCap.Round);
        if (sensor)
            foreach (var r in (double[])[360, 470])
                ctx.Stroke(new DrawPath().AddArc(
                    new Point(373, 587), r, -75 * Math.PI / 180, -15 * Math.PI / 180, clockwise: false));
        else
            ctx.Stroke(new DrawPath().Move(new Point(600, 320)).AddLine(new Point(600, 240))
                .AddQuadCurve(new Point(680, 160), new Point(600, 160)).AddLine(new Point(800, 160)));
        ctx.RestoreGState();
    }

    static Lazy<SKPath> Path(string data) => new(() => SKPath.ParseSvgPathData(data));

    static readonly Dictionary<FlowGlyph, Lazy<SKPath>> paths = new()
    {
        // smartphone
        [FlowGlyph.Phone] = Path(
            "M280-40q-33 0-56.5-23.5T200-120v-720q0-33 23.5-56.5T280-920h400q33 0 56.5 23.5T760-840v124q18 7 29 2"
            + "2t11 34v80q0 19-11 34t-29 22v404q0 33-23.5 56.5T680-40H280Zm0-80h400v-720H280v720Zm0 0v-720 720Zm228"
            + ".5-611.5Q520-743 520-760t-11.5-28.5Q497-800 480-800t-28.5 11.5Q440-777 440-760t11.5 28.5Q463-720 480"
            + "-720t28.5-11.5Z"),
        // wifi
        [FlowGlyph.Network] = Path(
            "M480-120q-42 0-71-29t-29-71q0-42 29-71t71-29q42 0 71 29t29 71q0 42-29 71t-71 29ZM254-346l-84-86q59-5"
            + "9 138.5-93.5T480-560q92 0 171.5 35T790-430l-84 84q-44-44-102-69t-124-25q-66 0-124 25t-102 69ZM84-516"
            + " 0-600q92-94 215-147t265-53q142 0 265 53t215 147l-84 84q-77-77-178.5-120.5T480-680q-116 0-217.5 43.5"
            + "T84-516Z"),
        // public
        [FlowGlyph.Internet] = Path(
            "M480-80q-83 0-156-31.5T197-197q-54-54-85.5-127T80-480q0-83 31.5-156T197-763q54-54 127-85.5T480-880q8"
            + "3 0 156 31.5T763-763q54 54 85.5 127T880-480q0 83-31.5 156T763-197q-54 54-127 85.5T480-80Zm-40-82v-78"
            + "q-33 0-56.5-23.5T360-320v-40L168-552q-3 18-5.5 36t-2.5 36q0 121 79.5 212T440-162Zm276-102q20-22 36-4"
            + "7.5t26.5-53q10.5-27.5 16-56.5t5.5-59q0-98-54.5-179T600-776v16q0 33-23.5 56.5T520-680h-80v80q0 17-11."
            + "5 28.5T400-560h-80v80h240q17 0 28.5 11.5T600-440v120h40q26 0 47 15.5t29 40.5Z"),
        // link_off
        [FlowGlyph.LinkOff] = Path(
            "m770-302-60-62q40-11 65-42.5t25-73.5q0-50-35-85t-85-35H520v-80h160q83 0 141.5 58.5T880-480q0 57-29.5"
            + " 105T770-302ZM634-440l-80-80h86v80h-6ZM792-56 56-792l56-56 736 736-56 56ZM440-280H280q-83 0-141.5-58"
            + ".5T80-480q0-69 42-123t108-71l74 74h-24q-50 0-85 35t-35 85q0 50 35 85t85 35h160v80ZM320-440v-80h65l79"
            + " 80H320Z"),
        // visibility_off
        [FlowGlyph.Hidden] = Path(
            "m644-428-58-58q9-47-27-88t-93-32l-58-58q17-8 34.5-12t37.5-4q75 0 127.5 52.5T660-500q0 20-4 37.5T644-"
            + "428Zm128 126-58-56q38-29 67.5-63.5T832-500q-50-101-143.5-160.5T480-720q-29 0-57 4t-55 12l-62-62q41-1"
            + "7 84-25.5t90-8.5q151 0 269 83.5T920-500q-23 59-60.5 109.5T772-302Zm20 246L624-222q-35 11-70.5 16.5T4"
            + "80-200q-151 0-269-83.5T40-500q21-53 53-98.5t73-81.5L56-792l56-56 736 736-56 56ZM222-624q-29 26-53 57"
            + "t-41 67q50 101 143.5 160.5T480-280q20 0 39-2.5t39-5.5l-36-38q-11 3-21 4.5t-21 1.5q-75 0-127.5-52.5T3"
            + "00-500q0-11 1.5-21t4.5-21l-84-82Zm319 93Zm-151 75Z"),
        // cloud
        [FlowGlyph.Cloud] = Path(
            "M260-160q-91 0-155.5-63T40-377q0-78 47-139t123-78q25-92 100-149t170-57q117 0 198.5 81.5T760-520q69 8"
            + " 114.5 59.5T920-340q0 75-52.5 127.5T740-160H260Zm0-80h480q42 0 71-29t29-71q0-42-29-71t-71-29h-60v-80"
            + "q0-83-58.5-141.5T480-720q-83 0-141.5 58.5T280-520h-20q-58 0-99 41t-41 99q0 58 41 99t99 41Z"),
        // apps
        [FlowGlyph.Apps] = Path(
            "M183.5-183.5Q160-207 160-240t23.5-56.5Q207-320 240-320t56.5 23.5Q320-273 320-240t-23.5 56.5Q273-160 "
            + "240-160t-56.5-23.5Zm240 0Q400-207 400-240t23.5-56.5Q447-320 480-320t56.5 23.5Q560-273 560-240t-23.5 "
            + "56.5Q513-160 480-160t-56.5-23.5Zm240 0Q640-207 640-240t23.5-56.5Q687-320 720-320t56.5 23.5Q800-273 8"
            + "00-240t-23.5 56.5Q753-160 720-160t-56.5-23.5Zm-480-240Q160-447 160-480t23.5-56.5Q207-560 240-560t56."
            + "5 23.5Q320-513 320-480t-23.5 56.5Q273-400 240-400t-56.5-23.5Zm240 0Q400-447 400-480t23.5-56.5Q447-56"
            + "0 480-560t56.5 23.5Q560-513 560-480t-23.5 56.5Q513-400 480-400t-56.5-23.5Zm240 0Q640-447 640-480t23."
            + "5-56.5Q687-560 720-560t56.5 23.5Q800-513 800-480t-23.5 56.5Q753-400 720-400t-56.5-23.5Zm-480-240Q160"
            + "-687 160-720t23.5-56.5Q207-800 240-800t56.5 23.5Q320-753 320-720t-23.5 56.5Q273-640 240-640t-56.5-23"
            + ".5Zm240 0Q400-687 400-720t23.5-56.5Q447-800 480-800t56.5 23.5Q560-753 560-720t-23.5 56.5Q513-640 480"
            + "-640t-56.5-23.5Zm240 0Q640-687 640-720t23.5-56.5Q687-800 720-800t56.5 23.5Q800-753 800-720t-23.5 56."
            + "5Q753-640 720-640t-56.5-23.5Z"),
    };
}
