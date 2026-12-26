// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
@preconcurrency import UserNotifications

/// The iPhone was started (an update in the night, an empty battery) and not unlocked yet. All that Sukrara keeps is locked until
/// then, so it reads no sensor and warns of nothing. Apple's paper says it isn't started for a sensor either (TN3115); Loop, Trio
/// and LoopFollow saw their apps started all the same. If it is, a notice without a sound says what helps, and every such start is
/// written down for the Sensor Log: what iOS really does decides whether more can be built on it.
///
/// One small file is left readable for that. It has no glucose, no name and no key.
final class LockedStart {
    nonisolated static let id = "app.mauri.sukrara.locked"

    nonisolated struct Kept: Codable, Equatable, Sendable {
        /// This iPhone reads a sensor, and its person counts on the alerts.
        var isCountedOn = false
        /// The notice of this restart is out.
        var isSaid = false
        var starts: [Date] = []
    }

    private let file: URL
    private let system: any SystemRings
    private let clock: any TimeSource
    private(set) var kept: Kept

    init(paths: SukraraPaths, system: any SystemRings, clock: any TimeSource = SystemClock()) {
        file = paths.appSupport.appending(path: "before-unlock.json", directoryHint: .notDirectory)
        self.system = system
        self.clock = clock
        kept = (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(Kept.self, from: $0) } ?? Kept()
    }

    /// Nothing joins one that can't be read: how things stand is said anew with every look, and the starts are only counted.
    private func keep(_ new: Kept) {
        guard new != kept, let data = try? JSONEncoder().encode(new) else { return }
        try? FileManager.default.createDirectory(
            at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        #if os(iOS)
            let how: Data.WritingOptions = [.atomic, .noFileProtection]
        #else
            let how: Data.WritingOptions = [.atomic]
        #endif
        guard (try? data.write(to: file, options: how)) != nil else { return }
        kept = new
    }

    /// While the iPhone is unlocked, or was once: how things stand, for a restart that may come at any time.
    func stands(_ facts: OutsideFacts) {
        var new = kept
        new.isCountedOn =
            facts.ownSensor && facts.alerts.rules.on && facts.sensor.map { $0.endedAt == nil } ?? false
        keep(new)
    }

    /// Nothing can be read: the app ends once this comes back.
    func startedLocked() {
        var new = kept
        new.starts = Array(new.starts.suffix(199)) + [clock.now]
        let says = kept.isCountedOn && !kept.isSaid
        new.isSaid = kept.isSaid || says
        keep(new)
        guard says else { return }
        let content = UNMutableNotificationContent()
        content.title = String(localized: .running("Unlock your iPhone to get readings again"))
        content.body = String(
            localized: .running(
                "It restarted. Until you unlock it Sukrara can't read your sensor or warn you of a low."))
        content.interruptionLevel = .passive
        system.addAtTheEnd(
            UNNotificationRequest(
                identifier: Self.id, content: content,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: 1, repeats: false)))
    }

    /// Everything can be read again. What to write into the Sensor Log; nil = iOS never started Sukrara before the unlock.
    func unlocked() -> String? {
        guard let first = kept.starts.first, let last = kept.starts.last else { return nil }
        system.removeWaiting([Self.id])
        system.removeDelivered([Self.id])
        let count = kept.starts.count
        var new = kept
        (new.starts, new.isSaid) = ([], false)
        keep(new)
        return
            "iOS started Sukrara \(count) × before the iPhone was unlocked: first \(Clock.time(first)), last \(Clock.time(last))"
    }
}
