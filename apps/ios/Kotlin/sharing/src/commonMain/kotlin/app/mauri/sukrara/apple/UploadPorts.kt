// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.integrations.net.Http
import app.mauri.sukrara.integrations.net.HttpAnswer
import app.mauri.sukrara.integrations.net.HttpAsk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.time.Instant
import javax.net.ssl.SSLException
import kotlin.coroutines.resume

/** The uploads' way out, written in Swift: no redirect followed, no cookie, nothing cached. */
interface Web {
    /** [answer]: called once, on any thread. */
    fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Answered) -> Unit)
}

/** [failure]: no answer came; [code] and [body] say nothing then. */
class Answered(val code: Int, val body: String, val failure: WebFailure?)

enum class WebFailure { NoInternet, NotFound, CantConnect, TimedOut, Secure, Untrusted, Other }

/** Small files that only the engine writes and that can be read with the iPhone locked. None holds a password or a token. */
interface Files {
    /** null: never written, or it can't be read. */
    fun read(name: String): String?

    /** false: not kept. */
    fun write(name: String, text: String): Boolean
}

/** The iPhone's network, its failures as the shared files know them (`UserErrors`). */
internal class SwiftWeb(private val swift: Web) : Http {
    override suspend fun ask(ask: HttpAsk): HttpAnswer {
        val a =
            suspendCancellableCoroutine { c ->
                swift.ask(ask.method, ask.url, ask.headers.toMap(), ask.body) { if (c.isActive) c.resume(it) }
            }
        when (a.failure) {
            null -> return HttpAnswer(a.code, a.body)
            WebFailure.NoInternet -> throw ConnectException("Network is unreachable")
            WebFailure.NotFound -> throw UnknownHostException()
            WebFailure.CantConnect -> throw ConnectException()
            WebFailure.TimedOut -> throw InterruptedIOException()
            WebFailure.Secure -> throw SSLException("no secure connection")
            WebFailure.Untrusted -> throw SSLException("not trusted", CertificateException())
            WebFailure.Other -> throw IOException()
        }
    }
}

/**
 * One file of the engine's. What the disk refuses still counts while the app runs, and is written with the next change: what
 * went up twice for it is one value to LibreView (docs/04).
 */
internal class KeptState<T>(
    private val files: Files,
    private val name: String,
    private val of: KSerializer<T>,
    none: T,
) : StateStore<T> {
    private val turn = Mutex()
    private val now = MutableStateFlow(files.read(name)?.let { runCatching { json.decodeFromString(of, it) }.getOrNull() } ?: none)
    private var isBehind = false

    override val data: Flow<T> = now

    override suspend fun update(transform: (T) -> T) =
        turn.withLock {
            val new = transform(now.value)
            if (new == now.value && !isBehind) return@withLock
            now.value = new
            isBehind = !files.write(name, json.encodeToString(of, new))
        }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** The upload's settings, by their id in the schema: numbers and texts in one file. */
internal class KeptSettings(files: Files) : SettingsRepository {
    private val kept = KeptState(files, "sending", MapSerializer(String.serializer(), String.serializer()), emptyMap())

    override fun <T> flow(spec: SettingSpec<T>): Flow<T> = kept.data.map { read(it, spec) }.distinctUntilChanged()

    override suspend fun <T> set(spec: SettingSpec<T>, value: T) = update(spec) { value }

    override suspend fun <T> update(spec: SettingSpec<T>, transform: (T) -> T) =
        kept.update { it + (spec.key to transform(read(it, spec)).toString()) }

    @Suppress("UNCHECKED_CAST")
    private fun <T> read(all: Map<String, String>, spec: SettingSpec<T>): T =
        all[spec.key].let { text ->
            when (spec.default) {
                is Double -> text?.toDoubleOrNull()
                is String -> text
                else -> error("no such setting")
            }
        } as T? ?: spec.default
}

/** The entries don't go up from an iPhone yet. */
internal object NoEntries : TreatmentsRepository {
    override fun between(from: Instant, to: Instant): Flow<List<Treatment>> = emptyFlow()

    override fun since(from: Instant): Flow<List<Treatment>> = emptyFlow()

    override suspend fun get(id: String): TreatmentRecord? = null

    override suspend fun upsertIfNewer(record: TreatmentRecord) = false

    override suspend fun changedSince(since: Instant): List<TreatmentRecord> = emptyList()

    override suspend fun recent(since: Instant, newest: Int): List<TreatmentRecord> = emptyList()

    override suspend fun replace(record: TreatmentRecord) = Unit

    override suspend fun span(from: Instant?, to: Instant?) = StoredSpan(0, null, null)

    override suspend fun records(from: Instant, to: Instant): List<TreatmentRecord> = emptyList()

    override suspend fun deleteAll(before: Instant?) = Unit
}
