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

    init(reason: LocalizedStringResource, fix: Fix? = nil) {
        self.reason = reason
        self.fix = fix
    }

    /// The log, or an entry of it, that this phone can't change; nil = it can.
    init?(_ lock: LogLock?) {
        guard let lock else { return nil }
        self.init(reason: "\(Words.lock(lock))")
    }

    /// A page or a source that a later version brings.
    static let notYet = Greyed(reason: "Not in this version yet")

    /// Greyed by the switch above it.
    static func bySwitch(_ on: Bool) -> Greyed? { unless(on, "Needs the switch above on") }
}

extension View {
    /// Dims it while `why` isn't nil. A tap then says why, in a popover with the way to the fix; VoiceOver says it as the
    /// hint and finds the fix right after it.
    func greyed(_ why: Greyed?) -> some View { modifier(GreyedModifier(why: why)) }

    /// For a row whose words iOS doesn't dim with it: plain text, an amount, a `Label`'s own.
    func greyedWhole(_ why: Greyed?) -> some View { opacity(why == nil ? 1 : 0.45).greyed(why) }

    /// A greyed row says what it needs under itself too, not dimmed.
    func greyedRow(_ why: Greyed, says needs: LocalizedStringResource) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            opacity(0.45)
            NeedsLine(needs: needs)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .greyed(why)
    }
}

/// A section's footer that says first why something above it is greyed: nobody has to tap to know.
struct GreyedFooter<Rest: View>: View {
    let why: Greyed?
    @ViewBuilder let rest: Rest

    init(_ why: Greyed?, @ViewBuilder rest: () -> Rest = { EmptyView() }) {
        (self.why, self.rest) = (why, rest())
    }

    var body: some View {
        if let why {
            VStack(alignment: .leading, spacing: 8) {
                Text(why.reason)
                rest
            }
        } else {
            rest
        }
    }
}

/// Under the row's own words, beside its picture (`PumpLabel`).
private struct NeedsLine: View {
    let needs: LocalizedStringResource
    @ScaledMetric(relativeTo: .body) private var picture: CGFloat = 36

    var body: some View {
        Text(needs).font(.subheadline).padding(.leading, picture + 14).accessibilityHidden(true)
    }
}

/// The items of a menu, greyed together under their reason: a menu has no room for a popover.
struct GreyedItems<Items: View>: View {
    let why: Greyed?
    @ViewBuilder let items: Items

    var body: some View {
        Section {
            items.disabled(why != nil)
        } header: {
            if let why { Text(why.reason) }
        }
    }
}

/// The **+** of home and of the log. While this phone can't add treatments it stays in its place, grey, and says why.
struct AddTreatmentButton: View {
    let why: Greyed?
    let add: () -> Void
    @State private var isSaying = false

    var body: some View {
        // not disabled: a toolbar has nothing over it that could take the tap for it
        Button("Add Treatment", systemImage: "plus") {
            if why == nil { add() } else { isSaying = true }
        }
        .buttonStyle(.glassProminent)
        .tint(why == nil ? Color.prominent : Color.tileGrey)
        .accessibilityHint(why.map { Text($0.reason) } ?? Text(verbatim: ""))
        .popover(isPresented: $isSaying) {
            if let why {
                GreyedReason(why: why) { isSaying = false }
                    .presentationCompactAdaptation(.popover)
            }
        }
    }
}

private struct GreyedModifier: ViewModifier {
    let why: Greyed?
    @State private var isSaying = false

    func body(content: Content) -> some View {
        content
            .disabled(why != nil)
            .accessibilityHint(why.map { Text($0.reason) } ?? Text(verbatim: ""))
            .overlay {
                if let why {
                    // a dimmed control takes no tap itself; for VoiceOver this is the way out, when there is one
                    Color.clear
                        .contentShape(.rect)
                        .onTapGesture { isSaying = true }
                        .accessibilityElement()
                        .accessibilityLabel(why.fix.map { Text($0.label) } ?? Text(verbatim: ""))
                        .accessibilityAddTraits(.isButton)
                        .accessibilityAction { why.fix?.open() }
                        .accessibilityHidden(why.fix == nil)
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
            // a popover asks for one line: without this a longer reason is cut
            Text(why.reason).font(.subheadline).fixedSize(horizontal: false, vertical: true)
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
        .frame(idealWidth: 280, maxWidth: 300)
    }
}
