// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import SukraraApp

@Suite struct ReportTests {
    let clock = FakeClock()

    /// Every 5 minutes for `days`, at `mgdl(i)`.
    func readings(days: Int, _ mgdl: (Int) -> Int) -> [Reading] {
        let now = clock.now
        return (0..<(days * 288)).map { i in
            Reading(t: now.addingTimeInterval(-TimeInterval(i) * 300), mgdl: mgdl(i))
        }
    }

    func model(_ rs: [Reading], store: InMemorySettingsStore = InMemorySettingsStore()) -> (AppModel, ReportModel) {
        let plan = LaunchPlan(
            mode: .normal, services: .none, data: .isolated(root: FileManager.default.temporaryDirectory))
        let app = AppModel(plan: plan, clock: clock)
        app.apply(readings: rs)
        return (app, ReportModel(store: store, app: app))
    }

    /// A steady 154 mg/dL: all in range, the average just misses its goal (< 154), GMI 6.99 % meets < 7 %, CV 0.
    @Test func reportNumbersForASteadyValue() {
        let r = GlucoseReport.of(
            readings(days: 14) { _ in 154 }.map { GraphReading(t: $0.t.timeIntervalSince1970, v: Double($0.mgdl)) },
            days: 14, now: clock.now.timeIntervalSince1970, config: GraphConfig(), unit: .mgdl)
        #expect(!r.empty && !r.lowCoverage, "\(r.coverage) \(r.rows.map(\.share))")
        let target = r.rows.first { $0.kind == .target }
        #expect(target?.share == "100" && target?.met == true)
        #expect(r.rows.first { $0.kind == .below }?.share == "0")
        #expect(r.average.value == "154 mg/dL" && r.average.met == false)
        #expect(r.gmi.value.hasPrefix(here("7.0 %")) && r.gmi.met == true)
        #expect(r.cv.value == here("0.0 %") && r.cv.met == true)
        #expect(r.bar.count == 1)
    }

    /// Half the time at 60 (low), half at 120: the shares and goals follow the time-in-range rules (ShareText).
    @Test func reportSharesAndGoals() {
        let rs = readings(days: 7) { $0 % 2 == 0 ? 60 : 120 }
        let r = GlucoseReport.of(
            rs.map { GraphReading(t: $0.t.timeIntervalSince1970, v: Double($0.mgdl)) }, days: 7,
            now: clock.now.timeIntervalSince1970, config: GraphConfig(), unit: .mmol)
        let below = r.rows.first { $0.kind == .below }
        #expect(below?.share == "50" && below?.met == false)
        #expect(r.rows.first { $0.kind == .veryLow }?.met == true)
        #expect(r.average.value.hasSuffix("mmol/L"))
        // a week of data in a 30-day report: under the 70 % a report needs
        let month = GlucoseReport.of(
            rs.map { GraphReading(t: $0.t.timeIntervalSince1970, v: Double($0.mgdl)) }, days: 30,
            now: clock.now.timeIntervalSince1970, config: GraphConfig(), unit: .mgdl)
        #expect(month.lowCoverage)
        #expect(GlucoseReport.of([], days: 1, now: 0, config: GraphConfig(), unit: .mgdl).empty)
    }

    /// 90 days of 1-minute readings (129,600) are counted in milliseconds (a release build: a few; this debug one is
    /// slower): off the main thread, once per 5-minute step.
    @Test func ninetyDaysOfMinuteReadingsAreCheap() {
        let now = clock.now.timeIntervalSince1970
        let count = 90 * 1440
        let minutes: [GraphReading] = (0..<count).map { (i: Int) -> GraphReading in
            let ago = TimeInterval(count - 1 - i) * 60
            return GraphReading(t: now - ago, v: Double(100 + i % 120))
        }
        var times: [Double] = []
        for _ in 0..<5 {
            let t0 = ContinuousClock.now
            let r = GlucoseReport.of(minutes, days: 90, now: now, config: GraphConfig(), unit: .mgdl)
            let d = (ContinuousClock.now - t0).components
            times.append(Double(d.seconds) * 1000 + Double(d.attoseconds) / 1e15)
            #expect(!r.empty)
        }
        let median = times.sorted()[times.count / 2]
        print("90-day report over \(minutes.count) readings: median \(String(format: "%.1f", median)) ms")
        #expect(median < 2000)
    }

    /// The period is remembered (90 days too); an unknown stored value falls back to 14 days.
    @Test func reportPeriodIsRemembered() {
        let store = InMemorySettingsStore()
        let (_, m) = model([], store: store)
        #expect(m.days == 14)
        m.days = 7
        #expect(store.value(MacSettings.reportDays) == 7)
        m.days = 90
        #expect(model([], store: store).1.days == 90)
        store.set(5, for: MacSettings.reportDays)
        #expect(model([], store: store).1.days == 14)
    }

    /// The window's report is counted off the main thread over the stored history and the last 24 hours (90 days of
    /// 1-minute readings are about 130,000: contracts/graph/report); a month in a 90-day period says the numbers don't
    /// count yet.
    @Test func ninetyDaysAreCountedOffTheMainThread() async throws {
        let quarter = readings(days: 90) { $0 <= 30 * 288 ? 120 : 250 }
        let (_, m) = model(quarter)
        m.days = 90
        #expect(m.stale == false)
        m.recount()
        for _ in 0..<500 where m.report?.days != 90 { try await Task.sleep(for: .milliseconds(10)) }
        let r = try #require(m.report)
        #expect(r.days == 90 && !r.lowCoverage)
        #expect(r.rows.first { $0.kind == .above }?.share == "67")
        m.days = 30
        #expect(m.stale, "the 90 days stay, faded, until the 30 are counted")
        m.countNow()
        #expect(m.report?.rows.first { $0.kind == .target }?.share == "100")
        let (_, month) = model(Array(quarter.prefix(31 * 288)))
        month.days = 90
        month.countNow()
        #expect(month.report?.lowCoverage == true && month.report?.coverage == "34")
    }

    /// Export CSV…: each period writes its own range and file name; the save panel starts on the report's period.
    /// All time reads the source's whole store (here, with no source: the history held).
    @Test func csvPeriods() async throws {
        let (_, m) = model(readings(days: 20) { _ in 100 })
        m.days = 7
        #expect(m.startPeriod == .d7)
        m.days = 1
        #expect(m.startPeriod == .d7)
        m.days = 90
        #expect(m.startPeriod == .all, "no 90-day export: All time holds the 90 days")
        let now = clock.now
        await m.readStored()
        #expect(m.stored?.count == 20 * 288)
        let week = try #require(await m.csv(.d7, now: now))
        let all = try #require(await m.csv(.all, now: now))
        let rows = { (text: String) in text.components(separatedBy: "\r\n").filter { $0.hasPrefix("Sukrara,") }.count }
        #expect(rows(week.text) == 7 * 288)
        #expect(rows(all.text) == 20 * 288)
        #expect(week.name.hasPrefix("sukrara-glucose-") && week.name.hasSuffix(".csv"))
        // the save panel's name for a period comes from its range alone, the same as the written file's
        #expect(m.csvName(.d7, now: now) == week.name && m.csvName(.all, now: now) == all.name)
        #expect(m.csvName(.sensor, now: now) == nil)
        #expect(await m.csv(.sensor, now: now) == nil, "no sensor known: no This sensor range")
        m.dropStored()
        #expect(m.stored == nil)
        #expect(!GlucoseCsv.Period.offered(sensor: m.sensor).contains(.sensor))
    }
}
