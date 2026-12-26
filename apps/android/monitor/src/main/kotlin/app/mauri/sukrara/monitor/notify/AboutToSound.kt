// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlin.coroutines.CoroutineContext

/**
 * Whether a sound of Sukrara's is about to be asked of Android, for what has to give way to it: the treatment form's microphone (#200).
 * Android decides about a notification's sound 0.2 to 0.35 s after its post, and plays none, not an alarm's either, while a speech
 * recogniser has the phone's sound to itself (docs/15 "Has it rung?"). So it is said first of all in a ring
 * ([app.mauri.sukrara.monitor.alerts.AlertNotifier.awake]) and right before a notice that sounds ([SoundGap]), never for a post without
 * sound; what isn't said, and why, is in docs/15.
 *
 * No ring waits for whoever looks at this, nor fails with them: [begins] puts down a number, and who looks does so on other threads.
 */
class AboutToSound(
    /** A clock in ms that never jumps. */
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    /** Where [now] is told, never where [begins] is said. */
    private val on: CoroutineContext = Dispatchers.Default,
) {
    private val since = MutableStateFlow<Long?>(null)

    /** A sound sets out now. Whatever goes wrong in here, the ring goes on. */
    fun begins() {
        runCatching { since.value = clock() }
    }

    /** True from [begins] until Android has decided about the sound. What starts to listen after that keeps no sound away. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val now: Flow<Boolean> =
        since
            .transformLatest { at ->
                val left = if (at == null) 0L else at + DECIDED_MS - clock()
                if (left > 0) {
                    emit(true)
                    delay(left)
                }
                emit(false)
            }.distinctUntilChanged()
            .flowOn(on)

    companion object {
        /**
         * How long after a ring sets out Android has surely decided (ms): a post takes 0.1 s, a second on a busy phone, after up to
         * 1.1 s of [SoundGap]. A slower alert still has its sound: Sukrara plays what Android didn't
         * ([app.mauri.sukrara.monitor.alerts.RingProof]).
         */
        const val DECIDED_MS = 3_000L

        /** The process's one, as [SoundGap.shared]. */
        val shared: AboutToSound by lazy { AboutToSound() }
    }
}
