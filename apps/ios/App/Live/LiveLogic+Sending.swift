// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `SendingAsks` (Model/Logic+Sending.swift).

/// Sending to LibreView, Nightscout and Tidepool: in the hub.
final class SendingPart: HubPart, SendingAsks {
    private unowned let hub: LiveLogic
    private let door: SendingDoor

    init(_ hub: LiveLogic, _ door: SendingDoor) {
        (self.hub, self.door) = (hub, door)
        door.hub = self
    }
}
