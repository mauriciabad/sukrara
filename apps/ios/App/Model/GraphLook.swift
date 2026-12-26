// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore
import SukraraGraph

/// Where home's graph looks and what is read on it. It opens at now, and nothing about it is kept.
///
/// A swipe moves through time, a pinch or two taps zoom, a finger that rests reads the moment under it for as long as it
/// stays, a tap leaves that moment there to be read with the thumb away. The value above is always the one of now.
@Observable
final class GraphLook {
    private(set) var scroll = ChartScroll()
    /// The same once it has come to rest, and the moment left there: what is said needn't be worked out for every frame
    /// under a finger.
    private(set) var rested = ChartScroll()
    private(set) var told: GraphMoment?
    /// How far a finger pulls the chart past its end (s); the scroll view brings it back.
    private(set) var beyond: TimeInterval = 0
    /// What is read, nil = nothing.
    private(set) var moment: GraphMoment?
    /// A finger rests on the chart: `moment` goes with it.
    private(set) var isHeld = false
    /// What a finger passed: each one is felt once.
    private(set) var felt = Felt()

    struct Felt: Equatable {
        enum Kind: Equatable { case notch(GraphNotch), now }
        var count = 0
        var kind = Kind.now
    }

    /// The window, the y range and the way back glide here instead of jumping; so does the moment's face, in and out.
    /// Not observed: what changes here shows with the next frame of the glide, and one frame is drawn once.
    @ObservationIgnored private(set) var ease = ChartEase()
    private(set) var isGliding = false
    /// Something is elsewhere at once, without a glide.
    private var leaps = 0
    /// Reduce Motion: everything is where it goes at once.
    @ObservationIgnored var isCalm = false
    /// How often the window went somewhere without a finger: the scroll view lets go of its last push.
    private(set) var jumps = 0
    @ObservationIgnored private var face = Glide(0)
    /// The last one read, while it fades.
    @ObservationIgnored private var faded: GraphMoment?
    /// The plot's bottom, above the card's: the treatments' row comes and goes with the window.
    @ObservationIgnored private var inset: Glide?
    @ObservationIgnored private var resting: Task<Void, Never>?

    /// Readings from before those the model holds, oldest first: read from the store as somebody looks there.
    private(set) var older: [GraphReading] = []
    private(set) var held: [GraphReading] = []
    /// The oldest reading there is in the store.
    private var oldest: TimeInterval?
    /// What was asked for reaches this far back.
    @ObservationIgnored private var askedFrom: TimeInterval?
    @ObservationIgnored private var asking: Task<Void, Never>?
    @ObservationIgnored private var askingOldest: Task<Void, Never>?
    @ObservationIgnored private var history: String?
    @ObservationIgnored private var notchAt: TimeInterval?
    /// What `moment` was made of, for `readAgain`: the time touched, which may be beside the reading's, and how much time a
    /// finger covers.
    @ObservationIgnored private var read: (t: TimeInterval, near: TimeInterval)?
    @ObservationIgnored private var marks: [GraphMark] = []
    /// When the last thing logged here was done that the graph went to (`LogChange.at`).
    @ObservationIgnored private var followed: Date?
    @ObservationIgnored private var leftAt: Date?
    @ObservationIgnored private var counted:
        (now: TimeInterval, newest: GraphReading?, config: GraphConfig, of: SlotNumbers)?

    @ObservationIgnored private let clock: () -> TimeInterval
    @ObservationIgnored private let stored: (_ history: String, _ from: Date, _ to: Date) async -> [GraphReading]
    @ObservationIgnored private let oldestStored: (_ history: String) async -> Date?

    init(
        clock: @escaping () -> TimeInterval = { Date.now.timeIntervalSince1970 },
        stored: @escaping (_ history: String, _ from: Date, _ to: Date) async -> [GraphReading],
        oldest: @escaping (_ history: String) async -> Date?
    ) {
        self.clock = clock
        self.stored = stored
        oldestStored = oldest
    }

    /// Not the usual window up to now, or an old moment stays read: the way back shows.
    var isAway: Bool { scroll.away || (moment != nil && !isHeld) }

