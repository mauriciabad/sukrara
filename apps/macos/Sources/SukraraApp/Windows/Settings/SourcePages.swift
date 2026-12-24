// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// What a source's pages need of the running app (`SettingsView`): following opens setup's step, *Reconnect Now* the
/// follower's.
struct SourceDoors {
    var openFollow: () -> Void = {}
    var reconnect: (() -> Void)? = nil
}

extension EnvironmentValues {
    @Entry var sourceDoors = SourceDoors()
}

/// Settings › Source › the service that brings the glucose: how it's going, its account or address, whose glucose, its
/// history, *Sign Out*, and the sensor's start and length where the source doesn't say them (`SensorLifeRows`).
struct ServicePage: View {
    let model: SettingsModel
    let kind: SourceKind
    @Environment(\.sourceDoors) private var doors

    var body: some View {
        Form {
            switch kind {
            case .sukrara: follow
            case .lanJuggluco: juggluco
            case .nightscout:
                NightscoutRows(model: model.nightscout, back: model.back).onAppear(perform: model.nightscout.load)
            case .libreLinkUp: LibreLinkUpRows(model: model.libreLinkUp, back: model.back)
            case .dexcomShare: DexcomShareRows(model: model.dexcomShare, back: model.back)
            case .miniMed: CareLinkRows(model: model.careLink, back: model.back)
            }
            // the sensor's start and length where the source doesn't say them (docs/44 decision 10)
            if kind.wear != nil { SensorLifeRows(model: model.sensorLife, kind: kind) }
        }
        .formStyle(.grouped)
    }

    @ViewBuilder private var follow: some View {
        let now = model.sourceNow()
        Section {
            FollowingRows(
                follow: model.follow, openFollow: doors.openFollow,
                stopFollowing: { model.leave.stopFollowing(from: .settings) })
        } header: {
            PageHeader(title: SourceWords.title(now, .sukrara), service: .sukrara, back: model.back)
        }
        if case .following = model.follow.status, let reconnect = doors.reconnect {
            Section {
                HStack {
                    Spacer()
                    Button(L10n.t("Reconnect Now"), action: reconnect)
                        .help(L10n.t("Reconnect over the internet and to the phone over Bluetooth now"))
                }
            }
        }
    }

    @ViewBuilder private var juggluco: some View {
        Section {
            JugglucoRows(model: model.juggluco)
        } header: {
            PageHeader(title: SourceChoiceModel.title(.lanJuggluco), service: .juggluco, back: model.back)
        } footer: {
            Text(
                L10n.t(
                    "In Juggluco: Settings › Web server, with Local only off. Plain http on your home network only: readings travel unencrypted between the phone and this Mac."
                )
            )
            .formFooter()
        }
        .modifier(JugglucoWhose(model: model.juggluco))
        .onAppear(perform: model.juggluco.load)
        .onDisappear {
            model.juggluco.saveAddress()
            model.juggluco.saveSecret()
        }
        if model.juggluco.available() { Section { JugglucoHistoryRow(model: model.juggluco) } }
    }
}

/// An online source picked in *Choose Source…* that isn't set up yet: its Connect. The one in use keeps running and is
/// replaced once this connects (`SettingsModel.pendingConnected`); going back leaves everything as it was.
struct ConnectPage: View {
    let model: SettingsModel
    let kind: SourceKind

    var body: some View {
        Form {
            Section {
                switch kind {
                case .nightscout: NightscoutConnect(model: model.nightscout, place: .settings)
                case .libreLinkUp: LibreLinkUpConnect(model: model.libreLinkUp, place: .settings)
                case .dexcomShare: DexcomShareConnect(model: model.dexcomShare, place: .settings)
                case .miniMed: CareLinkConnect(model: model.careLink, place: .settings)
                case .sukrara: FollowStep(follow: model.follow)
                case .lanJuggluco: EmptyView()
                }
            } header: {
                PageHeader(title: SourceChoiceModel.title(kind), service: AppService.of(kind), back: model.back)
            } footer: {
                // the service's own note, as its page says it once connected, then what waits
                VStack(alignment: .leading, spacing: 6) {
                    switch kind {
                    case .libreLinkUp: Text(LibreLinkUpNote.text).formFooter()
                    case .dexcomShare: Text(DexcomShareNote.text).formFooter()
                    case .miniMed: Text(CareLinkNote.text).formFooter()
                    case .nightscout, .sukrara, .lanJuggluco: EmptyView()
                    }
                    if let running = model.source.running?.kind {
                        Text(
                            L10n.t(
                                "Nothing changes until this connects: the glucose keeps coming from \(SourceChoiceModel.title(running))."
                            )
                        )
                        .formFooter()
                    }
                }
            }
        }
        .formStyle(.grouped)
    }
}
