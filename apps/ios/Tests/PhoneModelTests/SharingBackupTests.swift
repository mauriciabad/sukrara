// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Testing

@testable import PhoneModel

/// What the hub does so that the followers come along to a new iPhone, and nobody who was removed comes back with a backup.
struct SharingBackupTests {
    private let engines = HandEngines()
    private func begin() async -> LiveWorld {
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        return world
    }

    private func sharing(_ name: String = "Ana", _ followers: String...) -> SharingFacts {
        SharingFacts(
            state: .sharing, name: name, reach: .connected,
            followers: followers.map { Follower(id: $0, name: $0, since: .now, canAdd: false) })
    }

    private func again(_ world: LiveWorld) async {
        await world.logic.settled()
        world.endAndMakeAgain()
        await world.start()
    }

    private func soon(_ what: Comment, _ holds: () -> Bool) async {
        for _ in 0..<200 where !holds() { try? await Task.sleep(for: .milliseconds(5)) }
        #expect(holds(), what)
    }

    private let own = "Sukrara · npub1a"

    // MARK: iCloud Keychain

    /// The first invite asks before there is a key.
    @Test func theKeyGoesToTheKeychainOnceTheySaidYes() async {
        let world = await begin()
        engines.engine.facts = SharingFacts(state: .never, name: "Ana")
        await world.logic.settled()
        #expect(world.seen.sharing.backup.asksForCloud && world.seen.sharing.backup.startsInCloud)
        #expect(await world.logic.sharing.set(inCloud: true).isDone)
        #expect(world.cloud.items.isEmpty)
        engines.engine.facts = sharing()
        await soon("kept") { world.cloud.items == [own: .init(key: "nsec1a", name: "Ana")] }
        #expect(world.seen.sharing.backup.isInCloud && world.seen.sharing.backup.isSafe)
        #expect(!world.seen.sharing.backup.asksForCloud)
        #expect(world.seen.sharing.backup.others.isEmpty, "this iPhone's own is no other one")
    }

    /// An iPhone that shared before anybody asked: no start, name or picture sends the key anywhere, and the sharing page asks.
    @Test func withoutAYesNoKeyLeavesTheIPhone() async {
        let world = await begin()
        for name in ["Ana", "Anna"] {
            engines.engine.facts = sharing(name, "Berta")
            await soon("asked") { world.seen.sharing.backup.asksForCloud }
            #expect(await world.logic.sharing.set(name: name).isDone)
            world.logic.cameToFront()
            try? await Task.sleep(for: .milliseconds(50))
            #expect(world.cloud.items.isEmpty && !world.seen.sharing.backup.isInCloud)
            #expect(!world.seen.sharing.backup.isSafe && world.seen.sharing.backup.asksForCloud)
            await again(world)
        }
        #expect(await world.logic.sharing.startAnew().isDone)
        #expect(world.cloud.items.isEmpty)
        #expect(await world.logic.sharing.bring(.code("x", password: nil), replaces: true).isDone)
        #expect(world.cloud.items.isEmpty)
    }

    /// Whatever they answer, it isn't asked again.
    @Test(arguments: [true, false]) func itIsAskedOnce(_ answer: Bool) async {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        await soon("asked") { world.seen.sharing.backup.asksForCloud }
        #expect(await world.logic.sharing.set(inCloud: answer).isDone)
        await again(world)
        engines.engine.facts = sharing("Ana", "Berta")
        try? await Task.sleep(for: .milliseconds(50))
        #expect(!world.seen.sharing.backup.asksForCloud)
        #expect(world.seen.sharing.backup.isInCloud == answer && world.cloud.items.isEmpty != answer)
    }

    /// Another iPhone of the same person put it there: it is said so, and it stays.
    @Test func whatIsThereAlreadyStays() async {
        let world = await begin()
        world.cloud.items = [own: .init(key: "nsec1a", name: "Ana")]
        engines.engine.facts = sharing("Ana", "Berta")
        await soon("seen") { world.seen.sharing.backup.isInCloud }
        #expect(!world.seen.sharing.backup.asksForCloud && world.seen.sharing.backup.others.isEmpty)
        #expect(world.cloud.items.keys.sorted() == [own])
        #expect(await world.logic.sharing.set(inCloud: false).isDone)
        #expect(world.cloud.items.isEmpty && !world.seen.sharing.backup.isInCloud)
    }

