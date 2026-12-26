// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Apple Watch: whether the watch has Sukrara, when something last came there, and what the app opens on. Without a watch
/// the choice stays to be seen, greyed.
struct AppleWatchView: View {
    @Environment(AppModel.self) private var model
    @State private var draft: LookDraft?

    var body: some View {
        let state = WatchPaired.shared.state
        // nothing is claimed before iOS has said
        let why = Greyed.unless(
            state?.isPaired != false, .watch("Needs an Apple Watch paired with this iPhone"))
        List {
            StateSection(state: state, why: why)
            if let draft { ChoiceSection(look: Bindable(draft).look, why: why) }
        }
        .navigationTitle(Text(.watch("Apple Watch")))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if draft == nil { draft = LookDraft(model) } }
        .problemAlert(
            Binding {
                draft?.problem
            } set: {
                draft?.problem = $0
            })
    }
}

private struct StateSection: View {
    let state: WatchState?
    let why: Greyed?

    var body: some View {
        Section {
            row(.watch("Watch"), state.map { $0.isPaired ? .watch("Paired") : .watch("None Paired") })
            row(
                .watch("Sukrara on It"),
                state.map { $0.hasSukrara ? .watch("Installed") : .watch("Not Installed") }
            )
            .greyedWhole(why)
            LabeledContent {
                if let got = state?.got {
                    // only the time: rows inside a timeline are one row to a List
                    EveryMinute { now in
                        Text(
                            verbatim: Freshness.timeText(got.timeIntervalSince1970, now: now.timeIntervalSince1970))
                    }
                } else if state != nil {
                    Text(.watch("Nothing Yet"))
                }
            } label: {
                Text(.watch("Last Update"))
            }
            .greyedWhole(why)
        } footer: {
            if let next { Text(next) }
        }
    }

    private func row(_ name: LocalizedStringResource, _ value: LocalizedStringResource?) -> some View {
        LabeledContent {
            if let value { Text(value) }
        } label: {
            Text(name)
        }
    }

    /// What to do; nil = all is well.
    private var next: LocalizedStringResource? {
        guard let state else { return nil }
        if !state.isPaired { return .watch("Pair one in the Watch app on this iPhone.") }
        if !state.hasSukrara {
            return .watch("In the Watch app on this iPhone, scroll down to Sukrara and tap Install.")
        }
        return state.got == nil ? .watch("Open Sukrara on your watch. It fills by itself.") : nil
    }
}

private struct ChoiceSection: View {
    @Binding var look: LookFacts
    let why: Greyed?
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var example: WidgetSnapshot?

    var body: some View {
        let nothing = Greyed.unless(!model.readings.isEmpty, "\(L10n.t("No readings yet"))")
        let isYours = PreviewChoice.shared.isYours && nothing == nil
        Section {
            ForEach(WatchOpensOn.allCases, id: \.self) { one in
                ChoiceRow(
                    title: String(localized: one.name), line: String(localized: one.line),
                    isChosen: (look.watchOpensOn ?? .overview) == one, greyed: why,
                    isWide: typeSize.isAccessibilitySize
                ) {
                    look.watchOpensOn = one
                } picture: {
                    EveryMinute { now in
                        if isYours, let own = WidgetSnapshot(model, look, at: now) {
                            WatchPicture(opensOn: one, card: own, data: own.data)
                        } else if let example {
                            WatchPicture(opensOn: one, card: example, data: example.data)
                        }
                    }
                }
            }
            ExampleOrYours(nothing: nothing).frame(maxWidth: .infinity)
        } header: {
            let isLarge = typeSize.isAccessibilitySize
            let layout =
                isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6)) : AnyLayout(HStackLayout())
            layout {
                Text(.watch("Opens On"))
                if !isLarge { Spacer() }
                if !isYours {
                    Text(.watch("Example data")).font(.caption.weight(.semibold)).foregroundStyle(.black)
                        .lineLimit(1).minimumScaleFactor(0.6)
                        .padding(.horizontal, 8).padding(.vertical, 2).background(.yellow, in: .capsule)
                }
            }
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                if let why { Text(why.reason) }
                Text(
                    .watch(
                        "With both, a turn of the crown brings your report and your treatments, and a tap on the graph opens it large."
                    ))
                if why == nil { Text(.watch("A watch that isn't near changes when it is again.")) }
            }
        }
        .onChange(of: look, initial: true) {
            example = ExampleCard.snapshot(
                pump: model.sendsIob, config: look.config, unit: look.unit, quiet: model.exampleQuiet)
        }
    }
}

/// The watch app's first page as the watch draws it, small, on the screen of a 45 mm watch.
private struct WatchPicture: View {
    let opensOn: WatchOpensOn
    let card: WidgetSnapshot
    let data: CardData
    @ScaledMetric(relativeTo: .body) private var asked: CGFloat = 104

    private static let screen = CGSize(width: 198, height: 242)

    var body: some View {
        let k = min(asked, 150) / Self.screen.width
        FirstCard(opensOn: opensOn, card: card, data: data)
            .padding(EdgeInsets(top: 42, leading: 11, bottom: 56, trailing: 11))
            .frame(width: Self.screen.width, height: Self.screen.height)
            .background { FirstGround(opensOn: opensOn, card: card, data: data) }
            .overlay(alignment: .topTrailing) {
                Text(verbatim: "10:09").font(.system(size: 17, weight: .medium)).foregroundStyle(.white)
                    .padding(.top, 14).padding(.trailing, 34)
            }
            .overlay(alignment: .bottom) {
                // the foot, the same under both
                HStack {
                    foot("bell.fill", Color(white: 0.2))
                    Spacer()
                    foot("plus", .tileTeal)
                }
                .padding(.horizontal, 14).padding(.bottom, 10)
            }
            .clipShape(.rect(cornerRadius: 46))
            .overlay { RoundedRectangle(cornerRadius: 46).strokeBorder(Color(white: 0.35), lineWidth: 3) }
            .environment(\.colorScheme, .dark)
            // the watch's own text size isn't the iPhone's
            .dynamicTypeSize(.large)
            .scaleEffect(k)
            .frame(width: Self.screen.width * k, height: Self.screen.height * k)
            .accessibilityHidden(true)
    }

    private func foot(_ symbol: String, _ ground: Color) -> some View {
        Image(systemName: symbol).font(.system(size: 18, weight: .semibold)).foregroundStyle(.white)
            .frame(width: 40, height: 40).background(ground, in: .circle)
    }
}
