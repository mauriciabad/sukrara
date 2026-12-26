// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import UIKit

/// Settings › Infusion Set: the one worn and its days, a change logged or corrected, *My Infusion Sets*, and the reminders.
struct SetView: View {
    @Environment(AppModel.self) private var model
    @State private var change: SetChange?
    @State private var problem: Problem?

    /// What the sheet is about: a new change, or the one it corrects.
    struct SetChange: Identifiable {
        var entry: Treatment?
        var id: String { entry?.id ?? "new" }
    }

    var body: some View {
        EveryMinute { now in
            List {
                if let care = model.pumpCare {
                    worn(care, now)
                    if let at = care.refill { Section { RefillQuestion(care: care, at: at) } }
                    mine(care)
                    RemindersSection(care: care, now: now)
                }
            }
        }
        .undoBar(model.change, seconds: nil)
        .navigationTitle(Text(.pump("Infusion Set")))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $change) { SetChangeSheet(entry: $0.entry) }
        .problemAlert($problem)
    }

    @ViewBuilder private func worn(_ care: PumpCare, _ now: Date) -> some View {
        Section {
            if let set = care.worn {
                let left = care.left(set)
                HStack(spacing: 14) {
                    SetPicture(id: set.type, mine: care.sets, side: 52)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: SetTypeLook.name(set.type, mine: care.sets)).font(.headline)
                        if let left {
                            Text(verbatim: SetWords.sentence(SetWords.left(left)))
                                .foregroundStyle(left < 0 ? Color.low : left == 0 ? Color.caution : .primary)
                        }
                        if let life = set.lifeDays, let left {
                            let day = PumpText.day(care.due(set.start, days: life))
                            Text(left < 0 ? .pump("It was due on \(day)") : .pump("Change it on \(day)"))
                                .font(.subheadline).foregroundStyle(.secondary)
                        } else {
                            Text(.pump("Add your set below, and Sukrara counts its days."))
                                .font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                }
                .accessibilityElement(children: .combine)
            } else {
                Text(.pump("No set change logged yet")).foregroundStyle(.secondary)
            }
            Button {
                change = SetChange()
            } label: {
                Text(.pump("Log Change…"))
            }
            .greyed(care.noPump ?? Greyed(model.logLock))
            if let set = care.worn {
                if let last = care.last {
                    Button {
                        change = SetChange(entry: last)
                    } label: {
                        LabeledContent {
                            Text(verbatim: PumpText.when(last.t, now: now))
                        } label: {
                            Text(.pump("Last Change")).foregroundStyle(Color.primary)
                        }
                    }
                    .greyed(Greyed(model.lock(last)))
                } else {
                    LabeledContent {
                        Text(verbatim: PumpText.when(set.start, now: now))
                    } label: {
                        Text(.pump("Last Change"))
                        Text(.pump("From the pump"))
                    }
                }
            }
        }
    }

    @ViewBuilder private func mine(_ care: PumpCare) -> some View {
        let why = care.noPump ?? .unless(!care.now.isTheirs && !care.now.isLinked, .pump("These come from their phone"))
        Section {
            ForEach(care.sets) { set in
                NavigationLink {
                    MySetPage(id: set.id)
                } label: {
                    SetRow(set: set, mine: care.sets, isWorn: set.id == care.worn?.type)
                }
            }
            .onDelete { gone in
                let ids = gone.map { care.sets[$0].id }
                Task {
                    for id in ids { problem = model.settingProblem(await care.remove(id)) }
                }
            }
            NavigationLink {
                AddSetPage()
            } label: {
                Label {
                    Text(.pump("Add Infusion Set"))
                } icon: {
                    Image(systemName: "plus")
                }
            }
            .greyed(why)
        } header: {
            Text(.pump("My Infusion Sets"))
        } footer: {
            if care.sets.isEmpty {
                Text(.pump("With the set you use, Sukrara counts its days on the card and reminds you to change it."))
            }
        }
    }

    /// "Extended · 5 days left"; nil = no change known.
    static func summary(_ care: PumpCare) -> String? {
        guard let worn = care.worn else { return nil }
        let left = care.left(worn).map(SetWords.left)
        guard worn.type != nil else { return left.map(SetWords.sentence) }
        return [SetTypeLook.name(worn.type, mine: care.sets), left].compactMap(\.self).joined(separator: " · ")
    }
}