    @Test func offTakesItOutAndStaysOff() async {
        let world = await begin()
        #expect(await world.logic.sharing.set(inCloud: true).isDone)
        engines.engine.facts = sharing()
        await soon("kept") { !world.cloud.items.isEmpty }
        #expect(await world.logic.sharing.set(inCloud: false).isDone)
        #expect(world.cloud.items.isEmpty && !world.seen.sharing.backup.isInCloud)
        #expect(!world.seen.sharing.backup.isSafe)
        await again(world)
        engines.engine.facts = sharing()
        try? await Task.sleep(for: .milliseconds(50))
        #expect(world.cloud.items.isEmpty && !world.seen.sharing.backup.isInCloud)
        #expect(await world.logic.sharing.set(inCloud: true).isDone)
        #expect(world.cloud.items.keys.sorted() == [own])
    }

    /// Nothing of one's own is read and the key can't be: the switch never says what didn't happen.
    @Test(arguments: [true, false]) func theSwitchSaysWhatIsTrue(_ isThere: Bool) async {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        if isThere { #expect(await world.logic.sharing.set(inCloud: true).isDone) }
        await again(world)
        engines.engine.identity = nil
        engines.engine.facts = SharingFacts(state: .notYours)
        await world.logic.settled()
        let before = world.cloud.items
        #expect(before.isEmpty != isThere)
        #expect(!(await world.logic.sharing.set(inCloud: !isThere).isDone))
        #expect(world.seen.sharing.backup.isInCloud == isThere && world.cloud.items == before)
        // it can be read: what they say is done
        engines.engine.identity = ("Sukrara · npub1a", "nsec1a")
        #expect(await world.logic.sharing.set(inCloud: !isThere).isDone)
        #expect(world.seen.sharing.backup.isInCloud != isThere && world.cloud.items.isEmpty == isThere)
    }

    /// The identity that was given up isn't offered as another iPhone's, by the same name.
    @Test func aNewIdentityTakesTheOldKeyOut() async {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        #expect(await world.logic.sharing.set(inCloud: true).isDone)
        #expect(world.cloud.items.keys.sorted() == [own])
        engines.engine.identity = ("Sukrara · npub1b", "nsec1b")
        #expect(await world.logic.sharing.startAnew().isDone)
        #expect(world.cloud.items.keys.sorted() == ["Sukrara · npub1b"])
        #expect(world.seen.sharing.backup.isInCloud && world.seen.sharing.backup.others.isEmpty)
        // iOS doesn't take the new one: the old one stays, better than none
        world.cloud.refuses = true
        engines.engine.identity = ("Sukrara · npub1c", "nsec1c")
        #expect(await world.logic.sharing.startAnew().isDone)
        #expect(world.cloud.items.keys.sorted() == ["Sukrara · npub1b"])
    }

    @Test func aRefusalIsSaid() async {
        let world = await begin()
        engines.engine.facts = SharingFacts(state: .never)
        await world.logic.settled()
        world.cloud.refuses = true
        #expect(await world.logic.sharing.set(inCloud: true).isDone, "there is no key yet")
        engines.engine.facts = sharing()
        await soon("said") { world.seen.sharing.backup.cloudFailed }
        #expect(!world.seen.sharing.backup.isSafe)
    }

    /// A new iPhone: nobody has a new invite to send.
    @Test func aNewIPhoneBringsThemFromTheKeychain() async throws {
        let world = await begin()
        world.cloud.items = [own: .init(key: "nsec1a", name: "Ana")]
        engines.engine.facts = SharingFacts(state: .never)
        world.logic.cameToFront()
        #expect(world.seen.sharing.backup.others.map(\.name) == ["Ana"])
        let mine = try #require(world.seen.sharing.backup.others.first)
        #expect(try await world.logic.sharing.bring(.cloud(mine.id), replaces: false).get() == 2)
        #expect(engines.engine.brought == ["nsec1a"])
        engines.engine.facts = sharing("Ana", "Berta", "Pau")
        await soon("it is the one in use") { world.seen.sharing.backup.others.isEmpty }
        #expect(world.cloud.items.keys.sorted() == [own] && world.seen.sharing.backup.isInCloud)
        world.cloud.items = [:]
        #expect(await world.logic.sharing.bring(.cloud(mine.id), replaces: true).failure == .notInCloud)
    }

    /// Those who were lost with the old iPhone are no longer, and a failure changes nothing.
    @Test func whoWasLostIsBack() async {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        await again(world)
        engines.engine.facts = SharingFacts(state: .never)
        #expect(world.seen.sharing.lost == ["Berta"])
        engines.engine.brings = .failure(.offline)
        #expect(await world.logic.sharing.bring(.code("x", password: nil), replaces: false).failure == .offline)
        #expect(world.seen.sharing.lost == ["Berta"])
        engines.engine.brings = .success(1)
        #expect(await world.logic.sharing.bring(.code("x", password: nil), replaces: false).isDone)
        #expect(world.seen.sharing.lost.isEmpty)
    }

    // MARK: A backup of the same iPhone (#410)

    private func mark(_ world: LiveWorld) -> URL { LiveFiles(paths: SukraraPaths(home: world.home)).thisIPhone }

    @Test func anOrdinaryStartAsksNothing() async {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        await again(world)
        #expect(!engines.engine.lines.contains("was put back"))
        #expect(FileManager.default.fileExists(atPath: mark(world).path))
    }

    @Test func theMarkIsInNoBackup() async throws {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        let values = try mark(world).resourceValues(forKeys: [.isExcludedFromBackupKey])
        #expect(values.isExcludedFromBackup == true)
    }

    @Test func aBackupIsNoticedUntilTheNewestListIsHere() async throws {
        let world = await begin()
        engines.engine.facts = sharing("Ana", "Berta")
        await world.logic.settled()
        try FileManager.default.removeItem(at: mark(world))
        for _ in 1...2 {
            world.endAndMakeAgain()
            await world.start()
            #expect(engines.engine.lines.first { $0.hasPrefix("was") || $0.hasPrefix("history") } == "was put back")
            engines.engine.facts = SharingFacts(state: .older)
            #expect(world.seen.sharing.olderList == ["Berta"] && world.seen.sharing.page == .older)
            #expect(SharingSign.of(world.seen.sharing) == .older)
            await world.logic.settled()
        }
        engines.engine.facts = sharing("Ana", "Carla")
        #expect(world.seen.sharing.olderList.isEmpty)
        await again(world)
        #expect(!engines.engine.lines.contains("was put back"))
    }

    /// An iPhone that shared before there was a mark is not one that came back.
    @Test func anUpdateIsNoBackup() async {
        let world = await begin()
        #expect(!engines.engine.lines.contains("was put back"))
        #expect(!FileManager.default.fileExists(atPath: mark(world).path))
    }

    // MARK: How the others see you

    @Test func thePictureStaysAndTheNameChanges() async {
        let world = await begin()
        let drop = Avatar.v1(c: 1, s: "drop", a: 0, n: 1)
        #expect(await world.logic.set(me: Me(name: "Ana", picture: drop)).isDone)
        #expect(await world.logic.sharing.set(name: "Anna").isDone)
        #expect(engines.engine.lines.suffix(2) == ["name Ana", "name Anna"])
        await again(world)
        #expect(engines.engine.me == Me(name: "Anna", picture: drop))
    }

    /// Whoever brings the followers of another phone looks to them as before.
    @Test func whatTheFollowersKnowComesAlong() async {
        let world = await begin()
        var facts = sharing("Ana", "Berta")
        facts.picture = .v1(c: 5, s: "cube", a: 15, n: 9)
        engines.engine.facts = facts
        await again(world)
        #expect(engines.engine.me == Me(name: "Ana", picture: facts.picture))
    }
}

extension Result where Failure == NotBrought {
    fileprivate var isDone: Bool { failure == nil }
    fileprivate var failure: NotBrought? { if case .failure(let why) = self { why } else { nil } }
}

/// What the pages say.
struct BackupWordsTests {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)

