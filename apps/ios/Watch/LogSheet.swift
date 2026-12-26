// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WatchKit

/// What opens over the pages when something is logged, changed or muted.
enum WatchSheet: Hashable, Identifiable {
    /// nil = which kind is asked first.
    case log(Treatment.Kind?)
    /// An entry of the log, by its id.
    case entry(String)
    /// One tap at a low, a short while after other carbs.
    case sure(Double)
    /// Something was pressed on a page: how it went.
    case after(WatchStep)
    /// Something that isn't saved and waits for an answer.
    case trouble(String)
    /// This watch couldn't write it down.
    case notKept
    /// Something that waited here can't be read any more.
    case unread
    /// *Mute* asks how long.
    case lengths(WatchAct.Side, whose: String?)
    /// An answer to an alert was pressed: what becomes of it. nil = this watch couldn't keep it.
    case answer(String?, WatchAct.What, whose: String?)

    var id: Self { self }
}

/// Something that was pressed, for the page that says how it went.
struct WatchStep: Hashable {
    enum Did: Hashable { case logged, changed, deleted }
    let did: Did
    /// The act to follow; nil = the iPhone needs to hear nothing.
    let act: String?
    let entry: WatchAct.Entry
    /// What *Undo* does.
    let back: WatchPost.Back
}

/// Logging in three touches: what, how much, *Log*. Leaving a page logs nothing.
struct LogSheet: View {
    let sheet: WatchSheet
    @Environment(WatchModel.self) private var model
    @State private var step: WatchStep?

    var body: some View {
        if let step {
            AfterPage(step: step)
        } else if case .after(let step) = sheet {
            AfterPage(step: step)
        } else {
            NavigationStack {
                switch sheet {
                case .trouble(let id): TroublePage(id: id)
                case .notKept:
                    WhyNot(
                        title: "Not saved",
                        text: String(localized: "Your watch couldn't keep it. Try again, or do it on your iPhone"))
                case .unread:
                    WhyNot(
                        title: "Look at your log",
                        text: String(
                            localized:
                                "Something you logged on this watch couldn't be read any more. Check on your iPhone whether it is there"
                        )
                    ) { model.post.sawUnread() }
                case .entry(let id): EntryPage(id: id) { step = $0 }
                default:
                    if let why = WatchWords.whyNot(model.message?.log.map(\.no) ?? .noSource) {
                        WhyNot(title: "You can't log here", text: why)
                    } else {
                        log
                    }
                }
            }
        }
    }

    @ViewBuilder private var log: some View {
        switch sheet {
        case .log(let kind?): FormPage(kind: kind) { step = $0 }
        case .sure(let grams):
            SurePage(new: .init(k: .carbs, a: grams, t: model.now)) {
                model.remember($0)
                step = $0
            }
        default: KindsPage { step = $0 }
        }
    }
}

/// Why something isn't possible here.
struct WhyNot: View {
    let title: LocalizedStringKey
    let text: String
    /// It is said until somebody has seen it.
    var seen: (() -> Void)?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(spacing: 6) {
                VStack(spacing: 6) {
                    Text(title).font(.headline)
                    Text(verbatim: text).font(.footnote).foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .combine)
                if let seen {
                    Button("OK") {
                        seen()
                        dismiss()
                    }
                }
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .scenePadding(.horizontal)
        }
        .defaultScrollAnchor(.center, for: .alignment)
    }
}

/// What it was, each with the last one. During a low carbs come first: the iPhone gives the order.
private struct KindsPage: View {
    let done: (WatchStep) -> Void
    @Environment(WatchModel.self) private var model

