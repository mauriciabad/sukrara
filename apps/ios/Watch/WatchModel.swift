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

    /// + and its form, at a kind or at the likeliest one, and 15g and 20g in one tap in whose log. nil = nothing can be logged from here.
    var openForm: ((Treatment.Kind?) -> Void)?
    var logCarbs: ((Double, String) -> Void)?

    @ObservationIgnored private let box: WatchBox
    @ObservationIgnored private let line: PhoneLine?
    /// What is pressed here for the iPhone to do.
    let post: WatchPost

    static let atLaunch: WatchModel = {
        #if DEBUG
            if let scene = WatchScene.atLaunch { return WatchModel(example: scene) }
        #endif
        return WatchModel(box: .shared)
    }()

    init(box: WatchBox) {
        self.box = box
        read = box.read()
        let line = PhoneLine()
        self.line = line
        post = WatchPost(file: WatchOutboxFile(folder: box.folder), line: line)
        post.changed = { WidgetCenter.shared.reloadAllTimelines() }
        post.hear(message?.bell, isMessage: true)
        line.start { [weak self] news in
            Task { @MainActor [weak self] in
                switch news {
                case .message(let data, let what): self?.take(data, what)
                case .said(let data): self?.post.hear(data, atOnce: false)
                case .near: await self?.look()
                }
            }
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

    /// Whose log it is, while the card asks for carbs and one's own can be added to in one tap.
    var lowOfOnesOwn: String? {
        guard let m = message, m.log?.inOneTap == true, m.log?.no == nil,
            case .needed(.low) = m.card?.data.alerts.status
        else { return nil }
        return m.log?.whose
    }

    var message: WatchMessage? {
        if case .message(let m) = read { m } else { nil }
    }

    /// The card with what was pressed here already on it.
    var card: WidgetSnapshot? { message?.shown(post.box) }

    private var reading: TimeInterval? { message?.card?.data.latest?.t }

    /// The person opened it: the iPhone is asked at once, whatever is here.
    func opened() {
        AgeNote.app(box).add(.opened, reading: reading)
        Task { await look() }
    }

    /// Asks the iPhone for what stands now, and sends what waits.
    func look() async {
        guard let line else { return }
        async let sent: Void = post.send()
        phone = await line.ask()
        await sent
    }

    /// While the app is open: what waits is sent again and again.
    func tend() async {
        while !Task.isCancelled {
            try? await Task.sleep(for: Self.again)
            if !Task.isCancelled, !post.box.waiting.isEmpty { await post.send() }
        }
    }
    private static let again: Duration = .seconds(20)

    private func take(_ data: Data, _ what: AgeNote.What) {
        guard box.keep(data) else { return }
        read = box.read()
        if let message { post.hear(message, atOnce: what != .queue) }
        phone = .fine
        AgeNote.app(box).add(what, reading: reading)
        WidgetCenter.shared.reloadAllTimelines()
    }
}
