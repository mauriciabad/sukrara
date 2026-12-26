// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraCore
    import SukraraGraph
    import SwiftUI
    import WidgetKit

    /// Every widget and every form of the Live Activity with the scene's glucose, in each way iOS shows it, for pictures: a
    /// simulator can't be made to place them. `-widgetAge 6`: as they stand that many minutes later, without a word from the app.
    struct WidgetGallery: View {
        enum Shelf { case small, lock, large, page, activity }
        let shelf: Shelf
        @Environment(AppModel.self) private var model
        @Environment(\.colorScheme) private var scheme

        private var age: TimeInterval { UserDefaults.standard.double(forKey: "widgetAge") * 60 }

        var body: some View {
            let look = model.look
            let snapshot = WidgetSnapshot(
                writtenAt: model.now.timeIntervalSince1970, data: model.card(at: model.now), config: look.config,
                unit: look.unit, name: model.glucose.whose == .theirs ? model.glucose.name : nil
            ).light()
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    switch shelf {
                    case .small: small(snapshot)
                    case .lock: lock(snapshot)
                    case .large: large(snapshot)
                    case .page: home(.both, .systemLarge, CGSize(width: 332, height: 562), snapshot)
                    case .activity: activity(snapshot, look)
                    }
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .background(Color(white: scheme == .dark ? 0.2 : 0.75))
        }

        @ViewBuilder private func small(_ snapshot: WidgetSnapshot) -> some View {
            title("Home Screen")
            row { home($0, .systemSmall, Self.small, snapshot) }
            title("Tinted or clear")
            row { widget in
                picture(widget, Self.small, snapshot, WidgetPlace(isOneInk: true, isDark: true))
                    .foregroundStyle(.white).background(.black.opacity(0.35), in: .rect(cornerRadius: 24))
            }
            title("StandBy, CarPlay")
            row { widget in
                picture(widget, Self.small, snapshot, WidgetPlace(isBare: true, isDark: true))
                    .background(.black, in: .rect(cornerRadius: 24))
            }
            title("StandBy at night")
            row { widget in
                picture(widget, Self.small, snapshot, WidgetPlace(isOneInk: true, isBare: true, isDark: true))
                    .foregroundStyle(.red).background(.black, in: .rect(cornerRadius: 24))
            }
        }

        @ViewBuilder private func lock(_ snapshot: WidgetSnapshot) -> some View {
            let now = model.now.addingTimeInterval(age)
            VStack(alignment: .leading, spacing: 20) {
                LineText(line: snapshot.line(at: now)).font(.headline)
                picture(.value, CGSize(width: 66, height: 66), snapshot, ink(.accessoryCircular), margin: 0)
                    .background(.white.opacity(0.18), in: .circle)
                ForEach(GlucoseWidget.allCases, id: \.self) {
                    picture($0, CGSize(width: 146, height: 58), snapshot, ink(.accessoryRectangular), margin: 0)
                }
                NoGlucose(family: .accessoryCircular).frame(width: 66, height: 66)
                NoGlucose(family: .accessoryRectangular).frame(width: 146, height: 58)
            }
            .foregroundStyle(.white)
            .padding(20)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.indigo.gradient, in: .rect(cornerRadius: 24))
            .environment(\.colorScheme, .dark)
        }

        @ViewBuilder private func large(_ snapshot: WidgetSnapshot) -> some View {
            home(.both, .systemMedium, Self.medium, snapshot)
            home(.value, .systemMedium, Self.medium, snapshot)
            home(.graph, .systemMedium, Self.medium, snapshot)
            home(.both, .systemLarge, CGSize(width: 332, height: 350), snapshot)
        }

        @ViewBuilder private func activity(_ snapshot: WidgetSnapshot, _ look: LookFacts) -> some View {
            let said = ActivityPicture(snapshot.data, isFirst: model.why.isFirst)
            let state = said.flatMap { said in
                ActivityCard.packed(snapshot, look.place).map {
                    GlucoseActivity.ContentState(card: $0, at: said.at, needsOpenApp: model.why.needsOpenApp)
                }
            }
            let shown = state.flatMap { ActivityLook($0, isOld: age > 0) }
            title("Lock Screen, and enlarged StandBy")
            ActivityCardView(shown: shown, alertsGoOn: true)
                .frame(width: 371)
                .background(Color(cgColor: GlucoseCard.widgetBackground(dark: true)), in: .rect(cornerRadius: 24))
                .environment(\.colorScheme, .dark)
            title("CarPlay")
            tile(shown, 240, 100)
            tile(shown, 240, 78)
            tile(shown, 170, 78)
            title("Apple Watch")
            HStack {
                tile(shown, 198, 81.5); tile(shown, 165, 72.5)
            }
            HStack {
                tile(shown, 194, 80.5); tile(shown, 152, 69.5)
            }
            HStack {
                tile(nil, 198, 81.5); tile(nil, 152, 69.5)
            }
            title("Ended")
            ActivityCardView(shown: nil, alertsGoOn: true)
                .frame(width: 371)
                .background(Color(cgColor: GlucoseCard.widgetBackground(dark: true)), in: .rect(cornerRadius: 24))
                .environment(\.colorScheme, .dark)
        }

        private func tile(_ shown: ActivityLook?, _ width: CGFloat, _ height: CGFloat) -> some View {
            SmallActivityView(shown: shown)
                .frame(width: width, height: height)
                .clipShape(.rect(cornerRadius: 22))
                .environment(\.colorScheme, .dark)
        }

        private static let small = CGSize(width: 138, height: 138)
        private static let medium = CGSize(width: 332, height: 138)

        private func ink(_ family: WidgetFamily) -> WidgetPlace {
            WidgetPlace(family: family, isOneInk: true, isDark: true)
        }

        private func title(_ text: String) -> some View { Text(verbatim: text).font(.caption).bold() }

        private func row<Tile: View>(@ViewBuilder _ tile: @escaping (GlucoseWidget) -> Tile) -> some View {
            HStack(spacing: 8) {
                ForEach(GlucoseWidget.allCases, id: \.self) {
                    tile($0).scaleEffect(0.72).frame(width: 123, height: 123)
                }
            }
        }

        private func home(_ widget: GlucoseWidget, _ family: WidgetFamily, _ size: CGSize, _ snapshot: WidgetSnapshot)
            -> some View
        {
            picture(widget, size, snapshot, WidgetPlace(family: family, isDark: scheme == .dark))
                .background(Color(cgColor: GlucoseCard.widgetBackground(dark: scheme == .dark)))
                .clipShape(.rect(cornerRadius: 24))
        }

        private func picture(
            _ widget: GlucoseWidget, _ size: CGSize, _ snapshot: WidgetSnapshot, _ place: WidgetPlace,
            margin: CGFloat = 16
        ) -> some View {
            WidgetPicture(widget: widget, snapshot: snapshot, date: model.now.addingTimeInterval(age), place: place)
                .frame(width: size.width, height: size.height)
                .padding(margin)
        }
    }
#endif
