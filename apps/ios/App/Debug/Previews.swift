// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraAlerts
    import SukraraCore
    import SwiftUI

    // Every state of the approved drawings, home first.

    #Preview("Ordinary", traits: .scene(.ordinary)) { HomeView() }
    #Preview("Low", traits: .scene(.low)) { HomeView() }
    #Preview("Very low", traits: .scene(.veryLow)) { HomeView() }
    #Preview("Low, after 15g", traits: .scene(.afterCarbs)) { HomeView() }
    #Preview("Low, after 15g, not muted", traits: .scene(.carbsAndStillLow)) { HomeView() }
    #Preview("A set change", traits: .scene(.setChange)) { HomeView() }
    #Preview("Bluetooth refused", traits: .scene(.bluetoothRefused)) { HomeView() }
    #Preview("Following, may not add", traits: .scene(.followingReadOnly)) { HomeView() }
    #Preview("Your other phone", traits: .scene(.otherPhone)) { HomeView() }
    #Preview("Lows muted by hand", traits: .scene(.lowsMuted)) { HomeView() }
    #Preview("All muted", traits: .scene(.muted)) { HomeView() }
    #Preview("High", traits: .scene(.high)) { HomeView() }
    #Preview("No readings", traits: .scene(.noReadings)) { HomeView() }
    #Preview("Bluetooth off", traits: .scene(.bluetoothOff)) { HomeView() }
    #Preview("Sensor ended", traits: .scene(.sensorEnded)) { HomeView() }
    #Preview("Notifications off", traits: .scene(.notificationsOff)) { HomeView() }
    #Preview("Warm-up", traits: .scene(.warmUp)) { HomeView() }
    #Preview("Following", traits: .scene(.following)) { HomeView() }
    #Preview("Following, low, dark", traits: .scene(.followingLow)) { HomeView().preferredColorScheme(.dark) }
    #Preview("Following, quiet", traits: .scene(.followingQuiet)) { HomeView() }
    #Preview("Waiting", traits: .scene(.waiting)) { HomeView() }
    #Preview("Declined", traits: .scene(.declined)) { HomeView() }
    #Preview("Starting", traits: .scene(.starting)) { HomeView() }
    #Preview("Release build", traits: .scene(.notConnected)) { HomeView() }
    #Preview("Low, largest text", traits: .scene(.low)) { HomeView().dynamicTypeSize(.accessibility5) }
    #Preview("Low, Spanish", traits: .scene(.low)) { HomeView().environment(\.locale, Locale(identifier: "es")) }

    #Preview("Add Treatment", traits: .scene(.ordinary)) { TreatmentEditor(job: .add(focus: nil)) }
    #Preview("Log", traits: .scene(.ordinary)) { NavigationStack { LogView() } }
    #Preview("Settings", traits: .scene(.ordinary)) { NavigationStack { SettingsView() } }
    #Preview("Alerts", traits: .scene(.ordinary)) { NavigationStack { AlertsView() } }
    #Preview("First start", traits: .scene(.firstStart)) { StartView() }
    #Preview("First start, invited", traits: .scene(.invited)) { StartView() }
#endif
