// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

/**
 * AAPS, the loop app (docs/53 §3.2): its system id ([PumpSourceInfo.system]: its broadcast on the phone and the
 * Nightscout site it uploads to read one pump, [PumpKin]) and the apps on the phone whose broadcast Sukrara reads.
 */
object AapsSystem {
    /** The system id, and the id of the source that reads its broadcast on the phone (never `nightscout:*`). */
    const val ID = "aaps"

    /**
     * AAPS's own builds that drive a pump (its app/build.gradle.kts flavours `full` and `pumpcontrol`). AAPSClient
     * (`info.nightscout.aapsclient*`) isn't one: it shows another phone's AAPS from Nightscout, with a virtual pump.
     */
    val PACKAGES: List<String> = listOf("info.nightscout.androidaps", "info.nightscout.aapspumpcontrol")
}
