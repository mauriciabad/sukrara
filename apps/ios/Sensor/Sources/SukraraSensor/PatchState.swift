// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// What the Libre 3 says of itself, by NFC and by Bluetooth, and when to stop waiting for it (Android `PatchState`).
enum PatchState {
    static let neverStarted = 1
    static let expired = 5
    /// Past its wear length by this much, never said it ended and sends nothing (minutes).
    static let giveUpAfter = 12 * 60

    /// Its own word that it has ended. A life count past the wear length isn't: it goes on sending for minutes (#343).
    static func ended(_ state: Int) -> Bool { state >= expired }

    /// Never sends glucose again; an expired one gets one more wait.
    static func stopNow(_ state: Int) -> Bool { state > expired }

    static func giveUp(lifeCount: Int, wear: Int) -> Bool { wear > 0 && lifeCount >= wear + giveUpAfter }

    /// For the log.
    static func name(_ state: Int) -> String {
        let name =
            switch state {
            case 1: "never started"
            case 2: "looking for the skin"
            case 3: "insertion failed"
            case 4: "running"
            case 5: "expired"
            case 6: "terminated"
            case 7: "error"
            case 8: "terminated by an error"
            default: "unknown"
            }
        return "\(name) (\(state))"
    }
}
