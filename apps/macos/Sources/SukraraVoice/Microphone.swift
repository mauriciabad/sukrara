// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization

/// What opening a microphone does to the device, one system call a step, each of which can take its time.
nonisolated protocol MicrophoneSteps: AnyObject, Sendable {
    func prepare() throws
    /// iOS: the app's sound session.
    func activate() throws
    func run()
    func halt()
    func letGo()
}

/// One opening of the microphone, from `start` to `close`, on a queue of its own. A close that comes meanwhile (an alert)
/// waits for the system call that is going on and for nothing else: no further step is taken, what was done is taken back.
nonisolated final class MicrophoneOpening: @unchecked Sendable {
    /// One for all of them: a microphone that closes lets go of the sound before the next one takes it.
    static let queue = DispatchQueue(label: "app.mauri.sukrara.microphone", qos: .userInitiated)

    private enum End: UInt8, AtomicRepresentable { case none, closed, interrupted }

    private let steps: any MicrophoneSteps
    private let ended: @Sendable () -> Void
    private let end = Atomic(End.none)
    // only on `Self.queue`
    private var active = false, running = false

    init(_ steps: any MicrophoneSteps, ended: @escaping @Sendable () -> Void = {}) {
        self.steps = steps
        self.ended = ended
    }

    var isClosed: Bool { end.load(ordering: .acquiring) != .none }
    /// Closed by an alert or by the system, not by the person or a pause.
    var wasInterrupted: Bool { end.load(ordering: .acquiring) == .interrupted }

    /// Returns once the microphone hears. `SpeechError.interrupted` / `CancellationError`: it was closed before it did.
    func start() async throws {
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            Self.queue.async { done.resume(with: Result { try self.open() }) }
        }
    }

    private func open() throws {
        do {
            try proceed()
            try steps.prepare()
            try proceed()
            try steps.activate()
            active = true
            try proceed()
            steps.run()
            running = true
            try proceed()
        } catch {
            takeBack()
            throw error
        }
    }

    private func proceed() throws {
        switch end.load(ordering: .acquiring) {
        case .none: break
        case .closed: throw CancellationError()
        case .interrupted: throw SpeechError.interrupted
        }
    }

    /// From any thread, as often as one likes; the first one says why. `done`: the microphone is closed.
    func close(interrupted: Bool = false, then done: @escaping @Sendable () -> Void = {}) {
        _ = end.compareExchange(
            expected: .none, desired: interrupted ? .interrupted : .closed, ordering: .acquiringAndReleasing)
        Self.queue.async {
            self.takeBack()
            self.ended()
            done()
        }
    }

    private func takeBack() {
        if running { steps.halt() }
        if active { steps.letGo() }
        running = false
        active = false
    }
}

