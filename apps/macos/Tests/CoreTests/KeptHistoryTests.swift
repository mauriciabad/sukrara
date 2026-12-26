// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

/// Leaving a link with *Keep it*: the follow's readings and treatments move aside as the wearer's kept history, listed
/// newest first and deleted on request (Settings › Source's *Also on this Mac*).
@Suite struct KeptHistoryTests {
    @Test func keepingMovesTheFilesAsideAndListsThem() throws {
        let root = FileManager.default.temporaryDirectory.appending(path: "kept-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        let kept = root.appending(path: "kept")
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        try Data("t_ms,mgdl,rate\n".utf8).write(to: root.appending(path: "readings.csv"))
        let id = KeptHistory.id(.sukrara, "AB:cd/12")
        #expect(id.hasPrefix("sukrara-ab_cd_12-"))
        KeptHistory.keep(
            from: root, files: ["readings.csv", "treatments.json"],
            as: KeptHistory.Info(id: id, name: "Ana", keptAt: 100), in: kept)
        #expect(!FileManager.default.fileExists(atPath: root.appending(path: "readings.csv").path))
        #expect(
            FileManager.default.fileExists(
                atPath: KeptHistory.folder(id, in: kept).appending(path: "readings.csv").path))
        KeptHistory.keep(
            from: root, files: [],
            as: KeptHistory.Info(id: KeptHistory.id(.libreLinkUp, "leo"), name: nil, keptAt: 200),
            in: kept)
        let list = KeptHistory.list(in: kept)
        #expect(list.map(\.id) == ["libreLinkUp-leo", id] && list.last?.name == "Ana" && list.last?.kind == .sukrara)
        KeptHistory.delete(id, in: kept)
        #expect(KeptHistory.list(in: kept).map(\.id) == ["libreLinkUp-leo"])
    }

    /// What each goes on from is only known while all of them can be read: until then nobody may say that nothing else was logged.
    @Test func whichGoesOnFromWhichIsKnownOnlyOnceAllCanBeRead() throws {
        let kept = FileManager.default.temporaryDirectory.appending(path: "kept-\(UUID().uuidString)")
        let fm = FileManager.default, now = Date()
        defer {
            try? fm.setAttributes([.posixPermissions: 0o755], ofItemAtPath: kept.path)
            try? fm.removeItem(at: kept)
        }
        func isWhole(_ at: Date = now) -> Bool { KeptHistory.listed(in: kept, now: at).isWhole }
        #expect(isWhole(), "nothing was ever kept")
        var info = KeptHistory.Info(id: "libreLinkUp-ana", name: "Ana", keptAt: 100)
        info.continuedBy = "nightscout-x"
        KeptHistory.write(info, in: kept)
        try Data().write(to: kept.appending(path: ".DS_Store"))
        #expect(isWhole() && KeptHistory.listed(in: kept, now: now).all == [info])
        try fm.setAttributes([.posixPermissions: 0], ofItemAtPath: kept.path)
        #expect(!isWhole())
        try fm.setAttributes([.posixPermissions: 0o755], ofItemAtPath: kept.path)
        // its own word can't be read, or is damaged, and what it kept is of the days asked about
        let file = KeptHistory.folder(info.id, in: kept).appending(path: KeptHistory.infoFile)
        try fm.setAttributes([.posixPermissions: 0], ofItemAtPath: file.path)
        #expect(!isWhole())
        try fm.setAttributes([.posixPermissions: 0o644], ofItemAtPath: file.path)
        #expect(isWhole())
        try Data("{".utf8).write(to: file)
        #expect(!isWhole() && isWhole(now.addingTimeInterval(73 * 3600)))
        // left with *Keep it* on a full disk: its files are there, and it says nothing of itself
        try fm.removeItem(at: file)
        #expect(isWhole(), "nothing in it")
        let left = KeptHistory.folder("sukrara-ana", in: kept)
        try StoreFiles.write(Data("t_ms,mgdl,rate\n".utf8), to: left.appending(path: ReadingsFileStore.fileName))
        #expect(!isWhole() && isWhole(now.addingTimeInterval(73 * 3600)))
    }