    // MARK: the readings

    /// The oldest reading somebody can go back to.
    func first(now: TimeInterval) -> TimeInterval {
        min(oldest ?? .infinity, older.first?.t ?? held.first?.t ?? now, now)
    }

    /// `readings` = what the model holds of `history`. Another person's: nothing of the one before stays.
    func take(_ readings: [GraphReading], of history: String?) {
        if history != self.history {
            self.history = history
            forget()
            reset()
            held = []
            askOldest()
        }
        guard readings != held else { return }
        // the newest one may be the same: days read afterwards count in the averages too
        counted = nil
        // the model lets go of the oldest ones as time passes, and gets some it had missed
        if !older.isEmpty, let from = readings.first?.t, let before = held.first?.t {
            if from > before {
                older += held[..<held.firstIndex(from: from)]
            } else {
                older.removeLast(older.count - older.firstIndex(from: from))
            }
        }
        held = readings
        readAgain()
    }

    /// The log's marks, whenever it changes.
    func take(_ marks: [GraphMark]) {
        guard marks != self.marks else { return }
        self.marks = marks
        readAgain()
    }

    private func askOldest() {
        askingOldest?.cancel()
        guard let history else { return }
        askingOldest = Task { [weak self, oldestStored] in
            let first = await oldestStored(history)
            guard let self, !Task.isCancelled else { return }
            oldest = first?.timeIntervalSince1970
        }
    }

    private func forget() {
        letGoOfOlder()
        (oldest, counted) = (nil, nil)
    }

    private func letGoOfOlder() {
        asking?.cancel()
        (older, askedFrom, asking) = ([], nil, nil)
    }

    /// The trends come another way now (*How the trend is calculated*): the older ones are read again with it.
    func trendChanged() {
        reset()
        letGoOfOlder()
    }

    /// Files brought older readings, or took them away: what was read of them goes, and how far back they reach is asked anew.
    func olderChanged() {
        reset()
        letGoOfOlder()
        askOldest()
    }

    /// Reads on from the store when the window comes near to what isn't here yet: a week at a time, or up to the window.
    private func readOn(_ reach: GraphReach) {
        guard asking == nil, let history, let known = askedFrom ?? held.first?.t, let oldest, known > oldest else {
            return
        }
        let span = scroll.span(reach.usual)
        let near = (scroll.end ?? reach.now) - span - max(span, 86_400)
        guard near < known else { return }
        let from = max(min(near, known - 7 * 86_400), oldest)
        asking = Task { [weak self, stored] in
            let more = await stored(history, Date(timeIntervalSince1970: from), Date(timeIntervalSince1970: known))
            guard let self, !Task.isCancelled, self.history == history else { return }
            let next = older.first?.t ?? held.first?.t ?? known
            older.insert(contentsOf: more[..<more.firstIndex(from: next)], at: 0)
            (askedFrom, asking) = (from, nil)
            readAgain()
            readOn(reach)
        }
    }

    /// The card's data for the window from `from` to `end`: a frame costs what it shows.
    func card(_ data: CardData, from: TimeInterval, to end: TimeInterval, config: GraphConfig) -> CardData {
        if counted?.now != data.now || counted?.newest != held.last || counted?.config != config {
            counted = (data.now, held.last, config, SlotNumbers.of(held, now: data.now, configs: [config]))
        }
        return data.showing(from: from, to: end, of: [older, held], slots: counted!.of)
    }

    // MARK: moving

    /// The scroll view is at `offset`. `byHand`: a person moves it, now or by its last push.
    func scrolled(to offset: CGFloat, _ reach: GraphReach) {
        let wasAway = scroll.away
        let span = scroll.span(reach.usual)
        let window = reach.window(at: offset, span)
        // within a pixel of now it follows now again
        let end = reach.now - window.end < reach.seconds(0.5, span) ? reach.now : window.end
        scroll.set(end: end, span: span, default: reach.usual, now: reach.now)
        beyond = window.beyond
        if wasAway, !scroll.away { feel(.now) }
        readOn(reach)
    }

    /// The scroll view stands still again.
    func cameToRest() { rested = scroll }

