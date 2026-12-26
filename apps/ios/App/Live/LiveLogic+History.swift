// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraAlerts
import SukraraCore

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `HistoryAsks` (Model/Logic+History.swift).

/// History and past alerts: in the hub.
final class HistoryPart: HubPart, HistoryAsks {
    private unowned let hub: LiveLogic
    private let door: HistoryDoor

    init(_ hub: LiveLogic, _ door: HistoryDoor) {
        (self.hub, self.door) = (hub, door)
        door.hub = self
        hub.fileDesk?.engine = androids(hub)
        if let lender = hub.desk as? any LendsCareLink {
            hub.fileDesk?.fill(from: lender, file: hub.files.careLinkDays)
        }
        door.pastAlerts = PastAlerts(hub.files.pastAlerts, clock: hub.clock, hold: hub.hold)
        door.sensorCalendar = SensorCalendar(
            hub.files.sensorCalendar, calendar: Self.calendar(hub.isMadeUp), clock: hub.clock)
    }

    /// Made-up sensors never come into a person's calendar, nor does anything of a test on a Mac.
    private static func calendar(_ isMadeUp: Bool) -> any CalendarAdding {
        #if os(iOS)
            if !isMadeUp { return PhoneCalendar() }
        #endif
        return NoCalendar()
    }

    /// Android's import, where its Kotlin is built in. `TIDEPOOL_URL`: a debug build and a simulator ask only a made-up service.
    private func androids(_ hub: LiveLogic) -> (any HistoryEngine)? {
        #if canImport(SukraraKotlin)
            #if DEBUG
                let isDebug = true
            #else
                let isDebug = false
            #endif
            #if targetEnvironment(simulator)
                let isSimulator = true
            #else
                let isSimulator = false
            #endif
            let line = Logger(subsystem: SukraraIDs.appBundleID, category: "import")
            return KotlinHistory(
                .of(
                    isMadeUp: hub.isMadeUp, isDebug: isDebug, isSimulator: isSimulator,
                    url: ProcessInfo.processInfo.environment["TIDEPOOL_URL"]),
                version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0",
                clock: hub.clock,
                account: { [weak hub] in (hub?.parts.sending.uploads.tidepool as? KotlinTidepool)?.engine },
                log: { line.notice("\($0, privacy: .public)") })
        #else
            return nil
        #endif
    }

    func begin() async { hub.alerts.onNote = { [weak self] in self?.note($0) } }

    /// A line of the last day's alerts, about whoever's glucose is open.
    func note(_ line: AlertNote) {
        door.pastAlerts?.isAbout(hub.history?.id)
        door.pastAlerts?.add(line)
    }

    private var whose = Whose.yours

    func heard(_ fact: Fact) {
        switch fact {
        case .glucose(let now):
            whose = now.whose
            door.pastAlerts?.isAbout(now.history)
            if whose == .theirs { door.sensorCalendar?.sensor(nil) }
        // only a sensor of one's own
        case .sensor(let now): door.sensorCalendar?.sensor(whose == .yours ? now : nil)
        default: break
        }
    }

    func cameToFront() { door.sensorCalendar?.look() }

    // iOS may stop Sukrara right after
    func woken() async { await door.pastAlerts?.settled() }
    func wentAway() async { await door.pastAlerts?.settled() }
}
