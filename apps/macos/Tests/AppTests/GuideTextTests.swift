// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraGraph

/// The *What the Symbols Mean* window says THE guide's words (contracts/guide/guide.json, Android's GuideStringsTest the same): every
/// section's heading, symbol's name and item's sentence in English in the code, in Spanish in the String Catalog, the title's Spanish
/// too; and the panel's guide tip follows its rule (`GuideTip`, Android's `BannerKind.LearnTheCard`).
struct GuideTextTests {
    static var guide: [String: Any] {
        let data = try? Data(contentsOf: Contracts.url("guide/guide.json"))
        return data.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] } ?? [:]
    }

    /// The Mac's Title Case: every word but the short ones inside.
    static func titleCase(_ s: String) -> String {
        s.split(separator: " ").enumerated().map { i, w in
            let short = ["a", "an", "and", "the", "of", "on", "to", "in"].contains(w)
            return i > 0 && short ? String(w) : w.prefix(1).uppercased() + w.dropFirst()
        }.joined(separator: " ")
    }

    @Test func everySentenceIsTheContracts() throws {
        let catalog = try LocalizationTests().catalogValues()
        let guide = Self.guide
        let sections = try #require(guide["sections"] as? [[String: Any]])
        // the page's own words: its title (the window's in Title Case, the tip's plain), what it is, its first line, the tip
        let title = try #require((guide["title"] as? [String: String])?["en"])
        #expect(GuideText.titleEnglish == Self.titleCase(title))
        for (key, text) in [
            ("title", GuideText.titleEnglish), ("title", GuideText.tipTitleEnglish),
            ("summary", GuideText.summaryEnglish),
            ("intro", GuideText.introEnglish), ("tip", GuideText.tipEnglish),
        ] {
            let words = try #require(guide[key] as? [String: String], "\(key)")
            if text != GuideText.titleEnglish { #expect(text == words["en"], "\(key)") }
            #expect(catalog[text]?["es"] == words["es"], "\(key) es")
        }
        for s in sections {
            let id = try #require(s["id"] as? String)
            #expect(GuideText.sectionEnglish(id) == s["en"] as? String, "section \(id)")
            #expect(catalog[GuideText.sectionEnglish(id)]?["es"] == s["es"] as? String, "section \(id) es")
            for o in s["items"] as? [[String: Any]] ?? [] {
                let item = try #require(o["id"] as? String)
                let name = o["name"] as? [String: String]
                #expect(GuideText.english(item) == o["en"] as? String, "\(item)")
                #expect(GuideText.nameEnglish(item) == name?["en"], "\(item)'s name")
                for (text, es) in [(GuideText.english(item), o["es"] as? String), (name?["en"], name?["es"])] {
                    if let text { #expect(catalog[text]?["es"] == es, "\(text) es") }
                }
            }
        }
    }

    /// Every symbol the window shows has its name and every other item its sentence, read as it is ("90%" stays).
    @Test func everyItemHasItsWords() {
        for item in Guide.items {
            #expect(
                (item.part.symbol ? GuideText.nameEnglish(item.id) : GuideText.english(item.id)) != nil, "\(item.id)")
            for text in [GuideText.nameEnglish(item.id), GuideText.english(item.id)].compactMap(\.self) {
                #expect(L10n.raw(text) == text, "\(item.id)")
            }
        }
    }

    @Test func theTipShowsADayAfterTheFirstUseUntilClosed() {
        let first = Date(timeIntervalSince1970: 1_800_000_000)
        let day = first.addingTimeInterval(GuideTip.after)
        let f = GuideTip.Facts(firstUse: first)
        // the first day: not yet; a day on: shown
        #expect(!GuideTip.shows(f, now: first.addingTimeInterval(23 * 3600)))
        #expect(GuideTip.shows(f, now: day))
        // never while an alert is under way, another notice shows, setup is open or the card isn't shown
        var g = f
        g.alerting = true
        #expect(!GuideTip.shows(g, now: day))
        g = f
        g.otherNotice = true
        #expect(!GuideTip.shows(g, now: day))
        g = f
        g.setupDone = false
        #expect(!GuideTip.shows(g, now: day))
        g = f
        g.cardShown = false
        #expect(!GuideTip.shows(g, now: day))
        // closed (Show Symbols or Not Now): for good; an unknown first use: never
        g = f
        g.closed = true
        #expect(!GuideTip.shows(g, now: day.addingTimeInterval(30 * 86_400)))
        #expect(!GuideTip.shows(GuideTip.Facts(firstUse: nil), now: day))
    }

    /// The first use is the data folder's creation date: none before the first launch made it.
    @Test func theFirstUseIsTheDataFolders() throws {
        let home = FileManager.default.temporaryDirectory.appending(path: "guide-tip-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: home) }
        let paths = SukraraPaths(home: home)
        #expect(GuideTip.firstUse(paths) == nil)
        try FileManager.default.createDirectory(at: paths.appSupport, withIntermediateDirectories: true)
        let made = try #require(GuideTip.firstUse(paths))
        #expect(abs(made.timeIntervalSinceNow) < 60)
    }

    /// The model's answer: closing it (either button) stores it and hides it.
    @Test @MainActor func closingTheTipStoresIt() {
        let model = AppModel(
            plan: LaunchPlan(
                mode: .normal, services: .none,
                data: .isolated(root: FileManager.default.temporaryDirectory.appending(path: "guide-\(UUID())"))))
        model.firstUse = Date().addingTimeInterval(-2 * 86_400)
        var stored = false
        model.onGuideTipClosed = { stored = true }
        #expect(model.showsGuideTip(at: Date(), setupDone: true) == (model.notMonitoringReason == nil))
        model.closeGuideTip()
        #expect(stored)
        #expect(!model.showsGuideTip(at: Date(), setupDone: true))
    }
}
