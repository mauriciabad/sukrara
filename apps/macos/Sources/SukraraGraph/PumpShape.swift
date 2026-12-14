// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

// MARK: - Outlines (unit radius, centred on 0, y-down, clockwise from the top; PumpShape.kt the same)

enum PumpOutline {
    static func circle(_ n: Int = 240) -> [CGPoint] {
        (0..<n).map { i in
            let a = -CGFloat.pi / 2 + 2 * .pi * CGFloat(i) / CGFloat(n)
            return CGPoint(x: cos(a), y: sin(a))
        }
    }

    /// A bead (f = 0) that grows a drop's point as `f` rises: the body shrinks and drops so the point reaches the
    /// top; the point's sides hollow near the tip, as a falling drop. Returns the outline, where the words centre and
    /// the radius they scale with.
    static func drop(_ f: CGFloat) -> (pts: [CGPoint], c: CGPoint, r: CGFloat) {
        guard f > 0.004 else { return (circle(), .zero, 1) }
        let g = pow(f, 0.7)
        let b = 1 - 0.27 * g, cy = 1 - b
        let A = CGPoint(x: 0, y: -1)
        let phi = acos(min(1, b / (cy + 1)))
        let psi = phi + (CGFloat.pi / 2 - phi) * 0.22 * g
        let J = CGPoint(x: b * sin(psi), y: cy - b * cos(psi))
        let tJ = CGPoint(x: cos(psi), y: sin(psi))
        let alpha = (CGFloat.pi / 2 - phi) * (1 - 0.45 * g)
        let L = hypot(J.x - A.x, J.y - A.y)
        let P1 = CGPoint(x: A.x + L * 0.42 * sin(alpha), y: A.y + L * 0.42 * cos(alpha))
        let P2 = CGPoint(x: J.x - L * 0.38 * tJ.x, y: J.y - L * 0.38 * tJ.y)
        func cubic(_ t: CGFloat) -> CGPoint {
            let u = 1 - t
            return CGPoint(
                x: u * u * u * A.x + 3 * u * u * t * P1.x + 3 * u * t * t * P2.x + t * t * t * J.x,
                y: u * u * u * A.y + 3 * u * u * t * P1.y + 3 * u * t * t * P2.y + t * t * t * J.y)
        }
        var pts: [CGPoint] = []
        for i in 0..<60 { pts.append(cubic(CGFloat(i) / 60)) }
        let a0 = -CGFloat.pi / 2 + psi, a1 = -CGFloat.pi / 2 + 2 * .pi - psi
        for i in 0..<180 {
            let a = a0 + (a1 - a0) * CGFloat(i) / 180
            pts.append(CGPoint(x: b * cos(a), y: cy + b * sin(a)))
        }
        for i in 0..<60 {
            let p = cubic(1 - CGFloat(i) / 60)
            pts.append(CGPoint(x: -p.x, y: p.y))
        }
        return (pts, CGPoint(x: 0, y: cy), b)
    }

    /// The Material cookie: a circle (f = 0) whose edge ruffles into 9 soft lobes as `f` rises (the outer edge stays 1).
    static func cookie(_ f: CGFloat, lobes k: Int = 9) -> [CGPoint] {
        let A: CGFloat = f < 0.004 ? 0 : 0.03 + 0.12 * f
        let R = 1 / (1 + A)
        return (0..<360).map { i in
            let a = -CGFloat.pi / 2 + 2 * .pi * CGFloat(i) / 360
            let rr = R * (1 + A * cos(CGFloat(k) * (a + .pi / 2)))
            return CGPoint(x: rr * cos(a), y: rr * sin(a))
        }
    }

