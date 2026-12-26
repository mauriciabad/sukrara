// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.share.ble.NearbyServerCore
import app.mauri.sukrara.share.ble.NearbyServerCore.Effect
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.owner.OwnerNearby
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Android's Bluetooth sharing ([NearbyServerCore]: the link's rules, the backlog, the limits) on Core Bluetooth, as [OwnerEngine] asks
 * for it. What differs from Android is iOS's doing: it can't end a link from this side, it says that a device is gone only of one that
 * listened, and it takes notifications until its queue is full. Everything is done one after the other, in the order it came.
 *
 * [mayGo]: what may leave the iPhone at all ([Outgoing]). [isOn]: both switches.
 */
internal class SwiftNearby(
    private val crypto: NostrCrypto,
    private val radio: Radio,
    isOn: Flow<Boolean>,
    private val mayGo: (SignedEvent) -> Boolean,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = { Instant.now().toEpochMilli() },
) : OwnerNearby {
    private val todo = Channel<() -> Unit>(Channel.UNLIMITED)
    override val status = MutableStateFlow<NearbyStatus>(NearbyStatus.Stopped)
    override val links = MutableStateFlow<List<NearbyServerCore.Named>>(emptyList())

    /** [status] with what only iOS tells apart. */
    val standing = MutableStateFlow(NearbyStanding.Off)

    private var host: OwnerNearby.Host? = null
    private var core: NearbyServerCore? = null
    private var isSwitchedOn = false
    private var isOpen = false
    private var state = RadioState.Unknown

    /** The devices that listen: of these alone iOS says when they are gone. */
    private val listening = HashSet<String>()

    /** Those that wrote and don't listen, and when: forgotten after a minute, or eight of them would keep everybody out. */
    private val silent = LinkedHashMap<String, Long>()

    /** Those whose link the rules ended, and when: iOS keeps it, so nothing more is said to them or taken from them. */
    private val shut = LinkedHashMap<String, Long>()

    /** Those with something to send for which iOS had no room. */
    private val waiting = LinkedHashSet<String>()

    /** What Core Bluetooth says. */
    private val events =
        RadioEvents { what ->
            next {
                when (what) {
                    is RadioEvent.State -> state(what.state)
                    is RadioEvent.Listens -> listens(what.device, what.longest)
                    is RadioEvent.Left -> left(what.device)
                    is RadioEvent.Wrote -> what.answer(isTaken(what))
                    is RadioEvent.Ready -> goOn()
                }
            }
        }

    init {
        scope.launch {
            for (what in todo) {
                try {
                    what()
                } catch (e: Throwable) {
                    currentCoroutineContext().ensureActive()
                    Survived.report("bluetooth", e)
                }
            }
        }
        scope.launch {
            isOn.distinctUntilChanged().collect { on ->
                next {
                    isSwitchedOn = on
                    evaluate()
                }
            }
        }
    }

    override fun start(host: OwnerNearby.Host) =
        next {
            if (this.host != null) return@next
            this.host = host
            core = NearbyServerCore(crypto, host, nowMs)
            evaluate()
        }

    override fun stop() =
        next {
            close()
            host = null
            core = null
            render()
        }

    override fun refresh() = next { evaluate() }

    override fun publish(event: SignedEvent) = next { if (mayGo(event)) core?.let { run(it.publish(event)) } }

    override fun forward(event: SignedEvent, except: String) = next { core?.let { run(it.forward(event, except)) } }

    override fun forget(follower: String) = next { core?.let { run(it.forget(follower)) } }

    override fun forgetEvents(which: (SignedEvent) -> Boolean) = next { core?.forgetEvents(which) }

    private fun next(what: () -> Unit) {
        todo.trySend(what)
    }

    private fun evaluate() {
        val wanted = isSwitchedOn && host?.wanted() == true
        if (wanted && !isOpen) {
            isOpen = true
            radio.open(events)
        } else if (!wanted) {
            close()
        }
        render()
    }

    private fun close() {
        if (!isOpen) return
        isOpen = false
        state = RadioState.Unknown
        radio.close()
        allGone()
    }

    private fun allGone() {
        core?.reset()
        listening.clear()
        silent.clear()
        shut.clear()
        waiting.clear()
    }

    private fun render() {
        val named = core?.named().orEmpty()
        links.value = named
        standing.value =
            when {
                !isOpen -> NearbyStanding.Off
                else ->
                    when (state) {
                        RadioState.Unknown -> NearbyStanding.Starting
                        RadioState.On -> NearbyStanding.On
                        RadioState.Off -> NearbyStanding.BluetoothOff
                        RadioState.NotAsked -> NearbyStanding.NotAsked
                        RadioState.Refused -> NearbyStanding.Refused
                        RadioState.Unsupported -> NearbyStanding.Unsupported
                    }
            }
        status.value =
            when (standing.value) {
                NearbyStanding.Off, NearbyStanding.Starting -> NearbyStatus.Stopped
                NearbyStanding.On -> if (named.isEmpty()) NearbyStatus.Searching else NearbyStatus.Connected(named.size)
                NearbyStanding.BluetoothOff -> NearbyStatus.BluetoothOff
                NearbyStanding.NotAsked, NearbyStanding.Refused -> NearbyStatus.NeedsPermission
                NearbyStanding.Unsupported -> NearbyStatus.Unsupported
            }
    }

    // MARK: what Core Bluetooth says

    private fun state(now: RadioState) {
        if (!isOpen) return
        // whoever was connected isn't any more, and iOS doesn't say so of each
        if (now != RadioState.On) allGone()
        state = now
        render()
    }

    private fun listens(device: String, longest: Int) {
        val c = core?.takeIf { isOpen } ?: return
        prune()
        shut -= device
        silent -= device
        listening += device
        run(c.connected(device, longest + HEAD))
        c.mtu(device, longest + HEAD)
        run(c.subscribed(device, true))
    }

    private fun left(device: String) {
        core?.disconnected(device)
        listening -= device
        silent -= device
        shut -= device
        waiting -= device
        render()
    }

    private fun goOn() {
        val c = core?.takeIf { isOpen } ?: return
        val again = waiting.toList()
        waiting.clear()
        again.forEach { run(c.retry(it)) }
    }

    /** Whether it is taken: said to the device before anything that comes of it, and whatever happens here. */
    private fun isTaken(w: RadioEvent.Wrote): Boolean =
        try {
            wrote(w)
        } catch (e: Exception) {
            Survived.report("bluetooth", e)
            false
        }

    private fun wrote(w: RadioEvent.Wrote): Boolean {
        val c = core?.takeIf { isOpen } ?: return false
        prune()
        if (w.device in shut) return false
        val mtu = w.longest + HEAD
        c.mtu(w.device, mtu)
        if (w.device !in listening) silent[w.device] = nowMs()
        val single = w.parts.singleOrNull()?.takeIf { it.offset == 0 }
        if (single != null) return c.write(w.device, single.bytes, true, false, 0, mtu).also { (_, effects) -> later(effects) }.first
        // a long write: iOS hands over all of its parts at once
        for (p in w.parts) {
            val (ok, effects) = c.write(w.device, p.bytes, true, true, p.offset, mtu)
            later(effects)
            if (!ok) return false
        }
        return c.execute(w.device, true).also { (_, effects) -> later(effects) }.first
    }

    private fun later(effects: List<Effect>) = next { run(effects) }

    private fun prune() {
        val before = nowMs() - FORGET_MS
        silent.filterValues { it < before }.keys.forEach {
            silent -= it
            core?.disconnected(it)
        }
        shut.filterValues { it < before }.keys.forEach { shut -= it }
    }

    // MARK: what the rules want

    private fun run(first: List<Effect>) {
        val c = core ?: return
        val effects = ArrayDeque(first)
        while (effects.isNotEmpty()) {
            when (val e = effects.removeFirst()) {
                is Effect.Notify ->
                    if (radio.send(e.frame, e.peer)) {
                        effects += c.notificationSent(e.peer)
                    } else {
                        c.notifyFailed(e.peer, e.frame, busy = true)
                        waiting += e.peer
                    }
                is Effect.Disconnect -> {
                    c.disconnected(e.peer)
                    waiting -= e.peer
                    silent -= e.peer
                    shut[e.peer] = nowMs()
                }
                is Effect.Incoming -> host?.onEvent(e.event, e.peer)
                is Effect.HelloLater ->
                    scope.launch {
                        delay(e.delayMs)
                        next { core?.let { run(it.helloDue(e.peer)) } }
                    }
                is Effect.Version -> host?.onVersion(e.follower, e.v)
            }
        }
        render()
    }

    private companion object {
        /** What ATT puts in front of a notification or a write: an MTU is that much longer than what iOS says fits. */
        const val HEAD = 3
        const val FORGET_MS = 60_000L
    }
}
