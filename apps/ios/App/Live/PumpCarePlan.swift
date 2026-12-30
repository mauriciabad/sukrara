// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What Sukrara remembers of the pump it reminds of (`live/pump-care-memory.json`), epoch seconds, 0 = none (Android `SetCareMemory`).
nonisolated struct PumpCareMemory: Codable, Equatable, Sendable {
    /// The set the reminders are planned for.
    var siteStart: Int64 = 0
    var lifeDays = 0
    var isPod = false
    var name: String?
    /// How long the set lasts isn't known any more: the person was told so, once.
    var toldNoDays = false
    /// The reminders given to iOS, which tells them whether Sukrara runs or not.
    var planned: [Int64] = []
    /// When one was told last.
    var reminded: Int64 = 0
    var snooze: Int64 = 0
    /// The new reservoir asked about, and the one answered.
    var refillAsked: Int64 = 0
    var refillAnswered: Int64 = 0
    /// The insulin left as last said, and when it last rose by a reservoir's worth.
    var units: Double?
    var unitsT: Int64 = 0
    var jump: Int64 = 0
    var clock = ClockAsked()
    /// *Where should your alerts ring?* was closed on home for this pump (a `PumpSystem`).
    var ringsTipClosed: String?

    /// The new reservoir still worth asking about at `now`: the page asks the same.
    func pendingRefill(at now: Int64) -> Int64? {
        guard refillAsked > refillAnswered, now - refillAsked < PumpSets.askWithinS,
            siteStart == 0 || siteStart < refillAsked - PumpSets.withRefillS
        else { return nil }
        return refillAsked
    }
}

/// What is told outside of the pump a person wears, whole; what isn't in it any more goes.
nonisolated struct PumpTelling: Equatable, Sendable {
    struct Reminder: Equatable, Sendable {
        var at: Int64
        /// Whole days the set has left then: 0 = due that day, below 0 late.
        var left: Int
    }

    var reminders: [Reminder] = []
    /// The set they are about: when it went in, whether it is a pod, and its name.
    var start: Int64 = 0
    var isPod = false
    var name: String?
    /// *Choose your infusion set*: how long this one lasts isn't known, so nothing reminds.
    var asksForSet = false
    var refill: Refill?
    /// How far the pump's clock is behind this iPhone's (s; below 0: ahead).
    var clockApartS: Int64?
    /// The two clocks it is about.
    var clockPair = ""

    struct Refill: Equatable, Sendable {
        var at: Int64
        /// What the first button says.
        var first: RefillFirst
    }
}

/// What the notifications about a pump do now.
nonisolated enum PumpToTell: Equatable, Sendable {
    /// Nobody can say yet: they stay as they are.
    case unchanged
    /// This iPhone reminds of no pump: all of them go.
    case nothing
    case these(PumpTelling)
}