    /// A stop sign: an octagon with a flat top and soft corners, from the top centre clockwise.
    static func octagon(_ round: CGFloat = 0.12) -> [CGPoint] {
        let v = (0..<8).map { i -> CGPoint in
            let a = -CGFloat.pi / 2 + .pi / 8 + CGFloat(i) * .pi / 4
            return CGPoint(x: cos(a), y: sin(a))
        }
        var pts = [CGPoint(x: 0, y: -cos(.pi / 8))]
        for i in 0..<8 {
            let p = v[i], prev = v[(i + 7) % 8], next = v[(i + 1) % 8]
            let cut = hypot(next.x - p.x, next.y - p.y) * round
            func toward(_ q: CGPoint) -> CGPoint {
                let l = hypot(q.x - p.x, q.y - p.y)
                return CGPoint(x: p.x + (q.x - p.x) * cut / l, y: p.y + (q.y - p.y) * cut / l)
            }
            let a = toward(prev), b = toward(next)
            for j in 0...12 {
                let t = CGFloat(j) / 12, u = 1 - t
                pts.append(
                    CGPoint(
                        x: u * u * a.x + 2 * u * t * p.x + t * t * b.x, y: u * u * a.y + 2 * u * t * p.y + t * t * b.y))
            }
        }
        return pts
    }

    /// The outline for `face` around `c` at radius `r`: points, where the words centre, the radius they scale with.
    static func of(_ face: PumpFace, c: CGPoint, r: CGFloat) -> (pts: [CGPoint], tc: CGPoint, tr: CGFloat) {
        let unit: [CGPoint]
        var tc = CGPoint.zero, tr: CGFloat = 0.9
        switch face.outline {
        case .octagon:
            unit = octagon()
            tr = 0.88
        case .drop:
            let d = drop(CGFloat(face.level))
            unit = d.pts
            tc = d.c
            tr = d.r
        case .cookie: unit = cookie(CGFloat(face.level))
        }
        return (
            unit.map { CGPoint(x: c.x + $0.x * r, y: c.y + $0.y * r) }, CGPoint(x: c.x + tc.x * r, y: c.y + tc.y * r),
            tr * r
        )
    }

    static func path(_ pts: [CGPoint]) -> CGPath {
        let p = CGMutablePath()
        p.addLines(between: pts)
        p.closeSubpath()
        return p
    }

    /// The outline moved `dist` inwards along its normals (dense outlines only).
    static func inset(_ pts: [CGPoint], _ dist: CGFloat) -> [CGPoint] {
        let n = pts.count
        var a: CGFloat = 0
        for i in 0..<n {
            let p = pts[i], q = pts[(i + 1) % n]
            a += p.x * q.y - q.x * p.y
        }
        let sgn: CGFloat = a > 0 ? 1 : -1
        return (0..<n).map { i in
            let p0 = pts[(i - 1 + n) % n], p1 = pts[(i + 1) % n]
            var tx = p1.x - p0.x, ty = p1.y - p0.y
            let l = max(hypot(tx, ty), 1e-6)
            tx /= l
            ty /= l
            return CGPoint(x: pts[i].x - ty * sgn * dist, y: pts[i].y + tx * sgn * dist)
        }
    }

    /// `pts` scaled towards `o` by `s`.
    static func scaled(_ pts: [CGPoint], _ o: CGPoint, _ s: CGFloat) -> [CGPoint] {
        pts.map { CGPoint(x: o.x + ($0.x - o.x) * s, y: o.y + ($0.y - o.y) * s) }
    }

    /// The width inside the outline along the horizontal line `y` (0 outside).
    static func chord(_ pts: [CGPoint], _ y: CGFloat) -> CGFloat {
        var lo = CGFloat.infinity, hi = -CGFloat.infinity
        for i in pts.indices {
            let a = pts[i], b = pts[(i + 1) % pts.count]
            if (a.y <= y && b.y > y) || (b.y <= y && a.y > y) {
                let x = a.x + (b.x - a.x) * (y - a.y) / (b.y - a.y)
                lo = min(lo, x)
                hi = max(hi, x)
            }
        }
        return hi > lo ? hi - lo : 0
    }
}

// MARK: - The band: every border, one width, an exact region on the outline (round 5)

