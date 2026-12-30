// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

// The iPhone's app is built from this file too.
#if canImport(AppKit)
    import AppKit
    private typealias InkFont = NSFont
#else
    import UIKit
    private typealias InkFont = UIFont
#endif

/// How the glucose and the pump reach Sukrara, as a small map (#315; Android's `FlowLine`): the sensor and the pump at the
/// left, Sukrara where the ways meet. `picture` is `FlowMap`'s, from what the app knows; where everything stands is
/// `FlowLayout`'s, the same as on Android.
///
/// A whole line works without internet, a dashed one needs it, and each way has its sign. What stopped is red up to a
/// broken link, what isn't on the card ends at a crossed-out eye, and a faint line carries nothing. When a name doesn't
/// fit the map turns, top to bottom. Apps keep the Mac's icon shape; what the Mac has no icon for is the apps' sign.
///
/// VoiceOver reads one element, the sentences of `FlowPicture.says`. When it appears a drop leaves each device, again
/// after a rest (`FlowBeat`) while the map can be seen; a change slides and redraws only what changed. Reduce Motion:
/// neither.
struct FlowLine: View {
    let picture: FlowPicture
    /// Snapshots only: no motion, as after it all ran.
    var still = false

    /// The system's small label size, with the text size of the window.
    @ScaledMetric(relativeTo: .subheadline) private var size: CGFloat = 11
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    #if !os(macOS)
        @Environment(\.scenePhase) private var phase
    #endif
    @State private var before: FlowPicture?
    @State private var progress = 1.0
    /// When the drops left; nil = the map rests, and nothing is drawn anew.
    @State private var left: Date?
    /// Only what changed has a drop: the map before it, nil = every way has.
    @State private var since: FlowPicture?
    /// The change from `before` is still on.
    @State private var changing = false
    @State private var width = 0.0
    /// In a window that can be seen, and not scrolled away.
    @State private var inWindow = false
    @State private var onScreen = true

    private var moves: Bool { !still && !reduceMotion && inWindow && onScreen && width > 0 }

    /// The drops start over when one of these changes.
    private struct Loop: Equatable {
        let picture: FlowPicture
        let on: Bool
    }

    var body: some View {
        let ink = Ink(size: size)
        func plan(_ p: FlowPicture, _ width: Double) -> FlowPlan {
            FlowLayout.of(p, width: width, ink: ink, words: FlowTexts.name)
        }
        return FlowHeight(height: { plan(picture, $0).height }) {
            GeometryReader { space in
                let width = space.size.width
                let to = plan(picture, width)
                TimelineView(.animation(paused: left == nil)) { frame in
                    FlowCanvas(
                        progress: progress, from: before.map { plan($0, width) }, to: to, ink: ink,
                        runs: left == nil ? [] : FlowRuns.of(to, since: since.map { plan($0, width) }),
                        clock: left.map { frame.date.timeIntervalSince($0) * 1000 } ?? 0)
                }
            }
        }
        .onGeometryChange(for: Double.self) {
            $0.size.width
        } action: {
            width = $0
        }
        .onScrollVisibilityChange(threshold: 0.01) { onScreen = $0 }
        .background {
            #if os(macOS)
                // told while the window is being built, when no state may change
                if !still { WindowVisibility { seen in Task { inWindow = seen } } }
            #endif
        }
        #if !os(macOS)
            .onChange(of: phase, initial: true) { inWindow = phase == .active }
        #endif
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(FlowTexts.says(picture))
        .onChange(of: picture) { old, _ in change(from: old) }
        .task(id: Loop(picture: picture, on: moves && !changing)) {
            left = nil
            guard moves else {
                // back in sight, every drop runs
                since = nil
                return
            }
            guard !changing else { return }
            @MainActor func ran(since: FlowPicture?) -> Double {
                let to = plan(picture, width)
                return FlowRuns.end(of: to, since: since.map { plan($0, width) })
            }
            await FlowRuns.loop(
                new: since.map { ran(since: $0) }, all: { ran(since: nil) }, clock: ContinuousClock()
            ) { step in
                if step == .all { since = nil }
                left = step == .rest ? nil : Date()
            }
        }
    }

