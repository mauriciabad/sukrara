// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// *Report a Problem*: what is kept, what goes and what stays out. Android's rules themselves are tested where they are
/// (`RedactTest`, and `ReportTest` in Kotlin/ for the Apple build).
struct HelpTests {
    private let files = ReportFiles(root: .temporaryDirectory.appending(path: "help-\(UUID().uuidString)"))
    private let now = Date(timeIntervalSince1970: 1_798_257_600)

    /// Stands in for Android's: takes out the names, and says so.
    private struct Rules: ReportRules {
        func scrub(_ lines: [String], without names: Set<String>) -> [String] {
            lines.map { line in names.reduce(line) { $0.replacingOccurrences(of: $1, with: "<name>") } }
        }
        func body(words: String, about: [String]) -> String { ([words] + about).joined(separator: "\n") }
        func file(_ parts: [(title: String, text: String)]) -> String {
            parts.filter { !$0.text.isEmpty }.map { "== \($0.title) ==\n\($0.text)" }.joined(separator: "\n")
        }
        func crash(_ record: String, about: Bool) -> String { about ? record : "without the phone" }
    }

    private struct Log: ActivityLog {
        var said: [String] = []
        func lines() -> [String] { said }
    }

    private func desk(
        _ kind: ReportKind = .problem, log: [String] = [], rules: (any ReportRules)? = Rules(), names: Set<String> = [],
        source: SourceFacts = .init(person: .yours, kind: .sensor)
    ) -> ReportDesk {
        ReportDesk(
            kind,
            facts: ReportFacts(
                version: "0.2.0", build: "7", model: "iPhone18,1", system: "iOS 27.1", source: source,
                phone: PhoneFacts(notifications: .allowed, alarms: .denied, bluetooth: .allowed)),
            files: files, log: Log(said: log), rules: rules, names: names, now: { now })
    }

    private func line(_ ago: TimeInterval, _ words: String) -> String {
        "\(now.addingTimeInterval(-ago).formatted(.iso8601)) \(words)"
    }

    private func text(_ message: ReportMessage) -> String {
        message.files.first { $0.type == "text/plain" }.map { String(decoding: $0.data, as: UTF8.self) } ?? ""
    }

    @Test func aDraftIsKeptUntilItIsSentOrDeleted() {
        let first = desk()
        first.edit { $0.words = "It stopped" }
        first.keep()
        #expect(files.draft(.problem)?.at == now)
        #expect(files.draft(.idea) == nil)

        let later = desk()
        #expect(later.draft.words == "It stopped")
        later.delete()
        #expect(later.draft.words.isEmpty && later.isDeleted && files.draft(.problem) == nil)
        later.undoDelete()
        #expect(later.draft.words == "It stopped" && files.draft(.problem) != nil)

        later.delete()
        later.forgetDeleted()
        later.undoDelete()
        #expect(later.draft.words.isEmpty)

        later.edit { $0.words = "Again" }
        later.keep()
        later.sent()
        #expect(files.draft(.problem) == nil)
    }

    @Test func aPageLeftEmptyKeepsNothing() {
        let desk = desk()
        desk.edit { $0.words = "  \n" }
        desk.edit { $0.place = .widget }
        desk.keep()
        #expect(files.draft(.problem) == nil)
    }

    @Test func eachPartGoesOnlyWhileItsSwitchIsOn() async {
        files.save(CrashRecord(at: now.addingTimeInterval(-3600), text: "signal: 5"))
        let desk = desk(log: [line(60, "link: connected")])
        desk.edit { $0.words = "It stopped" }
        var message = await desk.message()
        #expect(message.body.contains("It stopped") && message.body.contains("iPhone18,1"))
        #expect(message.body.contains("Alarms: off") && !message.body.contains("Notifications: off"))
        #expect(text(message).contains("signal: 5") && text(message).contains("link: connected"))

        desk.edit { $0.about = false }
        desk.edit { $0.crash = false }
        desk.edit { $0.activity = false }
        message = await desk.message()
        #expect(!message.body.contains("iPhone18,1") && message.files.isEmpty)
    }

    @Test func anOldCrashIsNoNews() {
        files.save(CrashRecord(at: now.addingTimeInterval(-8 * 24 * 3600), text: "old"))
        #expect(desk().crash == nil)
        // the newest stays, whatever comes after it
        files.save(CrashRecord(at: now, text: "new"))
        files.save(CrashRecord(at: now.addingTimeInterval(-60), text: "late"))
        #expect(desk().crash?.text == "new")
    }

    @Test func theLogGoesWithoutNamesAndAsFarBackAsChosen() async {
        let log = [
            line(72 * 3600, "three days ago"), line(30 * 3600, "yesterday"), "  its second line",
            line(3600, "Ana follows"),
        ]
        let desk = desk(log: log, names: ["Ana"])
        var sent = text(await desk.message())
        #expect(!sent.contains("three days ago") && sent.contains("yesterday") && sent.contains("its second line"))
        #expect(sent.contains("<name> follows") && !sent.contains("Ana"))
        desk.edit { $0.span = .day }
        sent = text(await desk.message())
        #expect(!sent.contains("yesterday") && sent.contains("follows"))
        desk.edit { $0.span = .all }
        #expect(text(await desk.message()).contains("three days ago"))
    }