/// The band inside an outline, `w` wide: the outline minus the outline moved `w` in (a parallel curve whose loop at a
/// sharp apex is cut off), so it fills the drop's tip itself. Lengths run along its centre line from the apex / top
/// centre clockwise; progress pieces are cut square across it.
struct PumpBand {
    var O: [CGPoint], I: [CGPoint], C: [CGPoint]
    var sharp: Bool
    var lo: Int, hi: Int
    var tip: CGPoint, Y: CGPoint, X: CGPoint
    var at: [Int: CGFloat]
    var total: CGFloat
    var inner: [CGPoint]
    var n: Int { O.count }

    private static func cross(_ a: CGPoint, _ b: CGPoint, _ c: CGPoint, _ e: CGPoint) -> CGPoint? {
        let r = CGPoint(x: b.x - a.x, y: b.y - a.y), q = CGPoint(x: e.x - c.x, y: e.y - c.y)
        let den = r.x * q.y - r.y * q.x
        guard abs(den) > 1e-9 else { return nil }
        let t = ((c.x - a.x) * q.y - (c.y - a.y) * q.x) / den, u = ((c.x - a.x) * r.y - (c.y - a.y) * r.x) / den
        guard t > 0, t < 1, u > 0, u < 1 else { return nil }
        return CGPoint(x: a.x + r.x * t, y: a.y + r.y * t)
    }

    /// The moved sides' outermost crossing near index 0 (a sharp apex): the trimmed line and where it was cut.
    private static func trim(_ q: [CGPoint]) -> (pts: [CGPoint], i: Int, j: Int, x: CGPoint)? {
        let n = q.count
        guard n > 8 else { return nil }
        var best: (Int, Int, CGPoint)? = nil
        for i in 0..<(n / 4) {
            for j in stride(from: n - 1, through: 3 * n / 4, by: -1) where !(i == 0 && j == n - 1) {
                if let x = cross(q[i], q[i + 1], q[j], q[(j + 1) % n]),
                    best.map({ i + (n - j) > $0.0 + (n - $0.1) }) ?? true
                {
                    best = (i, j, x)
                }
            }
        }
        guard let (i, j, x) = best else { return nil }
        return ([x] + Array(q[(i + 1)...j]), i, j, x)
    }

    init(_ pts: [CGPoint], w: CGFloat) {
        let n = pts.count
        let C = PumpOutline.inset(pts, w / 2), I = PumpOutline.inset(pts, w)
        if let ti = Self.trim(I), let tc = Self.trim(C) {
            var at: [Int: CGFloat] = [:]
            var acc = hypot(C[tc.i + 1].x - tc.x.x, C[tc.i + 1].y - tc.x.y)
            for k in (tc.i + 1)...tc.j {
                if k > tc.i + 1 { acc += hypot(C[k].x - C[k - 1].x, C[k].y - C[k - 1].y) }
                at[k] = acc
            }
            self.init(
                O: pts, I: I, C: C, sharp: true, lo: ti.i + 1, hi: ti.j, tip: pts[0], Y: ti.x, X: tc.x, at: at,
                total: acc + hypot(tc.x.x - C[tc.j].x, tc.x.y - C[tc.j].y), inner: ti.pts)
            return
        }
        var at: [Int: CGFloat] = [0: 0]
        var acc: CGFloat = 0
        for k in 1...n {
            acc += hypot(C[k % n].x - C[k - 1].x, C[k % n].y - C[k - 1].y)
            at[k] = acc
        }
        self.init(
            O: pts, I: I, C: C, sharp: false, lo: 0, hi: n, tip: pts[0], Y: I[0], X: C[0], at: at, total: acc,
            inner: I)
    }

    private init(
        O: [CGPoint], I: [CGPoint], C: [CGPoint], sharp: Bool, lo: Int, hi: Int, tip: CGPoint, Y: CGPoint, X: CGPoint,
        at: [Int: CGFloat], total: CGFloat, inner: [CGPoint]
    ) {
        self.O = O
        self.I = I
        self.C = C
        self.sharp = sharp
        self.lo = lo
        self.hi = hi
        self.tip = tip
        self.Y = Y
        self.X = X
        self.at = at
        self.total = total
        self.inner = inner
    }