    private func change(from old: FlowPicture) {
        left = nil
        guard moves else {
            before = nil
            since = nil
            progress = 1
            return
        }
        before = old
        since = old
        changing = true
        progress = 0
        withAnimation(.smooth(duration: 0.35)) {
            progress = 1
        } completion: {
            before = nil
            changing = false
        }
    }

    /// The names' font, measured as it is drawn.
    struct Ink: FlowInk {
        let size: CGFloat
        private var font: InkFont { .systemFont(ofSize: size, weight: .medium) }
        var lineHeight: Double { (size * 1.36).rounded() }
        func width(_ text: String) -> Double {
            (text as NSString).size(withAttributes: [.font: font]).width.rounded(.up)
        }
    }
}

/// A view as wide as it may be, as high as `height` says for that width.
nonisolated private struct FlowHeight: Layout {
    let height: @MainActor (Double) -> Double

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions(by: CGSize(width: 420, height: 0)).width
        // a window asks for the least and the most too
        let w = min(max(width, 240), 900)
        return CGSize(width: w, height: MainActor.assumeIsolated { height(w) })
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for s in subviews { s.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size)) }
    }
}

/// When the drops run: everywhere, or right after a change only where something new goes through; and their loop.
enum FlowRuns {
    static let pop = 320.0

    enum Step { case new, all, rest }

    /// What a map does while it can be seen: after a change, what is `new` (its ms, nil = the page just opened); then every
    /// drop, each time for `all` ms, with `FlowBeat`'s rest after it. It ends with the task, or when nothing moves.
    static func loop(
        new: Double?, all: () -> Double, clock: some _Concurrency.Clock<Duration>, show: (Step) -> Void
    ) async {
        func once(_ step: Step, _ ran: Double) async throws {
            if ran > 0 {
                show(step)
                try await clock.sleep(for: .milliseconds(ran))
                show(.rest)
            }
            try await clock.sleep(for: .milliseconds(FlowBeat.rest(after: ran)))
        }
        do {
            if let new { try await once(.new, new) }
            while true {
                let ran = all()
                guard ran > 0 else { return }
                try await once(.all, ran)
            }
        } catch {}
    }

    /// When the last drop has stopped and Sukrara has popped (ms); 0 = nothing moves.
    static func end(of to: FlowPlan, since: FlowPlan?) -> Double {
        let runs = of(to, since: since)
        return max(runs.map(\.end).max() ?? 0, lands(runs, in: to).map { $0 + pop } ?? 0)
    }

    /// When the first drop reaches Sukrara.
    static func lands(_ runs: [FlowRun], in plan: FlowPlan) -> Double? {
        runs.filter { r in
            let w = plan.tracks[r.track].way
            return w.to == .sukrara && w.now == .works
        }.map(\.end).min()
    }

    static func of(_ to: FlowPlan, since: FlowPlan?) -> [FlowRun] {
        let all = to.runs()
        guard let since else { return all }
        let new = all.filter { r in
            let t = to.tracks[r.track]
            let old = since.tracks.first { $0.way.from == t.way.from && $0.way.to == t.way.to }
            return t.way.now == .works && !(old.map { $0.way.now == .works && !$0.faint } ?? false)
        }
        let first = new.map(\.start).min() ?? 0
        return new.map { FlowRun(track: $0.track, start: $0.start - first, end: $0.end - first, until: $0.until) }
    }
}

/// The map at one moment: between `from` and `to` at `progress`, the drops at `clock` ms.
private struct FlowCanvas: View, Animatable {
    var progress: Double
    let from: FlowPlan?
    let to: FlowPlan
    let ink: FlowLine.Ink
    let runs: [FlowRun]
    let clock: Double

