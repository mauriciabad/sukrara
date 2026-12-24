// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SwiftUI

/// The kinds' names and units (their badge is the chart's marker: `KindBadge`).
enum TreatmentKindLook {
    static func name(_ k: Treatment.Kind) -> String {
        switch k {
        case .rapid: L10n.t("Rapid")
        case .long: L10n.t("Long")
        case .carbs: L10n.t("Carbs")
        case .note: L10n.t("Note")
        case .site: L10n.t("Set changed")
        }
    }

    static func unit(_ k: Treatment.Kind) -> String { k == .carbs ? "g" : "u" }
}

/// An amount of rapid, long or carbs, typed or stepped (`NumberField`): rapid in 0.5u steps, long in 1u, carbs in 5g,
/// within the form's limits (`TreatmentForm`). Add Treatment and Edit Treatment.
struct AmountField: View {
    let kind: Treatment.Kind
    @Binding var text: String
    var invalid = false
    var submit: () -> Void
    var focus: FocusState<Treatment.Kind?>.Binding

    var body: some View {
        let grams = kind == .carbs
        let step = kind == .rapid ? 0.5 : grams ? 5 : 1
        NumberField(
            label: TreatmentKindLook.name(kind), text: $text, unit: TreatmentKindLook.unit(kind),
            step: { sign in
                text = L10n.decimal(
                    NumberField<Treatment.Kind?>.stepped(
                        text, by: sign * step,
                        in: (grams ? 1 : 0.5)...(grams ? TreatmentForm.maxGrams : TreatmentForm.maxUnits),
                        decimals: grams ? 0 : 1))
            },
            keep: TreatmentForm.filterAmount, invalid: invalid, width: nil, submit: submit, focus: focus,
            focusValue: kind)
    }
}

/// A field the open Add Treatment window should move the focus to (Add Treatment asked for again while it is open).
@Observable
public final class AddTreatmentFocus {
    public private(set) var field: Treatment.Kind?
    /// Bumped on every request, so asking for the same field again moves the focus back to it.
    public private(set) var count = 0
    public init() {}
    public func request(_ field: Treatment.Kind) {
        self.field = field
        count += 1
    }
}

/// Add Treatment: Rapid, Long and Carbs side by side, a Note with its byte counter, and when they happened: the time
/// button unfolds the time under the title line (`WhenPicker`); the line under them says which alerts the entries will
/// quiet. Return saves, Escape folds the time, then cancels. The focused field is THE kinds' order's first
/// (`KindOrder`). For a pump user *Treatment* | *Set* has the title's place (`QuickActions`): *Set* shows the set change
/// in the window's same size, with a time of its own.
public struct AddTreatmentView: View {
    @State private var fields: TreatmentForm.Fields
    @State private var when: TreatmentForm.When
    /// The time is unfolded: one thing is open at a time, so a field taking the cursor folds it.
    @State private var timeOpen: Bool
    /// Where the cursor was when the time unfolded, and where it goes back to.
    @State private var left: Treatment.Kind?
    @State private var saved = false
    /// A set change is being stored (its buttons wait).
    @State private var storing = false
    /// The pen entry that may already be this insulin (*Already logged by the pen?*), with the entries Save made.
    @State private var penAsk: (pen: Treatment, entries: [Treatment])?
    @FocusState private var focus: Treatment.Kind?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let initialFocus: Treatment.Kind
    /// The quiet line for entries logged at `at` (epoch s): rapid insulin, carbs; nil = nothing to say.
    let quiet: (_ rapid: Bool, _ carbs: Bool, _ at: Int64) -> String?
    /// A pen entry of an insulin kind in `entries` close enough in time to be the same injection (nil = none).
    let penDuplicate: (_ entries: [Treatment]) -> Treatment?
    /// Saves `entries`; `close` = the form is done (false: something stays in it).
    let save: (_ entries: [Treatment], _ close: Bool) -> Void
    let cancel: () -> Void
    var now: () -> Date = Date.init
    /// Focus moves asked for while the window is open.
    var focusRequests: AddTreatmentFocus?
    /// A pump user's two sides (#315): *Treatment* | *Set* in the title's place; nil = the title, as for a pen user.
    var quick: QuickActions?
    /// The pump bolus near a rapid dose in `entries` (`PumpList.near`): Save asks before logging it twice; nil = none.
    var pumpDuplicate: (_ entries: [Treatment]) -> (t: Int64, units: Double)? = { _ in nil }
    /// The pump bolus that may already be this insulin (*Already given by your pump?*), with the entries Save made.
    @State private var pumpAsk: (t: Int64, units: Double, entries: [Treatment])?

