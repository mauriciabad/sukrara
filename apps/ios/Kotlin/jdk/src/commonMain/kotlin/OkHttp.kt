// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package okhttp3

import java.io.IOException
import java.util.concurrent.TimeUnit
import platform.Foundation.NSCondition

/*
 * Of OkHttp the little that Android's Nightscout and Tidepool clients use, over whatever network Swift gives ([Way]): so those files
 * stay as they are, on Android and here. What it answers is what the services say; what it asks goes out as they wrote it.
 */

/** The network under it. It follows no redirect, keeps no cookie and caches nothing; those are what the clients ask for anyway. */
interface Way {
    /** [answer]: called once, on any thread. */
    fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Got) -> Unit)
}

/** [failure]: no answer came. The names of [headers] are in lower case. */
class Got(val code: Int, val body: String, val headers: Map<String, String>, val failure: IOException?)

class OkHttpClient(private val way: Way) {
    fun newBuilder() = Builder(way)

    fun newCall(request: Request) = Call(way, request)

    class Builder internal constructor(private val way: Way) {
        fun followRedirects(follow: Boolean) = apply { require(!follow) }

        fun followSslRedirects(follow: Boolean) = apply { require(!follow) }

        @Suppress("UNUSED_PARAMETER")
        fun connectTimeout(time: Long, unit: TimeUnit) = this

        @Suppress("UNUSED_PARAMETER")
        fun readTimeout(time: Long, unit: TimeUnit) = this

        fun build() = OkHttpClient(way)
    }
}

class Call internal constructor(private val way: Way, private val request: Request) {
    private val turn = NSCondition()
    private var isOver = false

    /** Waits for the answer: never on a thread that anybody needs. */
    fun execute(): Response {
        var got: Got? = null
        ask {
            turn.lock()
            got = it
            turn.signal()
            turn.unlock()
        }
        turn.lock()
        while (got == null) turn.wait()
        turn.unlock()
        return response(got!!)
    }

    fun enqueue(callback: Callback) =
        ask {
            turn.lock()
            val isFirst = !isOver
            isOver = true
            turn.unlock()
            if (isFirst) if (it.failure == null) callback.onResponse(this, response(it)) else callback.onFailure(this, it.failure)
        }

    /** What still comes is heard by nobody; the network's own time ends it. */
    fun cancel() {
        turn.lock()
        isOver = true
        turn.unlock()
    }

    fun timeout() = Timeout()

    class Timeout internal constructor() {
        fun clearTimeout() = Unit
    }

    private fun ask(answer: (Got) -> Unit) = way.ask(request.method, request.url, request.headers, request.body?.text, answer)

    private fun response(got: Got): Response {
        got.failure?.let { throw it }
        return Response(got.code, ResponseBody(got.body), got.headers)
    }
}

interface Callback {
    fun onFailure(call: Call, e: IOException)

    fun onResponse(call: Call, response: Response)
}

class Request private constructor(
    internal val method: String,
    internal val url: String,
    internal val headers: Map<String, String>,
    internal val body: RequestBody?,
) {
    class Builder {
        private var url = ""
        private var method = "GET"
        private var body: RequestBody? = null
        private val headers = LinkedHashMap<String, String>()

        /** An address that isn't one throws an [IllegalArgumentException], as OkHttp's. */
        fun url(url: String) = apply { this.url = url.also { requireNotNull(HttpUrl.of(it)) { "not a web address" } } }

        fun url(url: HttpUrl) = apply { this.url = url.toString() }

        fun header(name: String, value: String) = apply { headers[name] = value }

        fun method(method: String, body: RequestBody?) =
            apply {
                this.method = method
                this.body = body
            }

        fun build(): Request {
            body?.type?.let { headers["Content-Type"] = it }
            return Request(method, url, headers, body)
        }
    }
}

class RequestBody internal constructor(internal val text: String, internal val type: String?) {
    companion object {
        fun String.toRequestBody(type: MediaType? = null) = RequestBody(this, type?.let { if ("charset" in it.text) it.text else "${it.text}; charset=utf-8" })

        fun ByteArray.toRequestBody() = RequestBody(decodeToString(), null)
    }
}

class MediaType private constructor(internal val text: String) {
    companion object {
        fun String.toMediaType() = MediaType(this)
    }
}

class Response internal constructor(val code: Int, val body: ResponseBody?, private val headers: Map<String, String>) : AutoCloseable {
    fun header(name: String): String? = headers[name.lowercase()]

    override fun close() = Unit
}

class ResponseBody internal constructor(private val text: String) {
    fun string() = text
}

/** A web address, `http` or `https`: a query's brackets and dollars stay as they are written. */
class HttpUrl private constructor(
    val scheme: String,
    val username: String,
    val password: String,
    val host: String,
    private val port: String?,
    private val rest: String,
) {
    override fun toString(): String {
        val who = if (username.isEmpty() && password.isEmpty()) "" else "$username:$password@"
        return "$scheme://$who$host${port?.let { ":$it" }.orEmpty()}${if (rest.startsWith("/")) rest else "/$rest"}"
    }

    companion object {
        private val FORM = Regex("(https?)://(?:([^/?#@:]*)(?::([^/?#@]*))?@)?([A-Za-z0-9.-]+|\\[[0-9A-Fa-f:.]+\\])(?::([0-9]{1,5}))?([/?][^#\\s]*)?", RegexOption.IGNORE_CASE)

        fun String.toHttpUrlOrNull(): HttpUrl? = of(this)

        internal fun of(url: String): HttpUrl? =
            FORM.matchEntire(url.trim())?.let { m ->
                val (scheme, user, password, host, port, rest) = m.destructured
                HttpUrl(scheme.lowercase(), user, password, host.lowercase(), port.ifEmpty { null }, rest)
            }
    }
}
