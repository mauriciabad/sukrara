// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreGraphics
import CoreText
import Foundation
import SukraraCore
import Synchronization

// MARK: - Sensor life (SensorLife.kt, SensorBadge.kt)

/// The current sensor (unix s), from the live event's `ss`/`se`/`sw` (PROTOCOL-v2 "Sensor life") or the source, and
/// `renew`: where a new one is started, so the ended sensor's pill says where to replace it (nil = in Sukrara).
public struct SensorInfo: Codable, Equatable, Sendable {
    public var start: TimeInterval
    public var end: TimeInterval
    public var warmupEnd: TimeInterval
    public var renew: SensorRenew?
    /// When the source said it ended (true until a newer reading); nil = it doesn't say, its readings decide.
    public var endedAt: TimeInterval?
    /// When its source last started: too soon after it to say that the readings stopped (nil = not known).
    public var sourceStart: TimeInterval?
    /// Until when the wearer's Dexcom app is believed to show the last reading's number, which puts off *Sensor ended* (nil = it
    /// doesn't).
    public var shownUntil: TimeInterval?
    public init(
        start: TimeInterval, end: TimeInterval, warmupEnd: TimeInterval, renew: SensorRenew? = nil,
        endedAt: TimeInterval? = nil, sourceStart: TimeInterval? = nil, shownUntil: TimeInterval? = nil
    ) {
        self.start = start
        self.end = end
        self.warmupEnd = warmupEnd
        self.renew = renew
        self.endedAt = endedAt
        self.sourceStart = sourceStart
        self.shownUntil = shownUntil
    }
}

/// Where a new sensor is started once this one ends (contracts/graph/sensor `renew`; Android `SensorRenew`): `here` in
/// Sukrara (the phone that reads it: *Replace sensor*), else in the app that reads it for this source, which the ended
/// sensor's pill names (*Replace in Libre app*): the Libre app behind LibreLinkUp, the Dexcom app behind Dexcom
/// Share, Juggluco, or a Nightscout site's uploader (*its app*: the site doesn't say which), or MiniMed's pump (*Replace
/// on your pump*: the pump reads it).
public enum SensorRenew: String, Codable, Equatable, Sendable {
    case here, libreApp, dexcomApp, juggluco, itsApp, pump
}

/// The sensor's remaining life and warm-up; the same rules as Android's SensorLife (contracts/graph/sensor). The
/// warm-up rule and its numbers are `SensorTiming`'s, the alerts' too.
enum SensorLife {
    static let defaultCountdownHours = 8
    static let countdownRange = 1...24

    /// What the sensor is doing: THE rule (`SensorTiming.phase`), the alerts' and Android's too.
    static func phase(_ s: SensorInfo, latest: TimeInterval?, now: TimeInterval) -> SensorPhase {
        SensorTiming.phase(
            start: s.start, warmupEnd: s.warmupEnd, end: s.end, latest: latest, now: now, endedAt: s.endedAt,
            sourceStart: s.sourceStart, shownUntil: s.shownUntil)
    }

    /// ≥ 24 h left → whole days ("13d"), ≥ 1 h → hours ("20h"), else minutes ("45m"); floor. Past the end the time since
    /// it, negative as a set's days (#343: "−9m", "−2h"), "0m" in its first minute. Spanish "13 d", "20 h", "45 min" (`w`).
    static func label(end: TimeInterval, now: TimeInterval, _ w: DurationWords = .en) -> String {
        let min = Int(abs(end - now).rounded(.down)) / 60
        return (now > end && min > 0 ? PumpAmount.minus : "") + Durations.whole(min, w)
    }

    /// The disc's arc: the share of the sensor's life left, 1 → 0.
    static func lifeFraction(_ s: SensorInfo, now: TimeInterval) -> Double {
        min(1, max(0, (s.end - now) / max(1, s.end - s.start)))
    }

    /// The countdown ring: nil outside the last `hours` (and after the end), else the share of the window left.
    static func countdownFraction(end: TimeInterval, now: TimeInterval, hours: Int) -> Double? {
        let left = end - now, window = TimeInterval(hours * 3600)
        return left <= 0 || left > window ? nil : left / window
    }

    /// Warming up: started, no reading since the start (`latest` = the newest reading's time), ≤ 15 min past its end.
    static func warming(_ s: SensorInfo, latest: TimeInterval?, now: TimeInterval) -> Bool {
        SensorTiming.warming(start: s.start, warmupEnd: s.warmupEnd, latest: latest, now: now)
    }

