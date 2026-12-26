// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The apps and services on the map of how the glucose arrives (`FlowLine`); the Mac's app has its own.
enum AppService: String {
    case juggluco, nightscout, dexcom, tidepool, sukrara
    case libreView = "libreview"
    case libreLinkUp = "librelinkup"
    case careLink = "carelink"
    case miniMed = "minimed"
    case libreApp = "libreapp"
    case easyPatch = "easypatch"
    case easyView = "easyview"

    /// Its first letter on its colour, as in `ServiceLogo`: a logo is its maker's (docs/20-publishing.md "iPhone: the App Store").
    fileprivate var letter: (text: String, colour: Color)? {
        switch self {
        case .sukrara: nil
        case .libreLinkUp, .libreApp, .libreView: ("L", .tileOrange)
        case .dexcom: ("D", .tileGreen)
        case .careLink: ("C", .tileBlue)
        case .miniMed: ("M", .tileBlue)
        case .nightscout: ("N", .tileGrey)
        case .juggluco: ("J", .tilePurple)
        case .tidepool: ("T", .tilePurple)
        case .easyPatch, .easyView: ("E", .tileRust)
        }
    }
}

/// A service's tile on the map: Sukrara's own mark, or the letter of someone else's. The map's words name it.
struct ServiceArt: View {
    let service: AppService
    let side: CGFloat

    var body: some View {
        Group {
            if let letter = service.letter {
                Text(verbatim: letter.text).font(.system(size: side * 0.56, weight: .bold, design: .rounded))
            } else {
                Image("sukrara").resizable().scaledToFit().padding(side * 0.15)
            }
        }
        .foregroundStyle(.white)
        .frame(width: side, height: side)
        .background(service.letter?.colour ?? .tileTeal, in: .rect(cornerRadius: side * 0.26, style: .continuous))
        .accessibilityHidden(true)
    }
}