    @Test func theRowSaysWhetherANewPhoneWouldLoseThem() {
        var facts = SharingFacts(state: .sharing)
        #expect(Words.backup(facts).hasPrefix("None"))
        facts.backup.isInCloud = true
        #expect(Words.backup(facts) == "In iCloud Keychain")
        facts.backup.cloudFailed = true
        #expect(Words.backup(facts).hasPrefix("None"))
        facts.backup.codeKept = now
        #expect(Words.backup(facts) == "Recovery code")
        #expect(Words.backup(nil) == "A new phone keeps your followers")
    }

    @Test func aCodeWithAPasswordIsToldFromAPlainOne() {
        #expect(RecoveryPassword.isNeeded(for: "  ncryptsec1qqq"))
        #expect(!RecoveryPassword.isNeeded(for: "nsec1qqq"))
        #expect(!RecoveryPassword.isEnough("elevenchars") && RecoveryPassword.isEnough("twelve chars"))
    }

    @Test func whoIsReplacedIsNamed() {
        var facts = SharingFacts(state: .sharing)
        #expect(Words.replacing(facts) == nil)
        facts.followers = ["Berta", "Pau"].map { Follower(id: $0, name: $0, since: now, canAdd: false) }
        #expect(Words.replacing(facts)?.contains("Berta and Pau") == true)
    }

    @Test func everyFailureHasItsWords() {
        let all: [NotBrought] = [
            .needsPassword, .wrongPassword, .notACode, .offline, .noList, .unreadable, .otherShares, .same, .cancelled,
            .notAllowed, .notStored, .notInCloud,
        ]
        #expect(Set(all.map(Words.notBrought)).count == all.count)
    }
}
