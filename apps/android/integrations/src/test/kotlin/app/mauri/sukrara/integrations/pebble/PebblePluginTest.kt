// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Activity
import android.content.Intent
import android.net.Uri
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.integrations.garmin.Payloads
import app.mauri.sukrara.integrations.garmin.WatchProfile
import app.mauri.sukrara.integrations.garmin.WatchWrites
import app.mauri.sukrara.integrations.localserver.HttpRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.net.Socket
import java.time.Instant

/** What the plugin in the Pebble app reads: who gets it, what is in it, and how the person allows and ends it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PebblePluginTest {
    private val clock = FakeClock(Instant.parse("2026-11-16T10:09:36Z"))
    private val settings = InMemorySettingsRepository()
    private val secrets = InMemorySecureStore()
    private val key = "0123456789abcdef0123456789abcdef"
    private val pebble = PebblePhoneApp.Pebble.pkg
    private val link = "https://sukrara.mauri.app/pebble/connect/#$key"
    private val face =
        mapOf(
            "v" to 7,
            "p" to "face",
            "sent" to 1,
            "unit" to "mgdl",
            "bands" to listOf(55, 70, 140, 180, 250, 300),
            "hist" to "",
            "g" to mapOf("t" to clock.now().epochSecond.toInt(), "v" to 112),
            "tr" to listOf(mapOf("id" to "a treatment")),
            "pump" to "a pump",
        )
    private val payloads = MutableStateFlow(Payloads(mapOf(WatchProfile.Face to face)))

    private fun TestScope.plugin(): PebblePlugin {
        val d = StandardTestDispatcher(testScheduler)
        return PebblePlugin(settings, { payloads }, secrets, clock, d, port = 0).also {
            it.start(backgroundScope)
            runCurrent()
        }
    }

    /** The status and the body, as an app on this phone gets them; null = nobody listens. */
    private fun PebblePlugin.get(
        path: String = PebblePlugin.PATH,
        with: String? = key,
        method: String = "GET",
        host: String = "127.0.0.1",
    ): Pair<Int, String>? {
        if (boundPort < 0) return null
        return Socket("127.0.0.1", boundPort).use { s ->
            val asked = listOf(method, path, "${clock.now().epochSecond}", "%032x".format(++asks))
            val auth = with?.let { "Authorization: ${signed(it, asked)}\r\n" }.orEmpty()
            val body = if (method == "POST") "{}" else ""
            s.getOutputStream().write(
                "$method /$path HTTP/1.1\r\nHost: $host\r\n${auth}Content-Length: ${body.length}\r\n\r\n$body".toByteArray(),
            )
            val answer = s.getInputStream().readBytes().decodeToString()
            val (status, said) = answer.split(' ')[1].toInt() to answer.substringAfter("\r\n\r\n")
            val sign = Regex("${PebblePlugin.SIGN}: (\\w+)\r\n").find(answer)?.groupValues?.get(1)
            val right = with?.let { WatchWrites.sign(it.encodeToByteArray(), listOf("answer", asked.last(), "$status", said)) }
            assertEquals("signed for this question, or not at all", right.takeIf { status !in listOf(401, 403) }, sign)
            status to said
        }
    }

    private var asks = 0

    private fun signed(
        key: String,
        asked: List<String>,
    ) = "Sukrara ${asked[2]}.${asked[3]}.${WatchWrites.sign(key.encodeToByteArray(), listOf("ask") + asked)}"

    /** pebble-source.json, which the plugin's own test runs too: the key never goes over the port, a question is good once and for a moment. */
    @Test
    fun onlyAQuestionSignedJustNowIsAnsweredAndOnce() =
        runTest {
            val file = Json.parseToJsonElement(Contracts.file("watchface/payload/pebble-source.json").readText()).jsonObject

            fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content
            assertEquals(key, file.text("key"))
            clock.instant = Instant.ofEpochSecond(file.text("now").toLong())
            val p = allowed()
            for (a in file.getValue("asks").jsonArray.map { it.jsonObject }) {
                val answer =
                    p.answer(
                        HttpRequest(
                            a.text("method"),
                            a.text("path"),
                            emptyMap(),
                            mapOf("authorization" to a.text("authorization")),
                        ),
                    )
                assertEquals(a.text("name"), if (a.text("taken").toBoolean()) "200 OK" else "401 Unauthorized", answer.status)
                assertEquals("a stranger gets no signature to keep", a.text("taken").toBoolean(), PebblePlugin.SIGN in answer.headers)
            }
            for (a in file.getValue("answers").jsonArray.map { it.jsonObject }) {
                val right = WatchWrites.sign(key.encodeToByteArray(), listOf("answer", a.text("nonce"), a.text("status"), a.text("body")))
                assertEquals(a.text("name"), a.text("believed").toBoolean(), right == a.text("sign"))
            }
        }

    private suspend fun TestScope.allowed(): PebblePlugin {
        val p = plugin()
        assertTrue(p.ask(link, pebble))
        p.answer(key, allow = true)
        runCurrent()
        return p
    }

    @Test
    fun nothingListensUntilThePersonAllowsIt() =
        runTest {
            val p = plugin()
            assertNull(p.get())
            assertTrue(p.ask(link, pebble))
            runCurrent()
            assertEquals(key, p.state.value.asks)
            assertNull("asked, not answered", p.get())
            p.answer(key, allow = false)
            runCurrent()
            assertEquals(PebblePluginState(), p.state.value)
            assertNull(p.get())
            assertNull(secrets.read(PebblePlugin.SECRET))
            assertFalse("a no turns nothing on", settings.flow(PebbleSettings.On).first())
        }

    @Test
    fun onlyThePebbleAppCanAskAndEachLinkOnceAndNotForLong() =
        runTest {
            val p = plugin()
            for (stranger in listOf(null, "com.android.chrome", "org.example.other", "app.mauri.sukrara")) {
                assertTrue("the Pebble page opens all the same", p.ask(link, stranger))
                assertNull("$stranger", p.state.value.asks)
            }
            p.ask(link, pebble)
            // a newer one comes while the question is on the screen: the tap was for the first
            val other = "a".repeat(32)
            p.ask(link.replace(key, other), pebble)
            p.answer(key, allow = true)
            assertFalse(p.state.value.connected)
            assertEquals(other, p.state.value.asks)
            p.answer(other, allow = false)
            p.ask(link.replace(key, other), pebble)
            assertNull("no is no", p.state.value.asks)
            p.ask(link, pebble)
            assertEquals(key, p.state.value.asks)
            advanceTimeBy(PebblePlugin.ASK_MS + 1)
            assertNull("nobody answered", p.state.value.asks)
            p.answer(key, allow = true)
            runCurrent()
            assertFalse("too late", p.state.value.connected)
            assertNull(p.get())
            assertEquals(
                "as the plugin's page has it (test/plugin.mjs)",
                listOf("8743", "0010"),
                listOf(key, "0000000a" + "f".repeat(24)).map(PebblePlugin::number),
            )
        }

    /** Who opened the link, as Android has it: what the opener writes about itself doesn't count. */
    @Test
    fun theOpenerCannotSayThatItIsAnotherApp() {
        val said =
            Intent(Intent.ACTION_VIEW, Uri.parse(link))
                .putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://$pebble"))
                .putExtra(Intent.EXTRA_REFERRER_NAME, "android-app://$pebble")
        val a = Robolectric.buildActivity(Activity::class.java, said).create().get()
        assertEquals(pebble, a.referrer?.host)
        assertFalse(pebble == PebblePlugin.openedBy(a))
    }

    @Test
    fun allowedOnlyItsKeyReadsAndOnlyTheGlucose() =
        runTest {
            val p = allowed()
            assertTrue("allowing it turns the Pebble link on", settings.flow(PebbleSettings.On).first())
            for (wrong in listOf(null, key.take(1), key.dropLast(1), key.uppercase(), "f".repeat(32))) {
                assertEquals("$wrong", 401, p.get(with = wrong)?.first)
            }
            assertNull("nobody read it", p.state.value.read)
            assertEquals("a page in the phone's browser, through a name of its own", 403, p.get(host = "evil.example")?.first)
            assertEquals("Garmin's address isn't here", 404, p.get(path = WatchProfile.Face.path)?.first)
            val (status, body) = p.get()!!
            assertEquals(200, status)
            val got = Json.parseToJsonElement(body).jsonObject
            assertEquals(PebblePlugin.KEYS, got.keys)
            assertEquals(
                "112",
                got
                    .getValue("g")
                    .jsonObject
                    .getValue("v")
                    .jsonPrimitive.content,
            )
            assertEquals("${clock.now().epochSecond}", got.getValue("sent").jsonPrimitive.content)
            assertEquals(clock.now(), p.state.value.read)
        }

    @Test
    fun itEndsFromEitherSideAndWithTheLink() =
        runTest {
            val p = allowed()
            settings.set(PebbleSettings.On, false)
            runCurrent()
            assertNull("the Pebble link is off", p.get())
            assertTrue("and the plugin is still allowed", p.state.value.connected)
            settings.set(PebbleSettings.On, true)
            runCurrent()
            assertEquals(200, p.get()?.first)
            p.disconnect()
            runCurrent()
            assertNull("ended in Sukrara", p.get())
            assertNull(secrets.read(PebblePlugin.SECRET))
            p.ask(link, pebble)
            p.answer(key, allow = true)
            runCurrent()
            assertEquals(401, p.get(PebblePlugin.END, with = "f".repeat(32), method = "POST")?.first)
            assertTrue(p.state.value.connected)
            assertEquals(200, p.get(PebblePlugin.END, method = "POST")?.first)
            runCurrent()
            assertEquals("ended in the plugin", PebblePluginState(), p.state.value)
            assertNull(secrets.read(PebblePlugin.SECRET))
        }

    @Test
    fun itOutlivesARestartAndANewKeyTakesTheOldOnesPlace() =
        runTest {
            allowed()
            val again = plugin()
            assertEquals(200, again.get()?.first)
            again.ask(link, pebble)
            assertNull("the same link once it is allowed asks nothing", again.state.value.asks)
            val other = "a".repeat(32)
            again.ask(link.replace(key, other), pebble)
            again.answer(other, allow = true)
            runCurrent()
            assertEquals(listOf(401, 200), listOf(key, other).map { again.get(with = it)?.first })
        }

    @Test
    fun onlyItsOwnLinkAsks() {
        assertEquals(key, PebblePlugin.key(link))
        assertEquals(key, PebblePlugin.key("https://sukrara.mauri.app/es/pebble/connect/#$key"))
        for (no in listOf(
            "http://sukrara.mauri.app/pebble/connect/#$key",
            "https://sukrara.mauri.app.evil.example/pebble/connect/#$key",
            "https://sukrara.mauri.app/pebble/connect/?k=$key",
            "https://sukrara.mauri.app/pebble/connect/#${key}0",
            "https://sukrara.mauri.app/pebble/connect/#short",
            "https://sukrara.mauri.app/join/#$key",
        )) {
            assertNull(no, PebblePlugin.key(no))
        }
    }

    @Test
    fun itIsWhatTheContractSays() {
        val file = Json.parseToJsonElement(Contracts.file("watchface/payload/pebble.json").readText()).jsonObject
        val s = file.getValue("source").jsonObject

        fun of(k: String) = s.getValue(k).jsonPrimitive.content
        assertEquals(PebblePlugin.PORT, of("port").toInt())
        assertEquals(PebblePlugin.PATH, of("path"))
        assertEquals(PebblePlugin.END, of("end"))
        assertEquals(PebblePlugin.ASK_S, of("askS").toLong())
        assertEquals(
            PebblePlugin.KEYS,
            s
                .getValue("keys")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        for (k in listOf("connect", "connectEs")) assertEquals(key, PebblePlugin.key(of(k) + "#$key"))
    }
}
