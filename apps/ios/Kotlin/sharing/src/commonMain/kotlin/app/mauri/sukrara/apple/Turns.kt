// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.libreview.LibreViewQueue
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Got
import okhttp3.OkHttpClient
import okhttp3.Way
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.io.InterruptedIOException
import javax.net.ssl.SSLException

/** What an upload is told is done one after the other, in the order it was said, and nobody waits for it. */
internal class Turns(private val name: String) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Survived.report(name, e) })
    private val todo = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (what in todo) {
                try {
                    what()
                } catch (e: Exception) {
                    Survived.report(name, e)
                }
            }
        }
    }

    fun next(what: suspend () -> Unit) {
        todo.trySend(what)
    }

    /** One answer always, after [tell]; then [after], without the person waiting for it. */
    fun asks(answer: (UploadAnswer) -> Unit, tell: suspend () -> Unit, after: suspend () -> Unit, what: suspend () -> UploadAnswer) =
        next {
            val a =
                try {
                    what().also { tell() }
                } catch (e: Exception) {
                    Survived.report(name, e)
                    UploadAnswer.NoAnswer
                }
            answer(a)
            after()
        }
}

/** How it stands with an upload, told at every change, and before an answer: nobody hears *done* before what is done. */
internal class Told<T>(scope: CoroutineScope, private val state: Flow<T>, private val tell: (T) -> Unit) {
    private val turn = Mutex()
    private var last: T? = null

    init {
        scope.launch { state.distinctUntilChanged().collect { now() } }
    }

    /** As it is now, never as it was when a change was heard: the two that ask could tell an older one last. */
    suspend fun now() =
        turn.withLock {
            val now = state.first()
            if (now != last) tell(now)
            last = now
        }
}

/** The network's failures as the shared files know them (`UserErrors`). */
internal fun WebFailure.thrown(): IOException =
    when (this) {
        WebFailure.NoInternet -> ConnectException("Network is unreachable")
        WebFailure.NotFound -> UnknownHostException()
        WebFailure.CantConnect -> ConnectException()
        WebFailure.TimedOut -> InterruptedIOException()
        WebFailure.Secure -> SSLException("no secure connection")
        WebFailure.Untrusted -> SSLException("not trusted", CertificateException())
        WebFailure.Other -> IOException()
    }

/** Swift's network under the clients that Android writes over OkHttp. */
internal fun okHttp(web: Web) =
    OkHttpClient(
        object : Way {
            override fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Got) -> Unit) =
                web.ask(method, url, headers, body) { answer(Got(it.code, it.body, it.headers, it.failure?.thrown())) }
        },
    )

internal fun trouble(t: Trouble): UploadTrouble =
    when (t) {
        Trouble.NoInternet, Trouble.ServerNotFound, Trouble.CantConnect -> UploadTrouble.Offline
        Trouble.TimedOut, Trouble.ServerError -> UploadTrouble.Busy
        Trouble.Maintenance -> UploadTrouble.Maintenance
        Trouble.SignIn -> UploadTrouble.Password
        Trouble.Refused -> UploadTrouble.Refused
        else -> UploadTrouble.NoAnswer
    }

/**
 * Home's word, as LibreView's: since when a place lacks the glucose, once it is more than two hours behind [newest] (epoch s) for
 * another reason than the internet, which mends itself; 0 = it isn't. [last]: when something went up last (epoch ms; 0 = nothing yet,
 * then [failing], since when it fails).
 */
internal fun behind(newest: Long, last: Long, failing: Long, why: Trouble?): Long {
    val since = (if (last > 0) last else failing) / 1000
    if (since <= 0 || why in listOf(Trouble.NoInternet, Trouble.ServerNotFound) || newest - since < LibreViewQueue.BEHIND_S) return 0
    return since
}
