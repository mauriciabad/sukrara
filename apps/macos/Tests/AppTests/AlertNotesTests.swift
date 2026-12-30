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
    /// Alert timelines (`Scenario.some`, by hand all of them) twice, with somebody listening and with nobody: what rings and shows, what is kept, what the system is given
    /// to ring by itself and when the alerts look again are the same at every moment. As on a Mac, and as on an iPhone that is started
    /// again after every moment.
    @Test(arguments: Scenario.some(), [false, true])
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
    /// in the order they come; what has no order (a dictionary) is put in one.
    private struct Words {
        private var ids: [String: Int] = [:]

        mutating func of(_ saw: [ScenarioSaw], _ left: AlertPathDevice.Left, _ plan: String) throws -> String {
            let kept = Self.ordered(try JSONSerialization.jsonObject(with: JSONEncoder().encode(left.kept)))
            let first = counted(
                "saw \(saw)\nkept \(kept)\nwake \(String(describing: left.wake))\nplan \(plan)\nscreen ")
            // in an order that no id decides
            return first + left.screen.map { counted("\($0.key): \($0.value)") }.sorted().joined(separator: "\n")
        }

        /// JSON in words. A dictionary whose keys aren't text is written as a list, key and value by turns, in the order of its hashes.
        private static func ordered(_ value: Any) -> String {
            if let all = value as? [String: Any] {
                return "{"
                    + all.sorted { $0.key < $1.key }.map { "\($0.key): \(ordered($0.value))" }.joined(separator: ", ")
                    + "}"
            }
            guard let list = value as? [Any] else { return "\(value)" }
            let turns = stride(from: 0, to: list.count, by: 2)
            guard !list.isEmpty, list.count.isMultiple(of: 2),
                turns.allSatisfy({ list[$0] is String && !(list[$0 + 1] is String) })
            else { return "[" + list.map(ordered).joined(separator: ", ") + "]" }
            return "{" + turns.map { "\(list[$0]): \(ordered(list[$0 + 1]))" }.sorted().joined(separator: ", ") + "}"
        }

        /// By hand: an expression would look at every letter of every moment for minutes.
        private mutating func counted(_ text: String) -> String {
            var out = ""
            for word in text.split(omittingEmptySubsequences: false, whereSeparator: { !$0.isLetter && !$0.isNumber }) {
                if word.startIndex > text.startIndex { out.append(text[text.index(before: word.startIndex)]) }
                guard word.utf8.count == 16, word.utf8.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) })
                else {
                    out += word
                    continue
                }
                let n = ids[String(word)] ?? ids.count + 1
                ids[String(word)] = n
                out += "alert \(n)"
            }
            return out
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