    @Environment(\.colorSchemeContrast) private var contrast
    private var strong: Bool { contrast == .increased }

    nonisolated var animatableData: Double {
        get { MainActor.assumeIsolated { progress } }
        set { MainActor.assumeIsolated { progress = newValue } }
    }

    private static let whole = 2.0
    private static let thin = 1.25

    var body: some View {
        ZStack(alignment: .topLeading) {
            Canvas { g, _ in
                draw(g)
            } symbols: {
                BluetoothGlyph().foregroundStyle(line).frame(width: 12, height: 12).tag("bluetooth")
                sign("iphone").tag("phone")
                sign("wifi").tag("network")
                sign("globe").tag("internet")
                Image(systemName: "link").font(.system(size: 9, weight: .bold)).foregroundStyle(.white)
                    .overlay { Slash().stroke(.white, lineWidth: 1.3) }.tag("broken")
                Image(systemName: "eye.slash").font(.system(size: 9, weight: .semibold)).foregroundStyle(.primary)
                    .tag("held")
            }
            ForEach(to.spots, id: \.stop.place) { circle($0) }
            ForEach(Array(to.texts.enumerated()), id: \.offset) { _, t in name(t) }
        }
        .frame(width: to.width, height: to.height, alignment: .topLeading)
    }

    private func sign(_ symbol: String) -> some View {
        Image(systemName: symbol).font(.system(size: 10.5, weight: .medium)).foregroundStyle(line)
    }

    /// From one corner to the other, over the link.
    nonisolated private struct Slash: Shape {
        func path(in r: CGRect) -> Path {
            Path { p in
                p.move(to: CGPoint(x: r.midX - 5, y: r.midY - 5))
                p.addLine(to: CGPoint(x: r.midX + 5, y: r.midY + 5))
            }
        }
    }

    // MARK: colours

    private var line: Color { strong ? .primary : .secondary }

    /// How dark a way is: its line and its head are one drawing, so they don't darken each other where they meet.
    private func dark(_ faint: Bool) -> Double { faint ? (strong ? 0.45 : 0.22) : strong ? 1 : 0.55 }

    // MARK: stops and names

    private func before(_ place: FlowPlace) -> FlowSpot? { from?.spots.first { $0.stop.place == place } }

    /// How far `place` still is from where it goes.
    private func shift(_ place: FlowPlace) -> CGSize {
        guard let a = before(place)?.at, let b = to.spots.first(where: { $0.stop.place == place })?.at else {
            return .zero
        }
        return CGSize(width: (a.x - b.x) * (1 - progress), height: (a.y - b.y) * (1 - progress))
    }

    /// A new stop fades in.
    private func shown(_ place: FlowPlace) -> Double { from == nil || before(place) != nil ? 1 : progress }

    private func circle(_ spot: FlowSpot) -> some View {
        let place = spot.stop.place
        return FlowCircle(spot: spot, strong: strong)
            .scaleEffect(place == .sukrara ? 1 + 0.12 * pop : 1)
            .opacity(shown(place) * (!spot.stop.grey ? 1 : strong ? 0.7 : 0.45))
            .position(x: spot.at.x, y: spot.at.y)
            .offset(shift(place))
    }

    private func name(_ t: FlowText) -> some View {
        let grey = to.spots.contains { $0.stop.place == t.place && $0.stop.grey }
        return Text(verbatim: t.text)
            .font(.system(size: ink.size * to.textScale, weight: .medium))
            .foregroundStyle((grey || t.note) && !strong ? .secondary : .primary)
            .fixedSize()
            .frame(width: 0, height: to.lineHeight, alignment: t.start ? .leading : .center)
            .offset(x: t.x, y: t.y)
            .offset(shift(t.place))
            .opacity(shown(t.place))
    }

    /// Sukrara pops when the first drop reaches it.
    private var pop: Double {
        guard let lands = FlowRuns.lands(runs, in: to), clock >= lands, clock <= lands + FlowRuns.pop else { return 0 }
        return sin(.pi * (clock - lands) / FlowRuns.pop)
    }

