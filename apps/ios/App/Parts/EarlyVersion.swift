// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// What must be known of this version, as long as it is in use. With a sensor, before it is scanned: a scan takes the
/// glucose, and with it the alerts, from the other phone, until that one follows this iPhone.
struct EarlyVersionSection: View {
    let readsSensor: Bool

    var body: some View {
        Section {
            Label {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Early version").font(.headline)
                    if readsSensor {
                        Text(
                            "Once this iPhone reads your sensor, your other phone can't ring for a low unless it follows you. Before the night, share with it, or scan the sensor with it again."
                        )
                    } else {
                        Text("It is new, and an alert can still fail. Keep your other alarm on too.")
                    }
                }
            } icon: {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
            }
            .accessibilityElement(children: .combine)
        }
    }
}
