// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// The amount on the watch's form: where it begins, and what the crown, − and + make of it. Pure.
nonisolated struct WatchForm: Equatable, Sendable {
    let kind: Treatment.Kind
    private(set) var amount: Double
    /// Up to three amounts to take with one tap.
    let usual: [Double]

    static let units = 0.5
    static let grams = (slow: 1.0, quick: 5.0)
    /// Two steps of the crown closer together than this are a quick turn (s).
    static let quick: TimeInterval = 0.09
    /// A finger that taps twice presses what has come under it meanwhile: *Undo* where *Log* was, *Log Another* where *Log* was. Until
    /// then (s) a tap there does nothing.
    static let secondTap: TimeInterval = 0.8
    /// A tap at `now` on what is there since `shown` was meant for it.
    static func isMeant(_ now: Date = .now, shown: Date) -> Bool { now.timeIntervalSince(shown) > secondTap }

    /// Begins at the last one; without one at 0, and 0 can't be logged: nothing is suggested that nobody ever took.
    init(_ kind: Treatment.Kind, last: Double?, usual: [Double] = []) {
        self.kind = kind
        amount = last.flatMap { Self.possible($0, kind) } ?? 0
        self.usual = usual.compactMap { Self.possible($0, kind) }.reduce(into: []) {
            if !$0.contains($1) { $0.append($1) }
        }
    }

    var canLog: Bool { Self.possible(amount, kind) == amount }

    /// As the form of the iPhone would keep it: a pen's 1.725u is 1.7u here.
    static func possible(_ amount: Double, _ kind: Treatment.Kind) -> Double? {
        if case .value(let a) = TreatmentForm.parse("\(amount)", grams: kind == .carbs) { a } else { nil }
    }

    mutating func take(_ amount: Double) { self.amount = amount }

    /// `steps` of the crown, up or down: 0.5u, carbs 1g by a slow turn and 5g by a quick one.
    mutating func turn(_ steps: Int, isQuick: Bool) {
        move(steps, by: kind != .carbs ? Self.units : isQuick ? Self.grams.quick : Self.grams.slow)
    }
    /// − and +.
    mutating func press(_ steps: Int) { turn(steps, isQuick: true) }

    /// To the next multiple of `size`, so that 1.7u goes on at 2u.
    private mutating func move(_ steps: Int, by size: Double) {
        guard steps != 0 else { return }
        let at = amount / size
        let from = steps > 0 ? (at + 1e-6).rounded(.down) : (at - 1e-6).rounded(.up)
        let new = (from + Double(steps)) * size
        amount = min(max(0, new), kind == .carbs ? TreatmentForm.maxGrams : TreatmentForm.maxUnits)
    }

    // MARK: what is known of the kind

    /// The last one of a kind: the day's entries know it, with what waits on the watch; before them, the iPhone's word.
    static func last(_ kind: WatchLogging.Kind, marks: [GraphMark], now: TimeInterval) -> WatchAct.Entry? {
        let day = marks.filter { $0.k == kind.k.rawValue && $0.t > now - 86_400 && $0.t <= now + 60 }
        if let newest = day.max(by: { $0.t < $1.t }) { return .init(k: kind.k, a: newest.a, t: Int64(newest.t)) }
        // one of today that isn't among them was deleted
        return kind.last.flatMap { TimeInterval($0.t) <= now - 86_400 ? $0 : nil }
    }

    /// What the iPhone wrote longer ago (s) may lack a dose by now, a pen's or one that was logged there: as long as a value of the glucose
    /// has a number.
    static let knows: TimeInterval = 20 * 60
    static func isOld(written: TimeInterval, now: TimeInterval) -> Bool { now - written >= knows }

    /// One of the same kind within a quarter of an hour of `at`, a pen's or one that still waits here too: is it the same dose?
    static func near(_ kind: Treatment.Kind, at: TimeInterval, marks: [GraphMark]) -> GraphMark? {
        marks.filter { $0.k == kind.rawValue && abs($0.t - at) <= 15 * 60 }.min { abs($0.t - at) < abs($1.t - at) }
    }
}

