// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

/// The notifications about the pump a person wears (`PumpCarePlan`): the set's reminders, which iOS tells by itself whether
/// Sukrara runs or not; a new reservoir; the pump's clock; a set whose days nobody knows. Ordinary ones, by a Focus's rules:
/// nobody is in danger while they wait, and every alert of the glucose goes first (`OutsideTheApp`).
final class PumpNotices {
    private static let prefix = "app.mauri.sukrara.pump-care."
    /// In `userInfo`: the notification is one of these, and what it is about (`Subject`).
    nonisolated static let key = "pumpCare"

    nonisolated enum Subject: String, Sendable { case set, days, refill, clock }

    /// What iOS was given, by its id.
    private nonisolated struct Given: Codable, Equatable {
        /// When it comes; nil = it was told at once.
        var at: Int64?
        var text: String
    }

    private let system: any SystemRings
    private let clock: any TimeSource
    private var file: KeptFile<[String: Given]>
    var hold: (() -> () -> Void)?
    private var given: [String: Given]
    private var last: Task<Void, Never>?
    private var newest = 0

    init(system: any SystemRings, clock: any TimeSource, paths: SukraraPaths) {
        (self.system, self.clock) = (system, clock)
        // each as last given; what no longer holds goes with the next look
        file = .json(paths.appSupport.appending(path: "pump-notices.json", directoryHint: .notDirectory)) {
            $0.merging($1) { $1 }
        }
        given = file.read(now: clock.now) ?? [:]
    }

    func settled() async { await last?.value }

    func look(_ told: PumpToTell) {
        if told == .unchanged { return }
        newest += 1
        let mine = newest
        let before = last
        let release = hold?()
        last = Task {
            await before?.value
            if mine == newest { await arrange(told) }
            release?()
        }
    }

    private func arrange(_ told: PumpToTell) async {
        let now = Int64(clock.now.timeIntervalSince1970)
        let wanted: [(id: String, at: Int64?, content: UNMutableNotificationContent)] =
            if case .these(let telling) = told { Self.notes(telling) } else { [] }
        if file.look(now: clock.now), let was = file.owed {
            given = was.merging(given) { $1 }
            file.taken()
        }
        var next = given
        for one in wanted {
            let new = Given(at: one.at, text: one.content.title + "\n" + one.content.body)
            // the clock's hours change while it is up: only another question is asked again
            guard next[one.id] == nil || one.at != nil && next[one.id] != new else { continue }
            let request = UNNotificationRequest(
                identifier: Self.prefix + one.id, content: one.content,
                trigger: one.at.map {
                    UNTimeIntervalNotificationTrigger(
                        timeInterval: TimeInterval(max(1, $0 - now)), repeats: false)
                })
            // refused: asked again at the next look
            next[one.id] = await system.add(request) == nil ? new : nil
        }
        // told by now: the last one stays on the Lock Screen while the same set is worn
        let set = wanted.first { $0.content.categoryIdentifier == Self.category(.set) }?.id.prefix {
            $0 != "@"
        }
        let past = next.filter { $0.value.at.map { $0 <= now } ?? false }
        let kept = past.filter { $0.key.prefix { $0 != "@" } == set }.max {
            $0.value.at ?? 0 < $1.value.at ?? 0
        }?.key
        let ids = Set(wanted.map(\.id))
        let gone = next.keys.filter { !ids.contains($0) && $0 != kept }
        let coming = gone.filter { next[$0]?.at.map { $0 > now } ?? false }
        if !coming.isEmpty { system.removeWaiting(coming.map { Self.prefix + $0 }) }
        let shown = gone.filter { !coming.contains($0) }
        if !shown.isEmpty { system.removeDelivered(shown.map { Self.prefix + $0 }) }
        for id in gone { next[id] = nil }
        guard next != given else { return }
        given = (try? file.save(next, now: clock.now)) ?? next
        file.taken()
    }

    // MARK: what they say

