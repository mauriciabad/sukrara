// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol

import app.mauri.sukrara.core.testing.contractNames
import app.mauri.sukrara.protocol.follow.FollowResult
import app.mauri.sukrara.protocol.follow.FollowerState
import app.mauri.sukrara.protocol.testing.ContractFiles
import app.mauri.sukrara.protocol.testing.FollowerModel
import app.mauri.sukrara.protocol.testing.OgsVectors
import app.mauri.sukrara.protocol.testing.OgsVectors.Companion.str
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/** contracts/protocol/sync: every follower sequence leaves the state it says, with real signatures and encryption. */
class SyncReplayTest {
    @Test
    fun everySequence() {
        val crypto = SdkTestCrypto()
        var steps = 0
        val names = contractNames("protocol/sync").filter { it.endsWith(".json") }
        val sequences = names.map { it to ContractFiles.json("protocol/sync/$it") }.filter { (_, fx) -> "steps" in fx }
        for ((name, fx) in sequences) {
            val keys = fx.getValue("keys").jsonObject
            val m = FollowerModel(crypto, FollowerState(OgsVectors.pair(keys.getValue(fx.str("follower")).jsonObject), PublicKeyHex(fx.str("identity"))))
            val events = fx.getValue("events").jsonObject
            for (step in fx.getValue("steps").jsonArray.map { it.jsonObject }) {
                if ("restart" in step) {
                    m.restart()
                    continue
                }
                val at = "$name/${step.str("event")}"
                val r = m.feed(SignedEvent.parse(events.getValue(step.str("event")).toString())!!, fx.str("now").toLong())
                assertEquals(step.str("expect"), r.code, at)
                assertEquals(step["rekey"]?.jsonPrimitive?.content, (r as? FollowResult.Ignored)?.rekey?.have, "$at rekey")
                step["update"]?.let { assertEquals(it, m.updateJson(), "$at update") }
                steps++
            }
            assertEquals(fx.getValue("expected"), m.stateJson(), name)
        }
        println("sync: ${sequences.size} sequences, $steps steps")
    }
}
