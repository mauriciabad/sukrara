// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

extension SensorLook {
    /// Its drawing, the same as on Android and the Mac (tools/looks).
    var drawing: Image { Image("SensorLooks/\(rawValue)") }
}

/// A sensor drawn, beside its name.
struct SensorDrawing: View {
    let look: SensorLook
    var side: CGFloat = 44
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    var body: some View {
        look.drawing.resizable().scaledToFit()
            .frame(width: side * min(scale, 1.6), height: side * min(scale, 1.6))
            .accessibilityHidden(true)
    }
}

/// The top of Settings › Sensor: the sensor, drawn, and what it is. Its source may not say which: then the person can.
struct WornSensorSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let worn = model.worn
        Section {
            HStack(spacing: 16) {
                SensorDrawing(look: worn.look, side: 72)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: name(worn)).font(.title3.weight(.semibold))
                    if let line = line(worn) {
                        Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.vertical, 4)
            .accessibilityElement(children: .combine)
            if worn.isAsked {
                NavigationLink(destination: ChooseSensorPage()) { Text(verbatim: L10n.t("Choose Sensor")) }
            }
        }
    }

    private func name(_ worn: WornKind) -> String {
        worn.name ?? (model.isFollowing ? L10n.t("Their sensor") : L10n.t("Your sensor"))
    }

    private func line(_ worn: WornKind) -> String? {
        if worn.isAsked, worn.name == nil {
            return L10n.t("\(Words.name(model.source.kind)) doesn't say which one")
        }
        if worn.name == nil, model.source.isLinked {
            return L10n.t("Their phone doesn't say which one")
        }
        return nil
    }
}

/// Settings › Sensor › Choose Sensor: the ones this source can bring, by brand, each drawn.
struct ChooseSensorPage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    @State private var problem: Problem?

    var body: some View {
        let worn = model.worn
        let shelf = SensorShelf(worn.choices, chosen: worn.chosen, search: search)
        List {
            ForEach(shelf.brands) { brand in
                Section {
                    ForEach(brand.sensors) { row($0, worn) }
                } header: {
                    Text(verbatim: brand.name)
                }
            }
            Section {
                ChoiceRow(
                    title: L10n.t("Another sensor"), line: L10n.t("The plain drawing"),
                    isChosen: worn.chosen == nil
                ) {
                    choose(nil)
                } picture: {
                    SensorDrawing(look: .other)
                }
            } header: {
                if shelf.brands.isEmpty { Text(verbatim: L10n.t("No sensor with that name")) }
            }
        }
        .navigationTitle(Text(verbatim: L10n.t("Choose Sensor")))
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $search, prompt: Text(verbatim: L10n.t("Name or brand")))
        .problemAlert($problem)
    }

    private func row(_ sensor: CatalogSensor, _ worn: WornKind) -> some View {
        let days = sensor.days.map { L10n.t("Lasts \(String($0)) days") }
        let ended = sensor.sale == .ended ? L10n.t("No longer made") : nil
        return ChoiceRow(
            title: sensor.name, line: [days, ended].compactMap(\.self).joined(separator: " · "),
            isChosen: sensor == worn.chosen
        ) {
            choose(sensor.id, lasts: sensor.days)
        } picture: {
            SensorDrawing(look: sensor.look)
        }
    }

    /// Which one it is says how long it lasts, too; that can be changed under it.
    private func choose(_ id: String?, lasts days: Int? = nil) {
        Task {
            problem = await model.wears(id)
            if problem == nil, let days, let kind = model.source.kind {
                problem = Problem.settings(
                    await model.doors.settings.set(sensor: { $0.set(wear: Double(days * 1440), for: kind) }))
            }
            if problem == nil { dismiss() }
        }
    }
}

/// How the glucose arrives, drawn: from the sensor and the pump to Sukrara, and where it stopped.
/// `now` is the page's own minute (`EveryMinute`).
struct ArrivesMap: View {
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        FlowLine(picture: FlowMap.of(model.arrives.state(at: now)))
            .frame(maxWidth: .infinity)
            .padding(.vertical, 8)
    }
}

/// On the page of whom this iPhone follows: what their phone reads the glucose from, how that does, and their sensor.
struct TheirSourceSections: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let isYours = model.source.person == .yours
        Section {
            EveryMinute { ArrivesMap(now: $0) }
            // it isn't known any more once their phone wasn't heard for a while
            EveryMinute { source(TheirSource.of(model.link, at: $0)) }
        } header: {
            Text(verbatim: isYours ? L10n.t("Its Source") : L10n.t("Their Source"))
        }
        if model.worn.name != nil || model.sensor != nil {
            Section {
                HStack(spacing: 14) {
                    SensorDrawing(look: model.worn.look)
                    Text(verbatim: model.worn.name ?? L10n.t("Not said which one"))
                }
                .accessibilityElement(children: .combine)
                if let sensor = model.sensor {
                    LabeledContent("Started") { date(sensor.start) }
                    LabeledContent(sensor.endedAt == nil ? "Ends" : "Ended") {
                        date(sensor.endedAt ?? sensor.end)
                    }
                }
            } header: {
                Text(verbatim: isYours ? L10n.t("Its Sensor") : L10n.t("Their Sensor"))
            }
        }
    }

    @ViewBuilder private func source(_ source: TheirSource?) -> some View {
        if let source {
            HStack(spacing: 14) {
                if let kind = source.kind { ServiceLogo(kind: kind) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: source.name ?? L10n.t("An app this version doesn't know"))
                    Text(verbatim: source.line).font(.subheadline)
                        .foregroundStyle(source.isTrouble ? .primary : .secondary)
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
        } else {
            Text(verbatim: L10n.t("It shows once their phone has said it.")).foregroundStyle(.secondary)
        }
    }

    private func date(_ t: TimeInterval) -> Text {
        Text(Date(timeIntervalSince1970: t), format: .dateTime.weekday().day().month().hour().minute())
    }
}
