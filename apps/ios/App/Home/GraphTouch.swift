// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraGraph
import SwiftUI
import UIKit

/// The fingers over home's graph. It lies over the drawn chart and shows nothing itself.
///
/// A real scroll view, empty, moves the time: so a swipe has iOS's own speed, push and spring, an upward one goes to the
/// page around it, and a mouse or a trackpad work too. Touch and hold reads a moment, as in Stocks and Weather.
struct GraphTouch: UIViewRepresentable {
    let graph: GraphLook
    let reach: GraphReach
    /// Where the chart looks, so that a change comes here.
    let scroll: ChartScroll
    let marks: [GraphMark]
    let config: GraphConfig
    /// What is drawn there and answers a tap. Not buttons of their own: a swipe that begins on one moves the time.
    let buttons: [Spot]

    struct Spot {
        let rect: CGRect?
        let action: () -> Void

        init(_ rect: CGRect?, action: @escaping () -> Void) { (self.rect, self.action) = (rect, action) }

        /// Drawn 24 pt high, touched on 44.
        func takes(_ point: CGPoint) -> Bool {
            guard let rect else { return false }
            return rect.insetBy(dx: min(0, (rect.width - 44) / 2) - 4, dy: (rect.height - 44) / 2).contains(point)
        }
    }

    func makeCoordinator() -> Hand { Hand(self) }

    func makeUIView(context: Context) -> UIScrollView {
        let view = Glass()
        view.hand = context.coordinator
        context.coordinator.attach(to: view)
        return view
    }

    func updateUIView(_ view: UIScrollView, context: Context) {
        context.coordinator.touch = self
        context.coordinator.follow(view)
    }

    static func dismantleUIView(_ view: UIScrollView, coordinator: Hand) { coordinator.touch.graph.letGo() }

    private final class Glass: UIScrollView, UIGestureRecognizerDelegate {
        weak var hand: Hand?
        private var laidOut = CGSize.zero

        override func layoutSubviews() {
            super.layoutSubviews()
            guard bounds.size != laidOut else { return }
            laidOut = bounds.size
            hand?.follow(self)
        }

        /// The list looks for a sideways swipe on each of its rows (*Edit*, *Delete*), on this one too, which has none: it
        /// won over a quick flick, and nothing moved.
        func gestureRecognizer(
            _ gesture: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer
        ) -> Bool {
            guard gesture === panGestureRecognizer, other is UIPanGestureRecognizer else { return false }
            return other !== (other.view as? UIScrollView)?.panGestureRecognizer
        }
    }

    final class Hand: NSObject, UIScrollViewDelegate, UIGestureRecognizerDelegate {
        fileprivate var touch: GraphTouch
        /// The plot as the finger found it: its sides move by a few points with what is written beside it, and the days
        /// already passed would move with them.
        private var found: GraphReach?
        private var isFollowing = false
        private var jumps = 0
        /// This touch only stops a chart that still moves.
        private var stops = false
        /// When and where the chart was last seen to move, 40 points in a second. The end of a push is slower for a second, and
        /// a tap then is meant for what is there.
        private var seen: (at: TimeInterval, x: CGFloat) = (0, 0)
        private var tap: (at: TimeInterval, x: CGFloat)?
        private var pinch: (scale: CGFloat, x: CGFloat)?
        private weak var hold: UIGestureRecognizer?
        private weak var press: UIGestureRecognizer?

        init(_ touch: GraphTouch) { self.touch = touch }

        private var graph: GraphLook { touch.graph }

        private var reach: GraphReach {
            guard let found else { return touch.reach }
            var reach = touch.reach
            (reach.left, reach.width) = (found.left, found.width)
            return reach
        }

