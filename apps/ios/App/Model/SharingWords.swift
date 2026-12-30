// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// How sharing is worded.
extension Words {
    /// The name somebody gave themselves; "Someone" without one.
    static func name(_ name: String) -> String { given(name) ?? String(localized: "Someone") }

    /// The same for their picture; nil = none.
    static func given(_ name: String) -> String? {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return name.isEmpty ? nil : name
    }

    static func asks(_ request: FollowRequest) -> String {
        String(localized: "\(name(request.name)) asks to follow you")
    }

    static func asks(_ requests: [FollowRequest]) -> String {
        requests.count == 1 ? asks(requests[0]) : String(localized: "\(requests.count) people ask to follow you")
    }

    /// Which invite they used, and when they asked.
    static func used(_ request: FollowRequest, now: Date) -> String {
        let asked = moment(request.asked, now: now)
        if request.isNearby { return String(localized: "Beside this iPhone · \(asked)", table: "Nearby") }
        return request.label.isEmpty
            ? String(localized: "An invite of yours · \(asked)") : "\(invite(for: request.label)) · \(asked)"
    }

    /// "Berta stopped following you", as Android says it.
    static func left(_ follower: LeftFollower) -> String {
        String(localized: "\(name(follower.name)) stopped following you")
    }

    static func left(_ followers: [LeftFollower]) -> String {
        followers.count == 1
            ? left(followers[0]) : String(localized: "\(followers.count) people stopped following you")
    }

    static func whatLeftMeans(_ followers: [LeftFollower]) -> String {
        followers.count == 1
            ? String(localized: "They no longer see your glucose or get your alerts.")
            : String(
                localized: "Whoever stops following you no longer sees your glucose or gets your alerts.")
    }

    /// Who gets nothing any more, since this iPhone lost the keys of its sharing.
    static func lost(_ names: [String]) -> String {
        let names = names.map { name($0) }
        return switch names.count {
        case 1: String(localized: "\(names[0]) gets nothing from this iPhone")
        case 2: String(localized: "\(names[0]) and \(names[1]) get nothing from this iPhone")
        default: String(localized: "\(names.count) people get nothing from this iPhone")
        }
    }

    /// Why, and what to do.
    static func whyLost(_ names: [String]) -> String {
        String(
            localized:
                "This iPhone no longer has the keys of your sharing. Whoever followed you needs a new invite: \(names.map { name($0) }.joined(separator: ", "))."
        )
    }

    /// "10:05", "yesterday at 10:05", "3 Dec, 10:05".
    static func moment(_ at: Date, now: Date, calendar: Calendar = .current) -> String {
        if calendar.isDate(at, inSameDayAs: now) { return Clock.time(at) }
        if let before = calendar.date(byAdding: .day, value: -1, to: now),
            calendar.isDate(at, inSameDayAs: before)
        {
            return String(localized: "yesterday at \(Clock.time(at))")
        }
        return at.formatted(.dateTime.day().month(.abbreviated)) + ", " + Clock.time(at)
    }

    /// How long an invite is good for: a day at most.
    static func works(until end: Date, now: Date, calendar: Calendar = .current) -> String {
        calendar.isDate(end, inSameDayAs: now)
            ? String(localized: "Works once, until \(Clock.time(end))")
            : String(localized: "Works once, until tomorrow at \(Clock.time(end))")
    }

    /// "tomorrow at 10:05", "16:40".
    static func goodUntil(_ end: Date, now: Date, calendar: Calendar = .current) -> String {
        calendar.isDate(end, inSameDayAs: now)
            ? Clock.time(end) : String(localized: "tomorrow at \(Clock.time(end))")
    }

    static func invite(for label: String) -> String {
        label.isEmpty ? String(localized: "Invite") : String(localized: "Invite for \(label)")
    }

    /// What a follower may do, or what keeps them from getting everything.
    static func may(_ follower: Follower) -> String {
        switch follower.updatesThere {
        case true?: String(localized: "Needs to update Sukrara")
        case false?: String(localized: "Has a newer Sukrara")
        case nil:
            follower.canAdd ? String(localized: "Can add treatments") : String(localized: "Can only look")
        }
    }

    /// The row in Settings; nil = this version can't share.
    static func row(_ facts: SharingFacts?) -> String {
        guard let facts else { return String(localized: "Followers and devices") }
        switch facts.state {
        case .unreadable where facts.page != .locked, .older:
            return String(localized: "Nobody gets your glucose now")
        case .starting, .unreadable: return String(localized: "Starting…")
        case .elsewhere: return String(localized: "Another phone shares as you")
        case .notYours: return String(localized: "Needs your own glucose on this iPhone")
        case .never, .sharing: break
        }
        if !facts.requests.isEmpty { return asks(facts.requests) }
        if !facts.left.isEmpty { return left(facts.left) }
        if !facts.lost.isEmpty { return lost(facts.lost) }
        let names = facts.followers.map { name($0.name) }
        if names.isEmpty {
            return facts.state == .never
                ? String(localized: "Nobody follows you yet") : String(localized: "Nobody follows you now")
        }
        if !facts.isOn { return String(localized: "Off · nobody gets anything") }
        return switch names.count {
        case 1: String(localized: "\(names[0]) follows you")
        case 2: String(localized: "\(names[0]) and \(names[1]) follow you")
        default: String(localized: "\(names.count) people follow you")
        }
    }

