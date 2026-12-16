// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics

/// *Arrow style › Number of arrows* (`ArrowStyle.stacked`): up to three straight arrows side by side, each Sukrara's own
/// arrow (`GlucoseCard.drawArrow`) at its size, always as close as their tips touch (the owner's pick, #315). The
/// geometry is contracts/trend `bands.json` `stack`, in units of the arrow's size (Android `ArrowStack` the same).
enum ArrowStack {
    static let length: CGFloat = 0.88, headWidth: CGFloat = 0.60, headLength: CGFloat = 0.40, notch: CGFloat = 0.75,
        shaft: CGFloat = 0.14
    /// From arrow to arrow, as a share of the head's width.
    static let pitch: CGFloat = 0.76
    /// What the head's length and the shaft lose as the heads narrow in a tight room.
    static let narrowLength: CGFloat = 0.11, narrowShaft: CGFloat = 0.04

    /// One group's measures, in the size's unit.
    struct Plan { var head, pitch, headLength, shaft, width: CGFloat }

    /// `n` arrows (a fraction while the count changes) of `size` in `room`: at their full size, or where the group is
    /// wider than the room with narrower heads that fill it, never shorter.
    static func plan(_ n: CGFloat, size: CGFloat, room: CGFloat) -> Plan {
        let full = headWidth * size, k = 1 + (max(n, 1) - 1) * pitch
        let head = min(full, max(0, room) / k)
        let lost = 1 - head / max(full, 0.0001)
        return Plan(
            head: head, pitch: pitch * head, headLength: (headLength - narrowLength * lost) * size,
            shaft: (shaft - narrowShaft * lost) * size, width: head * k)
    }

    /// The group's one outline, centred at the origin, pointing up (y-down): neighbouring heads meet at the middle
    /// between them, so nothing overlaps.
    static func path(_ n: Int, _ p: Plan, size: CGFloat) -> CGPath {
        let hw = p.head / 2, sw = p.shaft / 2, half = p.pitch / 2
        let tip = -length * size / 2, barb = tip + p.headLength, inner = tip + p.headLength * notch
        // the head's upper edge and its lower one at `dx` from its axis
        func upper(_ dx: CGFloat) -> CGFloat { tip + (barb - tip) * dx / hw }
        func lower(_ dx: CGFloat) -> CGFloat { inner + (barb - inner) * dx / hw }
        let xs = (0..<n).map { (CGFloat($0) - CGFloat(n - 1) / 2) * p.pitch }
        let path = CGMutablePath()
        path.move(to: CGPoint(x: xs[0] - hw, y: barb))
        for (i, x) in xs.enumerated() {
            if i > 0 { path.addLine(to: CGPoint(x: x - half, y: upper(half))) }
            path.addLine(to: CGPoint(x: x, y: tip))
        }
        path.addLine(to: CGPoint(x: xs[n - 1] + hw, y: barb))
        for (i, x) in xs.enumerated().reversed() {
            path.addLine(to: CGPoint(x: x + sw, y: lower(sw)))
            path.addLine(to: CGPoint(x: x + sw, y: -tip))
            path.addLine(to: CGPoint(x: x - sw, y: -tip))
            path.addLine(to: CGPoint(x: x - sw, y: lower(sw)))
            if i > 0 { path.addLine(to: CGPoint(x: x - half, y: lower(half))) }
        }
        path.closeSubpath()
        return path
    }

    /// Draws `count` arrows (signed: + up, − down; none at 0) centred at the origin (y-down).
    static func draw(_ ctx: CGContext, count: Int, size: CGFloat, room: CGFloat, color: CGColor) {
        let n = min(3, abs(count))
        guard n > 0, size > 0 else { return }
        ctx.saveGState()
        if count < 0 { ctx.scaleBy(x: 1, y: -1) }
        ctx.addPath(path(n, plan(CGFloat(n), size: size, room: room), size: size))
        ctx.setFillColor(color)
        ctx.fillPath()
        ctx.restoreGState()
    }
}
