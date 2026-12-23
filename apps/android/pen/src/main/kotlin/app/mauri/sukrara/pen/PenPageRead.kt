// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.nfc.Tag
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * A pen read on a page of Sukrara, by the page's [activity] in front: opening the read's window for it would end reader
 * mode, and the pen would be gone. That window opens for the result ([showResults]).
 */
class PenPageRead(
    private val activity: ComponentActivity,
    private val pens: PensModule,
) {
    /** *Reading your pen…* covers the page ([PenReadingHere]) until the result's window opens. */
    var reading by mutableStateOf(false)
        private set

    fun read(tag: Tag) {
        activity.lifecycleScope.launch {
            val r =
                pens.readTag(tag, activity.window.decorView, PenWay.Open) {
                    reading = activity.lifecycle.currentState == Lifecycle.State.RESUMED
                }
            if (r !is TagRead.Shown) reading = false
        }
    }

    /**
     * While the page is in front: the result of a read of Sukrara's pages opens in its window, also one that ended while
     * the page was being recreated (the phone turned) or Sukrara wasn't on the screen ([PenUnseen]).
     */
    suspend fun showResults() {
        pens.unseen.results.collect { r ->
            // the page's *Reading your pen…* goes as the window comes ([paused])
            if (pens.unseen.take(r, pens.pens.read.value) && PenReadActivity.showLast(activity)) {
                PenHaptics.play(activity.window.decorView, r.feel)
            } else {
                reading = false
            }
        }
    }

    fun paused() {
        reading = false
    }
}

/**
 * The result of a read made on Sukrara's pages until a window shows it. The dose is logged whether somebody sees it or
 * not, so whoever saw nothing would type it again.
 */
class PenUnseen(
    private val elapsed: () -> Long,
) {
    private val last = MutableStateFlow<Pair<TagRead.Shown, Long>?>(null)

    val results = last.filterNotNull().map { it.first }

    fun came(r: TagRead.Shown) {
        last.value = r to elapsed()
    }

    /** Takes [r] to show it; false = too late ([KEPT_MS]), or [now], what the window would show, is another by now. */
    fun take(
        r: TagRead.Shown,
        now: PenReadState?,
    ): Boolean {
        val at = last.value?.takeIf { it.first === r }?.second ?: return false
        last.value = null
        return now == r.state && elapsed() - at <= KEPT_MS
    }

    companion object {
        /** Later than this a result would look like a pen just read: the dose is in the treatment list. */
        const val KEPT_MS = 10 * 60_000L
    }
}
