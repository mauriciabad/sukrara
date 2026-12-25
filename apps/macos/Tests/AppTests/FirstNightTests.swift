// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// SPEC §1 "The first night" (#405): the shared cases, and when the Mac settles what an earlier version stored.
@Suite struct FirstNightTests {
    @Test func everyCaseOfTheContract() throws {
        let (cases, faults) = try FirstNight.run { own, theirs in
            own.inUse(
                from: .wearer, wearer: try #require(WearerSettings(json: #"{"alerts":\#(theirs)}"#, wearer: "Ana")))
        }
        #expect(cases >= 24)
        #expect(faults == [])
    }

    /// An earlier version's settings: a very low without the alarm by day, no data off, no word on the night.
    private static let before = Data(
        #"{"v":1,"alerts":{"very_low":{"alarm":false},"no_data":{"on":false}},"night":{"on":false}}"#.utf8)
    private static let following = LinkState.following(wearer: "Ana", canWrite: false)

    private func theirNight(on: Bool) throws -> WearerSettings {
        try #require(WearerSettings(json: #"{"alerts":{"night":{"on":\#(on)}}}"#, wearer: "Ana"))
    }

    private func settings(_ stored: Data = before) -> SettingsModel {
        let store = scratchStore()
        store.set(stored, for: MacSettings.alerts)
        return SettingsModel(store: store, follow: FollowModel(status: .notFollowing, actions: nil), version: "0")
    }

    @Test func anUpdateInTheWearersNightIsAsLoudAsBefore() throws {
        let m = settings()
        m.settleNight(Self.following, try theirNight(on: true))
        let night = m.alerts.settings.night
        #expect(night.set == true && night[.veryLow].alarm && night[.noData].on)
        // the next start does nothing, whatever the day is by then
        m.alerts.update { $0[.low].alarm = true }
        m.settleNight(Self.following, try theirNight(on: true))
        #expect(m.alerts.settings.night == night)
    }

    @Test func anUpdateAnywhereElseHasNoNight() throws {
        let own = settings()
        own.settingsFrom = .custom
        own.settleNight(Self.following, try theirNight(on: true))
        let theirsOff = settings()
        theirsOff.settleNight(Self.following, try theirNight(on: false))
        let joining = settings()
        joining.settleNight(.joining, nil)
        for m in [own, theirsOff, joining] {
            #expect(m.alerts.settings.night.set == false)
            m.alerts.update { $0.turnNight(on: true) }
            #expect(!m.alerts.settings.night[.noData].on && !m.alerts.settings.night[.veryLow].alarm)
        }
    }

    /// Until the follow is read nobody knows whether this Mac is in the wearer's night: nothing is said yet.
    @Test func nothingIsSaidBeforeTheFollowIsRead() throws {
        let m = settings()
        m.settleNight(.notFollowing, nil)
        m.settleNight(Self.following, nil)
        #expect(m.alerts.settings.night.set == nil)
        m.settleNight(Self.following, try theirNight(on: true))
        #expect(m.alerts.settings.night[.noData].on)
    }

    /// Settings that can't be read stay as they are, for *Reset Alert Settings*.
    @Test func unreadableSettingsAreLeftAlone() throws {
        let damaged = Data("not json".utf8)
        let store = scratchStore()
        store.set(damaged, for: MacSettings.alerts)
        let m = SettingsModel(store: store, follow: FollowModel(status: .notFollowing, actions: nil), version: "0")
        m.settleNight(Self.following, try theirNight(on: true))
        #expect(m.alerts.readError && store.value(MacSettings.alerts) == damaged)
        let old = settings()
        old.store.set(damaged, for: MacSettings.alerts)
        old.alerts.reload()
        old.settleNight(Self.following, try theirNight(on: true))
        #expect(old.alerts.readError && old.store.value(MacSettings.alerts) == damaged)
    }

    /// *Copy Ana's settings*: a night that nobody ever set isn't made by it; one that is on there comes with its levels.
    @Test func copyingTheirSettings() throws {
        let m = settings(AlertSettings().encoded())
        m.wearer = try theirNight(on: false)
        m.copyWearer()
        #expect(!m.alerts.settings.night.isSet)
        let night = #"{"on":true,"alerts":{"low":{"on":true,"mgdl":85,"repeatMin":10}}}"#
        let theirs = settings(AlertSettings().encoded())
        theirs.wearer = WearerSettings(json: #"{"alerts":{"night":\#(night)}}"#, wearer: "Ana")
        theirs.copyWearer()
        #expect(theirs.alerts.settings.night.on && theirs.alerts.settings.night[.low].threshold == 85)
    }
}
