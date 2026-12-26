// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The page of a place under Settings › Share with Apps, also opened from home's word about it.
struct UploadPage: View {
    let place: UploadPlace
    @Environment(AppModel.self) private var model

    var body: some View {
        switch place {
        // what waits is said once on home: whoever looked knows where it stays
        case .libreView: LibreViewUploadView().onAppear(perform: sawWhatWaits)
        case .nightscout, .tidepool: EmptyView()
        }
    }

    private func sawWhatWaits() {
        for note in model.uploadNotes { if case .waits = note.what { model.doors.sending.hidden.hide(note) } }
    }
}
