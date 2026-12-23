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
@testable import SukraraGraph

/// The sensor life of a source that doesn't say all of it on the Mac (docs/44 decision 10,
/// contracts/sources/sensor-life.json): a Nightscout site's Sensor Start or the manual start, with the source's wear
/// length, is the card's sensor and the alert rules' sensor window; whatever the Mac reads takes them.
@Suite struct AppModelSensorLifeTests {
    let suite = AppModelNightscoutTests()

    var now: TimeInterval { suite.clock.now.timeIntervalSince1970 }

    func alerts() -> AlertController {
        AlertController(
            settings: AlertSettings(), clock: suite.clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
    }

    /// The model reading a site whose Sensor Start was `sensorAgo` ago (negative: ahead of now, so none), readings 40
    /// min old, with `settings`.
    func run(
        sensorAgo: TimeInterval, settings: SensorLifeSettings, alerts: AlertController? = nil
    ) async -> (AppModel, URL) {
        let (model, dir) = suite.model(suite.sensorSite(sensorAgo: sensorAgo, readingAgo: 40 * 60), alerts: alerts)
        model.sensorLifeSettings = settings
        model.run()
        model.sourceKind = .nightscout
        model.nightscoutConfig = NightscoutConfig(
            site: AppModelNightscoutTests.site, secret: AppModelNightscoutTests.token)
        await suite.until { !model.readings.isEmpty }
        return (model, dir)
    }

    func settings(wearDays: Double = 15, manualAgo: TimeInterval? = nil) -> SensorLifeSettings {
        SensorLifeSettings(
            wearMin: [.nightscout: wearDays * 1440], manualStart: manualAgo.map { Int(now - $0) } ?? 0)
    }

    @Test func aManualStartIsTheSensorOfASiteWithoutOne() async {
        let (model, dir) = await run(sensorAgo: -3600, settings: settings(wearDays: 10, manualAgo: 2 * 86_400))
        defer { try? FileManager.default.removeItem(at: dir) }
        let start = TimeInterval(Int(now - 2 * 86_400))
        #expect(model.sensor?.start == start)
        #expect(model.sensor?.end == start + 10 * 86_400)
        #expect(model.sourceSensor?.from == .manual)
        await model.stop()
    }

    @Test func aManualStartAheadOfNowIsIgnoredAndNoDataRings() async {
        let alerts = alerts()
        let (model, dir) = await run(sensorAgo: -3600, settings: settings(manualAgo: -600), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        #expect(model.sensor == nil)
        suite.clock.advance(by: 60)
        alerts.tick()
        #expect(alerts.ui.active[.noData] != nil)
        await model.stop()
    }

    @Test func aLengthThatEndsTheManualSensorKeepsNoDataQuiet() async {
        let alerts = alerts()
        let (model, dir) = await run(
            sensorAgo: -3600, settings: settings(wearDays: 14, manualAgo: 15 * 86_400), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        #expect(model.sensor.map { $0.end < now } == true)
        suite.clock.advance(by: 60)
        alerts.tick()
        #expect(alerts.ui.active[.noData] == nil)
        await model.stop()
    }

    /// This Mac used alone (SPEC §10): no data is quiet by then, so *Sensor ended* is what tells it, once, and not before the
    /// site had 15 min to answer with a reading.
    @Test func aMacAloneSaysOnceThatTheSensorEnded() async {
        let notifier = RecordingNotifier()
        let alerts = AlertController(
            settings: AlertSettings(), clock: suite.clock, store: MemoryAlertStore(), notifier: notifier,
            wake: RecordingWake())
        let (model, dir) = await run(
            sensorAgo: -3600, settings: settings(wearDays: 14, manualAgo: 14 * 86_400 + 600), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        #expect(notifier.endedCalls.isEmpty)
        suite.clock.advance(by: 1000)
        alerts.tick()
        #expect(notifier.endedCalls == [true])
        alerts.tick()
        #expect(notifier.endedCalls == [true])
        await model.stop()
    }

    @Test func aNewerSensorStartFromTheSiteWins() async {
        let (model, dir) = await run(sensorAgo: 30 * 60, settings: settings(manualAgo: 2 * 86_400))
        defer { try? FileManager.default.removeItem(at: dir) }
        await suite.until { model.sourceSensor?.from == .source }
        #expect(model.sensor?.start == now - 30 * 60)
        await model.stop()
    }

    @Test func theWearLengthAppliesToTheSitesStartAtOnce() async {
        let (model, dir) = await run(sensorAgo: 30 * 60, settings: settings())
        defer { try? FileManager.default.removeItem(at: dir) }
        await suite.until { model.sensor != nil }
        let start = now - 30 * 60
        #expect(model.sensor?.end == start + 15 * 86_400)
        model.sensorLifeSettings = settings(wearDays: 10)
        #expect(model.sensor?.end == start + 10 * 86_400)
        await model.stop()
    }

    @Test func anotherSourceClearsTheManualStart() {
        let store = InMemorySettingsStore()
        SourceSpec(kind: .nightscout).store(in: store)
        store.set(1_791_000_000.0, for: MacSettings.manualStart)
        SourceSpec(kind: .nightscout).store(in: store)
        #expect(store.value(MacSettings.manualStart) == 1_791_000_000)  // the same answer keeps it
        SourceSpec(kind: .lanJuggluco).store(in: store)
        #expect(store.value(MacSettings.manualStart) == 0)
    }

    @Test func anotherSiteClearsTheManualStart() {
        let store = InMemorySettingsStore()
        store.set("https://ns.example.org", for: MacSettings.nightscoutURL)
        store.set(1_791_000_000.0, for: MacSettings.manualStart)
        let ns = NightscoutModel(store: store)
        ns.commit("https://ns.example.org")
        #expect(store.value(MacSettings.manualStart) == 1_791_000_000)
        ns.commit("https://other.example.org")
        #expect(store.value(MacSettings.manualStart) == 0)
    }

    /// Settings › Source › *End* (#343): the day, which a wrong length is found by; past it how long ago while readings come,
    /// then *Ended*. A source that has just started has no reading yet: that isn't *Ended*.
    @Test func theEndRowSaysHowLongPastItsEndWhileReadingsCome() {
        let store = InMemorySettingsStore()
        let m = SensorLifeModel(store: store)
        let t: TimeInterval = 1_792_000_000
        m.now = { Date(timeIntervalSince1970: t) }
        #expect(m.endText(.nightscout) == "Not known")
        func row(ends: TimeInterval, newest: TimeInterval?) -> String {
            store.set(t + ends - 15 * 86_400, for: MacSettings.manualStart)
            m.latest = { newest.map { t - $0 } }
            return m.endText(.nightscout)
        }
        func day(_ ends: TimeInterval) -> String { SensorLifeRows.day(Date(timeIntervalSince1970: t + ends)) }
        #expect(row(ends: 3600, newest: 60) == day(3600))
        #expect(row(ends: -540, newest: 60) == "\(day(-540)) · 9 min ago, still gives readings")
        #expect(row(ends: -2 * 86_400, newest: 900) == "\(day(-2 * 86_400)) · 2 days ago, still gives readings")
        #expect(row(ends: -3600, newest: 901) == "\(day(-3600)) · Ended")
        #expect(row(ends: -3600, newest: nil) == "\(day(-3600)) · Ended")
        m.sourceStart = { t - 60 }
        #expect(row(ends: -3600, newest: nil) == day(-3600))
    }

    @Test func thePickerRefusesAStartAheadOfNowOrAlreadyEnded() {
        let store = InMemorySettingsStore()
        let m = SensorLifeModel(store: store)
        let t = Date(timeIntervalSince1970: 1_792_000_000)
        m.now = { t }
        m.pick()
        #expect(m.draft == t && m.problem(.nightscout) == nil)
        m.draft = t.addingTimeInterval(120)
        #expect(m.problem(.nightscout) != nil)
        m.draft = t.addingTimeInterval(-16 * 86_400)
        #expect(m.problem(.nightscout) != nil)
        m.save(.nightscout)
        #expect(store.value(MacSettings.manualStart) == 0)
        m.draft = t.addingTimeInterval(-86_400)
        m.save(.nightscout)
        #expect(store.value(MacSettings.manualStart) == t.timeIntervalSince1970 - 86_400)
        #expect(m.life(.nightscout)?.from == .manual)
        m.removeStart()
        #expect(store.value(MacSettings.manualStart) == 0 && m.life(.nightscout) == nil)
    }
}
