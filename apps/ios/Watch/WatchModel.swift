// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraGraph
import WidgetKit

/// What the watch shows: the last message, and how it stands with the iPhone.
@Observable
final class WatchModel {
    nonisolated enum Phone: Equatable, Sendable {
        /// It answered, or has not been asked yet.
        case fine
        case away
        /// It was started again and not unlocked since: Sukrara can't run there.
        case locked
    }

    private(set) var read: WatchMessage.Read?
    private(set) var phone = Phone.fine
    /// The first page.
    private(set) var opensOn = WatchOpensOn.overview
    var page = WatchPage.overview
    /// The graph's own page is open.
    var looksBack = false

    @ObservationIgnored private let box: WatchBox
    @ObservationIgnored private let line: PhoneLine?

    static let atLaunch: WatchModel = {
        #if DEBUG
            if let scene = WatchScene.atLaunch { return WatchModel(example: scene) }
        #endif
        return WatchModel(box: .shared)
    }()

    init(box: WatchBox) {
        self.box = box
        read = box.read()
        opensOn = box.opensOn ?? .overview
        let line = PhoneLine()
        self.line = line
        line.start { [weak self] data, what in
            Task { @MainActor [weak self] in self?.take(data, what) }
        }
    }

    #if DEBUG
        init(example: WatchScene) {
            box = WatchBox(folder: nil)
            line = nil
            read = example.read
            if case .message(let m) = read { opensOn = m.opensOn ?? .overview }
            phone = example == .away ? .away : .fine
        }
    #endif

    private var reading: TimeInterval? {
        if case .message(let m) = read { m.card?.data.latest?.t } else { nil }
    }

    /// The person opened it: the iPhone is asked at once, whatever is here.
    func opened() {
        AgeNote.app(box).add(.opened, reading: reading)
        Task { await look() }
    }

    /// Asks the iPhone for what stands now.
    func look() async {
        guard let line else { return }
        phone = await line.ask(opensOn: box.opensOn)
    }

    private func take(_ data: Data, _ what: AgeNote.What) {
        guard box.keep(data) else { return }
        read = box.read()
        opensOn = box.opensOn ?? .overview
        phone = .fine
        AgeNote.app(box).add(what, reading: reading)
        WidgetCenter.shared.reloadAllTimelines()
    }
}
