// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Sensor life (SensorLife.swift, SensorLife.kt, SensorBadge.kt)

/// <summary>The current sensor (unix s), from the live event's <c>ss</c>/<c>se</c>/<c>sw</c> (PROTOCOL-v2 "Sensor
/// life") or the source.</summary>
/// <param name="Renew">Where a new one is started, so the ended sensor's pill says where to replace it (null = in
/// Sukrara). </param>
/// <param name="EndedAt">When the source said it ended (true until a newer reading); null = it doesn't say, its
/// readings decide.</param>
/// <param name="SourceStart">When its source last started: too soon after it to say that the readings stopped (null =
/// not known).</param>
public sealed record SensorInfo(
    double Start, double End, double WarmupEnd, SensorRenew? Renew = null, double? EndedAt = null,
    double? SourceStart = null)
{
    /// <summary>The last sign of it, the newest reading at <paramref name="latest"/> or its source's start: past its
    /// end its readings have stopped <c>SensorTiming.StoppedAfter</c> later. null = none.</summary>
    public double? Heard(double? latest)
    {
        var reading = latest >= Start ? latest : null;
        return reading is { } a && SourceStart is { } b ? Math.Max(a, b) : reading ?? SourceStart;
    }

    /// <summary>How long it is past its end while its readings still come (#343): "9 min", "2 days", for the texts
    /// beside a card (the tray icon's tooltip, Settings › Source). Null before its end, and once it has ended.
    /// <paramref name="latest"/> = the newest reading's time.</summary>
    public string? PastEnd(double? latest, double now, CardWords? words = null) =>
        SensorLife.Phase(this, latest, now) == SensorPhase.PastEnd
            ? A11y.Since(now - End, words ?? CardWords.Current) : null;
}

/// <summary>Where a new sensor is started once this one ends (contracts/graph/sensor <c>renew</c>; Android
/// <c>SensorRenew</c>): <c>Here</c> in Sukrara (the phone that reads it: <i>Replace sensor</i>), else in the app that
/// reads it for this source, which the ended sensor's pill names (<i>Replace in Libre app</i>): the Libre app behind
/// LibreLinkUp, the Dexcom app behind Dexcom Share, Juggluco, or a Nightscout site's uploader (<i>its app</i>: the site
/// doesn't say which), or MiniMed's pump (<i>Replace on your pump</i>: the pump reads it).</summary>
public enum SensorRenew { Here, LibreApp, DexcomApp, Juggluco, ItsApp, Pump }

public static class SensorRenews
{
    public static string Raw(this SensorRenew r) => r.RawValue;
    public static SensorRenew? Of(string? raw) => SensorRenew.FromRawValue(raw);
}

/// <summary>The sensor's remaining life and warm-up; the same rules as Android's SensorLife (contracts/graph/sensor).
/// The warm-up rule and its numbers are <c>SensorTiming</c>'s, the alerts' too.</summary>
static class SensorLife
{
    public const int DefaultCountdownHours = 8;
    public const int CountdownMin = 1, CountdownMax = 24;

    /// <summary>What the sensor is doing: THE rule (<c>SensorTiming.Phase</c>), the alerts' and Android's
    /// too.</summary>
    public static SensorPhase Phase(SensorInfo s, double? latest, double now) => SensorTiming.Phase(
        start: s.Start, warmupEnd: s.WarmupEnd, end: s.End, latest: latest, now: now, endedAt: s.EndedAt,
        sourceStart: s.SourceStart);

    /// <summary>≥ 24 h left → whole days ("13d"), ≥ 1 h → hours ("20h"), else minutes ("45m"); floor. Past the end the
    /// time since it, negative as a set's days (#343: "−9m", "−2h"), "0m" in its first minute. Spanish "13 d", "20 h",
    /// "45 min" (<paramref name="w"/>).</summary>
    public static string Label(double end, double now, DurationWords? w = null)
    {
        var min = (int)Math.Abs(end - now) / 60;
        return (now > end && min > 0 ? PumpAmount.Minus : "") + Durations.Whole(min, w ?? DurationWords.En);
    }

    /// <summary>The disc's arc: the share of the sensor's life left, 1 → 0.</summary>
    public static double LifeFraction(SensorInfo s, double now) =>
        Math.Min(1, Math.Max(0, (s.End - now) / Math.Max(1, s.End - s.Start)));

