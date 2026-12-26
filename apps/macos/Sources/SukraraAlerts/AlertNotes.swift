// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// One line of the alerts' recent history (Android's `AlertNote`, Settings › Alerts › Lately): what alerted, what ended and
/// what the person did about it.
public struct AlertNote: Codable, Equatable, Sendable {
    public enum What: String, Codable, Sendable {
        /// An alert's first ring, or another level inside it; and the rules ended it (not a Mute).
        case fired, cleared
        case muted, unmuted, remindLess, remindAsUsual
        /// The side is back in range: its Mute or Remind Less ended with it.
        case back
        case allMuted, allUnmuted
        /// A Mute all ended by its time.
        case allBack
        /// #39: a very low that nobody answered on the wearer's phone, and its answer after that.
        case escalated, answered
    }

    public var at: Date
    public var what: What
    /// The alert; of what is about a side, the side's own.
    public var kind: AlertKind?
    public var mgdl: Double?
    /// How long a Mute was for; nil = until it is turned off.
    public var minutes: Int?
    /// It is the followed person's, told by their phone.
    public var isTheirs = false

    public init(
        _ what: What, _ kind: AlertKind? = nil, at: Date, mgdl: Double? = nil, minutes: Int? = nil,
        isTheirs: Bool = false
    ) {
        (self.at, self.what, self.kind, self.mgdl, self.minutes, self.isTheirs) = (
            at, what, kind, mgdl, minutes, isTheirs
        )
    }
}

/// Which lines the alerts leave (Android's `AlertNotes`): only an alert's first ring counts, not its repeats, and a change of
/// level inside it (low → very low). It only listens: no rule asks it anything.
public struct AlertNotes: Equatable, Sendable {
    /// What each group last rang for or showed.
    private var last: [AlertGroup: AlertKind] = [:]

    public init() {}

    /// `kind` was up before this began to listen: its ring is noted already.
    public mutating func isUp(_ kind: AlertKind) { last[kind.group] = kind }

    public mutating func fired(_ f: AlertFiring, at: Date, isTheirs: Bool = false, escalated: Bool = false)
        -> AlertNote?
    {
        let before = last.updateValue(f.kind, forKey: f.kind.group)
        if escalated { return AlertNote(.escalated, f.kind, at: at, mgdl: f.reading?.mgdl, isTheirs: true) }
        // a follower may hear of the wearer's alert only at a later ring: that is its first here
        guard f.n <= 1 || (before == nil ? isTheirs : before != f.kind) else { return nil }
        return AlertNote(.fired, f.kind, at: at, mgdl: f.reading?.mgdl, isTheirs: isTheirs)
    }

    /// The wearer's alert is over, or gone from here.
    public mutating func theirsEnded(_ kind: AlertKind, at: Date) -> AlertNote {
        last[kind.group] = nil
        return AlertNote(.cleared, kind, at: at, isTheirs: true)
    }

    /// What the rules' `effects` add. `byPerson`: they answer a Mute or the like, whose own line says why the alert went.
    public mutating func of(_ effects: [AlertEffect], byPerson: Bool = false, at: Date) -> [AlertNote] {
        // another ring or a silent show in the same group takes the notification's place: not an end
        var goesOn: Set<AlertGroup> = []
        for effect in effects {
            switch effect {
            case .fire(let f), .show(let f), .resume(let f): goesOn.insert(f.kind.group)
            case .clear, .back, .schedule: break
            }
        }
        var notes: [AlertNote] = []
        for effect in effects {
            switch effect {
            case .fire(let f): if let note = fired(f, at: at) { notes.append(note) }
            case .clear(let f) where !byPerson && !goesOn.contains(f.kind.group):
                notes.append(AlertNote(.cleared, f.kind, at: at))
            case .back(let side): notes.append(AlertNote(.back, side.mainKind, at: at))
            case .clear, .show, .resume, .schedule: break
            }
        }
        return notes
    }
}
