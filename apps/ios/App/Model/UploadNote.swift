// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A place that gets a person's own data by itself.
nonisolated enum UploadPlace: String, CaseIterable, Identifiable, Sendable {
    case libreView, nightscout, tidepool

    var id: Self { self }

    /// The same in every language.
    var name: String {
        switch self {
        case .libreView: "LibreView"
        case .nightscout: "Nightscout"
        case .tidepool: "Tidepool"
        }
    }
}

/// Home's quiet word about a place that gets nothing for hours, or that waits for the person's word: never a sound, and hidden
/// it stays away until there is something new to say (Android's `BannerKind.ClinicUploadBehind` and `EarlierGlucoseWaits`).
nonisolated struct UploadNote: Equatable, Sendable {
    enum What: Equatable, Sendable {
        case behind(since: Date)
        /// Glucose from before then is sent only when asked for.
        case waits(until: Date)
        /// LibreView alone: the Libre app stopped uploading right after this iPhone signed in, so LibreLinkUp has nothing new either.
        case stopped(since: Date)
    }

    let place: UploadPlace
    let what: What

    /// The first of `notes` that wasn't hidden. While an alert rings only what a doctor would miss is said, no question.
    static func first(_ notes: [UploadNote], hidden: Hidden, isAlerting: Bool) -> UploadNote? {
        notes.first { note in
            if case .waits = note.what, isAlerting { return false }
            return !hidden.has(note)
        }
    }

    /// What was hidden, small enough for the app's own defaults: `libreView.behind=1798135200`.
    struct Hidden: Equatable, Sendable, RawRepresentable {
        private var at: [String: Int] = [:]

        init() {}
        init(rawValue: String) {
            for part in rawValue.split(separator: ";") {
                let pair = part.split(separator: "=")
                if pair.count == 2, let seconds = Int(pair[1]) { at[String(pair[0])] = seconds }
            }
        }
        var rawValue: String { at.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: ";") }

        /// A stall is hidden by its beginning: another one is news. What waits by its end: only what came later is.
        func has(_ note: UploadNote) -> Bool {
            guard let hidden = at[note.key] else { return false }
            return switch note.what {
            case .behind, .stopped: hidden == note.seconds
            case .waits: hidden >= note.seconds
            }
        }

        mutating func hide(_ note: UploadNote) { at[note.key] = note.seconds }
    }

    private var key: String {
        switch what {
        case .behind: "\(place.rawValue).behind"
        case .waits: "\(place.rawValue).waits"
        case .stopped: "\(place.rawValue).stopped"
        }
    }
    private var seconds: Int {
        switch what {
        case .behind(let at), .waits(let at), .stopped(let at): Int(at.timeIntervalSince1970)
        }
    }
}

nonisolated extension LibreViewFacts {
    var notes: [UploadNote] {
        [
            state == .libreAppStopped ? at.map { UploadNote(place: .libreView, what: .stopped(since: $0)) } : nil,
            behind.map { UploadNote(place: .libreView, what: .behind(since: $0)) },
            offer == nil ? nil : from.map { UploadNote(place: .libreView, what: .waits(until: $0)) },
        ].compactMap(\.self)
    }
}

extension AppModel {
    /// What home may say of the uploads, the worst first.
    var uploadNotes: [UploadNote] {
        let behind: [(UploadPlace, Date?)] = [
            (.nightscout, doors.sending.facts.nightscout?.behind), (.tidepool, doors.sending.facts.tidepool?.behind),
        ]
        return (libreView?.notes ?? [])
            + behind.compactMap { place, since in since.map { UploadNote(place: place, what: .behind(since: $0)) } }
    }
}
