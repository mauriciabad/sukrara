// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What each package adds to the door between screens and logic (`Logic`), in a file of its own: `Logic+<Name>.swift`.
final class Doors {
    let careLink = CareLinkDoor()
    let pump = PumpDoor()
    let look = LookDoor()
    let widgets = WidgetsDoor()
    let siri = SiriDoor()
    let sending = SendingDoor()
    let health = HealthDoor()
    let pens = PensDoor()
    let nearby = NearbyDoor()
    let sharing = SharingDoor()
    let history = HistoryDoor()
    let settings = SettingsDoor()
    let running = RunningDoor()

    #if DEBUG
        func show(_ scene: DebugScene) {
            careLink.show(scene)
            pump.show(scene)
            look.show(scene)
            widgets.show(scene)
            siri.show(scene)
            sending.show(scene)
            health.show(scene)
            pens.show(scene)
            nearby.show(scene)
            sharing.show(scene)
            history.show(scene)
            settings.show(scene)
            running.show(scene)
        }
    #endif
}
