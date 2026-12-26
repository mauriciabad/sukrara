// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowSend
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.libreview.LvIdentity
import app.mauri.sukrara.integrations.libreview.LvPageState
import app.mauri.sukrara.integrations.libreview.LvSettings
import app.mauri.sukrara.integrations.tidepool.TpPageState
import app.mauri.sukrara.integrations.tidepool.TpSettings
import app.mauri.sukrara.integrations.upload.UploadStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** The clinic on the map of how the glucose arrives: only what is set up, and only what really goes there. */
class ClinicSendsTest {
    private val at = Instant.ofEpochSecond(1_792_000_000)
    private val ok = UploadStatus.Ok(at, 3)

    private fun lv(
        status: UploadStatus,
        settings: LvSettings = LvSettings(on = true),
        other: SourceId? = null,
        beside: LvIdentity? = null,
        again: Boolean = false,
    ) = LvPageState(settings, true, "", status, null, signInAgain = again, otherSource = other, besideAs = beside)

    private fun tp(
        status: UploadStatus,
        settings: TpSettings = TpSettings(on = true),
        kind: SourceKind = SourceKind.Sensor,
    ) = TpPageState(settings, true, "", status, SourceSpec(Person.Yours, kind))

    private val noLv = lv(UploadStatus.Off, LvSettings())
    private val noTp = tp(UploadStatus.Off, TpSettings())

    @Test fun `nothing set up, nothing on the map`() {
        assertEquals(emptyList<FlowSend>(), clinicSends(noLv, noTp))
        assertEquals(emptyList<FlowSend>(), clinicSends(lv(UploadStatus.Setup), tp(UploadStatus.Setup)))
    }

    @Test fun `LibreView gets the glucose of a Libre, and the treatments beside another sensor or the Libre app`() {
        assertEquals(listOf(FlowSend(FlowPlace.LibreView)), clinicSends(lv(ok), noTp))
        val treatments = listOf(FlowSend(FlowPlace.LibreView, glucose = false))
        assertEquals(treatments, clinicSends(lv(ok, other = SourceId.DexcomG7), noTp))
        assertEquals(treatments, clinicSends(lv(UploadStatus.Behind(at, null, SourceId.DexcomG7)), noTp))
        assertEquals(treatments, clinicSends(lv(ok, beside = LvIdentity.LibreLink), noTp))
        val onlyGlucose = LvSettings(on = true, treatments = false)
        assertEquals(emptyList<FlowSend>(), clinicSends(lv(ok, onlyGlucose, other = SourceId.DexcomG7), noTp))
    }

    @Test fun `an upload that stopped is broken, one that hasn't sent yet waits`() {
        for (s in listOf(
            UploadStatus.AuthFailed,
            UploadStatus.Behind(at, null),
            UploadStatus.Failing(Trouble.NoInternet, at),
            UploadStatus.LibreAppStopped(at),
        )) {
            assertEquals("$s", FlowNow.Broken, clinicSends(lv(s), noTp).single().now)
        }
        assertEquals(FlowNow.Broken, clinicSends(lv(ok, again = true), noTp).single().now)
        assertEquals(FlowNow.Waiting, clinicSends(lv(UploadStatus.Waiting), noTp).single().now)
        assertEquals(FlowNow.Waiting, clinicSends(lv(UploadStatus.OfficialAppUploads), noTp).single().now)
    }

    @Test fun `Tidepool gets a pump's or a site's glucose only when its switch says so`() {
        for (kind in listOf(SourceKind.MiniMed, SourceKind.Nightscout)) {
            assertEquals(listOf(FlowSend(FlowPlace.Tidepool, glucose = false)), clinicSends(noLv, tp(ok, kind = kind)))
            val from = TpSettings(on = true, fromSource = true)
            assertEquals(listOf(FlowSend(FlowPlace.Tidepool)), clinicSends(noLv, tp(ok, from, kind)))
        }
        assertEquals(listOf(FlowSend(FlowPlace.Tidepool)), clinicSends(noLv, tp(ok, kind = SourceKind.LibreLinkUp)))
        assertEquals(listOf(FlowSend(FlowPlace.Tidepool)), clinicSends(noLv, tp(ok, kind = SourceKind.DexcomShare)))
        val noDexcom = TpSettings(on = true, fromDexcom = false)
        assertEquals(
            listOf(FlowSend(FlowPlace.Tidepool, glucose = false)),
            clinicSends(noLv, tp(ok, noDexcom, SourceKind.DexcomShare)),
        )
    }
}
