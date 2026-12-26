// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import SukraraVoice
import Testing

@testable import SukraraApp

/// A microphone that is open closes for whatever sounds (#200): no real notification and no sound here.
@Suite struct SoundingCenterTests {
    private let clock = FakeClock()
    private let center = FakeCenter()

    private func dictation(_ listener: SyntheticListener) -> TreatmentDictation {
        TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "en_US"),
            // no end by itself: on a busy machine every test waits for minutes
            patience: .init(first: .seconds(3600), last: .seconds(3600), most: .seconds(3600)))
    }

    private func notifier(_ sounded: @escaping () -> Void) -> Notifier {
        Notifier(
            center: SoundingCenter(center, sounded: sounded), sounds: nil, text: AlertText(language: .en), clock: clock,
            settings: { _ in AlertSettings() })
    }

    private func low() throws -> AlertPayload {
        let at = Int(clock.now.timeIntervalSince1970)
        return try AlertPayload.decode(
            #"{"v":5,"type":"alert","k":"low","state":"fire","id":"w1","at":\#(at),"t":\#(at),"sgv":60,"r":-0.5,"th":70,"n":1}"#
        )
    }

    /// The wearer's low on a follower's Mac, which its own rules know nothing of. What was understood stays; shown again without
    /// sound it closes nothing.
    @Test func theWearersLowEndsTheListening() async throws {
        let listener = SyntheticListener([["4 de rápida"]]), voice = dictation(listener)
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(),
            notifier: notifier { voice.interrupt() }, wake: RecordingWake())
        alerts.setMirroring(true)
        func speaks() async throws {
            voice.start(SaidForm())
            for _ in 0..<2000 where voice.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(1)) }
            try #require(voice.state == .listening && voice.form?.fields.rapid == "4")
        }
        try await speaks()
        alerts.wearerAlert(try low())
        #expect(center.added.count == 1 && center.added.first?.content.sound != nil)
        #expect(voice.state == .off && voice.problem == .interrupted && voice.form?.fields.rapid == "4")
        try await Task.sleep(for: .milliseconds(20))
        #expect(!listener.isListening)
        // it can be pressed again with the alert up
        try await speaks()
        alerts.perform(.reshow(.low))
        #expect(center.added.count == 2 && center.added.last?.content.sound == nil && voice.state == .listening)
        voice.cancel()
    }

    /// Everything that is posted with a sound says so, once, after it was posted; nothing else does.
    @Test func whatSounds() {
        var sounded: [Int] = []
        let notifier = notifier { sounded.append(center.added.count) }
        let reading = GlucoseSample(at: clock.now, mgdl: 62, rate: -1)
        let f = AlertFiring(id: "a", kind: .low, at: clock.now, reading: reading, threshold: 70, n: 1, treated: 0)
        let empty = PumpAlarm(kind: .insulinLow, t: Int64(clock.now.timeIntervalSince1970))
        for sound in [true, false] {
            notifier.post(f, sound: sound, category: "c", escalated: false)
            notifier.postPump(.insulinLow, cause: empty, sound: sound)
            notifier.postSensorEnded(sure: true, sound: sound)
            notifier.postHighCheck(sound: sound)
        }
        notifier.postMuted(.low, until: clock.now)
        notifier.postTest(.low)
        #expect(center.added.count == 10)
        #expect(sounded == [1, 2, 3, 4, 10])
    }
}