/// A set's drawing (App/Pump/SetLooks.xcassets, the Mac's); one nobody can name: the set's icon.
struct SetPicture: View {
    let id: String?
    let mine: [MySet]
    var side: CGFloat = 36

    var body: some View {
        Group {
            if let look = PumpSets.set(id)?.look ?? mine.first(where: { $0.id == id })?.look {
                Image("set-" + look).resizable().scaledToFit()
            } else {
                Image("dia-set").resizable().scaledToFit().padding(side * 0.15).foregroundStyle(.secondary)
            }
        }
        .frame(width: side, height: side)
        .accessibilityHidden(true)
    }
}

private struct SetRow: View {
    let set: MySet
    let mine: [MySet]
    let isWorn: Bool

    var body: some View {
        HStack(spacing: 12) {
            SetPicture(id: set.id, mine: mine)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: SetTypeLook.name(set.id, mine: mine))
                Text(verbatim: SetTypeLook.days(set.days)).font(.subheadline).foregroundStyle(.secondary)
            }
            Spacer()
            if isWorn { Text(.pump("In Use")).foregroundStyle(.secondary) }
        }
        .accessibilityElement(children: .combine)
    }
}

/// One of their sets: how long it lasts them, what it is, and the way off the list.
private struct MySetPage: View {
    let id: String
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var problem: Problem?

    var body: some View {
        List {
            if let care = model.pumpCare, let set = care.sets.first(where: { $0.id == id }) {
                Section {
                    SetPicture(id: id, mine: care.sets, side: 140).frame(maxWidth: .infinity)
                }
                .listRowBackground(Color.clear)
                Section {
                    Stepper(
                        value: Binding {
                            set.days
                        } set: { days in
                            var new = set
                            new.days = days
                            Task { problem = model.settingProblem(await care.put(new)) }
                        }, in: Int(SettingsSpec.setDays.min)...Int(SettingsSpec.setDays.max)
                    ) {
                        LabeledContent {
                            Text(verbatim: SetTypeLook.days(set.days))
                        } label: {
                            Text(.pump("Days It Lasts"))
                        }
                    }
                } footer: {
                    if let maker = PumpSets.set(id), maker.days != set.days {
                        Text(.pump("Its maker says \(SetTypeLook.days(maker.days))."))
                    }
                }
                if let known = PumpSets.set(id) {
                    Section {
                        LabeledContent {
                            Text(verbatim: SetWords.type(known.kind))
                        } label: {
                            Text(.pump("Type"))
                        }
                        LabeledContent {
                            Text(verbatim: SetWords.pumps(known.pumps))
                        } label: {
                            Text(.pump("Pumps"))
                        }
                    }
                }
                Section {
                    Button(role: .destructive) {
                        Task {
                            problem = model.settingProblem(await care.remove(id))
                            if problem == nil { dismiss() }
                        }
                    } label: {
                        Text(.pump("Remove from My Sets"))
                    }
                } footer: {
                    Text(.pump("The changes you logged with it stay."))
                }
            }
        }
        .navigationTitle(Text(verbatim: SetTypeLook.name(id, mine: model.pumpCare?.sets ?? [])))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
    }
}

