// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An error in Kotlin that nobody expected ends neither Sukrara, whose alarms would end with it, nor the queue of what is handed
 * over. The first of these would end the test's own process, as it did the app's. Everything here is made up, and stays here.
 */
class SurvivalTest {
    /** Not an exception that a `catch` for the expected ones takes. */
    private class Unexpected : Error("made up")

    private class World {
        @Volatile var sendingFails: Throwable? = null

        @Volatile var keepingFails: Throwable? = null

        @Volatile private var events: SocketEvents? = null
        val sent = MutableStateFlow(0)
        val noted = MutableStateFlow(emptyList<String>())
        val now = MutableStateFlow<SharingNow?>(null)

        private val sockets =
            object : Sockets {
                override fun open(url: String, events: SocketEvents): OpenSocket {
                    this@World.events = events
                    return object : OpenSocket {
                        override fun send(text: String): Boolean {
                            sendingFails?.let { throw it }
                            sent.update { it + 1 }
                            return true
                        }

                        override fun cancel() = Unit
                    }
                }
            }

        private val secrets =
            object : Secrets {
                @Volatile private var kept: String? = null

                override fun read(name: String) = Secret(kept, locked = false, damaged = false)

                override fun write(name: String, text: String): Boolean {
                    keepingFails?.let { throw it }
                    kept = text
                    return true
                }

                override fun remove(name: String) = true
            }

        private val handled =
            object : Handled {
                override fun has(id: String) = false

                override fun add(id: String, at: Long) = Unit
            }

        private val log =
            object : EntryLog {
                override fun changed(history: String, since: Long, answer: (List<Entry>) -> Unit) = answer(emptyList())

                override fun find(history: String, id: String, answer: (Entry?) -> Unit) = answer(null)

                override fun store(history: String, entry: Entry, answer: (Boolean) -> Unit) = answer(false)
            }

        private val network =
            object : Network {
                override fun watch(back: () -> Unit): () -> Unit = {}
            }

        val sharing =
            WearerSharing(
                MadeUpCrypto,
                sockets,
                secrets,
                handled,
                log,
                network,
                radio = null,
                testRelays = listOf("ws://127.0.0.1:1"),
                failed = { line -> noted.update { it + line } },
                tell = { now.value = it },
            )

        /** One's own glucose, and the first invite, which makes the identity. */
        suspend fun begin() {
            sharing.history("me", "sensor")
            sharing.me("Example", null) {}
            assertEquals(Outcome.Done, invite())
            until(sent) { it > 0 }
            events!!.message("""["NOTICE","made up"]""")
            until(now) { it?.connected == true }
        }

        suspend fun invite(): Outcome {
            val said = CompletableDeferred<Outcome>()
            sharing.invite("made up", false) { outcome, _, _ -> said.complete(outcome) }
            return withTimeout(5_000) { said.await() }
        }

        suspend fun <T> until(what: MutableStateFlow<T>, isSo: (T) -> Boolean) = withTimeout(5_000) { what.first(isSo) }
    }

    @Test
    fun anErrorInTheRelaysOwnWorkIsNotedAndSharingGoesOn() =
        runBlocking {
            val w = World()
            w.begin()
            w.sendingFails = Unexpected()
            // it asks a relay that is connected: work of the pool's own, behind no `catch`
            w.sharing.look()
            w.until(w.noted) { all -> all.any { "Unexpected" in it } }
            w.sendingFails = null
            val before = w.sent.value
            w.sharing.look()
            w.until(w.sent) { it > before }
            assertEquals(Outcome.Done, w.invite())
        }

    @Test
    fun anErrorInTheQueueIsAnsweredAndWhatFollowsHasItsTurn() =
        runBlocking {
            val w = World()
            w.begin()
            for (why in listOf(Unexpected(), CancellationException("a wait inside"), IllegalStateException("made up"))) {
                w.keepingFails = why
                assertTrue(w.invite() != Outcome.Done, "$why")
                w.keepingFails = null
                assertEquals(Outcome.Done, w.invite(), "after $why")
            }
        }

    private object MadeUpCrypto : Crypto {
        private val SECRET = "1".repeat(64)
        private val PUBLIC = "2".repeat(64)

        override fun generate() = SECRET

        override fun publicKey(secret: String) = PUBLIC

        override fun sign(secret: String, kind: Int, content: String, tags: List<List<String>>, createdAt: Long) =
            buildJsonObject {
                put("id", Random.nextBytes(32).toHexString())
                put("pubkey", PUBLIC)
                put("created_at", createdAt)
                put("kind", kind)
                putJsonArray("tags") { tags.forEach { tag -> add(JsonArray(tag.map(::JsonPrimitive))) } }
                put("content", content)
                put("sig", "3".repeat(128))
            }.toString()

        override fun verify(event: String) = true

        override fun encrypt(secret: String, to: String, text: String) = "made up"

        override fun decrypt(secret: String, from: String, text: String): String? = null

        override fun giftWrap(secret: String, to: String, kind: Int, content: String, createdAt: Long, expiration: Long) =
            sign(secret, 1059, "made up", listOf(listOf("p", to)), createdAt)

        override fun unwrap(secret: String, wrap: String): Opened? = null

        override fun nsec(secret: String) = secret

        override fun secret(nsec: String) = nsec

        override fun secret(ncryptsec: String, password: String) = ncryptsec

        override fun npub(key: String) = key

        override fun ncryptsec(secret: String, password: String, logN: Int, security: Int) = secret
    }
}
