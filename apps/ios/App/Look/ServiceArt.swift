// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit

/// The apps and services on the map of how the glucose arrives (`FlowLine`); the Mac's app has its own. Their logos are the
/// Mac's files (`ServiceIcons`).
enum AppService: String {
    case juggluco, nightscout, dexcom, sukrara
    case libreLinkUp = "librelinkup"
    case careLink = "carelink"
    case miniMed = "minimed"
    case libreApp = "libreapp"
    case easyPatch = "easypatch"
    case easyView = "easyview"
}

/// A service's logo as iOS draws an app's: a rounded square. The map's words name it.
struct ServiceArt: View {
    let service: AppService
    let side: CGFloat

    var body: some View {
        Group {
            if service == .sukrara {
                Image("sukrara").resizable().scaledToFit().padding(side * 0.15)
                    .foregroundStyle(.white)
                    .frame(width: side, height: side)
                    .background(Color.tileTeal)
            } else {
                Image(uiImage: UIImage(named: service.rawValue) ?? UIImage()).resizable().scaledToFit()
            }
        }
        .frame(width: side, height: side)
        .clipShape(.rect(cornerRadius: side * 0.26, style: .continuous))
        .accessibilityHidden(true)
    }
}
