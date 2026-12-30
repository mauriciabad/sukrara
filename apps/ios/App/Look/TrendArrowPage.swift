// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Readings › Trend Arrow: where the trend comes from, and how its arrow looks.
struct TrendArrowPage: View {
    @Environment(AppModel.self) private var model
    @State private var draft: LookDraft?

    var body: some View {
        let look = draft?.look ?? model.look
        let config = look.config
        let isPump = config.pumpArrows
        let isSame = config.trendSame.isOn(pump: isPump)
        let sample = sample(config, look.unit)
        let under = model.theirs ?? .unless(!isSame, "\(TrendWords.sameReason(pump: isPump))")
        List {
            Section {
                VStack(spacing: 12) {
                    TrendPreview(sample: sample, unit: look.unit, arrows: config.drawnArrows)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                    ExampleOrYours(nothing: nothing)
                }
                .padding(.vertical, 4)
            }
            Section {
                Toggle(isOn: same(isPump)) {
                    Text(verbatim: TrendWords.sameTitle(pump: isPump))
                    Text(
                        verbatim: TrendWords.sameLine(
                            pump: isPump, name: model.pumpName, source: sourceKind, on: isSame))
                }
                .greyed(model.theirs)
            } footer: {
                if let theirs = model.theirs { Text(theirs.reason) }
            }
            Section {
                ForEach(ArrowStyle.allCases, id: \.self) { arrows in
                    ChoiceRow(
                        title: TrendWords.name(arrows), line: TrendWords.line(arrows),
                        isRecommended: arrows == .standard, isChosen: arrows == config.drawnArrows,
                        greyed: under
                    ) {
                        draft?.look.config.arrows = arrows
                    } picture: {
                        // the moment the preview shows, in each look
                        TrendMark(
                            look: TrendPreview.look(sample.reading, unit: look.unit), arrows: arrows, size: 28
                        )
                        .frame(width: 40, height: 40)
                        .accessibilityHidden(true)
                    }
                }
            } header: {
                Text(verbatim: L10n.t("How the arrow looks"))
            }
            Section {
                ForEach(TrendSetting.own, id: \.self) { trend in
                    ChoiceRow(
                        title: TrendWords.name(trend, pump: isPump), line: TrendWords.line(trend, pump: isPump),
                        isRecommended: trend == .ownStandard, isChosen: trend == config.usedTrend.setting,
                        greyed: under
                    ) { draft?.look.config.trend = trend }
                }
            } header: {
                Text(verbatim: L10n.t("How the trend is calculated"))
            } footer: {
                Text(
                    verbatim: L10n.t(
                        "The alerts Falling fast and Rising fast, and the spoken trend, use the same calculation."
                    ))
            }
        }
        .navigationTitle(Text(verbatim: L10n.t("Trend Arrow")))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if draft == nil { draft = LookDraft(model) } }
        .problemAlert(
            Binding {
                draft?.problem
            } set: {
                draft?.problem = $0
            })
    }

    private var nothing: Greyed? {
        .unless(model.readings.last?.rate != nil, "\(L10n.t("No readings yet"))")
    }

    /// The person's newest reading with its trend, or a made-up one that rises.
    private func sample(_ config: GraphConfig, _ unit: GlucoseUnit) -> TrendPreview.Sample {
        guard PreviewChoice.shared.isYours, nothing == nil, let newest = model.readings.last,
            let rate = newest.rate
        else { return .example(config.usedTrend.setting, unit: unit) }
        return TrendPreview.Sample(reading: newest, line: TrendPreview.rateText(rate, unit))
    }

    /// Turned off, the choices below begin with the ones in use.
    private func same(_ isPump: Bool) -> Binding<Bool> {
        Binding {
            (draft?.look ?? model.look).config.trendSame.isOn(pump: isPump)
        } set: {
            draft?.look.config.trendSame = $0 ? .on : .off
        }
    }

    private var sourceKind: SukraraCore.SourceKind? {
        model.source.kind.flatMap { SukraraCore.SourceKind(rawValue: $0.catalog) }
    }
}

/// Its row on Settings › Readings, with the arrow as it looks now.
struct TrendArrowRow: View {
    let look: LookFacts

    var body: some View {
        let config = look.config
        let sample = TrendPreview.Sample.example(config.usedTrend.setting, unit: look.unit)
        PageRow(title: L10n.t("Trend Arrow"), line: TrendWords.name(config.drawnArrows)) {
            TrendArrowPage()
        } picture: {
            TrendMark(
                look: TrendPreview.look(sample.reading, unit: look.unit), arrows: config.drawnArrows,
                size: 24
            )
            .frame(width: 30, height: 30)
            .accessibilityHidden(true)
        }
    }
}
