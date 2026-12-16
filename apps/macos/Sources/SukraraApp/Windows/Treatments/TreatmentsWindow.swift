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
    /// The field's name instead of its kind's (*Pen (pump off)* while a pump is linked).
    var name: String? = nil

    var body: some View {
        let grams = kind == .carbs
        let step = kind == .rapid ? 0.5 : grams ? 5 : 1
        NumberField(
            label: name ?? TreatmentKindLook.name(kind), text: $text, unit: TreatmentKindLook.unit(kind),
            step: { sign in
                text = NumberField<Treatment.Kind?>.stepped(
                    text, by: sign * step,
                    in: (grams ? 1 : 0.5)...(grams ? TreatmentForm.maxGrams : TreatmentForm.maxUnits),
                    decimals: grams ? 0 : 1)
            },
            keep: TreatmentForm.filterAmount, invalid: invalid, width: nil, submit: submit, focus: focus,
            focusValue: kind)
    }
}

/// Add Treatment: Rapid, Long and Carbs side by side, a Note with its byte counter, and *When?* (a chip that opens a
/// clock time / minutes-ago picker); the line under them says which alerts the entries will quiet. Return saves,
/// Escape cancels. The focused field is THE kinds' order's first (`KindOrder`).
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

/// What Add Treatment offers for the pump's set (nil = no pump: no *Set changed*): her types, the type a change records
/// now (`PumpSets.next`) and her own type's length.
public struct SetOffer: Equatable, Sendable {
    public var types: [String]
    public var next: String
    public var ownDays: Int

    public init(types: [String], next: String, ownDays: Int) {
        self.types = types
        self.next = next
        self.ownDays = ownDays
    }
}

public struct AddTreatmentView: View {
    @State private var fields = TreatmentForm.Fields()
    /// *Set changed* is on, and the type it records.
    @State private var siteOn = false
    @State private var siteType: String?
    @State private var when = TreatmentForm.When.now
    @State private var pickTime = false
    @State private var saved = false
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
    /// The pump's set (nil = no *Set changed* toggle).
    var setOffer: SetOffer?
    /// A pump is linked: the rapid field is *Pen (pump off)* with its note (owner decision E4; docs/50 "Treatments").
    var pumpLinked = false
    /// The pump bolus near a rapid dose in `entries` (`PumpList.near`): Save asks before logging it twice; nil = none.
    var pumpDuplicate: (_ entries: [Treatment]) -> (t: Int64, units: Double)? = { _ in nil }
    /// The pump bolus that may already be this insulin (*Already given by your pump?*), with the entries Save made.
    @State private var pumpAsk: (t: Int64, units: Double, entries: [Treatment])?

