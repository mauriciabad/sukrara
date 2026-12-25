// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

/// What a touch on home's graph is reckoned with: how far back there is something, and the plot under the finger.
/// `offset` is a scroll view's: 0 = the oldest reading at the plot's left edge, `length` = now at its right edge.
struct GraphReach: Equatable {
    /// The oldest reading there is, and now (epoch s).
    var first, now: TimeInterval
    /// The place's own *Time shown*.
    var usual: TimeInterval
    /// The plot in the touched view (pt).
    var left: CGFloat, width: CGFloat

    /// Half of what a fingertip can't tell apart (pt): a treatment within it is meant.
    static let finger: CGFloat = 8
    /// The way between two notches felt over readings that lie closer (pt): one a minute would be a buzz.
    static let notch: CGFloat = 6

    /// The time `points` of the plot stand for.
    func seconds(_ points: CGFloat, _ span: TimeInterval) -> TimeInterval { Double(points / max(width, 1)) * span }

    /// The time under `x` of the touched view, on the plot.
    func time(at x: CGFloat, _ scroll: ChartScroll) -> TimeInterval {
        let span = scroll.span(usual)
        return (scroll.end ?? now) - span + seconds(min(max(x - left, 0), width), span)
    }

    /// 0…1 along the plot.
    func share(_ x: CGFloat) -> Double { Double(min(max((x - left) / max(width, 1), 0), 1)) }

    /// How far a window of `span` can scroll.
    func length(_ span: TimeInterval) -> CGFloat { CGFloat(max(0, now - first - span) / span) * width }

    func offset(_ scroll: ChartScroll) -> CGFloat {
        let span = scroll.span(usual)
        return length(span) - CGFloat((now - (scroll.end ?? now)) / span) * width
    }

    /// The window at `offset`, and how far a finger pulls past its end (s): over 0 past now, under 0 before the oldest
    /// reading.
    func window(at offset: CGFloat, _ span: TimeInterval) -> (end: TimeInterval, beyond: TimeInterval) {
        let far = length(span)
        let end = now - seconds(far - min(max(offset, 0), far), span)
        return (end, seconds(offset - min(max(offset, 0), far), span))
    }

    /// VoiceOver's step along the readings: about fifty over the window, by a length that can be said.
    static func step(_ span: TimeInterval) -> TimeInterval {
        let steps: [TimeInterval] = [5, 10, 15, 30, 60, 120, 180, 360, 720, 1440].map { $0 * 60 }
        return steps.first { $0 >= span / 48 } ?? steps.last!
    }
}
