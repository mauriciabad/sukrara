// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// not on a simulator: it would open its computer's microphone and ring aloud there
#if DEBUG && !targetEnvironment(simulator)
    import SukraraAlerts
    import SukraraCore
    import SukraraVoice
    import SwiftUI

    /// The check on a real iPhone that dictating waits for (docs/QA.md Q41): the form with the real microphone over example data, and test
    /// alerts by the way a real one goes, one after the other. It counts down and says when to tap the microphone. Under `-page voiceAlarm`
    /// and `-page voiceNotification`.
    struct VoiceCheck: View {
        let isAlarm: Bool
        @Environment(AppModel.self) private var model
        @State private var round = 0
        @State private var rings = Date.now

        private static let rounds = [
            "Don't touch the microphone: this is how it has to sound",
            "Tap the microphone at 8 and speak on",
            "Tap the microphone at 1",
            "Tap the microphone at 0",
            "Tap the microphone at 8, and again at 1",
        ]

        var body: some View {
            VStack(spacing: 4) {
                if round < Self.rounds.count {
                    Text(verbatim: "\(round + 1) of \(Self.rounds.count) · \(isAlarm ? "alarm" : "notification")")
                        .font(.subheadline)
                    Text(timerInterval: Date.now...max(rings, .now), countsDown: true).font(.largeTitle)
                        .monospacedDigit()
                    Text(verbatim: Self.rounds[round]).font(.headline).multilineTextAlignment(.center)
                } else {
                    Text(verbatim: "Done").font(.headline)
                }
                TreatmentEditor(job: .add(focus: nil))
                    .environment(\.makesVoice) { PhoneVoice($0, listener: AppleListener()) }
            }
            .task {
                let home = URL.temporaryDirectory.appending(path: "voice-check", directoryHint: .isDirectory)
                _ = PhoneAlerts.shared.start(
                    paths: SukraraPaths(home: home), clock: PhoneClock(), unit: { .mgdl },
                    settings: { _ in AlertSettings() })
                await ThisPhone().askToAlert(bluetooth: false)
                await PhoneAlerts.shared.permissionsMayHaveChanged()
                for next in Self.rounds.indices {
                    round = next
                    rings = .now.addingTimeInterval(16)
                    // as a real one: iOS hears of an alarm 2 s before it rings, and of a notification when it is to sound
                    let ahead = isAlarm ? 2 : 0.1
                    try? await Task.sleep(for: .seconds(16 - ahead))
                    await PhoneAlerts.shared.tryAlert(
                        isAlarm ? .veryLow : .low, isAlarm: isAlarm, by: AlertSettings(), in: ahead)
                    // to listen, and to stop the alarm
                    try? await Task.sleep(for: .seconds(10))
                    PhoneAlerts.shared.stopTryingAlert()
                    guard !Task.isCancelled else { return }
                }
                round = Self.rounds.count
            }
        }
    }
#endif
