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
    func timeline(_ sc: Scenario) async throws {
        let diffs = try await runScenario(sc) { AlertPathDevice($0, $1, at: $2) }
        #expect(diffs == Self.asksFirst[sc.title] ?? [], "\(sc.description)\n\(diffs.joined(separator: "\n"))")
    }

    /// The same with Sukrara ended and opened again after every moment: the same rings, nothing rings again (what was up comes back
    /// without sound, SPEC §1), and nothing on screen is older than it was.
    @Test(arguments: Scenario.all())
    func timelineWithARestartAfterEveryMoment(_ sc: Scenario) async throws {
        let diffs = try await runScenario(sc) { AlertPathDevice($0, $1, at: $2, restarts: true) }
        let known = Self.goneSooner[sc.title] ?? Self.asksFirst[sc.title] ?? []
        #expect(diffs == known, "\(sc.description)\n\(diffs.joined(separator: "\n"))")
    }

    /// Opened again, a Mac asks its source before it says that nothing comes, which no timeline has (SPEC §1 "A source that must
    /// be asked").
    static let asksFirst: [String: [String]] = [
        "A No data without repeats, the app gone for over five minutes: it rings once more, as readings may have come and stopped again":
            [
                "minute 40: expected [clear no_data, No glucose data], got [clear no_data]",
                "minute 42: expected [nothing], got [No glucose data]",
            ]
    ]

    /// All a restart changes: these four alerts leave the screen one reading sooner. None of them rings more, or less.
    static let goneSooner: [String: [String]] = [
        // the last reading was sent again with a milder value, which counts from the next reading on: a restart knows no other
        "Readings that arrive out of order (an older one after a newer one) never clear or repeat an alert by themselves":
            ["minute 7: expected [nothing], got [clear low]", "minute 8: expected [clear low], got [nothing]"],
        "The newest reading corrected back into range: the alert stays until the next reading, with no new ring":
            [
                "minute 6: expected [nothing], got [clear very_low]",
                "minute 7: expected [clear very_low], got [nothing]",
            ],
        // only on her own phone: a rising very low has rung, so its repeats wait, and it goes with whatever the rules hear next
        "Mute all ending during a rise: the episode's first very low still alerts, the low after it waits":
            [
                "minute 5: expected [Very low glucose], got [Very low glucose, clear very_low]",
                "minute 6: expected [clear very_low], got [nothing]",
            ],
        "The escalation from low to very low is never held, its repeats are (the wearer's phone)":
            [
                "minute 4: expected [Very low glucose], got [Very low glucose, clear very_low]",
                "minute 5: expected [clear very_low], got [nothing]",
            ],
    ]
}