    public init(
        focus: Treatment.Kind, fields: TreatmentForm.Fields = .init(), when: TreatmentForm.When = .init(),
        timeOpen: Bool = false, focusRequests: AddTreatmentFocus? = nil,
        quiet: @escaping (Bool, Bool, Int64) -> String? = { _, _, _ in nil },
        penDuplicate: @escaping ([Treatment]) -> Treatment? = { _ in nil },
        quick: QuickActions? = nil,
        pumpDuplicate: @escaping ([Treatment]) -> (t: Int64, units: Double)? = { _ in nil },
        save: @escaping ([Treatment], Bool) -> Void, cancel: @escaping () -> Void
    ) {
        _fields = State(initialValue: fields)
        _when = State(initialValue: when)
        _timeOpen = State(initialValue: timeOpen)
        self.quick = quick
        self.pumpDuplicate = pumpDuplicate
        initialFocus = focus
        self.focusRequests = focusRequests
        self.quiet = quiet
        self.penDuplicate = penDuplicate
        self.save = save
        self.cancel = cancel
    }

    #if DEBUG
        /// Snapshots: the form with amounts already typed.
        func filled(_ typed: TreatmentForm.Fields) -> Self {
            var view = self
            view._fields = State(initialValue: typed)
            return view
        }
    #endif

    private var quietLine: String? {
        func has(_ k: Treatment.Kind) -> Bool {
            fields.amounts.contains { a in
                if a.kind == k, case .value = a.amount { return true }
                return false
            }
        }
        // a time later than now isn't saved: it quiets nothing
        return when.resolve(now: Int64(now().timeIntervalSince1970)).flatMap { quiet(has(.rapid), has(.carbs), $0) }
    }

    /// The set's side shows: the chip, the note and the buttons are about the set change.
    private var setShown: QuickActions? { quick?.side == .set ? quick : nil }

    /// The time of the side shown.
    private var shownWhen: Binding<TreatmentForm.When> {
        Binding(
            get: { setShown?.when ?? when },
            set: { if let q = setShown { q.when = $0 } else { when = $0 } })
    }

    private var noteText: Binding<String> {
        Binding(
            get: { setShown?.note ?? fields.note },
            set: {
                if let q = setShown {
                    q.note = TreatmentForm.filterNote($0, old: q.note)
                } else {
                    fields.note = TreatmentForm.filterNote($0, old: fields.note)
                }
            })
    }

