// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WatchKit

/// How it went with what was pressed: saved, kept on the watch, or not saved and why. *Undo* stays for 10 seconds; then the page goes by
/// itself, but never one that waits for an answer.
struct AfterPage: View {
    let step: WatchStep
    @Environment(WatchModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityVoiceOverEnabled) private var hasVoiceOver
    @Environment(\.accessibilityReduceMotion) private var isCalm
    @State private var pressed = Date.now
    @State private var shown = Date.now
    @State private var isUndone = false
    @State private var isNotKept = false
    @State private var left = 1.0
    static let stays: Duration = .seconds(10)

    var body: some View {
        TimelineView(.periodic(from: pressed, by: 1)) { time in
            let after = after(time.date)
            Group {
                if isUndone {
                    Outcome(symbol: "arrow.uturn.backward", tint: .gray, title: title, text: undoneText)
                } else if let id = step.act, after.needsAnswer {
                    NavigationStack { TroublePage(id: id) { (pressed, shown) = (.now, .now) } }
                } else {
                    page(after)
                }
            }
            .task(id: Phase(after: after, isUndone: isUndone)) { await leave(after) }
        }
        .sensoryFeedback(trigger: phase) { _, new in
            switch new.after {
            case .saved: .success
            case .asks, .refused: .error
            default: nil
            }
        }
        .alert("Not undone", isPresented: $isNotKept) {
        } message: {
            Text("Your watch couldn't keep it. Try again, or do it on your iPhone")
        }
    }

    private struct Phase: Equatable {
        var after: WatchAfter
        var isUndone: Bool
    }
    private var phase: Phase { Phase(after: after(.now), isUndone: isUndone) }

    private func after(_ now: Date) -> WatchAfter {
        #if DEBUG
            if let example = WatchScene.after { return example }
        #endif
        guard let id = step.act else { return .saved(isSent: false, quiet: nil) }
        return .of(
            id, box: model.post.box, said: model.post.said[id], isAsking: model.post.isAsking,
            since: now.timeIntervalSince(pressed))
    }

    private var title: String { WatchWords.whole(step.entry) }

    @ViewBuilder private func page(_ after: WatchAfter) -> some View {
        VStack(spacing: 0) {
            switch after {
            case .sending:
                Outcome(symbol: nil, tint: .gray, title: title, text: String(localized: "Sending to your iPhone…"))
            case .kept: Outcome(symbol: "applewatch", tint: .gray, title: title, text: kept)
            case .gone:
                Outcome(
                    symbol: "trash", tint: .gray, title: title, text: String(localized: "It isn't in the log any more"))
            case .saved(let isSent, let quiet):
                Outcome(symbol: "checkmark", tint: .green, title: title, text: said(isSent, quiet))
            case .asks, .refused: EmptyView()
            }
            if after != .gone { undo }
        }
        .scenePadding(.horizontal)
    }

    private var undo: some View {
        Button {
            guard WatchForm.isMeant(shown: shown) else { return }
            guard model.post.takeBack(step.back, whose: model.whose) else { return isNotKept = true }
            isUndone = true
            WKInterfaceDevice.current().play(.click)
        } label: {
            Label("Undo", systemImage: "arrow.uturn.backward").font(.body.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(alignment: .leading) {
                    GeometryReader { place in
                        Rectangle().fill(.fill).frame(width: place.size.width * left)
                    }
                }
                .background(.fill)
                .clipShape(.capsule)
        }
        .buttonStyle(.plain)
    }

    private var kept: String {
        if model.post.other != nil {
            return String(localized: "Saved on your watch. Update Sukrara on your iPhone and watch: it goes there then")
        }
        // near, and it had its time
        if step.did == .logged, model.phone == .fine, let id = step.act, case .later? = model.post.said[id] {
            return String(localized: "Saved on your watch. Your iPhone couldn't save it yet")
        }
        return step.did == .deleted
            ? String(localized: "Deleted here. Your iPhone hears of it when it is near")
            : String(localized: "Saved on your watch. It goes to your iPhone when that is near")
    }

    private func said(_ isSent: Bool, _ quiet: WatchSaid.Quiet?) -> String {
        switch step.did {
        case .changed: return String(localized: "Changed")
        case .deleted: return String(localized: "Deleted")
        case .logged: break
        }
        if isSent { return String(localized: "Sent to the phone that keeps this log") }
        if let highs = quiet?.highs { return String(localized: "Highs muted until \(time(highs))") }
        if let lows = quiet?.lows { return String(localized: "Lows muted until \(time(lows))") }
        return String(localized: "Logged")
    }
    private func time(_ t: TimeInterval) -> String { Clock.time(Date(timeIntervalSince1970: t)) }

    private var undoneText: String {
        if model.phone != .fine, !model.post.box.waiting.isEmpty {
            return String(localized: "Undone. Your iPhone hears of it when it is near")
        }
        return String(localized: "Undone")
    }

    /// The ten seconds begin again with each news: what is read last is what can be undone.
    private func leave(_ after: WatchAfter) async {
        guard isUndone || after.isOver, !hasVoiceOver else { return left = 1 }
        #if DEBUG
            if WatchScene.after != nil { return left = 0.7 }
        #endif
        left = 1
        if !isUndone, !isCalm { withAnimation(.linear(duration: 10)) { left = 0 } }
        try? await Task.sleep(for: isUndone ? .seconds(2) : Self.stays)
        if !Task.isCancelled { dismiss() }
    }
}

extension WatchAfter {
    fileprivate var needsAnswer: Bool {
        switch self {
        case .asks, .refused: true
        default: false
        }
    }
}

/// A mark, what it is about, and one line on how it went.
private struct Outcome: View {
    /// nil = it is under way.
    let symbol: String?
    let tint: Color
    let title: String
    let text: String
    @ScaledMetric(relativeTo: .title) private var size: CGFloat = 46