    /// A finger begins to move the chart: a moment that was left there goes.
    func beganToMove() {
        ease.stop()
        if !isHeld { put(nil) }
    }

    /// Two fingers: `factor` over 1 = closer, the time that was under `old` is under `x` then.
    func pinched(_ factor: CGFloat, from old: CGFloat, to x: CGFloat, _ reach: GraphReach) {
        put(nil)
        ease.stop()
        beyond = 0
        scroll.zoom(factor, anchor: reach.share(old), default: reach.usual, first: reach.first, now: reach.now)
        let span = scroll.span(reach.usual)
        scroll.by(-reach.seconds(x - old, span), minEnd: reach.first + span, now: reach.now)
        readOn(reach)
    }

    /// Two taps: three hours around the place, and the usual window again.
    func tappedTwice(at x: CGFloat, _ reach: GraphReach) {
        jump(reach) {
            scroll.smartZoom(anchor: reach.share(x), default: reach.usual, first: reach.first, now: reach.now)
        }
    }

    /// *Now*: back to the usual window up to now.
    func back(_ reach: GraphReach) { jump(reach) { scroll = ChartScroll() } }

    /// As it opens, at once.
    private func reset() {
        (scroll, rested, beyond, isHeld, moment, told) = (ChartScroll(), ChartScroll(), 0, false, nil, nil)
        (ease, face, faded, inset) = (ChartEase(), Glide(0), nil, nil)
        jumps += 1
    }

    /// The window goes where `change` puts it, gliding there; what was read goes.
    private func jump(_ reach: GraphReach, keeps: Bool = false, _ change: () -> Void) {
        let (end, span) = (scroll.end ?? reach.now, scroll.span(reach.usual))
        if !keeps { put(nil) }
        beyond = 0
        change()
        rested = scroll
        jumps += 1
        guard (scroll.end ?? reach.now) != end || scroll.span(reach.usual) != span else { return }
        ease.travel(from: end, span: span, at: clock(), instant: isCalm)
        glide()
        readOn(reach)
    }

    /// VoiceOver's *Earlier* and *Later*: half a window.
    func page(later: Bool, _ reach: GraphReach) {
        jump(reach) { scroll.page(forward: later, default: reach.usual, first: reach.first, now: reach.now) }
    }

    /// VoiceOver's *Zoom Out* and *Zoom In*.
    func zoom(out: Bool, _ reach: GraphReach) {
        jump(reach) { scroll.step(out: out, default: reach.usual, first: reach.first, now: reach.now) }
    }

    /// Whether a zoom would change the window.
    func canZoom(out: Bool, _ reach: GraphReach) -> Bool {
        var next = scroll
        next.step(out: out, default: reach.usual, first: reach.first, now: reach.now)
        return abs(next.span(reach.usual) - scroll.span(reach.usual)) >= ChartScroll.sameSpan
    }

    func canPage(later: Bool, _ reach: GraphReach) -> Bool {
        later
            ? scroll.end != nil
            : (scroll.end ?? reach.now) - scroll.span(reach.usual) - reach.first >= ChartScroll.sameSpan
    }

    /// What was logged here at `date` is seen, once: when the *Undo* of something newer goes, this is no news.
    func show(_ t: TimeInterval, loggedAt date: Date, _ reach: GraphReach) {
        guard date > followed ?? .distantPast else { return }
        followed = date
        show(t, reach)
    }

    /// A window without the time `t` goes to where it is.
    func show(_ t: TimeInterval, _ reach: GraphReach) {
        let end = scroll.end ?? reach.now
        guard t > end || t < end - scroll.span(reach.usual) else { return }
        if t > reach.now - reach.usual { back(reach) } else { jump(reach) { centre(t, reach) } }
    }

    /// A day chosen in the calendar: the whole of it. Today is what it opens with.
    func show(day: Date, _ reach: GraphReach, calendar: Calendar = .current) {
        guard let whole = calendar.dateInterval(of: .day, for: day), whole.end.timeIntervalSince1970 <= reach.now
        else { return back(reach) }
        jump(reach) {
            let span = min(whole.duration, max(reach.usual, reach.now - reach.first))
            scroll.set(
                end: min(max(whole.end.timeIntervalSince1970, reach.first + span), reach.now), span: span,
                default: reach.usual, now: reach.now)
        }
    }

