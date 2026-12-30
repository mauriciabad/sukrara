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
        case .nightscout: NightscoutUploadView(source: model.source)
        case .tidepool: TidepoolUploadView(source: model.source)
        }
    }

    private func sawWhatWaits() {
        for note in model.uploadNotes { if case .waits = note.what { model.doors.sending.hidden.hide(note) } }
    }
}

#if DEBUG
    /// A page of an upload in one of its states, for its picture.
    struct UploadPicture: View {
        let place: UploadPlace
        let example: UploadExample
        let source: SourceFacts
        @Environment(AppModel.self) private var model

        var body: some View {
            NavigationStack {
                switch place {
                case .libreView: UploadPage(place: place)
                case .nightscout: NightscoutUploadView(source: source)
                case .tidepool: TidepoolUploadView(source: source)
                }
            }
            .onAppear { model.doors.sending.show(example) }
        }
    }
#endif
