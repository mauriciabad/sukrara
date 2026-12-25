// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

/// One file on its way in: read, shown for a yes, taken, and taken back. A sheet draws it (`ImportSheet`).
@Observable
final class ImportRun {
    enum Stage: Equatable {
        /// How far it is, 0...1.
        case reading(Double)
        case asks(KeptImport)
        case added(KeptImport)
        case asksSettings(SettingsFile.Found)
        case tookSettings(Int)
        case refused(ImportRefusal)
        /// Taken back, or nothing was wanted: the sheet closes.
        case over
    }

    private(set) var stage = Stage.reading(0)
    /// What was asked for couldn't be kept.
    var isNotStored = false

    @ObservationIgnored private let desk: FileDesk
    @ObservationIgnored private let file: URL
    @ObservationIgnored private var waiting: ImportShelf.Waiting?
    @ObservationIgnored private var before: OwnSettings?
    @ObservationIgnored private var work: Task<Void, Never>?

    init(_ file: URL, _ desk: FileDesk) {
        self.file = file
        self.desk = desk
    }

    /// Reads it; again after a refusal changes nothing.
    func start() {
        guard work == nil else { return }
        work = Task { [weak self] in await self?.read() }
    }

    private func read() async {
        defer { PickedFile.forget(file) }
        do {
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
        if case .reading(let before) = stage, done > before { stage = .reading(done) }
    }

    func add() async {
        guard let waiting else { return }
        switch await desk.add(waiting) {
        case .success: stage = .added(waiting.about)
        case .failure: isNotStored = true
        }
        self.waiting = nil
    }

    func takeSettings() async {
        guard case .asksSettings(let found) = stage else { return }
        let old = desk.settings
        switch await desk.take(found.settings) {
        case .success: (before, stage) = (old, .tookSettings(found.count))
        case .failure: isNotStored = true
        }
    }

    func undo() async {
        var answer = Answer.success(())
        if case .added(let one) = stage {
            answer = await desk.remove(one.id)
        } else if let before {
            answer = await desk.take(before)
        }
        if case .failure = answer { isNotStored = true } else { stage = .over }
    }

    /// *Stop*, or the sheet was closed: a file that nobody said yes to leaves nothing.
    func stop() {
        work?.cancel()
        guard let waiting else { return }
        self.waiting = nil
        Task { [desk] in await desk.drop(waiting) }
    }
}