/// One look at the pump a person wears: what was remembered and what is known now give what to tell (Android
/// `SetCareNotifier`). iOS tells the reminders itself, so they are planned ahead instead of each being shown in its minute.
nonisolated struct PumpCarePlan {
    /// The set worn: nobody said yet in this run, none, or this one.
    enum Worn: Equatable, Sendable {
        case unknown, none
        case on(PumpPart)
    }

    struct Known: Equatable, Sendable {
        var worn = Worn.unknown
        var name: String?
        /// When the pump last reported a new reservoir.
        var refill: Int64?
        var units: Double?
        var unitsT: Int64?
        var clock: PumpClock?
    }

    /// iOS keeps 64 notifications to come for the whole app: the next ones are given with the next look.
    static let most = 6
    /// Looked at so many days ahead: the daily ones have no end.
    private static let days: Int64 = 8

    @MainActor static func step(
        _ before: PumpCareMemory, _ known: Known, _ kept: KeptPumpCare, night: Night, zone: TimeZone,
        now: Int64,
        rules: any PumpCareRules
    ) -> (PumpCareMemory, PumpTelling) {
        var mem = before
        var telling = PumpTelling()

        // what iOS has told by now
        mem.reminded = max(
            mem.reminded > now ? 0 : mem.reminded, mem.planned.filter { $0 <= now }.max() ?? 0)
        if mem.snooze <= now { mem.snooze = 0 }

        if let units = known.units, let t = known.unitsT, t > mem.unitsT {
            if PumpSets.jumped(before: mem.units, after: units) { mem.jump = t }
            (mem.units, mem.unitsT) = (units, t)
        }

        switch known.worn {
        // the pump's data is late at a start: the set's plan goes on
        case .unknown: break
        case .none: (mem.siteStart, mem.lifeDays, mem.snooze) = (0, 0, 0)
        case .on(let worn):
            if let life = worn.lifeDays, life > 0 {
                (mem.isPod, mem.name) = (worn.look == .pod, known.name)
                if mem.siteStart == 0 || abs(worn.start - mem.siteStart) > PumpSets.sameChangeS {
                    (mem.reminded, mem.snooze) = (0, 0)
                } else if life != mem.lifeDays {
                    mem.snooze = 0
                }
                (mem.siteStart, mem.lifeDays, mem.toldNoDays) = (worn.start, life, false)
            } else {
                // the reminders she counted on stop, so it is said once
                if mem.siteStart > 0, kept.reminders.on { mem.toldNoDays = true }
                (mem.siteStart, mem.lifeDays, mem.snooze) = (0, 0, 0)
                telling.asksForSet = mem.toldNoDays && kept.reminders.on
            }
        }

        if mem.siteStart > 0, kept.reminders.on {
            var at = Set<Int64>()
            for day in 0..<days {
                at.formUnion(
                    rules.slots(
                        start: mem.siteStart, lifeDays: mem.lifeDays, kept.reminders, dayStartMin: night.to,
                        zone: zone,
                        now: now + day * 86_400, reminded: mem.reminded))
            }
            // one that comes before the snooze is over says it already
            if mem.snooze > 0, !at.contains(where: { $0 > now && $0 <= mem.snooze }) {
                at.insert(mem.snooze)
            }
            telling.reminders = at.filter { $0 > now }.sorted().prefix(most).map {
                .init(
                    at: $0,
                    left: PumpDays.left(
                        start: mem.siteStart, lifeDays: mem.lifeDays, now: $0, dayStartMin: night.to, zone: zone
                    ))
            }
        }
        mem.planned = telling.reminders.map(\.at)
        telling.start = mem.siteStart
        (telling.isPod, telling.name) = (mem.isPod, mem.name)

        // one told again within the hour is the one already asked about
        let refill = [known.refill, mem.jump > 0 ? mem.jump : nil].compactMap(\.self).max()
        if let refill, mem.refillAsked == 0 || abs(refill - mem.refillAsked) > PumpSets.withRefillS,
            PumpSets.refillAsk(
                now: now, refill: refill, site: mem.siteStart > 0 ? mem.siteStart : nil,
                asked: mem.refillAsked > 0 ? mem.refillAsked : nil)
        {
            mem.refillAsked = refill
        }
        if let asked = mem.pendingRefill(at: now) {
            let isSet = mem.siteStart > 0
            let left = PumpDays.left(
                start: mem.siteStart, lifeDays: mem.lifeDays, now: now, dayStartMin: night.to, zone: zone)
            telling.refill = .init(
                at: asked,
                first: PumpSets.first(typeDays: isSet ? mem.lifeDays : nil, left: isSet ? left : nil))
        }

        mem.clock = rules.clock(
            known.clock, mem.clock,
            phoneOffsetS: Int64(zone.secondsFromGMT(for: Date(timeIntervalSince1970: TimeInterval(now)))),
            now: now,
            on: kept.clockPrompt, apartS: Int64(kept.clockApartMin) * 60)
        if !mem.clock.asked.isEmpty, mem.clock.apartS != 0 {
            (telling.clockApartS, telling.clockPair) = (mem.clock.apartS, mem.clock.asked)
        }
        return (mem, telling)
    }
}