/// *Add Infusion Set*: the ones for this pump first, then every brand's, all in one list to search; a tap adds one, another takes
/// it out.
struct AddSetPage: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""
    @State private var isMakingOne = false
    @State private var problem: Problem?

    var body: some View {
        List {
            if let care = model.pumpCare {
                if search.isEmpty {
                    let own = PumpSets.forPump(model: care.model)
                    if !own.isEmpty {
                        let pump = PumpPaneText.name(care.model, whose: nil)
                        Section {
                            rows(own, care)
                        } header: {
                            Text(.pump("For Your \(pump)"))
                        }
                    }
                    Section {
                        Button {
                            isMakingOne = true
                        } label: {
                            Text(.pump("Custom Set…"))
                        }
                    } footer: {
                        Text(.pump("For one that isn’t in the list."))
                    }
                    ForEach(PumpSets.brands(model: care.model), id: \.brand) { brand in
                        Section {
                            rows(brand.sets, care)
                        } header: {
                            Text(verbatim: brand.brand)
                        }
                    }
                } else {
                    rows(PumpSets.search(search), care)
                }
            }
        }
        .overlay {
            if !search.isEmpty, PumpSets.search(search).isEmpty { ContentUnavailableView.search(text: search) }
        }
        .searchable(text: $search)
        .navigationTitle(Text(.pump("Add Infusion Set")))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $isMakingOne) { CustomSetSheet() }
        .problemAlert($problem)
    }

    private func rows(_ sets: [CatalogSet], _ care: PumpCare) -> some View {
        ForEach(sets) { set in
            let isMine = care.sets.contains { $0.id == set.id }
            Button {
                Task {
                    problem = model.settingProblem(
                        isMine ? await care.remove(set.id) : await care.put(MySet(id: set.id, days: set.days)))
                }
            } label: {
                HStack(spacing: 12) {
                    SetPicture(id: set.id, mine: [])
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: set.name).foregroundStyle(Color.primary)
                        Text(verbatim: "\(SetWords.kind(set.kind)) · \(SetTypeLook.days(set.days))")
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                    Spacer()
                    Image(systemName: isMine ? "checkmark.circle.fill" : "plus.circle").imageScale(.large)
                }
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(isMine ? .isSelected : [])
        }
    }
}

/// A set that isn't in the catalogue: its name, its days and a drawing.
private struct CustomSetSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var days = Int(SettingsSpec.setDays.default)
    @State private var look = SetCatalog.customLooks[0]
    @State private var problem: Problem?

    var body: some View {
        let typed = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(SetConfig.nameMax))
        NavigationStack {
            Form {
                Section {
                    TextField(text: $name) { Text(.pump("Name")) }
                    Stepper(value: $days, in: Int(SettingsSpec.setDays.min)...Int(SettingsSpec.setDays.max)) {
                        LabeledContent {
                            Text(verbatim: SetTypeLook.days(days))
                        } label: {
                            Text(.pump("Days It Lasts"))
                        }
                    }
                } footer: {
                    if typed.isEmpty { Text(.pump("Type a name to save it. It never leaves this iPhone.")) }
                }
                Section {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 72))], spacing: 12) {
                        ForEach(SetCatalog.customLooks, id: \.self) { one in
                            Button {
                                look = one
                            } label: {
                                Image("set-" + one).resizable().scaledToFit().padding(6)
                                    .frame(width: 72, height: 72)
                                    .overlay {
                                        RoundedRectangle(cornerRadius: 14)
                                            .stroke(one == look ? Color.accentColor : .clear, lineWidth: 3)
                                    }
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Text(verbatim: SetWords.look(one)))
                            .accessibilityAddTraits(one == look ? .isSelected : [])
                        }
                    }
                } header: {
                    Text(.pump("Drawing"))
                }
            }
            .navigationTitle(Text(.pump("Custom Set")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        let new = MySet(id: PumpSets.newCustomId(), days: days, name: typed, look: look)
                        Task {
                            guard let care = model.pumpCare else { return }
                            problem = model.settingProblem(await care.put(new))
                            if problem == nil { dismiss() }
                        }
                    }
                    .greyed(.unless(!typed.isEmpty, .pump("Type a name")))
                }
            }
        }
        .problemAlert($problem)
        .takesFiles()
    }
}

/// *Log Set Change*, or one logged before to correct: when it went in, which set, and when the next one is due.
struct SetChangeSheet: View {
    let entry: Treatment?
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    /// nil = now, as of the tap on the check mark.
    @State private var at: Date?
    @State private var type: String?
    @State private var problem: Problem?

    init(entry: Treatment? = nil) {
        self.entry = entry
        at = entry.map { Date(timeIntervalSince1970: TimeInterval($0.t)) }
        type = entry?.st
    }