#if canImport(Speech) && !os(watchOS)
    @preconcurrency import AVFoundation
    import Speech

    #if os(macOS)
        import CoreAudio
        import IOKit
    #endif

    /// The real one: its sound, as the recogniser takes it (`format`), goes into `feed`.
    @available(macOS 26, iOS 26, *)
    nonisolated final class Microphone: NSObject, MicrophoneSteps, AVCaptureAudioDataOutputSampleBufferDelegate,
        @unchecked Sendable
    {
        private let feed: AsyncStream<AnalyzerInput>.Continuation
        private let loudness: Loudness
        // set before `start`, then only read
        var format: AVAudioFormat?
        /// It went away (earphones taken out), or (true) the system took it.
        var lost: @Sendable (Bool) -> Void = { _ in }
        // only on `MicrophoneOpening.queue`
        private var session: AVCaptureSession?
        private var converter: AVAudioConverter?
        private var watched: [any NSObjectProtocol] = []

        init(_ feed: AsyncStream<AnalyzerInput>.Continuation, _ loudness: Loudness) {
            (self.feed, self.loudness) = (feed, loudness)
        }

        deinit { watched.forEach(NotificationCenter.default.removeObserver) }

        func prepare() throws {
            guard let device = Self.device() else { throw SpeechError.noMicrophone }
            let session = AVCaptureSession()
            let input = try AVCaptureDeviceInput(device: device), output = AVCaptureAudioDataOutput()
            guard session.canAddInput(input), session.canAddOutput(output) else { throw SpeechError.noMicrophone }
            session.addInput(input)
            session.addOutput(output)
            output.setSampleBufferDelegate(self, queue: MicrophoneOpening.queue)
            self.session = session
            watch(AVCaptureDevice.wasDisconnectedNotification, of: device, taken: false)
            watch(AVCaptureSession.runtimeErrorNotification, of: session, taken: true)
            #if os(iOS)
                watch(AVCaptureSession.wasInterruptedNotification, of: session, taken: true)
                watch(AVAudioSession.interruptionNotification, of: nil, taken: true) {
                    $0.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
                        == AVAudioSession.InterruptionType.began.rawValue
                }
                // The microphone beside everything else: earphones and a car keep their sound (no call quality), alerts come
                // out of the speaker and not the earpiece, and system sounds and haptics go on.
                session.automaticallyConfiguresApplicationAudioSession = false
                let audio = AVAudioSession.sharedInstance()
                try audio.setCategory(
                    .playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetoothA2DP])
                try audio.setAllowHapticsAndSystemSoundsDuringRecording(true)
            #endif
        }

        func activate() throws {
            #if os(iOS)
                try AVAudioSession.sharedInstance().setActive(true)
            #endif
        }

        func run() { session?.startRunning() }
        func halt() { session?.stopRunning() }

        func letGo() {
            #if os(iOS)
                // else the app's sounds stay as they are while a microphone is open
                try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            #endif
        }

        private func watch(
            _ name: Notification.Name, of object: AnyObject?, taken: Bool,
            only: @escaping @Sendable (Notification) -> Bool = { _ in true }
        ) {
            watched.append(
                NotificationCenter.default.addObserver(forName: name, object: object, queue: nil) { [weak self] note in
                    if only(note) { self?.lost(taken) }
                })
        }

        #if os(macOS)
            /// The Mac's chosen microphone; but its own one instead of a Bluetooth headset's. Opening that would switch the
            /// headset to call quality: whatever it plays, an alert too, comes out thinner, after a gap. With the lid closed
            /// the Mac's own hears nothing.
            private static func device() -> AVCaptureDevice? {
                guard let chosen = AVCaptureDevice.default(for: .audio) else { return nil }
                let wireless = [kAudioDeviceTransportTypeBluetooth, kAudioDeviceTransportTypeBluetoothLE]
                guard wireless.contains(UInt32(bitPattern: chosen.transportType)), !lidClosed else { return chosen }
                return AVCaptureDevice.DiscoverySession(
                    deviceTypes: [.microphone], mediaType: .audio, position: .unspecified
                ).devices.first { UInt32(bitPattern: $0.transportType) == kAudioDeviceTransportTypeBuiltIn } ?? chosen
            }

            private static var lidClosed: Bool {
                let root = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("IOPMrootDomain"))
                defer { IOObjectRelease(root) }
                let state = IORegistryEntryCreateCFProperty(root, "AppleClamshellState" as CFString, nil, 0)
                return state?.takeRetainedValue() as? Bool ?? false
            }
        #else
            private static func device() -> AVCaptureDevice? { AVCaptureDevice.default(for: .audio) }
        #endif

        func captureOutput(_: AVCaptureOutput, didOutput sample: CMSampleBuffer, from _: AVCaptureConnection) {
            guard let format, let sound = Self.sound(sample) else { return }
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
            if out.frameLength > 0 {
                loudness.heard(Self.level(out), lasting: Double(out.frameLength) / format.sampleRate)
                feed.yield(AnalyzerInput(buffer: out))
            }
        }

        /// In decibels, 0 = as loud as it can be; nil = a format of another kind.
        private static func level(_ sound: AVAudioPCMBuffer) -> Float? {
            let n = Int(sound.frameLength)
            let squares: Float
            if let samples = sound.floatChannelData?[0] {
                squares = (0..<n).reduce(0) { $0 + samples[$1 * sound.stride] * samples[$1 * sound.stride] }
            } else if let samples = sound.int16ChannelData?[0] {
                squares = (0..<n).reduce(0) {
                    let one = Float(samples[$1 * sound.stride]) / 32768
                    return $0 + one * one
                }
            } else {
                return nil
            }
            return 10 * log10(max(squares / Float(n), 1e-9))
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
