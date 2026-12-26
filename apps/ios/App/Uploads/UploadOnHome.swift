// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Home's quiet word about an upload (`UploadNote`), under what rings: *Show* opens the place's page, *Hide* is for good.
struct UploadOnHome: View {
    let note: UploadNote
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        Block(title: Text(verbatim: Words.title(note)), line: Text(verbatim: Words.line(note, now: now))) {
            Image(systemName: "icloud.slash").foregroundStyle(.secondary)
        } buttons: {
            ButtonPair {
                Button {
                    withAnimation { model.doors.sending.hidden.hide(note) }
                } label: {
                    WideLabel(verbatim: String(localized: .sending("Hide")))
                }.blockButton()
                // a button, not a link: inside a row a link brings its own chevron and loses its shape
                Button {
                    model.doors.sending.opens = note.place
                } label: {
                    WideLabel("Show")
                }.blockButton()
            }
        }
    }
}