        fileprivate func attach(to view: UIScrollView) {
            view.delegate = self
            view.backgroundColor = .clear
            view.showsHorizontalScrollIndicator = false
            view.showsVerticalScrollIndicator = false
            view.alwaysBounceHorizontal = true
            view.contentInsetAdjustmentBehavior = .never
            // the page's own list goes up with a tap on the clock
            view.scrollsToTop = false
            view.panGestureRecognizer.maximumNumberOfTouches = 1
            view.accessibilityElementsHidden = true
            let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
            let hold = UILongPressGestureRecognizer(target: self, action: #selector(held))
            // long enough to tell a rest from a swipe
            hold.minimumPressDuration = 0.25
            let pinch = UIPinchGestureRecognizer(target: self, action: #selector(pinched))
            for gesture in [tap, hold, pinch] {
                gesture.delegate = self
                view.addGestureRecognizer(gesture)
            }
            (self.press, self.hold) = (tap, hold)
        }

        /// The scroll view goes where the chart looks, unless a finger or its push moves it.
        fileprivate func follow(_ view: UIScrollView) {
            guard view.bounds.width > 0 else { return }
            let jumped = graph.jumps != jumps
            jumps = graph.jumps
            // an alert brought now back under a finger that moves the chart: its next move would take the chart away again
            if jumped, view.isDragging { view.endSwipe() }
            let isMoving = view.isDragging || view.isDecelerating
            if !isMoving || jumped { found = nil }
            isFollowing = true
            defer { isFollowing = false }
            let length = reach.length(touch.scroll.span(reach.usual))
            let size = CGSize(width: view.bounds.width + length, height: view.bounds.height)
            let grown = size.width - view.contentSize.width
            if abs(grown) > 0.01 { view.contentSize = size }
            if !isMoving || jumped {
                view.setContentOffset(CGPoint(x: reach.offset(touch.scroll), y: 0), animated: false)
            } else if grown > 1 {
                // the store knew older days: they are put in front
                view.contentOffset.x += grown
            }
        }

        func scrollViewWillBeginDragging(_ view: UIScrollView) {
            found = touch.reach
            graph.beganToMove()
        }

        func scrollViewDidScroll(_ view: UIScrollView) {
            guard !isFollowing, view.isDragging || view.isDecelerating else { return }
            if abs(view.contentOffset.x - seen.x) >= 4 { seen = (CACurrentMediaTime(), view.contentOffset.x) }
            graph.scrolled(to: view.contentOffset.x, reach)
        }

        func scrollViewDidEndDragging(_ view: UIScrollView, willDecelerate: Bool) {
            if !willDecelerate { rest(view) }
        }

        func scrollViewDidEndDecelerating(_ view: UIScrollView) { rest(view) }

        private func rest(_ view: UIScrollView) {
            found = nil
            graph.cameToRest()
            follow(view)
        }

        @objc private func tapped(_ gesture: UITapGestureRecognizer) {
            let point = gesture.location(in: gesture.view?.superview)
            if let button = touch.buttons.first(where: { $0.takes(point) }) {
                tap = nil
                return button.action()
            }
            let x = point.x
            let now = CACurrentMediaTime()
            // the first tap answers at once; a second one in time makes it a double tap
            if let first = tap, now - first.at < 0.35, abs(first.x - x) < 40 {
                tap = nil
                graph.tappedTwice(at: x, reach)
            } else {
                tap = (now, x)
                graph.tapped(at: x, touch.marks, reach)
            }
        }

        @objc private func held(_ gesture: UILongPressGestureRecognizer) {
            switch gesture.state {
            case .began, .changed:
                graph.hold(at: gesture.location(in: gesture.view?.superview).x, touch.marks, touch.config, reach)
            case .ended, .cancelled, .failed: graph.letGo()
            default: break
            }
        }

        @objc private func pinched(_ gesture: UIPinchGestureRecognizer) {
            guard let view = gesture.view as? UIScrollView else { return }
            let x = gesture.location(in: view.superview).x
            switch gesture.state {
            case .began:
                // the first finger may have begun to move the time or the page
                for scroller in [view, view.outer].compactMap(\.self) { scroller.endSwipe() }
                found = touch.reach
                pinch = (gesture.scale, x)
            case .changed:
                // a finger that lifts or lands moves their middle, not the chart
                if let last = pinch, gesture.numberOfTouches == 2 {
                    graph.pinched(gesture.scale / last.scale, from: last.x, to: x, reach)
                }
                pinch = gesture.numberOfTouches == 2 ? (gesture.scale, x) : nil
            default:
                pinch = nil
                rest(view)
            }
        }

        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldReceive finger: UITouch) -> Bool {
            if let view = gesture.view as? UIScrollView, gesture === hold || gesture === press {
                let point = finger.location(in: view.superview)
                // *Now* and the day answer at once, whatever moves under them
                stops =
                    view.isDecelerating && CACurrentMediaTime() - seen.at < 0.1
                    && !touch.buttons.contains { $0.takes(point) }
            }
            return true
        }

        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool { gesture !== press || !stops }

        func gestureRecognizer(
            _ gesture: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer
        ) -> Bool {
            // while a push goes on the scroll view takes every touch at once as its own, a tap too
            (gesture is UIPinchGestureRecognizer || gesture === press) && other is UIPanGestureRecognizer
        }
    }
}

extension UIView {
    /// The scroll view this one lies in.
    fileprivate var outer: UIScrollView? {
        sequence(first: superview) { $0?.superview }.lazy.compactMap { $0 as? UIScrollView }.first
    }
}

extension UIScrollView {
    /// The finger that moves it lets go of it, though it stays on the screen.
    fileprivate func endSwipe() {
        panGestureRecognizer.isEnabled = false
        panGestureRecognizer.isEnabled = true
    }
}