    /// The fractional index at centre-line length `s`, within the band's valid stretch.
    func position(_ s: CGFloat) -> CGFloat {
        var k = lo
        while k < hi, let next = at[k + 1], next < s { k += 1 }
        guard let s0 = at[k], k < hi, let s1 = at[k + 1] else { return CGFloat(min(max(k, lo), hi)) }
        return CGFloat(k) + max(0, min(1, (s - s0) / max(s1 - s0, 1e-6)))
    }

    static func lerp(_ a: [CGPoint], _ p: CGFloat) -> CGPoint {
        let n = a.count, k = Int(p.rounded(.down)), f = p - CGFloat(k)
        let u = a[((k % n) + n) % n], v = a[(((k + 1) % n) + n) % n]
        return CGPoint(x: u.x + (v.x - u.x) * f, y: u.y + (v.y - u.y) * f)
    }

    /// The band's piece from length `s0` to `s1`, cut square across; at a sharp apex it takes its half of the tip.
    func piece(_ s0: CGFloat, _ s1: CGFloat) -> CGPath {
        let p = CGMutablePath()
        if !sharp && s1 > total + 0.01 {
            p.addPath(piece(s0, total))
            p.addPath(piece(0, s1 - total))
            return p
        }
        let startApex = sharp && s0 <= (at[lo] ?? 0)
        let endApex = sharp && s1 >= (at[hi] ?? total)
        if startApex && endApex {
            p.addPath(PumpOutline.path(O))
            p.addPath(PumpOutline.path(inner))
            return p
        }
        var outer: [CGPoint] = [], inn: [CGPoint] = []
        let pa = startApex ? CGFloat(lo) : position(s0), pb = endApex ? CGFloat(hi) : position(s1)
        if startApex {
            outer.append(tip)
            outer += (1...max(1, Int(pb.rounded(.down)))).map { O[$0 % n] }
        } else {
            outer.append(Self.lerp(O, pa))
            let k0 = Int(pa.rounded(.up)), k1 = Int(pb.rounded(.down))
            if k1 >= k0 { outer += (k0...k1).map { O[$0 % n] } }
        }
        if endApex {
            let k0 = Int(pa.rounded(.up))
            if n - 1 >= k0 { outer += (k0...(n - 1)).map { O[$0] } }
            outer.append(tip)
            inn.append(Y)
            if hi >= k0 { inn += stride(from: hi, through: k0, by: -1).map { I[$0] } }
            inn.append(Self.lerp(I, pa))
        } else {
            outer.append(Self.lerp(O, pb))
            inn.append(Self.lerp(I, pb))
            let lowK = startApex ? lo : Int(pa.rounded(.up))
            let k1 = Int(pb.rounded(.down))
            if k1 >= lowK { inn += stride(from: k1, through: lowK, by: -1).map { I[$0 % n] } }
            inn.append(startApex ? Y : Self.lerp(I, pa))
        }
        p.addLines(between: outer + inn)
        p.closeSubpath()
        return p
    }

    /// The whole band (a track, the 0u outline, a low fill's border).
    func fill(_ ctx: CGContext, _ col: CGColor) {
        ctx.saveGState()
        ctx.addPath(PumpOutline.path(O))
        ctx.addPath(PumpOutline.path(inner))
        ctx.setFillColor(col)
        ctx.fillPath(using: .evenOdd)
        ctx.restoreGState()
    }

