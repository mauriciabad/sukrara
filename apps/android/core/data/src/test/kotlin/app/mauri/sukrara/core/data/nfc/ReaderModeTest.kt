// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.nfc

import android.app.Activity
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** One owner of reader mode (#234): what is looked for on each page, and that nobody who doesn't ask loses payments. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderModeTest {
    /** Every change made to the phone's reader mode, in order (null = off). */
    private val made = mutableListOf<ReaderMode.Search?>()
    private val mode = ReaderMode { made += it }
    private val pens = ReaderMode.Search(ReaderMode.PEN) {}
    private val sensor = ReaderMode.Search(ReaderMode.SENSOR, 1_000) {}

    @Test
    fun `whoever reads no pens never has it touched`() {
        mode.always(null)
        mode.resumed()
        mode.always(null)
        mode.paused()
        mode.resumed()
        assertEquals(emptyList<ReaderMode.Search?>(), made)
    }

    @Test
    fun `pens only while the activity is in front`() {
        mode.always(pens)
        assertEquals(emptyList<ReaderMode.Search?>(), made)
        mode.resumed()
        mode.always(pens)
        assertEquals("asked once", listOf<ReaderMode.Search?>(pens), made)
        mode.paused()
        mode.resumed()
        mode.always(null)
        assertEquals(listOf(pens, null, pens, null), made)
    }

    @Test
    fun `the new-sensor page looks alone, and pens are looked for again after it`() {
        mode.always(pens)
        mode.resumed()
        mode.page(sensor)
        // reading pens switched on or off meanwhile changes nothing for the scan
        mode.always(null)
        mode.always(pens)
        assertEquals(listOf<ReaderMode.Search?>(pens, sensor), made)
        mode.leave(sensor)
        assertEquals(listOf<ReaderMode.Search?>(pens, sensor, pens), made)
    }

    @Test
    fun `the page scans also where nobody reads pens, and leaves nothing on`() {
        mode.resumed()
        mode.page(sensor)
        mode.leave(sensor)
        assertEquals(listOf(sensor, null), made)
    }

    @Test
    fun `a page that comes before the last one has gone keeps its search`() {
        val next = ReaderMode.Search(ReaderMode.SENSOR) {}
        mode.resumed()
        mode.page(sensor)
        mode.page(next)
        mode.leave(sensor)
        assertEquals(listOf<ReaderMode.Search?>(sensor, next), made)
    }

    @Test
    fun `on the phone it is Android's reader mode`() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val nfc = shadowOf(NfcAdapter.getDefaultAdapter(activity))
        val real = ReaderMode.of(activity)
        real.resumed()
        assertFalse(nfc.isInReaderMode)
        real.always(pens)
        assertTrue(nfc.isInReaderMode)
        real.paused()
        assertFalse(nfc.isInReaderMode)
    }
}