    private static func notes(_ telling: PumpTelling) -> [(
        String, Int64?, UNMutableNotificationContent
    )] {
        var notes: [(String, Int64?, UNMutableNotificationContent)] = telling.reminders.map { one in
            let note = content(
                .set, PumpText.reminder(left: one.left, isPod: telling.isPod),
                PumpText.wornSince(telling.start, name: telling.name, isPod: telling.isPod))
            note.sound = .default
            return ("set.\(telling.start)@\(one.at)", one.at, note)
        }
        if telling.asksForSet {
            notes.append(
                (
                    "days", nil,
                    content(
                        .days, PumpText.t("Choose your infusion set"),
                        PumpText.t(
                            "Sukrara doesn’t know how many days this one lasts, so it can’t remind you to change it."
                        ))
                ))
        }
        if let refill = telling.refill {
            let at = PumpText.time(refill.at)
            let note = content(
                .refill, PumpText.t("New reservoir at \(at)"), PumpText.t("Did you change the set too?"))
            note.sound = .default
            if refill.first == .reservoir { note.categoryIdentifier = category(.refill) + ".only" }
            notes.append(("refill.\(refill.at)", nil, note))
        }
        if let apart = telling.clockApartS {
            notes.append(
                (
                    "clock.\(telling.clockPair)", nil,
                    content(
                        .clock, PumpText.clock(apartS: apart),
                        PumpText.t("Set it to this iPhone’s time: the pump’s basal follows its own clock."))
                ))
        }
        return notes
    }

    private static func content(_ subject: Subject, _ title: String, _ body: String)
        -> UNMutableNotificationContent
    {
        let content = UNMutableNotificationContent()
        (content.title, content.body) = (title, body)
        content.interruptionLevel = .active
        content.threadIdentifier = key
        content.categoryIdentifier = category(subject)
        content.userInfo = [key: subject.rawValue]
        return content
    }

    // MARK: what is answered

    private static let failed = prefix + "failed"

    /// An answer on a notification goes to `keep` (the hub). What couldn't be kept is said, with the same buttons to try it again:
    /// the notification that was answered is gone, and nobody is on a page. Without a sound: whoever answered is there.
    func take(_ answer: PumpAnswer, _ keep: (PumpAnswer) async -> Answer) async {
        let release = hold?()
        defer { release?() }
        guard case .failure(let why) = await keep(answer) else { return system.removeDelivered([Self.failed]) }
        let (subject, doing): (Subject, Doing) =
            switch answer {
            case .changed: (.set, .log)
            case .snooze, .remindersOff: (.set, .settings)
            case .refill: (.refill, .log)
            case .clockSeen, .clockOff: (.clock, .settings)
            }
        let problem = Problem(doing: doing, why: why)
        let title = Words.title(problem) + (doing == .log ? ": " + PumpText.t("Set Change") : "")
        let note = Self.content(subject, title, Words.text(problem))
        _ = await system.add(UNNotificationRequest(identifier: Self.failed, content: note, trigger: nil))
    }

    private nonisolated static func category(_ subject: Subject) -> String {
        "pumpCare." + subject.rawValue
    }

    static var categories: Set<UNNotificationCategory> {
        func action(_ id: String, _ title: String, _ symbol: String) -> UNNotificationAction {
            UNNotificationAction(identifier: id, title: title, icon: .init(systemImageName: symbol))
        }
        let yes = action("refillSet", PumpText.t("Yes, the Set Too"), "checkmark")
        let no = action("refillOnly", PumpText.t("No, Only Insulin"), "drop")
        func category(_ id: String, _ actions: [UNNotificationAction]) -> UNNotificationCategory {
            UNNotificationCategory(
                identifier: id, actions: actions, intentIdentifiers: [], options: .customDismissAction)
        }
        return [
            category(
                Self.category(.set),
                [
                    action("changed", PumpText.t("Log Change"), "checkmark"),
                    action("snooze", PumpText.t("Snooze 1 h"), "clock"),
                    action("remindersOff", PumpText.t("Turn Off"), "bell.slash"),
                ]),
            category(Self.category(.days), []),
            category(Self.category(.refill), [yes, no]),
            category(Self.category(.refill) + ".only", [no, yes]),
            category(Self.category(.clock), [action("clockOff", PumpText.t("Turn Off"), "bell.slash")]),
        ]
    }

    /// What `action` on a notification about `subject` says; nil = nothing to do but to open its page, or nothing at all.
    nonisolated static func answer(_ action: String, _ subject: Subject) -> PumpAnswer? {
        switch action {
        case "changed": .changed
        case "snooze": .snooze
        case "remindersOff": .remindersOff
        case "refillSet": .refill(isSetToo: true)
        case "refillOnly": .refill(isSetToo: false)
        case "clockOff": .clockOff
        case UNNotificationDismissActionIdentifier, UNNotificationDefaultActionIdentifier:
            subject == .clock ? .clockSeen : nil
        default: nil
        }
    }
}
