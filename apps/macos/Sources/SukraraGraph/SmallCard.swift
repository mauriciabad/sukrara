// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics

/// Where the card's parts stand in the smallest box it has with a graph: the Live Activity's small form, on an Apple Watch
/// (152 x 69.5 to 198 x 81.5) and in CarPlay (170 x 78 to 240 x 100). The value at the left, the reading's time under it on a
/// line of its own, the graph at the right, over both the name of the person followed.
///
/// Each part is drawn as on a card smaller by `zoom` and shown larger: the card's small texts (a time at 11 pt, an hour at 10) are
/// too small for a wrist or a dashboard.
public struct SmallCard: Equatable, Sendable {
    public struct Part: Equatable, Sendable {
        public let box: CGRect
        public let zoom: CGFloat
        /// The size the renderer draws it at.
        public var drawn: CGSize { CGSize(width: box.width / zoom, height: box.height / zoom) }

        init(_ box: CGRect, zoom: CGFloat) { (self.box, self.zoom) = (box, min(max(zoom, 1), SmallCard.most)) }
    }

    public let name: CGRect?
    /// The value; without one, the words in its place, over the whole width.
    public let value: Part
    public let time: CGRect?
    /// nil = there is no value, or no room for a line.
    public let graph: Part?

    /// A text of 13 pt.
    public static let line: CGFloat = 15
    static let most: CGFloat = 1.25, gap: CGFloat = 6
    /// The value's part has a row for the range's word from about this size on (`GlucoseCard.minRowNumber`, three digits and an arrow).
    static let word = CGSize(width: 80, height: 40)
    /// An old value has no such word, and its time under it needs about this width.
    static let oldTime: CGFloat = 60
    /// Under this width the graph is its numbers and no line.
    static let leastGraph: CGFloat = 48, usualGraph: CGFloat = 58

    /// What the place keeps free on each side of a form of `size`: its corners are round.
    public static func margins(_ size: CGSize) -> CGSize { CGSize(width: max(8, size.width * 0.055), height: 7) }

    /// `hasTime`: the place writes the reading's time itself. An old value's is written by the renderer, under the struck number.
    public init(_ size: CGSize, hasValue: Bool, hasName: Bool, hasTime: Bool) {
        let top = hasName ? Self.line : 0
        let body = CGRect(x: 0, y: top, width: size.width, height: size.height - top)
        name = hasName ? CGRect(x: 0, y: 0, width: size.width, height: Self.line) : nil
        guard hasValue else {
            value = Part(body, zoom: body.height / Self.word.height)
            (time, graph) = (nil, nil)
            return
        }
        // half of it; on a small watch more, for the word, as long as the line keeps its room
        let half = max(
            (size.width / 2).rounded(), min(Self.word.width, size.width - Self.gap - Self.usualGraph),
            GlucoseCard.besideChart)
        let hasGraph = size.width - half - Self.gap >= Self.leastGraph
        let width = hasGraph ? half : size.width
        let height = body.height - (hasTime ? Self.line : 0)
        value = Part(
            CGRect(x: 0, y: top, width: width, height: height),
            zoom: min(height / Self.word.height, width / (hasTime ? Self.word.width : Self.oldTime)))
        time = hasTime ? CGRect(x: 0, y: size.height - Self.line, width: width, height: Self.line) : nil
        let x = half + Self.gap
        graph =
            hasGraph
            ? Part(
                CGRect(x: x, y: top, width: size.width - x, height: body.height), zoom: (size.width - x) / 50)
            : nil
    }
}

extension WidgetSnapshot {
    /// The same card for `SmallCard`: at a glance, with the line of the last three hours and no metrics, which have no room.
    public func small() -> WidgetSnapshot {
        var s = atAGlance()
        s.config.hours = min(config.hours, 3)
        s.config.metricsShown = 0
        return s
    }
}
