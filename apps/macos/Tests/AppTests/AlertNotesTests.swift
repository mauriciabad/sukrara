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
        let rang = heard.contains { step in step.saw.contains { if case .rang = $0 { true } else { false } } }
        #expect(!rang || lines > 0, "\(sc.description)")
    }

    private struct Step: Equatable {
        var saw: [ScenarioSaw]
        var left: AlertPathDevice.Left
        var plan: String
    }

    private final class Watched: ScenarioDevice {
        private(set) var steps: [Step] = []
        private let device: AlertPathDevice
        private var plan = ""

        init(_ device: AlertPathDevice) {
            self.device = device
            device.onPlan { [unowned self] in plan = "\($0)" }
        }

        private func note(_ saw: [ScenarioSaw]) -> [ScenarioSaw] {
            steps.append(Step(saw: saw, left: device.left, plan: plan))
            return saw
        }
        func hear(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
            note(try device.hear(input, now: now, monotonic: monotonic))
        }
        func settle(now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
            note(try device.settle(now: now, monotonic: monotonic))
        }
        func nextCheck(after now: Date) -> Date? { device.nextCheck(after: now) }
    }

    private func play(_ sc: Scenario, _ isPhone: Bool, onNote: ((AlertNote) -> Void)?) async throws -> [Step] {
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
