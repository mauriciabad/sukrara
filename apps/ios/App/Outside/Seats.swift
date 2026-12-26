// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
@preconcurrency import UserNotifications

/// iOS's notifications, as `Seats` needs them. Tests put a made-up one here.
nonisolated protocol NoteCenter: AnyObject, Sendable {
    /// `done` is told on any thread, later.
    func add(_ request: UNNotificationRequest, _ done: @escaping @Sendable ((any Error)?) -> Void)
    func removeDelivered(_ ids: [String])
    func pending() async -> [UNNotificationRequest]
    /// Waits for iOS on the thread that calls it, and every other one of these waits behind it: only for when iOS takes no notification.
    func removeWaiting(_ ids: [String])
}

/// Under which id each notification that is to come waits in iOS: its *seat*.
///
/// Read in the frameworks of iOS 27.3.1: `removePendingNotificationRequests` holds the one queue of the app's notifications until iOS
/// has answered, without a limit, and `add` goes through that queue too, from any thread. Once iOS doesn't answer one of them, no alert
/// gets out any more. None of the others waits, and `add` replaces what waits under the same id (Apple's header). So what is over isn't
/// removed: the next one to come takes its seat, or an *empty* one does, which says nothing and is years away.
///
/// iOS keeps 64 to come, and above that drops those it was given the longest ago (there too), whatever they are. So a seat is used
/// again before there is a new one, and there are never more than were wanted at once.
nonisolated final class Seats: @unchecked Sendable {
    static let ringKey = "ring"
    /// As what the plan gives, so that a version from before the seats, put back over this one, finds them all and takes them away
    /// (`PhoneCenter.check`). The sensor's and the pump's reminders in them go with that too.
    private static let name = "\(Notifier.plannedID).seat."
    private static let removals = IOSLine("removals")
    private static let never: TimeInterval = 10 * 365 * 86_400

    private struct Kept: Codable, Equatable {
        /// The seat of each notification that was given to come. It may be shown by now.
        var taken: [String: String] = [:]
        var free: [String] = []
    }

    private let center: any NoteCenter
    private let file: URL?
    /// The ids of what is given as the app ends (`addAtTheEnd`). They are nobody else's seat, so they are known without the file too.
    private let ends: Set<String>
    /// Held while iOS is handed something: all threads' in one order. Nothing that waits for iOS happens under it.
    private let lock = NSRecursiveLock()
    private var kept: Kept
    private var saved: Kept
    /// When each seat was given to somebody last, by this count: an older answer of iOS says nothing of it.
    private var changed: [String: Int] = [:]
    /// The seats whose last change iOS hasn't said it has: what it answers of those may be from before.
    private var unheard: Set<String> = []
    private var count = 0

    init(center: any NoteCenter, file: URL?, ends: Set<String> = []) {
        self.center = center
        self.ends = ends
        self.file = file
        kept =
            file.flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(Kept.self, from: $0) }
            ?? Kept()
        saved = kept
    }

    /// All of them are with iOS before it first waits. One that is to come takes the seat of one of `old`: iOS has the old one until it
    /// has the new one. The rest of `old` goes once iOS has taken all, on a thread of iOS's: also when Sukrara gets no turn any more.
    func add(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) async -> [(any Error)?] {
        guard !requests.isEmpty else { return [] }
        let answers = Answers(requests.count)
        var before: [Int: (seat: String, whose: String?)] = [:]
        let given = Date()
        await withCheckedContinuation { all in
            lock.withLock {
                var old = old.filter { kept.taken[$0] != nil }
                // what was there goes, and iOS hasn't said yet that it did
                let going = unheard.intersection(kept.free)
                let seated = requests.enumerated().map { i, request in
                    guard request.trigger != nil else { return request }
                    let id = request.identifier
                    if let seat = kept.taken[id] { return sit(request, seat) }
                    let whose = old.first
                    if whose != nil { old.removeFirst() }
                    let seat = whose.flatMap { kept.taken.removeValue(forKey: $0) } ?? kept.free.popLast() ?? newSeat()
                    kept.taken[id] = seat
                    before[i] = (seat, whose)
                    return sit(request, seat)
                }
                let left = old
                let now = count
                for (i, request) in seated.enumerated() {
                    let change = changed[request.identifier]
                    center.add(request) { [self] error in
                        heard(request.identifier, change)
                        // it rang before iOS had the empty one. Not once this one's time has come: then it may be this one
                        if error == nil, going.contains(request.identifier),
                            Date() < given.addingTimeInterval(Self.seconds(to: request))
                        {
                            center.removeDelivered([request.identifier])
                        }
                        guard answers.take(error, of: i) else { return }
                        if answers.all.allSatisfy({ $0 == nil }) { takeAway(left, givenUntil: now) }
                        all.resume()
                    }
                }
                // rung in this very moment
                let seats = before.values.filter { $0.whose != nil }.map(\.seat)
                if !seats.isEmpty { center.removeDelivered(seats) }
                save()
            }
        }
        let said = answers.all
        lock.withLock {
            for (i, one) in before where said[i] != nil {
                let id = requests[i].identifier
                guard kept.taken[id] == one.seat else { continue }
                kept.taken[id] = nil
                if let whose = one.whose { kept.taken[whose] = one.seat } else { kept.free.append(one.seat) }
            }
            save()
        }
        return said
    }

    /// The app ends with it, maybe before the iPhone was unlocked after a restart, when the file can't be read: so it takes no seat, for a
    /// free one may be another ring's by now. It has its own id in iOS, one of `ends`. `taken`: on any thread.
    func addAtTheEnd(_ request: UNNotificationRequest, taken: @escaping @Sendable () -> Void) {
        lock.withLock { center.add(request) { _ in taken() } }
    }

    /// What was given to come goes, whether it still waits or is shown by now. Nothing waits for that.
    func takeAway(_ ids: [String]) {
        guard !ids.isEmpty else { return }
        lock.withLock {
            var shown = ids
            for id in ids {
                guard let seat = kept.taken.removeValue(forKey: id) ?? (ends.contains(id) ? id : nil) else { continue }
                empty(seat)
                shown.append(seat)
            }
            center.removeDelivered(shown)
            save()
        }
    }

    /// But not one that was given again since `count` was `last`.
    private func takeAway(_ ids: [String], givenUntil last: Int) {
        lock.withLock {
            takeAway(ids.filter { id in kept.taken[id].map { changed[$0, default: 0] <= last } ?? false })
        }
    }

    /// What is shown goes: posted at once, or come by now.
    func removeDelivered(_ ids: [String]) {
        lock.withLock { center.removeDelivered(ids + ids.compactMap { kept.taken[$0] }) }
    }

    /// Those still to come, by their own ids. What iOS says of the seats is what counts from now on.
    func waiting() async -> [UNNotificationRequest] {
        let (asked, open) = lock.withLock { (count, unheard) }
        let all = await center.pending()
        return lock.withLock {
            let there = Set(all.map(\.identifier))
            let isSaidNow = { [self] (seat: String) in changed[seat, default: 0] <= asked && !open.contains(seat) }
            // the file may be behind (the storage was full, the iPhone lost power): a seat has one ring, the one iOS names
            for request in all where isSaidNow(request.identifier) {
                let ring = Self.ring(of: request)
                for (id, its) in kept.taken where its == request.identifier && id != ring { kept.taken[id] = nil }
            }
            var rings: [UNNotificationRequest] = []
            for request in all {
                let seat = request.identifier
                let ring = Self.ring(of: request)
                if !ring.isEmpty {
                    rings.append(
                        UNNotificationRequest(identifier: ring, content: request.content, trigger: request.trigger))
                }
                guard isSaidNow(seat) else { continue }
                if ring.isEmpty {
                    free(seat)
                } else if let other = kept.taken[ring], other != seat, there.contains(other) {
                    empty(seat)
                } else {
                    kept.free.removeAll { $0 == seat }
                    kept.taken[ring] = seat
                }
            }
            save()
            return rings
        }
    }

    /// Whose notification it is; empty = an empty seat.
    private static func ring(of request: UNNotificationRequest) -> String {
        request.content.userInfo[ringKey] as? String ?? request.identifier
    }

    private static func seconds(to request: UNNotificationRequest) -> TimeInterval {
        (request.trigger as? UNTimeIntervalNotificationTrigger)?.timeInterval ?? 0
    }

    /// None is ever named like one before, also when the file couldn't be read or written: iOS may still have a ring under that one.
    private func newSeat() -> String { Self.name + UUID().uuidString }

    @discardableResult private func change(_ seat: String) -> Int {
        count += 1
        changed[seat] = count
        unheard.insert(seat)
        return count
    }

    /// iOS has it, or refused it.
    private func heard(_ seat: String, _ change: Int?) {
        lock.withLock { if changed[seat] == change { unheard.remove(seat) } }
    }

    private func sit(_ request: UNNotificationRequest, _ seat: String) -> UNNotificationRequest {
        change(seat)
        guard let content = request.content.mutableCopy() as? UNMutableNotificationContent else { return request }
        content.userInfo[Self.ringKey] = request.identifier
        return UNNotificationRequest(identifier: seat, content: content, trigger: request.trigger)
    }

    private func empty(_ seat: String) {
        let mine = change(seat)
        free(seat)
        let content = UNMutableNotificationContent()
        // iOS refuses one without any words
        content.title = "Sukrara"
        content.interruptionLevel = .passive
        content.userInfo = [Self.ringKey: ""]
        center.add(
            UNNotificationRequest(
                identifier: seat, content: content,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: Self.never, repeats: false))
        ) { [self] error in
            heard(seat, mine)
            guard error != nil else {
                // what was there may have rung before iOS had this one
                return lock.withLock { if changed[seat] == mine { center.removeDelivered([seat]) } }
            }
            // notifications aren't allowed, so no alert goes this way that could wait for it. Nobody gets this seat any more: a removal
            // that comes late takes nothing newer
            let isFree = lock.withLock {
                guard let i = kept.free.firstIndex(of: seat) else { return false }
                kept.free.remove(at: i)
                save()
                return true
            }
            if isFree { Self.removals.tell { [center] in center.removeWaiting([seat]) } }
        }
    }

    private func free(_ seat: String) {
        if !kept.free.contains(seat), !ends.contains(seat) { kept.free.append(seat) }
    }

    private func save() {
        guard kept != saved else { return }
        saved = kept
        guard let file, let data = try? JSONEncoder().encode(kept) else { return }
        try? FileManager.default.createDirectory(
            at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: file, options: .atomic)
    }

    /// What iOS said of each request, from any thread.
    private final class Answers: @unchecked Sendable {
        private let lock = NSLock()
        private var said: [(any Error)?]
        private var open: Int

        init(_ count: Int) { (said, open) = (Array(repeating: nil, count: count), count) }

        var all: [(any Error)?] { lock.withLock { said } }

        /// Whether it was the last one.
        func take(_ error: (any Error)?, of i: Int) -> Bool {
            lock.withLock {
                said[i] = error
                open -= 1
                return open == 0
            }
        }
    }
}
