// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// contracts/treatments/treatment-form.json: the same cases Android's TreatmentFormTest passes.
@Suite struct TreatmentFormModelTests {
    nonisolated(unsafe) static let root: [String: Any] = {
        let data = FileManager.default.contents(atPath: Contracts.url("treatments/treatment-form.json").path)!
        return try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    }()

    static func list(_ key: String) -> [[String: Any]] { root[key] as! [[String: Any]] }

    @Test func limitsMatchTheContract() {
        let l = Self.root["limits"] as! [String: Double]
        #expect(l["units"] == TreatmentForm.maxUnits)
        #expect(l["grams"] == TreatmentForm.maxGrams)
        #expect(Int(l["noteBytes"]!) == Treatment.noteBytes)
    }

    @Test func forms() {
        for c in Self.list("forms") {
            let f = TreatmentForm.Fields(
                rapid: c["rapid"] as! String, long: c["long"] as! String, carbs: c["carbs"] as! String,
                note: c["note"] as! String)
            let name = c["name"] as! String
            if c["entries"] is NSNull {
                #expect(f.entries == nil, "\(name)")
                #expect(!f.canSave, "\(name)")
                continue
            }
            let want = (c["entries"] as! [[Any]]).map { e in
                "\(e[0] as! String) \((e[1] as! NSNumber).doubleValue) \(e[2] as! String)"
            }
            let got = (f.entries ?? []).map { "\($0.kind.rawValue) \($0.amount) \($0.note)" }
            #expect(got == want, "\(name)")
            #expect(f.canSave == !want.isEmpty, "\(name)")
        }
    }

    @Test func filters() {
        for c in Self.list("filters") {
            #expect(TreatmentForm.filterAmount(c["in"] as! String) == c["out"] as! String)
        }
    }

    /// The picked day and time, of a new entry and of one that has a time.
    @Test func pickedDays() throws {
        func epoch(_ s: String) throws -> Int64 { Int64(try Date(s, strategy: .iso8601).timeIntervalSince1970) }
        let cases = Self.list("days")
        #expect(cases.count > 20)
        for c in cases {
            let zone = try #require(TimeZone(identifier: c["zone"] as! String))
            let day = (c["day"] as! String).split(separator: "-").map { Int($0)! }
            let pick = (c["pick"] as! String).split(separator: ":").map { Int($0)! }
            let now = try epoch(c["now"] as! String)
            var when = TreatmentForm.When(own: try (c["own"] as? String).map(epoch), zone: zone)
            when.pick = .at(.init(year: day[0], month: day[1], day: day[2]), minute: pick[0] * 60 + pick[1])
            let want = try (c["at"] as? String).map(epoch)
            #expect(when.resolve(now: now, zone: zone) == want, "\(c["name"]!)")
            #expect(when.later(now: now, zone: zone) == (want == nil), "\(c["name"]!)")
        }
    }

    /// *Now* and minutes ago count from the moment of saving; an entry nobody touches keeps its exact time.
    @Test func nowAndMinutesAgoCountFromTheSaving() {
        #expect(TreatmentForm.When().resolve(now: 1000) == 1000)
        #expect(TreatmentForm.When(.ago(15)).resolve(now: 100_000) == 99_100)
        #expect(TreatmentForm.When(.ago(15)).resolve(now: 100_300) == 99_400)
        #expect(TreatmentForm.When(own: 12_345).resolve(now: 99_999_999) == 12_345)
        #expect(TreatmentForm.When(own: 12_345).resolve(now: 100) == 12_345, "another device's clock is ahead")
        #expect(TreatmentForm.agoMinutes == [5, 10, 15, 20, 30])
    }

    /// The day buttons keep the time of day: *now*'s is the present one, minutes ago what it was then.
    @Test func aDayKeepsTheTimeOfDay() throws {
        let zone = try #require(TimeZone(identifier: "Europe/Madrid"))
        func epoch(_ s: String) throws -> Int64 { Int64(try Date(s, strategy: .iso8601).timeIntervalSince1970) }
        let now = try epoch("2026-06-15T12:30:20Z")
        let today = TreatmentForm.Day(year: 2026, month: 6, day: 15)
        #expect(today.adding(-15, zone: zone) == .init(year: 2026, month: 5, day: 31))
        func moved(_ pick: TreatmentForm.When.Pick, to day: TreatmentForm.Day, now: Int64) -> TreatmentForm.When.Pick {
            var when = TreatmentForm.When(pick)
            when.move(to: day, now: now, zone: zone)
            return when.pick
        }
        let yesterday = today.adding(-1, zone: zone)
        #expect(moved(.now, to: today, now: now) == .at(today, minute: 14 * 60 + 30))
        #expect(moved(.ago(20), to: yesterday, now: now) == .at(yesterday, minute: 14 * 60 + 10))
        #expect(moved(.at(yesterday, minute: 1214), to: today, now: now) == .at(today, minute: 1214))
        // ten past midnight, 20 min ago was yesterday's 23:50: today starts at the present time
        let night = try epoch("2026-06-14T22:10:00Z")
        #expect(moved(.ago(20), to: today, now: night) == .at(today, minute: 10))
        #expect(moved(.ago(20), to: yesterday, now: night) == .at(yesterday, minute: 23 * 60 + 50))
        func choice(_ pick: TreatmentForm.When.Pick) -> TreatmentForm.DayChoice? {
            TreatmentForm.When(pick).choice(now: now, zone: zone)
        }
        #expect(choice(.now) == .now && choice(.ago(5)) == nil && choice(.at(today, minute: 0)) == .today)
        #expect(choice(.at(yesterday, minute: 0)) == .yesterday)
        #expect(choice(.at(today.adding(-2, zone: zone), minute: 0)) == .other)
    }

    @Test func savedEntriesAreTheMacs() {
        let ts = TreatmentForm.Fields(rapid: "4", carbs: "30").treatments(at: 100, u: 100_000)
        #expect(ts.map(\.k) == [.rapid, .carbs])
        #expect(ts.allSatisfy { $0.o == .mac && $0.t == 100 && !$0.del })
    }
}