    public var body: some View {
        // "20 min ago" and a time later than now follow the clock while the window is open
        TimelineView(.everyMinute) { _ in form(now()) }
            .modifier(
                OpenSets(quick: quick, timeOpen: timeOpen) {
                    timeOpen = false
                    focus = nil
                }
            )
            .padding(20)
            .frame(width: 440)
            .modifier(FollowsHeight())
            .scaleEffect(saved && !reduceMotion ? 0.97 : 1)
            .animation(reduceMotion ? nil : .spring(duration: 0.25), value: saved)
            .animation(reduceMotion ? nil : .default, value: quietLine)
            .animation(reduceMotion ? nil : .snappy, value: quick?.side)
            .animation(reduceMotion ? nil : .snappy, value: timeOpen)
            .onAppear { if setShown == nil, !timeOpen { focus = initialFocus } }
            .onChange(of: quick?.side) { _, side in
                timeOpen = false
                focus = side == .set ? nil : initialFocus
            }
            .onChange(of: focus) { _, field in
                guard field != nil else { return }
                timeOpen = false
                quick?.choosing = false
            }
            .onChange(of: focusRequests?.count) {
                if let field = focusRequests?.field, penAsk == nil { focus = field }
            }
            .question(
                penAsk.map { ask in
                    Self.penQuestion(ask.pen, log: { finish(ask.entries) }, cancelled: { keepInsulin(ask) })
                }, isPresented: Binding(get: { penAsk != nil }, set: { if !$0 { penAsk = nil } })
            )
            .question(
                pumpAsk.map { ask in
                    Self.pumpQuestion(t: ask.t, units: ask.units) {
                        pumpAsk = nil
                        finish(ask.entries)
                    }
                }, isPresented: Binding(get: { pumpAsk != nil }, set: { if !$0 { pumpAsk = nil } }))
    }

    /// The same insulin logged twice counts twice as active, and can keep a high quiet: no answer on Return.
    static func penQuestion(_ pen: Treatment, log: @escaping () -> Void, cancelled: @escaping () -> Void) -> Question {
        Question(
            title: L10n.t("Already logged by the pen?"), text: penLine(pen),
            answers: [.init(title: L10n.t("Log Anyway"), act: log)], cancelled: cancelled)
    }

    static func pumpQuestion(t: Int64, units: Double, log: @escaping () -> Void) -> Question {
        let at = Clock.time(Date(timeIntervalSince1970: TimeInterval(t)))
        return Question(
            title: L10n.t("Already given by your pump?"),
            text: L10n.t("Your pump gave \(TreatmentsView.amount(units))u at \(at). Log this dose too?"),
            answers: [.init(title: L10n.t("Log Anyway"), act: log)])
    }