    /// <summary>The countdown ring: null outside the last <paramref name="hours"/> (and after the end), else the share
    /// of the window left.</summary>
    public static double? CountdownFraction(double end, double now, int hours)
    {
        double left = end - now, window = hours * 3600.0;
        return left <= 0 || left > window ? null : left / window;
    }

    /// <summary>Warming up: started, no reading since the start (<paramref name="latest"/> = the newest reading's
    /// time), ≤ 15 min past its end.</summary>
    public static bool Warming(SensorInfo s, double? latest, double now) =>
        SensorTiming.Warming(start: s.Start, warmupEnd: s.WarmupEnd, latest: latest, now: now);

    /// <summary>The warm-up's time left as the card's figure: whole minutes rounded up ("42m"), from 60 of them hours
    /// ("1h": one rounding, so 59:15 left is "1h" everywhere, never "60m"). From the warm-up's end until the first
    /// reading "Almost ready": a countdown never shows "0m" or less.</summary>
    public static string WarmupLabel(SensorInfo s, double now, CardWords? words = null)
    {
        var w = words ?? CardWords.En;
        if (WaitingFirstReading(s, now)) return w.Drawn.AlmostReady;
        return Durations.Whole(((int)(s.WarmupEnd - now) + 59) / 60, w.Drawn.Durations);
    }

    /// <summary>While warming up: the warm-up's time is over and the first reading hasn't come yet.</summary>
    public static bool WaitingFirstReading(SensorInfo s, double now) => now >= s.WarmupEnd;

    /// <summary>The warm-up ring: fills 0 → 1 from the start to the warm-up's end.</summary>
    public static double WarmupFraction(SensorInfo s, double now) =>
        Math.Min(1, Math.Max(0, (now - s.Start) / Math.Max(1, s.WarmupEnd - s.Start)));
}

/// <summary>The sensor badge beside the trend arrow (a Libre sensor disc whose outline depletes, then "13d"), the
/// warm-up figure and the ring over the main ring; the same look as Android's SensorBadge.kt.</summary>
static class SensorBadge
{
    /// <summary>The sensor as a card shows it (<see cref="LookOf"/>).</summary>
    /// <param name="Warmup">While warming up: the figure ("42m"); <c>Fill</c> = the warm-up done.</param>
    public sealed record Look(string Label, double Life, bool Ended, string? Warmup, double Fill, double ReadyAt)
    {
        public double End { get; init; }
        /// <summary>The language the label and the warm-up line are in.</summary>
        public CardWords Words { get; init; } = CardWords.En;
        /// <summary>Where a new sensor is started (<c>SensorInfo.Renew</c>): the ended sensor's words.</summary>
        public SensorRenew Renew { get; init; } = SensorRenew.Here;
        /// <summary>Past its end, its readings still come (<c>Label</c> is negative); <c>Ended</c> = they have stopped.
        /// </summary>
        public bool PastEnd { get; init; }
        /// <summary>Its end is behind it, whether it still sends or not: the alert colour, a full outline.</summary>
        public bool Over => Ended || PastEnd;

        /// <summary>Warming up past the warm-up's end: <c>Warmup</c> is "Almost ready", the line under it "Waiting for
        /// the first reading".</summary>
        public bool Waiting(double now) => Warmup != null && now >= ReadyAt;

        /// <summary>The line under the warm-up figure: "Ready at 19:45", or "Waiting for the first reading" once that's
        /// past.</summary>
        public string WarmupLine(double now) =>
            Waiting(now) ? Words.Drawn.WaitingReading : Words.Drawn.ReadyAt(Freshness.TimeText(ReadyAt, now));
    }

    /// <summary>The sensor's look at <paramref name="now"/> in the card's language <paramref name="words"/> (the Mac's
    /// <c>SensorBadge.look</c>).</summary>
    public static Look? LookOf(SensorInfo? s, double now, double? latest, CardWords words)
    {
        if (s is null) return null;
        var phase = SensorLife.Phase(s, latest, now);
        return new Look(
            SensorLife.Label(s.End, now, words.Drawn.Durations), SensorLife.LifeFraction(s, now),
            phase == SensorPhase.Ended, phase == SensorPhase.Warming ? SensorLife.WarmupLabel(s, now, words) : null,
            SensorLife.WarmupFraction(s, now), s.WarmupEnd)
        {
            End = s.End,
            Words = words,
            Renew = s.Renew ?? SensorRenew.Here,
            PastEnd = phase == SensorPhase.PastEnd,
        };
    }

