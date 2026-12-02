// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import app.mauri.sukrara.sensor.source.LinkProbe
import app.mauri.sukrara.sensor.source.ReaderApps
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * [LinkProbe] over Android: `BluetoothManager.getConnectionState(device, GATT)` and the `ACTION_ACL_CONNECTED`
 * broadcast, both about the adapter's link to the device whatever app holds it. Needs BLUETOOTH_CONNECT (the sensor's
 * permission); without it the probe says nothing and Sukrara reconnects as before.
 */
@SuppressLint("MissingPermission") // the sensor's permission; a revoked one throws SecurityException, caught here
internal class AndroidLinkProbe(private val context: Context) : LinkProbe {
    private val manager get() = context.getSystemService(BluetoothManager::class.java)

    override fun connected(address: String): Boolean? =
        runCatching {
            val m = manager ?: return null
            val device = m.adapter?.getRemoteDevice(address) ?: return null
            m.getConnectionState(device, BluetoothProfile.GATT) == BluetoothProfile.STATE_CONNECTED
        }.getOrNull()

    override fun linkUps(address: String): Flow<Unit> =
        callbackFlow {
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(c: Context, intent: Intent) {
                        val d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        if (d?.address.equals(address, ignoreCase = true)) trySend(Unit)
                    }
                }
            val registered =
                runCatching {
                    context.registerReceiver(receiver, IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), Context.RECEIVER_EXPORTED)
                }.isSuccess
            awaitClose { if (registered) runCatching { context.unregisterReceiver(receiver) } }
        }
}

/**
 * A reader app ([ReaderApps.ALL]) installed on this phone and not force-stopped (`FLAG_STOPPED`: it can't run, so it
 * can't connect), the first one found; null = none. Whether Android fills the flag for another package is unverified:
 * it only decides whether monitoring starts with a probe.
 */
internal fun activeReaderApp(pm: PackageManager): String? =
    ReaderApps.ALL.firstOrNull { name ->
        val info = runCatching { pm.getApplicationInfo(name, 0) }.getOrNull() ?: return@firstOrNull false
        info.flags and ApplicationInfo.FLAG_STOPPED == 0
    }
