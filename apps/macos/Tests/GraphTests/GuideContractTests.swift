// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraTesting
import Testing

@testable import SukraraGraph

/// The card guide's sections and items are THE guide's (contracts/guide/guide.json, Android's GuideContractTest the
/// same): the same ids in the same order, each with its part, width and pump flag, a symbol with a name, and an example the
/// renderer draws.
struct GuideContractTests {
    static var sections: [[String: Any]] {
        let url = Contracts.url("guide/guide.json")
        guard let data = FileManager.default.contents(atPath: url.path),
            let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else {
            Issue.record("contracts/guide/guide.json unreadable")
            return []
        }
        return root["sections"] as? [[String: Any]] ?? []
    }

    @Test func sectionsAndItemsAreTheContracts() {
        let sections = Self.sections
        #expect(sections.map { $0["id"] as? String } == Guide.sections.map(\.id))
        for (s, section) in zip(sections, Guide.sections) {
            let items = s["items"] as? [[String: Any]] ?? []
            #expect(items.map { $0["id"] as? String } == section.items.map(\.id), "\(section.id) items")
            for (o, item) in zip(items, section.items) {
                #expect(o["part"] as? String == item.part.rawValue, "\(item.id) part")
                #expect((o["slots"] as? NSNumber)?.intValue == item.slots, "\(item.id) slots")
                #expect((o["pump"] as? Bool) == item.pump, "\(item.id) pump")
                #expect((o["name"] != nil) == item.part.symbol, "\(item.id) has a name")
            }
        }
    }

    /// Without a pump: no pump item, and no section left empty.
    @Test func sectionsWithoutAPumpLeaveThePumpOut() {
        let shown = Guide.sections(pump: false)
        #expect(!shown.flatMap(\.items).contains { $0.pump })
        #expect(!shown.contains { $0.items.isEmpty })
        #expect(Guide.sections(pump: true).flatMap(\.items).count == Guide.items.count)
    }

    /// Every item's example draws through the `guide` surface: a picture whose layout has elements, at its size.
    @Test func everyItemDraws() {
        for item in Guide.items {
            let size = Guide.size(item)
            let lay = Guide.layout(item, ctx: cardContext(size))
            #expect((lay == nil) == (item.part.card == nil), "\(item.id)")
            if let lay {
                #expect(!lay.elements.isEmpty, "\(item.id) draws nothing")
                #expect(lay.surface == .guide)
            }
            for dark in [false, true] {
                let img = Guide.image(
                    item, config: GraphConfig(), unit: .mgdl, dark: dark, surface: .guide, scale: 2, words: .en)
                #expect(img?.width == Int(size.width * 2) && img?.height == Int(size.height * 2), "\(item.id)")
                // a symbol without a card: something stands on the card's ground
                let data = img?.dataProvider?.data.map { $0 as Data } ?? Data()
                let pixels = stride(from: 0, to: data.count - 3, by: 4).lazy.map { data[$0..<($0 + 4)].map { $0 } }
                #expect(pixels.contains { $0 != data.prefix(4).map { $0 } }, "\(item.id) draws nothing")
            }
        }
    }
}
