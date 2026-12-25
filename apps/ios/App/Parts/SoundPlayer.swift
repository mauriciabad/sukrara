// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFAudio
import SukraraAlerts
import SwiftUI

/// Plays a sound to choose by, also in silent mode: whoever presses Play wants to hear it. One at a time.
@Observable
final class SoundPlayer: NSObject, AVAudioPlayerDelegate {
    /// The row whose sound plays now.
    private(set) var playing: String?
    @ObservationIgnored private var player: AVAudioPlayer?
    @ObservationIgnored private var last: Int?

    func play(_ choice: String, _ kind: AlertKind, shuffles: Bool, as row: String) {
        stop()
        var numbers = SystemRandomNumberGenerator()
        guard let name = SoundChoice.file(choice, kind, shuffles: shuffles, last: last, using: &numbers),
            let url = Bundle.main.url(forResource: name, withExtension: "caf"),
            let new = try? AVAudioPlayer(contentsOf: url)
        else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, options: .duckOthers)
        try? session.setActive(true)
        new.delegate = self
        guard new.play() else { return }
        last = name.split(separator: "_").last.flatMap { Int($0) }
        player = new
        playing = row
        #if DEBUG
            AppLog.alerts.debug("played: \(url.lastPathComponent, privacy: .public)")
        #endif
    }

    func stop() {
        guard let player else { return }
        player.stop()
        self.player = nil
        playing = nil
        // the music that was turned down comes back
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    nonisolated func audioPlayerDidFinishPlaying(_ ended: AVAudioPlayer, successfully _: Bool) {
        let ended = ObjectIdentifier(ended)
        Task { @MainActor in
            // another one may sound by now
            if player.map(ObjectIdentifier.init) == ended { stop() }
        }
    }
}
