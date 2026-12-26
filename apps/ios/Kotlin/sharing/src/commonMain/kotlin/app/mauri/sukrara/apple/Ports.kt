// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

/*
 * What the engine asks of iOS, written in Swift. Everything comes from the engine's own threads, never the main one, and
 * several may ask at once. Swift can't throw into Kotlin: what fails says so in its answer.
 */

/** NostrSDK, the one the app has. Keys are 64 hex digits, events their JSON; null = it can't be done with these. */
interface Crypto {
    /** A new secret key. */
    fun generate(): String

    fun publicKey(secret: String): String?

    fun sign(secret: String, kind: Int, content: String, tags: List<List<String>>, createdAt: Long): String?

    fun verify(event: String): Boolean

    fun encrypt(secret: String, to: String, text: String): String?

    fun decrypt(secret: String, from: String, text: String): String?

    /** The rumor's own time is [createdAt]; the seal's and the wrap's are random, as NIP-59 says. */
    fun giftWrap(secret: String, to: String, kind: Int, content: String, createdAt: Long, expiration: Long): String?

    fun unwrap(secret: String, wrap: String): Opened?

    /** The key as `nsec1…`, and back: the backup that the identity keeps for itself holds it so. */
    fun nsec(secret: String): String?

    fun secret(nsec: String): String?

    /** A public key as `npub1…`. */
    fun npub(key: String): String?

    /** The key under a password, `ncryptsec1…` (NIP-49; [logN]: how long a guess takes, 18 = 1 to 3 s), and back. */
    fun ncryptsec(secret: String, password: String, logN: Int, security: Int): String?

    fun secret(ncryptsec: String, password: String): String?
}

/** What was in a gift wrap: [sender] is who sealed it, checked; the rest is the rumor's. */
class Opened(val sender: String, val kind: Int, val content: String, val createdAt: Long)

interface Sockets {
    /** Opens a WebSocket; what comes of it goes to [events], on any thread. */
    fun open(url: String, events: SocketEvents): OpenSocket
}

interface OpenSocket {
    /** false: it is closed, or can't take more. */
    fun send(text: String): Boolean

    fun cancel()
}

class SocketEvents internal constructor(private val onEvent: (app.mauri.sukrara.share.transport.SocketEvent) -> Unit) {
    fun message(text: String) = onEvent(app.mauri.sukrara.share.transport.SocketEvent.Message(text))

    /** [reason]: for the state of the connection, never a person's words. */
    fun closed(reason: String) = onEvent(app.mauri.sukrara.share.transport.SocketEvent.Closed(reason))
}

/** The keychain: the identity and the followers, one text. Only the engine writes it. */
interface Secrets {
    fun read(name: String): Secret

    /** false: not kept. */
    fun write(name: String, text: String): Boolean

    /** What can't be read is given up. false: it is still there. */
    fun remove(name: String): Boolean
}

/** [text] null: never written, unless it can't be read now ([locked]) or at all ([damaged]). */
class Secret(val text: String?, val locked: Boolean, val damaged: Boolean)

/** The messages to this identity that were handled already: a file, kept over a restart. */
interface Handled {
    fun has(id: String): Boolean

    fun add(id: String, at: Long)
}

/**
 * The log, which Swift keeps and writes. Every question names the history it is about, so that nobody ever gets another
 * person's doses (#402): one that isn't this iPhone's own now has no entries.
 */
interface EntryLog {
    /** Every entry changed since then (epoch ms), deleted ones too. */
    fun changed(history: String, since: Long, answer: (List<Entry>) -> Unit)

    fun find(history: String, id: String, answer: (Entry?) -> Unit)

    /** A follower's entry, new, changed or deleted: true once it is on the disk, false if what is there is newer. */
    fun store(history: String, entry: Entry, answer: (Boolean) -> Unit)
}

/** [json]: as it travels (contracts/treatments). [creator], [author]: the followers who wrote it first and last; null = you. */
class Entry(val json: String, val creator: String?, val author: String?)

interface Network {
    /** Calls [back] whenever there is a network again, until what it returns is called. */
    fun watch(back: () -> Unit): () -> Unit
}
