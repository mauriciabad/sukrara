// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if PENS_YES
    import AppIntents
    import SwiftUI
    import WidgetKit

    /// *Read Insulin Pen* for Control Center, the Lock Screen and the Action button: an iPhone doesn't notice a pen by itself.
    struct ReadPenControl: ControlWidget {
        var body: some ControlWidgetConfiguration {
            StaticControlConfiguration(kind: "app.mauri.sukrara.control.pen") {
                ControlWidgetButton(action: OpenPenIntent()) {
                    Label {
                        Text("Read Insulin Pen", tableName: "PenControl")
                    } icon: {
                        Image(systemName: "syringe.fill")
                    }
                }
            }
            .displayName(LocalizedStringResource("Read Insulin Pen", table: "PenControl"))
            .description(LocalizedStringResource("Opens Sukrara and scans your NovoPen.", table: "PenControl"))
        }
    }
#endif
