// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(Speech) && !os(watchOS)
    @preconcurrency import AVFoundation
    import Speech
    import SukraraCore
    import Synchronization

    /// Apple's recognisers that only work on the device: "SpeechAnalyzer transcriber modules don't send audio data of the
    /// user's voice to Apple's servers" (developer.apple.com, *Asking Permission to Use Speech Recognition*), so the
    /// microphone is the only permission. Nothing said is kept. Needs `NSMicrophoneUsageDescription` and, on the Mac, the `device.audio-input` entitlement.
    @available(macOS 26, iOS 26, *)
    public final class AppleListener: SpeechListener {
        public enum Source: Sendable {
            case microphone
            /// A sound file instead: tests and debug runs, where nothing may listen to the room.
            case file(URL)
        }

        private let source: Source
        private let open = Mutex<MicrophoneOpening?>(nil)
        private let loudness = Loudness()

        // a file has no more to say than what is in it
        public var hearsVoice: Bool? { if case .file = source { false } else { loudness.hearsVoice() } }

        public init(_ source: Source = .microphone) { self.source = source }

        public var microphone: MicrophoneAccess {
            guard case .microphone = source else { return .allowed }
            return switch AVCaptureDevice.authorizationStatus(for: .audio) {
            case .notDetermined: .notAsked
            case .authorized: .allowed
            default: .denied
            }
        }

        public func requestMicrophone() async -> Bool { await AVCaptureDevice.requestAccess(for: .audio) }

        public func readiness(_ language: String) async -> SpeechReadiness {
            guard let recogniser = await Recogniser.of(language) else { return .unavailable }
            // `status` alone says *supported* for a model that is here, until an app has asked for it
            let request = try? await AssetInventory.assetInstallationRequest(supporting: [recogniser.module])
            guard request == nil else { return .needsDownload }
            return await AssetInventory.status(forModules: [recogniser.module]) == .installed ? .ready : .needsDownload
        }

        public func download(_ language: String, progress: @escaping @MainActor (Double) -> Void) async throws {
            guard let recogniser = await Recogniser.of(language),
                let request = try await AssetInventory.assetInstallationRequest(supporting: [recogniser.module])
            else { return }
            let watch = Task { @MainActor in
                while !Task.isCancelled {
                    progress(request.progress.fractionCompleted)
                    try await Task.sleep(for: .milliseconds(250))
                }
            }
            defer { watch.cancel() }
            let going = request.progress
            try await withTaskCancellationHandler {
                try await request.downloadAndInstall()
            } onCancel: {
                going.cancel()
            }
        }

        public func listen(
            _ language: String, began: @escaping @MainActor () -> Void
        ) -> AsyncThrowingStream<[String], Error> {
            let (input, feed) = AsyncStream.makeStream(of: AnalyzerInput.self)
            let source = source
            loudness.begin()
            let microphone = Microphone(feed, loudness)
            let opening = MicrophoneOpening(microphone) { feed.finish() }
            microphone.lost = { [weak opening] in opening?.close(interrupted: $0) }
            if case .microphone = source { open.withLock { $0 = opening } }
            return AsyncThrowingStream { said in
                let work = Task {
                    defer { opening.close() }
                    guard let recogniser = await Recogniser.of(language) else {
                        said.finish(throwing: SpeechError.notReady)
                        return
                    }
                    let analyzer = SpeechAnalyzer(
                        modules: [recogniser.module],
                        options: .init(priority: .userInitiated, modelRetention: .lingering))
                    let hearing = Task { try await recogniser.pass(to: said) }
                    do {
                        switch source {
                        case .microphone:
                            let format = await SpeechAnalyzer.bestAvailableAudioFormat(
                                compatibleWith: [recogniser.module])
                            guard let format else { throw SpeechError.notReady }
                            try await analyzer.prepareToAnalyze(in: format)
                            microphone.format = format
                            try await opening.start()
                            if !opening.isClosed { began() }
                            _ = try await analyzer.analyzeSequence(input)
                        case .file(let url):
                            began()
                            _ = try await analyzer.analyzeSequence(from: AVAudioFile(forReading: url))
                        }
                        try await analyzer.finalizeAndFinishThroughEndOfInput()
                        try await hearing.value
                        said.finish(throwing: opening.wasInterrupted ? SpeechError.interrupted : nil)
                    } catch {
                        hearing.cancel()
                        // stopped before the microphone was open: nothing was said
                        said.finish(throwing: error is CancellationError ? nil : error)
                        await analyzer.cancelAndFinishNow()
                    }
                }
                said.onTermination = { _ in
                    opening.close()
                    work.cancel()
                }
            }
        }

        public func stop() { taken()?.close() }

        public nonisolated func close(then done: @escaping @Sendable () -> Void) {
            if let opening = taken() {
                opening.close(interrupted: true, then: done)
            } else {
                MicrophoneOpening.queue.async(execute: done)
            }
        }

        private nonisolated func taken() -> MicrophoneOpening? {
            open.withLock { open in
                defer { open = nil }
                return open
            }
        }
    }

    /// Apple has two. The newer one hears Spanish far better (88 sentences by a synthetic voice: 59 read right against 48,
    /// and in noise no wrong amount against 6) but knows no Catalan; the other is the one behind the Mac's own dictation.
    @available(macOS 26, iOS 26, *)
    private nonisolated enum Recogniser: Sendable {
        case speech(SpeechTranscriber)
        case dictation(DictationTranscriber)

        static func of(_ language: String) async -> Recogniser? {
            let locale = SpokenLanguage.locale(language)
            if SpeechTranscriber.isAvailable, let known = await SpeechTranscriber.supportedLocale(equivalentTo: locale)
            {
                return .speech(SpeechTranscriber(locale: known, preset: .progressiveTranscription))
            }
            return await DictationTranscriber.supportedLocale(equivalentTo: locale)
                .map { .dictation(DictationTranscriber(locale: $0, preset: .progressiveShortDictation)) }
        }

        var module: any SpeechModule {
            switch self {
            case .speech(let transcriber): transcriber
            case .dictation(let transcriber): transcriber
            }
        }

        func pass(to said: AsyncThrowingStream<[String], Error>.Continuation) async throws {
            var parts: [String] = []
            func heard(_ text: AttributedString, final: Bool, catalan: Bool = false) {
                var text = String(text.characters).trimmingCharacters(in: .whitespacesAndNewlines)
                if catalan { text = SpokenLanguage.catalanAsSaid(text) }
                said.yield((parts + [text]).filter { !$0.isEmpty })
                if final { parts.append(text) }
            }
            switch self {
            case .speech(let transcriber):
                for try await result in transcriber.results { heard(result.text, final: result.isFinal) }
            case .dictation(let transcriber):
                let catalan = transcriber.selectedLocales.first?.language.languageCode == .catalan
                for try await result in transcriber.results {
                    heard(result.text, final: result.isFinal, catalan: catalan)
                }
            }
        }
    }
#endif
