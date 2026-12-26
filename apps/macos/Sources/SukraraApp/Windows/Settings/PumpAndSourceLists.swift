// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

extension PumpSystem {
    /// THE names of the pumps to choose from: makers' and apps', not translated (Android `PumpSystem.nameRes`).
    var title: String {
        switch self {
        case .miniMed: "MiniMed 780G"
        case .nightscout: "Loop, Trio"
        case .sukrara: "Sukrara"
        case .omnipod5: "Omnipod 5"
        case .aaps: "AAPS"
        case .medtrum: "Medtrum Nano"
        case .tandem: "Tandem t:slim X2"
        case .tandemMobi: "Tandem Mobi"
        case .other: L10n.t("Your pump")
        }
    }

    /// Its drawing; nil = an app or a site for many pumps.
    var drawing: PumpPicture? {
        switch self {
        case .miniMed: .minimed
        case .omnipod5: .pod
        case .medtrum: .patchSmall
        case .tandem: .tslim
        case .tandemMobi: .mobi
        case .other: .other
        case .nightscout, .aaps, .sukrara: nil
        }
    }

    /// The icon of one that is an app or a site for many pumps; nil = it has its drawing.
    var service: AppService? {
        switch self {
        case .nightscout: .nightscout
        case .sukrara: .sukrara
        case .aaps: .aaps
        case .miniMed, .omnipod5, .medtrum, .tandem, .tandemMobi, .other: nil
        }
    }
}

/// What stands for a pump in a row named after it: its drawing, as a sensor's row has the sensor's; an app or a site for many
/// pumps has its own icon.
struct PumpPictureView: View {
    let pump: PumpSystem

    var body: some View {
        if let drawing = pump.drawing {
            DrawnPicture(image: drawing.image)
        } else if let service = pump.service {
            ServiceIcon(service: service, size: .twoLines)
        }
    }
}

/// Only a phone reads it: its Bluetooth, or its apps.
private var phoneOnly: Greyed { Greyed(reason: L10n.t("Only on an Android phone")) }

/// A list's map: how that group's glucose and pump arrive, in general.
private struct ListMap: View {
    let list: FlowList
    let state: FlowState
    var greyed: Greyed? = nil

    var body: some View {
        FlowLine(picture: FlowMap.list(list, state))
            .opacity(greyed == nil ? 1 : 0.45)
            .frame(maxWidth: .infinity)
    }
}

/// *Choose Pump…* (setup's *Do you use an insulin pump?* too; Android `PumpList`): *No pump*, then three groups by what the
/// pump does to the glucose, each with its map. Following a Sukrara, their pump comes with their glucose: only an account
/// can add one. The sections of a grouped form.
struct PumpChoices: View {
    let now: SourceNow
    /// Somebody answered: what is in use says so.
    let answered: Bool
    /// Setup asks a question: *No* answers it.
    var asking = false
    let pick: (PumpSystem?) -> Void

    private var state: FlowState { FlowState(source: now.kind.map(FlowSource.init)) }
    private var followed: Greyed? {
        .unless(now.kind != .sukrara, L10n.t("Comes from the phone you follow"))
    }

    var body: some View {
        Section {
            PickRow(
                title: asking ? L10n.t("No") : L10n.t("No pump"), detail: L10n.t("You use pens, or no insulin"),
                inUse: answered && now.pump == nil
            ) {
                pick(nil)
            } picture: {
                Image(systemName: "syringe").font(.title3)
            }
        }
        Section {
            ListMap(list: .pumpTogether, state: state, greyed: followed)
            row(.miniMed, L10n.t("With its own sensor: Instinct, Simplera Sync or Guardian 4"), group: followed)
            row(.nightscout, L10n.t("Or any pump the Nightscout site shows"), group: followed)
        } header: {
            GroupHeader(L10n.t("It brings the glucose too"), greyed: followed)
        }
        Section {
            ListMap(list: .pumpApart, state: state)
            row(.omnipod5, L10n.t("From its app's notifications"), own: phoneOnly)
            row(.aaps, L10n.t("Dana, Omnipod DASH, Medtrum and others"), own: phoneOnly)
            row(.medtrum, L10n.t("From its EasyView account, needs internet"))
        } header: {
            GroupHeader(L10n.t("The glucose comes separately"))
        }
        Section {
            ListMap(list: .pumpNothing, state: state, greyed: followed)
            row(.tandem, nil, group: followed)
            row(.tandemMobi, nil, group: followed)
            row(.other, L10n.t("Any other pump"), group: followed, title: L10n.t("Pump not listed"))
        } header: {
            GroupHeader(L10n.t("Only the glucose arrives"), greyed: followed)
        } footer: {
            Text(L10n.t("Sukrara still counts your infusion set's days")).formFooter()
        }
    }

    private func row(
        _ pump: PumpSystem, _ detail: String?, own: Greyed? = nil, group: Greyed? = nil, title: String? = nil
    ) -> some View {
        PickRow(
            title: title ?? pump.title, detail: detail,
            // one that doesn't show never looks in use
            inUse: now.pump == pump && now.held == nil, greyed: own ?? group, says: own != nil
        ) {
            pick(pump)
        } picture: {
            PumpPictureView(pump: pump)
        }
    }
}

