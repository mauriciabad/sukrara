// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// contracts/assistants/sentences/cases: the same cases Android's TreatmentSentenceTest passes.
@Suite struct TreatmentSentenceTests {
    typealias Json = [String: Any]

    static let zone = TimeZone(identifier: "Europe/Madrid")!

    static func file(_ name: String) throws -> Json {
        let data = try Data(contentsOf: Contracts.url("assistants/sentences/\(name)"))
        return try #require(JSONSerialization.jsonObject(with: data) as? Json)
    }

    static func cases(_ doc: Json) -> [Json] { (doc["sets"] as! [Json]).flatMap { $0["cases"] as! [Json] } }

    static func now(_ doc: Json, _ c: Json) -> Date {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = zone
        f.dateFormat = "yyyy-MM-dd'T'HH:mm"
        return f.date(from: (c["now"] ?? doc["now"]) as! String)!
    }

    static func read(_ doc: Json, _ c: Json) -> Said {
        let usual = c["usual"] as? [String: [Double]] ?? [:]
        let before = c["before"] as? [[Any]] ?? []
        return TreatmentSentence.read(
            c["t"] as! String, language: c["l"] as! String, now: now(doc, c), zone: zone,
            usual: UsualAmounts(
                rapid: usual["rapid"] ?? [], long: usual["long"] ?? [], carbs: usual["carbs"] ?? [],
                takesLong: c["pump"] == nil),
            before: before.map {
                SaidTreatment(
                    kind: Treatment.Kind(rawValue: $0[0] as! String)!, amount: $0[1] as! Double,
                    time: $0.count > 2 ? ($0[2] as? Int).map { .ago(-$0) } ?? .now : nil)
            })
    }

    /// As a case writes it: `rapid 9`, `rapid 9 now`, `long 18 -20`, `carbs 45 21:00`.
    static func got(_ said: Said, _ doc: Json, _ c: Json) -> [String] {
        let today = TreatmentForm.Day(now(doc, c), zone: zone)
        return said.treatments.map { s in
            var time = ""
            if s.time == .now { time = " now" }
            if case .ago(let m)? = s.time { time = " -\(m)" }
            if case .at(let day, let m)? = s.time {
                time = String(format: " %02d:%02d", m / 60, m % 60)
                if day != today { time += String(format: " %04d-%02d-%02d", day.year, day.month, day.day) }
            }
            return "\(s.kind.rawValue) \(s.amount)\(time)"
        }
    }

    static func wanted(_ e: Any?) -> [String]? {
        (e as? [[Any]])?.map { x in "\(x[0]) \(x[1] as! Double)" + (x.count > 2 ? " \(x[2])" : "") }
    }

    /// What the form holds afterwards.
    static func after(_ said: Said, _ doc: Json, _ c: Json) -> Set<String> {
        let gone = Set((said.removes + said.treatments.map(\.kind)).map(\.rawValue))
        let stays = (Self.wanted(c["before"]) ?? []).filter { !gone.contains(String($0.prefix { $0 != " " })) }
        return Set(stays + got(said, doc, c))
    }

    static func isFilled(_ said: Said) -> Bool { said.unclear == nil || said.unclear?.why == .odd }

    @Test func everyCommandInFull() throws {
        let doc = try Self.file("cases/commands.json")
        for c in Self.cases(doc) {
            let said = Self.read(doc, c), t = "\(c["t"]!): \(said)"
            #expect(Self.got(said, doc, c) == Self.wanted(c["e"]), "\(t)")
            let odd = said.treatments.filter { $0.odd != nil }.map { ($0.kind.rawValue, $0.odd!.rawValue) }
            #expect(Dictionary(uniqueKeysWithValues: odd) == c["odd"] as? [String: String] ?? [:], "\(t)")
            let why = c["why"] as? String ?? (odd.isEmpty ? nil : "odd")
            #expect(said.unclear?.why.rawValue == why, "\(t)")
            #expect(said.unclear?.words ?? "" == c["words"] as? String ?? "", "\(t)")
            #expect(said.corrects == (c["corrects"] as? Bool ?? false), "\(t)")
            #expect(said.removes.map(\.rawValue).sorted() == c["removes"] as? [String] ?? [], "\(t)")
        }
    }

