// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore
import SukraraGraph
import WatchKit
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
    /// The bell's page is open.
    var showsBell = false
    /// Logging, muting, or an answer that is asked for, over the pages.
    var sheet: WatchSheet?
    /// The carbs of the last tap at a low.
    private var tapped: WatchOneTap? = UserDefaults.standard.data(forKey: WatchModel.tappedKey).flatMap {
        try? JSONDecoder().decode(WatchOneTap.self, from: $0)
    }
    {
        didSet {
            UserDefaults.standard.set(tapped.flatMap { try? JSONEncoder().encode($0) }, forKey: Self.tappedKey)
        }
    }
    private static let tappedKey = "oneTap"
    @ObservationIgnored private var tappedAt = Date.distantPast
    /// What an alert's look wants asked, once Sukrara is open.
    @ObservationIgnored var asked: WatchSheet?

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
        opensOn = box.opensOn ?? .overview
        let line = PhoneLine()
        self.line = line
        post = WatchPost(file: WatchOutboxFile(folder: box.folder), line: line)
        post.changed = { WidgetCenter.shared.reloadAllTimelines() }
        post.hear(message?.bell, isMessage: true)
        line.start { [weak self] news in
            Task { @MainActor [weak self] in
                switch news {
                case .message(let data, let what, let asked): self?.take(data, what, asked)
                case .said(let data): self?.post.hear(data, asked: nil)
                case .near: await self?.look()
                }
            }
        }
    }

    #if DEBUG
        init(example: WatchScene) {
            box = WatchBox(folder: nil)
            line = nil
            post = example.post
            tapped = example.tapped
            read = example.read
            if case .message(let m) = read { opensOn = m.opensOn ?? .overview }
            phone = example == .away || example == .kept ? .away : .fine
            isPicture = true
        }
    #endif

    /// A made-up state for a picture: nothing in it goes on by itself.
    @ObservationIgnored private(set) var isPicture = false

    var message: WatchMessage? {
        if case .message(let m) = read { m } else { nil }
    }

    /// The card with what was pressed here already on it.
    var card: WidgetSnapshot? { message?.shown(post.box) }

    var marks: [GraphMark] { card?.data.marks ?? [] }

    private var reading: TimeInterval? { message?.card?.data.latest?.t }

    // MARK: logging

    /// By the iPhone's clock, epoch s.
    var now: Int64 { Int64(post.box.theirs(.now)) }
    var whose: String? { message?.log?.whose }
    /// The person whose log it is; nil = one's own.
    var name: String? { message?.card?.name }
    /// When the iPhone wrote what stands here, where a dose may be missing by now; nil = it is new enough.
    func isFrom(_ now: Date) -> TimeInterval? {
        message?.card.map(\.writtenAt).flatMap {
            WatchForm.isOld(written: $0, now: post.box.theirs(now)) ? $0 : nil
        }
    }
    /// What was logged here and isn't saved on the iPhone though it should be.
    func late(_ now: Date) -> [WatchOutbox.Item] { post.box.late(now: now, isNear: phone == .fine) }
    var canLog: Bool { message?.log.map { $0.no == nil } ?? false }

    /// Why the entry `id` can't be changed; nil = it can.
    func lock(_ id: String) -> String? {
        if post.box.isWaitingDose(id) { return nil }
        if !canLog { return WatchWords.whyNot(message?.log?.no ?? .noSource) }
        return message?.log?.fixed.contains(id) ?? false
            ? String(localized: "Someone else logged it, or it comes from your pump or Nightscout. Change it there")
            : nil
    }

    /// `isNow`: the moment of the press counts, not the one the page was drawn at. nil = it couldn't be kept.
    func log(_ entry: WatchAct.Entry, isNow: Bool) -> WatchStep? {
        let id = isNow ? post.log(entry.k, entry.a, whose: whose) : post.press(.log(entry), whose: whose)
        return id.map { WatchStep(did: .logged, act: $0, entry: entry, back: .act($0)) }
    }

    func delete(_ id: String, _ was: WatchAct.Entry) -> WatchStep? {
        post.delete(id, was: was, whose: whose).map { WatchStep(did: .deleted, act: $0.act, entry: was, back: $0.back) }
    }

    /// `inAlert`: never *Undo* there, where one touch may be nobody's.
    func oneTapOffer(isLow: Bool, at date: Date, inAlert: Bool = false) -> WatchOneTap.Offer {
        WatchOneTap.offer(
            inAlert ? nil : tapped, log: message?.log, isLow: isLow, marks: marks,
            now: post.box.theirs(date))
    }

    /// What has to be asked or said instead; nil = it is logged.
    func oneTap(_ grams: Double, inAlert: Bool = false) -> WatchSheet? {
        if WatchOneTap.asks(inAlert: inAlert, marks: marks, now: TimeInterval(now)) { return .sure(grams) }
        guard let step = log(.init(k: .carbs, a: grams, t: now), isNow: true) else { return .notKept }
        remember(step)
        WKInterfaceDevice.current().play(.success)
        return nil
    }

    /// Carbs that were logged at a low with one tap: *Undo* has them, and the iPhone's alarm falls silent. The alert goes on.
    func remember(_ step: WatchStep) {
        tappedAt = .now
        tapped = step.act.map { WatchOneTap(id: $0, a: step.entry.a, at: TimeInterval(step.entry.t)) }
        // whoever answers a low is awake
        hears(.low, whose: whose)
    }

    func undoOneTap(_ last: WatchOneTap) {
        guard WatchForm.isMeant(shown: tappedAt) else { return }
        guard post.undo(last.id, whose: whose) else { return sheet = .notKept }
        tapped = nil
        WKInterfaceDevice.current().play(.click)
    }

    /// The person opened it: the iPhone is asked at once, whatever is here.
    func opened() {
        AgeNote.app(box).add(.opened, reading: reading)
        Task { await look() }
    }

    /// Asks the iPhone for what stands now, and sends what waits.
    func look() async {
        guard let line else { return }
        async let sent: Void = post.send()
        phone = await line.ask(opensOn: box.opensOn)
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

    private func take(_ data: Data, _ what: AgeNote.What, _ asked: Date?) {
        guard box.keep(data) else { return }
        read = box.read()
        opensOn = box.opensOn ?? .overview
        if let message { post.hear(message, asked: asked) }
        phone = .fine
        AgeNote.app(box).add(what, reading: reading)
        WidgetCenter.shared.reloadAllTimelines()
    }
}
