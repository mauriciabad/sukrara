// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// What must be known before a sensor is scanned with this version, and as long as it is in use: a scan takes the glucose, and
/// with it the alerts, from the other phone.
struct EarlyVersionSection: View {
    var body: some View {
        Section {
            Label {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Early version").font(.headline)
                    Text(
                        "Once this iPhone reads your sensor, your other phone gets no glucose from it and can't ring for a low. Before the night, scan the sensor with your other phone again."
                    )
                }
            } icon: {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
            }
            .accessibilityElement(children: .combine)
        }
    }
}
