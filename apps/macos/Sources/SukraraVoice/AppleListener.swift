// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(Speech) && !os(watchOS)
    @preconcurrency import AVFoundation
    import Speech
    import SukraraCore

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
        private var capture: MicrophoneCapture?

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
            let capture = MicrophoneCapture(feed)
            if case .microphone = source { self.capture = capture }
            return AsyncThrowingStream { said in
                let work = Task {
                    defer { capture.stop() }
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
                            try await capture.start(as: format)
                            began()
                            _ = try await analyzer.analyzeSequence(input)
                        case .file(let url):
                            began()
                            _ = try await analyzer.analyzeSequence(from: AVAudioFile(forReading: url))
                        }
                        try await analyzer.finalizeAndFinishThroughEndOfInput()
                        try await hearing.value
                        said.finish()
                    } catch {
                        hearing.cancel()
                        said.finish(throwing: error)
                        await analyzer.cancelAndFinishNow()
                    }
                }
                said.onTermination = { _ in
                    capture.stop()
                    work.cancel()
                }
            }
        }

        public func stop() {
            capture?.stop()
            capture = nil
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
            func heard(_ text: AttributedString, final: Bool) {
                let text = String(text.characters).trimmingCharacters(in: .whitespacesAndNewlines)
                said.yield((parts + [text]).filter { !$0.isEmpty })
                if final { parts.append(text) }
            }
            switch self {
            case .speech(let transcriber):
                for try await result in transcriber.results { heard(result.text, final: result.isFinal) }
            case .dictation(let transcriber):
                for try await result in transcriber.results { heard(result.text, final: result.isFinal) }
            }
        }
    }

    /// The microphone's sound as the recogniser takes it, from `start` to `stop`, on a queue of its own. A microphone that
    /// goes away (earphones taken out) ends it as `stop` does.
    @available(macOS 26, iOS 26, *)
    private nonisolated final class MicrophoneCapture: NSObject, AVCaptureAudioDataOutputSampleBufferDelegate,
        @unchecked Sendable
    {
        private let queue = DispatchQueue(label: "app.mauri.sukrara.microphone", qos: .userInitiated)
        private let feed: AsyncStream<AnalyzerInput>.Continuation
        // only on `queue`
        private var session: AVCaptureSession?
        private var format: AVAudioFormat?
        private var converter: AVAudioConverter?
        private var stopped = false
        private var gone: (any NSObjectProtocol)?

        init(_ feed: AsyncStream<AnalyzerInput>.Continuation) { self.feed = feed }

        func start(as format: AVAudioFormat) async throws {
            try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
                queue.async { done.resume(with: Result { try self.open(format) }) }
            }
        }

        func stop() {
            queue.async {
                self.stopped = true
                self.session?.stopRunning()
                self.session = nil
                self.gone.map(NotificationCenter.default.removeObserver)
                self.gone = nil
                self.feed.finish()
            }
        }

        private func open(_ format: AVAudioFormat) throws {
            guard !stopped else { return }
            guard let device = AVCaptureDevice.default(for: .audio) else { throw SpeechError.noMicrophone }
            let session = AVCaptureSession()
            let input = try AVCaptureDeviceInput(device: device), output = AVCaptureAudioDataOutput()
            guard session.canAddInput(input), session.canAddOutput(output) else { throw SpeechError.noMicrophone }
            session.addInput(input)
            session.addOutput(output)
            output.setSampleBufferDelegate(self, queue: queue)
            self.format = format
            self.session = session
            gone = NotificationCenter.default.addObserver(
                forName: AVCaptureDevice.wasDisconnectedNotification, object: device, queue: nil
            ) { [weak self] _ in self?.stop() }
            session.startRunning()
        }

        func captureOutput(_: AVCaptureOutput, didOutput sample: CMSampleBuffer, from _: AVCaptureConnection) {
            guard !stopped, let format, let sound = Self.sound(sample) else { return }
            if converter?.inputFormat != sound.format { converter = AVAudioConverter(from: sound.format, to: format) }
            guard let converter else { return }
            let frames = Double(sound.frameLength) * format.sampleRate / sound.format.sampleRate
            guard
                let out = AVAudioPCMBuffer(
                    pcmFormat: format, frameCapacity: AVAudioFrameCount(frames.rounded(.up)) + 16)
            else { return }
            nonisolated(unsafe) var given = false
            converter.convert(to: out, error: nil) { _, status in
                status.pointee = given ? .noDataNow : .haveData
                defer { given = true }
                return given ? nil : sound
            }
            if out.frameLength > 0 { feed.yield(AnalyzerInput(buffer: out)) }
        }

        private static func sound(_ sample: CMSampleBuffer) -> AVAudioPCMBuffer? {
            let frames = AVAudioFrameCount(sample.numSamples)
            guard frames > 0, let description = sample.formatDescription,
                let sound = AVAudioPCMBuffer(
                    pcmFormat: AVAudioFormat(cmAudioFormatDescription: description), frameCapacity: frames)
            else { return nil }
            sound.frameLength = frames
            let copied = CMSampleBufferCopyPCMDataIntoAudioBufferList(
                sample, at: 0, frameCount: Int32(frames), into: sound.mutableAudioBufferList)
            return copied == noErr ? sound : nil
        }
    }
#endif