    /// Every sentence anybody has tried: refused, or the form it should leave. Never another.
    @Test func noKnownSentenceIsMisread() throws {
        let doc = try Self.file("cases/known.json")
        var reads: [String: Int] = [:]
        for c in Self.cases(doc) {
            let said = Self.read(doc, c), t = "\(c["t"]!): \(said)"
            guard Self.isFilled(said) else {
                #expect(said.treatments.isEmpty && said.removes.isEmpty, "\(t)")
                continue
            }
            guard let after = Self.wanted(c["after"]) else {
                #expect(said.unclear?.why == .odd, "\(t)")
                continue
            }
            #expect(Self.after(said, doc, c) == Set(after), "\(t)")
            reads[c["l"] as! String, default: 0] += 1
        }
        for (l, n) in try #require(doc["reads"] as? [String: Int]) {
            #expect(reads[l, default: 0] >= n, "\(l): \(reads)")
        }
    }

    /// Nobody makes commands for these.
    @Test func theExamIsNeverMisreadAndReadsAsManyAsItDid() throws {
        let doc = try Self.file("cases/exam.json")
        var reads: [String: Int] = [:]
        for c in Self.cases(doc) {
            let said = Self.read(doc, c)
            guard Self.isFilled(said) else { continue }
            let isRight = Self.got(said, doc, c) == Self.wanted(c["e"]) && said.corrects == (c["corrects"] != nil)
            #expect(isRight, "\(c["t"]!): \(said)")
            reads[c["l"] as! String, default: 0] += 1
        }
        for (l, n) in try #require(doc["reads"] as? [String: Int]) {
            #expect(reads[l, default: 0] >= n, "\(l): \(reads)")
        }
    }

    /// Every way a time of the clock is said (cases/clock.json), against a clock that is walked back from now minute by minute.
    @Test func everyTimeOfTheClockIsTheLastOneThatHasBeen() throws {
        let doc = try Self.file("cases/clock.json"), nows = try #require(doc["now"] as? [String])
        var i = 0
        for l in TreatmentSentence.languages.sorted() {
            let language = try #require(doc[l] as? Json)
            for group in try #require(language["groups"] as? [Json]) {
                let hours = group["hours"] as! [String: Int], ways = group["at"] as! [String: Int]
                let after = (language["after"] as! [String: [Int]]).map { ("", $0.key, $0.value) }
                let before = (group["before"] as? [String: [Int]] ?? [:]).map { ($0.key, "", $0.value) }
                let parts = (after + before).sorted { $0.0 + $0.1 < $1.0 + $1.1 }
                for (hour, h) in hours.sorted(by: { $0.key < $1.key }) {
                    for (way, minutes) in ways.sorted(by: { $0.key < $1.key }) {
                        for part in [("", "", [0, 24]), parts[i % parts.count]] {
                            i += 1
                            let c: Json = [
                                "l": l, "now": "2026-06-15T\(nows[i % nows.count])",
                                "t":
                                    "\(language["dose"]!) \(part.0)\(way.replacingOccurrences(of: "{h}", with: hour))\(part.1)",
                            ]
                            let said = Self.read(doc, c)
                            let want = Self.lastTime(h, minutes, part.2, nows[i % nows.count])
                            #expect(Self.got(said, doc, c) == (want.map { ["rapid 6.0 \($0)"] } ?? []), "\(c): \(said)")
                        }
                    }
                }
            }
        }
    }

    /// The last time before `now` a clock showed `hour` and `minutes` (up to 12: one of 12 hours), as `got` writes it; nil = more than
    /// 6 hours ago while it may be another half of the day, else more than 12.
    static func lastTime(_ hour: Int, _ minutes: Int, _ part: [Int], _ now: String) -> String? {
        let now = Int(now.prefix(2))! * 60 + Int(now.suffix(2))!, wanted = hour * 60 + minutes
        let been = (0..<1440).filter { ago in
            let minute = (now - ago + 1440) % 1440
            let isIn = [minute, minute + 1440].contains { part[0] * 60 <= $0 && $0 < part[1] * 60 }
            return isIn && (hour > 12 ? minute == wanted : minute % 720 == wanted % 720)
        }
        guard let ago = been.first, ago <= (been.count > 1 ? 360 : 720) else { return nil }
        let minute = (now - ago + 1440) % 1440
        return String(format: "%02d:%02d", minute / 60, minute % 60) + (ago > now ? " 2026-06-14" : "")
    }

    /// Whatever is said, nothing in this code can save, show or send it: it can only return an answer.
    @Test func theEngineReachesNothingOutsideItself() throws {
        let folder = Contracts.url("").deletingLastPathComponent()
            .appendingPathComponent("apps/macos/Sources/SukraraCore/Assistants")
        let outside =
            #"Store|Notification|UserDefaults|FileManager|URLSession|Process|Task|@Observable|import (?!Foundation\n)"#
        // the folder's other file, AssistantQuestion, is what an assistant asks: no part of reading a sentence
        for name in ["Said", "SentenceGrammar", "SentenceRules", "TreatmentSentence"] {
            let code = try String(contentsOf: folder.appendingPathComponent("\(name).swift"), encoding: .utf8)
            #expect(code.range(of: outside, options: .regularExpression) == nil, "\(name)")
        }
    }

    /// Every sentence that fills something in, and how many are refused: cases/answers.txt, the same from Android's engine, written
    /// by either test with ASSISTANTS_WRITE=1.
    @Test func everyAnswerIsAndroids() throws {
        var lines: [String] = [], refused: [String: Int] = [:]
        for name in ["commands", "known"] {
            let doc = try Self.file("cases/\(name).json")
            for c in Self.cases(doc) {
                let said = Self.read(doc, c)
                guard Self.isFilled(said) else {
                    refused[said.unclear!.why.rawValue, default: 0] += 1
                    continue
                }
                let odd = said.treatments.map { t in t.odd.map { " !\($0.rawValue)" } ?? "" }
                let treatments = zip(Self.got(said, doc, c), odd).map { $0 + $1 }.joined(separator: ", ")
                let removes = said.removes.map(\.rawValue).sorted().map { " -\($0)" }.joined()
                let form = (Self.wanted(c["before"]) ?? []).joined(separator: ", ")
                lines.append("\(c["l"]!) \(c["t"]!)\(form.isEmpty ? "" : " [\(form)]") → \(treatments)\(removes)")
            }
        }
        lines += refused.sorted { $0.key < $1.key }.map { "refused, \($0): \($1)" }
        let url = Contracts.url("assistants/sentences/cases/answers.txt")
        let text = lines.joined(separator: "\n") + "\n"
        if ProcessInfo.processInfo.environment["ASSISTANTS_WRITE"] != nil {
            try text.write(to: url, atomically: true, encoding: .utf8)
        }
        let want = try String(contentsOf: url, encoding: .utf8).components(separatedBy: "\n")
        let differs = zip(want, text.components(separatedBy: "\n")).first { $0 != $1 }
        #expect(differs == nil && want.count == lines.count + 1, "\(String(describing: differs))")
    }

    @Test func everyReasonHasItsTextAndEveryTextAReason() throws {
        let doc = try Self.file("texts.json")
        let why = try #require(doc["why"] as? [String: [String: String]])
        let odd = try #require(doc["odd"] as? [String: [String: String]])
        #expect(Set(why.keys) == Set(Why.allCases.map(\.rawValue)))
        #expect(Set(odd.keys) == Set(OddAmount.allCases.map(\.rawValue)))
        for texts in [why, odd].flatMap(\.values) { #expect(Set(texts.keys) == ["en", "es"]) }
        // what a text says to say is understood
        for example in try #require(doc["examples"] as? [String: [String: String]]).values {
            for (language, text) in example {
                #expect(TreatmentSentence.read(text, language: language).unclear == nil, "\(text)")
            }
        }
    }
}
