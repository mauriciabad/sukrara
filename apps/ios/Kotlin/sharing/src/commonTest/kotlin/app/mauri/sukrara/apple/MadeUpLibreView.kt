// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume

/** One account of LibreView's app API, as docs/04 and docs/45 found it: one active device, one live token, a row per device and number. */
internal class MadeUpLibreView : Web {
    var isThere = true
    var password = "secret"
    var active: String? = null
    var token = ""
    var asked = 0
    var posts = 0
    var starts = 0

    /** Device and record number → when. LibreView keeps the first. */
    val rows = LinkedHashMap<Pair<String, Long>, Long>()
    val sent = mutableListOf<Long>()

    fun times() = rows.values.toList()

    override fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Answered) -> Unit) {
        if (!isThere) return answer(Answered(0, "", emptyMap(), WebFailure.NoInternet))
        asked++
        answer(Answered(200, say(url.removePrefix(BASE), body?.let { Json.parseToJsonElement(it).jsonObject }), emptyMap(), null))
    }

    private fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content

    private fun say(path: String, o: JsonObject?): String =
        when (path) {
            "/lv/assets" -> """{"Configuration":"$BASE/lv/config"}"""
            "/lv/config" -> """{"newYuUrl":"$BASE/lv","newYuApiKey":"key"}"""
            "/lv/api/nisperson/getauthentication" -> signIn(o!!)
            "/lv/api/nisperson" -> if (o!!.text("UserToken") == token) """{"status":0}""" else WRONG
            "/lv/api/measurements" -> if (o!!.text("UserToken") == token) keep(o) else WRONG
            else -> error(path)
        }

    private fun signIn(o: JsonObject): String {
        val device = o.text("DeviceId")
        if (o.text("Password") != password) return """{"status":2,"reason":"notAuthenticated"}"""
        if (o.text("SetDevice") == "false" && active != null && active != device) return """{"status":20,"reason":"wrongDeviceForUser"}"""
        active = device
        token = "t$asked"
        return """{"status":0,"result":{"UserToken":"$token","AccountId":"a","DateOfBirth":"1","FirstName":"A","LastName":"B"}}"""
    }

    private fun keep(o: JsonObject): String {
        posts++
        val log = o.getValue("DeviceData").jsonObject.getValue("measurementLog").jsonObject
        for (e in log.getValue("scheduledContinuousGlucoseEntries").jsonArray) {
            val number = e.jsonObject.getValue("recordNumber").jsonPrimitive.long
            sent += number
            val at = seconds(e.jsonObject.getValue("extendedProperties").jsonObject.text("factoryTimestamp"))
            if ((active!! to number) !in rows) rows[active!! to number] = at
        }
        starts += log.getValue("genericEntries").jsonArray.size
        return """{"status":0}"""
    }

    /** `2026-12-25T17:20:00.000Z`. */
    private fun seconds(text: String): Long =
        LocalDate.parse(text.take(10)).toEpochDay() * 86_400 + text.substring(11, 19).split(':').fold(0L) { a, n -> a * 60 + n.toLong() }

    companion object {
        const val BASE = "http://127.0.0.1:1"
        private const val WRONG = """{"status":20,"reason":"wrongDeviceInToken"}"""
    }
}

/** An iPhone and the sensor on its person: every minute a live value with the newest 5-minute value, 16 to 20 minutes old. */
internal class MadeUpPhone(private val site: MadeUpLibreView, var time: Long = 1_798_200_000) {
    private val disk = mutableMapOf<String, String>()
    val secrets = mutableMapOf<String, String>()
    var refuses = false

    /** The 5-minute values don't arrive. */
    var skips = false
    var now: LibreViewNow? = null
    var lacks: Int? = null
    var since = 0L
    private var serial = ""
    private var start = 0L
    var sending = make()

    private fun make() =
        LibreViewSending(
            site,
            object : Files {
                override fun read(name: String) = disk[name]

                override fun write(name: String, text: String): Boolean {
                    if (!refuses) disk[name] = text
                    return !refuses
                }
            },
            object : Secrets {
                override fun read(name: String) = Secret(secrets[name], locked = false, damaged = false)

                override fun write(name: String, text: String): Boolean {
                    secrets[name] = text
                    return true
                }

                override fun remove(name: String): Boolean {
                    secrets.remove(name)
                    return true
                }
            },
            MadeUpLibreView.BASE,
            { println(it) },
            { now = it },
            { lacks = it },
            object : Clock {
                override fun now(): Instant = Instant.ofEpochSecond(time)

                override val zone: ZoneId = ZoneId.of("Europe/Madrid")
            },
        )

    /** Scanned here now, [age] minutes after it was started. */
    fun sensor(serial: String, age: Int) {
        since = time
        this.serial = serial
        start = time - age * 60L
        tellSensor()
    }

    /** [LibreViewSendingTest] scans its first sensor before any time passes. */
    val firstScan = time

    /** Time without the sensor. */
    suspend fun passes(minutes: Int) {
        time += minutes * 60L
        look()
    }

    fun scansAgain() {
        since = time
        tellSensor()
    }

    private fun tellSensor() = sending.sensor(serial, start, start + 14 * 86_400, 20_160, 60, since)

    suspend fun minutes(n: Int) =
        repeat(n) {
            time += 60
            val minute = ((time - start) / 60 - 1).toInt()
            val old = (minute - 16) / 5 * 5
            val fives = if (skips || old < 60) emptyList() else listOf(five(old))
            wait { done -> sending.readings(serial, SensorValue(minute, 100 + minute % 50, time, 0.5), fives, done) }
        }

    private fun five(minute: Int) = SensorValue(minute, 100 + minute % 50, start + 60L * (minute + 1), null)

    /** The sensor sends the 5-minute values it keeps, from that minute on. */
    suspend fun answer(from: Int) {
        val last = (((time - start) / 60 - 17) / 5 * 5).toInt()
        wait { done -> sending.readings(serial, null, (from / 5 * 5..last step 5).map(::five), done) }
        sending.resent(from)
    }

    /** iOS ended the app and starts it again. */
    suspend fun restart(again: Boolean = true) {
        look()
        sending = make()
        if (again) tellSensor()
        look()
    }

    suspend fun look() = wait { sending.look(it) }

    suspend fun signIn(password: String = "secret") = ask { sending.signIn("somebody@example.com", password, it) }

    suspend fun turn(on: Boolean) = ask { sending.turn(on, it) }

    suspend fun takeOver() = ask { sending.takeOver(it) }

    suspend fun sendEarlier() = ask { sending.sendEarlier(it) }

    private suspend fun wait(what: (() -> Unit) -> Unit) {
        suspendCancellableCoroutine { c -> what { c.resume(Unit) } }
        // the state is told from another thread
        delay(1)
    }

    private suspend fun ask(what: ((UploadAnswer) -> Unit) -> Unit): UploadAnswer {
        val a = suspendCancellableCoroutine { c -> what { c.resume(it) } }
        look()
        return a
    }
}
