// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.TreatmentKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume

/** One account of LibreView's app API, as docs/04 and docs/45 found it: for each app one active device and one live token, a row per device and number. */
internal class MadeUpLibreView : Web {
    class App(var active: String? = null, var token: String = "")

    var isThere = true
    var password = "secret"

    /** By `GatewayType`: whoever signs in as one of them ends that one's session, and only that one's. */
    val apps = mapOf(LIBRE3 to App(), LIBRELINK to App())
    var active: String? by apps.getValue(LIBRE3)::active
    var token: String by apps.getValue(LIBRE3)::token

    /** Nothing with insulin, carbs or a note in it is taken. */
    var refusesTreatments = false

    /** What a doctor sees of the log: app and number → `RapidActing 4.5`, `Lunch 30`, `pasta`. */
    val log = LinkedHashMap<Pair<String, Long>, String>()
    val logged = mutableListOf<Long>()

    /** Taken back, and it wasn't there. */
    var lost = 0

    fun log(app: String) = log.filterKeys { it.first == app }.values.toList()
    var asked = 0
    var askedForTokens = 0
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

    private fun JsonObject.app() = apps.getValue(text("GatewayType"))

    private fun JsonObject.mayPost() = text("UserToken") == app().token

    private fun say(path: String, o: JsonObject?): String =
        when (path) {
            "/lv/assets" -> """{"Configuration":"$BASE/lv/config"}"""
            "/lv/config" -> """{"newYuUrl":"$BASE/lv","newYuApiKey":"key"}"""
            "/lv/librelink-config" -> """{"newYuUrl":"$BASE/lv"}"""
            "/lv/api/nisperson/getauthentication" -> signIn(o!!)
            "/lv/api/nisperson" -> if (o!!.mayPost()) """{"status":0}""" else WRONG
            "/lv/api/measurements" -> if (o!!.mayPost()) keep(o) else WRONG
            else -> error(path)
        }

    private fun signIn(o: JsonObject): String {
        askedForTokens++
        val device = o.text("DeviceId")
        if (o.text("Password") != password) return """{"status":2,"reason":"notAuthenticated"}"""
        val app = o.app()
        if (o.text("SetDevice") == "false" && app.active != null && app.active != device) return """{"status":20,"reason":"wrongDeviceForUser"}"""
        app.active = device
        app.token = "t$asked"
        return """{"status":0,"result":{"UserToken":"${app.token}","AccountId":"a","DateOfBirth":"1","FirstName":"A","LastName":"B"}}"""
    }

    private fun keep(o: JsonObject): String {
        posts++
        val body = o.getValue("DeviceData").jsonObject.getValue("measurementLog").jsonObject
        val generic = body.getValue("genericEntries").jsonArray.map { it.jsonObject }.groupBy { it.text("type").substringAfterLast('.') }
        val entries =
            body.getValue("insulinEntries").jsonArray.map { it.jsonObject to "${it.jsonObject.text("insulinType")} ${it.jsonObject.text("units")}" } +
                body.getValue("foodEntries").jsonArray.map { it.jsonObject to "${it.jsonObject.text("foodType")} ${it.jsonObject.text("gramsCarbs")}" } +
                generic["customnote"].orEmpty().map { it to it.getValue("extendedProperties").jsonObject.text("text") }
        if (refusesTreatments && entries.isNotEmpty()) return """{"status":1,"reason":"not taken"}"""
        for ((e, what) in entries) {
            val row = o.text("GatewayType") to e.getValue("recordNumber").jsonPrimitive.long
            if ((e.getValue("extendedProperties").jsonObject["action"] as? JsonPrimitive)?.content == "deleted") {
                if (log.remove(row) == null) lost++
            } else {
                logged += row.second
                log[row] = what
            }
        }
        for (e in body.getValue("scheduledContinuousGlucoseEntries").jsonArray) {
            val number = e.jsonObject.getValue("recordNumber").jsonPrimitive.long
            sent += number
            val at = seconds(e.jsonObject.getValue("extendedProperties").jsonObject.text("factoryTimestamp"))
            if ((active!! to number) !in rows) rows[active!! to number] = at
        }
        starts += generic["sensorstart"].orEmpty().size
        return """{"status":0}"""
    }

    /** `2026-12-25T17:20:00.000Z`. */
    private fun seconds(text: String): Long =
        LocalDate.parse(text.take(10)).toEpochDay() * 86_400 + text.substring(11, 19).split(':').fold(0L) { a, n -> a * 60 + n.toLong() }

    companion object {
        const val BASE = "http://127.0.0.1:1"
        const val LIBRE3 = "FSLibreLink3.Android"
        const val LIBRELINK = "FSLibreLink.Android"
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
    private val updates = MutableStateFlow<LibreViewNow?>(null)
    val now: LibreViewNow? get() = updates.value
    var lacks: Int? = null
    var since = 0L
    private var serial = ""
    private var start = 0L

    /** What was logged here, by history. */
    val own = MadeUpIPhone(time)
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
            own,
            MadeUpLibreView.BASE,
            { println(it) },
            { updates.value = it },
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

    private fun tellSensor() = sending.sensor(SENSOR, serial, start, start + 14 * 86_400, 20_160, 60, since)

    suspend fun minutes(n: Int) =
        repeat(n) {
            time += 60
            val minute = ((time - start) / 60 - 1).toInt()
            val old = (minute - 16) / 5 * 5
            val fives = if (skips || old < 60) emptyList() else listOf(five(old))
            wait { done -> sending.readings(serial, SensorValue(minute, 100 + minute % 50, time, 0.5), fives, done) }
        }

    /** Their own glucose from LibreLinkUp, an answer a minute. [type]: which Libre app has the sensor; [uploads]: LibreLinkUp gets its glucose. */
    suspend fun libreApp(minutes: Int, type: Int = 40068, uploads: Boolean = true) =
        repeat(minutes) {
            time += 60
            if (uploads) newest = time - 30
            wait { done -> sending.libreApp(ACCOUNT, type, newest, time, done) }
        }

    private var newest = 0L

    /** Logged, changed or deleted here now. */
    suspend fun logs(
        id: Int,
        kind: TreatmentKind,
        amount: Double,
        note: String = "",
        via: String? = null,
        deleted: Boolean = false,
        at: Long = time,
        history: String = SENSOR,
    ) {
        own.time = time
        own.logs(history, MadeUpIPhone.id(id), kind, amount, note, via, deleted, at)
        wait { sending.logged(it) }
        time += 1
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

    // Finishing a request and notifying the UI run on separate coroutines.
    suspend fun awaitState(expected: UploadState) = withTimeout(5_000) { updates.first { it?.state == expected } }

    suspend fun look() = wait { sending.look(it) }

    suspend fun signIn(password: String = "secret") = ask { sending.signIn("somebody@example.com", password, it) }

    suspend fun turn(on: Boolean) = ask { sending.turn(on, it) }

    suspend fun choose(glucose: Boolean, treatments: Boolean) = ask { sending.choose(glucose, treatments, it) }

    suspend fun sendAgain() = ask { sending.sendAgain(it) }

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

    companion object {
        /** The histories: what this phone's own sensor said, and what LibreLinkUp says. */
        const val SENSOR = "sensor"
        const val ACCOUNT = "llu.person"
    }
}
