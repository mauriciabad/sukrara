// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Testing

@testable import SukraraGraph

/// *Make them smaller*: how many metrics stand beside the glucose and at what size (contracts/graph/layout/rules.json
/// `smaller`; Android's MetricRoomTest).
struct MetricRoomTests {
    static let rule = GraphFixtures.object("layout/rules.json").child("smaller")
    static var cases: [JSON] { (rule["cases"] as? [[String: Any]] ?? []).map(JSON.init) }

    @Test func theRulesNumbers() {
        #expect(Self.cases.count >= 10)
        #expect(MetricRoom.min == CGFloat(Self.rule.number("min")!))
        #expect(MetricRoom.share == CGFloat(Self.rule.number("share")!))
        #expect(MetricRoom.minSize == CGFloat(Self.rule.number("slot")!))
    }

    @Test(arguments: cases)
    func room(_ c: JSON) {
        let w = CGFloat(c.number("w")!), h = CGFloat(c.number("h")!)
        let size = min(h * 0.96, 84)
        let extra = (c["extra"] as? [NSNumber])?.map { CGFloat($0.doubleValue) }
        func room(smaller: Bool) -> (count: Int, scale: CGFloat) {
            MetricRoom.of(
                w: w, h: h, size: size, gap: size * 0.14, d: 1, want: Int(c.number("want")!),
                alone: c.bool("alone") == true, smaller: smaller
            ) { n in (extra.flatMap { $0.indices.contains(n - 1) ? $0[n - 1] : nil } ?? 0) * size / 2 }
        }
        let got = room(smaller: true)
        #expect(got.count == Int(c.number("count")!))
        #expect(abs(got.scale - CGFloat(c.number("scale")!)) <= 0.005, "\(got.scale)")
        let fewer = room(smaller: false)
        #expect(fewer.scale == 1 && got.count >= fewer.count)
    }
}