    /// The warm-up's time left as the card's figure: whole minutes rounded up ("42m"), from 60 of them hours ("1h": one
    /// rounding, so 59:15 left is "1h" everywhere, never "60m"). From the warm-up's end until the first reading
    /// "Almost ready": a countdown never shows "0m" or less.
    static func warmupLabel(_ s: SensorInfo, now: TimeInterval, _ w: CardWords = .en) -> String {
        if waitingFirstReading(s, now: now) { return w.drawn.almostReady }
        let min = (Int((s.warmupEnd - now).rounded(.down)) + 59) / 60
        return Durations.whole(min, w.drawn.durations)
    }

    /// While warming up: the warm-up's time is over and the first reading hasn't come yet.
    static func waitingFirstReading(_ s: SensorInfo, now: TimeInterval) -> Bool { now >= s.warmupEnd }

    /// The warm-up ring: fills 0 → 1 from the start to the warm-up's end.
    static func warmupFraction(_ s: SensorInfo, now: TimeInterval) -> Double {
        min(1, max(0, (now - s.start) / max(1, s.warmupEnd - s.start)))
    }
}

extension SensorInfo {
    /// The last sign of it, the newest reading at `latest` or its source's start: past its end its readings have stopped
    /// `SensorTiming.stoppedAfter` later. nil = none.
    public func heard(latest: TimeInterval?) -> TimeInterval? {
        [latest.flatMap { $0 >= start ? $0 : nil }, sourceStart].compactMap { $0 }.max()
    }

    /// Until when, past its end, its readings aren't known to have stopped: `SensorTiming.stoppedAfter` after the last sign of
    /// it, or longer while the wearer's Dexcom app still shows the last number. nil = no sign of it.
    public func stopsAt(latest: TimeInterval?) -> TimeInterval? {
        [heard(latest: latest).map { $0 + SensorTiming.stoppedAfter }, shownUntil].compactMap { $0 }.max()
    }

    /// How long it is past its end while its readings still come (#343): "9 min", "2 days", for the texts beside a card
    /// (the menu bar's tooltip, Settings › Source). Nil before its end, and once it has ended. `latest` = the newest
    /// reading's time.
    public func pastEnd(latest: TimeInterval?, now: TimeInterval, words: CardWords = .current) -> String? {
        SensorLife.phase(self, latest: latest, now: now) == .pastEnd ? A11y.since(now - end, words) : nil
    }
}

/// The sensor badge beside the trend arrow (a Libre sensor disc whose outline depletes, then "13d"), the warm-up
/// figure and the ring over the main ring; the same look as Android's SensorBadge.kt.
enum SensorBadge {
    struct Look: Equatable {
        var label: String
        var life: Double
        var ended: Bool
        /// While warming up: the figure ("42m"); `fill` = the warm-up done.
        var warmup: String?
        var fill: Double
        var readyAt: TimeInterval
        var end: TimeInterval = 0
        /// The language the label and the warm-up line are in.
        var words: CardWords = .en
        /// Where a new sensor is started (`SensorInfo.renew`): the ended sensor's words.
        var renew: SensorRenew = .here
        /// Past its end, its readings still come (`label` is negative); `ended` = they have stopped.
        var pastEnd = false
        /// Its end is behind it, whether it still sends or not: the alert colour, a full outline.
        var over: Bool { ended || pastEnd }

        static func == (a: Look, b: Look) -> Bool {
            a.label == b.label && a.life == b.life && a.ended == b.ended && a.warmup == b.warmup && a.fill == b.fill
                && a.readyAt == b.readyAt && a.end == b.end && a.words.language == b.words.language
                && a.renew == b.renew && a.pastEnd == b.pastEnd
        }

        /// Warming up past the warm-up's end: `warmup` is "Almost ready", the line under it "Waiting for the first reading".
        func waiting(now: TimeInterval) -> Bool { warmup != nil && now >= readyAt }

        /// The line under the warm-up figure: "Ready at 19:45", or "Waiting for the first reading" once that's past.
        func warmupLine(now: TimeInterval) -> String {
            waiting(now: now)
                ? words.drawn.waitingReading : words.drawn.readyAt(Freshness.timeText(readyAt, now: now))
        }
    }

