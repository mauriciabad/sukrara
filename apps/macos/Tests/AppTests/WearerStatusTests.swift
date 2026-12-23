// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// The wearer's source status as the Mac follower uses it (#265): contracts/sources/status.json's words, its
/// `connected` decision and its `reasons` in en and es (Android `WearerSourceTest` reads the same file), and the
/// panel's and the alert's reason from a follower snapshot.
@Suite struct WearerStatusTests {
    static let status =
        try! JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("sources/status.json")))
        as! [String: Any]
    let clock = FakeClock()

    @Test func theWordsAreTheContracts() {
        let states = Self.status["states"] as! [String: [String: Any]]
        #expect(Set(states.keys) == WearerStatus.states)
        for (st, s) in states {
            let fine = s["fine"] as? Bool ?? false
            #expect(WearerStatus.fine.contains(st) == fine, "\(st)")
            for language in [AppLanguage.en, .es] {
                #expect(StatusWords(language).why(st) == s[language.rawValue] as? String, "\(st) \(language)")
            }
        }
        let sources = Self.status["sources"] as! [String: [String: [String: String]]]
        #expect(Set(sources.keys) == Set(WearerStatus.sources))
        for (src, words) in sources {
            for language in [AppLanguage.en, .es] {
                #expect(StatusWords(language).name(src) == words[language.rawValue]?["name"], "\(src)")
                #expect(StatusWords(language).from(src) == words[language.rawValue]?["from"], "\(src)")
            }
        }
        let phone = Self.status["phone"] as! [String: [String: String]]
        for language in [AppLanguage.en, .es] {
            #expect(StatusWords(language).from(nil) == phone[language.rawValue]?["from"])
            let w = (Self.status["words"] as! [String: [String: String]])[language.rawValue]!
            let words = StatusWords(language)
            #expect(
                words.titleSource("libreLinkUp")
                    == w["title_source"]!.replacingOccurrences(of: "{from}", with: "LibreLinkUp"))
            #expect(words.titleNotArriving == w["title_not_arriving"])
            #expect(words.titleSilent == w["title_silent"])
            #expect(words.connected("9:50") == w["connected"]!.replacingOccurrences(of: "{time}", with: "9:50"))
            #expect(words.silent("9:50") == w["silent"]!.replacingOccurrences(of: "{time}", with: "9:50"))
            #expect(words.silentNever == w["silent_never"])
            #expect(
                words.maintenanceUntil("23:00")
                    == w["maintenance_until"]!.replacingOccurrences(of: "{until}", with: "23:00"))
            #expect(
                words.rowSource == w["row_source"] && words.rowSensor == w["row_sensor"]
                    && words.rowFine == w["row_fine"])
            #expect(
                words.alertFrom("sensor")
                    == w["alert_from"]!.replacingOccurrences(of: "{from}", with: words.from("sensor")))
        }
        for (family, name) in Self.status["sensors"] as! [String: String] {
            #expect(StatusWords.sensor(family) == name)
        }
        #expect(StatusWords.sensor("somethingNew") == nil)
    }

    @Test func connectedIsHeardWithinTwoHeartbeatsAndAGrace() {
        let now = 1_792_087_200
        for c in Self.status["connected"] as! [[String: Any]] {
            let heard = (c["heardAge_s"] as? Int).map { now - $0 }
            #expect(
                WearerStatus.connected(heardAt: heard, every: c["every"] as? Int, now: now) == c["connected"] as? Bool,
                "\(c["name"]!)")
        }
    }

    @Test func everyReasonInBothLanguages() {
        let now = 1_792_087_200
        for c in Self.status["reasons"] as! [[String: Any]] {
            let name = c["name"] as! String
            let connected = c["connected"] as! Bool
            let heardAt: Int? = c["heard"] as? Bool == false ? nil : now - (connected ? 240 : 3000)
            let status = (c["src"] as? String).map {
                WearerStatus(src: $0, st: c["st"] as! String, until: c["until"] == nil ? nil : 1, at: heardAt ?? now)
            }
            let quiet = WearerQuiet.of(status: status, heardAt: heardAt, now: now)
            #expect((quiet.alert ?? "null") == (c["alert"] as? String ?? "null"), "\(name) alert")
            let reason: String =
                switch quiet {
                case .silent: "silent"
                case .source(let s, _): s.problem ? "source" : "notArriving"
                }
            #expect(reason == c["reason"] as? String, "\(name)")
            for language in [AppLanguage.en, .es] {
                let want = c[language.rawValue] as! [String: String]
                let got = StatusWords.reason(quiet, now: TimeInterval(now), language: language)
                let time = heardAt.map { Freshness.timeText(TimeInterval($0), now: TimeInterval(now)) } ?? ""
                #expect(got.title == want["title"], "\(name) \(language)")
                let until = c["until"] as? String ?? ""
                let body = want["body"]!.replacingOccurrences(of: "{time}", with: time)
                    .replacingOccurrences(of: "until \(until)", with: "until \(StatusWords.clock(1))")
                    .replacingOccurrences(of: "hasta las \(until)", with: "hasta las \(StatusWords.clock(1))")
                #expect(got.body == body, "\(name) \(language)")
            }
        }
    }

    /// The panel and the no-data alert say which side is quiet: the phone heard 4 min ago and LibreLinkUp quiet (the
    /// issue's case) blames LibreLinkUp; a phone not heard for 50 min is the phone.
    @Test func theModelBlamesTheQuietSide() {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        model.sourceKind = .sukrara
        let now = Int(clock.now.timeIntervalSince1970)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now.addingTimeInterval(-45 * 60), mgdl: 131, sensorRate: 0)]
        let quiet = WearerStatus(src: "libreLinkUp", st: "noNewReadings", at: now - 240)
        snapshot.wearerStatus = quiet
        model.apply(snapshot)
        #expect(model.noDataReason == .wearer(.source(quiet, heardAt: TimeInterval(now - 240))))
        #expect(model.alertWhy == .wearer(from: "libreLinkUp"))
        let text = NoDataText.of(model.noDataReason!, now: TimeInterval(now))
        #expect(text.title == StatusWords().titleSource("libreLinkUp") && text.action == nil)
        // maintenance on the wearer's side: the maintenance words, with its end
        let maintenance = WearerStatus(src: "libreLinkUp", st: "maintenance", until: now + 3600, at: now - 60)
        snapshot.wearerStatus = maintenance
        model.apply(snapshot)
        #expect(model.alertWhy == .maintenance(ends: StatusWords.clock(now + 3600)))
        // the phone not heard: the phone, since the newest of its reading and its status
        snapshot.wearerStatus = WearerStatus(src: "libreLinkUp", st: "noNewReadings", at: now - 50 * 60)
        model.apply(snapshot)
        #expect(model.noDataReason == .wearer(.silent(since: TimeInterval(now - 45 * 60))))
        #expect(model.alertWhy == .wearer(from: "phone"))
        // a fine source but nothing here: no blame in the alert
        snapshot.wearerStatus = WearerStatus(src: "sensor", st: "live", sensor: "libre3", at: now - 30)
        model.apply(snapshot)
        #expect(model.alertWhy == nil)
        let rows = StatusWords.rows(snapshot.wearerStatus, language: .en)
        #expect(
            rows?.source == "Sensor, read by Sukrara" && rows?.state == "Working" && rows?.sensor == "FreeStyle Libre 3"
        )
    }

    /// Past the wearer's sensor's end (#343): this Mac shows its value while the readings come, *Sensor ended* as soon as
    /// their phone says so, and the value again when a newer reading came after that.
    @Test func theWearersPhoneSaysWhenItsSensorEnded() {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        model.sourceKind = .sukrara
        let now = Int(clock.now.timeIntervalSince1970)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.sensor = WearerSensor(start: now - 15 * 86_400 - 540, end: now - 540, warmupEnd: now - 15 * 86_400)
        snapshot.readings = [Reading(t: clock.now.addingTimeInterval(-400), mgdl: 131, sensorRate: 0)]
        snapshot.wearerStatus = WearerStatus(src: "sensor", st: "live", sensor: "libre3", at: now - 300)
        model.apply(snapshot)
        #expect(model.look.state == .value && model.look.pastEnd)
        snapshot.wearerStatus = WearerStatus(src: "sensor", st: "ended", sensor: "libre3", at: now - 300)
        model.apply(snapshot)
        #expect(model.look.state == .ended)
        snapshot.readings.append(Reading(t: clock.now.addingTimeInterval(-60), mgdl: 128, sensorRate: 0))
        model.apply(snapshot)
        #expect(model.look.state == .value && model.look.pastEnd)
    }

    /// #343: this Mac just started, or woke, with the last reading from before: no reading yet doesn't mean that the sensor
    /// ended. 15 min without one do.
    @Test func aStartNeverSaysThatTheSensorEnded() {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        model.sourceKind = .sukrara
        let now = Int(clock.now.timeIntervalSince1970)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.sensor = WearerSensor(start: now - 16 * 86_400, end: now - 86_400, warmupEnd: now - 16 * 86_400 + 3600)
        snapshot.readings = [Reading(t: clock.now.addingTimeInterval(-40 * 60), mgdl: 131, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.look.state == .noReadings)
        clock.advance(by: 901)
        model.systemTimeChanged()
        #expect(model.look.state == .ended)
        clock.advance(by: 3600)
        model.didWake()
        #expect(model.look.state == .noReadings)
        // the wearer's phone saying it is believed at once
        snapshot.wearerStatus = WearerStatus(src: "sensor", st: "ended", sensor: "libre3", at: now - 600)
        model.apply(snapshot)
        #expect(model.look.state == .ended)
    }
}