    public init(
        focus: Treatment.Kind, focusRequests: AddTreatmentFocus? = nil,
        quiet: @escaping (Bool, Bool, Int64) -> String? = { _, _, _ in nil },
        penDuplicate: @escaping ([Treatment]) -> Treatment? = { _ in nil },
        setOffer: SetOffer? = nil,
        pumpLinked: Bool = false,
        pumpDuplicate: @escaping ([Treatment]) -> (t: Int64, units: Double)? = { _ in nil },
        save: @escaping ([Treatment], Bool) -> Void, cancel: @escaping () -> Void
    ) {
        self.setOffer = setOffer
        self.pumpLinked = pumpLinked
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
        let nowS = Int64(now().timeIntervalSince1970)
        return quiet(has(.rapid), has(.carbs), when.resolve(now: nowS))
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text(L10n.t("Add Treatment")).font(.title2.weight(.semibold))
                Spacer()
                Button {
                    pickTime = true
                } label: {
                    Label(Self.whenLabel(when, now: now()), systemImage: "clock")
                }
                .buttonStyle(.bordered)
                .buttonBorderShape(.capsule)
                .help(L10n.t("When it happened"))
                .accessibilityLabel(L10n.t("When: \(Self.whenLabel(when, now: now()))"))
                .popover(isPresented: $pickTime, arrowEdge: .bottom) {
                    WhenPicker(when: when) { picked in
                        if let picked { when = picked }
                        pickTime = false
                    }
                }
            }
            HStack(alignment: .top, spacing: 8) {
                amount(.rapid, $fields.rapid)
                amount(.long, $fields.long)
                amount(.carbs, $fields.carbs)
            }
            if pumpLinked {
                // her pump's boluses come in by themselves: the pen field says when it is for
                Text(L10n.t("For insulin you inject: pump off or broken. Your pump's boluses come in by themselves."))
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            VStack(alignment: .leading, spacing: 4) {
                kindLabel(.note)
                TextInput(
                    label: L10n.t("Note"),
                    text: Binding(
                        get: { fields.note }, set: { fields.note = TreatmentForm.filterNote($0, old: fields.note) })
                )
                .focused($focus, equals: .note)
                .onSubmit(commit)
                let bytes = fields.note.utf8.count
                if bytes > Treatment.noteBytes - 20 {
                    Text(verbatim: "\(bytes) / \(Treatment.noteBytes)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .accessibilityLabel(L10n.t("\(Treatment.noteBytes - bytes) characters left"))
                }
            }
            if let offer = setOffer { siteRow(offer) }
            if let q = quietLine {
                Label(q, systemImage: "bell.slash").foregroundStyle(.secondary)
            }
            if fields.hasInvalidAmount {
                Text(L10n.t("Insulin up to 100u, carbs up to 500g."))
                    .font(.callout).foregroundStyle(.red)
            }
            DialogButtons(L10n.t("Save"), enabled: canSave, cancel: cancel, confirm: commit)
        }
        .padding(20)
        .frame(width: 440)
        .fixedSize(horizontal: false, vertical: true)
        .scaleEffect(saved && !reduceMotion ? 0.97 : 1)
        .animation(reduceMotion ? nil : .spring(duration: 0.25), value: saved)
        .animation(reduceMotion ? nil : .default, value: quietLine)
        .onAppear { focus = initialFocus }
        .onChange(of: focusRequests?.count) {
            if let field = focusRequests?.field, penAsk == nil { focus = field }
        }
        .alert(
            L10n.t("Already logged by the pen?"),
            isPresented: Binding(get: { penAsk != nil }, set: { if !$0 { penAsk = nil } }),
            presenting: penAsk
        ) { ask in
            Button(L10n.t("Cancel"), role: .cancel) { keepInsulin(ask) }
            Button(L10n.t("Log Anyway")) { finish(ask.entries) }
        } message: { ask in
            Text(Self.penLine(ask.pen))
        }
        .alert(
            L10n.t("Already given by your pump?"),
            isPresented: Binding(get: { pumpAsk != nil }, set: { if !$0 { pumpAsk = nil } }),
            presenting: pumpAsk
        ) { ask in
            Button(L10n.t("Cancel"), role: .cancel) { pumpAsk = nil }
            Button(L10n.t("Log Anyway")) {
                pumpAsk = nil
                finish(ask.entries)
            }
        } message: { ask in
            let at = Clock.time(Date(timeIntervalSince1970: TimeInterval(ask.t)))
            Text(L10n.t("Your pump gave \(TreatmentsView.amount(ask.units))u at \(at). Log this dose too?"))
        }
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
        saved = true
        save(entries, true)
    }

    private func kindLabel(_ k: Treatment.Kind, name: String? = nil) -> some View {
        KindLabel(kind: k, name: name)
    }

