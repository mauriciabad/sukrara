// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// Settings › Alerts: each alert's summary line and Send Test Alert.
@Suite struct AlertsPaneTests {
    @Test func summarySaysWhatApplies() {
        var s = AlertSettings()
        #expect(AlertsRangesPane.summary(.low, s, unit: .mgdl) == "Below 70 mg/dL · every 5 min · Quest")
        #expect(AlertsRangesPane.summary(.veryLow, s, unit: .mgdl).hasSuffix("like an alarm"))
        s[.high].on = false
        s[.high].repeatMin = 0
        s.sounds.kinds[AlertKind.high.rawValue] = "none"
        #expect(AlertsRangesPane.summary(.high, s, unit: .mgdl) == "Off · From 180 mg/dL · once · silent")
        #expect(AlertsRangesPane.summary(.noData, s, unit: .mgdl).hasPrefix("After 20 min without data"))
        #expect(AlertsRangesPane.summary(.low, s, unit: .mmol).hasPrefix(here("Below 3.9 mmol/L")))
    }

    /// A quiet rule's row says its length once (never under the switch as another row): "For 1 h", or Off.
    @Test func quietRowSummarySaysTheLengthOrOff() {
        var s = AlertSettings()
        #expect(QuietRuleKind.afterInsulin.summary(s.muteAfterInsulin) == "For 1 h")
        #expect(QuietRuleKind.afterCarbs.summary(s.muteAfterCarbs) == "For 15 min")
        #expect(QuietRuleKind.fallingHigh.summary(s.muteFallingHigh) == "Back in range within 20 min")
        s.muteRisingLow.on = false
        #expect(QuietRuleKind.risingLow.summary(s.muteRisingLow) == "Off")
        for q in QuietRuleKind.allCases { #expect(q.format != nil, "\(q) has a number format") }
        #expect(QuietRuleKind.allCases.map { $0.minutesLabel }.filter { $0 == "Back in range within" }.count == 2)
    }

    /// *Wait while the number repeats* says what it does with this Mac's own *No data* time; from 45 min on
    /// *Sensor ended* alone waits (SPEC §10).
    @Test func theSameNumberSwitchSaysWhatItDoes() {
        let on = SameNumberSection.explanation(on: true, min: 20)
        #expect(
            on.contains("about 45 min")
                && on.hasSuffix("After 20 min there is a silent notice. Sensor ended waits as long")
        )
        let off = "Rings after 20 min, also when their glucose is steady. Sensor ended doesn't wait either"
        #expect(SameNumberSection.explanation(on: false, min: 20) == off)
        let ended = "Only Sensor ended waits, up to about 45 min after the last reading"
        #expect(SameNumberSection.explanation(on: true, min: 45) == ended)
        #expect(SameNumberSection.explanation(on: true, min: 20, rings: false) == ended)
        #expect(SameNumberSection.explanation(on: false, min: 20, rings: false) == "Sensor ended doesn't wait")
    }

    /// The test alert goes through the notifier as its own notification; the engine and its mutes don't see it.
    @Test func sendTestAlertPostsATestOnly() {
        let notifier = RecordingNotifier()
        let c = AlertController(
            settings: AlertSettings(), clock: FakeClock(), store: MemoryAlertStore(), notifier: notifier,
            wake: RecordingWake())
        c.sendTest(.low)
        #expect(notifier.tests == [.low])
        #expect(notifier.calls.isEmpty)
        #expect(c.ui == .idle)
        let f = Notifier.testFiring(.low, threshold: 70, at: Date())
        #expect(f.kind == .low && (f.reading?.mgdl ?? 99) < 70)
        let nd = Notifier.testFiring(.noData, threshold: 20, at: Date())
        #expect(nd.reading.map { Date().timeIntervalSince($0.at) > 20 * 60 } == true)
    }

    /// #364: three test alerts, all silent, and Settings only said *Sent*. After the button it says what holds one back,
    /// the most complete silence first.
    @Test func aTestAlertSaysWhatKeepsItSilent() {
        func hold(_ p: NotificationPermission, _ pack: String = "quest", off: Bool = false) -> TestAlertHold? {
            .of(permission: p, pack: pack, macSoundOff: off)
        }
        let sound = NotificationPermission.quiet([NotificationPermission.sound])
        #expect(hold(.allowed) == nil)
        #expect(hold(.allowed, "system") == nil)
        #expect(hold(sound, "none", off: true) == .notifications(sound))
        #expect(hold(.allowed, "none", off: true) == .noSound)
        #expect(hold(.allowed, off: true) == .macSound)
        #expect(hold(sound)?.title == "Alert sounds are off: alerts may go unnoticed.")
        for off in [NotificationPermission.denied, .notAsked] {
            #expect(hold(off)?.title == "Notifications are off: alerts can't reach you.")
        }
    }

    /// The row reads the alert's own sound, and what macOS allows now: put right, it goes.
    @Test func theTestAlertFollowsTheSettings() {
        let m = SettingsModel(
            store: InMemorySettingsStore(), follow: FollowModel(status: .notFollowing, actions: nil, macName: "Mac"),
            version: "0")
        #expect(m.testAlertHold(.low) == nil)
        m.alerts.update { $0.sounds.kinds[AlertKind.low.rawValue] = "none" }
        #expect(m.testAlertHold(.low) == .noSound)
        #expect(m.testAlertHold(.high) == nil)
        // hidden in the panel on purpose: still said here, where it was asked
        m.notifications = .quiet([NotificationPermission.sound])
        m.quietHidden = [NotificationPermission.sound]
        #expect(m.quietWarningHidden && m.testAlertHold(.high) == .notifications(m.notifications))
        m.notifications = .allowed
        #expect(m.testAlertHold(.high) == nil)
    }

    /// An output that doesn't tell its volume is never called off.
    @Test func theMacsSoundIsOffOnlyWhenItSaysSo() {
        #expect(MacSound.isOff(muted: true, volume: 0.5))
        #expect(MacSound.isOff(muted: false, volume: 0))
        #expect(!MacSound.isOff(muted: false, volume: 0.05))
        #expect(!MacSound.isOff(muted: nil, volume: nil))
    }
}
