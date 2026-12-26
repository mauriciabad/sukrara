// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// The lines for an iPhone's *Last 24 Hours* (`AlertController.onNote`) only listen.
@Suite struct AlertNotesTests {
    /// Every alert timeline twice, with somebody listening and with nobody: what rings and shows, what is kept, what the system is given
    /// to ring by itself and when the alerts look again are the same at every moment. As on a Mac, and as on an iPhone that is started
    /// again after every moment.
    @Test(arguments: Scenario.all(), [false, true])
    func listeningChangesNothing(_ sc: Scenario, _ isPhone: Bool) async throws {
        var lines = 0
        let unheard = try await play(sc, isPhone, onNote: nil)
        let heard = try await play(sc, isPhone) { _ in lines += 1 }
        #expect(unheard.count == heard.count)
        if let n = zip(unheard, heard).enumerated().first(where: { $1.0 != $1.1 })?.offset {
            Issue.record("\(sc.description), step \(n):\nunheard \(unheard[n])\nheard \(heard[n])")
        }
        // and there was something to hear
        let rang = heard.contains { $0.contains("ScenarioSaw.rang(") }
        #expect(!rang || lines > 0, "\(sc.description)")
    }

    /// All that one moment showed, kept, asked for and planned, in words. An alert's id is drawn anew in each run, so ids are counted
    /// in the order they come.
    private struct Words {
        private var ids: [String: Int] = [:]

        mutating func of(_ saw: [ScenarioSaw], _ left: AlertPathDevice.Left, _ plan: String) throws -> String {
            let json = JSONEncoder()
            json.outputFormatting = .sortedKeys
            let kept = String(decoding: try json.encode(left.kept), as: UTF8.self)
            let first = counted(
                "saw \(saw)\nkept \(kept)\nwake \(String(describing: left.wake))\nplan \(plan)\nscreen ")
            // in an order that no id decides
            return first + left.screen.map { counted("\($0.key): \($0.value)") }.sorted().joined(separator: "\n")
        }

        private mutating func counted(_ text: String) -> String {
            text.replacing(#/\b[0-9a-f]{16}\b/#) { found in
                let id = String(found.output)
                if ids[id] == nil { ids[id] = ids.count + 1 }
                return "alert \(ids[id]!)"
            }
        }
    }

    private final class Watched: ScenarioDevice {
        private(set) var steps: [String] = []
        private var words = Words()
        private let device: AlertPathDevice
        private var plan = ""

        init(_ device: AlertPathDevice) {
            self.device = device
            device.onPlan { [unowned self] in plan = "\($0)" }
        }

        private func note(_ saw: [ScenarioSaw]) throws -> [ScenarioSaw] {
            steps.append(try words.of(saw, device.left, plan))
            return saw
        }
        func hear(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
            try note(device.hear(input, now: now, monotonic: monotonic))
        }
        func settle(now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
            try note(device.settle(now: now, monotonic: monotonic))
        }
        func nextCheck(after now: Date) -> Date? { device.nextCheck(after: now) }
    }

    private func play(_ sc: Scenario, _ isPhone: Bool, onNote: ((AlertNote) -> Void)?) async throws -> [String] {
        var devices: [Watched] = []
        _ = try await runScenario(sc) { role, settings, now in
            let device = Watched(
                AlertPathDevice(role, settings, at: now, restarts: isPhone, plansAhead: isPhone, onNote: onNote))
            devices.append(device)
            return device
        }
        return devices.flatMap(\.steps)
    }

    /// The alert is there before its line: whatever a listener does with a line, no alert waits for it.
    @Test func theAlertComesBeforeItsLine() {
        let clock = FakeClock(), notifier = RecordingNotifier()
        let c = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier,
            wake: RecordingWake())
        func rung() -> Int {
            notifier.calls.count { if case .post(_, _, true, _) = $0 { true } else { false } }
        }
        var heard: [(what: AlertNote.What, rung: Int)] = []
        c.onNote = { heard.append(($0.what, rung())) }
        c.reading(Reading(t: clock.now, mgdl: 60))
        #expect(heard.map(\.what) == [.fired])
        #expect(heard.map(\.rung) == [1])
        // a Mute all that ends lets the low ring first, and is told after it
        c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
        heard = []
        clock.advance(by: 660)
        c.reading(Reading(t: clock.now, mgdl: 60))
        #expect(heard.first?.what == .allBack)
        #expect(heard.first?.rung == rung())
    }

    /// Nobody lists them on a Mac: they don't pile up.
    @Test func unheardLinesDontPileUp() {
        let clock = FakeClock()
        let c = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        for _ in 0..<60 {
            c.perform(.muteAll(until: clock.now.addingTimeInterval(600)))
            c.perform(.unmuteAll)
        }
        var heard = 0
        c.onNote = { _ in heard += 1 }
        #expect(heard == 50)
    }
}
