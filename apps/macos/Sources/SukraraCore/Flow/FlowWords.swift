// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// The words of the map (contracts/sources/flow.json `words`; Android's `FlowWord`). `%1$s` there = `FlowName.arg`.
public enum FlowWord: String, CaseIterable, Sendable {
    case sensor, pump, juggluco, dexcomApp, libreApp, miniMed, omnipod5, aaps, easyPatch, itsApp, appHere, itsAccount,
        careLink, libreLinkUp, dexcomShare, nightscout, easyView, libreView, tidepool, sukrara, thisPhone, thisMac,
        yourPhone,
        otherPhone,
        theirPhone, namedSukrara, given, yourPumpName, libreOptional, libre2Optional, libreOnly, libre2Only, setUp,
        yourSensor, namedSensor, theSensor, yourPump, namedPump, thePump, anApp, theDexcomApp, theOmnipod5App

    /// A brand's name, the same in every language; nil = a word, in the String Catalog.
    public var brand: String? {
        switch self {
        case .juggluco: "Juggluco"
        case .miniMed: "MiniMed Mobile"
        case .aaps: "AAPS"
        case .easyPatch: "EasyPatch"
        case .careLink: "CareLink"
        case .libreLinkUp: "LibreLinkUp"
        case .dexcomShare: "Dexcom Share"
        case .nightscout: "Nightscout"
        case .easyView: "EasyView"
        case .libreView: "LibreView"
        case .tidepool: "Tidepool"
        case .sukrara: "Sukrara"
        default: nil
        }
    }
}

/// The sentences of the map (flow.json `sentences`; Android's `FlowSay`).
public enum FlowSay: String, CaseIterable, Sendable {
    case nothing, chooseGlucose, direct, directDexcom, directPump, directDexcomPump, sensorLost, onPhone, onPhoneOnly,
        onNetwork, dexcomOnPhone, dexcomOnPhonePump, libreLinkUp, dexcomShare, dexcomSharePump, site, siteBoth,
        glucoseWaiting, glucoseStopped, throughPump, bothOnPhone, bothOnline,
        bothWays, bothArriveOnPhone, bothArriveOnline, pumpThereGlucoseOnline, glucoseOnline, bothStopped,
        bothStoppedTwice, pumpLost, other, otherBoth, otherStopped, otherNoGlucose, pumpOnPhone, pumpOnline,
        pumpBothWays, pumpStopped, pumpWaiting, pumpNotLive, pumpNothing, pumpHeld, nothingThrough, clinicGlucose,
        clinicTreatments, clinicStopped, clinicWaiting, clinicOffer, listSensor, listPhone, listNetwork, listOnline,
        listOther,
        listTogether, listTogetherOnline, listApart, listApartOnline, listGlucoseOnly, listLibreView, listLibreViewOn,
        listTidepool
}
