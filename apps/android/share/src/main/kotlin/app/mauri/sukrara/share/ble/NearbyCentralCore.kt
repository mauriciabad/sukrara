// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.ble

import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.ble.BleMessages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The follower's side of the Bluetooth share link that is the same over every radio (what [NearbyServerCore] is for the
 * wearer): it carries out what [NearbyLink] says, knows who waits for what is sent, and when a silence is too long
 * (HELLO again after [SILENCE_HELLO_MS] without a notification, the link dropped after [SILENCE_DROP_MS]). The [Radio]
 * finds a phone, connects and moves its frames ([AndroidNearbyCentral]; on Windows the app beside the logic). Not
 * thread-safe: all but [events], [status], [update] and [send] is called on the radio's one thread.
 */
class NearbyCentralCore(
    identity: NearbyLink.Identity,
    crypto: NostrCrypto,
    private val radio: Radio,
) {
    /** What only the radio can do. */
    interface Radio {
        /** The phone that is connected, or being connected to: its address now. */
        val phone: String?

        /** Monotonic: silences never stretch when the wall clock jumps. */
        fun now(): Long

        /** Runs [block] on the radio's one thread; false = that thread is gone. */
        fun post(block: () -> Unit): Boolean

        /** Writes [frame] to the phone that is connected (with response), answered with [wrote]. */
        fun write(frame: ByteArray)

        /** This connection is of no more use: ends it ([gone]) and looks again later ([failed]). */
        fun reconnect()
    }

    private val link = NearbyLink(identity, crypto, System::currentTimeMillis)
    private val channel = Channel<NearbyEvent>(Channel.UNLIMITED)
    val events: Flow<NearbyEvent> = channel.receiveAsFlow()
    private val _status = MutableStateFlow<NearbyStatus>(NearbyStatus.Stopped)
    val status: StateFlow<NearbyStatus> = _status.asStateFlow()

    // the radio's thread only
    private var stopped = false
    private var lastData = 0L
    private var lastHello = 0L
    private var nextToken = 0
    private val sends = HashMap<Int, CompletableDeferred<Boolean>>()

    /** Every send not answered yet (also those the radio's thread never came to): failed on stop. */
    private val outstanding = ConcurrentHashMap.newKeySet<CompletableDeferred<Boolean>>()
    private var failures = 0

    /** A new key (first one, new epoch): HELLO again so the phone answers an INFO we can check now (B§5). */
    fun update(identity: NearbyLink.Identity) {
        radio.post {
            if (link.identity != identity) {
                link.identity = identity
                if (link.isConnected) hello()
            }
        }
    }

    suspend fun send(event: SignedEvent): Boolean {
        val done = CompletableDeferred<Boolean>()
        outstanding += done
        val queued =
            radio.post {
                if (stopped) {
                    done.complete(false)
                } else {
                    val token = ++nextToken
                    sends[token] = done
                    apply(link.send(event, token))
                }
            }
        // the thread is gone (stopped): nothing will answer
        if (!queued || stopped) done.complete(false)
        return try {
            withTimeoutOrNull(SEND_TIMEOUT_MS) { done.await() } ?: false
        } finally {
            outstanding -= done
        }
    }

    /** What the radio can do now: looking, or why it can't. */
    fun says(now: NearbyStatus) {
        _status.value = now
    }

    /** A connection to [phone] begins. */
    fun connecting(phone: String) {
        channel.trySend(NearbyEvent.Connecting(phone))
    }

    /** Notifications are on; [mtu] = the negotiated ATT MTU. */
    fun connected(mtu: Int) {
        lastData = radio.now()
        lastHello = radio.now()
        apply(link.connected(mtu, NearbyLink.nonce()))
    }

    /** A notification on TX. */
    fun received(frame: ByteArray) {
        lastData = radio.now()
        apply(link.received(frame))
    }

    /** The write response for the frame in flight; a failed one drops the link. */
    fun wrote(ok: Boolean) {
        apply(link.wrote(ok))
        if (!ok) radio.reconnect()
    }

    /** Every [CHECK_MS]: is the phone silent for too long? */
    fun check() {
        if (!link.isConnected) return
        val silent = radio.now() - lastData
        if (silent > SILENCE_DROP_MS) {
            radio.reconnect()
        } else if (silent > SILENCE_HELLO_MS && radio.now() - lastHello > SILENCE_HELLO_MS) {
            hello()
        }
    }

    /** The connection is over: what was queued fails. */
    fun gone() {
        apply(link.disconnected())
    }

    /** No longer connected to the wearer's phone, but looking for it. */
    fun searching() {
        if (_status.value is NearbyStatus.Connected) _status.value = NearbyStatus.Searching
    }

    /** A connection failed. How long until the next: 3 s, doubling while they keep failing (status 133 and the like), up to a minute. */
    fun failed(): Long {
        val wait = minOf(RESCAN_MS shl minOf(failures, 5), MAX_BACKOFF_MS)
        failures++
        return wait
    }

    /** Terminal, after [gone]. */
    fun stop() {
        stopped = true
        outstanding.forEach { it.complete(false) }
        _status.value = NearbyStatus.Stopped
        channel.close()
    }

    private fun hello() {
        lastHello = radio.now()
        apply(link.hello(NearbyLink.nonce()))
    }

    /** Carries out the link's effects. */
    private fun apply(effects: List<NearbyLink.Effect>) {
        for (e in effects) {
            when (e) {
                is NearbyLink.Effect.Write -> {
                    radio.write(e.frame)
                }

                is NearbyLink.Effect.Event -> {
                    channel.trySend(NearbyEvent.Event(e.event))
                }

                is NearbyLink.Effect.Info -> {
                    // "Connected" only once the phone proved it's our wearer's (never someone else's phone)
                    if (e.owner == BleMessages.Owner.Ours) {
                        _status.value = NearbyStatus.Connected(1)
                        failures = 0
                    }
                    radio.phone?.let { channel.trySend(NearbyEvent.Info(e.owner, it, e.pairing, e.other, e.version)) }
                }

                is NearbyLink.Effect.Sent -> {
                    sends.remove(e.token)?.complete(e.ok)
                }
            }
        }
    }

    companion object {
        const val SILENCE_HELLO_MS = 180_000L
        const val SILENCE_DROP_MS = 300_000L
        const val RESCAN_MS = 3_000L

        /** How often the radio calls [check]. */
        const val CHECK_MS = 30_000L
        private const val MAX_BACKOFF_MS = 60_000L
        private const val SEND_TIMEOUT_MS = 60_000L
    }
}
