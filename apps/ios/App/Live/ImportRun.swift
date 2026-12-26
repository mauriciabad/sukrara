// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

/// One file on its way in: read, shown for a yes, taken, and taken back. A sheet draws it (`ImportSheet`).
@Observable
final class ImportRun: Identifiable {
    enum Stage: Equatable {
        /// How far it is, 0...1; nil = how much there is isn't known. `reached`: how far back an account's history is here.
        case reading(Double?, reached: Date? = nil)
        case asks(KeptImport)
        case added(KeptImport)
        case asksSettings(SettingsFile.Found)
        case tookSettings(FiledSettings)
        case refused(ImportRefusal)
        /// Taken back, or nothing was wanted: the sheet closes.
        case over
    }

    private(set) var stage = Stage.reading(0)
    /// What was asked for couldn't be kept.
    var isNotStored = false
    /// The yes, or the *Undo*, is being done: a second tap would do it twice.
    private(set) var isBusy = false
    /// The file's own name, or the account's service.
    let name: String
    /// An account's history, not a file's: what came until *Stop* can be added.
    let source: ImportSource?
    /// They are the standard's, which no file brought (`FileDesk.openStandard`).
    let isStandard: Bool

    @ObservationIgnored private let desk: FileDesk
    @ObservationIgnored private let file: URL?
    @ObservationIgnored private let fetching: Fetching?
    @ObservationIgnored private var isClosed = false
    @ObservationIgnored private var waiting: ImportShelf.Waiting?
    @ObservationIgnored private var work: Task<Void, Never>?

    init(_ file: URL, _ desk: FileDesk, isStandard: Bool = false) {
        (self.file, fetching, self.desk) = (file, nil, desk)
        self.isStandard = isStandard
        (name, source) = (file.lastPathComponent, nil)
    }

    init(_ fetching: Fetching, _ desk: FileDesk) {
        (file, self.fetching, self.desk) = (nil, fetching, desk)
        isStandard = false
        (name, source) = (FileWords.title(fetching.source), fetching.source)
        stage = .reading(nil)
    }

    /// Reads it; again after a refusal changes nothing.
    func start() {
        guard work == nil else { return }
        work = Task { [weak self] in await self?.read() }
    }

    private func read() async {
        defer { if let file { PickedFile.forget(file) } }
        do {
            guard let file else {
                guard let fetching else { return }
                let found = try await desk.read(fetching) { [weak self] step in
                    Task { @MainActor in self?.isAt(step) }
                }
                // *Stop* leaves what came; only a sheet that was closed leaves nothing
                if isClosed { return await desk.drop(found) }
                waiting = found
                stage = .asks(found.about)
                return
            }
            switch await PickedFile.kind(file) {
            case .settings: stage = .asksSettings(try await desk.readSettings(file))
            case .history:
                let found = try await desk.read(file) { [weak self] done in
                    Task { @MainActor in self?.isAt(done) }
                }
                if Task.isCancelled { return await desk.drop(found) }
                waiting = found
                stage = .asks(found.about)
            }
        } catch is CancellationError { stage = .over } catch {
            stage = .refused(error as? ImportRefusal ?? .unreadable)
        }
    }

    private func isAt(_ done: Double) {
        if case .reading(let before, _) = stage, done > before ?? -1 { stage = .reading(done) }
    }

    private func isAt(_ step: FetchStep) {
        if case .reading = stage { stage = .reading(step.done, reached: step.reached) }
    }

    /// *Stop* while an account is read: what came until now is asked about.
    func enough() { work?.cancel() }

    /// Nothing is left to ask: what the sheet says then is in *Import and Export* too.
    var isDone: Bool {
        switch stage {
        case .added, .tookSettings, .over: true
        case .reading, .asks, .asksSettings, .refused: false
        }
    }

    func add() async {
        guard let waiting, !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        switch await desk.add(waiting) {
        case .success:
            stage = .added(waiting.about)
            self.waiting = nil
            desk.finished(self)
        // it still asks: with some room on the disk it can be added
        case .failure: isNotStored = true
        }
    }

    /// What a settings file would change, over the settings of now.
    func lookAgain() {
        if case .asksSettings(let found) = stage { stage = .asksSettings(desk.again(found)) }
    }

    func takeSettings() async {
        guard case .asksSettings(let found) = stage, !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        // as it is said in the sheet, before nothing of it is another's any more
        let filed = desk.filed(found)
        switch await desk.take(found) {
        case .success:
            stage = .tookSettings(filed)
            desk.finished(self)
        case .failure: isNotStored = true
        }
    }

    func undo() async {
        guard !isBusy else { return }
        isBusy = true
        defer { isBusy = false }
        let answer: Answer
        switch stage {
        case .added(let one): answer = await desk.remove(one.id)
        case .tookSettings: answer = await desk.putBack()
        default: return
        }
        if case .failure = answer { isNotStored = true } else { stage = .over }
    }

    /// *Stop*, or the sheet was closed: a file that nobody said yes to leaves nothing.
    func stop() {
        isClosed = true
        work?.cancel()
        guard let waiting else { return }
        self.waiting = nil
        Task { [desk] in await desk.drop(waiting) }
    }
}