    /// The sensor's look at `now` in the card's language `words`.
    static func look(_ s: SensorInfo?, now: TimeInterval, latest: TimeInterval?, words: CardWords) -> Look? {
        guard let s else { return nil }
        let phase = SensorLife.phase(s, latest: latest, now: now)
        return Look(
            label: SensorLife.label(end: s.end, now: now, words.drawn.durations),
            life: SensorLife.lifeFraction(s, now: now), ended: phase == .ended,
            warmup: phase == .warming ? SensorLife.warmupLabel(s, now: now, words) : nil,
            fill: SensorLife.warmupFraction(s, now: now), readyAt: s.warmupEnd, end: s.end, words: words,
            renew: s.renew ?? .here, pastEnd: phase == .pastEnd)
    }

    /// The ring over the main ring: the warm-up filling up, else the end countdown draining (nil = none).
    static func ring(_ look: Look?, _ s: SensorInfo?, now: TimeInterval, hours: Int) -> Double? {
        guard let look, let s else { return nil }
        return look.warmup != nil ? look.fill : SensorLife.countdownFraction(end: s.end, now: now, hours: hours)
    }

    private static func color(_ look: Look, _ pal: GraphPalette) -> CGColor { look.over ? pal.veryLow : pal.inkSoft }
    private static func font(_ h: CGFloat) -> CTFont { Ink.font(h * 0.95, .semibold, rounded: true) }

    static func width(_ look: Look, h: CGFloat) -> CGFloat { h * 1.3 + Ink.width(look.label, font(h)) }

    /// The badge `h` tall, top-left at (`x`, `y`); `label: false` = the disc alone (warm-up). Returns its width.
    @discardableResult
    static func draw(
        _ ctx: CGContext, x: CGFloat, y: CGFloat, h: CGFloat, _ look: Look, _ pal: GraphPalette, label: Bool = true
    ) -> CGFloat {
        let c = color(look, pal), sw = h * 0.14, r = h / 2 - sw / 2
        let center = CGPoint(x: x + h / 2, y: y + h / 2)
        ctx.saveGState()
        ctx.setLineWidth(sw); ctx.setLineCap(.round)
        ctx.setStrokeColor(look.over ? c : c.copy(alpha: 0.31) ?? c)
        ctx.strokeEllipse(in: CGRect(x: center.x - r, y: center.y - r, width: 2 * r, height: 2 * r))
        let arc = look.warmup != nil ? look.fill : look.life
        if !look.over, arc > 0 {
            ctx.setStrokeColor(c)
            let sweep = max(4, 360 * CGFloat(arc)) * .pi / 180
            ctx.addArc(center: center, radius: r, startAngle: -.pi / 2, endAngle: -.pi / 2 + sweep, clockwise: false)
            ctx.strokePath()
        }
        ctx.setFillColor(c)
        ctx.fillEllipse(in: CGRect(x: center.x - h * 0.15, y: center.y - h * 0.15, width: h * 0.3, height: h * 0.3))
        ctx.restoreGState()
        guard label else { return h }
        let f = font(h)
        Ink.draw(ctx, look.label, x: x + h * 1.3, y: center.y + CTFontGetCapHeight(f) / 2, f, c)
        return width(look, h: h)
    }

    /// The "sensor ended" flag: SF Symbol `flag.checkered` (Android: Material Symbols `sports_score`), `size` pt tall, its
    /// ink centred in `box` of the card's y-down context, tinted `color`.
    static func flag(_ ctx: CGContext, centredIn box: CGRect, size: CGFloat, color: CGColor) {
        symbol(ctx, "flag.checkered", centredIn: box, size: size, color: color)
    }