    // MARK: ways

    private func old(_ t: FlowTrack) -> FlowTrack? {
        from?.tracks.first { $0.way.from == t.way.from && $0.way.to == t.way.to }
    }

    /// The points of `t` now: on their way from where they were.
    private func points(_ t: FlowTrack) -> [FlowPoint] {
        guard let o = old(t), progress < 1 else { return t.points }
        let last = Double(t.points.count - 1)
        return t.points.enumerated().map { i, p in
            let q = o.points[Int((Double(i) / last * Double(o.points.count - 1)).rounded())]
            return q + (p - q) * progress
        }
    }

    private func draw(_ g: GraphicsContext) {
        if let from, progress < 1 {
            for o in from.tracks
            where !to.tracks.contains(where: { $0.way.from == o.way.from && $0.way.to == o.way.to }) {
                stroke(g, o.points[...], .primary.opacity(dark(true) * (1 - progress)), Self.thin, o.way.via.dashed)
            }
        }
        // faint ones first, so one that works stays on top where two meet
        func rank(_ t: FlowTrack) -> Int { t.faint ? 0 : t.way.now == .works ? 2 : 1 }
        let order = to.tracks.enumerated().sorted { (rank($0.1), $0.0) < (rank($1.1), $1.0) }.map(\.1)
        for t in order { way(g, t, points(t)) }
        for t in order {
            disc(g, t, points(t))
            signs(g, t)
        }
        for r in runs where clock >= r.start && clock < r.end {
            let x = (clock - r.start) / (r.end - r.start)
            let p = to.tracks[r.track].points
            // at one speed, as it goes on through the stops
            let at = x * Double(r.until)
            let i = min(Int(at), p.count - 2)
            let c = p[i] + (p[i + 1] - p[i]) * (at - Double(i))
            g.fill(Path(ellipseIn: CGRect(x: c.x - 4, y: c.y - 4, width: 8, height: 8)), with: .color(.accentColor))
        }
    }

    private func way(_ g: GraphicsContext, _ t: FlowTrack, _ p: [FlowPoint]) {
        let last = p.count - 1
        let was = old(t)
        if t.faint || t.way.now == .works {
            let width = t.faint ? Self.thin : Self.whole
            // drawn on from where it had stopped, or from its start when it is new
            var start = last
            if from != nil {
                if was == nil || (!t.faint && was!.faint) {
                    start = 0
                } else if let was, !t.faint, was.way.now != .works {
                    start = Int(Double(was.cut) / Double(was.points.count - 1) * Double(last))
                }
            }
            let tip = min(max(start + Int((Double(last - start) * progress).rounded()), 1), last)
            if tip < last, was != nil { stroke(g, p[...], .primary.opacity(dark(true)), Self.thin, t.way.via.dashed) }
            arrow(g, p, 0, tip, dark(t.faint), width, t.way.via.dashed)
            return
        }
        if t.way.now == .broken {
            arrow(g, p, t.cut, last, dark(true), Self.thin, false)
            let fresh = was.map { $0.way.now == .works && !$0.faint } ?? false
            let red = fresh ? max(1, Int((Double(t.cut) * progress).rounded())) : t.cut
            if red < t.cut { stroke(g, p[red...t.cut], .primary.opacity(dark(false)), Self.whole, t.way.via.dashed) }
            stroke(g, p[...red], .red, Self.whole, false)
        } else {
            stroke(g, p[...t.cut], .primary.opacity(dark(false)), Self.whole, t.way.via.dashed)
        }
    }

    /// The way from the point `start` to its head at `tip`.
    private func arrow(
        _ g: GraphicsContext, _ p: [FlowPoint], _ start: Int, _ tip: Int, _ dark: Double, _ width: Double,
        _ dashed: Bool
    ) {
        guard tip > start + 1 else { return }
        var g = g
        g.opacity *= dark
        g.drawLayer { l in
            stroke(l, p[start...tip], .primary, width, dashed)
            head(l, p, tip, width)
        }
    }

