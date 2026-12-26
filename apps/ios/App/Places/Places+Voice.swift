// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraVoice
import SwiftUI

/// Saying a treatment, in *Add Treatment*: no page or row of its own.
enum VoicePlaces: Places {
    #if DEBUG
        /// The states of the form's microphone, with made-up words: no picture opens one. On an iPhone also the check
        /// of docs/QA.md Q41, which does.
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            var all: [String: AnyView] = [
                // a tap listens to the made-up sentence
                "voice": picture { _ in },
                "voiceListening": picture { $0.show(.listening, saying: ["Registra 18 de insulina lenta"]) },
                "voiceFilled": picture { $0.show(saying: ["Registra 18 de insulina lenta y 4 de rápida"]) },
                "voiceTime": picture { $0.show(saying: ["6 de rápida hace 25 minutos"]) },
                "voiceUnclear": picture { $0.show(saying: ["4 de rápida y 18 de Tokio"]) },
                "voiceNothing": picture { $0.show(problem: .nothingHeard) },
                "voiceDenied": picture { $0.show(problem: .microphoneDenied) },
                "voiceDownload": picture { $0.show(problem: .needsDownload) },
                "voiceDownloading": picture { $0.show(.downloading(0.4)) },
                "voiceDownloaded": picture { $0.show(problem: .downloaded) },
                "voiceInterrupted": picture { $0.show(saying: ["18 de lenta y"], problem: .interrupted) },
                "voiceCheck": picture(then: { $0.showCheck() }) { $0.show(saying: ["18 de lenta y 4 de rápida"]) },
                "voiceAlert": picture(then: { $0.alarms([.init(rings: true, at: nil)]) }) { _ in },
            ]
            #if !targetEnvironment(simulator)
                all["voiceAlarm"] = AnyView(VoiceCheck(isAlarm: true))
                all["voiceNotification"] = AnyView(VoiceCheck(isAlarm: false))
            #endif
            return all
        }

        private static func picture(
            then: @escaping (PhoneVoice) -> Void = { _ in }, _ show: @escaping (TreatmentDictation) -> Void
        ) -> AnyView {
            AnyView(
                HomeView(job: .add(focus: nil)).environment(\.makesVoice) { model in
                    let sentence = SyntheticListener(sentence: "Registra 18 de insulina lenta y 4 de rápida")
                    let voice = PhoneVoice(model, listener: sentence)
                    show(voice.dictation)
                    then(voice)
                    return voice
                })
        }
    #endif
}
