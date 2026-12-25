// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.librelinkup

import java.time.Instant

/** What LibreLinkUp shows of the app that uploads the person's glucose ([LibreLinkUpSource.uploader]). */
data class LluUploader(
    /** Its device type (`dtid`, the graph's patient device); null = not said yet. */
    val deviceType: Int?,
    /** The newest reading LibreLinkUp had (null = none yet). */
    val newest: Instant?,
    /** The last time LibreLinkUp answered (null = not since the source started): whether [newest] is news. */
    val answeredAt: Instant?,
)