/// When it was, on the watch's form, in minutes before now. Pure.
nonisolated struct WatchWhen: Equatable, Sendable {
    /// Epoch s by the iPhone's clock; nil = as it stands: now, or when the entry was.
    private(set) var at: Int64?
    /// When the entry was that is being changed.
    var entry: Int64?

    static let minutes = (slow: 5, quick: 15)
    static let most = 23 * 60 + 55

    func time(_ now: Int64) -> Int64 { at ?? entry ?? now }
    var isNow: Bool { at == nil && entry == nil }

    /// Up is later, and never later than now.
    mutating func turn(_ steps: Int, isQuick: Bool, now: Int64) {
        guard steps != 0 else { return }
        let size = isQuick ? Self.minutes.quick : Self.minutes.slow
        let ago = Double(max(0, now - time(now))) / 60
        let from = steps > 0 ? (ago / Double(size)).rounded(.up) : (ago / Double(size)).rounded(.down)
        let new = min(max(0, (from - Double(steps)) * Double(size)), Double(max(Self.most, Int(ago.rounded(.up)))))
        at = new == 0 && entry == nil ? nil : now - Int64(new) * 60
    }
}

/// How it stands with what was pressed, for the page after it. Pure.
nonisolated enum WatchAfter: Equatable, Sendable {
    /// The iPhone is being asked.
    case sending
    /// It is on this watch, and goes to the iPhone by itself.
    case kept
    /// `isSent`: another phone keeps the log, and hasn't said that it has it.
    case saved(isSent: Bool, quiet: WatchSaid.Quiet?)
    /// Not saved: a pen's dose could be the same one.
    case asks([WatchAct.PenDose])
    /// Not done.
    case refused(WatchSaid.Refusal)
    /// It isn't in the log any more.
    case gone

    /// The person isn't kept waiting for the iPhone any longer (s).
    static let patience: TimeInterval = 4

    static func of(_ id: String, box: WatchOutbox, said: WatchSaid.Outcome?, isAsking: Bool, since: TimeInterval)
        -> Self
    {
        if let item = box[id] {
            switch item.trouble {
            case .pens(let doses)?: return .asks(doses)
            case .refused(let why)?: return .refused(why)
            case nil: return since < 1 || isAsking && since < patience ? .sending : .kept
            }
        }
        return switch said {
        case .saved(_, let isSent, let quiet)?: .saved(isSent: isSent, quiet: quiet)
        case .done?: .saved(isSent: false, quiet: nil)
        default: .gone
        }
    }

    /// *Undo* and the page itself go by themselves after a while; a question or a trouble stays until it is answered.
    var isOver: Bool {
        switch self {
        case .kept, .saved, .gone: true
        case .sending, .asks, .refused: false
        }
    }
}

/// Carbs that were logged with one tap at a low: *Undo* stands in the buttons' place until they work.
nonisolated struct WatchOneTap: Codable, Equatable, Sendable {
    static let amounts = [15.0, 20]

    var id: String
    var a: Double
    /// Epoch s by the iPhone's clock.
    var at: TimeInterval

    enum Offer: Equatable, Sendable { case none, amounts, undo(WatchOneTap) }

    /// Whether *15g* asks before it logs: with other carbs a short while before, and always under an alert, which comes up by itself. There
    /// a sleeve or a sleeping hand can touch it, and carbs keep lows quiet.
    static func asks(inAlert: Bool, marks: [GraphMark], now: TimeInterval) -> Bool {
        inAlert || WatchForm.near(.carbs, at: now, marks: marks) != nil
    }

    /// `marks`: with what waits here. One that was deleted meanwhile has nothing to undo.
    static func offer(_ last: WatchOneTap?, log: WatchLogging?, isLow: Bool, marks: [GraphMark], now: TimeInterval)
        -> Offer
    {
        guard let log, log.no == nil, log.inOneTap else { return .none }
        if let last, (0..<TimeInterval(log.oneTapMin) * 60).contains(now - last.at),
            marks.contains(where: { $0.id == last.id })
        {
            return .undo(last)
        }
        return isLow ? .amounts : .none
    }
}
