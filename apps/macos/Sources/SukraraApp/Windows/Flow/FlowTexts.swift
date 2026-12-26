// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The map's words and sentences (contracts/sources/flow.json `words`, `sentences`; `FlowLineTests` holds both
/// languages to it). What a Mac's or an iPhone's map can say: the rest is Android's. The iPhone's app is built from this file too.
enum FlowTexts {
    /// `name` as the map writes it under a stop, or as it goes inside a sentence.
    static func name(_ name: FlowName) -> String {
        if let brand = name.word.brand { return brand }
        guard let key = english(name.word) else { return name.arg ?? "" }
        return L10n.raw(key).replacingOccurrences(of: "%1$@", with: name.arg ?? "")
    }

    /// What VoiceOver reads: every sentence, each with a capital whatever word goes first.
    static func says(_ picture: FlowPicture) -> String {
        picture.says.map { s in
            var t = L10n.raw(english(s.say))
            for (i, a) in s.args.enumerated() { t = t.replacingOccurrences(of: "%\(i + 1)$@", with: name(a)) }
            return t.prefix(1).uppercased() + t.dropFirst()
        }.joined(separator: " ")
    }

    /// nil = the name itself (`FlowWord.given`), or a word of Android's alone.
    static func english(_ word: FlowWord) -> String? {
        switch word {
        case .anApp: "an app"
        case .dexcomApp: "Dexcom app"
        case .itsAccount: "Its account"
        case .itsApp: "Its app"
        case .libreApp: "Libre app"
        case .namedPump: "%1$@'s pump"
        case .namedSensor: "%1$@'s sensor"
        case .namedSukrara: "%1$@'s Sukrara"
        case .otherPhone: "Other phone"
        case .pump: "Pump"
        case .sensor: "Sensor"
        case .theDexcomApp: "the Dexcom app"
        case .theirPhone: "Their phone"
        case .thePump: "the pump"
        case .theSensor: "the sensor"
        case .thisMac: "This Mac"
        case .thisPhone: "This phone"
        case .yourPhone: "Your phone"
        case .yourPump: "your pump"
        case .yourPumpName: "Your pump"
        case .yourSensor: "your sensor"
        default: nil
        }
    }

    static func english(_ say: FlowSay) -> String {
        switch say {
        case .bothOnline: "Sukrara gets them through %1$@, on the internet."
        case .bothStopped: "Nothing new arrives from %1$@: neither the glucose nor the pump."
        case .chooseGlucose: "Choose where your glucose comes from."
        case .clinicGlucose: "Sukrara also sends the glucose to %1$@, where the clinic can see it."
        case .clinicStopped: "%1$@ gets nothing now."
        case .clinicTreatments: "Sukrara also sends the treatments to %1$@, where the clinic can see them."
        case .clinicWaiting: "Nothing has reached %1$@ yet."
        case .dexcomShare:
            "%1$@ sends the glucose to the Dexcom app by Bluetooth. The app shares it with Dexcom Share, and Sukrara reads it through the internet."
        case .dexcomSharePump:
            "%1$@ sends the glucose to the Dexcom app and to %2$@, by Bluetooth. The app shares it with Dexcom Share, and Sukrara reads it through the internet."
        case .direct: "%1$@ sends the glucose to Sukrara by Bluetooth."
        case .directDexcom: "%1$@ sends the glucose to Sukrara and to the Dexcom app, by Bluetooth."
        case .directDexcomPump: "%1$@ sends the glucose to Sukrara, to the Dexcom app and to %2$@, by Bluetooth."
        case .directPump: "%1$@ sends the glucose to Sukrara and to %2$@, by Bluetooth."
        case .glucoseStopped: "Nothing new arrives from %1$@, so there is no glucose."
        case .glucoseWaiting: "No glucose has arrived yet."
        case .libreLinkUp:
            "%1$@ sends the glucose to the Libre app by Bluetooth. The app shares it with LibreLinkUp, and Sukrara reads it through the internet."
        case .listApartOnline:
            "The pump reaches Sukrara through its app and its online account. The glucose arrives by its own way."
        case .listGlucoseOnly: "Only the glucose reaches Sukrara. Nothing arrives from the pump."
        case .listNetwork:
            "The sensor sends your glucose to Juggluco by Bluetooth, and Sukrara reads it on your network."
        case .listOnline:
            "The sensor sends the glucose to its app, the app to an online account, and Sukrara reads that account through the internet."
        case .listOther:
            "Sukrara on the other phone gets the glucose and sends it here, by Bluetooth or through the internet."
        case .listSensor: "The sensor sends your glucose to Sukrara by Bluetooth."
        case .listTogetherOnline:
            "The sensor sends the glucose to the pump, and the pump sends both to its app. Sukrara gets them through its online account."
        case .nothing: "Nothing is connected yet. Choose where your glucose comes from."
        case .onNetwork: "%1$@ sends the glucose to Juggluco by Bluetooth, and Sukrara reads it on your network."
        case .other: "%1$@ gets the glucose and sends it here, by Bluetooth or through the internet."
        case .otherBoth:
            "%1$@ gets the glucose and the pump, and sends both here, by Bluetooth or through the internet."
        case .otherNoGlucose: "%1$@ gets no glucose now."
        case .otherStopped: "%1$@ doesn't reach this device, so nothing arrives."
        case .pumpHeld: "%1$@ isn't shown."
        case .pumpLost: "%1$@ lost %2$@, so neither the glucose nor the pump arrive."
        case .pumpNotLive: "Nothing arrives live from %1$@."
        case .pumpNothing: "Nothing arrives from %1$@."
        case .pumpOnline: "%1$@ sends its data to %2$@, and Sukrara reads it through %3$@."
        case .pumpStopped: "%1$@ doesn't arrive: nothing comes from %2$@."
        case .pumpWaiting: "Nothing has arrived from %1$@ yet."
        case .sensorLost: "Sukrara lost %1$@, so no glucose arrives."
        case .site: "%1$@ sends the glucose to the Nightscout site, and Sukrara reads it through the internet."
        case .siteBoth:
            "%1$@ and %2$@ send their data to %3$@, which sends it to the Nightscout site. Sukrara reads the site through the internet."
        case .throughPump: "%1$@ sends the glucose to %2$@, and the pump sends both to %3$@."
        default: say.rawValue
        }
    }
}