    private func amount(_ k: Treatment.Kind, _ text: Binding<String>) -> some View {
        let invalid = TreatmentForm.parse(text.wrappedValue, grams: k == .carbs) == .invalid
        let name = k == .rapid && pumpLinked ? L10n.t("Pen (pump off)") : nil
        return VStack(alignment: .leading, spacing: 4) {
            kindLabel(k, name: name)
            AmountField(kind: k, text: text, invalid: invalid, submit: commit, focus: $focus, name: name)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Something to save: an amount or a note, or *Set changed* (with no invalid amount).
    private var canSave: Bool { fields.canSave || (siteOn && setOffer != nil && !fields.hasInvalidAmount) }

    /// *Set changed*: a switch, and with two or more types the type it records (the same as last time, or her default).
    private func siteRow(_ offer: SetOffer) -> some View {
        HStack(spacing: 10) {
            Toggle(isOn: $siteOn) {
                HStack(spacing: 5) {
                    KindBadge(kind: .site, size: 15)
                    Text(L10n.t("Set changed"))
                }
            }
            .toggleStyle(.switch)
            .controlSize(.small)
            if siteOn, offer.types.count > 1 {
                Picker(L10n.t("Set type"), selection: Binding(get: { siteType ?? offer.next }, set: { siteType = $0 }))
                {
                    ForEach(offer.types, id: \.self) { Text(SetTypeLook.name($0)).tag($0) }
                }
                .labelsHidden()
                .fixedSize()
                .accessibilityLabel(L10n.t("Set type"))
            }
        }
        .animation(reduceMotion ? nil : .snappy, value: siteOn)
    }

    private func commit() {
        // one Return can reach both the field's submit and the default button: save once
        guard canSave, !saved else { return }
        let d = now()
        let t = when.resolve(now: Int64(d.timeIntervalSince1970))
        var entries = fields.treatments(at: t, u: TreatmentsModel.millis(d))
        if siteOn, let offer = setOffer {
            let type = siteType ?? offer.next
            entries.append(
                Treatment(
                    k: .site, a: 0, t: t, u: TreatmentsModel.millis(d), o: .mac, st: type,
                    sd: PumpSets.days(type: type, ownDays: offer.ownDays)))
        }
        guard !entries.isEmpty, penAsk == nil, pumpAsk == nil else { return }
        if let pen = penDuplicate(entries) {
            penAsk = (pen, entries)
            return
        }
        // Pen (pump off) near a pump bolus: the same insulin never twice without asking
        if pumpLinked, let near = pumpDuplicate(entries) {
            pumpAsk = (near.t, near.units, entries)
            return
        }
        finish(entries)
    }

    /// The chip: "Now", "15 min ago", "Today 14:05", "Yesterday 23:10", "Monday 26 Oct 14:05".
    static func whenLabel(_ when: TreatmentForm.When, now: Date) -> String {
        switch when {
        case .now: return L10n.t("Now")
        case .ago(let m): return L10n.t("\(Durations.text(m)) ago")
        case .at(let t):
            let d = Date(timeIntervalSince1970: TimeInterval(t))
            let cal = Calendar.current
            if cal.isDate(d, inSameDayAs: now) { return L10n.t("Today \(Clock.time(d))") }
            if let y = cal.date(byAdding: .day, value: -1, to: now), cal.isDate(d, inSameDayAs: y) {
                return L10n.t("Yesterday \(Clock.time(d))")
            }
            return TreatmentsView.dayTitle(d, now: now) + " " + Clock.time(d)
        }
    }
}

/// *When?*: a clock time (later than now = yesterday) or minutes ago with 5 / 15 / 30 / 60 presets; Now, Cancel, OK (with
/// nothing changed: `when` as it was).
struct WhenPicker: View {
    let when: TreatmentForm.When
    /// The edited entry's own time: a picked clock time stays on its day (nil: a new entry, today's or yesterday's).
    var own: Int64?
    /// The choice, or nil for Cancel.
    let done: (TreatmentForm.When?) -> Void
    @State private var date = Date()
    @State private var relative = false
    @State private var minutes = ""
    @State private var finished = false
    @State private var opened: Shown?
    @FocusState private var minutesFocus: Bool

    private var typed: TreatmentForm.When? { TreatmentForm.When.fromPicker(minutesAgo: minutes) }

    /// What OK takes: the typed minutes ago, or the picked clock time (nil: the minutes aren't a valid number).
    private var choice: TreatmentForm.When? {
        if opened == Shown(date, relative, minutes) { return when }
        if relative { return typed }
        let c = Calendar.current.dateComponents([.hour, .minute], from: date)
        return .fromPicker(hour: c.hour ?? 0, minute: c.minute ?? 0, now: Date(), own: own)
    }

    private func finish(_ picked: TreatmentForm.When?) {
        finished = true
        done(picked)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(L10n.t("When?")).font(.headline)
            Picker(L10n.t("When?"), selection: $relative) {
                Text(L10n.t("Time")).tag(false)
                Text(L10n.t("Minutes ago")).tag(true)
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            if relative {
                NumberField(
                    label: L10n.t("Minutes ago"), text: $minutes, unit: "min",
                    step: { sign in
                        minutes = NumberField<Bool>.stepped(
                            minutes, by: sign * 5, in: 0...Double(TreatmentForm.maxAgoMinutes))
                    },
                    keep: TreatmentForm.filterMinutes, submit: { if let typed { finish(typed) } },
                    focus: $minutesFocus, focusValue: true)
                // presets fill the field (actions, not a selection: the field shows what is chosen); the compact lengths
                // of every row of lengths side by side ("5m" … "1h", #181), VoiceOver reading the full words
                HStack(spacing: 6) {
                    ForEach(TreatmentForm.agoPresets, id: \.self) { m in
                        Button(Durations.compact(m, .current)) { minutes = "\(m)" }
                            .accessibilityLabel(Durations.spoken(m))
                    }
                }
                .controlSize(.small)
            } else {
                DatePicker(L10n.t("Time"), selection: $date, displayedComponents: .hourAndMinute)
                    .datePickerStyle(.stepperField)
                    .labelsHidden()
            }
            DialogButtons(
                L10n.t("OK"), enabled: choice != nil, cancel: { finish(nil) }, confirm: { choice.map(finish) }
            ) {
                Button(L10n.t("Now")) { finish(.now) }
            }
        }
        .padding(14)
        .frame(width: 280)
        // closed by a click outside: a changed choice is kept, as OK would (Human Interface Guidelines, Popovers)
        .onDisappear { if !finished, opened != Shown(date, relative, minutes), let choice { done(choice) } }
        .onAppear {
            switch when {
            case .now: break
            case .at(let t): date = Date(timeIntervalSince1970: TimeInterval(t))
            case .ago(let m):
                relative = true
                minutes = "\(m)"
            }
            opened = Shown(date, relative, minutes)
        }
        .onChange(of: relative) { _, r in if r { minutesFocus = true } }
    }

    /// What the picker showed when it opened: closing it unchanged changes nothing.
    private struct Shown: Equatable {
        let date: Date, relative: Bool, minutes: String
        init(_ date: Date, _ relative: Bool, _ minutes: String) {
            self.date = date
            self.relative = relative
            self.minutes = minutes
        }
    }
}

/// The Treatments window: the last 7 days grouped by day, newest first, each entry with its kind's marker, time,
/// time since, the glucose then, its delivery only while it says something (Sending, Not sent with Retry, "On the
/// phone" for a few seconds), who logged it (tooltip), and for the entries this Mac wrote Edit… and Delete (on hover,
/// the context menu, VoiceOver's actions, a swipe) with a 10 s undo toast / ⌘Z. Arriving entries slide in.
public struct TreatmentsView: View {
    @Bindable var model: TreatmentsModel
    var add: () -> Void
    var now: () -> Date = Date.init
    /// The entry Edit… opened (the sheet over the window).
    @State private var editing: TreatmentsModel.Row?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(model: TreatmentsModel, add: @escaping () -> Void) {
        self.model = model
        self.add = add
    }

    public var body: some View {
        VStack(spacing: 0) {
            if TreatmentsModel.byDay(model.rows, pump: model.pump(), now: now()).isEmpty {
                ContentUnavailableView(
                    L10n.t("No treatments in the last 7 days"), systemImage: "syringe",
                    description: Text(L10n.t("Treatments logged on the phone or here show up in this list.")))
            } else {
                TimelineView(.periodic(from: .now, by: 60)) { context in
                    let pump = model.pump()
                    let days = TreatmentsModel.byDay(model.rows, pump: pump, now: context.date)
                    let ofPump = model.pumpEntries(pump)
                    List {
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
                                    .transition(.move(edge: .top).combined(with: .opacity))
                                }
                            }
                        }
                    }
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
            if model.undoAvailable, let u = model.undo {
                HStack {
                    Text(
                        u.kind == .deleted
                            ? L10n.t("Deleted \(Self.title(u.shown))") : L10n.t("Changed to \(Self.title(u.shown))"))
                    Spacer()
                    Button(L10n.t("Undo")) { Task { await model.undoLast() } }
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
        .sheet(item: $editing) { row in
            let sets = model.setTypes()
            EditTreatmentView(
                treatment: row.treatment,
                save: { amount, note, at, set in
                    editing = nil
                    Task { await model.edit(row, amount: amount, note: note, at: at, set: set) }
                },
                cancel: { editing = nil }, setTypes: sets.mine, ownDays: sets.ownDays)
        }
        .toolbar {
            Button(action: add) { Label(L10n.t("Add treatment"), systemImage: "plus") }
                .disabled(!model.canWrite)
                .help(
                    model.canWrite
                        ? L10n.t("Add treatment") : L10n.t("They haven't allowed this Mac to add treatments"))
        }
        .frame(minWidth: 460, minHeight: 380)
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
            row: row, now: now,
            loggedBy: elsewhere ?? Self.loggedBy(row.treatment, mine: model.isMine(row), wearer: model.wearer),
            elsewhere: elsewhere, elsewhereSymbol: pump != nil ? "lock" : "globe",
            fromPump: pump != nil, bolus: pump ?? nil,
            canChange: model.canChange(row) && pump == nil, shown: model.shown(row), glucose: model.glucoseThen(row),
            unit: model.unit(), arrows: model.arrows(),
            edit: { editing = row },
            delete: { Task { await model.delete(row) } },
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

    /// "4.5" (Spanish "4,5"), "12": `AmountText` in the windows' language.
    static func amount(_ a: Double) -> String { AmountText.of(a, locale: AppLanguage.current.locale) }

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
    static func title(_ t: Treatment, bolus: BolusText? = nil) -> String {
        let a = amount(t.a)
        switch t.k {
        case .rapid:
            guard let bolus else { return L10n.t("\(a)u rapid insulin") }
            if bolus.look == .extended { return bolusText(bolus) }
            return L10n.t("\(bolusText(bolus)) rapid insulin")
        case .long: return L10n.t("\(a)u long-acting insulin")
        case .carbs: return L10n.t("\(a)g carbs")
        case .note: return t.n
        case .site: return SetTypeLook.entry(t)
        }
    }
}
