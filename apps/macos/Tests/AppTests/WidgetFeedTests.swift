// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import SukraraApp

struct WidgetFeedTests {
    let start = Date(timeIntervalSince1970: 1_800_000_000)
    let following = "following"

    @Test func reloadOnlyForVisibleChangesAndAtMostEveryFiveMinutes() {
        var policy = WidgetReloadPolicy()
        let first = WidgetReloadPolicy.Shown(value: "120", state: following)
        #expect(policy.decide(first, now: start) == .now)
        policy.didReload(first, now: start)
        #expect(policy.decide(first, now: start.addingTimeInterval(60)) == .none)  // nothing new
        let next = WidgetReloadPolicy.Shown(value: "125", state: following)
        #expect(policy.decide(next, now: start.addingTimeInterval(60)) == .at(start.addingTimeInterval(300)))
        #expect(policy.decide(next, now: start.addingTimeInterval(301)) == .now)
        // A state change (stopped following, broken, …) reloads at once.
        let stopped = WidgetReloadPolicy.Shown(value: "—", state: "notFollowing")
        #expect(policy.decide(stopped, now: start.addingTimeInterval(61)) == .now)
    }

    /// A pump card's visible state (docs/54 G7): a stop or a mode reloads at once, a new active insulin rides the
    /// 5-minute deferral, the pump's times (its age, a ring's minutes) never reload: the timeline ages them.
    @Test func thePumpReloadsOnlyWhatItShows() {
        let t: Int64 = 1_800_000_000
        let p = PumpCard(t: t, iob: 2.4, rate: 0.8)
        #expect(WidgetReloadPolicy.pump(nil) == ("", ""))
        let base = WidgetReloadPolicy.pump(p)
        // the same pump heard a minute later, its ring a minute shorter: nothing to reload for
        var later = p
        later.t = t + 60
        later.states = []
        #expect(WidgetReloadPolicy.pump(later) == base)
        var paused = p
        paused.flow = .paused
        paused.states = [PumpCard.State(.paused, since: t, end: t + 1800)]
        #expect(WidgetReloadPolicy.pump(paused).state != base.state)
        var shorter = paused
        shorter.states = [PumpCard.State(.paused, since: t, end: t + 600)]
        #expect(WidgetReloadPolicy.pump(shorter) == WidgetReloadPolicy.pump(paused))
        var more = p
        more.iob = 3.1
        #expect(WidgetReloadPolicy.pump(more).state == base.state)
        #expect(WidgetReloadPolicy.pump(more).value != base.value)
        // as the policy sees it: the stop at once, the new amount deferred
        var policy = WidgetReloadPolicy()
        let first = WidgetReloadPolicy.Shown(value: "120" + base.value, state: following + base.state)
        policy.didReload(first, now: start)
        let stop = WidgetReloadPolicy.pump(paused)
        #expect(
            policy.decide(
                .init(value: "120" + stop.value, state: following + stop.state), now: start.addingTimeInterval(60))
                == .now)
        let amount = WidgetReloadPolicy.pump(more)
        #expect(
            policy.decide(
                .init(value: "120" + amount.value, state: following + amount.state), now: start.addingTimeInterval(60))
                == .at(start.addingTimeInterval(300)))
    }

    /// #388: a fall's end moves with every reading. It reloads when the badge comes and goes, and with the value every 5 min.
    @Test func aFallReloadsNoMoreThanItsValues() {
        let t0 = Date(timeIntervalSince1970: 1_800_000_000)
        var policy = WidgetReloadPolicy()
        var reloads = 0
        func read(_ minute: Int, _ alerts: CardAlerts) {
            let now = t0.addingTimeInterval(Double(minute * 60))
            let shown = WidgetReloadPolicy.Shown(value: "\(230 - minute)", state: WidgetReloadPolicy.badge(alerts))
            guard policy.decide(shown, now: now) == .now else { return }
            policy.didReload(shown, now: now)
            reloads += 1
        }
        read(0, CardAlerts(status: .needed(.high)))
        #expect(reloads == 1)
        for minute in 1...20 {
            let end = t0.addingTimeInterval(Double(1500 + minute % 3 * 60)).timeIntervalSince1970
            var fall = CardAlerts(status: .paused(.high, until: end))
            fall.byTrend = true
            read(minute, fall)
        }
        #expect(reloads == 5)  // the badge at minute 1, then the value at 6, 11 and 16
        read(21, CardAlerts(status: .needed(.high)))
        #expect(reloads == 6)
        // a Mute, and a changed one, at once
        for minutes in [30.0, 60] {
            let end = t0.addingTimeInterval(minutes * 60).timeIntervalSince1970
            read(22, CardAlerts(status: .paused(.high, until: end)))
        }
        #expect(reloads == 8)
    }

    /// #388: a Mac that mirrors the wearer's alerts loses the connection in the middle of a fall. The minutes end with the readings, in
    /// the panel and in the widget, with no reading and nothing else to wake it.
    @Test func aFallsMinutesEndWithTheReadingsOnAMirroringMac() async throws {
        let file = FileManager.default.temporaryDirectory.appending(
            path: "sukrara-widget-\(UUID().uuidString)/glucose.json")
        defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
        let clock = FakeClock(start)
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        alerts.setMirroring(true)
        let plan = LaunchPlan(mode: .test, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(
            plan: plan, clock: clock, alerts: alerts, widget: WidgetFeed(file: file, clock: clock, reload: { _ in }))
        func widget() throws -> AlertStatus? { WidgetSnapshot.decode(try Data(contentsOf: file))?.data.alerts.status }

        let falling = [240, 236, 232, 228, 224].enumerated().map { i, v in
            Reading(t: start.addingTimeInterval(Double(i - 4) * 60), mgdl: v)
        }
        clock.advance(by: 150)
        model.apply(readings: falling)
        model.feedWidget()
        let end = AlertStatus.paused(.high, until: start.timeIntervalSince1970 + 11 * 60)
        #expect(model.cardAlerts.status == end)
        #expect(try widget() == end)
        // a second later the last reading is too old for a trend: the model wakes by itself
        clock.advance(by: 1)
        for _ in 0..<500 where model.cardAlerts.status == end { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(model.cardAlerts.status == .needed(.high))
        #expect(try widget() == .needed(.high))
    }

    @Test func feedWritesTheSnapshotAndCountsReloads() throws {
        let file = FileManager.default.temporaryDirectory.appending(
            path: "sukrara-widget-\(UUID().uuidString)/glucose.json")
        let clock = FakeClock(start)
        var reloaded: [[String]] = []
        let feed = WidgetFeed(file: file, clock: clock, reload: { reloaded.append($0) })
        let data = CardData(
            readings: [GraphReading(t: start.timeIntervalSince1970, v: 120)], now: start.timeIntervalSince1970)
        let snapshot = WidgetSnapshot(
            writtenAt: start.timeIntervalSince1970, data: data, config: GraphConfig(), unit: .mgdl)
        feed.update(snapshot, shown: .init(value: "120", state: following))
        feed.update(snapshot, shown: .init(value: "120", state: following))
        #expect(WidgetSnapshot.decode(try Data(contentsOf: file)) == snapshot)
        #expect(reloaded == [SukraraIDs.WidgetKind.all])
        #expect(feed.reloadCount == 1)
    }

    @Test func noAppGroupContainerIsAnIssueNotNoData() {
        let feed = WidgetFeed(file: nil, reload: { _ in })
        #expect(feed.issue != nil)
    }
}
