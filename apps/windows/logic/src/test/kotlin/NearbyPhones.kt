// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.ble.Reassembler
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.ble.NearbyServerCore
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.owner.OwnerNearby
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

/** What a connection does for the phone: its frames, and its hanging up. */
class Connection(val frame: (ByteArray) -> Unit, val closed: () -> Unit)

/**
 * A wearer's phone as the PC's Bluetooth meets it: Android's own server side ([NearbyServerCore]), and of `AndroidNearbyServer` when it is there
 * to be found and what it does with each effect. No radio: [MadeUpRadio] calls it.
 */
class PhoneNearby(val address: String) : OwnerNearby {
    override val status = MutableStateFlow<NearbyStatus>(NearbyStatus.Searching)
    override val links = MutableStateFlow<List<NearbyServerCore.Named>>(emptyList())
    private var host: OwnerNearby.Host? = null
    private var core: NearbyServerCore? = null
    private var connection: Connection? = null
    private var rx = Reassembler(System::currentTimeMillis)

    /** The kinds of message the PC wrote to it. */
    val heard: MutableList<String> = CopyOnWriteArrayList()

    var inRange = true
        @Synchronized set(now) {
            field = now
            refresh()
        }

    @Synchronized
    override fun start(host: OwnerNearby.Host) {
        this.host = host
        core = NearbyServerCore(OwnerFixtures.crypto, host, System::currentTimeMillis)
    }

    @Synchronized
    override fun stop() {
        hangUp()
        host = null
        core = null
    }

    /** As `AndroidNearbyServer.evaluate`: it is there while someone follows or *Pair nearby* is open, and else gone at once, connected or not. */
    @Synchronized
    override fun refresh() {
        if (!isThere()) hangUp()
    }

    private fun isThere(): Boolean {
        val h = host ?: return false
        return inRange && h.sid() != null && (h.followers().isNotEmpty() || h.pairing() != null)
    }

    @Synchronized
    override fun publish(event: SignedEvent) = run(core?.publish(event))

    @Synchronized
    override fun forward(event: SignedEvent, except: String) = run(core?.forward(event, except))

    @Synchronized
    override fun forget(follower: String) = run(core?.forget(follower))

    /** An event as another device near it would write it. */
    @Synchronized
    fun hears(event: SignedEvent) = checkNotNull(host).onEvent(event, "another")

    /** False = it isn't there. */
    @Synchronized
    fun connects(to: Connection): Boolean {
        val c = core?.takeIf { isThere() && connection == null } ?: return false
        connection = to
        rx = Reassembler(System::currentTimeMillis)
        run(c.connected(PC, MTU))
        run(c.subscribed(PC, true))
        return true
    }

    /** One frame of the PC's; false = refused. */
    @Synchronized
    fun writes(frame: ByteArray): Boolean {
        val c = core?.takeIf { connection != null } ?: return false
        rx.add(frame)?.let(BleMessages::parse)?.let { heard += it.type }
        val (ok, effects) = c.write(PC, frame, toRx = true, prepared = false, offset = 0, mtu = MTU)
        run(effects)
        return ok
    }

    @Synchronized
    fun hangUp() {
        val was = connection ?: return
        connection = null
        core?.disconnected(PC)
        was.closed()
    }

    private fun run(effects: List<NearbyServerCore.Effect>?) {
        val c = core ?: return
        val todo = ArrayDeque(effects.orEmpty())
        while (true) {
            when (val e = todo.removeFirstOrNull() ?: break) {
                is NearbyServerCore.Effect.Notify -> {
                    connection?.frame?.invoke(e.frame)
                    todo += c.notificationSent(e.peer)
                }

                is NearbyServerCore.Effect.Disconnect -> hangUp()

                is NearbyServerCore.Effect.Incoming -> host?.onEvent(e.event, e.peer)

                is NearbyServerCore.Effect.HelloLater -> LATER.schedule(Runnable { due(e.peer) }, e.delayMs, TimeUnit.MILLISECONDS)

                is NearbyServerCore.Effect.Version -> host?.onVersion(e.follower, e.v)
            }
        }
        links.value = c.named()
    }

    @Synchronized
    private fun due(peer: String) = run(core?.helloDue(peer))

    companion object {
        private const val PC = "pc"
        const val MTU = 185
        private val LATER = daemon()

        fun daemon() = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }!!
    }
}

/**
 * The windows' side of the phone nearby, as docs/67 and its `NearbyRadio.cs` have it, over [phones] that aren't there: finds one, connects, moves
 * the frames, says what became of each. It looks again after a moment, not after 3 s.
 */
class MadeUpRadio(private vararg val phones: PhoneNearby) : AutoCloseable {
    /** Says something to the logic. */
    @Volatile var say: (ToLogic) -> Unit = {}

    /** Why there is no Bluetooth: `off`, `refused`, `missing`. */
    @Volatile var blocked: String? = null

    /** The phones it was told to leave, and for how long. */
    val left: MutableList<LeavePhone> = CopyOnWriteArrayList()

    // on its own thread
    private val turn = PhoneNearby.daemon()
    private var on = false
    private var said: String? = null
    private var open: PhoneNearby? = null
    private var number = 0
    private var next = System.nanoTime()
    private val avoided = HashMap<String, Long>()

    init {
        turn.scheduleWithFixedDelay({ safely(::look) }, 0, 50, TimeUnit.MILLISECONDS)
    }

    fun hear(m: ToWindow) {
        if (m !is Radio && m !is SendFrame && m !is LeavePhone) return
        then {
            when (m) {
                is Radio -> {
                    on = m.on
                    said = null
                    if (!on) leave()
                }

                is LeavePhone -> {
                    left += m
                    avoided[m.phone] = System.nanoTime() + m.seconds * 1_000_000_000L
                    if (open?.address == m.phone) leave()
                }

                is SendFrame -> {
                    val to = open?.takeIf { it.address == m.phone }
                    val ok = to?.writes(Base64.getDecoder().decode(m.frame)) == true
                    if (to == null || open == to) say(Wrote(m.phone, ok))
                }

                else -> Unit
            }
        }
    }

    private fun then(what: () -> Unit) {
        turn.execute { safely(what) }
    }

    /** The process may be gone. */
    private fun safely(what: () -> Unit) {
        runCatching(what).onFailure { println("the made-up radio: $it") }
    }

    private fun state(now: String) {
        if (said == now) return
        said = now
        say(Nearby(now))
    }

    private fun look() {
        if (!on) return
        blocked?.let {
            leave()
            return state(it)
        }
        if (open != null || System.nanoTime() < next) return
        state("searching")
        for (phone in phones) {
            if ((avoided[phone.address] ?: Long.MIN_VALUE) > System.nanoTime()) continue
            val n = ++number
            // what it sends as it connects comes after `open`: this thread is busy till then
            val connection =
                Connection(
                    frame = { f -> then { if (n == number && open != null) say(Frame(phone.address, Base64.getEncoder().encodeToString(f))) } },
                    closed = { then { if (n == number) leave() } },
                )
            if (!phone.connects(connection)) continue
            open = phone
            said = null
            say(Nearby("open", phone.address, PhoneNearby.MTU))
            return
        }
    }

    private fun leave() {
        val was = open ?: return
        open = null
        next = System.nanoTime() + 300_000_000
        was.hangUp()
        say(Nearby("closed", was.address))
    }

    /** Its process has gone: whoever was connected is free for the next one's. */
    override fun close() {
        then {
            on = false
            leave()
        }
        turn.shutdown()
        turn.awaitTermination(5, TimeUnit.SECONDS)
    }
}
