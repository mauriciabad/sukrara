// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** tools/carelink-probe/fake.py on a port of this machine, and a person at Medtronic's page. */
class FakeCareLink : AutoCloseable {
    private val port = ServerSocket(0).use { it.localPort }
    val url = "http://127.0.0.1:$port"

    /** What it was asked: "POST /oauth/token -> 200". */
    private val lines = CopyOnWriteArrayList<String>()
    private val process: Process

    init {
        val repo = File(System.getProperty("sukrara.contracts")).absoluteFile.parentFile
        val python = if ("windows" in System.getProperty("os.name").lowercase()) "python" else "python3"
        process =
            ProcessBuilder(python, "-I", repo.resolve("tools/carelink-probe/fake.py").path, "--port", "$port").redirectErrorStream(true).start()
        thread(isDaemon = true) {
            runCatching { process.inputStream.bufferedReader().forEachLine { l -> ASKED.find(l)?.let { lines += it.value } } }
        }
        val end = System.nanoTime() + 20_000_000_000
        while (runCatching { set("") }.isFailure) {
            check(process.isAlive && System.nanoTime() < end) { "the fake CareLink didn't start" }
            Thread.sleep(100)
        }
    }

    /** How often [what] was asked. */
    fun asked(what: String) = lines.count { what in it }

    /** Everything but the knobs. */
    val asked get() = lines.count { "/_fake" !in it }

    private fun call(
        address: String,
        form: Map<String, String>? = null,
    ) = (URI(address).toURL().openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 5_000
        readTimeout = 10_000
        if (form != null) {
            doOutput = true
            outputStream.use { o -> o.write(form.entries.joinToString("&") { "${it.key.encoded()}=${it.value.encoded()}" }.encodeToByteArray()) }
        }
    }

    private fun String.encoded() = URLEncoder.encode(this, "UTF-8")

    /** Its README's knobs, `key=value&…`; what it says of itself then. */
    fun set(knobs: String): JsonObject = Json.parseToJsonElement(call("$url/_fake?$knobs").inputStream.use { it.readBytes().decodeToString() }).jsonObject

    private fun sessions(who: String) = set("").getValue("families").jsonArray.map { it.jsonObject }.filter { it.getValue("username").jsonPrimitive.content == who }

    /** The sessions of [who], oldest first: true = it goes on. */
    fun alive(who: String) = sessions(who).map { it.getValue("revoked") == JsonNull }

    /** How often the last session of [who] was renewed. */
    fun renewed(who: String) = sessions(who).last().getValue("rotatedOut").jsonPrimitive.content.toInt()

    /** How often a token's renewal was asked for, those that wait for their answer (its knob `slow`) included. */
    val renewals get() = set("").getValue("renewals").jsonPrimitive.int

    /** [who] signs in on the [page]: the address it ends at. */
    fun signsIn(
        page: PageToSignIn,
        who: String,
    ): String {
        check(page.url.startsWith("$url/authorize?")) { "another page" }
        check(call(page.url).responseCode == 200) { "the page refuses its address" }
        val asked = URI(page.url).rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        return call("$url/u/login", asked + mapOf("username" to who, "password" to "made-up")).getHeaderField("Location").also {
            check(it.startsWith(page.redirect)) { "it ends elsewhere" }
        }
    }

    override fun close() {
        process.destroyForcibly().waitFor()
    }

    companion object {
        private val ASKED = Regex("(GET|POST) (/\\S*) -> \\d+")

        /** The value a person has at [t]: `wearer_a` and every own account, or `wearer_e`, an hour behind. */
        fun mgdl(
            t: Long,
            leo: Boolean = false,
        ) = (130 + 70 * sin(2 * PI * (t - if (leo) 3_600 else 0) / 10_800)).roundToInt().coerceIn(40, 400)

        fun isOf(
            t: Long,
            mgdl: Int,
            leo: Boolean,
        ) = abs(mgdl - mgdl(t, leo)) <= 1
    }
}
