// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The page of a place under Settings › Share with Apps, also opened from home's word about it.
struct UploadPage: View {
    let place: UploadPlace

    var body: some View {
        switch place {
        case .libreView: LibreViewUploadView()
        case .nightscout, .tidepool: EmptyView()
        }
    }
}
