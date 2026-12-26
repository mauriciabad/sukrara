// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** [Http] over the app's OkHttp. Blocking: ask on IO. */
class OkHttpCalls(
    http: OkHttpClient,
) : Http {
    private val client =
        http
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    override suspend fun ask(ask: HttpAsk): HttpAnswer {
        val request = Request.Builder().url(ask.url).method(ask.method, ask.body?.toRequestBody(JSON))
        ask.headers.forEach { (name, value) -> request.header(name, value) }
        return client.newCall(request.build()).execute().use { HttpAnswer(it.code, it.body?.string().orEmpty()) }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
