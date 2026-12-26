// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.StoreKind
import app.mauri.sukrara.core.data.db.DamagedDatabase
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.SukraraDatabase

/** Tells the window of each damaged file once, in the run that found it: [CorruptionLog] would report it at every start until told. */
class Damages(
    private val corruption: CorruptionLog,
    private val send: (ToWindow) -> Unit,
) {
    private val told = mutableSetOf<Any>()

    suspend fun tell(): Nothing =
        corruption.files.collect { files ->
            for (file in files) {
                val owed = file.quarantinedTo?.name?.endsWith(CorruptionLog.OWED) == true
                // its rows came back in an earlier run, which told of it. In this one they may be back before anybody listens here: a small
                // history takes less time than the start
                val old = owed && file.broughtBack != null && file.reason == FOUND_AT_START
                val first = told.add(file.quarantinedTo ?: file)
                if (first && !old) send(Damaged(whatIs(file), byVersion(file)))
                // a copy whose rows are still coming back keeps its name until the next start
                if (first && (old || !owed)) corruption.acknowledge(file)
            }
        }

    companion object {
        /** [CorruptionLog.rescan]'s reason: set aside in an earlier run. */
        private const val FOUND_AT_START = "found at start"

        /** [Damaged.by]. */
        private fun byVersion(file: CorruptFile) =
            when (file.reason) {
                DamagedDatabase.BEGINS_ANEW -> "anew"
                DamagedDatabase.ITS_OWN_BACK -> "back"
                else -> null
            }

        /** `readings` (with the treatments), `pump`, `passwords`, `alerts` (what they remembered), else the file's own name. */
        fun whatIs(file: CorruptFile) =
            when {
                file.kind == StoreKind.Secret -> "passwords"
                file.store == SukraraDatabase.FILE -> "readings"
                file.store == PumpDatabase.FILE -> "pump"
                file.store.substringBefore('.') == Logic.ALERT_STATE -> "alerts"
                else -> file.store.substringBefore('.')
            }
    }
}
