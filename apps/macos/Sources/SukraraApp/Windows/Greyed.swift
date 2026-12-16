// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Greyed means explained (docs/SETTINGS.md §2, #315; Android's `Greyed`): nothing is dimmed without its reason, because
// the way to dim a control takes the reason. `tools/check` keeps `.disabled` out of every other file.

/// Why a control can't be used now; nil = it can. `reason`: what it needs, short, no full stop ("Needs an insulin
/// pump"). `fix`: the way there, when it is in another pane.
struct Greyed {
    let reason: String
    var fix: Fix? = nil

    struct Fix {
        /// Starts with a verb ("Choose Pump…").
        let label: String
        let open: () -> Void
    }

    /// Greyed while not `usable`. Two reasons: `unless(a, …) ?? unless(b, …)`, the outer one first.
    static func unless(_ usable: Bool, _ reason: @autoclosure () -> String, fix: Fix? = nil) -> Greyed? {
        usable ? nil : Greyed(reason: reason(), fix: fix)
    }

    /// Greyed while something runs (its spinner or title says what).
    static func during(_ working: Bool) -> Greyed? {
        working ? Greyed(reason: L10n.t("One moment…")) : nil
    }

    /// Greyed by the switch above: what it turns off.
    static func bySwitch(_ on: Bool) -> Greyed? {
        on ? nil : Greyed(reason: L10n.t("Needs the switch above on"))
    }

    /// Greyed with the wearer's value in use (*Settings from*).
    static func theirs(_ readOnly: Bool) -> Greyed? {
        readOnly ? Greyed(reason: L10n.t("Comes from their phone")) : nil
    }
}

/// Where a greyed control's reason stands, besides its help tag and VoiceOver's hint.
enum GreyedReason {
    /// Nowhere else: the switch above, the section or the field says it. A click on the control says it.
    case onClick
    /// Under the control, at full contrast (one row greyed for a reason of its own). A click says it too.
    case under
    /// The place writes it itself and a popover would be in the way (the panel under the menu bar icon).
    case written
}

extension View {
    /// THE way to grey a control or a group of them, in place of `.disabled`: dimmed while `why` isn't nil, and it says
    /// why. VoiceOver: *dimmed*, then the reason as its hint; the pointer: the help tag, and a click shows a popover.
    func greyed(_ why: Greyed?, reason place: GreyedReason = .onClick) -> some View {
        modifier(GreyedModifier(why: why, place: place))
    }
}

extension View {
    /// `.greyed` for a row's own words: macOS dims a control's label under `.disabled`, never a plain text beside it.
    func greyedText(_ why: Greyed?) -> some View {
        opacity(why == nil ? 1 : 0.45).greyed(why)
    }
}

/// A section's one line for everything greyed in it (its first row, or its footer).
struct GreyedNote: View {
    let why: Greyed?

    var body: some View {
        if let why {
            Text(why.reason).font(.callout).foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct GreyedModifier: ViewModifier {
    let why: Greyed?
    let place: GreyedReason
    @State private var saying = false

    func body(content: Content) -> some View {
        if place == .under {
            VStack(alignment: .leading, spacing: 4) {
                control(content)
                // VoiceOver has it as the control's hint
                GreyedNote(why: why).accessibilityHidden(true)
            }
        } else {
            control(content)
        }
    }

    private func control(_ content: Content) -> some View {
        content
            .disabled(why != nil)
            .accessibilityHint(why?.reason ?? "")
            .overlay {
                // a dimmed control takes no click, and its own help tag says what it does when it works
                if let why {
                    Color.clear
                        .contentShape(Rectangle())
                        .onTapGesture { if place != .written { saying = true } }
                        .help(why.reason)
                        .accessibilityHidden(true)
                        .popover(isPresented: $saying, arrowEdge: .bottom) { Saying(why: why) { saying = false } }
                }
            }
            .onChange(of: why == nil) { saying = false }
    }

    /// The popover: the reason, and the button that goes where it is fixed.
    private struct Saying: View {
        let why: Greyed
        let done: () -> Void

        var body: some View {
            VStack(alignment: .leading, spacing: 8) {
                Text(why.reason)
                    .frame(maxWidth: 260, alignment: .leading)
                    .fixedSize(horizontal: false, vertical: true)
                if let fix = why.fix {
                    Button(fix.label) {
                        done()
                        fix.open()
                    }
                }
            }
            .padding(12)
        }
    }
}
