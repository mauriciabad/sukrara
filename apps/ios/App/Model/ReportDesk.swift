// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Observation
import SukraraCore

/// The files of *Help and Feedback*: a draft of each kind with its pictures, and the last crash. A write that fails (a full
/// iPhone) returns false: the page goes on from memory.
nonisolated struct ReportFiles: Sendable {
    let root: URL

    init(root: URL) { self.root = root }
    init(_ paths: SukraraPaths) {
        root = paths.appSupport.appending(path: "support", directoryHint: .isDirectory)
    }

    private func folder(_ kind: ReportKind) -> URL {
        root.appending(path: "draft-\(kind.rawValue)", directoryHint: .isDirectory)
    }
    private func aside(_ kind: ReportKind) -> URL {
        root.appending(path: "deleted-\(kind.rawValue)", directoryHint: .isDirectory)
    }
    private var crashFile: URL { root.appending(path: "crash.json") }

    func picture(_ kind: ReportKind, _ name: String) -> URL { folder(kind).appending(path: name) }

    func draft(_ kind: ReportKind) -> ReportDraft? {
        guard let data = try? Data(contentsOf: folder(kind).appending(path: "draft.json")),
            var draft = try? JSONDecoder().decode(ReportDraft.self, from: data)
        else { return nil }
        draft.pictures.removeAll { !FileManager.default.fileExists(atPath: picture(kind, $0).path) }
        return draft.isWorthKeeping ? draft : nil
    }

    /// Keeps `draft`; one with nothing of the person's in it leaves no file.
    @discardableResult func save(_ kind: ReportKind, _ draft: ReportDraft) -> Bool {
        guard draft.isWorthKeeping else {
            delete(kind)
            return true
        }
        return write(folder(kind).appending(path: "draft.json"), try? JSONEncoder().encode(draft))
    }

    func addPicture(_ kind: ReportKind, _ data: Data) -> String? {
        let name = "picture-\(UUID().uuidString).jpg"
        return write(picture(kind, name), data) ? name : nil
    }

    func delete(_ kind: ReportKind) { try? FileManager.default.removeItem(at: folder(kind)) }

    /// Puts the draft aside, so that deleting it can be undone until the next one is deleted.
    func putAside(_ kind: ReportKind) {
        try? FileManager.default.removeItem(at: aside(kind))
        try? FileManager.default.moveItem(at: folder(kind), to: aside(kind))
    }

    func restore(_ kind: ReportKind) -> Bool {
        guard FileManager.default.fileExists(atPath: aside(kind).path) else { return false }
        delete(kind)
        return (try? FileManager.default.moveItem(at: aside(kind), to: folder(kind))) != nil
    }

    func forgetAside() { ReportKind.allCases.forEach { try? FileManager.default.removeItem(at: aside($0)) } }

    var crash: CrashRecord? {
        (try? Data(contentsOf: crashFile)).flatMap { try? JSONDecoder().decode(CrashRecord.self, from: $0) }
    }

    /// The newest one stays.
    @discardableResult func save(_ crash: CrashRecord) -> Bool {
        if let kept = self.crash, kept.at >= crash.at { return true }
        return write(crashFile, try? JSONEncoder().encode(crash))
    }

    private func write(_ file: URL, _ data: Data?) -> Bool {
        guard let data else { return false }
        do {
            try FileManager.default.createDirectory(
                at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: file, options: .atomic)
            return true
        } catch { return false }
    }
}

/// One report being written: what its page shows, all of which is what goes. It sends nothing.
@Observable
final class ReportDesk {
    let kind: ReportKind
    let facts: ReportFacts
    private(set) var draft: ReportDraft
    /// The last crash, if it is news.
    let crash: CrashRecord?
    /// The log's lines as they will go; nil = being read.
    private(set) var activity: [String]?
    /// The draft was just deleted: *Undo* shows.
    private(set) var isDeleted = false

    /// Nil in a build without Android's Kotlin: then neither the log nor a crash can go.
    @ObservationIgnored private let rules: (any ReportRules)?
    @ObservationIgnored private let log: any ActivityLog
    /// Names, accounts, addresses and serial numbers this iPhone knows.
    @ObservationIgnored private let names: Set<String>
    @ObservationIgnored let files: ReportFiles
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private var keeping: Task<Void, Never>?
    @ObservationIgnored private var reading: Task<Void, Never>?

    init(
        _ kind: ReportKind, facts: ReportFacts, files: ReportFiles, log: any ActivityLog, rules: (any ReportRules)?,
        names: Set<String> = [], now: @escaping () -> Date = { .now }
    ) {
        self.kind = kind
        self.facts = facts
        self.files = files
        self.log = log
        self.rules = rules
        self.names = names
        self.now = now
        draft = files.draft(kind) ?? ReportDraft()
        crash = kind == .problem && rules != nil ? files.crash.flatMap { $0.isNews(at: now()) ? $0 : nil } : nil
    }