    /// A damaged log of one it goes on from counts as long as the copy that a store makes of one: three days, not for good.
    @Test(arguments: ["libreLinkUp-ana", "lanJuggluco-network"]) func aDamagedLogCountsForThreeDays(_ id: String)
        async throws
    {
        let kept = FileManager.default.temporaryDirectory.appending(path: "kept-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: kept) }
        let folder = KeptHistory.folder(id, in: kept), now = Date()
        let file = folder.appending(
            path: id.hasPrefix("lan") ? TreatmentFileStore.fileName : KeptHistory.stateFile)
        func isMissing(_ at: Date = now) async -> Bool {
            #expect(await KeptHistory.treatments(.init(id: id, name: nil), in: kept, now: at).isEmpty)
            return UnreadFiles.shared.lacks(.log, in: [folder], now: at)
        }
        #expect(await !isMissing())
        try StoreFiles.write(Data("{".utf8), to: file)
        #expect(await isMissing())
        #expect(await !isMissing(now.addingTimeInterval(73 * 3600)))
        // one that can't be read now is another thing: it counts until it can be
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: file.path)
        #expect(await isMissing(now.addingTimeInterval(73 * 3600)))
        try FileManager.default.removeItem(at: file)
        #expect(await !isMissing())
    }

    /// A folder is one person's: two keys that look alike as file names, or alike in their first letters, have two.
    @Test func twoPeopleNeverShareAFolder() {
        let partner = "a.very.long.care.partner.name@some-hospital.example.org"
        let keys = [
            "ana.b/ana.b", "ana-b/ana-b", "ana_b/ana_b", "ANA.b/ana.b", partner + "/ana@example.org",
            partner + "/leo@example.org", "https://ns.example.org/Ana", "https://ns.example.org/ana",
        ]
        #expect(Set(keys.map { KeptHistory.id(.miniMed, $0) }).count == keys.count)
        // on any Mac's disk, whatever its letter case
        #expect(Set(keys.map { KeptHistory.id(.miniMed, $0).lowercased() }).count == keys.count)
        #expect(KeptHistory.id(.libreLinkUp, "leo") == "libreLinkUp-leo")
    }

    /// A history whose `kept.json` never got written (a full disk, a crash) is listed with what its folder says; one that
    /// holds nothing isn't.
    @Test func aHistoryIsListedWithoutItsKeptFile() async throws {
        let kept = FileManager.default.temporaryDirectory.appending(path: "kept-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: kept) }
        let id = KeptHistory.id(.libreLinkUp, "ana")
        let folder = KeptHistory.folder(id, in: kept)
        let state = folder.appending(path: KeptHistory.stateFile)
        try StoreFiles.write(JSONEncoder().encode(LibreLinkUpState(patient: "ana", name: "Ana")), to: state)
        #expect(KeptHistory.list(in: kept).isEmpty)
        try await ReadingsFileStore(directory: folder).merge([Reading(t: Date(timeIntervalSince1970: 1), mgdl: 100)])
        let info = try #require(KeptHistory.list(in: kept).first)
        #expect(info.id == id && info.name == "Ana" && info.kind == .libreLinkUp && info.keptAt > 0)
        // left for good: what holds nothing goes, the rest says who it is
        KeptHistory.left(KeptHistory.Info(id: id, name: "Ana", keptAt: 7), logged: false, in: kept)
        #expect(KeptHistory.info(id, in: kept)?.keptAt == 7)
        try FileManager.default.removeItem(at: folder.appending(path: "readings-months"))
        KeptHistory.left(KeptHistory.Info(id: id, name: "Ana", keptAt: 8), logged: false, in: kept)
        #expect(!FileManager.default.fileExists(atPath: folder.path))
    }
}
