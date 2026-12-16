// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.ble

import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.Wakes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * A [BleLink] to one device known by address (the Libre 3's NFC tap gave it, or a scan found it). It connects with autoConnect, discovers
 * services, runs GATT operations one at a time and hands everything else to the [driver].
 *
 * Reliability:
 * - every operation and the service discovery time out after [opTimeoutMs] → the driver is told and drops the link;
 *   a bond waits [bondTimeoutMs] (the person types a PIN) and then counts as not bonded;
 * - a dropped link is closed at once and a NEW connection is made after a backoff (1 s, doubling to 30 s, reset when
 *   the sensor sends data) — never `connect()` on a stale `BluetoothGatt`;
 * - a phone that fell asleep in the backoff is woken for it, less and less often while connections keep failing
 *   ([asleepMs]); once made, the connection (autoConnect) is the Bluetooth chip's to wait for, at no cost;
 * - Bluetooth off → everything closed, [LinkStatus.WaitingForBluetooth], no retries (Bluetooth on: the source starts a
 *   new link and driver);
 * - callbacks of a closed connection (late or duplicated by the stack) are ignored by their generation;
 * - a revoked Nearby devices permission → [LinkStatus.PermissionMissing], no retry loop; any other exception from the
 *   stack (adapter gone, Bluetooth turning off mid-call) → treated as a dropped link, never a crash.
 *
 * Threading: [scope] runs on ONE serial dispatcher; callbacks from Binder threads are queued into an unlimited channel
 * and handled there, as are the driver and its timers. Call every public method from that dispatcher.
 */
internal class GattLink(
    private val connector: GattConnector,
    private val address: String,
    private val driver: SensorDriver,
    private val events: SensorEvents,
    private val scope: CoroutineScope,
    private val opTimeoutMs: Long = OP_TIMEOUT_MS,
    private val bondTimeoutMs: Long = BOND_TIMEOUT_MS,
    private val log: (String) -> Unit = {},
    /** Wakes a sleeping phone for the reconnection: the backoff's delay stops with the CPU, and nothing else would wake it. */
    wakes: Wakes = Wakes.none { System.nanoTime() / 1_000_000 },
) : BleLink {
    companion object {
        const val OP_TIMEOUT_MS = 10_000L
        const val BOND_TIMEOUT_MS = 120_000L
        const val FIRST_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L

        /** How long a sleeping phone may leave the [tries]th reconnection in a row: the sensor's next reading isn't missed, then rarely. */
        internal fun asleepMs(tries: Int): Long =
            when {
                tries <= 3 -> 5_000L
                tries <= 6 -> 60_000L
                tries <= 12 -> SleepPoll.EVERY_S * 1000
                else -> SleepPoll.RARE_S * 1000
            }
    }

    private sealed interface Op {
        val characteristic: UUID

        data class Subscribe(override val characteristic: UUID) : Op {
            override fun toString() = "Subscribe"
        }

        data class Indicate(override val characteristic: UUID) : Op {
            override fun toString() = "Indicate"
        }

        class Write(override val characteristic: UUID, val value: ByteArray) : Op {
            override fun toString() = "Write"
        }

        class WriteNoResponse(override val characteristic: UUID, val value: ByteArray) : Op {
            override fun toString() = "WriteNoResponse"
        }

        data class Read(override val characteristic: UUID) : Op {
            override fun toString() = "Read"
        }

        data object Bond : Op {
            override val characteristic: UUID = UUID(0, 0)
        }
    }

    private val inbox = Channel<GattEvent>(Channel.UNLIMITED)
    private var generation = 0
    private var connection: GattConnection? = null
    private var closed = false
    private var bluetoothOff = false
    private var backoffMs = FIRST_BACKOFF_MS
    private var reconnect: Job? = null

    /** The reconnections since the sensor last sent anything. */
    private var tries = 0
    private val asleep =
        wakes.slot {
            scope
                .launch {
                    val waiting = reconnect?.takeIf { it.isActive } ?: return@launch
                    waiting.cancel()
                    orReconnect("connect") { reconnectNow() }
                }.join()
        }
    private var timeout: Job? = null
    private val ops = ArrayDeque<Op>()
    private var opRunning = false
    private var running: Op? = null
    private val timers = HashMap<Runnable, Job>()

    // each event on its own: one the driver can't take (an answer nothing expected) drops the link, which connects again,
    // and never ends the loop every later reading comes through (#315)
    private val pump: Job = scope.launch { for (e in inbox) orReconnect("event") { handle(e) } }

    fun start() = connectNow()

    /** Bluetooth went off (BluetoothStateReceiver, via the source): close now, no retries. */
    fun bluetoothOff() {
        if (closed) return
        bluetoothOff = true
        reconnect?.cancel()
        asleep.cancel()
        drop(reconnectAfter = false)
        events.onStatus(LinkStatus.WaitingForBluetooth)
    }

    // MARK: BleLink

    override val isBonded: Boolean
        get() = connection?.let { c -> runCatching { c.isBonded }.getOrDefault(false) } ?: false

    override fun subscribe(characteristic: UUID) = enqueue(Op.Subscribe(characteristic))

    override fun indicate(characteristic: UUID) = enqueue(Op.Indicate(characteristic))

    override fun write(characteristic: UUID, value: ByteArray) = enqueue(Op.Write(characteristic, value))

    override fun writeNoResponse(characteristic: UUID, value: ByteArray) = enqueue(Op.WriteNoResponse(characteristic, value))

    override fun read(characteristic: UUID) = enqueue(Op.Read(characteristic))

    override fun bond() = enqueue(Op.Bond)

    override fun disconnect() = drop(reconnectAfter = true)

    override fun close() {
        if (closed) return
        closed = true
        reconnect?.cancel()
        asleep.cancel()
        teardown()
        driver.onClosed()
        timers.values.forEach { it.cancel() }
        timers.clear()
        inbox.close()
        pump.cancel()
    }

    override fun schedule(delayMs: Long, action: Runnable) {
        timers.remove(action)?.cancel()
        timers[action] =
            scope.launch {
                delay(delayMs)
                timers.remove(action)
                orReconnect("timer") { action.run() }
            }
    }

    override fun cancel(action: Runnable) {
        timers.remove(action)?.cancel()
    }

    // MARK: connection

    private fun connectNow() {
        if (closed || connection != null) return
        if (!connector.isBluetoothOn) {
            bluetoothOff = true
            events.onStatus(LinkStatus.WaitingForBluetooth)
            return
        }
        val gen = ++generation
        guarded {
            connection = connector.connect(address, gen) { inbox.trySend(it) }
            events.onStatus(LinkStatus.Connecting)
        }
    }

    private fun scheduleReconnect() {
        events.onStatus(LinkStatus.WaitingForSensor)
        val wait = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        reconnect?.cancel()
        reconnect =
            scope.launch {
                delay(wait)
                orReconnect("connect") { reconnectNow() }
            }
        asleep.plan(wait, asleepMs(++tries))
    }

    private fun reconnectNow() {
        asleep.cancel()
        reconnect = null
        connectNow()
    }

    /** Close the current connection now; reconnect with a new one after the backoff unless closing / Bluetooth off. */
    private fun drop(reconnectAfter: Boolean) {
        val hadConnection = connection != null
        teardown()
        if (hadConnection) driver.onDisconnected()
        if (!reconnectAfter || closed || bluetoothOff) return
        scheduleReconnect()
    }

    private fun teardown() {
        timeout?.cancel()
        ops.clear()
        opRunning = false
        running = null
        val c = connection ?: return
        connection = null
        generation++ // whatever the old connection still reports is ignored
        runCatching { c.close() }.onFailure { log("close failed: ${it.javaClass.simpleName}") }
    }

    private fun handle(e: GattEvent) {
        val c = connection
        if (c == null || e.generation != generation) return
        when (e) {
            is GattEvent.ConnectionChanged -> {
                if (e.connected) {
                    events.onStatus(LinkStatus.DiscoveringServices)
                    armTimeout("service discovery") { drop(reconnectAfter = true) }
                    guarded { if (!c.discoverServices()) drop(reconnectAfter = true) }
                } else {
                    log("sensor disconnected (status ${e.status})")
                    drop(reconnectAfter = true)
                }
            }

            is GattEvent.ServicesDiscovered -> {
                timeout?.cancel()
                driver.onConnected(this, e.characteristics, e.status)
            }

            is GattEvent.OperationDone -> {
                if (running == null || running is Op.Read || running == Op.Bond) return // not what is waiting
                timeout?.cancel()
                if (e.status != 0) return driver.onLinkFailed("operation on ${short(e.characteristic)} failed: status ${e.status}")
                opRunning = false
                running = null
                pumpOps()
            }

            is GattEvent.Notification -> {
                tries = 0
                backoffMs = FIRST_BACKOFF_MS // the sensor is talking: the next drop retries quickly again
                driver.onNotification(e.characteristic, e.value)
            }

            is GattEvent.Read -> {
                if (running !is Op.Read) return
                timeout?.cancel()
                if (e.status != 0) return driver.onLinkFailed("read of ${short(e.characteristic)} failed: status ${e.status}")
                opRunning = false
                running = null
                tries = 0
                backoffMs = FIRST_BACKOFF_MS
                driver.onRead(e.characteristic, e.value)
                pumpOps()
            }

            is GattEvent.BondChanged -> {
                if (running != Op.Bond) return // a bond change nobody asked for: the next connection sees it
                bondSettled(e.bonded)
            }
        }
    }

    /** The part of a characteristic's id that differs between a sensor's characteristics: what the log says. */
    private fun short(characteristic: UUID) = "characteristic ${characteristic.toString().take(8)}"

    // MARK: operation queue (one outstanding GATT operation per connection)

    private fun enqueue(op: Op) {
        if (connection == null) return
        ops.addLast(op)
        pumpOps()
    }

    private fun bondSettled(bonded: Boolean) {
        timeout?.cancel()
        opRunning = false
        running = null
        driver.onBondChanged(bonded)
        pumpOps()
    }

    private fun pumpOps() {
        if (opRunning) return
        val c = connection ?: return
        val op = ops.removeFirstOrNull() ?: return
        opRunning = true
        running = op
        if (op == Op.Bond) {
            // already bonded: nothing to wait for; else the person has [bondTimeoutMs] to type the PIN
            if (runCatching { c.isBonded }.getOrDefault(false)) return bondSettled(true)
            armTimeout("bond", bondTimeoutMs) { if (running == Op.Bond) bondSettled(false) }
        } else {
            val what = "$op of ${short(op.characteristic)}"
            armTimeout(what) { driver.onLinkFailed("$what timed out") }
        }
        guarded {
            val issued =
                when (op) {
                    is Op.Subscribe -> c.enableNotifications(op.characteristic)
                    is Op.Indicate -> c.enableIndications(op.characteristic)
                    is Op.Write -> c.write(op.characteristic, op.value)
                    is Op.WriteNoResponse -> c.writeNoResponse(op.characteristic, op.value)
                    is Op.Read -> c.read(op.characteristic)
                    Op.Bond -> c.bond()
                }
            if (!issued) {
                timeout?.cancel()
                driver.onLinkFailed("$op of ${short(op.characteristic)} rejected")
            }
        }
    }

    private fun armTimeout(what: String, afterMs: Long = opTimeoutMs, onTimeout: () -> Unit) {
        timeout?.cancel()
        timeout =
            scope.launch {
                delay(afterMs)
                log("$what timed out")
                orReconnect(what) { onTimeout() }
            }
    }

    /**
     * Runs a piece of the link's work; whatever it throws is a dropped link (reconnect with backoff), never the end of
     * the work after it: the sensor's readings depend on it.
     */
    @Suppress("TooGenericExceptionCaught")
    private inline fun orReconnect(
        what: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Survived.report("sensor link $what", e)
            if (closed || bluetoothOff) return
            // the driver may be what failed: telling it that the link is gone must not throw again
            val had = connection != null
            teardown()
            if (had) runCatching { driver.onDisconnected() }
            scheduleReconnect()
        }
    }

    /**
     * Runs a Bluetooth call. A revoked permission stops the link with a state the person can act on; anything else
     * the stack throws is a dropped link (reconnect with backoff), never an exception that would stop the source.
     */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: SecurityException) {
            log("Bluetooth permission missing")
            close()
            events.onStatus(LinkStatus.PermissionMissing)
        } catch (e: Exception) {
            log("Bluetooth call failed: ${e.javaClass.simpleName}")
            if (connection != null) {
                drop(reconnectAfter = true)
            } else if (!closed && !bluetoothOff) {
                scheduleReconnect()
            }
        }
    }
}
