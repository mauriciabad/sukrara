// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
@preconcurrency import UserNotifications

/// The two notifications of sharing: somebody asks to follow you, gone when the request is; and somebody stopped, gone when that was
/// seen. Each is told once. Ordinary ones, with a sound and by a Focus's rules: nobody is in danger while they wait.
///
/// Who asks has no *Allow* there: on an iPhone that is a touch and hold, the button and Face ID, no shorter than opening
/// Sukrara, where the code is compared and it is said when it didn't work.
final class SharingNotices {
    private static let prefix = "app.mauri.sukrara.follow-request."
    private static let leftPrefix = "left."
    /// In `userInfo`: the notification is one of these.
    nonisolated static let key = "followRequest"

    private let system: any SystemRings
    private let url: URL
    var hold: (() -> () -> Void)?
    /// The requests that were told, and who stopped (`leftPrefix`). Kept: Sukrara may be started again before the answer.
    private var told: Set<String>
    private var last: Task<Void, Never>?

    init(system: any SystemRings, paths: SukraraPaths) {
        self.system = system
        url = paths.appSupport.appending(path: "sharing-notices.json", directoryHint: .notDirectory)
        told = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(Set<String>.self, from: $0) } ?? []
    }

    func settled() async { await last?.value }

    /// `shown`: the requests that a page in front shows, so they need no notification.
    func look(_ facts: SharingFacts, shown: Set<FollowRequest.ID> = []) {
        // who asked isn't known now: what was told stays
        switch facts.state {
        case .starting, .unreadable, .older, .elsewhere: return
        case .notYours, .never, .sharing: break
        }
        let before = last
        let release = hold?()
        last = Task {
            await before?.value
            await tell(facts, shown: shown)
            release?()
        }
    }

    private func tell(_ facts: SharingFacts, shown: Set<FollowRequest.ID>) async {
        let all =
            facts.requests.map { ($0.id, Self.note($0)) }
            + facts.left.map { (Self.leftPrefix + $0.id, Self.note($0)) }
        var next = told.intersection(all.map(\.0))
        for (id, note) in all where !next.contains(id) {
            // refused by iOS: tried again the next time
            if shown.contains(id) {
                next.insert(id)
            } else if await system.add(note) == nil {
                next.insert(id)
            }
        }
        let gone = told.subtracting(next).map { Self.prefix + $0 }
        if !gone.isEmpty { system.removeDelivered(gone) }
        guard next != told else { return }
        told = next
        try? StoreFiles.write(JSONEncoder().encode(next), to: url)
    }

    private static func note(_ request: FollowRequest) -> UNNotificationRequest {
        let name = Words.name(request.name)
        return note(
            request.id, L10n.t("\(name) asks to follow you"),
            request.label.isEmpty
                ? L10n.t("Open Sukrara to allow them or not. Until then they see nothing.")
                : L10n.t("With your invite for \(request.label). Until you allow them they see nothing."))
    }

    private static func note(_ left: LeftFollower) -> UNNotificationRequest {
        let name = Words.name(left.name)
        return note(
            leftPrefix + left.id, L10n.t("\(name) stopped following you"),
            L10n.t("They no longer see your glucose or get your alerts."))
    }

    private static func note(_ id: String, _ title: String, _ body: String) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        (content.title, content.body) = (title, body)
        content.sound = .default
        content.interruptionLevel = .active
        content.threadIdentifier = key
        content.userInfo = [key: true]
        return UNNotificationRequest(identifier: prefix + id, content: content, trigger: nil)
    }
}