    private func form(_ now: Date) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: quick == nil ? .firstTextBaseline : .center) {
                if let quick {
                    QuickSwitch(quick: quick)
                } else {
                    Text(L10n.t("Add Treatment")).font(.title2.weight(.semibold))
                }
                Spacer()
                WhenButton(when: shownWhen.wrappedValue, now: now, open: timeOpen) {
                    if timeOpen { fold() } else { unfold() }
                }
            }
            if timeOpen {
                WhenPicker(when: shownWhen, now: now, done: fold, submit: commit)
                    .transition(WhenPicker.transition(reduceMotion: reduceMotion))
            }
            if let q = setShown, q.choosing {
                cards(q)
            } else {
                // the amounts keep their room under the set, so the window keeps its size between the sides
                HStack(alignment: .top, spacing: 8) {
                    amount(.rapid, $fields.rapid)
                    amount(.long, $fields.long)
                    amount(.carbs, $fields.carbs)
                }
                .opacity(setShown == nil ? 1 : 0)
                .disabled(setShown != nil)
                .accessibilityHidden(setShown != nil)
                .overlay(alignment: .leading) {
                    if let q = setShown { SetChangeRow(quick: q, now: now).transition(.opacity) }
                }
            }
            VStack(alignment: .leading, spacing: 4) {
                kindLabel(.note)
                TextInput(label: L10n.t("Note"), text: noteText)
                    .focused($focus, equals: .note)
                    .onSubmit(commit)
                let bytes = noteText.wrappedValue.utf8.count
                if bytes > Treatment.noteBytes - 20 {
                    Text(verbatim: "\(bytes) / \(Treatment.noteBytes)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .accessibilityLabel(L10n.t("\(Treatment.noteBytes - bytes) characters left"))
                }
            }
            if setShown == nil, let q = quietLine {
                Label(q, systemImage: "bell.slash").foregroundStyle(.secondary)
            }
            if let q = setShown, let problem = q.problem {
                Text(SetChangeText.problem(problem, q.now().word)).font(.callout).foregroundStyle(.red)
            }
            if setShown == nil, fields.hasInvalidAmount {
                Text(L10n.t("Insulin up to 100u, carbs up to 500g."))
                    .font(.callout).foregroundStyle(.red)
            }
            DialogButtons(
                L10n.t("Save"), greyed: greyed(now), escape: escape, cancel: cancel,
                confirm: commit
            ) {
                if let q = setShown, let stored = q.stored {
                    Button(role: .destructive) {
                        store(q, or: .notDeleted) { await q.delete(stored) }
                    } label: {
                        Text(L10n.t("Delete")).foregroundStyle(.red)
                    }
                }
            }
        }
    }

    private func cards(_ q: QuickActions) -> some View {
        let pick = { (id: String) in
            q.type = id
            q.choosing = false
        }
        let add: (() -> Void)? = q.now().adds ? { q.add() } : nil
        return SetCards(sets: q.options, chosen: q.set.type, choose: pick, add: add)
            .transition(WhenPicker.transition(reduceMotion: reduceMotion))
    }

    private func unfold() {
        left = focus
        focus = nil
        timeOpen = true
    }

    /// What Escape closes first: the time, or the sets' cards.
    private var escape: (() -> Void)? {
        if timeOpen { return fold }
        guard let q = setShown, q.choosing else { return nil }
        return { q.choosing = false }
    }

    /// The cursor goes back to where it was.
    private func fold() {
        timeOpen = false
        focus = left
    }

    /// "8.5u rapid at 12:40".
    static func penLine(_ t: Treatment) -> String {
        let a = TreatmentsView.amount(t.a)
        let at = Clock.time(Date(timeIntervalSince1970: TimeInterval(t.t)))
        return t.k == .long ? L10n.t("\(a)u long-acting at \(at)") : L10n.t("\(a)u rapid at \(at)")
    }

    /// Cancel on the pen question: everything else of this save is saved; the insulin of the pen's kind stays typed.
    private func keepInsulin(_ ask: (pen: Treatment, entries: [Treatment])) {
        penAsk = nil
        let rest = ask.entries.filter { $0.k != ask.pen.k }
        if !rest.isEmpty { save(rest, false) }
        let kept = fields
        fields = TreatmentForm.Fields()
        if ask.pen.k == .rapid { fields.rapid = kept.rapid } else { fields.long = kept.long }
        focus = ask.pen.k
    }

    private func finish(_ entries: [Treatment]) {
        penAsk = nil
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
        // the set side still holds something she typed or picked: it shows instead of closing
        if let quick, quick.touched {
            save(entries, false)
            fields = TreatmentForm.Fields()
            when = TreatmentForm.When()
            quick.side = .set
            return
        }
        saved = true
        save(entries, true)
    }

    /// A set change's write, waited for: only once it is stored the window goes on; else it says so and keeps her choice.
    private func store(_ q: QuickActions, or problem: QuickActions.Problem, _ write: @escaping () async -> Bool) {
        guard !storing else { return }
        storing = true
        q.problem = nil
        Task {
            let stored = await write()
            storing = false
            if stored { setDone(q) } else { q.problem = problem }
        }
    }

    /// The set change is saved or deleted: the treatment typed on the other side shows, else the window closes.
    private func setDone(_ q: QuickActions) {
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
        if fields != TreatmentForm.Fields() {
            q.start()
            q.side = .treatment
            return
        }
        saved = true
        save([], true)
    }

    private func kindLabel(_ k: Treatment.Kind) -> some View { KindLabel(kind: k) }

    private func amount(_ k: Treatment.Kind, _ text: Binding<String>) -> some View {
        let invalid = TreatmentForm.parse(text.wrappedValue, grams: k == .carbs) == .invalid
        return VStack(alignment: .leading, spacing: 4) {
            kindLabel(k)
            AmountField(kind: k, text: text, invalid: invalid, submit: commit, focus: $focus)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Why Save can't be pressed, said by a click on it: nothing typed, an amount over its limit, a logged change not
    /// changed yet, or a time later than now.
    private func greyed(_ now: Date) -> Greyed? {
        let time = Greyed.unless(
            !shownWhen.wrappedValue.later(now: Int64(now.timeIntervalSince1970)), L10n.t("Can't be in the future"))
        if let q = setShown {
            return .during(storing) ?? .unless(q.canSave, L10n.t("Nothing changed yet")) ?? time
        }
        return .unless(!fields.hasInvalidAmount, L10n.t("Insulin up to 100u, carbs up to 500g."))
            ?? .unless(fields.canSave, L10n.t("Type an amount or a note")) ?? time
    }

    private func commit() {
        // one Return can reach both the field's submit and the default button: save once
        if timeOpen { WhenPicker.endTyping() }
        let d = now()
        guard greyed(d) == nil, !saved else { return }
        if let q = setShown {
            guard let entry = q.entry(at: d) else { return }
            store(q, or: .notSaved) { await q.save(q.stored, entry) }
            return
        }
        guard let t = when.resolve(now: Int64(d.timeIntervalSince1970)) else { return }
        let entries = fields.treatments(at: t, u: TreatmentsModel.millis(d))
        guard !entries.isEmpty, penAsk == nil, pumpAsk == nil else { return }
        if let pen = penDuplicate(entries) {
            penAsk = (pen, entries)
            return
        }
        // near a pump bolus: the same insulin never twice without asking
        if let near = pumpDuplicate(entries) {
            pumpAsk = (near.t, near.units, entries)
            return
        }
        finish(entries)
    }
}

/// The set's cards in the window: the time and the cards close each other (`opened` = the cards did), and a set added
/// from here is chosen once it is on her list.
private struct OpenSets: ViewModifier {
    let quick: QuickActions?
    let timeOpen: Bool
    let opened: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var choosing: Bool { quick?.choosing ?? false }
    private var ids: [String] { quick?.now().offer.sets.map { $0.id } ?? [] }

    func body(content: Content) -> some View {
        content
            .animation(reduceMotion ? nil : .snappy, value: choosing)
            .onChange(of: timeOpen) { _, open in if open { quick?.choosing = false } }
            .onChange(of: choosing) { _, open in if open { opened() } }
            .onChange(of: ids) { _, ids in quick?.setsChanged(ids) }
    }
}

/// The Treatments window: the last 31 days grouped by day, newest first, each entry with its kind's marker, time,
/// time since, the glucose then, its delivery only while it says something (Sending, Not sent with Retry, "On the
/// phone" for a few seconds), who logged it (tooltip), and for the entries this Mac wrote Edit… and Delete (on hover,
/// the context menu, VoiceOver's actions, a swipe) with a 10 s undo toast / ⌘Z. A click or the arrow keys pick a line:
/// Return or a double-click edits it, ⌫ deletes it. Arriving entries slide in.
public struct TreatmentsView: View {
    @Bindable var model: TreatmentsModel
    var add: () -> Void
    var now: () -> Date = Date.init
    /// The entry Edit… opened (the sheet over the window).
    @State private var editing: TreatmentsModel.Row?
    /// The line picked with a click or the arrow keys.
    @State private var selected: String?
    @FocusState private var listFocused: Bool
    /// The last delete or Undo this Mac couldn't store, in words.
    @State private var refused: String?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(model: TreatmentsModel, add: @escaping () -> Void) {
        self.model = model
        self.add = add
    }

    public var body: some View {
        VStack(spacing: 0) {
            if TreatmentsModel.byDay(model.rows, pump: model.pump(), now: now()).isEmpty {
                ContentUnavailableView(
                    L10n.t("No treatments in the last 31 days"), systemImage: "syringe",
                    description: Text(L10n.t("Treatments logged on the phone or here show up in this list.")))
            } else {
                TimelineView(.periodic(from: .now, by: 60)) { context in
                    let pump = model.pump()
                    let days = TreatmentsModel.byDay(model.rows, pump: pump, now: context.date)
                    let ofPump = model.pumpEntries(pump)
                    List(selection: $selected) {
                        ForEach(days, id: \.day) { group in
                            Section(Self.dayTitle(group.day, now: context.date)) {
                                ForEach(group.rows) { item in
                                    Group {
                                        switch item {
                                        case .entry(let row):
                                            rowView(
                                                row, now: context.date,
                                                pump: ofPump.contains(row.id)
                                                    ? .some(TreatmentsModel.bolus(row.treatment, pump)) : nil)
                                        case .pile(let pile): PumpPileRow(pile: pile, now: context.date)
                                        case .run(let run): PumpRunRow(run: run, now: context.date)
                                        }
                                    }
                                    .tag(item.id)
                                    .transition(.move(edge: .top).combined(with: .opacity))
                                }
                            }
                        }
                        Text(L10n.t("The last 31 days. Older treatments are in the Glucose Report's CSV."))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .listRowSeparator(.hidden)
                            .selectionDisabled()
                    }
                    .contextMenu(forSelectionType: String.self) { ids in
                        menu(ids.first)
                    } primaryAction: { ids in
                        // a double-click or Return
                        if let row = model.changeable(ids.first) { editing = row }
                    }
                    .onDeleteCommand { if let row = model.changeable(selected) { delete(row) } }
                    .focused($listFocused)
                    .onAppear { listFocused = true }
                    .animation(reduceMotion ? nil : .snappy, value: model.rows.map(\.id))
                }
                .id(model.clockStyle)
            }
            if let note = model.note {
                Label(note, systemImage: "lock")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(10)
            }
            if !model.canWrite {
                Label(
                    model.isFollowing
                        ? L10n.t("They haven't allowed this Mac to add treatments")
                        : L10n.t("Follow someone to see and add their treatments"),
                    systemImage: model.isFollowing ? "lock" : "person.badge.plus"
                )
                .font(.callout)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(10)
            }
            if let refused {
                Text(refused)
                    .font(.callout)
                    .foregroundStyle(.red)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(10)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .task {
                        AccessibilityNotification.Announcement(refused).post()
                        try? await Task.sleep(for: .seconds(TreatmentsModel.undoSeconds))
                        if !Task.isCancelled { self.refused = nil }
                    }
            }
            if model.undoAvailable, let u = model.undo {
                let shown = Self.title(u.shown, mine: model.setChoice().sets)
                HStack {
                    Text(
                        u.kind == .deleted
                            ? L10n.t("Deleted \(shown)") : L10n.t("Changed to \(shown)"))
                    Spacer()
                    Button(L10n.t("Undo")) {
                        change(or: L10n.t("Not undone. Try again.")) { await model.undoLast() }
                    }
                    .keyboardShortcut("z", modifiers: .command)
                }
                .padding(10)
                .background(.thinMaterial)
                .transition(.move(edge: .bottom).combined(with: .opacity))
                .task(id: u.until) {
                    try? await Task.sleep(for: .seconds(TreatmentsModel.undoSeconds))
                    model.dismissUndo()
                }
            }
        }
        .animation(reduceMotion ? nil : .snappy, value: model.undo)
        .animation(reduceMotion ? nil : .snappy, value: refused)
        .sheet(item: $editing) { row in
            EditTreatmentView(
                treatment: row.treatment,
                save: { amount, note, at, set in
                    // the sheet stays, with what was typed, until it is stored
                    guard await model.edit(row, amount: amount, note: note, at: at, set: set) else { return false }
                    editing = nil
                    return true
                },
                cancel: { editing = nil }, sets: model.setChoice())
        }
        .toolbar {
            Button(action: add) { Label(L10n.t("Add treatment"), systemImage: "plus") }
                .help(L10n.t("Add treatment"))
                .greyed(.unless(model.canWrite, L10n.t("They haven't allowed this Mac to add treatments")))
        }
        .frame(minWidth: 460, minHeight: 380)
    }

    /// A delete or an Undo from the list; false = this Mac couldn't store it, and the line under the list says so.
    private func change(or problem: String, _ write: @escaping () async -> Bool) {
        refused = nil
        Task { if await !write() { refused = problem } }
    }

    /// The pick goes on to the next line. Not stored: the entry is back, picked again.
    private func delete(_ row: TreatmentsModel.Row) {
        let next = TreatmentsModel.neighbour(
            of: row.id, in: TreatmentsModel.byDay(model.rows, pump: model.pump(), now: now()))
        let picked = selected == row.id
        if picked { selected = next }
        change(or: L10n.t("Treatment not deleted. Try again.")) {
            let deleted = await model.delete(row)
            if !deleted, picked, selected == next { selected = row.id }
            return deleted
        }
    }

    /// A line's menu: what can be done with it, or why the pump's can't be changed.
    @ViewBuilder private func menu(_ id: String?) -> some View {
        if let row = model.changeable(id) {
            Button(L10n.t("Edit…")) { editing = row }
            Button(L10n.t("Delete"), role: .destructive) { delete(row) }
        } else if let id, model.ofPump(id) {
            Label(L10n.t("From your pump: Sukrara can't change or delete it"), systemImage: "lock")
        }
    }

    /// One entry (`TreatmentRow`). VoiceOver reads the entry's lines as one element (who logged it as the hint, Edit
    /// and Delete as its actions); the doses, the delivery's Retry and the glucose then stay elements of their own.
    /// `pump` = the pump gave it (read-only, the lock), with how its bolus reads (nil inside: as logged).
    private func rowView(_ row: TreatmentsModel.Row, now: Date, pump: BolusText?? = nil) -> some View {
        let elsewhere =
            pump != nil
            ? L10n.t("From your pump · read-only")
            : model.pulled.contains(row.id) ? L10n.t("From Nightscout · change it there") : nil
        return TreatmentRow(
            mine: model.setChoice().sets,
            row: row, now: now,
            loggedBy: elsewhere ?? Self.loggedBy(row.treatment, mine: model.isMine(row), wearer: model.wearer),
            elsewhere: elsewhere, elsewhereSymbol: pump != nil ? "lock" : "globe",
            bolus: pump ?? nil,
            canChange: model.canChange(row) && pump == nil, shown: model.shown(row), glucose: model.glucoseThen(row),
            unit: model.unit(), arrows: model.arrows(),
            edit: { editing = row },
            delete: { delete(row) },
            retry: { Task { await model.retry(row) } }
        )
        .animation(reduceMotion ? nil : .spring(duration: 0.35), value: model.shown(row))
        // the "On the phone" check fades out after its few seconds
        .task(id: model.justAccepted[row.id]) {
            guard let until = model.justAccepted[row.id] else { return }
            try? await Task.sleep(for: .seconds(max(0, until.timeIntervalSinceNow)))
            guard !Task.isCancelled else { return }
            withAnimation(reduceMotion ? nil : .easeOut(duration: 0.4)) { model.acceptedShown(row.id) }
        }
    }

    /// A pump bolus's dose, its amounts exactly as the pump gives them: "4.5u", "2.1 of 4u", "3u now + 3u over 2h"
    /// (with "2.1 of 6u · " before it when it stopped short), "1.5u?" (Android's `bolusText` the same).
    static func bolusText(_ b: BolusText) -> String {
        let units = "\(amount(b.units))u"
        let of = b.of.map { L10n.t("\(amount(b.units)) of \(amount($0))u") }
        switch b.look {
        case .plain: return units
        case .short: return of ?? units
        case .unconfirmed: return "\(units)?"
        case .extended:
            let parts = L10n.t(
                "\(amount(b.now ?? 0))u now + \(amount(b.ext ?? 0))u over \(Durations.compact(b.minutes ?? 0, .current))"
            )
            return of.map { "\($0) · \(parts)" } ?? parts
        }
    }

    /// "From the pen · 1.5u primed" ("From the pen" without priming); nil for an entry typed by hand.
    static func penLine(_ t: Treatment) -> String? {
        guard t.fromPen else { return nil }
        guard let pr = t.pr, pr > 0 else { return L10n.t("From the pen") }
        return L10n.t("From the pen · \(amount(pr))u primed")
    }

    /// One dose the pen recorded: "8u", "1u primed".
    static func doseText(_ d: Treatment.PenDose) -> String {
        d.p ? L10n.t("\(amount(d.a))u primed") : "\(amount(d.a))u"
    }

    /// VoiceOver: "12:37, 1 unit, primed".
    static func doseSpoken(_ d: Treatment.PenDose) -> String {
        let at = Clock.time(Date(timeIntervalSince1970: TimeInterval(d.t)))
        return d.p
            ? L10n.t("\(at), \(amount(d.a)) units, primed") : L10n.t("\(at), \(amount(d.a)) units")
    }

    /// "4.5" (Spanish "4,5"), "12": `AmountText` as every number here.
    static func amount(_ a: Double) -> String { AmountText.of(a, locale: L10n.numbers) }

    /// "Logged on Ana's phone", "Logged on this Mac", "Logged by someone who follows you", "Read from the pen on Ana's phone";
    /// `mine` = this Mac wrote it, `wearer` = the followed person's name (nil: "the wearer's phone").
    static func loggedBy(_ t: Treatment, mine: Bool = false, wearer: String? = nil) -> String {
        if t.fromPen {
            return wearer.map { L10n.t("Read from the pen on \($0)'s phone") }
                ?? L10n.t("Read from the pen on their phone")
        }
        if mine { return L10n.t("Logged on this Mac") }
        switch t.o {
        case .phone:
            return wearer.map { L10n.t("Logged on \($0)'s phone") } ?? L10n.t("Logged on their phone")
        case .mac: return L10n.t("Logged on a Mac")
        case .follower: return L10n.t("Logged by someone who follows you")
        }
    }

    /// "now", "12m ago", "3h 5m ago".
    static func since(_ at: Date, now: Date) -> String {
        let min = Int(max(0, now.timeIntervalSince(at)) / 60)
        return min < 1 ? L10n.t("just now") : L10n.t("\(Durations.compact(min, .current)) ago")
    }

    /// "Today", "Yesterday", "Monday 26 Oct".
    static func dayTitle(_ day: Date, now: Date) -> String {
        let cal = Calendar.current
        if cal.isDate(day, inSameDayAs: now) { return L10n.t("Today") }
        if let y = cal.date(byAdding: .day, value: -1, to: now), cal.isDate(day, inSameDayAs: y) {
            return L10n.t("Yesterday")
        }
        return day.formatted(.dateTime.weekday(.wide).day().month(.abbreviated))
    }

    /// "4.5u rapid insulin", "30g carbs", the note's text; a pump bolus as `bolus` reads ("2.1 of 4u rapid insulin",
    /// "3u now + 3u over 2h").
    static func title(_ t: Treatment, bolus: BolusText? = nil, mine: [MySet]) -> String {
        let a = amount(t.a)
        switch t.k {
        case .rapid:
            guard let bolus else { return L10n.t("\(a)u rapid insulin") }
            if bolus.look == .extended { return bolusText(bolus) }
            return L10n.t("\(bolusText(bolus)) rapid insulin")
        case .long: return L10n.t("\(a)u long-acting insulin")
        case .carbs: return L10n.t("\(a)g carbs")
        case .note: return t.n
        case .site: return SetTypeLook.entry(t, mine: mine)
        }
    }
}
