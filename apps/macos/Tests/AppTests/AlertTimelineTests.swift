// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraTesting
import Testing

/// Every alert timeline (`contracts/alerts/scenarios`, SPEC §7) through the Mac's whole path (#385): the controller, the
/// notifier and the answers on a notification, with a restart that is a real one, as Android's `AlertRuntimeTest`. Her own Mac
/// and one that follows her are each a device of it. Expectations never change without the owner's OK (CLAUDE.md).
@Suite struct AlertTimelineTests {
    @Test(arguments: Scenario.all())
    func timeline(_ sc: Scenario) throws {
        let diffs = try runScenario(sc) { AlertPathDevice($0, $1, at: $2) }
        #expect(diffs.isEmpty, "\(sc.description)\n\(diffs.joined(separator: "\n"))")
    }

    /// The same with Sukrara ended and opened again after every moment: the same rings, and nothing on screen older than it was.
    @Test(arguments: Scenario.all())
    func timelineWithARestartAfterEveryMoment(_ sc: Scenario) throws {
        let diffs = try runScenario(sc) { AlertPathDevice($0, $1, at: $2, restarts: true) }
        #expect(diffs.isEmpty, "\(sc.description)\n\(diffs.joined(separator: "\n"))")
    }
}