    /// The progress, clockwise for `share` of the band, round caps centred on it: from the top centre, or from the
    /// drop's apex vertical where the centre lines meet (X), its body cut square there; the tip above stays the
    /// track's, so the drop stays sharp.
    func run(_ ctx: CGContext, share: Double, w: CGFloat, _ col: CGColor) {
        let s1 = total * CGFloat(max(0.005, min(1, share)))
        ctx.saveGState()
        ctx.setFillColor(col)
        func dot(_ c: CGPoint) { ctx.fillEllipse(in: CGRect(x: c.x - w / 2, y: c.y - w / 2, width: w, height: w)) }
        if sharp && share < 0.999, let k0 = at.keys.min() {
            let q = C[min(n - 1, k0 + 4)]
            var dx = q.x - X.x, dy = q.y - X.y
            let l = max(hypot(dx, dy), 1e-6)
            dx /= l
            dy /= l
            let L = w * 40
            let keep = CGMutablePath()
            keep.addLines(between: [
                CGPoint(x: X.x + dy * L, y: X.y - dx * L), CGPoint(x: X.x + dy * L + dx * L, y: X.y - dx * L + dy * L),
                CGPoint(x: X.x - dy * L + dx * L, y: X.y + dx * L + dy * L), CGPoint(x: X.x - dy * L, y: X.y + dx * L),
            ])
            keep.closeSubpath()
            ctx.saveGState()
            ctx.addPath(keep)
            ctx.clip()
            ctx.addPath(piece(0, s1))
            ctx.fillPath(using: .evenOdd)
            ctx.restoreGState()
            dot(X)
        } else {
            ctx.addPath(piece(0, s1))
            ctx.fillPath(using: .evenOdd)
            if !sharp && share < 0.999 { dot(C[0]) }
        }
        if share < 0.999 {
            let pe = sharp && s1 >= (at[hi] ?? total) ? CGFloat(hi) : position(s1)
            dot(Self.lerp(C, pe))
        }
        ctx.restoreGState()
    }

    /// Whole dashes on the band, one centred on the apex / top centre.
    func dashes(_ ctx: CGContext, w: CGFloat, _ col: CGColor) {
        let k = max(6, (total / (w * 2.6)).rounded()), unit = total / k, a = unit * 0.55
        ctx.saveGState()
        ctx.setFillColor(col)
        for m in 0..<Int(k) {
            let mid = CGFloat(m) * unit
            if m == 0 {
                ctx.addPath(piece(0, a / 2))
                ctx.addPath(piece(total - a / 2, total))
            } else {
                ctx.addPath(piece(mid - a / 2, mid + a / 2))
            }
        }
        ctx.fillPath(using: .evenOdd)
        ctx.restoreGState()
    }
}

// MARK: - The shape

/// The active-insulin shape in the card's main slot (docs/50 "The active-insulin shape"; PumpShape.kt the same): the
/// drop or the cookie filled by active insulin on the log curve, the point / ruffle for what goes in now, the number
/// and the rate under it, every state of docs/50's table. Every colour opaque (`PumpInks`), every border the band.
enum PumpShape {
    /// The band's width: max(2.2 pt, 0.13 r), the same for every border, the dashes' ring half of it.
    static func bandWidth(_ r: CGFloat, d: CGFloat) -> CGFloat { max(2.2 * d, r * 0.13) }

