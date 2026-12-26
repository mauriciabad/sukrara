// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import java.security.MessageDigest

/**
 * [PebbleKit] and [PebbleListener]'s calls as they cross between the two apps, with the Pebble app's end written from the
 * library's own (PebbleKitAndroid2 46f6c15, `server/BasePebbleSenderReceiver`, `BasePebbleKitProvider`): an unknown action or
 * a missing part gets an empty answer, a result per watch otherwise.
 */
@RunWith(RobolectricTestRunner::class)
class PebbleKitTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val real = "3082010a".repeat(8)
    private val sha =
        MessageDigest.getInstance("SHA-256").digest(Signature(real).toByteArray()).joinToString("") { "%02x".format(it) }
    private val apps = PebblePhoneApps(app) { if (it == PebblePhoneApp.Gravel) sha else null }
    private val kit = PebbleKit(app, apps, Dispatchers.Default)
    private val asked = mutableListOf<Bundle>()

    private fun install(
        which: PebblePhoneApp,
        certificate: String = real,
    ) {
        val signing = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signing).setSignatures(arrayOf(Signature(certificate)))
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = which.pkg
                signingInfo = signing
            },
        )
    }

    /** The Pebble app's service: [how] it answers each request. */
    private fun serves(how: (Bundle, (Bundle) -> Unit) -> Unit): IBinder {
        val service =
            PebbleWire.Service { _, request, answer ->
                asked += request
                how(request, answer)
            }
        shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(
            Intent(PebbleWire.SEND).setPackage(PebblePhoneApp.Gravel.pkg),
            ComponentName(PebblePhoneApp.Gravel.pkg, "PebbleSenderReceiver"),
            service,
        )
        return service
    }

    private fun result(vararg of: Pair<String, String>) =
        Bundle().apply {
            putBundle(
                "TRANSMISSION_RESULTS",
                Bundle().apply { for ((w, t) in of) putBundle(w, Bundle().apply { putString("TYPE", t) }) },
            )
        }

    @Test
    fun aSendIsWhatTheLibraryWouldSendAndItsResultIsRead() {
        install(PebblePhoneApp.Gravel)
        for (r in PebbleSent.entries) {
            asked.clear()
            val service = serves { _, answer -> answer(result("w1" to r.wire)) }
            assertEquals(r, ask(service))
            val b = asked.single()
            assertEquals("SEND_DATA_TO_WATCH", b.getString("ACTION"))
            assertEquals(PebbleApp.Face.id, b.getString("WATCHAPP_UUID"))
            assertEquals(listOf("w1"), b.getStringArray("WATCHES_ID")!!.toList())
            val d = b.getBundle("DATA_DICTIONARY")!!
            assertEquals("ByteArray", d.getString("1_TYPE"))
            assertEquals(listOf<Byte>(5, 6), d.getByteArray("1_VALUE")!!.toList())
        }
    }

    /** One request over the wire, as [PebbleKit] makes it. */
    private fun ask(service: IBinder): PebbleSent =
        runBlocking {
            val request =
                Bundle().apply {
                    putString("ACTION", PebbleWire.DO_SEND)
                    putString("WATCHAPP_UUID", PebbleApp.Face.id)
                    putStringArray("WATCHES_ID", arrayOf("w1"))
                    putBundle("DATA_DICTIONARY", PebbleWire.dictionary(mapOf(1 to byteArrayOf(5, 6))))
                }
            PebbleWire.ask(service, request, 200)?.let { PebbleWire.results(it)["w1"] } ?: PebbleSent.NoAnswer
        }

    @Test
    fun anAppThatAnswersTwiceOrNeverOrWithNothing() {
        assertEquals(
            "the first counts",
            PebbleSent.Taken,
            ask(
                serves { _, answer ->
                    answer(result("w1" to "SUCCESS"))
                    answer(result("w1" to "FAILED_TIMEOUT"))
                },
            ),
        )
        assertEquals("never", PebbleSent.NoAnswer, ask(serves { _, _ -> }))
        assertEquals("empty", PebbleSent.NoAnswer, ask(serves { _, answer -> answer(Bundle()) }))
        assertEquals("a result of a later version", PebbleSent.NoAnswer, ask(serves { _, answer -> answer(result("w1" to "NEW")) }))
        assertEquals("it throws", PebbleSent.NoAnswer, ask(serves { _, _ -> error("dead") }))
    }

    @Test
    fun onlyTheRealAppIsTrusted() {
        assertEquals(null, apps.trust(PebblePhoneApp.Gravel))
        install(PebblePhoneApp.Gravel, certificate = "3082ffff".repeat(8))
        assertEquals("another's signature under its name", PebbleTrust.Foreign, apps.trust(PebblePhoneApp.Gravel))
        serves { _, answer -> answer(result("w1" to "SUCCESS")) }
        val sent = runBlocking { kit.send(PebblePhoneApp.Gravel, PebbleApp.Face.id, "w1", mapOf(1 to byteArrayOf(1))) }
        assertEquals("it is never bound", PebbleSent.NoAnswer, sent)
        assertTrue(asked.isEmpty())
        assertEquals(null, runBlocking { kit.watches(PebblePhoneApp.Gravel) })
        install(PebblePhoneApp.Gravel)
        assertEquals(PebbleTrust.Known, apps.trust(PebblePhoneApp.Gravel))
        install(PebblePhoneApp.Pebble)
        assertEquals("no certificate that is sure", PebbleTrust.Unchecked, apps.trust(PebblePhoneApp.Pebble))
        assertEquals(null, apps.caller(android.os.Process.myUid() + 7))
    }

    @Test
    fun theWatchesAndWhatIsOpenAreRead() {
        install(PebblePhoneApp.Gravel)
        val info = ProviderInfo().apply { authority = "${PebblePhoneApp.Gravel.pkg}.pebblekit" }
        Robolectric.buildContentProvider(Provider::class.java).create(info)
        assertEquals(
            listOf(PebbleDevice("w1", "Time 2", "emery", PebbleApp.Face.id), PebbleDevice("w2", "Round", "chalk", null)),
            runBlocking { kit.watches(PebblePhoneApp.Gravel) },
        )
    }

    class Provider : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            args: Array<out String>?,
            sort: String?,
        ): Cursor? =
            when (uri.pathSegments.first()) {
                "connectedWatches" -> {
                    MatrixCursor(projection).apply {
                        addRow(arrayOf("w1", "Time 2", "emery"))
                        addRow(arrayOf("w2", "Round", "chalk"))
                    }
                }

                "activeApp" -> {
                    MatrixCursor(projection).apply { if (uri.pathSegments[1] == "w1") addRow(arrayOf(PebbleApp.Face.id)) }
                }

                else -> {
                    null
                }
            }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            args: Array<out String>?,
        ) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            args: Array<out String>?,
        ) = 0
    }

    @Test
    fun thePhoneAppsAreTheContracts() {
        val listed = Json.parseToJsonElement(Contracts.file("watchface/payload/pebble.json").readText()).jsonObject["phoneApps"]!!.jsonArray
        assertEquals(
            listed.map { a ->
                val o = a.jsonObject
                Triple(
                    o["app"]!!.jsonPrimitive.content,
                    o["package"]!!.jsonPrimitive.content,
                    o["cert"].takeIf { it != JsonNull }?.jsonPrimitive?.content,
                )
            },
            PebblePhoneApp.entries.map { Triple(it.key, it.pkg, it.cert) },
        )
    }
}
