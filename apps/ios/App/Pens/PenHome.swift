// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Home's card for what a pen still asks: the oldest question, and how many more there are.
struct PenQuestionCard: View {
    let question: PenQuestion
    let more: Int
    let now: Date
    @State private var isOpen = false

    var body: some View {
        Block(title: Text(PenWords.title(question)), line: Text(verbatim: line)) {
            Image("dia-pen").renderingMode(.template).foregroundStyle(.tint)
        } buttons: {
            Button {
                isOpen = true
            } label: {
                Text(.pens("Answer")).fontWeight(.semibold).frame(maxWidth: .infinity)
            }
            .blockButton(.accentColor)
        }
        .sheet(isPresented: $isOpen) {
            NavigationStack {
                PenQuestionPage(question: question)
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button(role: .close) { isOpen = false } } }
            }
        }
    }

    private var line: String {
        PenWords.question(question, now: now)
            + (more > 0 ? "\n" + String(localized: .pens("\(more) more to answer")) : "")
    }
}

/// *Read Insulin Pen* under home's log, for who has one: an iPhone doesn't notice a pen by itself.
struct ReadPenCard: View {
    let last: Int64
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ReadPenButton(isOn: Bindable(model.doors.pens).asksToRead)
            Text(.pens("Last read: \(PenWords.when(last, now: now))")).font(.subheadline).foregroundStyle(.secondary)
        }
    }
}