    var body: some View {
        NavigationStack {
            Form {
                if let care = model.pumpCare {
                    let set = type ?? (entry == nil ? care.choice.next : nil)
                    // the same set keeps the days it was logged with
                    let days = set == entry?.st ? entry?.sd ?? care.choice.days(set) : care.choice.days(set)
                    Section {
                        DatePicker(
                            selection: Binding {
                                at ?? .now
                            } set: {
                                at = $0
                            }, in: ...Date.now
                        ) {
                            Text(.pump("When"))
                        }
                        if at != nil, entry == nil {
                            Button {
                                at = nil
                            } label: {
                                Text(.pump("Now"))
                            }
                        }
                    } footer: {
                        if let days {
                            let start = Int64((at ?? .now).timeIntervalSince1970)
                            Text(.pump("Next change: \(PumpText.day(care.due(start, days: days)))"))
                        }
                    }
                    Section {
                        ForEach(care.choice.sets) { one in
                            Button {
                                type = one.id
                            } label: {
                                HStack(spacing: 12) {
                                    SetPicture(id: one.id, mine: care.sets)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(verbatim: SetTypeLook.name(one.id, mine: care.sets))
                                            .foregroundStyle(Color.primary)
                                        Text(verbatim: SetTypeLook.days(one.days))
                                            .font(.subheadline).foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    if one.id == set { Image(systemName: "checkmark").fontWeight(.semibold) }
                                }
                            }
                            .accessibilityElement(children: .combine)
                            .accessibilityAddTraits(one.id == set ? .isSelected : [])
                        }
                        if !care.now.isTheirs, !care.now.isLinked {
                            NavigationLink {
                                AddSetPage()
                            } label: {
                                Text(.pump("Add Infusion Set"))
                            }
                        }
                    } header: {
                        Text(.pump("Set"))
                    } footer: {
                        if care.choice.sets.isEmpty {
                            Text(.pump("Without a set Sukrara can’t say when the next change is due."))
                        }
                    }
                    if let entry {
                        Section {
                            Button(role: .destructive) {
                                Task {
                                    problem = await model.delete(entry)
                                    if problem == nil { dismiss() }
                                }
                            } label: {
                                Text(.pump("Delete Set Change"))
                            }
                        }
                    }
                }
            }
            .navigationTitle(Text(entry == nil ? .pump("Log Set Change") : .pump("Edit Set Change")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(role: .confirm, action: save) }
            }
        }
        .sensoryFeedback(.selection, trigger: type)
        .problemAlert($problem)
        .takesFiles()
    }

    private func save() {
        guard let care = model.pumpCare else { return }
        let set = type ?? (entry == nil ? care.choice.next : nil)
        let days = set == entry?.st ? entry?.sd ?? care.choice.days(set) : care.choice.days(set)
        var new = care.change(at: at.map { Int64($0.timeIntervalSince1970) }, set: set, days: days)
        if var same = entry {
            (same.t, same.st, same.sd) = (new.t, set, days)
            new = same
        }
        Task {
            problem = await model.log(set: new, instead: entry)
            if problem == nil { dismiss() }
        }
    }
}

/// The form of an entry: a set change has one of its own.
struct TreatmentEditor: View {
    let job: TreatmentJob

    var body: some View {
        if case .edit(let entry) = job, entry.k == .site {
            SetChangeSheet(entry: entry)
        } else {
            AmountsEditor(job: job)
        }
    }
}

/// When this iPhone reminds of the next change.
private struct RemindersSection: View {
    let care: PumpCare
    let now: Date
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var editing: Edited?
    @State private var problem: Problem?

    private struct Edited: Identifiable {
        /// nil = a new one.
        var before: SetReminders.Reminder?
        var id: String { before.map { "\($0)" } ?? "new" }
    }

    /// Why nothing reminds here; nil = it can.
    private var why: Greyed? {
        care.noPump ?? .unless(care.isWearers, .pump("The phone that reads the sensor reminds"))
            ?? (care.canRemind ? nil : .notYet)
            ?? .unless(care.worn?.lifeDays != nil || !care.sets.isEmpty, .pump("Needs an infusion set"))
            ?? .unless(
                model.phone.notifications != .denied, .pump("Needs notifications allowed for Sukrara"),
                fix: .init(label: .pump("Open Settings")) {
                    if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                })
    }

