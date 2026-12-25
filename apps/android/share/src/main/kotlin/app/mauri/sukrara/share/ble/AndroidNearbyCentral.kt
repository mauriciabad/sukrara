// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.ble.BleUuids
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The follower's GATT client for the wearer's phone (ogs-ble B§6; the protocol is [NearbyLink], and [NearbyCentralCore]
 * has what isn't the radio's: the sends, the silences, the backoff). Scans by service UUID (the wearer's address
 * rotates, B§3), one connection at a time with a [CONNECT_TIMEOUT_MS] timeout (that phone skipped for a minute), MTU
 * 517, notifications on TX, every GATT operation with an [OP_TIMEOUT_MS] timeout (a stuck one drops the link), a NEW
 * `BluetoothGatt` per connection (closed, never reused). Bluetooth off → [NearbyStatus.BluetoothOff], on → scan again.
 * A revoked permission stops it with [NearbyStatus.NeedsPermission], never a crash. Every callback runs on one handler
 * thread.
 */
@SuppressLint("MissingPermission") // behind granted(); every stack call is wrapped for a SecurityException
class AndroidNearbyCentral(
    private val context: Context,
    crypto: NostrCrypto,
    identity: NearbyLink.Identity,
) : NearbyTransport {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val thread = HandlerThread("sukrara-nearby-central").apply { start() }
    private val handler = Handler(thread.looper)
    private val core =
        NearbyCentralCore(
            identity,
            crypto,
            object : NearbyCentralCore.Radio {
                override val phone get() = device

                override fun now() = this@AndroidNearbyCentral.now()

                override fun post(block: () -> Unit) = handler.post { guarded(block) }

                override fun write(frame: ByteArray) = this@AndroidNearbyCentral.write(frame)

                override fun reconnect() = reconnectLater()
            },
        )
    override val events: Flow<NearbyEvent> = core.events
    override val status: StateFlow<NearbyStatus> = core.status

    // handler thread only
    private var stopped = false
    private var scanning = false
    private var gatt: BluetoothGatt? = null
    private var device: String? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private var generation = 0
    private val skip = HashMap<String, Long>()
    private var opTimeout: Runnable? = null
    private var receiverOn = false

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handler.post { evaluate() }
            }
        }

    override fun start() =
        post {
            if (stopped || receiverOn) return@post
            context.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
            receiverOn = true
            handler.postDelayed(watchdog, NearbyCentralCore.CHECK_MS)
            evaluate()
        }

    override fun stop() =
        post {
            stopped = true
            if (receiverOn) runCatching { context.unregisterReceiver(receiver) }
            receiverOn = false
            handler.removeCallbacksAndMessages(null)
            drop()
            core.stop()
            thread.quitSafely()
        }

    override fun update(identity: NearbyLink.Identity) = core.update(identity)

    override suspend fun send(event: SignedEvent): Boolean = core.send(event)

    override fun leave(phone: String, seconds: Long) =
        post {
            skip[phone] = now() + seconds * 1000
            // the link may have moved on to another phone (ours) since that INFO: leave only that phone
            if (device != phone) return@post
            drop()
            core.searching()
            retryIn(NearbyCentralCore.RESCAN_MS)
        }

    override fun refresh() = post { evaluate() }

    /** Scan (or keep the link) for what holds now, and say why not in [status]. */
    private fun evaluate() {
        if (stopped) return
        val adapter = manager?.adapter
        val blocked =
            when {
                adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) -> NearbyStatus.Unsupported
                !adapter.isEnabled -> NearbyStatus.BluetoothOff
                !granted() -> NearbyStatus.NeedsPermission
                else -> null
            }
        if (blocked != null) {
            drop()
            core.says(blocked)
            return
        }
        if (gatt == null && !scanning) scan(adapter!!)
    }

    private fun granted() = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Android allows 5 scan starts per 30 s per app ([ScanStartBudget.App], shared with the app's other central) and
     * turns a scan older than 30 min into an opportunistic one: a long search restarts every [SCAN_RESTART_MS].
     */
    private fun scan(adapter: BluetoothAdapter) {
        // null right after Bluetooth comes on: try again shortly
        val scanner = adapter.bluetoothLeScanner ?: return retryIn(NearbyCentralCore.RESCAN_MS)
        val wait = ScanStartBudget.App.take(now())
        if (wait > 0) {
            core.says(NearbyStatus.Searching)
            retryIn(wait)
            return
        }
        handler.removeCallbacks(restartScan)
        handler.postDelayed(restartScan, SCAN_RESTART_MS)
        guarded {
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(BleUuids.SERVICE)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(),
                scanCallback,
            )
            scanning = true
            core.says(NearbyStatus.Searching)
        }
    }

    private fun stopScan() {
        if (scanning) runCatching { manager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        scanning = false
    }

    private val scanCallback =
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = post { found(result.device) }

            override fun onScanFailed(errorCode: Int) =
                post {
                    scanning = false
                    retryIn(SCAN_RETRY_MS)
                }
        }

    private fun found(d: BluetoothDevice) {
        skip.entries.removeIf { it.value <= now() }
        if (stopped || gatt != null || (skip[d.address] ?: 0) > now()) return
        stopScan()
        val g = generation + 1
        generation = g
        device = d.address
        mtu = 23
        gatt = guarded { d.connectGatt(context, false, callback(g), BluetoothDevice.TRANSPORT_LE) }
        if (gatt == null) return reconnectLater()
        core.connecting(d.address)
        armTimeout(CONNECT_TIMEOUT_MS) {
            device?.let { skip[it] = now() + SKIP_MS }
        }
    }

    /** One callback object per connection: a late callback of a closed one is ignored by its [g]. */
    private fun callback(g: Int) =
        object : BluetoothGattCallback() {
            private fun on(block: (BluetoothGatt) -> Unit) =
                post {
                    val current = gatt
                    if (g == generation && current != null) block(current)
                }

            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) =
                on { gt ->
                    if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                        armTimeout(OP_TIMEOUT_MS)
                        if (guarded { gt.requestMtu(MTU) } != true) discover(gt)
                    } else {
                        reconnectLater()
                    }
                }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) =
                on { gt ->
                    if (status == BluetoothGatt.GATT_SUCCESS) this@AndroidNearbyCentral.mtu = mtu
                    discover(gt)
                }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) =
                on { gt ->
                    val service = gt.getService(BleUuids.SERVICE)
                    val r = service?.getCharacteristic(BleUuids.RX)
                    val t = service?.getCharacteristic(BleUuids.TX)
                    val cccd = t?.getDescriptor(BleUuids.CCCD)
                    if (status != BluetoothGatt.GATT_SUCCESS || r == null || t == null || cccd == null) return@on leaveNow()
                    rx = r
                    armTimeout(OP_TIMEOUT_MS)
                    val ok =
                        guarded {
                            gt.setCharacteristicNotification(t, true) &&
                                gt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                        }
                    if (ok != true) reconnectLater()
                }

            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
                on {
                    disarmTimeout()
                    if (status != BluetoothGatt.GATT_SUCCESS) return@on reconnectLater()
                    core.connected(mtu)
                }

            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) =
                on {
                    if (characteristic.uuid != BleUuids.TX) return@on
                    core.received(value)
                }

            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
                on {
                    disarmTimeout()
                    core.wrote(status == BluetoothGatt.GATT_SUCCESS)
                }
        }

    private fun discover(gt: BluetoothGatt) {
        armTimeout(OP_TIMEOUT_MS)
        if (guarded { gt.discoverServices() } != true) reconnectLater()
    }

    private fun write(frame: ByteArray) {
        val gt = gatt
        val r = rx
        if (gt == null || r == null) return
        armTimeout(OP_TIMEOUT_MS)
        val rc = guarded { gt.writeCharacteristic(r, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) }
        if (rc != BluetoothStatusCodes.SUCCESS) {
            disarmTimeout()
            core.wrote(false)
        }
    }

    private val retry = Runnable { guarded { evaluate() } }

    /** One pending retry at a time. */
    private fun retryIn(ms: Long) {
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, ms)
    }

    /** A long search starts a fresh scan (Android makes a 30-minute scan opportunistic). */
    private val restartScan =
        Runnable {
            guarded {
                if (scanning && gatt == null) {
                    stopScan()
                    evaluate()
                }
            }
        }

    private val watchdog: Runnable =
        object : Runnable {
            override fun run() {
                if (stopped) return
                guarded { core.check() }
                handler.postDelayed(this, NearbyCentralCore.CHECK_MS)
            }
        }

    /** A GATT step that must complete within [ms]; else the link drops ([onTimeout] first). */
    private fun armTimeout(ms: Long, onTimeout: () -> Unit = {}) {
        disarmTimeout()
        val g = generation
        val r =
            Runnable {
                if (g != generation) return@Runnable
                guarded {
                    onTimeout()
                    reconnectLater()
                }
            }
        opTimeout = r
        handler.postDelayed(r, ms)
    }

    private fun disarmTimeout() {
        opTimeout?.let(handler::removeCallbacks)
        opTimeout = null
    }

    private fun leaveNow() {
        device?.let { skip[it] = now() + SKIP_MS }
        reconnectLater()
    }

    private fun reconnectLater() {
        drop()
        if (stopped) return
        core.searching()
        retryIn(core.failed())
    }

    /** Closes the connection (a new one next time) and fails what was queued. */
    private fun drop() {
        disarmTimeout()
        stopScan()
        generation++
        gatt?.let { g ->
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
        gatt = null
        rx = null
        device = null
        core.gone()
    }

    private fun post(block: () -> Unit) {
        handler.post { guarded(block) }
    }

    private fun <T> guarded(block: () -> T): T? =
        try {
            block()
        } catch (_: SecurityException) {
            handler.post {
                drop()
                core.says(NearbyStatus.NeedsPermission)
            }
            null
        } catch (_: RuntimeException) {
            null
        }

    /** Monotonic: scan budget, skips and silences never stretch when the wall clock jumps. */
    private fun now() = android.os.SystemClock.elapsedRealtime()

    companion object {
        /** The follower's Bluetooth path needs both (Android 12+; scan is `neverForLocation`). */
        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        const val CONNECT_TIMEOUT_MS = 25_000L
        const val OP_TIMEOUT_MS = 10_000L
        const val SKIP_MS = 60_000L
        private const val SCAN_RETRY_MS = 30_000L
        private const val SCAN_RESTART_MS = 25 * 60_000L
        private const val MTU = 517
    }
}
