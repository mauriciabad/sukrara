// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import os

/// What of the alerts survives a relaunch: the engine's open episodes and this Mac's mutes (`AlertEngine.Snapshot`),
/// the mirrored wearer's alerts and their mutes (`AlertMirror`). Not the settings: those are the `alerts` setting.
nonisolated struct AlertState: Codable, Equatable {
    static let formatVersion = 1
    var v = AlertState.formatVersion
    var engine: AlertEngine.Snapshot
    var mirror: AlertMirror
    /// The wearer's newest firing per group (Unmute / Remind as usual shows it again after a relaunch).
    var mirrored: [AlertGroup: AlertFiring] = [:]
    /// #128: readings stamped at or before this don't feed the rules (a follow or source that ended: what was still on
    /// its way can't arm no data again); nil = no fence. Saved, so a relaunch can't drop it.
    var fence: Date?
    /// #195: the groups whose alert the person dismissed or clicked away: they stay away until a ring, also after a
    /// relaunch (nil = none).
    var dismissed: Set<AlertGroup>?
    /// SPEC §8: the follower's pump alerts up (what rang, what was dismissed), nil = none.
    var pump: PumpAlerts.State?
    /// SPEC §10: *Sensor ended*, up (rang or held by Mute All, dismissed) or the last one, nil = none yet.
    var sensorEnded: SensorEndedNotice.State?
    /// SPEC §9: the unexplained-high checklist (asked in this high, up, dismissed, its recent readings), nil = none.
    var highCheck: HighCheck.State?
    /// Whose readings no data counts for (the source, and the person, site or account; nil = none, or not kept yet): what
    /// is kept here is theirs alone (#353).
    var source: String?
    /// That source was set up anew then and hasn't answered since (`AlertController.anew`); nil = it has.
    var anew: Date?
    /// The newest reading judged, with the source's own time (`AlertController.heard`).
    var heard: GlucoseSample?
    /// The iPhone's rings to come (`RingsAhead`), soonest first, nil = none: iOS rang those whose time passed while Sukrara
    /// was closed, and the rules go on from there.
    var ahead: [Ahead]?

    struct Ahead: Codable, Equatable {
        var at: Date
        /// The rules after it, without the doses (the state's own hold).
        var engine: AlertEngine.Snapshot
        var sensorEnded: SensorEndedNotice.State?
    }
}

/// Loads and saves `AlertState` (tests use an in-memory one).
protocol AlertStateStoring {
    /// nil when there is none, it is unreadable or of another version (the caller starts fresh: alerts on).
    func load() -> AlertState?
    func save(_ state: AlertState)
}

/// `~/Library/Application Support/app.mauri.sukrara/alert-state.json`, written atomically.
///
/// When it is there and can't be read, the rules start as with none: alerts on, nothing muted, nothing rang yet. What they
/// keep from then on goes beside it (`KeptFile`) and is what counts, now and after a restart. Once the file can be read, what it
/// said is dropped, not joined: it is about a moment that is over, and a Mute that came back later by itself would silence an
/// alert that the person sees as on. At worst an alert rings once more, or a Mute has to be chosen again.
final class AlertStateFile: AlertStateStoring {
    private var file: KeptFile<AlertState>
    var url: URL { file.url }
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "alerts")

    init(paths: SukraraPaths) {
        file = KeptFile(
            paths.appSupport.appending(path: "alert-state.json", directoryHint: .notDirectory),
            decode: { data in
                let decoder = JSONDecoder()
                decoder.dateDecodingStrategy = .secondsSince1970
                guard StoreFiles.makesSense(data) else { throw CocoaError(.coderInvalidValue) }
                return try decoder.decode(AlertState.self, from: data)
            },
            encode: { state in
                let encoder = JSONEncoder()
                encoder.outputFormatting = [.sortedKeys]
                encoder.dateEncodingStrategy = .secondsSince1970
                return try encoder.encode(state)
            }, join: { $1 })
    }

    /// A damaged file is copied aside (`alert-state.json.corrupt-<unix s>`) before the next save replaces it, so
    /// what went wrong can still be looked at; one of another version is simply replaced.
    func load(now: Date) -> AlertState? {
        let state = file.read(now: now)
        if let issue = file.issue {
            Self.log.error(
                "alert state damaged, kept as \(issue.quarantined?.lastPathComponent ?? "it is", privacy: .public): starting with alerts on and nothing muted"
            )
        } else if file.isUnread {
            Self.log.error("alert state can't be read now: starting with alerts on and nothing muted")
        }
        guard let state else { return nil }
        guard state.v == AlertState.formatVersion, state.engine.v == AlertEngine.Snapshot.formatVersion else {
            Self.log.error("alert state of another version: starting with alerts on and nothing muted")
            return nil
        }
        return state
    }

    func load() -> AlertState? { load(now: Date()) }

    func save(_ state: AlertState) {
        do { try file.save(state, now: Date()) } catch {
            Self.log.error("alert state not saved: \(error.localizedDescription, privacy: .public)")
        }
    }
}
