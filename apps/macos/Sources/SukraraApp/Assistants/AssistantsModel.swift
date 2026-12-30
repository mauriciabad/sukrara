// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import Observation
import SukraraCore
import SukraraGraph

/// A program the person let ask: its name, when it last did, and the hash of the secret it was given (the secret itself
/// isn't kept here).
struct AssistantProgram: Codable, Equatable, Identifiable {
    enum Kind: String, Codable { case claude, chatGPT, other }

    var id = UUID()
    var kind: Kind
    var name: String
    var hash: String
    var asked: Date?

    static func hash(_ secret: String) -> String { Data(SHA256.hash(data: Data(secret.utf8))).base64EncodedString() }
}

/// Settings › Assistants and what is behind it (docs/69): the switch, the programs that may ask, and the answers. Off,
/// nothing listens. Only asking: there is no call that logs, changes or mutes.
@Observable
final class AssistantsModel {
    @ObservationIgnored private let file: URL?
    @ObservationIgnored private let socket: URL?
    /// What the answers are made from, as the card has it now.
    @ObservationIgnored var facts: () -> AssistantFacts? = { nil }
    /// Brings the stored history up to date, before a period is told.
    @ObservationIgnored var refresh: () async -> Void = {}
    /// Whose glucose that is (Settings › Assistants says it by name).
    @ObservationIgnored var whose: () -> AssistantFacts.Whose? = { nil }
    /// Where an app is on this Mac, by its bundle id.
    @ObservationIgnored var installed: @MainActor (String) -> URL? = AssistantSetup.app
    @ObservationIgnored private var listener: AssistantListener?
    private(set) var programs: [AssistantProgram] = []
    private(set) var on = false
    /// On, and macOS doesn't let Sukrara listen.
    private(set) var failed = false

    /// Turned off by itself: another person's glucose shows than when it was turned on.
    private(set) var moved = false
    /// Who shows now (`AppModel.shownIdentity`); nil = not known yet.
    @ObservationIgnored var person: () -> String? = { nil }
    /// Turns the stored switch off.
    @ObservationIgnored var turnOff: () -> Void = {}
    /// For whose glucose the switch was turned on.
    @ObservationIgnored private var allowed: String?

    private struct Kept: Codable {
        var v = 1
        var programs: [AssistantProgram]
        var person: String?
    }

    /// `socket`: where to listen; nil = this run never does (dev, fixture, snapshot runs). `programs`: a render's.
    init(file: URL? = nil, socket: URL? = nil, programs: [AssistantProgram] = []) {
        self.file = file
        self.socket = socket
        self.programs = programs
        if let file, let data = try? Data(contentsOf: file),
            let kept = try? JSONDecoder().decode(Kept.self, from: data), kept.v == 1
        {
            self.programs = kept.programs
            allowed = kept.person
        }
    }

    var available: Bool { socket != nil }

    func set(on: Bool) {
        guard on != self.on, let socket else { return }
        self.on = on
        listener?.stop()
        listener = nil
        guard on else {
            failed = false
            allowed = nil
            return save()
        }
        moved = false
        checkPerson()
        guard self.on else { return }  // it was given for someone else, and is off again
        listener = AssistantListener(at: socket) { [weak self] question in
            guard let answer = await self?.answer(question) else { return .off() }
            return answer
        }
        failed = listener == nil
    }

    /// The yes was for one person's glucose: with another's on this Mac (a new source, someone else followed) it is off
    /// until it is given again. Asked when the person changes and before every answer.
    func checkPerson() {
        guard on, let now = person(), now != allowed else { return }
        guard allowed != nil else {
            allowed = now
            return save()
        }
        turnOff()
        set(on: false)
        moved = true
    }

    /// The same person's site has another address: the yes goes along.
    func siteMoved(from: String, to: String) {
        guard allowed == from else { return }
        allowed = to
        save()
    }

    // MARK: programs

    func program(_ kind: AssistantProgram.Kind) -> AssistantProgram? { programs.first { $0.kind == kind } }

