// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// A sensor of another brand: on the screens.
enum SensorsPlaces: Places {
    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [.sensor: ["Dexcom G7", "Accu-Chek SmartGuide", .sensors("Another Sensor")]]
    }

    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        guard model.source.readsSensor, model.source.pairing == .paired, let family = model.source.otherSensor,
            !family.isTried
        else { return [] }
        return [HomeCard("notTried", .afterLog) { NotTriedCard(family: family) }]
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
                "otherSensors": AnyView(StartView(path: [.whereFrom, .sensor(.others)])),
                "otherSensorG7": AnyView(StartView(path: [.whereFrom, .sensor(.setUp(.dexcomG7))])),
                "otherSensorSmartGuide": AnyView(StartView(path: [.whereFrom, .sensor(.setUp(.smartGuide))])),
                // `-otherSensor waitsForApp`: how it stands (`ScriptedLogic.pair`)
                "otherSensorSettings": AnyView(NavigationStack { SensorView() }.task { await reads(model, .dexcomG7) }),
                "otherSensorHome": AnyView(HomeView().task { await reads(model, .dexcomG7) }),
                "otherSensorPin": AnyView(HomeView().task { await reads(model, .smartGuide) }),
            ]
        }

        private static func reads(_ model: AppModel, _ family: OtherSensorFamily) async {
            _ = await model.choose(.yours, .sensor)
            _ = await model.pair(family)
        }
    #endif
}
