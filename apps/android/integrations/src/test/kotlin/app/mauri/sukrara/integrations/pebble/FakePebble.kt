// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * The Pebble app and its watches, as the app's source says they behave (github.com/coredevices/mobileapp e806799,
 * libpebble3 `pebblekit/two`; Gravel 3aa9861 the same):
 * - `PebbleSenderReceiver.sendDataToPebble`: another app open, then no permission, before anything is sent; a watch that
 *   isn't connected; no answer in 10 s (`WATCH_SENDING_TIMEOUT`);
 * - `PebbleKit2.sendMessage`: a watch app that closes while a message is on its way ends it as "another app open", whether or
 *   not the watch had it;
 * - `startAppOnTheWatch`: always a success, whatever the watch does;
 * - the watch answers after the app's callback has run (PebbleOS `app_message_inbox_receive`).
 */
internal class FakePebble : PebblePort {
    data class Got(
        val watch: String,
        val uuid: String,
        val parts: Map<Int, ByteArray>,
    ) {
        /** The kinds it announces, as the watch reads them. */
        val rings: List<String> get() {
            val bits = parts[PebblePlan.KEY_RING]?.get(0)?.toInt() ?: return emptyList()
            return PebbleLink.KINDS.filterIndexed { i, _ -> (bits shr i) and 1 == 1 }
        }
    }

    var phoneApps = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Known)

    /** The connected watches, each with the UUID of what is open on it. */
    val screens = LinkedHashMap<String, String?>()

    /** Android ended the Pebble app, and it doesn't come back. */
    var dead = false
    var allowed = true

    /** How long the watch takes to answer. */
    var takesMs = 300L
    var busy = false

    /** What happens while a message is on its way, and while the watch has it but its answer isn't back yet. */
    var onTheWay: () -> Unit = {}
    var beforeAnswer: () -> Unit = {}

    /** What opening Sukrara on the watch does. */
    var onOpen: suspend (watch: String, uuid: String) -> Unit = { _, _ -> }

    /** What reached a watch app's callback. */
    val got = mutableListOf<Got>()
    var tries = 0
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

    /** Whether Sukrara lets the Pebble app bind it, each time it said so. */
    val receives = mutableListOf<Boolean>()

    override fun receive(on: Boolean) {
        receives += on
    }

    fun tell() {
        changed.tryEmit(Unit)
    }

    /** How often Android was asked which Pebble apps are here. */
    var looks = 0

    override fun installed() = phoneApps.also { looks++ }

    override suspend fun watches(app: PebblePhoneApp): List<PebbleDevice>? =
        if (dead) null else screens.map { (id, open) -> PebbleDevice(id, "Pebble Time 2", "emery", open) }

    override fun changes(app: PebblePhoneApp): Flow<Unit> = changed

    override suspend fun send(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
        parts: Map<Int, ByteArray>,
    ): PebbleSent {
        tries++
        if (dead) return PebbleSent.NoAnswer
        if (watch !in screens) return PebbleSent.NotConnected
        if (screens[watch] != uuid) return PebbleSent.Closed
        if (!allowed) return PebbleSent.NotAllowed
        onTheWay()
        delay(takesMs.coerceAtMost(10_000))
        if (takesMs >= 10_000) return PebbleSent.NoAnswer
        if (busy) return PebbleSent.Refused
        if (screens[watch] != uuid) return PebbleSent.Closed
        got += Got(watch, uuid, parts)
        beforeAnswer()
        return if (screens[watch] == uuid) PebbleSent.Taken else PebbleSent.Closed
    }

    override suspend fun open(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
    ): Boolean {
        if (dead) return false
        onOpen(watch, uuid)
        return true
    }
}