    /// Draws `face` (its inks `k`) centred on `c` at radius `r`; returns what it wrote, for the layout report.
    @discardableResult
    static func draw(
        _ ctx: CGContext, _ face: PumpFace, _ k: PumpInks, center c: CGPoint, radius r: CGFloat, d: CGFloat,
        words w: CardWords
    ) -> String {
        let o = PumpOutline.of(face, c: c, r: r)
        let shape = PumpOutline.path(o.pts)
        let bw = bandWidth(r, d: d)
        let band = PumpBand(o.pts, w: bw)
        // 1. the body; every border is the band, on the edge
        switch face.border {
        case .band, .fade:
            ctx.addPath(shape)
            ctx.setFillColor(k.fill.cg)
            ctx.fillPath()
            band.fill(ctx, k.band.cg)
        case .dashed:
            // one dashed ring half the band wide on the silhouette: the shape in the gaps' grey, the inside in the
            // fill's, then the dashes
            let thin = PumpBand(o.pts, w: bw / 2)
            ctx.addPath(shape)
            ctx.setFillColor(k.gap.cg)
            ctx.fillPath()
            ctx.addPath(PumpOutline.path(thin.inner))
            ctx.setFillColor(k.fill.cg)
            ctx.fillPath()
            thin.dashes(ctx, w: bw, k.band.cg)
        case .ring:
            // the fill keeps clear of the ring by a band and a gap (everything that near the edge erased in its layer)
            let box = shape.boundingBoxOfPath.insetBy(dx: -2, dy: -2)
            ctx.saveGState()
            ctx.beginTransparencyLayer(in: box, auxiliaryInfo: nil)
            ctx.addPath(shape)
            ctx.setFillColor(k.fill.cg)
            ctx.fillPath()
            ctx.setBlendMode(.destinationOut)
            ctx.addPath(shape)
            ctx.setLineWidth(2 * bw * 1.55)
            ctx.setLineJoin(.round)
            ctx.setStrokeColor(CGColor(gray: 0, alpha: 1))
            ctx.strokePath()
            ctx.endTransparencyLayer()
            ctx.restoreGState()
            band.fill(ctx, k.band.cg)
            band.run(ctx, share: face.ring ?? 0, w: bw, k.progress.cg)
        case .none:
            ctx.addPath(shape)
            ctx.setFillColor(k.fill.cg)
            ctx.fillPath()
        }
        // 2. the words: the number, one line under it, an icon over it on the shape alone
        let inset = face.border == .ring ? bw * 1.55 + bw * 0.4 : bw * 1.15
        let s = face.banded ? max(0.5, (o.tr - inset) / o.tr) : 1
        let room = face.banded ? PumpOutline.scaled(o.pts, o.tc, s) : o.pts
        let tc = o.tc, R = o.tr * s
        let gap = max(1.5 * d, R * 0.1), iconH = R * 0.5
        let rateSz = max(7 * d, R * 0.25)
        var wordSz = max(6.5 * d, R * 0.27)
        var under = face.under
        let isWord = face.underKind == .word
        func cap(_ size: CGFloat, _ weight: NSFont.Weight) -> CGFloat { CTFontGetCapHeight(font(size, weight)) }
        var size = CGFloat(PumpTone.size(face.main)) * R
        var yIcon: CGFloat = 0, yNum: CGFloat = 0, yUnder: CGFloat = 0
        let bounds = PumpOutline.path(room).boundingBoxOfPath
        let maxH = min(R * 1.42, bounds.height * 0.8)
        var shortened = false
        func underSz() -> CGFloat { isWord ? wordSz : rateSz }
        for _ in 0..<8 {
            let top = face.icon != nil ? iconH + gap : 0
            let below = under != nil ? gap + cap(underSz(), .bold) : 0
            let roomH = maxH - top - below
            if cap(size, .heavy) > roomH {
                let s2 = size * roomH / cap(size, .heavy)
                // the shrink ladder: under 0.42 R the rate goes first
                if s2 < R * CGFloat(PumpTone.minNumber) && under != nil && !isWord {
                    under = nil
                    continue
                }
                size = max(R * 0.36, s2)
            }
            let total = top + cap(size, .heavy) + below
            var y = tc.y - total / 2 + (face.outline == .drop ? R * 0.03 : 0)
            let lim = bounds.maxY - R * 0.1
            if y + total > lim { y = lim - total }
            if face.icon != nil {
                yIcon = y + iconH / 2
                y += iconH + gap
            }
            yNum = y + cap(size, .heavy)
            y = yNum
            if under != nil {
                y += gap
                yUnder = y + cap(underSz(), .bold)
            }
            let nh = cap(size, .heavy)
            let nRoom =
                min(
                    PumpOutline.chord(room, yNum - nh), PumpOutline.chord(room, yNum),
                    PumpOutline.chord(room, yNum - nh / 2)) * 0.86
            let nw = Ink.width(face.main, font(size, .heavy))
            if nw > nRoom + 0.5 {
                size *= nRoom / nw
                continue
            }
            if let u = under {
                let uc = cap(underSz(), .bold)
                let uRoom = min(PumpOutline.chord(room, yUnder - uc), PumpOutline.chord(room, yUnder)) * 0.86
                let uw = Ink.width(u, font(underSz(), .bold))
                if uw > uRoom {
                    if !isWord {
                        // the rate shortens ("0.57/h"), then goes
                        let short = u.hasSuffix("u/h") ? String(u.dropLast(3)) + "/h" : nil
                        under =
                            !shortened && short.map { Ink.width($0, font(rateSz, .bold)) <= uRoom } == true
                            ? short : nil
                        shortened = true
                        continue
                    } else if wordSz > 6 * d {
                        wordSz = max(6 * d, wordSz * uRoom / uw)
                        continue
                    }
                }
            }
            break
        }
        Ink.draw(ctx, face.main, x: tc.x, y: yNum, font(size, .heavy), k.ink.cg, align: 0.5, strike: face.strike)
        if let u = under {
            runs(ctx, u, x: tc.x, y: yUnder, font(underSz(), .bold), main: k.under.cg, unit: k.unit.cg)
        }
        if let icon = face.icon {
            PumpIcons.draw(
                ctx, icon, box: CGRect(x: tc.x - iconH / 2, y: yIcon - iconH / 2, width: iconH, height: iconH),
                color: k.icon.cg)
        }
        return [face.main, under].compactMap { $0 }.joined(separator: " ")
    }

