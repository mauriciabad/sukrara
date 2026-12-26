// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package okhttp3

import java.io.IOException
import java.util.concurrent.TimeUnit
import platform.Foundation.NSCondition

/*
 * Of OkHttp the little that Android's Nightscout, Tidepool and Tandem Source clients use, over whatever network Swift gives ([Way]): so those files
 * stay as they are, on Android and here. What it answers is what the services say; what it asks goes out as they wrote it.
 */

/** The network under it. It follows no redirect, keeps no cookie and caches nothing; those are what the clients ask for anyway. */
interface Way {
    /** [answer]: called once, on any thread. */
    fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Got) -> Unit)
}

/** [failure]: no answer came. The names of [headers] are in lower case. */
class Got(val code: Int, val body: String, val headers: Map<String, String>, val failure: IOException?)

class OkHttpClient private constructor(private val way: Way, private val between: List<Interceptor>) {
    constructor(way: Way) : this(way, emptyList())

    fun newBuilder() = Builder(way, between)

    fun newCall(request: Request) = Call(way, request, between)

    class Builder internal constructor(private val way: Way, private var between: List<Interceptor>) {
        /** Heard only by [Call.execute], which is how whoever adds one asks. */
        fun addInterceptor(one: Interceptor) = apply { between = between + one }

        fun followRedirects(follow: Boolean) = apply { require(!follow) }

        fun followSslRedirects(follow: Boolean) = apply { require(!follow) }

        @Suppress("UNUSED_PARAMETER")
        fun connectTimeout(time: Long, unit: TimeUnit) = this

        @Suppress("UNUSED_PARAMETER")
        fun readTimeout(time: Long, unit: TimeUnit) = this

        fun build() = OkHttpClient(way, between)
    }
}

fun interface Interceptor {
    fun intercept(chain: Chain): Response

    class Chain internal constructor(private val request: Request, private val rest: (Request) -> Response) {
        fun request() = request

        fun proceed(request: Request): Response = rest(request)
    }
}

class Call internal constructor(private val way: Way, private val request: Request, private val between: List<Interceptor> = emptyList()) {
    private val turn = NSCondition()
    private var isOver = false

    /** Waits for the answer: never on a thread that anybody needs. */
    fun execute(): Response =
        between.foldRight<Interceptor, (Request) -> Response>(::sent) { one, rest -> { one.intercept(Interceptor.Chain(it, rest)) } }(request)