    private func stroke(
        _ g: GraphicsContext, _ p: ArraySlice<FlowPoint>, _ color: Color, _ width: Double, _ dashed: Bool
    ) {
        guard p.count > 1 else { return }
        let path = Path { path in path.addLines(p.map { CGPoint(x: $0.x, y: $0.y) }) }
        g.stroke(
            path, with: .color(color),
            style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round, dash: dashed ? [3, 4.5] : []))
    }

    /// The arrow's head at the point `tip`, along the last pt of the way.
    private func head(_ g: GraphicsContext, _ p: [FlowPoint], _ tip: Int, _ width: Double) {
        // a way just begun has no direction yet
        guard tip > 3 else { return }
        let e = p[tip]
        let d = e - p[max(0, tip - 5)]
        let at = atan2(d.y, d.x)
        let path = Path { path in
            path.move(to: CGPoint(x: e.x + cos(at + 2.36) * 6.4, y: e.y + sin(at + 2.36) * 6.4))
            path.addLine(to: CGPoint(x: e.x, y: e.y))
            path.addLine(to: CGPoint(x: e.x + cos(at - 2.36) * 6.4, y: e.y + sin(at - 2.36) * 6.4))
        }
        g.stroke(path, with: .color(.primary), style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
    }

    private func disc(_ g: GraphicsContext, _ t: FlowTrack, _ p: [FlowPoint]) {
        func stopped(_ t: FlowTrack) -> Bool { !t.faint && (t.way.now == .broken || t.way.now == .held) }
        let was = old(t).flatMap { stopped($0) ? $0 : nil }
        guard let shown = stopped(t) ? t : was else { return }
        // it pops once the red has come to it, and shrinks away when the way goes on
        let size =
            from == nil || (stopped(t) && was != nil)
            ? 1 : stopped(t) ? min(max((progress - 0.6) / 0.4, 0), 1) : max(1 - progress / 0.4, 0)
        guard size > 0 else { return }
        let c = stopped(t) ? p[t.cut] : shown.points[shown.cut]
        let r = shown.disc / 2 * size
        func dot(_ r: Double) -> Path { Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r)) }
        // the line ends a little before the disc, on whatever the map stands on
        var cleared = g
        cleared.blendMode = .clear
        cleared.fill(dot(r + 1.5), with: .color(.black))
        let broken = shown.way.now == .broken
        g.fill(dot(r), with: .color(broken ? .red : Color.primary.opacity(0.14)))
        if let s = g.resolveSymbol(id: broken ? "broken" : "held") {
            var small = g
            small.translateBy(x: c.x, y: c.y)
            small.scaleBy(x: size * shown.disc / 17, y: size * shown.disc / 17)
            small.draw(s, at: .zero)
        }
    }

    private func signs(_ g: GraphicsContext, _ t: FlowTrack) {
        guard let at = t.sign else { return }
        let was = old(t)?.sign
        let c = was.map { $0 + (at - $0) * progress } ?? at
        var g = g
        if from != nil, was == nil { g.opacity = progress }
        let ids = t.way.via == .either ? ["bluetooth", "internet"] : [t.way.via.rawValue]
        for (i, id) in ids.enumerated() {
            guard let s = g.resolveSymbol(id: id) else { continue }
            g.draw(s, at: CGPoint(x: c.x + (Double(i) - Double(ids.count - 1) / 2) * 14, y: c.y))
        }
    }
}

/// A stop: a device's sign in a grey disc, an app's icon, an account's icon with a small cloud.
private struct FlowCircle: View {
    let spot: FlowSpot
    let strong: Bool

