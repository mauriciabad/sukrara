// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.share.ble.NearbyCentralCore
import app.mauri.sukrara.share.ble.NearbyLink
import app.mauri.sukrara.share.ble.NearbyServerCore
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.ble.NearbyTransport
import app.mauri.sukrara.share.ble.NearbyTransportFactory
import app.mauri.sukrara.share.crypto.SdkNostrCrypto
import app.mauri.sukrara.share.follower.FollowerEngine
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The phone nearby (docs/67): the windows' process has the radio, which finds a phone, connects and moves its frames. What they mean, whose phone
 * it is and when a silence is too long is Android's own ([NearbyCentralCore]). The radio has one phone at a time, so it serves one [Search] at a
 * time: the last that began, and the one before gets it back.
 */
class WindowRadio(
    private val scope: CoroutineScope,
    private val tell: (ToWindow) -> Unit,
    /** Never jumps, and goes on through a sleep (ms). */
    private val elapsed: () -> Long,
    private val log: (String) -> Unit,
    private val checkMs: Long = NearbyCentralCore.CHECK_MS,
) : NearbyTransportFactory {
    private val crypto by lazy { SdkNostrCrypto() }

    // one thread at a time: the pipe's, the engine's and the checks' ([held])
    private val searches = ArrayList<Search>()

    /** The connected phone: its address names this connection, and nobody. */
    private var phone: String? = null

    /** What the window last said of a radio without a phone. */
    private var state: NearbyStatus = NearbyStatus.Searching

    /** The last phone that was left alone for a while because its connections fail. */
    private var failing: String? = null

    /** The phones left alone as somebody else's ([Search.leave]). A new search may be for just one of them, so it starts without this. */
    private val others = LinkedHashSet<String>()

    /** They may be connected again at once. */
    private fun forgetOthers() {
        others.forEach { tell(LeavePhone(it, 0)) }
        others.clear()
    }

    override fun create(identity: NearbyLink.Identity): NearbyTransport = Search(identity)

    /** What the window says of its radio. Nothing of a phone that isn't the connected one counts: it was left meanwhile. */
    fun hear(m: ToLogic) =
        held {
            when (m) {
                is Nearby -> nearby(m)
                is Frame -> if (m.phone == phone) searches.last().core.received(Base64.getDecoder().decode(m.frame))
                is Wrote -> if (m.phone == phone) searches.last().core.wrote(m.ok)
                else -> Unit
            }
        }

    /** *Reconnect now*: from the start, also with a phone that is connected. */
    fun again() =
        held {
            if (searches.isEmpty()) return@held
            over()
            failing?.let { tell(LeavePhone(it, 0)) }
            forgetOthers()
            tell(Radio(on = false))
            tell(Radio(on = true))
        }

    private fun nearby(m: Nearby) {
        when (m.state) {
            "open" -> open(m.phone ?: return, m.mtu ?: 0)

            "closed" -> {
                val left = m.phone?.takeIf { it == phone } ?: return
                over()
                waits(left, searches.last().core.failed())
            }

            "searching" -> without(NearbyStatus.Searching)

            "off" -> without(NearbyStatus.BluetoothOff)

            "refused" -> without(NearbyStatus.NeedsPermission)

            "missing" -> without(NearbyStatus.Unsupported)
        }
    }

    private fun open(
        now: String,
        mtu: Int,
    ) {
        over()
        // nobody looks any more: the window has been told, and leaves it
        val core = searches.lastOrNull()?.core ?: return
        phone = now
        log("a phone is connected")
        core.connecting(now)
        core.connected(maxOf(mtu, NearbyServerCore.DEFAULT_MTU))
    }

    private fun without(now: NearbyStatus) {
        over()
        if (now != state) log("the radio: $now")
        state = now
        searches.forEach { it.core.says(now) }
    }

    /** The phone that was connected isn't any more. */
    private fun over() {
        phone ?: return
        phone = null
        log("the phone is gone")
        searches.last().core.run {
            gone()
            searching()
        }
    }

    /** Ends the connection there is; [wait]: until the next one to that phone (ms). */
    private fun hangUp(wait: Long = NearbyCentralCore.RESCAN_MS) {
        val left = phone ?: return
        over()
        if (wait <= NearbyCentralCore.RESCAN_MS) tell(LeavePhone(left, 0)) else waits(left, wait)
    }

    /** By itself the window looks again after [NearbyCentralCore.RESCAN_MS]; for the rest of [wait] it leaves [left] alone. */
    private fun waits(
        left: String,
        wait: Long,
    ) {
        val more = (wait - NearbyCentralCore.RESCAN_MS) / 1_000
        failing = left.takeIf { more > 0 }
        if (more > 0) tell(LeavePhone(left, more.toInt()))
    }

    /** What fails here never reaches the pipe's thread: this process would end by it, and its alerts. */
    private fun held(block: () -> Unit) {
        synchronized(searches) {
            try {
                block()
            } catch (e: RuntimeException) {
                log("failed: ${e.javaClass.simpleName}")
            } catch (e: Error) {
                // whatever dies here leaves the phone, as another person's, and never ends this process
                log("died: ${e.javaClass.simpleName}")
                val left = phone ?: return
                over()
                tell(LeavePhone(left, FollowerEngine.LEAVE_OTHER_PHONE_S.toInt()))
            }
        }
    }

    private inner class Search(identity: NearbyLink.Identity) : NearbyTransport {
        val core: NearbyCentralCore =
            NearbyCentralCore(
                identity,
                crypto,
                object : NearbyCentralCore.Radio {
                    override val phone get() = this@WindowRadio.phone

                    override fun now() = elapsed()

                    override fun post(block: () -> Unit) = true.also { held(block) }

                    override fun write(frame: ByteArray) {
                        phone?.let { tell(SendFrame(it, Base64.getEncoder().encodeToString(frame))) }
                    }

                    override fun reconnect() = hangUp(core.failed())
                },
            )

        /** A follow whose wearer hasn't said yes. */
        private val waits = identity.identity != null && identity.sid == null

        /**
         * She has: this connection goes ([Following]), and the next one brings everything again, over her history. The engine never takes the same
         * event twice, so what it still took from this one would be missing there for good.
         */
        @Volatile private var saidYes = false
        override val events = core.events.filter { !saidYes }
        override val status get() = core.status
        private var ended = false
        private var checks: Job? = null

        override fun start() =
            held {
                if (ended || this in searches) return@held
                // it was connected for another search, whose greeting it has had
                hangUp()
                forgetOthers()
                searches += this
                if (searches.size == 1) {
                    state = NearbyStatus.Searching
                    log("looks for a phone")
                    tell(Radio(on = true))
                }
                core.says(state)
                checks =
                    scope.launch {
                        while (true) {
                            delay(checkMs)
                            held { core.check() }
                        }
                    }
            }

        override fun stop() =
            held {
                if (ended) return@held
                ended = true
                checks?.cancel()
                if (searches.lastOrNull() === this) {
                    // the last one's phone the window leaves with the radio
                    if (searches.size > 1) hangUp() else over()
                }
                val looked = searches.remove(this)
                core.stop()
                if (looked && searches.isEmpty()) {
                    log("looks for no phone")
                    tell(Radio(on = false))
                }
            }

        override fun update(identity: NearbyLink.Identity) {
            if (waits && identity.sid != null) saidYes = true else core.update(identity)
        }

        override suspend fun send(event: SignedEvent) = core.send(event)

        override fun leave(
            phone: String,
            seconds: Long,
        ) = held {
            if (searches.lastOrNull() !== this) return@held
            if (phone == this@WindowRadio.phone) over()
            // a phone changes its address: the oldest are over
            if (others.size >= MOST_OTHERS) others.remove(others.first())
            others += phone
            tell(LeavePhone(phone, seconds.toInt()))
        }

        /** The window looks all the time, and by itself again as soon as Bluetooth is there. */
        override fun refresh() = Unit
    }

    private companion object {
        /** More than are left alone in one search. */
        const val MOST_OTHERS = 100
    }
}