    /// <summary>The ring over the main ring: the warm-up filling up, else the end countdown draining (null =
    /// none).</summary>
    public static double? Ring(Look? look, SensorInfo? s, double now, int hours) =>
        look is null || s is null ? null
        : look.Warmup != null ? look.Fill : SensorLife.CountdownFraction(s.End, now, hours);

    static Color Tint(Look look, GraphPalette pal) => look.Over ? pal.VeryLow : pal.InkSoft;

    static DrawFont Font(double h) => Ink.Font(h * 0.95, FontWeight.Semibold, rounded: true);

    public static double Width(Look look, double h) => h * 1.3 + Ink.Width(look.Label, Font(h));

    /// <summary>The badge <paramref name="h"/> tall, top-left at (<paramref name="x"/>, <paramref name="y"/>);
    /// <paramref name="label"/> false = the disc alone (warm-up). Returns its width.</summary>
    public static double Draw(
        Canvas ctx, double x, double y, double h, Look look, GraphPalette pal, bool label = true)
    {
        var c = Tint(look, pal);
        double sw = h * 0.14, r = h / 2 - sw / 2;
        var center = new Point(x + h / 2, y + h / 2);
        ctx.SaveGState();
        ctx.SetLineWidth(sw);
        ctx.SetLineCap(LineCap.Round);
        ctx.SetStrokeColor(look.Over ? c : c.A(0.31));
        ctx.StrokeEllipse(new Rect(center.X - r, center.Y - r, 2 * r, 2 * r));
        var arc = look.Warmup != null ? look.Fill : look.Life;
        if (!look.Over && arc > 0)
        {
            ctx.SetStrokeColor(c);
            var sweep = Math.Max(4, 360 * arc) * Math.PI / 180;
            ctx.AddArc(center, r, -Math.PI / 2, -Math.PI / 2 + sweep, clockwise: false);
            ctx.StrokePath();
        }
        ctx.SetFillColor(c);
        ctx.FillEllipse(new Rect(center.X - h * 0.15, center.Y - h * 0.15, h * 0.3, h * 0.3));
        ctx.RestoreGState();
        if (!label) return h;
        var f = Font(h);
        Ink.Draw(ctx, look.Label, x + h * 1.3, center.Y + f.CapHeight / 2, f, c);
        return Width(look, h);
    }

    /// <summary>The "sensor ended" flag: Material Symbols <c>sports_score</c>, as on Android (Mac: SF Symbol
    /// <c>flag.checkered</c>), <paramref name="size"/> pt tall, its ink centred in <paramref name="box"/>.</summary>
    public static void Flag(Canvas ctx, Rect box, double size, Color color) =>
        Symbol(ctx, "flag.checkered", box, size, color);

    /// <summary>The Material Symbols (Apache 2.0; viewBox 0 -960 960 960) Android draws where the Mac has an SF Symbol,
    /// by the SF Symbol's name.</summary>
    static readonly Dictionary<string, Lazy<(DrawPath Path, Rect Ink)>> symbols = new()
    {
        // sports_score
        ["flag.checkered"] = Glyph(
            "M360-720h80v-80h-80v80Zm160 0v-80h80v80h-80ZM360-400v-80h80v80h-80Zm320-160v-80h80v80h-80Zm0 160v-80h80v80h-80Z"
            + "m-160 0v-80h80v80h-80Zm160-320v-80h80v80h-80Zm-240 80v-80h80v80h-80ZM200-160v-640h80v80h80v80h-80v80h80v80h-80v"
            + "320h-80Zm400-320v-80h80v80h-80Zm-160 0v-80h80v80h-80Zm-80-80v-80h80v80h-80Zm160 0v-80h80v80h-80Zm80-80v-80h80v80"
            + "h-80Z"),
        // sensors_off
        [GlucoseLook.NoReadingsSymbol] = Glyph(
            "M791-55 325-521q-2 10-3.5 20t-1.5 21q0 33 12.5 62t34.5 51l-57 57q-32-33-51-76.5T240-480q0-28 6-54t17-49l-59-59"
            + "q-21 36-32.5 76.5T160-480q0 67 25 125t69 101l-57 57q-54-55-85.5-127.5T80-480q0-62 17.5-117T146-700l-91-91 57-57 "
            + "736 736-57 57Zm23-205-58-58q21-36 32.5-76.5T800-480q0-67-25-125t-69-101l57-57q54 54 85.5 126.5T880-480q0 61-17.5 "
            + "116.5T814-260ZM697-377l-62-62q2-10 3.5-20t1.5-21q0-33-12.5-62T593-593l57-57q32 32 51 75.5t19 94.5q0 28-6 54t-17 "
            + "49Z"),
        // arrow_forward
        ["arrow.right"] = Glyph("M647-440H160v-80h487L423-744l57-56 320 320-320 320-57-56 224-224Z"),
    };

