// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// *Last 24 Hours*: the newest treatments, and *Undo* for a change just made.
struct RecentLog: View {
    let now: Date
    /// A block above has the *Undo* of the one-tap carbs.
    let undoneByABlock: Bool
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
                // the carbs of a low's block, once no block has their *Undo* any more
                UndoLine(change: undoneByABlock ? nil : model.oneTap, seconds: 10)
                UndoLine(change: model.change, seconds: 10)
            }
            .textCase(nil)
        }
    }
}

/// *Undo 2u rapid insulin, 20g carbs*, where the change happened. It goes by itself after `seconds`, never with
/// VoiceOver; nil = it stays.
struct UndoLine: View {
    let change: LogChange?
    let seconds: Double?
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityVoiceOverEnabled) private var hasVoiceOver
    @State private var problem: Problem?

    var body: some View {
        // the group stays when the line goes, so an *Undo* that failed can still say so
        Group {
            if let change {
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
                    guard let seconds, !hasVoiceOver else { return }
                    try? await Task.sleep(for: .seconds(seconds))
                    if !Task.isCancelled, problem == nil { model.forget(change) }
                }
            }
        }
        .problemAlert($problem)
    }
}

/// Shake and three fingers to the left undo the last change too. Once for home and every page it pushes: registered by
/// each page, one shake would undo twice.
struct ShakeToUndo: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.undoManager) private var undoManager
    @State private var problem: Problem?

    func body(content: Content) -> some View {
        content
            .onChange(of: model.lastChange, initial: true) { _, last in
                guard let undoManager else { return }
                undoManager.removeAllActions(withTarget: model)
                guard let last else { return }
                let problem = $problem
                undoManager.registerUndo(withTarget: model) { model in
                    Task { problem.wrappedValue = await model.undo(last) }
                }
                undoManager.setActionName(Words.undoName(last))
            }
            .problemAlert($problem)
    }
}
