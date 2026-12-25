// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// Where the last picture has what can be touched. Each is told apart: who looks at one isn't redrawn for another.
@Observable
final class CardSpots {
    private(set) var plot: CGRect?
    private(set) var now: CGRect?
    private(set) var day: CGRect?
    private(set) var pill: CGRect?

    func take(_ new: CardSpotRects) {
        if plot != new.plot { plot = new.plot }
        if now != new.now { now = new.now }
        if day != new.day { day = new.day }
        if pill != new.pill { pill = new.pill }
    }
}

struct CardSpotRects: Equatable {
    var plot, now, day, pill: CGRect?
}

/// Home's graph on its card: what a touch is reckoned with.
struct GraphStand: Equatable {
    let graph: GraphLook
    let spots: CardSpots
    let now: TimeInterval
    /// The place's own *Time shown*.
    let usual: TimeInterval
    let size: CGSize

    static func == (a: Self, b: Self) -> Bool {
        a.graph === b.graph && a.spots === b.spots && (a.now, a.usual) == (b.now, b.usual) && a.size == b.size
    }

    var reach: GraphReach {
        var reach = times
        if let plot = spots.plot { (reach.left, reach.width) = (plot.minX, plot.width) }
        return reach
    }

    /// The same for who touches nothing: the plot's sides, which move while it scrolls, aren't in it.
    var times: GraphReach {
        GraphReach(first: graph.first(now: now), now: now, usual: usual, left: 0, width: size.width)
    }

    /// The chart's part of the card, to its very edges: marks, hours and all.
    var top: CGFloat { (spots.plot?.minY ?? 90) - 4 }
}

/// The card as the window, the finger and the easing have it. All of it is drawn here, and once a frame: what a picture
/// tells (where its plot is, which range it should have) never leads to a second one in the same frame.
struct MovingCard: View, Equatable {
    let place: GraphStand
    let data: CardData
    let look: LookFacts
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale
    @ScaledMetric(relativeTo: .body) private var textScale: CGFloat = 1
    @State private var beat = Beat()

    static func == (a: Self, b: Self) -> Bool { a.place == b.place && a.data == b.data && a.look == b.look }

    var body: some View {
        let _ = beat.count
        let drawn = draw(at: Date.now.timeIntervalSince1970)
        CardImage(picture: drawn.picture, scale: scale)
            .frame(width: place.size.width, height: place.size.height, alignment: .topLeading)
            .onChange(of: drawn.spots, initial: true) { place.spots.take($1) }
            .onChange(of: drawn.aim, initial: true) { place.graph.aim(y: $1.y, inset: $1.bottom) }
            .onChange(of: place.graph.isGliding, initial: true) { beat.goes($1) }
            .onDisappear { beat.goes(false) }
            .onAppear { beat.goes(place.graph.isGliding) }
    }

    private struct Drawn {
        let picture: GlucoseCard.Picture
        let aim: Aim
        var spots: CardSpotRects {
            CardSpotRects(plot: picture.plot, now: picture.now, day: picture.day, pill: picture.pill)
        }
    }

    private struct Aim: Equatable {
        var y: ClosedRange<Double>?
        var isAway: Bool
        var bottom: CGFloat?
    }

    private func draw(at t: TimeInterval) -> Drawn {
        let graph = place.graph
        let view = graph.view(usual: place.usual, now: data.now, textScale: textScale, at: t)
        let span = view.span ?? place.usual
        let part = graph.card(
            data, from: view.end - span - abs(view.beyond), to: view.end + abs(view.beyond), config: look.config)
        let picture = GlucoseCard.picture(
            surface: CardView.surface, size: place.size, config: look.config, data: part, unit: look.unit,
            dark: scheme == .dark, scale: scale, view: view, contrast: contrast == .increased)
        // where it goes, while it is on its way there
        let end = graph.scroll.end ?? data.now
        let aimed = graph.scroll.span(place.usual)
        let seen =
            (end, aimed) == (view.end, span)
            ? part : graph.card(data, from: end - aimed, to: end, config: look.config)
        let y = GlucoseCard.yRange(
            surface: CardView.surface, config: look.config, readings: seen.readings, end: end, span: aimed)
        return Drawn(picture: picture, aim: Aim(y: y, isAway: graph.isAway, bottom: picture.plotInset))
    }
}

/// Asks for a picture each frame while something glides. Not a `TimelineView`: its frames came beside those of a finger
/// or its push, and each was drawn twice.
@Observable
private final class Beat: NSObject {
    private(set) var count = 0
    @ObservationIgnored private var link: CADisplayLink?

    func goes(_ on: Bool) {
        guard on != (link != nil) else { return }
        link?.invalidate()
        link = on ? CADisplayLink(target: self, selector: #selector(beat)) : nil
        link?.add(to: .main, forMode: .common)
    }

    @objc private func beat() { count += 1 }
}

/// All that a person does with the graph, by hand and by voice, over the card as drawn.
struct GraphFingers: View {
    let place: GraphStand
    let data: CardData
    let look: LookFacts
    let logged: Treatment?
    let ringing: Set<AlertKind>
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var choosesDay = false

    var body: some View {
        let graph = place.graph
        ZStack(alignment: .topLeading) {
            Touches(place: place, marks: data.marks, config: look.config) { choosesDay = true }
            EarlierReadings(place: place)
            GraphSpoken(place: place, data: data, look: look) { choosesDay = true }
        }
        // what this phone logs is seen, whichever day was looked at
        .onChange(of: logged) { if let logged { graph.show(TimeInterval(logged.t), place.reach) } }
        .onChange(of: ringing) { old, new in if !new.isSubset(of: old) { graph.alertRings(place.reach) } }
        .onChange(of: reduceMotion, initial: true) { graph.isCalm = reduceMotion }
        .sheet(isPresented: $choosesDay) {
            let times = place.times
            DayPicker(
                day: graph.day(times), from: Date(timeIntervalSince1970: times.first),
                to: Date(timeIntervalSince1970: times.now)
            ) {
                graph.show(day: $0, place.reach)
            }
        }
    }
}

private struct Touches: View {
    let place: GraphStand
    let marks: [GraphMark]
    let config: GraphConfig
    let chooseDay: () -> Void

    var body: some View {
        let graph = place.graph
        GraphTouch(
            graph: graph, reach: place.reach, scroll: graph.scroll, marks: marks, config: config,
            buttons: [
                .init(place.spots.now?.offsetBy(dx: 0, dy: -place.top)) { graph.back(place.reach) },
                .init(place.spots.day?.offsetBy(dx: 0, dy: -place.top), action: chooseDay),
            ]
        )
        .frame(height: max(0, place.size.height - place.top))
        .offset(y: place.top)
        .sensoryFeedback(trigger: graph.felt) { _, felt in
            switch felt.kind {
            case .notch(.reading): .selection
            case .notch(.edge): .impact(weight: .light, intensity: 0.8)
            case .notch(.treatment): .impact(weight: .medium)
            case .now: .impact(flexibility: .soft)
            }
        }
    }
}

/// An empty chart (no sensor for long, or nothing heard) has a way to the readings before it.
private struct EarlierReadings: View {
    let place: GraphStand

    var body: some View {
        if let plot = place.spots.plot, let t = place.graph.earlier(place.times) {
            Button("Earlier Readings") { place.graph.show(t, place.reach) }
                .buttonStyle(.bordered)
                .buttonBorderShape(.capsule)
                .controlSize(.small)
                .position(x: plot.midX, y: plot.midY)
        }
    }
}
