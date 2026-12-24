// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Why a control can't be used now; nil = it can. Greyed means explained (docs/SETTINGS.md §2), as in the Mac's app: the
/// way to dim something takes the reason, so there is no bare `.disabled` anywhere else.
struct Greyed {
    /// What it needs, short, no full stop: "Needs an insulin pump".
    let reason: LocalizedStringResource
    var fix: Fix?

    struct Fix {
        let label: LocalizedStringResource
        let open: () -> Void
    }

    static func unless(_ usable: Bool, _ reason: LocalizedStringResource, fix: Fix? = nil) -> Greyed? {
        usable ? nil : Greyed(reason: reason, fix: fix)
    }

    /// Greyed by the switch above it.
    static func bySwitch(_ on: Bool) -> Greyed? { unless(on, "Needs the switch above on") }
}

extension View {
    /// Dims it while `why` isn't nil. A tap then says why, in a popover with the way to the fix; VoiceOver says it as the
    /// hint.
    func greyed(_ why: Greyed?) -> some View { modifier(GreyedModifier(why: why)) }
}

private struct GreyedModifier: ViewModifier {
    let why: Greyed?
    @State private var isSaying = false

    func body(content: Content) -> some View {
        content
            .disabled(why != nil)
            .accessibilityHint(why.map { Text($0.reason) } ?? Text(verbatim: ""))
            .overlay {
                if why != nil {
                    // a dimmed control takes no tap itself
                    Color.clear
                        .contentShape(.rect)
                        .onTapGesture { isSaying = true }
                        .accessibilityHidden(true)
                }
            }
            .popover(isPresented: $isSaying) {
                if let why {
                    GreyedReason(why: why) { isSaying = false }
                        .presentationCompactAdaptation(.popover)
                }
            }
            .onChange(of: why == nil) { isSaying = false }
    }
}

private struct GreyedReason: View {
    let why: Greyed
    let close: () -> Void

    var body: some View {
        VStack(spacing: 12) {
            Text(why.reason).font(.subheadline)
            if let fix = why.fix {
                Button {
                    close()
                    fix.open()
                } label: {
                    Text(fix.label).fontWeight(.semibold).frame(maxWidth: .infinity)
                }
                .blockButton(.accentColor)
            }
        }
        .padding()
        .frame(maxWidth: 300)
    }
}