/// *Choose Source…* (setup's *Where does the glucose come from?* too): the sources by how the glucose gets here, each group
/// with its map, each row with whether the pump comes too. What only a phone can read is there, greyed. The sections of
/// a grouped form.
struct SourceChoices: View {
    let now: SourceNow
    /// Setup without another Sukrara: the question before this one said there is none.
    var withoutSukrara = false
    let pick: (SourceKind) -> Void

    private var state: FlowState { FlowState() }
    /// The pump chosen brings its own glucose, and that isn't the one in use: it goes first.
    private var pumps: PumpSystem? { now.pump.flatMap { $0.apart(now.kind) ? $0 : nil } }

    var body: some View {
        if let pump = pumps, let kind = pump.source {
            Section(L10n.t("With your \(pump.title)")) { row(kind) }
        }
        if !withoutSukrara {
            Section {
                ListMap(list: .other, state: state)
                row(.sukrara, tag: L10n.t("Recommended"))
            } header: {
                GroupHeader(L10n.t("Another Sukrara"))
            }
        }
        Section {
            ListMap(list: .online, state: state)
            ForEach(
                [SourceKind.libreLinkUp, .dexcomShare, .miniMed, .nightscout].filter { $0 != pumps?.source }, id: \.self
            ) {
                // no Dexcom has been read with it yet
                row($0, tag: $0 == .dexcomShare ? L10n.t("Untested") : nil)
            }
        } header: {
            GroupHeader(L10n.t("An online account · needs internet"))
        }
        Section {
            ListMap(list: .app, state: state)
            row(.lanJuggluco)
        } header: {
            GroupHeader(L10n.t("An app on this network · works offline"))
        }
        Section {
            ListMap(list: .sensor, state: state, greyed: phoneOnly)
            sensor("FreeStyle Libre 3, 3 Plus", L10n.t("Every minute, offline, no other app"), .libre3)
            sensor(
                "Dexcom G7, ONE+, Stelo, G6",
                L10n.t("Every 5 min, offline, with the readings you missed. A G6, without the Dexcom app"), .dexcomG7,
                instead: L10n.t("Only on an Android phone. On this Mac, a G6, G7 or ONE+ comes through Dexcom Share"))
            sensor(L10n.t("Another sensor"), "Accu-Chek SmartGuide, AiDEX X, LinX", .other)
        } header: {
            GroupHeader(L10n.t("Sukrara reads the sensor"), greyed: phoneOnly)
        }
    }

    private func row(_ kind: SourceKind, tag: String? = nil) -> some View {
        PickRow(
            title: SourceChoiceModel.title(kind), detail: SourceChoiceModel.means(kind), tag: tag,
            inUse: now.kind == kind
        ) {
            pick(kind)
        } picture: {
            SourceIcon(kind: kind)
        }
    }

    /// `instead`: the group's reason, with how this Mac reads that sensor.
    private func sensor(_ title: String, _ detail: String, _ look: SensorLook, instead: String? = nil) -> some View {
        PickRow(
            title: title, detail: detail, greyed: instead.map { Greyed(reason: $0) } ?? phoneOnly, says: instead != nil
        ) {
        } picture: {
            DrawnPicture(image: look.image)
        }
    }
}

/// The sheet of *Choose Pump…* and *Choose Source…*: one sheet, which goes on to the sources when the pump left brought the
/// glucose. *Cancel* changes nothing.
struct ChooserSheet: View {
    let model: SettingsModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let now = model.sourceNow()
        let what = model.chooser ?? .pump
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Text(what == .pump ? L10n.t("Choose Pump") : L10n.t("Choose Source"))
                    .font(.title3.weight(.semibold))
                    .accessibilityAddTraits(.isHeader)
                Text(intro(what)).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
            .padding([.horizontal, .top], 20)
            Form {
                switch what {
                case .pump:
                    PumpChoices(
                        now: now, answered: !model.store.value(MacSettings.sourcePump).isEmpty, pick: model.pickPump)
                case .source: SourceChoices(now: now, pick: model.pickSource)
                }
            }
            .formStyle(.grouped)
            .id(what)
            .transition(reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity))
            DialogButtons(nil, cancel: model.stopChoosing, confirm: {})
                .padding([.horizontal, .bottom], 20)
                .padding(.top, 8)
        }
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .snappy, value: what)
        .frame(width: 560)
    }

    private func intro(_ what: PumpOrSource) -> String {
        switch what {
        case .pump: L10n.t("Sukrara shows its active insulin and status. It never controls it.")
        case .source:
            model.leaving.map {
                L10n.t(
                    "The glucose came with your \($0.title). Choose where it comes from now: nothing changes until it connects."
                )
            } ?? L10n.t("Where the glucose comes from. Each one says if the pump comes too.")
        }
    }
}
