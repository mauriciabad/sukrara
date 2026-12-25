// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.sensor.juggluco.lan.HomeNetwork
import app.mauri.sukrara.share.transport.RelayAccess
import java.io.File

/**
 * Where the sources are. `serversOf` says which: a test build's is in TestServers.kt, made-up ones on this PC or none at all; the
 * release build's in `src/release`, the real ones. Only one of the two is in a build (build.gradle.kts, `-Prelease`), so that nothing
 * given to a test build can take it to a real one, nor a release to a made-up one.
 */
interface Servers {
    val relays: RelayAccess

    /** Scheme and host of LibreLinkUp; null = Abbott's own. */
    val libreLinkUp: Pair<String, String>?

    /** The same of CareLink; null = Medtronic's own. */
    val careLink: Pair<String, String>?

    /** The same of EasyView; null = Medtrum's own. */
    val easyView: Pair<String, String>?

    /** Where every Nightscout site is asked; null = at its own address. */
    val nightscout: String?

    /** Where Dexcom Share is asked, whatever the region; null = Dexcom's own. */
    val dexcom: String?

    /** Where the phones with Juggluco are. */
    val home: HomeNetwork
}

/**
 * A world that the messages make, in the place of the sources: its time, and who answers in it. Only a test build has one (TestWorld.kt);
 * `stageOf` of the release build says none, so nothing given to it makes up a reading.
 */
interface Stage {
    val moment: Moment

    /** Opens it over [logic], whose files are in [dir], and gives who answers the window from now on. */
    suspend fun open(
        logic: Logic,
        dir: File,
        send: (ToWindow) -> Unit,
    ): suspend (Question) -> Unit
}

object RealServers : Servers {
    override val relays = RelayAccess.Public
    override val libreLinkUp: Pair<String, String>? = null
    override val careLink: Pair<String, String>? = null
    override val easyView: Pair<String, String>? = null
    override val nightscout: String? = null
    override val dexcom: String? = null
    override val home = HomeNetwork.Real
}