    var body: some View {
        ScrollView {
            VStack(spacing: 4) {
                Group {
                    if let symbol {
                        Image(systemName: symbol).font(.system(size: size * 0.45, weight: .semibold))
                            .frame(width: size, height: size).background(tint.opacity(0.6), in: .circle)
                            .transition(.scale.combined(with: .opacity))
                    } else {
                        ProgressView().frame(width: size, height: size)
                    }
                }
                .accessibilityHidden(true)
                Text(verbatim: title).font(.headline)
                Text(verbatim: text).font(.footnote).foregroundStyle(.secondary)
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .accessibilityElement(children: .combine)
        }
        .defaultScrollAnchor(.center, for: .alignment)
    }
}

/// Something isn't saved: why, and what the person can do. Reached from the page after the press and from the first page.
struct TroublePage: View {
    let id: String
    /// It goes again.
    var again: () -> Void = {}
    @Environment(WatchModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    /// It comes up by itself, under a finger that may be on its way to *Undo*.
    @State private var shown = Date.now

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                if let item = model.post.box[id], let trouble = item.trouble {
                    switch (item.act.what, trouble) {
                    case (.log(let entry, _), .pens(let doses)):
                        words(
                            "Already logged by your pen?",
                            doses.map { WatchWords.whole(.init(k: entry.k, a: $0.a, t: $0.t)) + ", " + time($0.t) }
                                + [String(localized: "Not saved: \(WatchWords.whole(entry)), \(time(entry.t))")])
                        Button("Log Anyway") { answer { model.post.logAnyway(id) } }
                        dontLog
                    case (.log(let entry, _), .refused(let why)):
                        words("Not saved", [WatchWords.whole(entry) + ", " + time(entry.t), WatchWords.why(why)])
                        if why != .notPossible { Button("Try Again") { answer { model.post.again(id) } } }
                        dontLog
                    case (let what, .refused(let why)):
                        words(title(what), [WatchWords.why(why)])
                        if why != .changed, why != .notPossible {
                            Button("Try Again") { answer { model.post.again(id) } }
                        }
                        Button("OK") {
                            model.post.seen(id); dismiss()
                        }
                    case (_, .pens): EmptyView()
                    }
                } else {
                    // it was answered meanwhile
                    words("Nothing waits for an answer", [])
                    Button("OK") { dismiss() }
                }
            }
            .scenePadding(.horizontal)
        }
        .onChange(of: model.post.box[id]?.trouble) { shown = .now }
    }

    /// The iPhone hears that it isn't wanted, should it have come there after all.
    private var dontLog: some View {
        Button("Don't Log", role: .destructive) {
            if model.post.undo(id, whose: model.whose) { dismiss() }
        }
    }

    private func answer(_ act: () -> Void) {
        guard WatchForm.isMeant(shown: shown) else { return }
        act()
        again()
    }

    private func title(_ what: WatchAct.What) -> LocalizedStringKey {
        switch what {
        case .log: "Not saved"
        case .edit: "Not changed"
        case .delete: "Not deleted"
        case .undo: "Not undone"
        case .mute, .unmute, .repeatLess, .repeatAsUsual, .heard: "Not changed"
        }
    }

    private func words(_ title: LocalizedStringKey, _ lines: [String]) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.headline)
            ForEach(lines, id: \.self) { Text(verbatim: $0).font(.footnote).foregroundStyle(.secondary) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    private func time(_ t: Int64) -> String { GlucoseCard.spokenTime(TimeInterval(t), now: TimeInterval(model.now)) }
}
