// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore
@testable import SukraraGraph

/// Each place of the card that writes a pump's number as a whole one, given a number no pump has: it writes the largest there
/// is. A place of its own each: one that ends the app would hide the ones after it.
@Suite(.serialized) struct WrittenNumbersTests {
    let now: Int64 = 1_792_000_000
    let absurd = [1e300, -1e300, .infinity, .nan]

    func part(_ p: (Double) -> PumpCard.Part) {
        for x in absurd { _ = PumpBadges.items([p(x)], words: .en) }
    }

    @Test func theBadgeOfInsulinLeft() { part { .init(kind: .insulin, units: $0) } }
    @Test func theBadgeOfMoreThanItSays() { part { .init(kind: .insulin, atLeast: $0) } }
    @Test func theBadgeOfTheBattery() { part { .init(kind: .battery, pct: $0) } }

    @Test func insulinLeftAsSaid() {
        for x in absurd { _ = PartWords.en.insulin(.init(kind: .insulin, units: x), .en) }
    }
    @Test func moreThanItSaysAsSaid() {
        for x in absurd { _ = PartWords.en.insulin(.init(kind: .insulin, atLeast: x), .en) }
    }
    @Test func theBatteryAsSaid() {
        for x in absurd { _ = PartWords.en.battery(.init(kind: .battery, pct: x), .en) }
    }

    func card(percent: Double? = nil, states: [PumpCard.State] = []) -> PumpCard {
        PumpCard(
            t: now - 60, iob: 2.4, rate: 0.8, usual: 0.6,
            bolus: percent.map { .init(delivered: 1, programmed: 2, percent: $0) }, states: states)
    }

    @Test func aBolusSlotsShare() {
        for x in absurd {
            _ = PumpSlots.of(card(percent: x, states: [.init(.bolus)]), now: now, unit: .mgdl, words: .en)
        }
    }
    @Test func aModesTarget() {
        for x in absurd {
            for unit in [GlucoseUnit.mgdl, .mmol] {
                let states: [PumpCard.State] = [.init(.less, target: x), .init(.more, percent: x)]
                _ = PumpSlots.of(card(states: states), now: now, unit: unit, words: .en)
            }
        }
    }
    func face(_ p: PumpCard) -> PumpFace? {
        PumpFace.of(p, kind: .drop, now: now, full: 2, shown: [], words: .en)
    }

    @Test func theShapesShare() { for x in absurd { _ = face(card(percent: x)) } }
    @Test func theShapesShareAsSaid() throws {
        let face = try #require(face(card(percent: 40)))
        for x in absurd { _ = A11y.pumpShape(face, card(percent: x), now: now, words: .en) }
    }
    @Test func theFloorsPercent() {
        for x in absurd {
            let status = PumpStatus(t: now, algorithm: .pump)
            _ = PumpFloor.segments(
                status, slots: [], intervals: [],
                modes: [PumpMode(id: "m", kind: .manual, percent: x, start: now - 3600)], iob: [], now: now)
        }
    }
}
