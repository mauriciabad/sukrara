import AVFoundation
import Foundation
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Speech

@main struct M {
    static func main() async throws {
        let loc = Locale(identifier: CommandLine.arguments[1])
        for p in CommandLine.arguments.dropFirst(2) {
            let t = DictationTranscriber(locale: loc, preset: .shortDictation)
            let a = SpeechAnalyzer(modules: [t])
            let f = try AVAudioFile(forReading: URL(fileURLWithPath: p))
            let col = Task {
                var s = ""; for try await r in t.results { s = String(r.text.characters) }; return s
            }
            let t0 = Date()
            if let last = try await a.analyzeSequence(from: f) {
                try await a.finalizeAndFinish(through: last)
            } else {
                await a.cancelAndFinishNow()
            }
            let s = try await col.value
            print("\((p as NSString).lastPathComponent)\t\(s)\t\(String(format:"%.2f", Date().timeIntervalSince(t0)))")
        }
    }
}