    @Test func withoutAndroidsRulesNoLogGoes() async {
        files.save(CrashRecord(at: now, text: "signal: 5"))
        let desk = desk(log: [line(60, "Ana follows")], rules: nil)
        desk.edit { $0.words = "It stopped" }
        let message = await desk.message()
        #expect(message.files.isEmpty && desk.crash == nil && !desk.canSendLog)
        #expect(message.body.hasPrefix("It stopped"))
    }

    @Test func anIdeaHasOnlyItsWordsPicturesAndTheVersion() async {
        let desk = desk(.idea, log: [line(60, "link: connected")])
        desk.edit { $0.words = "A bigger clock" }
        let message = await desk.message()
        #expect(message.body.contains("0.2.0") && !message.body.contains("iOS 27.1") && message.files.isEmpty)
    }

    @Test func aFollowersReportNamesNoSensor() {
        let facts = desk(source: .init(person: .theirs, kind: .sukrara)).facts
        #expect(facts.summary(.problem).contains("follower") && !facts.summary(.problem).contains("Libre"))
    }

    @Test func twoLogsAreOneByTime() {
        let a = [line(30, "a1"), "  more of a1", line(10, "a2")], b = [line(20, "b1")]
        #expect(ReportLines.merged([a, b]).map { $0.suffix(2) } == ["a1", "a1", "b1", "a2"])
    }

    @Test func linesSayTheTimeOfThisIPhone() throws {
        let zone = try #require(TimeZone(identifier: "Europe/Madrid"))
        #expect(
            ReportLines.since(nil, in: ["2026-12-26T03:12:09.250Z link: lost"], zone: zone)
                == ["2026-12-26 04:12:09 link: lost"])
        #expect(ReportLines.zone(zone, at: now) == "UTC+1")
    }

    // MARK: Covering a picture

    private func dragged(_ boxes: inout CoverBoxes, from: CGPoint, to: CGPoint) {
        boxes.down(from, reach: 5)
        boxes.move(to)
        boxes.up(least: 4)
    }

    @Test func boxesAreDrawnMovedResizedAndTakenBack() {
        var boxes = CoverBoxes(size: CGSize(width: 100, height: 200))
        dragged(&boxes, from: CGPoint(x: 40, y: 40), to: CGPoint(x: 20, y: 20))
        #expect(boxes.all == [CGRect(x: 20, y: 20, width: 20, height: 20)])
        // not over the picture's edge
        dragged(&boxes, from: CGPoint(x: 30, y: 30), to: CGPoint(x: 300, y: 40))
        #expect(boxes.all == [CGRect(x: 80, y: 30, width: 20, height: 20)])
        dragged(&boxes, from: CGPoint(x: 80, y: 30), to: CGPoint(x: 60, y: 10))
        #expect(boxes.all == [CGRect(x: 60, y: 10, width: 40, height: 40)])
        // a tap draws nothing and is no change
        boxes.down(CGPoint(x: 5, y: 150), reach: 5)
        boxes.up(least: 4)
        #expect(boxes.all.count == 1 && boxes.chosen == nil)
        boxes.undo()
        boxes.undo()
        boxes.undo()
        #expect(boxes.all.isEmpty && !boxes.canUndo)
    }

    @Test func whatIsUnderABoxIsntInThePicture() throws {
        let page = try #require(
            CGContext(
                data: nil, width: 40, height: 80, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue))
        page.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
        page.fill(CGRect(x: 0, y: 0, width: 40, height: 80))
        let picture = try #require(page.makeImage())
        // at its top
        let covered = try #require(ReportPicture.covered(picture, by: [CGRect(x: 0, y: 0, width: 40, height: 20)]))
        let data = try #require(ReportPicture.file(covered)), back = try #require(ReportPicture.read(data))
        // whatever order the file's colours come in: drawn anew in grey, whose rows count from the top
        let grey = try #require(
            CGContext(
                data: nil, width: back.width, height: back.height, bitsPerComponent: 8, bytesPerRow: back.width,
                space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue))
        grey.draw(back, in: CGRect(x: 0, y: 0, width: back.width, height: back.height))
        let pixels = try #require(grey.data).assumingMemoryBound(to: UInt8.self)
        func light(_ y: Int) -> UInt8 { pixels[y * back.width + 20] }
        #expect(light(5) < 10 && light(60) > 245)
    }

    @Test func aPictureIsKeptWithTheDraftAndReplaced() throws {
        let desk = desk()
        #expect(desk.addPicture(Data([1])))
        let name = try #require(desk.draft.pictures.first)
        #expect(desk.addPicture(Data([2]), instead: name))
        #expect(
            desk.draft.pictures.count == 1
                && !FileManager.default.fileExists(atPath: files.picture(.problem, name).path))
        desk.removePicture(desk.draft.pictures[0])
        #expect(files.draft(.problem) == nil)
    }
}