    private fun sent(request: Request): Response {
        var got: Got? = null
        ask(request) {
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
        ask(request) {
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

    private fun ask(request: Request, answer: (Got) -> Unit) = way.ask(request.method, request.address, request.headers, request.body?.text, answer)

    private fun response(got: Got): Response {
        got.failure?.let { throw it }
        return Response(got.code, ResponseBody(got.body, got.headers["content-type"]), got.headers)
    }
}

interface Callback {
    fun onFailure(call: Call, e: IOException)

    fun onResponse(call: Call, response: Response)
}

class Request private constructor(
    internal val method: String,
    internal val address: String,
    internal val headers: Map<String, String>,
    internal val body: RequestBody?,
) {
    val url: HttpUrl get() = checkNotNull(HttpUrl.of(address))

    /** Its headers are whole: the body's own type too. */
    fun newBuilder() = Builder().url(address).method(method, body).apply { headers.forEach { (name, value) -> header(name, value) } }

    class Builder {
        private var url = ""
        private var method = "GET"
        private var body: RequestBody? = null
        private val headers = LinkedHashMap<String, String>()

        /** An address that isn't one throws an [IllegalArgumentException], as OkHttp's. */
        fun url(url: String) = apply { this.url = url.also { requireNotNull(HttpUrl.of(it)) { "not a web address" } } }

        fun url(url: HttpUrl) = apply { this.url = url.toString() }

        fun header(name: String, value: String) = apply { headers[name] = value }

        fun get() = method("GET", null)

        fun post(body: RequestBody) = method("POST", body)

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

/** A form's fields, as a web page sends them. */
class FormBody private constructor() {
    class Builder {
        private val fields = ArrayList<String>()

        fun add(name: String, value: String) = apply { fields += "${escaped(name)}=${escaped(value)}" }

        fun build() = RequestBody(fields.joinToString("&"), "application/x-www-form-urlencoded")
    }
}

/** Every byte but a letter, a digit and `-._~` as `%XX`. */
private fun escaped(text: String): String =
    buildString {
        for (b in text.encodeToByteArray()) {
            val c = b.toInt().toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c) else append("%" + b.toUByte().toString(16).uppercase().padStart(2, '0'))
        }
    }

private fun unescaped(text: String): String {
    val out = ArrayList<Byte>()
    var i = 0
    while (i < text.length) {
        val code = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (code != null) out += code.toByte() else out += (if (text[i] == '+') ' ' else text[i]).toString().encodeToByteArray().toList()
        i += if (code != null) 3 else 1
    }
    return out.toByteArray().decodeToString()
}

class MediaType private constructor(internal val text: String) {
    val type: String get() = plain.substringBefore('/')
    val subtype: String get() = plain.substringAfter('/', "")

    /** Without what follows a semicolon. */
    private val plain: String get() = text.substringBefore(';').trim().lowercase()

    companion object {
        fun String.toMediaType() = MediaType(this)
    }
}

class Response internal constructor(val code: Int, val body: ResponseBody?, private val headers: Map<String, String>) : AutoCloseable {
    val isSuccessful: Boolean get() = code in 200..299

    fun header(name: String): String? = headers[name.lowercase()]

    override fun close() = Unit
}

class ResponseBody internal constructor(private val text: String, private val type: String? = null) {
    fun contentType(): MediaType? = type?.let { with(MediaType) { it.toMediaType() } }

    /** -1, as OkHttp's when it isn't said: [source] tells how much came. */
    fun contentLength(): Long = -1

    fun string() = text

    fun source() = Source(text)

    /** What came, whole: it is here before anybody asks. */
    class Source internal constructor(private val text: String) {
        /** Whether there are at least that many bytes. */
        fun request(bytes: Long): Boolean = text.length >= bytes || (text.length * 3L >= bytes && text.encodeToByteArray().size >= bytes)
    }
}

/** A web address, `http` or `https`: a query's brackets and dollars stay as they are written. */
class HttpUrl private constructor(
    val scheme: String,
    val username: String,
    val password: String,
    val host: String,
    private val given: String?,
    private val rest: String,
) {
    val isHttps: Boolean get() = scheme == "https"
    val port: Int get() = given?.toInt() ?: if (isHttps) 443 else 80
    val encodedPath: String get() = rest.substringBefore('?').ifEmpty { "/" }

    /** The first value of [name] in the query, as it was meant; null = it isn't there. */
    fun queryParameter(name: String): String? =
        rest.substringAfter('?', "").split('&').map { it.split('=', limit = 2) }.firstOrNull { unescaped(it[0]) == name }?.getOrNull(1)?.let(::unescaped)

    fun newBuilder() = Builder(this)

    class Builder internal constructor(private var of: HttpUrl) {
        fun scheme(scheme: String) = apply { of = HttpUrl(scheme, of.username, of.password, of.host, of.given, of.rest) }

        fun host(host: String) = apply { of = HttpUrl(of.scheme, of.username, of.password, host.lowercase(), of.given, of.rest) }

        fun port(port: Int) = apply { of = HttpUrl(of.scheme, of.username, of.password, of.host, port.toString(), of.rest) }

        fun addQueryParameter(name: String, value: String) =
            apply {
                val rest = of.rest.ifEmpty { "/" }
                of = HttpUrl(of.scheme, of.username, of.password, of.host, of.given, "$rest${if ('?' in rest) "&" else "?"}${escaped(name)}=${escaped(value)}")
            }

        fun build() = of
    }

    override fun toString(): String {
        val who = if (username.isEmpty() && password.isEmpty()) "" else "$username:$password@"
        return "$scheme://$who$host${given?.let { ":$it" }.orEmpty()}${if (rest.startsWith("/")) rest else "/$rest"}"
    }

    companion object {
        private val FORM = Regex("(https?)://(?:([^/?#@:]*)(?::([^/?#@]*))?@)?([A-Za-z0-9.-]+|\\[[0-9A-Fa-f:.]+\\])(?::([0-9]{1,5}))?([/?][^#\\s]*)?", RegexOption.IGNORE_CASE)

        fun String.toHttpUrlOrNull(): HttpUrl? = of(this)

        fun String.toHttpUrl(): HttpUrl = requireNotNull(of(this)) { "not a web address" }

        internal fun of(url: String): HttpUrl? =
            FORM.matchEntire(url.trim())?.let { m ->
                val (scheme, user, password, host, port, rest) = m.destructured
                HttpUrl(scheme.lowercase(), user, password, host.lowercase(), port.ifEmpty { null }, rest)
            }
    }
}
