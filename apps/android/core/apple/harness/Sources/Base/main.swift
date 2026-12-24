// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import NostrSDK

// The floor: Foundation, the fixture and NostrSDK opening nothing but a key.
say("start")
let p = try Pushed()
let key = try Keys.parse(secretKey: p.secret).publicKey().toHex()
precondition(key == p.pub)
say("fixture read, one key made")