    /// The day looked at, for the calendar to open on.
    func day(_ reach: GraphReach) -> Date {
        Date(timeIntervalSince1970: (scroll.end ?? reach.now) - scroll.span(reach.usual) / 2)
    }

    /// The newest reading before a window that has none: the sensor was off, or nothing was heard for long.
    func earlier(_ reach: GraphReach) -> TimeInterval? {
        let end = scroll.end ?? reach.now
        let from = end - scroll.span(reach.usual)
        if let next = first(from: from), next.t <= end { return nil }
        return last(before: from)?.t
    }

    /// An alert rings: it is about now, and so is what is seen.
    func alertRings(_ reach: GraphReach) { if isAway || isHeld { back(reach) } }

    /// The window with `t` in its middle, or as near to it as there are readings.
    private func centre(_ t: TimeInterval, _ reach: GraphReach) {
        let span = scroll.span(reach.usual)
        scroll.set(
            end: max(min(t + span / 2, reach.now), min(reach.first + span, reach.now)), span: span,
            default: reach.usual,
            now: reach.now)
    }

    // MARK: leaving

    /// Left for longer than this, it opens at now again: an old day would be taken for today's.
    static let keepsPlace: TimeInterval = 60

    func left(at now: Date) { leftAt = now }

    func cameBack(at now: Date) {
        defer { leftAt = nil }
        guard let leftAt, now.timeIntervalSince(leftAt) > Self.keepsPlace || now < leftAt else { return }
        reset()
        letGoOfOlder()
    }

    // MARK: reading a moment

    /// The finger rests at `x`, or slides there.
    func hold(at x: CGFloat, _ marks: [GraphMark], _ config: GraphConfig, _ reach: GraphReach) {
        let old = isHeld ? moment : nil
        isHeld = true
        let new = moment(at: reach.time(at: x, scroll), marks, reach)
        put(new)
        let apart = abs(new.t - (notchAt ?? new.t)) >= reach.seconds(GraphReach.notch, scroll.span(reach.usual))
        let passed =
            old.map { GraphNotch.passed(from: $0, to: new, marks: marks, bands: config.bands, isApart: apart) }
            ?? .reading
        guard let passed else { return }
        notchAt = new.t
        feel(.notch(passed))
    }

    func letGo() {
        isHeld = false
        put(nil)
    }

    /// One tap: the moment there stays read. The one that is read already is let go.
    func tapped(at x: CGFloat, _ marks: [GraphMark], _ reach: GraphReach) {
        let new = moment(at: reach.time(at: x, scroll), marks, reach)
        let same = reach.seconds(2 * GraphReach.finger, scroll.span(reach.usual))
        if let moment, abs(moment.t - new.t) <= same { return put(nil) }
        put(new)
        feel(.notch(.reading))
    }

    /// VoiceOver's step: to the next reading about a step away, over a gap if there is one; the window goes along.
    func step(later: Bool, _ marks: [GraphMark], _ reach: GraphReach) {
        let step = GraphReach.step(scroll.span(reach.usual))
        guard let moment else {
            // the first one says the newest reading in the window, however late its source is; that there is none only when
            // the whole window has none
            let end = scroll.end ?? reach.now
            let newest = last(before: end + 1).flatMap { $0.t >= end - scroll.span(reach.usual) ? $0.t : nil }
            return put(self.moment(at: newest ?? end, marks, reach))
        }
        guard let next = neighbour(of: moment.t, step, later: later) else { return }
        put(self.moment(at: next.t, marks, reach))
        let end = scroll.end ?? reach.now
        if next.t > end || next.t < end - scroll.span(reach.usual) {
            jump(reach, keeps: true) { centre(next.t, reach) }
        }
    }

