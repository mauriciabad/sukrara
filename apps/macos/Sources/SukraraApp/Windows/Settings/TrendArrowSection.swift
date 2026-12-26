// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Readings › Trend arrow (#204, #295, #315; contracts/trend): where every arrow, spoken trend and the fast
/// alerts take the trend from, and how the arrow looks. *Same as your pump* / *Same as your sensor's app* is the parent of
/// both (on with a pump that sends its arrow until she chooses): while it is on, the choices under it are greyed with the
/// ones in use picked; off, her own come back. On top a value and its arrow (registered glyph surface `trend-preview`), an
/// example rising or her newest. Outside Custom everything is greyed, like the other mirrored settings.
struct TrendArrowSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let pump = model.pumpArrows(), same = model.trendSame
        let theirs = Greyed.theirs(!model.editable)
        let under = theirs ?? .unless(!same, TrendWords.sameReason(pump: pump))
        let newest = model.newestReading()
        // on with no arrow arriving: the calculation that stands in for it is the one picked below, and the line says so
        let missing = same && !model.arrowArrives()
        let shown = missing ? model.trend : model.usedTrend
        let sample =
            (model.previewsYours ? newest.map { TrendPreview.Sample($0, setting: shown, unit: model.unit) } : nil)
            ?? .example(shown, unit: model.unit)
        PreviewSection {
            GroupHeader(L10n.t("Trend Arrow"), greyed: theirs).padding(.bottom, 8)
        } preview: {
            PreviewFrame(model: model, yoursGreyed: .unless(newest != nil, L10n.t("No readings yet"))) {
                TrendPreview(sample: sample, unit: model.unit, arrows: model.arrows)
            }
        }
        Section {
            SwitchRow(
                TrendWords.sameTitle(pump: pump),
                missing
                    ? L10n.t("No arrow arrives now, so the trend comes from the last readings.")
                    : TrendWords.sameLine(
                        pump: pump, name: model.pumpName, source: model.source.running?.kind, on: same),
                isOn: $model.trendSame,
                // on with nothing to take, it can still be turned off
                greyed: theirs
                    ?? .unless(model.arrowArrives() || pump || same, L10n.t("Your sensor doesn't send its arrow")),
                says: theirs == nil)
            choice(L10n.t("How the trend is calculated")) {
                PictureChoice(
                    label: L10n.t("How the trend is calculated"),
                    options: TrendSetting.own.map { s in
                        .init(
                            value: s, title: TrendWords.name(s, pump: pump), detail: TrendWords.line(s, pump: pump),
                            mark: s == .ownStandard ? L10n.t("Recommended") : nil)
                    }, selection: $model.trend, greyed: under
                ) { _ in EmptyView() }
            }
            choice(L10n.t("How the arrow looks")) {
                PictureChoice(
                    label: L10n.t("How the arrow looks"),
                    options: ArrowStyle.allCases.map { a in
                        .init(
                            value: a, title: TrendWords.name(a), detail: TrendWords.line(a),
                            mark: a == .standard ? L10n.t("Recommended") : nil)
                    }, selection: $model.arrows, greyed: under, before: true
                ) { a in
                    // the moment the preview shows, in each look
                    TrendMark(look: TrendPreview.look(sample.reading, unit: model.unit), arrows: a, size: 22)
                        .frame(width: 26, height: 26)
                }
            }
        } footer: {
            Text(
                L10n.t(
                    "The alerts Falling fast and Rising fast, and the spoken trend, use the same calculation."
                )
            )
            .formFooter()
        }
    }

    /// A choice under its name, in one row.
    private func choice(_ title: String, @ViewBuilder _ options: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).fontWeight(.medium).accessibilityAddTraits(.isHeader)
            options()
        }
    }
}
