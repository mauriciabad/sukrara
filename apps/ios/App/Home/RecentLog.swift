// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// *Last 24 Hours*: the newest treatments, and *Undo* for a change just made.
struct RecentLog: View {
    let now: Date
    @Binding var path: NavigationPath
    @Binding var job: TreatmentJob?
    @Environment(AppModel.self) private var model

    var body: some View {
        let since = Int64(now.timeIntervalSince1970) - 86_400
        let recent = model.treatments.filter { $0.t > since }
        Section {
            ForEach(recent) { entry in
                LogRow(entry: entry, now: now, showsAge: true, edit: { job = .edit(entry) })
                    .listRowBackground(Color.group)
            }
            if recent.isEmpty {
                Text("Nothing logged").foregroundStyle(.secondary).listRowBackground(Color.group)
            }
        } header: {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .firstTextBaseline) {
                    Text("Last 24 Hours")
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(Color.primary)
                        .accessibilityAddTraits(.isHeader)
                    Spacer()
                    Button("See All") { path.append(HomeRoute.log) }.font(.body)
                }
                UndoLine()
            }
            .textCase(nil)
        }
    }
}

/// *Undo 2u rapid insulin, 20g carbs*, where the change happened: 10 s, and no limit with VoiceOver.
struct UndoLine: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityVoiceOverEnabled) private var hasVoiceOver
    @State private var problem: Problem?

    var body: some View {
        // the group stays when the line goes, so an *Undo* that failed can still say so
        Group {
            if let change = model.change {
                Button {
                    Task { problem = await model.undo(change) }
                } label: {
                    Label {
                        Text(verbatim: Words.undo(change)).lineLimit(2)
                    } icon: {
                        Image(systemName: "arrow.uturn.backward")
                    }
                }
                .font(.subheadline)
                .buttonStyle(.borderless)
                .frame(minHeight: 44, alignment: .leading)
                .task(id: change.id) {
                    guard !hasVoiceOver else { return }
                    try? await Task.sleep(for: .seconds(10))
                    if !Task.isCancelled, problem == nil { model.forget(change) }
                }
            }
        }
        .problemAlert($problem)
        .modifier(ShakeToUndo(change: model.change))
    }
}

/// Shake and three fingers to the left undo the same change.
private struct ShakeToUndo: ViewModifier {
    let change: LogChange?
    @Environment(AppModel.self) private var model
    @Environment(\.undoManager) private var undoManager

    func body(content: Content) -> some View {
        content.onChange(of: change) { old, new in
            guard let undoManager else { return }
            if old != nil { undoManager.removeAllActions(withTarget: model) }
            guard let new else { return }
            undoManager.registerUndo(withTarget: model) { model in
                Task { _ = await model.undo(new) }
            }
            undoManager.setActionName(new.entries.map(Words.treatment).joined(separator: ", "))
        }
    }
}