    /// The reading at least `step` away; the last one on that side when there is none so far.
    private func neighbour(of t: TimeInterval, _ step: TimeInterval, later: Bool) -> GraphReading? {
        return later
            ? first(from: t + step - 30) ?? held.last.flatMap { $0.t > t ? $0 : nil }
            : last(before: t - step + 30) ?? (older.first ?? held.first).flatMap { $0.t < t ? $0 : nil }
    }

    // both parts, without joining them: they are long

    private func first(from t: TimeInterval) -> GraphReading? {
        let i = older.firstIndex(from: t)
        if i < older.count { return older[i] }
        let j = held.firstIndex(from: t)
        return j < held.count ? held[j] : nil
    }

    private func last(before t: TimeInterval) -> GraphReading? {
        let j = held.firstIndex(from: t)
        if j > 0 { return held[j - 1] }
        let i = older.firstIndex(from: t)
        return i > 0 ? older[i - 1] : nil
    }

    private func moment(at t: TimeInterval, _ marks: [GraphMark], _ reach: GraphReach) -> GraphMoment {
        self.marks = marks
        let (t, near) = (min(t, reach.now), reach.seconds(GraphReach.finger, scroll.span(reach.usual)))
        read = (t, near)
        return moment(at: t, near: near)
    }

    private func moment(at t: TimeInterval, near: TimeInterval) -> GraphMoment {
        let around = near + GraphLook.farthest
        let readings = [older, held].flatMap {
            $0[$0.firstIndex(from: t - around)..<$0.firstIndex(from: t + around)]
        }
        return GraphMoment.at(t, readings: readings, marks: marks, near: near)
    }

    /// The source corrected a reading or filled a gap, or the log was changed: the moment that is read says so, and stays
    /// where it is, at its reading's own time and with what was logged around the place touched.
    private func readAgain() {
        guard let moment, let read else { return }
        let new = self.moment(at: moment.t, near: read.near)
        let logged = self.moment(at: read.t, near: read.near).entries
        put(GraphMoment(t: new.t, reading: new.reading, entries: logged))
    }

    /// No reading further than this from a moment has to do with it.
    private static let farthest: TimeInterval = 3600

    private func put(_ new: GraphMoment?) {
        guard new != moment else { return }
        if (new == nil) != (moment == nil) {
            face.retarget(new == nil ? 0 : 1, at: clock(), instant: isCalm)
            glide()
        }
        moment = new
        if !isHeld { told = new }
        if let new { faded = new }
    }

    private func feel(_ kind: Felt.Kind) { felt = Felt(count: felt.count + 1, kind: kind) }

    // MARK: drawing

    /// The visible window's own y range, and the plot's own bottom as last drawn: the chart glides there.
    func aim(y: ClosedRange<Double>?, inset bottom: CGFloat?) {
        let at = clock()
        let before = (ease, inset)
        // calm, the renderer's own range and bottom are right with each frame
        ease.retarget(y: isCalm ? nil : y, away: isAway, at: at, instant: isCalm)
        if isCalm {
            inset = nil
        } else if let bottom {
            if inset == nil { inset = Glide(bottom) } else { inset?.retarget(bottom, at: at, instant: false) }
        }
        if !ease.settled(at: at) || inset?.settled(at: at) == false {
            glide()
        } else if before != (ease, inset) {
            leaps += 1
        }
    }

    private func glide() {
        if !isGliding { isGliding = true }
        resting?.cancel()
        resting = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Glide.settle + 0.05))
            if !Task.isCancelled { self?.isGliding = false }
        }
    }

    /// The window the card draws at `t`.
    func view(usual: TimeInterval, now: TimeInterval, textScale: CGFloat, at t: TimeInterval) -> ChartView {
        _ = leaps
        let shown = CGFloat(min(max(face.value(at: t), 0), 1))
        let base = ease.view(scroll, default: usual, now: now, at: t)
        let bottom = inset.flatMap { base == nil && $0.settled(at: t) ? nil : CGFloat($0.value(at: t)) }
        var view = base ?? ChartView(end: now)
        view.beyond = beyond
        view.saysDay = true
        view.looksBack = true
        view.plotInset = bottom
        if shown > 0.01, let look = moment ?? faded {
            view.reading = MomentLook(look, shown: shown, textScale: textScale)
        }
        return view
    }
}