    var body: some View {
        TimelineView(.everyMinute) { time in
            let now = TimeInterval(model.now)
            List {
                if let at = model.isFrom(time.date) {
                    Label("As of \(Clock.time(Date(timeIntervalSince1970: at)))", systemImage: "iphone.slash")
                        .font(.footnote).foregroundStyle(.secondary).listRowBackground(Color.clear)
                }
                // one that waits for an answer first, before it is logged once more
                ForEach(model.post.box.logTroubles.filter { $0.act.whose == model.whose }) { item in
                    NavigationLink {
                        TroublePage(id: item.id)
                    } label: {
                        Label(WaitsHere.words(item.act.what), systemImage: "exclamationmark.triangle.fill")
                            .foregroundStyle(.yellow)
                    }
                }
                ForEach(model.message?.log?.kinds ?? [], id: \.k) { kind in
                    NavigationLink(value: kind.k) {
                        HStack(spacing: 10) {
                            KindBadge(kind: kind.k.rawValue)
                            VStack(alignment: .leading, spacing: 0) {
                                Text(WatchWords.kind(kind.k))
                                if let last = WatchForm.last(kind, marks: model.marks, now: now) {
                                    Text(
                                        verbatim:
                                            "\(WatchWords.amount(kind.k, last.a)) · \(WatchWords.ago(TimeInterval(last.t), now: now))"
                                    )
                                    .font(.footnote).foregroundStyle(.secondary)
                                }
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
        .pageName(WatchWords.log(of: model.name).map { Text(verbatim: $0) } ?? Text("Log"))
        .navigationDestination(for: Treatment.Kind.self) { FormPage(kind: $0, done: done) }
    }
}

/// How much, and when. The large number is what the button saves.
struct FormPage: View {
    let kind: Treatment.Kind
    let done: (WatchStep) -> Void
    @Environment(WatchModel.self) private var model
    @State private var form: WatchForm?
    @State private var when = WatchWhen()
    @State private var isPickingTime = false
    /// The same kind was logged a short while before: asked first.
    @State private var isUnsure = false
    @State private var isNotKept = false

    var body: some View {
        let form = form ?? first
        let now = model.now
        ScrollView {
            VStack(spacing: 5) {
                AmountDial(form: form) { self.form = $0 }
                if !form.canLog {
                    Text("Turn the crown to set the amount").font(.footnote).foregroundStyle(.secondary)
                        .multilineTextAlignment(.center).frame(maxWidth: .infinity)
                }
                if !form.usual.isEmpty { usual(form) }
                WhenRow(when: when, now: now) { isPickingTime = true }
                // what stands on the button is what it saves
                let entry = WatchAct.Entry(k: kind, a: form.amount, t: when.time(now))
                WhoseLog()
                SaveButton(canSave: form.canLog) {
                    press(entry)
                } label: {
                    Text("Log \(WatchWords.amount(kind, form.amount))")
                }
            }
            .scenePadding(.horizontal)
        }
        .pageName(Text(WatchWords.kind(kind)))
        .navigationDestination(isPresented: $isPickingTime) { WhenPage(when: $when) }
        .navigationDestination(isPresented: $isUnsure) {
            SurePage(new: .init(k: kind, a: form.amount, t: when.time(now)), isNow: when.isNow, done: done)
        }
        .notKept($isNotKept)
        .onAppear {
            self.form = self.form ?? first
            #if DEBUG
                if UserDefaults.standard.bool(forKey: "picking") { isPickingTime = true }
            #endif
        }
    }

    private var first: WatchForm {
        let known = model.message?.log?.kinds.first { $0.k == kind }
        let last = known.flatMap { WatchForm.last($0, marks: model.marks, now: TimeInterval(model.now)) }
        return WatchForm(kind, last: last?.a, usual: known?.usual ?? [])
    }

    private func usual(_ form: WatchForm) -> some View {
        HStack(spacing: 4) {
            ForEach(form.usual, id: \.self) { amount in
                Button {
                    var new = form
                    new.take(amount)
                    self.form = new
                } label: {
                    Text(verbatim: WatchWords.amount(kind, amount)).font(.body.weight(.medium)).lineLimit(1)
                        .minimumScaleFactor(0.6).frame(maxWidth: .infinity, minHeight: 34)
                        .background(
                            amount == form.amount ? AnyShapeStyle(Color(white: 0.4)) : AnyShapeStyle(.fill),
                            in: .capsule)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(amount == form.amount ? .isSelected : [])
            }
        }
    }

    private func press(_ entry: WatchAct.Entry) {
        if WatchForm.near(kind, at: TimeInterval(entry.t), marks: model.marks) != nil {
            isUnsure = true
        } else if let step = model.log(entry, isNow: when.isNow) {
            done(step)
        } else {
            isNotKept = true
        }
    }
}

/// *You logged 3.5u 6 minutes ago*: the same dose twice is worse than one more tap.
struct SurePage: View {
    let new: WatchAct.Entry
    var isNow = true
    let done: (WatchStep) -> Void
    @Environment(WatchModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var isNotKept = false
    @State private var shown = Date.now
    /// One press, one dose.
    @State private var isDone = false

    var body: some View {
        let words = WatchWords.sure(
            new, isNow: isNow, near: WatchForm.near(new.k, at: TimeInterval(new.t), marks: model.marks),
            name: model.name,
            now: TimeInterval(model.now))
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                if let before = words.before {
                    Text(verbatim: before).font(.headline).fixedSize(horizontal: false, vertical: true)
                }
                // all of what the button saves
                VStack(alignment: .leading, spacing: 0) {
                    Text(verbatim: words.what).foregroundStyle(WatchWords.colour(new.k))
                    Text(verbatim: words.when).foregroundStyle(.secondary)
                    if let log = words.log { Text(verbatim: log).foregroundStyle(.secondary) }
                }
                .font(words.before == nil ? .headline : .body)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityElement(children: .combine)
                SaveButton(canSave: true) {
                    guard WatchForm.isMeant(shown: shown), !isDone else { return }
                    guard let step = model.log(new, isNow: isNow) else { return isNotKept = true }
                    isDone = true
                    done(step)
                } label: {
                    Text(verbatim: words.button)
                }
                Button("Cancel", role: .cancel) { dismiss() }
            }
            .scenePadding(.horizontal)
        }
        .notKept($isNotKept)
    }
}

/// An entry of the log or of the outbox, to correct or delete.
struct EntryPage: View {
    let id: String
    let done: (WatchStep) -> Void
    @Environment(WatchModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var form: WatchForm?
    @State private var when = WatchWhen()
    @State private var isPickingTime = false
    @State private var isNotKept = false

    var body: some View {
        if let mark = model.marks.first(where: { $0.id == id }), let was = WatchAct.Entry(mark) {
            if let why = model.lock(id) { WhyNot(title: "It can't be changed here", text: why) } else { page(was) }
        } else {
            WhyNot(title: "It isn't in the log any more", text: "")
        }
    }

    private func page(_ was: WatchAct.Entry) -> some View {
        let form = form ?? WatchForm(was.k, last: was.a)
        let now = model.now
        return ScrollView {
            VStack(spacing: 6) {
                AmountDial(form: form) { self.form = $0 }
                if form.amount == 0 {
                    Text("To remove it, delete it").font(.footnote).foregroundStyle(.secondary)
                }
                WhenRow(when: when.at == nil ? WatchWhen(entry: was.t) : when, now: now) { isPickingTime = true }
                // an amount or a time that wasn't touched stays exactly as it was
                let to = WatchAct.Entry(k: was.k, a: self.form == nil ? was.a : form.amount, t: when.at ?? was.t)
                WhoseLog()
                SaveButton(canSave: form.canLog) {
                    if to == was { return dismiss() }
                    let step = model.post.edit(id, was: was, to: to, whose: model.whose).map {
                        WatchStep(did: .changed, act: $0.act, entry: to, back: $0.back)
                    }
                    if let step { done(step) } else { isNotKept = true }
                } label: {
                    Text("Save \(WatchWords.amount(was.k, to.a))")
                }
                Button("Delete", systemImage: "trash", role: .destructive) {
                    if let step = model.delete(id, was) { done(step) } else { isNotKept = true }
                }
            }
            .scenePadding(.horizontal)
        }
        .pageName(Text(WatchWords.kind(was.k)))
        .navigationDestination(isPresented: $isPickingTime) { WhenPage(when: $when) }
        .notKept($isNotKept)
        .onAppear { when.entry = when.entry ?? was.t }
    }
}

// MARK: parts

/// Over the button that saves: whose log it goes into. Nothing for one's own.
private struct WhoseLog: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        if let log = WatchWords.log(of: model.name) {
            Text(verbatim: log).font(.footnote).foregroundStyle(.secondary).lineLimit(2).multilineTextAlignment(.center)
        }
    }
}

/// The amount, large, with the crown on it.
private struct AmountDial: View {
    let form: WatchForm
    let changed: (WatchForm) -> Void

    var body: some View {
        CrownDial(
            text: WatchWords.amount(form.kind, form.amount), value: form.amount, tint: WatchWords.colour(form.kind),
            name: "Amount"
        ) { steps, isQuick in
            var new = form
            new.turn(steps, isQuick: isQuick)
            changed(new)
        }
    }
}

private struct WhenRow: View {
    let when: WatchWhen
    let now: Int64
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            HStack {
                Text("When")
                Spacer(minLength: 4)
                Group {
                    if when.isNow {
                        Text("Now")
                    } else {
                        Text(verbatim: GlucoseCard.spokenTime(TimeInterval(when.time(now)), now: TimeInterval(now)))
                    }
                }
                .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 12).padding(.vertical, 4).frame(minHeight: 36)
            .background(.fill, in: .rect(cornerRadius: 18))
        }
        .buttonStyle(.plain)
    }
}

/// The time, by the crown too: 5 minutes a step, a quarter of an hour by a quick turn.
private struct WhenPage: View {
    @Binding var when: WatchWhen
    @Environment(WatchModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let now = model.now
        let t = TimeInterval(when.time(now))
        ScrollView {
            VStack(spacing: 8) {
                CrownDial(text: Clock.time(Date(timeIntervalSince1970: t)), value: t, tint: .primary, name: "When") {
                    when.turn($0, isQuick: $1, now: model.now)
                }
                Text(verbatim: WatchWords.ago(t, now: TimeInterval(now))).foregroundStyle(.secondary)
                Button("Done") { dismiss() }
            }
            .scenePadding(.horizontal)
        }
        .pageName(Text("When"))
    }
}

/// A value between − and +, turned by the crown with a tap at each step.
private struct CrownDial: View {
    let text: String
    let value: Double
    let tint: Color
    let name: LocalizedStringKey
    let turn: (_ steps: Int, _ isQuick: Bool) -> Void
    @State private var crown = 0.0
    @State private var last = Date.distantPast
    @FocusState private var isFocused: Bool
    @ScaledMetric(relativeTo: .largeTitle) private var size: CGFloat = 38

    var body: some View {
        HStack(spacing: 6) {
            button("minus", -1)
            Text(verbatim: text)
                .font(.system(size: size, weight: .semibold, design: .rounded)).monospacedDigit()
                .foregroundStyle(tint)
                .contentTransition(.numericText(value: value))
                .animation(.snappy(duration: 0.15), value: value)
                .lineLimit(1).minimumScaleFactor(0.5)
                .padding(.horizontal, 4)
                .frame(maxWidth: .infinity, minHeight: 48)
                .overlay {
                    RoundedRectangle(cornerRadius: 18).stroke(.green, lineWidth: 2).padding(1).opacity(
                        isFocused ? 1 : 0)
                }
                .contentShape(.rect)
                .focusable()
                .focused($isFocused)
                .digitalCrownRotation(
                    $crown, from: -100_000, through: 100_000, by: 1, sensitivity: .low, isContinuous: false,
                    isHapticFeedbackEnabled: true
                )
                .onChange(of: Int64(crown.rounded())) { old, new in
                    let steps = Int(new - old), now = Date.now
                    turn(steps, abs(steps) > 1 || now.timeIntervalSince(last) < WatchForm.quick)
                    last = now
                }
            button("plus", 1)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(name)
        .accessibilityValue(Text(verbatim: text))
        .accessibilityAdjustableAction { turn($0 == .increment ? 1 : -1, false) }
        .onAppear { isFocused = true }
    }

    private func button(_ symbol: String, _ steps: Int) -> some View {
        Button {
            turn(steps, true)
        } label: {
            Image(systemName: symbol).font(.body.weight(.semibold)).frame(width: 34, height: 34)
                .background(.fill, in: .circle)
        }
        .buttonStyle(.plain)
        .buttonRepeatBehavior(.enabled)
    }
}

/// The one button that saves. Double tap doesn't press it: a hand that moves at the table would log a dose.
private struct SaveButton<Label: View>: View {
    let canSave: Bool
    let action: () -> Void
    @ViewBuilder let label: Label

    var body: some View {
        // with nothing to save the line above says what is missing
        Button {
            if canSave { action() }
        } label: {
            // lower than the system's: with it the whole form is on one screen
            label.font(.body.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7).padding(.horizontal, 12)
                .frame(maxWidth: .infinity, minHeight: 42)
                .background(canSave ? Color.accentColor : .gray, in: .capsule)
        }
        .buttonStyle(.plain)
        .opacity(canSave ? 1 : 0.5)
        .accessibilityHint(canSave ? "" : "Set the amount first")
    }
}

extension View {
    /// This watch couldn't write it down, so it isn't logged.
    fileprivate func notKept(_ isShown: Binding<Bool>) -> some View {
        alert("Not saved", isPresented: isShown) {
        } message: {
            Text("Your watch couldn't keep it. Try again, or do it on your iPhone")
        }
    }
}

extension WatchAct.Entry {
    /// nil = not one that has an amount.
    init?(_ mark: GraphMark) {
        guard let k = Treatment.Kind(rawValue: mark.k), [.rapid, .long, .carbs].contains(k) else { return nil }
        self.init(k: k, a: mark.a, t: Int64(mark.t))
    }
}
