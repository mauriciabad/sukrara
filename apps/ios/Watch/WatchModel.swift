// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore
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
    var page = WatchPage.overview
    /// The graph's own page is open.
    var looksBack = false
    /// The bell's page is open.
    var showsBell = false
    var sheet: WatchSheet?

    /// What is pressed here, until the iPhone has done it.
    let post: WatchPost
    /// + and its form, at a kind or at the likeliest one, and 15g and 20g in one tap in whose log. nil = nothing can be logged from here.
    var openForm: ((Treatment.Kind?) -> Void)?
    var logCarbs: ((Double, String) -> Void)?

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
        post = WatchPost(file: WatchOutboxFile(folder: box.folder), line: nil)
        post.hear(message?.bell)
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
            phone = example == .away ? .away : .fine
            post = example.post
            isPicture = true
            if example.logs {
                openForm = { _ in }
                logCarbs = { _, _ in }
            }
        }
    #endif

    /// A made-up state for a picture: nothing in it goes on by itself.
    @ObservationIgnored private(set) var isPicture = false

    private var message: WatchMessage? { if case .message(let m) = read { m } else { nil } }
    private var reading: TimeInterval? { message?.card?.data.latest?.t }

    /// Whose log it is, while the card asks for carbs and one's own can be added to in one tap.
    var lowOfOnesOwn: String? {
        guard let m = message, m.log?.inOneTap == true, m.log?.no == nil,
            case .needed(.low) = m.card?.data.alerts.status
        else { return nil }
        return m.log?.whose
    }

    /// The person opened it: the iPhone is asked at once, whatever is here.
    func opened() {
        AgeNote.app(box).add(.opened, reading: reading)
        Task { await look() }
    }

    /// Asks the iPhone for what stands now.
    func look() async {
        guard let line else { return }
        phone = await line.ask()
    }

    private func take(_ data: Data, _ what: AgeNote.What) {
        guard box.keep(data) else { return }
        read = box.read()
        post.hear(message?.bell)
        phone = .fine
        AgeNote.app(box).add(what, reading: reading)
        WidgetCenter.shared.reloadAllTimelines()
    }
}
