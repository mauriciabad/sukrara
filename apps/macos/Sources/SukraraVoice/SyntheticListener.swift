// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation

    /// Made-up words, debug builds only: tests, snapshots and dev runs, which may not open the microphone.
    public final class SyntheticListener: SpeechListener {
        /// Everything heard so far, after each word: cut at the pauses, as the recogniser gives it.
        public var said: [[String]]
        public var microphone: MicrophoneAccess
        public var ready: [String: SpeechReadiness]
        public var error: (any Error)?
        /// Between two words.
        public var pace: Duration
        /// What comes only once it is stopped.
        public var lastWords: [String]?
        public var hearsVoice: Bool? = false
        /// Stopped, it never ends by itself.
        public var hangs = false
        public private(set) var isListening = false
        private var going: AsyncThrowingStream<[String], Error>.Continuation?

        public init(
            _ said: [[String]] = [], microphone: MicrophoneAccess = .allowed, ready: [String: SpeechReadiness] = [:],
            pace: Duration = .milliseconds(1), lastWords: [String]? = nil
        ) {
            self.said = said
            self.microphone = microphone
            self.ready = ready
            self.pace = pace
            self.lastWords = lastWords
        }

        /// `sentence` word by word.
        public convenience init(sentence: String, pace: Duration = .milliseconds(180)) {
            let words = sentence.split(separator: " ")
            self.init(words.indices.map { [words[...$0].joined(separator: " ")] }, pace: pace)
        }

        public func requestMicrophone() async -> Bool {
            if microphone == .notAsked { microphone = .allowed }
            return microphone == .allowed
        }

        public func readiness(_ language: String) async -> SpeechReadiness { ready[language] ?? .ready }

        public func download(_ language: String, progress: @escaping @MainActor (Double) -> Void) async throws {
            if let error { throw error }
            for step in 1...4 {
                progress(Double(step) / 4)
                try await Task.sleep(for: pace)
            }
            ready[language] = .ready
        }

        public func listen(
            _ language: String, began: @escaping @MainActor () -> Void
        ) -> AsyncThrowingStream<[String], Error> {
            let (stream, going) = AsyncThrowingStream.makeStream(of: [String].self)
            self.going = going
            isListening = true
            began()
            Task {
                for parts in said where isListening {
                    try? await Task.sleep(for: pace)
                    going.yield(parts)
                }
                if let error { going.finish(throwing: error) }
            }
            return stream
        }

        /// Everything heard so far, said now: a test that goes word by word.
        public func hear(_ parts: [String]) { going?.yield(parts) }

        /// The last words of one that hangs come after all.
        public func unhang() {
            if let lastWords { going?.yield(lastWords) }
            going?.finish()
        }

        public nonisolated func close(then done: @escaping @Sendable () -> Void) {
            Task { @MainActor in
                isListening = false
                going?.finish(throwing: SpeechError.interrupted)
            }
            done()
        }

        public func stop() {
            guard isListening else { return }
            isListening = false
            if let lastWords { going?.yield(lastWords) }
            if !hangs { going?.finish() }
        }
    }
#endif
