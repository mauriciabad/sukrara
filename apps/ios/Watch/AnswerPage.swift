// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import WatchKit

/// What became of an answer to an alert. It says *muted* only once the iPhone has said so; until then what holds is what held before.
struct AnswerPage: View {
    let id: String?
    let what: WatchAct.What
    /// Whose alerts it was about.
    let whose: String?
    @Environment(WatchModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var isLate = false

    /// So long the iPhone may take without a word about it.
    static let patience: Duration = .seconds(5)
    static let staysDone: Duration = .seconds(4)

    private enum Stand: Equatable {
        case waits
        case done(WatchBell)
        case trouble(String, canTryAgain: Bool = true)
        /// Whether it was done isn't known: the iPhone is asked, and nothing is taken back unasked.
        case unknown
    }

    private var stand: Stand {
        guard let id else { return .trouble(String(localized: "Your watch couldn't keep it. Try again")) }
        if case .alerts(let bell)? = model.post.said[id] { return .done(bell) }
        if case .refused(let why)? = model.post.box[id]?.trouble {
            return .trouble(BellWords.refused(why), canTryAgain: why.canTryAgain)
        }
        guard let item = model.post.box[id] else { return .trouble(BellWords.refused(.tooLate)) }
        return item.isUnsure ? .unknown : .waits
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                switch stand {
                case .waits: waits
                case .done(let bell): Done(what: what, bell: bell) { model.answer($0, whose: bell.whose) }
                case .trouble(let why, let canTryAgain):
                    Mark(symbol: "exclamationmark.circle", tint: .orange)
                    Text(nothing).font(.headline)
                    Text(verbatim: why).font(.footnote).foregroundStyle(.secondary)
                    if canTryAgain { tryAgain }
                case .unknown:
                    Mark(symbol: "iphone.slash", tint: .secondary)
                    Text("No answer from your iPhone").font(.headline)
                    Text("It may have done it. It says so once it is near").font(.footnote).foregroundStyle(.secondary)
                    cancel
                }
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .scenePadding(.horizontal)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .task(id: stand) {
            switch stand {
            case .waits:
                try? await Task.sleep(for: Self.patience)
                if !Task.isCancelled { withAnimation { isLate = true } }
            case .done:
                WKInterfaceDevice.current().play(.success)
                try? await Task.sleep(for: Self.staysDone)
                if !Task.isCancelled, !model.isPicture { dismiss() }
            case .trouble, .unknown: WKInterfaceDevice.current().play(.failure)
            }
        }
        .onDisappear {
            // seen: it stands in the way of nothing
            if let id, case .refused? = model.post.box[id]?.trouble { model.post.seen(id) }
        }
    }

    @ViewBuilder private var waits: some View {
        if isLate || model.phone != .fine {
            Mark(symbol: "iphone.slash", tint: .secondary)
            Text(nothingYet).font(.headline)
            Text("It goes when your iPhone is near within 10 min").font(.footnote).foregroundStyle(.secondary)
            cancel
        } else {
            ProgressView().controlSize(.large).padding(.bottom, 4)
            Text("Telling your iPhone").font(.headline)
        }
    }

    /// The only thing that takes an answer back which may be done.
    private var cancel: some View {
        Button("Cancel", role: .cancel) {
            if let id { _ = model.post.undo(id, whose: whose) }
            dismiss()
        }
    }

    /// For the same person as before, whoever the iPhone shows by now.
    private var tryAgain: some View {
        Button("Try Again") {
            if let id { model.post.seen(id) }
            model.answer(what, whose: whose)
        }
    }

    private var nothing: LocalizedStringKey {
        switch what {
        case .mute: "Not muted"
        case .unmute: "Not unmuted"
        default: "Not changed"
        }
    }
    private var nothingYet: LocalizedStringKey {
        switch what {
        case .mute: "Not muted yet"
        case .unmute: "Still muted"
        default: "Not changed yet"
        }
    }
}

struct Mark: View {
    let symbol: String
    var tint = Color("Bright")

    var body: some View {
        Image(systemName: symbol).font(.system(size: 34)).foregroundStyle(tint).accessibilityHidden(true)
            .contentTransition(.symbolEffect(.replace))
    }
}

/// What holds now, and its way back.
private struct Done: View {
    let what: WatchAct.What
    let bell: WatchBell
    let answer: (WatchAct.What) -> Void

    var body: some View {
        let side = what.side ?? .all
        let one = bell.side(side)
        // by the bell and not by what was pressed: the answer may be late
        let isMuted = bell.isMuted(side, at: bell.at)
        switch what {
        case .mute where isMuted, .unmute where isMuted:
            Mark(symbol: "bell.slash.fill")
            Text(verbatim: BellWords.muted(side)).font(.headline)
            if side == .all, let all = bell.all {
                Text(verbatim: BellWords.until(all)).foregroundStyle(.secondary)
            } else if let quiet = one?.quiet {
                Text(verbatim: BellWords.quiet(quiet)).foregroundStyle(.secondary)
            }
            Button("Unmute") { answer(.unmute(side)) }
        case .mute, .unmute:
            Mark(symbol: "bell.fill")
            Text(side == .all ? "Alerts on" : "Unmuted").font(.headline)
            if side != .all, bell.all != nil {
                Text("All alerts are still muted").font(.footnote).foregroundStyle(.secondary)
            }
        default:
            Mark(symbol: "repeat")
            Text(verbatim: BellWords.side(side)).font(.headline)
            if let one { Text(verbatim: BellWords.repeats(one.every)).foregroundStyle(.secondary) }
            if one?.isLess == true { Button("Repeat as Usual") { answer(.repeatAsUsual(side)) } }
        }
    }
}
