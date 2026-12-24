// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// `FlowMap` against every case of contracts/sources/flow.json and `FlowLayout` against flow-layout.json (Android runs the
/// same: FlowContractTest, which also writes them).
@Suite struct FlowContractTests {
    private let cases = FlowCases.file.cases

    private func name(_ n: FlowName) -> String { n.word.rawValue + (n.arg.map { "(\($0))" } ?? "") }

    @Test func everyStateGivesTheContractsMap() {
        #expect(cases.count > 80)
        for c in cases {
            let p = c.picture
            let stops = p.stops.map { s in
                var t = "\(s.place.rawValue):\(name(s.name))"
                if s.grey { t += " grey" }
                if let n = s.note { t += " note=\(n.rawValue)" }
                if !s.offer.isEmpty { t += " offer=" + s.offer.map(\.rawValue).joined(separator: ",") }
                return t
            }
            #expect(stops == c.stops, "\(c.name)")
            let ways = p.ways.map { w in
                "\(w.from.rawValue) > \(w.to.rawValue) \(w.via.rawValue) \(w.now.rawValue)"
                    + (p.faint(w) ? " faint" : "")
            }
            #expect(ways == c.ways, "\(c.name)")
            #expect(p.says.map { [$0.say.rawValue] + $0.args.map(name) } == c.says, "\(c.name)")
        }
    }

    @Test func theWordsAreTheContracts() {
        #expect(Set(FlowWord.allCases.map(\.rawValue)) == Set(FlowCases.file.words.keys))
        #expect(Set(FlowSay.allCases.map(\.rawValue)) == Set(FlowCases.file.sentences.keys))
        for w in FlowWord.allCases {
            if let brand = w.brand { #expect(FlowCases.file.words[w.rawValue] == ["en": brand, "es": brand]) }
        }
    }

    // MARK: the layout

    private struct Row: Decodable {
        struct Expect: Decodable {
            let turned: Bool
            let height: Double
            let scale: Double
            let stops: [String: [Double]]
            let texts: [Line]
            let ways: [[Double]]
            let runs: [[Double]]
        }
        struct Line: Decodable {
            let text: String
            let x: Double
            let y: Double
            init(from decoder: any Decoder) throws {
                var c = try decoder.unkeyedContainer()
                text = try c.decode(String.self)
                x = try c.decode(Double.self)
                y = try c.decode(Double.self)
            }
        }
        let `case`: String
        let width: Double
        let text: Double
        let lang: String
        let expect: Expect
    }

    private struct Rows: Decodable { let cases: [Row] }

    /// The contract's own letters: no real font has the same widths on two systems.
    private struct Ink: FlowInk {
        let text: Double
        var lineHeight: Double { 16 * text }
        func width(_ t: String) -> Double {
            t.reduce(0.0) { $0 + ("iljtfI1.,'() ".contains($1) ? 3.6 : "mwMW".contains($1) ? 10.2 : 6.8) } * text
        }
    }

    @Test func everythingStandsWhereTheContractSays() throws {
        let data = try Data(contentsOf: Contracts.url("sources/flow-layout.json"))
        let rows = try JSONDecoder().decode(Rows.self, from: data).cases
        #expect(rows.count > 100)
        for r in rows {
            let p = try #require(cases.first { $0.name == r.case }).picture
            let plan = FlowLayout.of(p, width: r.width, ink: Ink(text: r.text)) { FlowCases.word($0, r.lang) }
            let at = "\(r.case) \(r.width) \(r.text) \(r.lang)"
            func near(_ a: [Double], _ b: [Double], _ what: String) {
                let same = a.count == b.count && zip(a, b).allSatisfy { abs($0 - $1) <= 0.15 }
                #expect(same, "\(at) \(what): \(a), got \(b)")
            }
            #expect(plan.turned == r.expect.turned, "\(at)")
            near([r.expect.height], [plan.height], "height")
            #expect(abs(r.expect.scale - plan.textScale) < 0.002, "\(at)")
            #expect(Set(r.expect.stops.keys) == Set(plan.spots.map(\.stop.place.rawValue)), "\(at)")
            for s in plan.spots {
                near(r.expect.stops[s.stop.place.rawValue] ?? [], [s.at.x, s.at.y], s.stop.place.rawValue)
            }
            #expect(plan.texts.map(\.text) == r.expect.texts.map(\.text), "\(at)")
            for (a, b) in zip(r.expect.texts, plan.texts) { near([a.x, a.y], [b.x, b.y], b.text) }
            #expect(plan.tracks.count == r.expect.ways.count, "\(at)")
            for (want, t) in zip(r.expect.ways, plan.tracks) {
                let n = t.points.count
                var got = [0, n / 4, n / 2, n * 3 / 4, n - 1].flatMap { [t.points[$0].x, t.points[$0].y] }
                if let s = t.sign { got += [s.x, s.y] }
                if t.way.now == .broken || t.way.now == .held {
                    got += [t.points[t.cut].x, t.points[t.cut].y, t.disc]
                }
                near(want, got, "\(t.way.from) > \(t.way.to)")
            }
            near(r.expect.runs.flatMap { $0 }, plan.runs().flatMap { [Double($0.track), $0.start, $0.end] }, "drops")
        }
    }

    @Test func theDropsKeepTheContractsBeat() {
        #expect(FlowCases.file.beat == ["every": FlowBeat.every, "rest": FlowBeat.rest])
        var pace = Dictionary(uniqueKeysWithValues: FlowVia.allCases.map { ($0.rawValue, FlowBeat.pace($0)) })
        pace["shortest"] = FlowBeat.shortest
        pace["longest"] = FlowBeat.longest
        #expect(FlowCases.file.pace == pace)
        // as Android's: a pt over the internet takes longer than one nearby, and that longer than one within a phone
        #expect(FlowBeat.took(.internet, 60) == 960 && FlowBeat.took(.bluetooth, 60) == 480)
        #expect(FlowBeat.took(.phone, 60) == 240 && FlowBeat.took(.either, 300) == FlowBeat.longest)
        // short runs leave together, whatever their length; a long one still rests
        #expect(FlowBeat.rest(after: 400) == FlowBeat.every - 400)
        #expect(FlowBeat.rest(after: 1700) == FlowBeat.every - 1700)
        #expect(FlowBeat.rest(after: 6000) == FlowBeat.rest)
    }

    @Test func theDropStopsAtABreak() {
        func runs(_ title: String) -> [String] {
            let plan = FlowLayout.of(FlowCases.picture(title), width: 312, ink: Ink(text: 1)) {
                FlowCases.word($0, "en")
            }
            return plan.runs().map { r in
                let t = plan.tracks[r.track]
                return "\(t.way.from.rawValue) > \(t.way.to.rawValue)" + (r.until < t.points.count - 1 ? " stops" : "")
            }
        }
        #expect(
            runs("MiniMed 780G: the pump is out of the phone's reach") == ["sensor > pump", "pump > miniMed stops"])
        #expect(runs("Nothing connected yet").isEmpty)
    }
}