    static Lazy<(DrawPath, Rect)> Glyph(string data) => new(() =>
    {
        var path = SVGPath.Parse(data);
        return (path, path.BoundingBoxOfPath);
    });

    /// <summary>The symbol <paramref name="name"/> (an SF Symbol's name; here its Material twin)
    /// <paramref name="size"/> square in <paramref name="color"/>, top-left at (<paramref name="x"/>,
    /// <paramref name="y"/>); returns its width. The box includes the symbol's padding: to place a symbol by what it
    /// shows, pass the box its ink is centred in.</summary>
    public static double Symbol(Canvas ctx, string name, double x, double y, double size, Color color)
    {
        if (!symbols.TryGetValue(name, out var symbol)) return 0;
        ctx.SaveGState();
        ctx.TranslateBy(x, y + size);
        ctx.ScaleBy(size / 960, size / 960);
        ctx.SetFillColor(color);
        ctx.Fill(symbol.Value.Path);
        ctx.RestoreGState();
        return size;
    }

    /// <summary><paramref name="name"/>'s ink (what it shows, without the symbol's padding) at <paramref name="size"/>,
    /// relative to the top-left <c>Symbol</c> draws it at.</summary>
    public static Rect SymbolInk(string name, double size)
    {
        if (!symbols.TryGetValue(name, out var symbol)) return new Rect(0, 0, 0, size);
        var ink = symbol.Value.Ink;
        var k = size / 960;
        return new Rect(ink.X * k, ink.Y * k + size, ink.Width * k, ink.Height * k);
    }

    /// <summary><paramref name="name"/> <paramref name="size"/> tall with its ink centred in <paramref name="box"/>
    /// (both axes), not its own box: symbols carry uneven padding, so one placed by its box sits off-centre in a pill
    /// or a mark. Returns the ink as drawn.</summary>
    public static Rect Symbol(Canvas ctx, string name, Rect box, double size, Color color)
    {
        var ink = SymbolInk(name, size);
        double x = box.MidX - ink.MidX, y = box.MidY - ink.MidY;
        Symbol(ctx, name, x, y, size, color);
        return ink.Offset(x, y);
    }

    /// <summary>The ring over a slot of <paramref name="radius"/> (the slot rings' stroke is radius × 0.2): ink on a
    /// background-coloured halo (black / white where the background is transparent; cut out in tinted
    /// widgets).</summary>
    public static void DrawCountdown(Canvas ctx, Point center, double radius, double? fraction, GraphPalette pal)
    {
        if (fraction is not { } left) return;
        double ringSw = radius * 0.2, mid = radius - ringSw / 2;
        var sweep = Math.Max(3, 360 * left) * Math.PI / 180;
        void Arc() => ctx.AddArc(center, mid, -Math.PI / 2, -Math.PI / 2 + sweep, clockwise: false);
        ctx.SaveGState();
        ctx.SetLineCap(LineCap.Round);
        ctx.SetLineWidth(ringSw * 0.62);
        if (pal.Knockout) ctx.SetBlendMode(BlendMode.Clear);
        ctx.SetStrokeColor(pal.Bg.Alpha > 0 ? pal.Bg : pal.Dark ? PillContrast.Black : PillContrast.White);
        Arc();
        ctx.StrokePath();
        ctx.SetBlendMode(BlendMode.Normal);
        ctx.SetLineWidth(ringSw * 0.3);
        ctx.SetStrokeColor(pal.Knockout ? PillContrast.White : pal.Ink);
        Arc();
        ctx.StrokePath();
        ctx.RestoreGState();
    }
}
