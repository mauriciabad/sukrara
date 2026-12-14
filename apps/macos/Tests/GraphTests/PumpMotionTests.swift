// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The panel's pump motion (docs/54 G7, `CardMotion`): paint only, the two ends drawn by the usual rules and blended.
@Suite struct PumpMotionTests {
    let now: TimeInterval = 1_800_000_000
    var readings: [GraphReading] {
        (0..<36).map { GraphReading(t: now - Double(35 - $0) * 300, v: 124, rate: 0.3) }
    }

    func pump(iob: Double, states: [PumpCard.State] = [], flow: PumpFlow = .flowing) -> PumpCard {
        PumpCard(t: Int64(now) - 60, iob: iob, rate: flow == .flowing ? 0.8 : 0, flow: flow, usual: 0.6, states: states)
    }

    func layout(_ p: PumpCard, _ motion: CardMotion?) -> CardLayout {
        var st = CardSurface.menubarCard.style(GraphConfig(), sensor: nil, pump: p)
        st.motion = motion
        return GlucoseCard.render(
            size: CGSize(width: 332, height: 220), readings: readings, marks: [], now: now, st,
            GraphPalette.of(dark: false), surface: .menubarCard)!.layout
    }

    @Test func theNumberCountsFromTheOneBefore() {
        let p = pump(iob: 2.4)
        let start = layout(p, CardMotion(from: pump(iob: 1.2), t: 0)).first("slot.pump")?.info
        let half = layout(p, CardMotion(from: pump(iob: 1.2), t: 0.5)).first("slot.pump")?.info
        let end = layout(p, CardMotion(from: pump(iob: 1.2), t: 1)).first("slot.pump")?.info
        #expect(start?.contains("1.2") == true, "\(start ?? "-")")
        #expect(half?.contains("1.8") == true, "\(half ?? "-")")
        #expect(end == layout(p, nil).first("slot.pump")?.info)
    }

    /// G7's gap: a slot leaving gives its room back with the motion, so the value grows with it instead of keeping the
    /// narrower room and snapping to full size at the end; the two ends are the still cards'.
    @Test func theValuesRoomMovesWithTheSlots() {
        let t = Int64(now)
        let paused = pump(iob: 2.4, states: [PumpCard.State(.paused, since: t - 600, end: t + 600)], flow: .paused)
        let plain = pump(iob: 2.4)
        func value(_ m: CardMotion?) -> CGFloat { layout(plain, m).first("value.number")?.box?.width ?? 0 }
        let narrow = layout(paused, nil).first("value.number")?.box?.width ?? 0
        let wide = value(nil)
        #expect(narrow < wide)
        #expect(abs(value(CardMotion(from: paused, t: 0)) - narrow) < 0.5)
        let steps = stride(from: 0.0, through: 1.0, by: 0.1).map { value(CardMotion(from: paused, t: $0)) }
        #expect(zip(steps, steps.dropFirst()).allSatisfy { $0 <= $1 + 0.01 }, "\(steps)")
        let half = value(CardMotion(from: paused, t: 0.5))
        #expect(half > narrow + 0.5 && half < wide - 0.5, "\(narrow) \(half) \(wide)")
        #expect(abs(value(CardMotion(from: paused, t: 0.99)) - wide) < (wide - narrow) * 0.05)
        // a slot growing in: the value gives way first, then the slot comes
        let entering = stride(from: 0.0, through: 1.0, by: 0.1).map {
            layout(paused, CardMotion(from: plain, t: $0)).first("value.number")?.box?.width ?? 0
        }
        #expect(abs(entering[0] - wide) < 0.5 && abs(entering[10] - narrow) < 0.5, "\(entering)")
        #expect(entering[5] < (wide + narrow) / 2, "\(entering)")
    }

    /// The slots' layout is the card's own at every moment of the motion: the record never moves (the layout rules
    /// hold), only the paint does; every frame draws.
    @Test func slotsEnterLeaveAndMorphOnTheirOwnLayout() {
        let t = Int64(now)
        let paused = pump(iob: 2.4, states: [PumpCard.State(.paused, since: t - 600, end: t + 600)], flow: .paused)
        let over = pump(iob: 2.4, states: [PumpCard.State(.pauseOver, since: t - 60)], flow: .pauseOver)
        let still = layout(over, nil).all("slot").map(\.info)
        for k in stride(from: 0.0, through: 1.0, by: 0.25) {
            #expect(layout(over, CardMotion(from: paused, t: k)).all("slot").map(\.info) == still)
            // a state entering and leaving
            #expect(!layout(paused, CardMotion(from: pump(iob: 2.4), t: k)).all("slot").isEmpty)
            #expect(!layout(pump(iob: 2.4), CardMotion(from: paused, t: k)).all("slot").isEmpty)
            // the pump card coming and going
            #expect(!layout(paused, CardMotion(from: nil, t: k)).all("slot").isEmpty)
        }
        #expect(
            Slots.key(
                .state(
                    PumpSlots.of(paused, now: t, unit: .mgdl, words: .en)[0],
                    PumpSlots.inks(
                        .paused, GraphPalette.of(dark: false), ground: PumpRgb(GraphPalette.of(dark: false).bg))))
                == Slots.key(
                    .state(
                        PumpSlots.of(over, now: t, unit: .mgdl, words: .en)[0],
                        PumpSlots.inks(
                            .pauseOver, GraphPalette.of(dark: false), ground: PumpRgb(GraphPalette.of(dark: false).bg)))
                ))
    }
}
