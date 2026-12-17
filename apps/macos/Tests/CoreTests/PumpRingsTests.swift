// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraCore

/// SPEC §2 "Alert sources", *About one pump* and *Only while that pump is heard*: Android's `PumpRingsTest` has the same cases.
@Suite struct PumpRingsTests {
    private let now: Int64 = 1_800_000_000

    private func read(_ id: String?, age: Int64? = 60) -> PumpState {
        var s = PumpState()
        s.source = id.map {
            PumpSourceInfo(
                id: $0, model: nil, algorithm: .unknown,
                caps: PumpCaps(
                    liveRate: false, separatesAutoBoluses: false, sendsIob: true, sendsMinus: false, sendsMax: false,
                    liveBolus: false), rank: .online, everyS: 300, delayS: 0)
        }
        s.status = age.map { PumpStatus(t: now - $0) }
        return s
    }

    private func holds(_ answeredFor: String, _ pump: PumpSystem?, _ read: PumpState) -> Bool {
        PumpRings.holds(answeredFor: answeredFor, pump: pump, read: read, now: now)
    }

    @Test func theAnswerHoldsForItsPumpWhileItsDataComes() {
        #expect(holds("miniMed", .miniMed, read("minimed")))
        #expect(holds("nightscout", .nightscout, read("nightscout:0000000a")))
    }

    @Test func anotherPumpNoneOrAnAnswerThatNamesNoneNeverKeepsSukraraQuiet() {
        #expect(!holds("miniMed", .nightscout, read("nightscout:0000000a")))
        #expect(!holds("miniMed", .other, read(nil, age: nil)))
        #expect(!holds("miniMed", nil, read("minimed")))
        #expect(!holds("", .miniMed, read("minimed")))  // 0.22's
        #expect(!holds("", nil, read(nil, age: nil)))
    }

    @Test func aPumpWhoseDataStoppedMayNotRingEither() {
        #expect(!holds("miniMed", .miniMed, read("minimed", age: 3 * 3600)))
        #expect(!holds("miniMed", .miniMed, read("minimed", age: nil)))
        #expect(!holds("miniMed", .miniMed, read("nightscout:0000000a")))
    }

    @Test func oneSukraraCantReadHasNoDataToStop() {
        for p in [PumpSystem.tandem, .tandemMobi, .other] { #expect(holds(p.rawValue, p, read(nil, age: nil))) }
    }
}
