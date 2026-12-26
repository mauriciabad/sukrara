// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle

/**
 * THE owner of an activity's NFC reader mode (Android has one per activity: whoever switches it off, switches it off
 * for all). [always] is what the activity looks for on any of its pages (insulin pens); [page] is a page's own search
 * (the new-sensor scan), alone while it lasts, after which the activity's is back. Held only between [resumed] and
 * [paused], as Android allows. While nobody asks, reader mode is never touched: the phone pays as usual. Main thread.
 */
class ReaderMode(
    /** Puts a search in effect; null = none (Android's own tag dispatch and paying with the phone are back). */
    private val set: (Search?) -> Unit,
) {
    /** What to look for: `NfcAdapter.FLAG_READER_*`, and what to do with a tag found ([onTag], on a binder thread). */
    class Search(
        val flags: Int,
        /** How often Android checks that the tag is still there (ms); null = its own rhythm. */
        val presenceCheckMs: Int? = null,
        val onTag: (Tag) -> Unit,
    )

    private var always: Search? = null
    private var page: Search? = null
    private var resumed = false
    private var held: Search? = null

    fun always(search: Search?) {
        always = search
        follow()
    }

    fun page(search: Search) {
        page = search
        follow()
    }

    /** The page with [search] left (another page's search that came after it stays). */
    fun leave(search: Search) {
        if (page === search) page = null
        follow()
    }

    fun resumed() {
        resumed = true
        follow()
    }

    fun paused() {
        resumed = false
        follow()
    }

    private fun follow() {
        val next = (page ?: always).takeIf { resumed }
        if (next === held) return
        held = next
        set(next)
    }

    companion object {
        /**
         * An insulin pen, as Add treatment has always looked for it: without Android's NDEF check, which a NovoPen
         * fails by timing out (docs/29), and without the system's sound.
         */
        const val PEN = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS

        /** A Libre sensor (ISO 15693). */
        const val SENSOR = NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK

        fun of(activity: Activity) =
            ReaderMode { search ->
                val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return@ReaderMode
                // NFC switched off, or the activity going away meanwhile, throw: the next resume tries again
                runCatching {
                    if (search == null) {
                        adapter.disableReaderMode(activity)
                    } else {
                        val extras =
                            search.presenceCheckMs?.let { ms ->
                                Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, ms) }
                            }
                        adapter.enableReaderMode(activity, { tag -> search.onTag(tag) }, search.flags, extras)
                    }
                }
            }
    }
}

/** An activity whose pages share its [readerMode]. */
interface ReaderModeHost {
    val readerMode: ReaderMode
}
