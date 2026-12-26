// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Home's quiet word about an upload (`UploadNote`), under what rings: *Show* opens the place's page, *Hide* is for good.
struct UploadOnHome: View {
    let now: Date
    let show: (UploadPlace) -> Void
    @Environment(AppModel.self) private var model
    @AppStorage("home.uploads.hidden")  // settings-ok: which word was read, never a choice
    private var hidden = UploadNote.Hidden()

    var body: some View {
        if let note = UploadNote.first(model.uploadNotes, hidden: hidden, isAlerting: !model.ringing.isEmpty) {
            Section {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 12) {
                        Image(systemName: "icloud.slash").font(.title3).foregroundStyle(.secondary)
                            .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: Words.title(note)).font(.headline).accessibilityAddTraits(.isHeader)
                            Text(verbatim: Words.line(note, now: now)).font(.subheadline).foregroundStyle(.secondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    ButtonPair {
                        Button {
                            withAnimation { hidden.hide(note) }
                        } label: {
                            WideLabel(verbatim: String(localized: "Hide", table: "Sending"))
                        }.blockButton()
                        Button {
                            // what waits is said once: whoever looked knows where it stays
                            if case .waits = note.what { hidden.hide(note) }
                            show(note.place)
                        } label: {
                            WideLabel("Show")
                        }.blockButton()
                    }
                }
                .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                .listRowBackground(Color.group)
            }
        }
    }
}