    /// A secret of its own for a program; one of each name, so connecting again ends the one before.
    func connect(_ kind: AssistantProgram.Kind, name: String) -> String {
        let secret = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0).base64EncodedString() }
            .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
        let before = programs.count
        programs.removeAll { $0.kind == kind && $0.name == name }
        let ends = programs.count < before
        programs.append(AssistantProgram(kind: kind, name: name, hash: AssistantProgram.hash(secret)))
        save(ends: ends)
        return secret
    }

    /// Its secret no longer opens anything, at once.
    func remove(_ id: AssistantProgram.ID) {
        programs.removeAll { $0.id == id }
        save(ends: true)
    }

    /// *Undo* after a removal: the secret it has opens again.
    func restore(_ program: AssistantProgram) {
        guard !programs.contains(where: { $0.kind == program.kind && $0.name == program.name }) else { return }
        programs.append(program)
        save()
    }

    /// `ends`: a secret that is in the file must open nothing any more.
    private func save(ends: Bool = false) {
        guard let file else { return }
        do {
            try FileManager.default.createDirectory(
                at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(Kept(programs: programs, person: allowed)).write(to: file, options: .atomic)
            try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file.path)
        } catch {
            // a full disk: a program that was just removed must not be back after a restart. Better none than that one, but
            // only then: when one last asked isn't worth the others
            guard ends else { return }
            chmod(file.path, 0o600)
            truncate(file.path, 0)
        }
    }

    // MARK: answers

    /// The answer to what arrived at the socket: only for a secret given here and not removed.
    func answer(_ question: Data) async -> AssistantReply {
        checkPerson()
        guard on else { return .off() }
        guard let call = AssistantLink.Call(question) else { return .updated() }
        let hash = AssistantProgram.hash(call.secret)
        guard let at = programs.firstIndex(where: { $0.hash == hash }) else { return .notConnected() }
        guard let ask = AssistantQuestion(action: call.action, arguments: call.arguments) else { return .unknown() }
        if programs[at].kind == .claude { AssistantSetup.clear() }  // it has read its file
        // the row says it in minutes: no write for every question
        let before = programs[at].asked
        programs[at].asked = Date()
        if before.map({ Date().timeIntervalSince($0) >= 60 }) ?? true { save() }
        AppLog.app.info("assistant asked: \(call.action, privacy: .public)")
        let readsAgain =
            if case .period = ask { true } else if case .treatments = ask { facts()?.log == .unread } else { false }
        if readsAgain {
            await refresh()
            checkPerson()  // someone else's may show by now
            guard on else { return .off() }
        }
        let reply = await answer(ask)
        // disconnected, or turned off, while it was worked out
        guard on else { return .off() }
        return programs.contains { $0.hash == hash } ? reply : .notConnected()
    }

    func answer(_ question: AssistantQuestion) async -> AssistantReply {
        guard let facts = facts() else { return .closed() }
        return await Self.work(question, facts)
    }

    /// The same for Spotlight and Shortcuts, which open Sukrara when it isn't: its first seconds have no reading yet.
    func answerSoon(_ question: AssistantQuestion, started: ContinuousClock.Instant) async -> AssistantReply {
        if case .period = question { await refresh() }
        var facts = self.facts()
        if case .treatments = question, facts?.log == .unread {
            await refresh()
            facts = self.facts()
        }
        while true {
            let reply = if let facts { await Self.work(question, facts) } else { AssistantReply.closed() }
            // a source that brings no treatments won't bring them in a moment either
            let isFinal = if case .treatments = question { facts?.ready == true && facts?.log == .here } else { false }
            // a followed person's log comes a little after their glucose
            let isOnItsWay =
                if case .treatments = question, case .arrives(_, _, read: false)? = facts?.log { true } else { false }
            guard reply.error || isOnItsWay, !isFinal, started.duration(to: .now) < .seconds(12) else { return reply }
            try? await Task.sleep(for: .milliseconds(500))
            facts = self.facts()
        }
    }

    /// Off the main thread: 90 days are about 130,000 readings.
    @concurrent nonisolated private static func work(_ question: AssistantQuestion, _ facts: AssistantFacts) async
        -> AssistantReply
    { AssistantAnswer.of(question, facts) }
}
