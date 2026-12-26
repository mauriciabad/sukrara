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
            usual: UsualAmounts(rapid: usual["rapid"] ?? [], long: usual["long"] ?? [], carbs: usual["carbs"] ?? []),
            before: before.map {
                SaidTreatment(kind: Treatment.Kind(rawValue: $0[0] as! String)!, amount: $0[1] as! Double)
            })
    }

    /// As a case writes it: `rapid 9`, `long 18 -20`, `carbs 45 21:00`.
    static func got(_ said: Said, _ doc: Json, _ c: Json) -> [String] {
        let today = TreatmentForm.Day(now(doc, c), zone: zone)
        return said.treatments.map { s in
            var time = ""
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

    @Test func everySentenceOfTheSetsSaysWhatItsCaseSays() throws {
        let doc = try Self.file("cases/sets.json")
        for c in Self.cases(doc) {
            let said = Self.read(doc, c)
            guard let e = Self.wanted(c["e"]), c["asks"] == nil else {
                #expect(said.unclear != nil, "\(c["t"]!)")
                continue
            }
            #expect(said.unclear == nil && said.corrects == (c["corrects"] != nil), "\(c["t"]!): \(said)")
            #expect(Self.got(said, doc, c) == e, "\(c["t"]!)")
        }
    }

    @Test func trapsInFull() throws {
        let doc = try Self.file("cases/traps.json")
        for c in Self.cases(doc) {
            let said = Self.read(doc, c)
            let t = c["t"] as! String
            #expect(Self.got(said, doc, c) == Self.wanted(c["e"]), "\(t)")
            #expect(said.unclear?.why.rawValue == c["why"] as? String, "\(t): \(said)")
            if let words = c["words"] as? String { #expect(said.unclear?.words == words, "\(t)") }
            #expect(said.corrects == (c["corrects"] as? Bool ?? false), "\(t)")
            #expect(said.removes.map(\.rawValue).sorted() == c["removes"] as? [String] ?? [], "\(t): \(said)")
            let odd = said.treatments.filter { $0.odd != nil }.map { ($0.kind.rawValue, $0.odd!.rawValue) }
            #expect(Dictionary(uniqueKeysWithValues: odd) == c["odd"] as? [String: String] ?? [:], "\(t)")
        }
    }

    /// Nobody tunes on these: a treatment may be asked about, never logged as another; what mustn't be logged never is.
    @Test func theExamLogsNothingWrongAndReadsAsManyAsItDid() throws {
        let doc = try Self.file("cases/exam.json")
        var right: [String: Int] = [:]
        for c in Self.cases(doc) {
            let said = Self.read(doc, c)
            guard said.unclear == nil else {
                // what goes into the form was said, also when the sentence isn't clear as a whole
                let e = (c["e"] as? [[Any]])?.map { "\($0[0]) \($0[1] as! Double)" }
                let filled = said.treatments.map { "\($0.kind.rawValue) \($0.amount)" }
                #expect(e == nil || Set(filled).isSubset(of: e!), "\(c["t"]!): \(said)")
                continue
            }
            #expect(
                Self.got(said, doc, c) == Self.wanted(c["e"]) && said.corrects == (c["corrects"] != nil),
                "\(c["t"]!): \(said)")
            right[c["l"] as! String, default: 0] += 1
        }
        for (l, n) in try #require(doc["reads"] as? [String: Int]) {
            #expect(right[l, default: 0] >= n, "\(l): \(right)")
        }
    }

    /// What the form holds after a sentence: the review's cases say that, not what came back.
    @Test func theReviewsSentencesNeverLeaveAnotherFormThanTheySay() throws {
        let doc = try Self.file("cases/review.json")
        var right: [String: Int] = [:]
        for c in Self.cases(doc) {
            let said = Self.read(doc, c)
            let gone = said.removes.union(said.treatments.map(\.kind)).map(\.rawValue)
            let before = Self.wanted(c["before"] ?? [[Any]]())!.filter { b in !gone.contains { b.hasPrefix("\($0) ") } }
            let want = Self.wanted(c["after"])
            if said.unclear == nil {
                let isRight = want.map { Set($0) == Set(before + Self.got(said, doc, c)) } ?? false
                #expect(isRight, "\(c["t"]!): \(said)")
                if isRight { right[c["l"] as! String, default: 0] += 1 }
            } else if let want {
                let filled = said.treatments.map { "\($0.kind.rawValue) \($0.amount) " }
                #expect(filled.allSatisfy { f in want.contains { "\($0) ".hasPrefix(f) } }, "\(c["t"]!): \(said)")
            }
        }
        for (l, n) in try #require(doc["reads"] as? [String: Int]) {
            #expect(right[l, default: 0] >= n, "\(l): \(right)")
        }
    }

    /// Whatever is said, nothing in this code can save, show or send it: it can only return an answer.
    @Test func theEngineReachesNothingOutsideItself() throws {
        let folder = Contracts.url("assistants/README.md").appending(
            path: "../../../apps/macos/Sources/SukraraCore/Assistants"
        ).standardizedFileURL
        let files = try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)
        #expect(
            Set(files.map(\.lastPathComponent)) == [
                "SentenceRules.swift", "SentenceWords.swift", "TreatmentSentence.swift",
            ])
        for f in files {
            let text = try String(contentsOf: f, encoding: .utf8)
            let imports = text.split(separator: "\n").filter { $0.hasPrefix("import ") }
            #expect(imports.allSatisfy { $0 == "import Foundation" }, "\(f.lastPathComponent): \(imports)")
            // what of Foundation and of this app could keep or send something
            for word in [
                "FileManager", "FileHandle", "UserDefaults", "URLSession", "NotificationCenter", "Process", "write(",
                "Store", "Task", "Bundle",
            ] {
                #expect(!text.contains(word), "\(f.lastPathComponent): \(word)")
            }
        }
    }

    /// Every case's whole answer, as Android's engine gives it: cases/answers.txt, written by either test with
    /// ASSISTANTS_WRITE=1 after a change of the rules.
    @Test func everyAnswerIsAndroids() throws {
        var lines: [String] = []
        for name in ["sets", "traps", "exam", "review"] {
            let doc = try Self.file("cases/\(name).json")
            for c in Self.cases(doc) {
                let said = Self.read(doc, c)
                let odd = said.treatments.map { $0.odd.map { " !\($0.rawValue)" } ?? "" }
                let treatments = zip(Self.got(said, doc, c), odd).map { $0 + $1 }.joined(separator: ", ")
                let removes = said.removes.map(\.rawValue).sorted().map { " -\($0)" }.joined()
                let why = said.unclear.map { " ? \($0.why.rawValue): \($0.words)" } ?? ""
                lines.append("\(c["l"]!) \(c["t"]!) → \(treatments)\(removes)\(said.corrects ? " corrects" : "")\(why)")
            }
        }
        let url = Contracts.url("assistants/sentences/cases/answers.txt")
        let text = lines.joined(separator: "\n") + "\n"
        if ProcessInfo.processInfo.environment["ASSISTANTS_WRITE"] != nil { try Data(text.utf8).write(to: url) }
        #expect(try String(decoding: Data(contentsOf: url), as: UTF8.self) == text, "cases/answers.txt")
    }

    @Test func everyReasonHasItsTextAndEveryTextAReason() throws {
        let doc = try Self.file("texts.json")
        let why = try #require(doc["why"] as? [String: [String: String]])
        let odd = try #require(doc["odd"] as? [String: [String: String]])
        #expect(Set(why.keys) == Set(Why.allCases.map(\.rawValue)))
        #expect(Set(odd.keys) == Set(OddAmount.allCases.map(\.rawValue)))
        for (id, texts) in why.merging(odd, uniquingKeysWith: { a, _ in a }) {
            #expect(Set(texts.keys) == ["en", "es"], "\(id)")
        }
        // what a text says to say is understood
        let examples = try #require(doc["examples"] as? [String: [String: String]])
        for (l, t) in examples.values.flatMap({ $0 }) {
            #expect(TreatmentSentence.read(t, language: l).unclear == nil, "\(t)")
        }
    }
}