    /// Under the switch: whether it goes out now. Never that somebody has seen it.
    static func goesOut(_ facts: SharingFacts, now: Date = .now, calendar: Calendar = .current)
        -> String
    {
        if !facts.isOn { return String(localized: "Off · nobody gets anything") }
        if facts.followers.isEmpty { return String(localized: "Nothing goes out until you allow somebody") }
        let isConnected = facts.reach == .connected
        guard let taken = facts.taken else {
            return isConnected
                ? facts.every > 0
                    ? String(localized: .sharing("Connected · readings go out every \(Durations.text(facts.every))"))
                    : String(localized: "Connected · each reading goes out as it comes")
                : String(localized: "Waiting for a connection")
        }
        let at = moment(taken, now: now, calendar: calendar)
        guard calendar.isDate(taken, inSameDayAs: now) else {
            return isConnected
                ? String(localized: "Connected · last reading sent \(at)")
                : String(localized: "Waiting for a connection · last reading sent \(at)")
        }
        return isConnected
            ? String(localized: "Connected · last reading sent at \(at)")
            : String(localized: "Waiting for a connection · last reading sent at \(at)")
    }

    /// What this iPhone does with Sukrara closed, which isn't the same for every source; or what a pause does.
    static func whileClosed(_ facts: SharingFacts, _ source: SourceFacts) -> String {
        if !facts.isOn, facts.isUnknown {
            return String(
                localized: .sharing(
                    "This iPhone can't read whether you were sharing, so nobody gets your glucose. To share it, turn this on. Your followers stay allowed."
                ))
        }
        if !facts.isOn {
            return String(
                localized:
                    "Your followers stay allowed. Their Sukrara keeps your old glucose and warns that no readings come, but not that you turned this off."
            ) + "\n\n"
                + String(
                    localized:
                        "When you turn it on again, they also get your glucose of the last day and all that you logged meanwhile."
                )
        }
        return source.readsSensor
            ? String(
                localized:
                    "With Sukrara closed it goes out too: each reading of the sensor wakes it. If you swipe Sukrara away, nothing goes out until you open it."
            )
            : String(
                localized:
                    "With Sukrara closed it goes out only when iPhone wakes Sukrara, now and then: your followers can have old glucose for a long time."
            )
    }

    static func lock(_ why: SharingLock) -> LocalizedStringResource {
        switch why {
        case .starting: "Sharing is starting"
        case .notYours: "Needs your own glucose on this iPhone"
        case .unreadable: "This iPhone can't read what it kept of your sharing"
        case .older: LocalizedStringResource.sharing("Your newest list of followers isn't here yet")
        case .elsewhere: "Another phone shares as you"
        case .off: "Needs sharing on"
        }
    }

    /// Before it ends for one: what they notice, and that nobody else does.
    static func stopping(_ follower: Follower, of count: Int) -> String {
        let name = name(follower.name)
        let one = String(
            localized:
                "\(name) gets no more glucose or alerts, and their Sukrara says that you stopped sharing. To share again you send a new invite."
        )
        return count > 1 ? one + " " + String(localized: "Nothing changes for the others.") : one
    }

    static var stoppingAll: String {
        String(
            localized:
                "They get no more glucose or alerts, and their Sukrara says that you stopped sharing. Whoever has an invite that nobody used can still ask to follow you until it ends, and gets nothing unless you allow them."
        )
    }
}

extension Words {
    /// "After 5 min", or "Off".
    static func noAnswer(_ rules: AlertSettings) -> String {
        guard rules.on, rules.escalation.on else { return String(localized: "Off") }
        return noAnswer(after: rules.escalation.min)
    }
    nonisolated static func noAnswer(after minutes: Int) -> String {
        String(localized: .sharing("After \(Durations.text(minutes))"))
    }

    /// A follower's *No Readings*, unless they changed it, comes before the next upload.
    static func outlastsNoReadings(_ minutes: Int) -> Bool {
        Double(minutes) >= AlertSettings()[.noData].threshold
    }

    /// *Upload Interval*: "Every reading", "Every 15 min".
    static func uploads(every minutes: Int) -> String {
        minutes == 0
            ? String(localized: .sharing("Every reading"))
            : String(localized: .sharing("Every \(Durations.text(minutes))"))
    }

    /// Said where the followers are counted on, and none would get it now; nil = somebody does.
    static func nobodyToTell(_ facts: SharingFacts?) -> String? {
        guard let facts else { return nil }
        if facts.followers.isEmpty {
            return facts.state == .never
                ? String(localized: "Nobody follows you yet") : String(localized: "Nobody follows you now")
        }
        return facts.isOn ? nil : String(localized: .sharing("Sharing is off, so nobody would be told now."))
    }
}
