// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// A number out of all sense, from whatever source, never ends Sukrara: its own words and its hub with the largest a source
/// lets through (what each source refuses and what the card draws is the shared code's: the Mac's tests of the same name).
@Suite(.serialized) struct OddNumbersTests {
    static let amounts = OddNumbers.numbers.map(\.doubleValue) + [0.001, 160]

    @Test func inWhatIsLogged() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .theirs, kind: .nightscout, pairing: .paired), "site")
        await world.reading(120)
        let now = Int64(world.clock.now.timeIntervalSince1970)
        for (i, a) in Self.amounts.enumerated() {
            for kind in [Treatment.Kind.rapid, .long, .carbs, .site] {
                for t in [now - 60, 0, 999_999_999_999] {
                    OddNumbers.running("iPhone, \(kind) of \(a) at \(t)")
                    let entry = Treatment(id: "\(i)\(kind)", k: kind, a: a, t: t, u: now * 1000, o: .phone)
                    await world.tell(.treatments(LogFacts(entries: [entry])))
                    #expect(!Words.treatment(entry).isEmpty)
                    #expect(!Words.timeAndAge(t, now: world.clock.now).isEmpty)
                    #expect(!Words.spokenTimeAndAge(t, now: world.clock.now).isEmpty)
                    _ = TreatmentForm.Fields(entry, locale: Locale(identifier: "es"))
                    let card = CardData.of(
                        readings: [GraphReading(t: TimeInterval(now - 60), v: 120)], treatments: [entry], sensor: nil,
                        alerts: CardAlerts(), why: WhyFacts(), pump: PumpState(), now: world.clock.now)
                    #expect(
                        !GlucoseCard.accessibilityLabel(
                            card, unit: .mgdl, surface: .widgetCombined, config: GraphConfig(), words: .en
                        ).isEmpty)
                }
            }
        }
        #expect(world.seen.log.entries.count == 1)
    }

    @Test func inReadingsAndTheSensor() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .theirs, kind: .nightscout, pairing: .paired), "site")
        let now = world.clock.now.timeIntervalSince1970
        // the largest second a source lets through (`AnswerNumber`, in ms)
        for t in [-999_999_999_999, 0, 999_999_999_999, now] {
            OddNumbers.running("iPhone, a sensor of \(t)")
            await world.tell(.sensor(SensorInfo(start: t, end: t + 1_209_600, warmupEnd: t + 3600)))
            for rate in Self.amounts {
                OddNumbers.running("iPhone, a rate of \(rate) at \(t)")
                await world.tell([
                    .answered(world.clock.now),
                    .readings([Reading(t: Date(timeIntervalSince1970: t), mgdl: 120, sensorRate: rate)]),
                ])
            }
            await world.pass(minutes: 10)
        }
        #expect(world.seen.isReady)
    }
}
