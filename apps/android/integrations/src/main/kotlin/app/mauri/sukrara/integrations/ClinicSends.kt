// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowSend
import app.mauri.sukrara.integrations.libreview.LvPageState
import app.mauri.sukrara.integrations.tidepool.TpPageState
import app.mauri.sukrara.integrations.upload.UploadStatus

/**
 * Where Sukrara sends for the clinic now, as the map of how the glucose arrives draws it (`FlowLine`, #315): only an
 * upload that is signed in and on, and only with what it really sends from this source (contracts/sources/outputs.json).
 */
internal fun clinicSends(
    libreView: LvPageState,
    tidepool: TpPageState,
): List<FlowSend> = listOfNotNull(libreViewSend(libreView), tidepoolSend(tidepool))

/**
 * LibreView: a Libre Sukrara may send the glucose of, and the treatments. Beside the Libre app the treatments alone, and
 * nothing while LibreLinkUp doesn't say which app that is.
 */
private fun libreViewSend(p: LvPageState): FlowSend? {
    val status = p.status
    // a glucose LibreView doesn't take isn't a break: its treatments still go
    val another = p.otherSource != null || (status is UploadStatus.Behind && status.source != null)
    val glucose = p.settings.glucose && p.besideAs == null && !another
    if (!p.settings.on || !(glucose || p.settings.treatments)) return null
    val now =
        when {
            p.signInAgain -> FlowNow.Broken
            status is UploadStatus.Behind && another -> FlowNow.Works
            status == UploadStatus.OfficialAppUploads -> FlowNow.Waiting
            else -> now(status)
        }
    return now?.let { FlowSend(FlowPlace.LibreView, glucose, it) }
}

private fun tidepoolSend(p: TpPageState): FlowSend? {
    val s = p.settings
    val glucose =
        s.glucose &&
            when (p.role?.kind) {
                SourceKind.Nightscout, SourceKind.MiniMed -> s.fromSource
                SourceKind.LibreLinkUp -> s.fromLibreLinkUp
                SourceKind.DexcomApp, SourceKind.DexcomShare -> s.fromDexcom
                else -> true
            }
    if (!s.on || !(glucose || s.treatments)) return null
    return now(p.status)?.let { FlowSend(FlowPlace.Tidepool, glucose, it) }
}

/** How an upload's status is drawn; null = it isn't set up, so it isn't on the map. */
private fun now(status: UploadStatus): FlowNow? =
    when (status) {
        UploadStatus.Off, UploadStatus.Setup, UploadStatus.SameAsSource -> {
            null
        }

        UploadStatus.Waiting, UploadStatus.OfficialAppUploads -> {
            FlowNow.Waiting
        }

        is UploadStatus.Ok -> {
            FlowNow.Works
        }

        UploadStatus.AuthFailed, UploadStatus.CredentialUnreadable, is UploadStatus.Paused, is UploadStatus.Behind,
        is UploadStatus.LibreAppStopped, is UploadStatus.Failing,
        -> {
            FlowNow.Broken
        }
    }
