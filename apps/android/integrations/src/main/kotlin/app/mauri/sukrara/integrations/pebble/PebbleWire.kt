// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** What sending to one watch ended in, by the name PebbleKit gives it. */
enum class PebbleSent(
    internal val wire: String,
) {
    /** Our code on the watch took it: the firmware answers after our callback has run (PebbleOS app_message_inbox.c). */
    Taken("SUCCESS"),

    /** Another app or face is open there. */
    Closed("FAILED_DIFFERENT_APP_OPEN"),

    /** The person hasn't let the watch app talk to Sukrara (asked in the Pebble app). */
    NotAllowed("FAILED_NO_PERMISSIONS"),
    NotConnected("FAILED_WATCH_NOT_CONNECTED"),
    Refused("FAILED_WATCH_NACKED"),

    /** No answer: whether it arrived isn't known. */
    NoAnswer("FAILED_TIMEOUT"),
}

/**
 * PebbleKit Android 2 as it goes between the two apps (github.com/pebble-dev/PebbleKitAndroid2 46f6c15): one call each way,
 * a [Bundle] and a callback for the answer (`UniversalRequestResponse.aidl`, `SendDataCallback.aidl`), the names of
 * `PebbleKitBundleKeys.kt`, the dictionary of `PebbleDictionarySerialization.kt`. Spoken by Sukrara itself, as Garmin
 * Connect's is: the library picks the Pebble app by itself and can't check a certificate where a message comes in (docs/68).
 */
internal object PebbleWire {
    const val SEND = "io.rebble.pebblekit2.SEND_DATA_TO_WATCH"
    const val RECEIVE = "io.rebble.pebblekit2.RECEIVE_DATA_FROM_WATCH"
    const val DESCRIPTOR = "io.rebble.pebblekit2.common.UniversalRequestResponse"
    const val CALLBACK = "io.rebble.pebblekit2.common.SendDataCallback"
    const val TX = IBinder.FIRST_CALL_TRANSACTION

    const val ACTION = "ACTION"
    const val APP = "WATCHAPP_UUID"
    const val WATCHES = "WATCHES_ID"
    const val WATCH = "WATCH_ID"
    const val DATA = "DATA_DICTIONARY"

    /** The results of a send by watch, and of what a listener took: the library has one name for both. */
    const val RESULTS = "TRANSMISSION_RESULTS"
    const val TYPE = "TYPE"

    const val DO_SEND = "SEND_DATA_TO_WATCH"
    const val DO_START = "START_APP"
    const val GOT_DATA = "ACTION_RECEIVE_DATA_FROM_WATCH"
    const val GOT_OPENED = "APP_OPENED"
    const val GOT_CLOSED = "APP_CLOSED"

    /** The parts that are bytes; Sukrara's messages have no others. */
    fun dictionary(parts: Map<Int, ByteArray>) =
        Bundle().apply {
            for ((k, v) in parts) {
                putString("${k}_TYPE", "ByteArray")
                putByteArray("${k}_VALUE", v)
            }
        }

    fun parts(b: Bundle?): Map<Int, ByteArray> =
        b
            ?.keySet()
            .orEmpty()
            .filter { it.endsWith("_TYPE") && b?.getString(it) == "ByteArray" }
            .mapNotNull { t ->
                val k = t.removeSuffix("_TYPE")
                k.toIntOrNull()?.let { n -> b?.getByteArray("${k}_VALUE")?.let { n to it } }
            }.toMap()

    /** Each watch's result; one that this Sukrara doesn't know says nothing sure. */
    fun results(answer: Bundle): Map<String, PebbleSent> {
        val all = answer.getBundle(RESULTS) ?: return emptyMap()
        return all.keySet().associateWith { w ->
            val type = all.getBundle(w)?.getString(TYPE)
            PebbleSent.entries.firstOrNull { it.wire == type } ?: PebbleSent.NoAnswer
        }
    }

    fun took(ack: Boolean) = Bundle().apply { putBundle(RESULTS, Bundle().apply { putString(TYPE, if (ack) "ACK" else "NACK") }) }

    /** Asks [service]; null when it died, threw or didn't answer in [ms]. An answer that comes twice counts once. */
    suspend fun ask(
        service: IBinder,
        request: Bundle,
        ms: Long,
    ): Bundle? {
        val answer = CompletableDeferred<Bundle?>()
        val died = IBinder.DeathRecipient { answer.complete(null) }
        val back =
            object : Binder() {
                override fun onTransact(
                    code: Int,
                    data: Parcel,
                    reply: Parcel?,
                    flags: Int,
                ): Boolean {
                    if (code != TX) return super.onTransact(code, data, reply, flags)
                    data.enforceInterface(CALLBACK)
                    answer.complete(data.readTypedObject(Bundle.CREATOR) ?: Bundle())
                    reply?.writeNoException()
                    return true
                }
            }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            service.linkToDeath(died, 0)
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeTypedObject(request, 0)
            data.writeStrongBinder(back)
            service.transact(TX, data, reply, 0)
            reply.readException()
        } catch (_: RemoteException) {
            return null
        } catch (_: RuntimeException) {
            return null
        } finally {
            data.recycle()
            reply.recycle()
        }
        return try {
            withTimeoutOrNull(ms) { answer.await() }
        } finally {
            runCatching { service.unlinkToDeath(died, 0) }
        }
    }

    /**
     * The other end: [who] says who calls by the uid Android gives, on every call and before anything of it is read; null = a
     * stranger, who gets no answer. [take] gets the caller, the request, and how to answer it (from any thread).
     */
    class Service<T : Any>(
        private val who: (uid: Int) -> T?,
        private val take: (caller: T, request: Bundle, answer: (Bundle) -> Unit) -> Unit,
    ) : Binder() {
        override fun onTransact(
            code: Int,
            data: Parcel,
            reply: Parcel?,
            flags: Int,
        ): Boolean {
            if (code != TX) return super.onTransact(code, data, reply, flags)
            val caller = who(getCallingUid()) ?: return true
            data.enforceInterface(DESCRIPTOR)
            val request = data.readTypedObject(Bundle.CREATOR) ?: Bundle()
            val back = data.readStrongBinder()
            take(caller, request) { back?.let { b -> answer(b, it) } }
            reply?.writeNoException()
            return true
        }

        private fun answer(
            back: IBinder,
            with: Bundle,
        ) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(CALLBACK)
                data.writeTypedObject(with, 0)
                back.transact(TX, data, reply, 0)
            } catch (_: DeadObjectException) {
                // the Pebble app ended meanwhile
            } catch (_: RemoteException) {
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }
}