    /// The log and the crash can go in it.
    var canSendLog: Bool { rules != nil }
    var canAddPicture: Bool { draft.pictures.count < ReportDraft.mostPictures }

    func edit(_ change: (inout ReportDraft) -> Void) {
        var next = draft
        change(&next)
        guard next != draft else { return }
        next.at = now()
        let span = draft.span
        draft = next
        isDeleted = false
        if next.span != span { readActivity() }
        keeping?.cancel()
        keeping = Task { [weak self] in
            // typed letter by letter
            try? await Task.sleep(for: .milliseconds(400))
            if !Task.isCancelled { self?.keep() }
        }
    }

    /// The page goes away, or the app: nothing typed is lost.
    func keep() {
        keeping?.cancel()
        keeping = nil
        if !isDeleted { files.save(kind, draft) }
    }

    // MARK: Pictures

    /// `replaced`: the picture that had more covered.
    func addPicture(_ data: Data, instead replaced: String? = nil) -> Bool {
        guard let name = files.addPicture(kind, data) else { return false }
        edit { draft in
            if let i = replaced.flatMap(draft.pictures.firstIndex) {
                draft.pictures[i] = name
            } else {
                draft.pictures.append(name)
            }
        }
        keep()
        if let replaced { try? FileManager.default.removeItem(at: files.picture(kind, replaced)) }
        return true
    }

    func removePicture(_ name: String) {
        edit { $0.pictures.removeAll { $0 == name } }
        keep()
        try? FileManager.default.removeItem(at: files.picture(kind, name))
    }

    // MARK: Deleting

    func delete() {
        keep()
        files.putAside(kind)
        draft = ReportDraft()
        isDeleted = true
        readActivity()
    }

    func undoDelete() {
        guard isDeleted else { return }
        isDeleted = false
        if files.restore(kind), let back = files.draft(kind) {
            draft = back
            readActivity()
        }
    }

    /// *Undo* is over.
    func forgetDeleted() {
        guard isDeleted else { return }
        isDeleted = false
        files.forgetAside()
    }

    /// It was sent: what was prepared is gone from this iPhone.
    func sent() {
        keeping?.cancel()
        files.delete(kind)
        draft = ReportDraft()
    }

    // MARK: What goes

    var about: [AboutLine] { facts.lines(kind) }

    var crashText: String {
        guard let crash, let rules else { return "" }
        return rules.crash(crash.text, about: draft.about)
    }

    /// Reads the log anew, away from the screen: it may be long.
    func readActivity() {
        reading?.cancel()
        guard kind == .problem, let rules else {
            activity = []
            return
        }
        activity = nil
        let (log, names, since) = (log, names, draft.span.since.map { now().addingTimeInterval(-$0) })
        reading = Task { [weak self] in
            let lines = await Task.detached(priority: .userInitiated) {
                rules.scrub(ReportLines.since(since, in: log.lines()), without: names)
            }.value
            if !Task.isCancelled { self?.activity = lines }
        }
    }

    /// The whole message; waits for the log.
    func message() async -> ReportMessage {
        if draft.activity, activity == nil {
            if reading == nil { readActivity() }
            await reading?.value
        }
        let isProblem = kind == .problem
        let lines =
            (isProblem ? ["\(String(localized: .settings("Where"))): \(draft.place.rawValue)"] : [])
            + (draft.about ? about.map { "\($0.title): \($0.value)" } : [])
        let subject =
            isProblem
            ? String(localized: .settings("Sukrara: problem · \(facts.version)"))
            : String(localized: .settings("Sukrara: idea · \(facts.version)"))
        var files: [ReportMessage.File] = []
        if let rules, isProblem {
            let parts = [
                (title: String(localized: .settings("Last Crash")), text: draft.crash ? crashText : ""),
                (
                    title: "\(String(localized: .settings("Recent Activity"))) (\(ReportLines.zone(at: now())))",
                    text: draft.activity ? (activity ?? []).joined(separator: "\n") : ""
                ),
            ]
            let text = rules.file(parts)
            if !text.allSatisfy(\.isWhitespace) {
                files.append(
                    .init(
                        name: String(localized: .settings("Sukrara report")) + ".txt", type: "text/plain",
                        data: Data(text.utf8)))
            }
        }
        for (i, name) in draft.pictures.enumerated() {
            if let data = try? Data(contentsOf: self.files.picture(kind, name)) {
                files.append(
                    .init(
                        name: String(localized: .settings("Picture \(i + 1)")) + ".jpg", type: "image/jpeg", data: data)
                )
            }
        }
        let words = draft.words.trimmingCharacters(in: .whitespacesAndNewlines)
        return ReportMessage(
            subject: subject,
            body: rules?.body(words: words, about: lines) ?? ([words] + lines).joined(separator: "\n"), files: files)
    }
}