    static func font(_ size: CGFloat, _ w: NSFont.Weight) -> CTFont { Ink.font(size, w) }

    /// `text` centred on `x`, the units after a number ("u/h", "/h", the "u" of "6.5u", the "m" of "22m") in `unit`.
    static func runs(
        _ ctx: CGContext, _ text: String, x: CGFloat, y: CGFloat, _ f: CTFont, main: CGColor, unit: CGColor
    ) {
        var parts: [(String, Bool)] = []
        var afterDigit = false
        for ch in text {
            let isUnit = afterDigit && (ch.isLetter || ch == "/")
            if ch.isNumber { afterDigit = true } else if !isUnit { afterDigit = false }
            if let last = parts.last, last.1 == isUnit {
                parts[parts.count - 1].0.append(ch)
            } else {
                parts.append((String(ch), isUnit))
            }
        }
        var cx = x - parts.reduce(0) { $0 + Ink.width($1.0, f) } / 2
        for (s, u) in parts {
            Ink.draw(ctx, s, x: cx, y: y, f, u ? unit : main)
            cx += Ink.width(s, f)
        }
    }
}

/// The states' icons on the shape alone (Material Symbols Rounded, filled, Apache 2.0; viewBox 0 -960 960 960;
/// PumpShape.kt's the same): ❙❙ paused, the half-shield limited, the hand manual, the rocket more insulin, the runner
/// less insulin, the moon sleep. Drawn by their ink, fitted to the box.
enum PumpIcons {
    static let paths: [OverrideKind: String] = [
        .paused:
            "M640-200q-33 0-56.5-23.5T560-280v-400q0-33 23.5-56.5T640-760q33 0 56.5 23.5T720-680v400q0 33-23.5 56.5T640-200Zm-320 0q-33 0-56.5-23.5T240-280v-400q0-33 23.5-56.5T320-760q33 0 56.5 23.5T400-680v400q0 33-23.5 56.5T320-200Z",
        .limited:
            "M480-84q-7 0-13-1t-12-3q-135-45-215-166.5T160-516v-189q0-25 14.5-45t37.5-29l240-90q14-5 28-5t28 5l240 90q23 9 37.5 29t14.5 45v189q0 140-80 261.5T505-88q-6 2-12 3t-13 1Zm0-80q104-33 172-132t68-220v-189l-240-90-240 90v189q0 121 68 220t172 132ZM480-164V-795l-240 90v189q0 121 68 220t172 132Z",
        .manual:
            "M500-40q-142 0-241-99t-99-241v-380q0-17 11.5-28.5T200-800q17 0 28.5 11.5T240-760v240h80v-320q0-17 11.5-28.5T360-880q17 0 28.5 11.5T400-840v320h80v-360q0-17 11.5-28.5T520-920q17 0 28.5 11.5T560-880v360h80v-280q0-17 11.5-28.5T680-840q17 0 28.5 11.5T720-800v230q-29 21-44.5 53T660-450v50h-50q-63 0-106.5 43.5T460-250v50q0 13 8.5 21.5T490-170q13 0 21.5-8.5T520-200v-50q0-38 26-64t64-26h70q17 0 28.5-11.5T720-380v-70q0-38 26-64t64-26q13 0 21.5 8.5T840-510v130q0 142-99 241T500-40Z",
        .more:
            "M245-474q26-66 62.5-127T390-716l-52-11q-20-4-39 2t-33 20L140-579q-15 15-11.5 36t23.5 29l93 40Zm588-390q-106-5-201.5 41T461-702q-48 48-84.5 104T313-480q-5 13-5 26.5t10 23.5l125 125q10 10 23.5 10t26.5-5q62-27 118-63.5T715-448q75-75 121-170.5T877-820q0-8-4-16t-10-14q-6-6-14-10t-16-4ZM579-566q-23-23-23-56.5t23-56.5q23-23 56.5-23t56.5 23q23 23 23 56.5T692-566q-23 23-56.5 23T579-566Zm-92 334 40 93q8 20 29 24t36-11l126-126q14-14 20-33.5t2-39.5l-10-52q-55 46-115.5 82.5T487-232Zm-325-86q35-35 85-35.5t85 34.5q35 35 35 85t-35 85q-48 48-113.5 57T87-74q9-66 18.5-131.5T162-318Z",
        .less:
            "M520-80v-200l-84-80-31 138q-4 16-17.5 24.5T358-192l-198-40q-17-3-26-17t-6-31q3-17 17-26.5t31-5.5l152 32 64-324-72 28v96q0 17-11.5 28.5T280-440q-17 0-28.5-11.5T240-480v-122q0-12 6.5-21.5T264-638l134-58q35-15 51.5-19.5T480-720q21 0 39 11t29 29l40 64q21 34 54.5 59t77.5 33q17 3 28.5 15t11.5 29q0 17-11.5 28t-27.5 9q-54-8-101-33.5T540-540l-24 120 72 68q6 6 9 13.5t3 15.5v243q0 17-11.5 28.5T560-40q-17 0-28.5-11.5T520-80Zm20-660q-33 0-56.5-23.5T460-820q0-33 23.5-56.5T540-900q33 0 56.5 23.5T620-820q0 33-23.5 56.5T540-740Z",
        .sleep:
            "M524-40q-84 0-157.5-32t-128-86.5Q184-213 152-286.5T120-444q0-128 72-232t193-146q22-8 41 5.5t18 36.5q-3 85 27 162t90 137q60 60 137 90t162 27q26-1 38.5 17.5T903-305q-44 120-147.5 192.5T524-40Z",
    ]

    nonisolated(unsafe) private static var cache: [OverrideKind: CGPath] = [:]
    private static let lock = NSLock()

    static func path(_ k: OverrideKind) -> CGPath? {
        lock.lock()
        defer { lock.unlock() }
        if let p = cache[k] { return p }
        guard let d = paths[k] else { return nil }
        let p = SVGPath.parse(d)
        cache[k] = p
        return p
    }

    /// `k`'s icon, its ink fitted to `box` (the larger side) and centred in it, even-odd (the half-shield's hole).
    static func draw(_ ctx: CGContext, _ k: OverrideKind, box: CGRect, color: CGColor) {
        guard let p = path(k) else { return }
        let ink = p.boundingBoxOfPath
        let s = min(box.width, box.height) / max(ink.width, ink.height, 1)
        ctx.saveGState()
        ctx.translateBy(x: box.midX - ink.midX * s, y: box.midY - ink.midY * s)
        ctx.scaleBy(x: s, y: s)
        ctx.addPath(p)
        ctx.setFillColor(color)
        ctx.fillPath(using: .evenOdd)
        ctx.restoreGState()
    }
}
