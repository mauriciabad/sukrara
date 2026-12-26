// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import WidgetKit

@main
struct SukraraWidgetBundle: WidgetBundle {
    var body: some Widget {
        GlucoseAndGraphWidget()
        GlucoseOnlyWidget()
        GraphOnlyWidget()
        GlucoseLiveActivity()
        ReadAloudControl()
        AddTreatmentControl()
        #if PENS_YES
            ReadPenControl()
        #endif
    }
}