    /// An SF Symbol `name` `size` tall in `color`, top-left at (`x`, `y`) of a y-down context; returns its width. The
    /// image box includes the symbol's padding: to place a symbol by what it shows, `symbol(_:_:centredIn:size:color:)`.
    @discardableResult
    static func symbol(_ ctx: CGContext, _ name: String, x: CGFloat, y: CGFloat, size: CGFloat, color: CGColor)
        -> CGFloat
    {
        guard
            let sym = NSImage(systemSymbolName: name, accessibilityDescription: nil)?
                .withSymbolConfiguration(NSImage.SymbolConfiguration(pointSize: size, weight: .semibold))
        else { return 0 }
        let k = size / max(sym.size.height, 1)
        let rect = NSRect(x: x, y: y, width: sym.size.width * k, height: size)
        // tinted opaque (a translucent tint over the black symbol let it show through), faded as a whole when drawn
        let solid = NSColor(cgColor: color.copy(alpha: 1) ?? color) ?? .gray
        let tinted = NSImage(size: sym.size, flipped: false) { r in
            sym.draw(in: r)
            solid.set()
            r.fill(using: .sourceAtop)
            return true
        }
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: true)
        tinted.draw(
            in: rect, from: .zero, operation: .sourceOver, fraction: color.alpha, respectFlipped: true, hints: nil)
        NSGraphicsContext.restoreGraphicsState()
        return rect.width
    }

    /// `name`'s ink (what it shows, without the symbol's padding) at `size`, relative to the top-left `symbol` draws it
    /// at: measured once per symbol and size from a raster 8× as fine.
    static func symbolInk(_ name: String, size: CGFloat) -> CGRect {
        let key = "\(name)@\(Int((size * 100).rounded()))"
        if let ink = inkCache.withLock({ $0[key] }) { return ink }
        let s: CGFloat = 8, pad: CGFloat = 4
        let space = CGColorSpace(name: CGColorSpace.sRGB)!
        let info = CGImageAlphaInfo.premultipliedLast.rawValue
        let probe = CGContext(
            data: nil, width: 4, height: 4, bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: info)!
        let w = symbol(probe, name, x: 0, y: 0, size: size, color: CGColor(gray: 0, alpha: 1))
        let W = Int(((w + 2 * pad) * s).rounded(.up)), H = Int(((size + 2 * pad) * s).rounded(.up))
        guard w > 0,
            let ctx = CGContext(
                data: nil, width: W, height: H, bitsPerComponent: 8, bytesPerRow: W * 4, space: space, bitmapInfo: info),
            let data = ctx.data?.assumingMemoryBound(to: UInt8.self)
        else { return CGRect(x: 0, y: 0, width: w, height: size) }
        ctx.translateBy(x: 0, y: CGFloat(H))
        ctx.scaleBy(x: s, y: -s)
        symbol(ctx, name, x: pad, y: pad, size: size, color: CGColor(gray: 0, alpha: 1))
        var x0 = W, x1 = -1, y0 = H, y1 = -1
        for yy in 0..<H {
            for xx in 0..<W where data[(yy * W + xx) * 4 + 3] > 96 {
                x0 = min(x0, xx); x1 = max(x1, xx); y0 = min(y0, yy); y1 = max(y1, yy)
            }
        }
        let ink =
            x1 < 0
            ? CGRect(x: 0, y: 0, width: w, height: size)
            : CGRect(
                x: CGFloat(x0) / s - pad, y: CGFloat(y0) / s - pad, width: CGFloat(x1 - x0 + 1) / s,
                height: CGFloat(y1 - y0 + 1) / s)
        inkCache.withLock { $0[key] = ink }
        return ink
    }

    private static let inkCache = Mutex<[String: CGRect]>([:])

    /// `name` `size` tall with its ink centred in `box` (both axes), not its image box: SF Symbols carry uneven padding,
    /// so a symbol placed by its box sits off-centre in a pill or a mark. Returns the ink as drawn.
    @discardableResult
    static func symbol(_ ctx: CGContext, _ name: String, centredIn box: CGRect, size: CGFloat, color: CGColor)
        -> CGRect
    {
        let ink = symbolInk(name, size: size)
        let x = box.midX - ink.midX, y = box.midY - ink.midY
        symbol(ctx, name, x: x, y: y, size: size, color: color)
        return ink.offsetBy(dx: x, dy: y)
    }

    /// The ring over a slot of `radius` (the slot rings' stroke is radius × 0.2): ink on a background-coloured halo
    /// (black / white where the background is transparent; cut out in tinted widgets).
    static func drawCountdown(
        _ ctx: CGContext, center c: CGPoint, radius: CGFloat, _ fraction: Double?, _ pal: GraphPalette
    ) {
        guard let fraction else { return }
        let ringSw = radius * 0.2, mid = radius - ringSw / 2
        let sweep = max(3, 360 * CGFloat(fraction)) * .pi / 180
        func arc() {
            ctx.addArc(center: c, radius: mid, startAngle: -.pi / 2, endAngle: -.pi / 2 + sweep, clockwise: false)
        }
        ctx.saveGState()
        ctx.setLineCap(.round)
        ctx.setLineWidth(ringSw * 0.62)
        if pal.knockout { ctx.setBlendMode(.clear) }
        ctx.setStrokeColor(pal.bg.alpha > 0 ? pal.bg : CGColor(gray: pal.dark ? 0 : 1, alpha: 1))
        arc(); ctx.strokePath()
        ctx.setBlendMode(.normal)
        ctx.setLineWidth(ringSw * 0.3)
        ctx.setStrokeColor(pal.knockout ? CGColor(gray: 1, alpha: 1) : pal.ink)
        arc(); ctx.strokePath()
        ctx.restoreGState()
    }
}
