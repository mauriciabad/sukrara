// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Whether macOS or iOS lets Sukrara use the microphone.
public enum MicrophoneAccess: Sendable { case notAsked, allowed, denied }

/// Whether the device can turn a language into words by itself.
public enum SpeechReadiness: Sendable {
    case ready
    /// Apple's model for the language has to be downloaded once.
    case needsDownload
    /// This device can't.
    case unavailable
}

public enum SpeechError: Error { case noMicrophone, notReady }

/// Turns speech into words on the device: Apple's recogniser and the microphone (`AppleListener`), or words made up for
/// tests, snapshots and dev runs, which never open the microphone.
public protocol SpeechListener: AnyObject {
    var microphone: MicrophoneAccess { get }
    func requestMicrophone() async -> Bool
    func readiness(_ language: String) async -> SpeechReadiness
    /// Downloads the language's model; `progress` 0 to 1.
    func download(_ language: String, progress: @escaping @MainActor (Double) -> Void) async throws
    /// Everything said since it began, cut at its pauses, each time it changes: the last part may still change. It ends
    /// after `stop`, once the last words are in. `began`: the microphone is open, so nothing said from now on is lost.
    func listen(_ language: String, began: @escaping @MainActor () -> Void) -> AsyncThrowingStream<[String], Error>
    /// The microphone closes at once.
    func stop()
}