    var body: some View {
        let kept = care.kept.reminders
        let rows = why ?? .bySwitch(kept.on)
        Section {
            Toggle(
                isOn: Binding {
                    kept.on
                } set: { on in
                    set { $0.on = on }
                }
            ) {
                Text(.pump("Remind Me to Change It"))
                if kept.on, why == nil,
                    let next = care.memory.planned.first(where: {
                        $0 > Int64(now.timeIntervalSince1970)
                    })
                {
                    Text(.pump("Next: \(PumpText.when(next, now: now))"))
                }
            }
            .greyed(why)
            ForEach(kept.reminders, id: \.self) { reminder in
                Button {
                    editing = Edited(before: reminder)
                } label: {
                    LabeledContent {
                        Text(verbatim: SensorEndView.time(reminder.minute))
                    } label: {
                        Text(Self.day(reminder.days)).foregroundStyle(Color.primary)
                    }
                }
                .greyed(rows)
            }
            .onDelete { gone in
                set { $0.set(kept.reminders.enumerated().filter { !gone.contains($0.offset) }.map(\.element)) }
            }
            Button {
                editing = Edited()
            } label: {
                Label {
                    Text(.pump("Add Reminder"))
                } icon: {
                    Image(systemName: "plus")
                }
            }
            .greyed(
                rows
                    ?? .unless(
                        kept.reminders.count < SetReminders.most, .pump("\(SetReminders.most) reminders at most")))
            Toggle(
                isOn: Binding {
                    kept.daily
                } set: { on in
                    set { $0.daily = on }
                }
            ) {
                Text(.pump("Every Day Until It’s Changed"))
            }
            .greyed(rows)
        } header: {
            Text(.pump("Reminders"))
        } footer: {
            Text(.pump("“Every day” begins the day after the change is due, at the last reminder’s time."))
        }
        .sheet(item: $editing) { edited in
            SetReminderEditor(before: edited.before, others: kept.reminders.filter { $0 != edited.before }) { new in
                set { $0.set(kept.reminders.filter { $0 != edited.before } + [new].compactMap(\.self)) }
            }
        }
        .problemAlert($problem)
    }

    private func set(_ change: (inout SetReminders) -> Void) {
        var new = care.kept.reminders
        change(&new)
        Task { problem = model.settingProblem(await care.set(reminders: new)) }
    }

    static func day(_ days: Int) -> LocalizedStringResource {
        days == 0 ? .pump("On the due day") : days == 1 ? .pump("1 day before") : .pump("\(days) days before")
    }

    /// One reminder: a day and its time.
    private struct SetReminderEditor: View {
        let before: SetReminders.Reminder?
        let others: [SetReminders.Reminder]
        /// nil = it goes.
        let keep: (SetReminders.Reminder?) -> Void
        @Environment(\.dismiss) private var dismiss
        @State private var days: Int
        @State private var time: Date

        init(
            before: SetReminders.Reminder?, others: [SetReminders.Reminder],
            keep: @escaping (SetReminders.Reminder?) -> Void
        ) {
            (self.before, self.others, self.keep) = (before, others, keep)
            let minute = before?.minute ?? SetReminders.Reminder.evening
            days = before?.days ?? 1
            time = Calendar.current.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: .now) ?? .now
        }

        private var reminder: SetReminders.Reminder {
            let at = Calendar.current.dateComponents([.hour, .minute], from: time)
            return .init(days: days, minute: (at.hour ?? 0) * 60 + (at.minute ?? 0))
        }

        var body: some View {
            NavigationStack {
                Form {
                    Section {
                        Stepper(value: $days, in: 0...Int(SettingsSpec.reminderDays.max)) {
                            Text(RemindersSection.day(days))
                        }
                        DatePicker(selection: $time, displayedComponents: .hourAndMinute) { Text(.pump("Time")) }
                    } footer: {
                        if others.contains(reminder) { Text(.pump("You have this reminder already.")) }
                    }
                    if before != nil {
                        Section {
                            Button(role: .destructive) {
                                keep(nil)
                                dismiss()
                            } label: {
                                Text(.pump("Delete Reminder"))
                            }
                        }
                    }
                }
                .navigationTitle(Text(.pump("Reminder")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(role: .confirm) {
                            keep(reminder)
                            dismiss()
                        }
                        .greyed(.unless(!others.contains(reminder), .pump("You have this reminder already.")))
                    }
                }
            }
            .presentationDetents([.medium, .large])
            .takesFiles()
        }
    }
}