    var body: some View {
        let side = 2 * spot.radius
        ZStack {
            if let service = Self.service(spot.stop.place) {
                ServiceArt(service: service, side: side)
            } else {
                Circle().fill(Color.primary.opacity(0.1))
                    .overlay { if strong { Circle().strokeBorder(.secondary) } }
                glyph.foregroundStyle(.primary)
            }
            if spot.stop.place.kind == .account, Self.service(spot.stop.place) != nil {
                Image(systemName: "cloud.fill")
                    .font(.system(size: 9))
                    .foregroundStyle(.primary)
                    .frame(width: 16, height: 16)
                    .background(Circle().fill(Self.ground))
                    .offset(x: spot.radius * 0.75, y: spot.radius * 0.72)
            }
        }
        .frame(width: side, height: side)
    }

    /// What the map stands on.
    private static var ground: Color {
        #if os(macOS)
            Color(nsColor: .controlBackgroundColor)
        #else
            Color(uiColor: .secondarySystemGroupedBackground)
        #endif
    }

    @ViewBuilder private var glyph: some View {
        switch spot.stop.place {
        case .sensor: DeviceSign(sensor: true).frame(width: 20, height: 20)
        case .pump: DeviceSign(sensor: false).frame(width: 20, height: 20)
        case .account: Image(systemName: "cloud").font(.system(size: 14, weight: .medium))
        default: Image(systemName: "circle.grid.3x3.fill").font(.system(size: 13))
        }
    }

    /// The app's or the account's own icon; nil = a sign in a disc (Android's other apps too: a Mac's map has none of them).
    static func service(_ place: FlowPlace) -> AppService? {
        #if !os(macOS)  // a Mac sends nothing for the clinic
            if place == .libreView { return .libreView }
            if place == .tidepool { return .tidepool }
        #endif
        return switch place {
        case .juggluco: .juggluco
        case .libreApp: .libreApp
        case .miniMed: .miniMed
        case .easyPatch: .easyPatch
        case .careLink: .careLink
        case .libreLinkUp: .libreLinkUp
        case .dexcomApp, .dexcomShare: .dexcom
        case .nightscout: .nightscout
        case .easyView: .easyView
        case .other, .sukrara: .sukrara
        case .sensor, .pump, .app, .account, .omnipod5, .aaps, .libreView, .tidepool: nil
        }
    }
}

/// Android's signs of a sensor and a pump (`ds_ic_dia_sensor`, `ds_ic_dia_pump`), in a square of 960.
private struct DeviceSign: View {
    let sensor: Bool

    var body: some View {
        Canvas { g, size in
            var g = g
            g.scaleBy(x: size.width / 960, y: size.height / 960)
            func dot(_ x: Double, _ y: Double, _ r: Double) -> Path {
                Path(ellipseIn: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r))
            }
            let round = StrokeStyle(lineWidth: 70, lineCap: .round)
            if sensor {
                g.stroke(dot(373, 587, 230), with: .foreground, lineWidth: 80)
                g.fill(dot(373, 587, 80), with: .foreground)
                for r in [360.0, 470.0] {
                    let arc = Path { p in
                        p.addArc(
                            center: CGPoint(x: 373, y: 587), radius: r, startAngle: .degrees(-75),
                            endAngle: .degrees(-15), clockwise: false)
                    }
                    g.stroke(arc, with: .foreground, style: round)
                }
            } else {
                let body = Path(roundedRect: CGRect(x: 160, y: 320, width: 560, height: 480), cornerRadius: 80)
                g.stroke(body, with: .foreground, lineWidth: 80)
                g.fill(Path(CGRect(x: 280, y: 440, width: 240, height: 160)), with: .foreground)
                g.fill(dot(620, 660, 40), with: .foreground)
                let tube = Path { p in
                    p.move(to: CGPoint(x: 600, y: 320))
                    p.addLine(to: CGPoint(x: 600, y: 240))
                    p.addQuadCurve(to: CGPoint(x: 680, y: 160), control: CGPoint(x: 600, y: 160))
                    p.addLine(to: CGPoint(x: 800, y: 160))
                }
                g.stroke(tube, with: .foreground, style: round)
            }
        }
    }
}
