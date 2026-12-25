// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.data.libreview.LibreViewLogin
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading as Measured
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.CurrentSensor
import app.mauri.sukrara.integrations.libreview.LibreViewClient
import app.mauri.sukrara.integrations.libreview.LibreViewQueue
import app.mauri.sukrara.integrations.libreview.LibreViewUploader
import app.mauri.sukrara.integrations.libreview.LvAuth
import app.mauri.sukrara.integrations.libreview.LvDevice
import app.mauri.sukrara.integrations.libreview.LvGlucose
import app.mauri.sukrara.integrations.libreview.LvOwn
import app.mauri.sukrara.integrations.libreview.LvPageState
import app.mauri.sukrara.integrations.libreview.LvReadings
import app.mauri.sukrara.integrations.libreview.LvState
import app.mauri.sukrara.integrations.libreview.LvTakeOver
import app.mauri.sukrara.integrations.libreview.LvUnsent
import app.mauri.sukrara.integrations.upload.UploadStatus
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.concurrent.Volatile

enum class UploadState { Off, SignIn, SignInAgain, OtherDevice, Waiting, Sent, Behind, Failing }

/** Why something didn't go up; the words are Swift's. */
enum class UploadTrouble { Offline, Busy, Maintenance, Password, Refused, NoAnswer }

/** The upload to LibreView now, whole. Times are epoch seconds, 0 = none. */
data class LibreViewNow internal constructor(
    val state: UploadState,
    val isOn: Boolean,
    /** "" = no account. */
    val email: String,
    /** The last upload and how many values it had; [UploadState.Behind]: since when LibreView has nothing. */
    val at: Long,
    val count: Int,
    val trouble: UploadTrouble?,
    /** Glucose goes up from here on. */
    val from: Long,
    /** *Send earlier glucose*: this iPhone has the sensor since then, and LibreView lacks something of it that goes only when asked for. */
    val earlier: Long,
    val everyMinutes: Double,
)

/** One value of the sensor by its own minute. */
class SensorValue(val minute: Int, val mgdl: Int, val at: Long, val rate: Double?)

/** What came of a sign-in or a takeover. */
enum class UploadAnswer { Done, OtherDevice, WrongPassword, Offline, Maintenance, NoAnswer }

/**
 * The sensor's glucose on its way to LibreView: Android's [LibreViewUploader] with iOS under it. There is no loop: an iPhone
 * runs for some seconds when its sensor wakes it, so every batch of readings brings its own upload when one is due, and says
 * when that is over. Everything is done one after the other in the order it was said. Any thread may call it.
 *
 * [tell]: the whole state at every change. [lacks]: from which minute of its life on the sensor should send its 5-minute values
 * again, for LibreView hasn't got them and nobody else has. [server]: a made-up LibreView on this computer; the app gives null.
 */
class LibreViewSending internal constructor(
    web: Web,
    files: Files,
    secrets: Secrets,
    server: String?,
    failed: (String) -> Unit,
    private val tell: (LibreViewNow) -> Unit,
    private val lacks: (Int) -> Unit,
    private val clock: Clock,
) {
    constructor(
        web: Web,
        files: Files,
        secrets: Secrets,
        server: String?,
        failed: (String) -> Unit,
        tell: (LibreViewNow) -> Unit,
        lacks: (Int) -> Unit,
    ) : this(web, files, secrets, server, failed, tell, lacks, SystemClock)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Survived.report("sending", e) })
    private val todo = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val state = KeptState(files, "libreview-upload", LvState.serializer(), LvState())
    private val unsent = KeptState(files, "libreview-unsent", LvUnsent.serializer(), LvUnsent())
    private val sensor = MutableStateFlow<CurrentSensor?>(null)
    private val role = MutableStateFlow<SourceSpec?>(null)

    @Volatile private var newest = 0
    private val latest = MutableStateFlow<Measured?>(null)

    /** The minutes the sensor was asked for and hadn't. */
    @Volatile private var none: Set<Int> = emptySet()
    private var asked: Asked? = null

    private class Asked(val from: Int, val upTo: Int, val at: Long)

    private val login = LibreViewLogin(SwiftSecrets(secrets))
    private val uploader =
        LibreViewUploader(
            KeptSettings(files),
            SwiftSecrets(secrets),
            state,
            unsent,
            NoEntries,
            emptyFlow(),
            sensor,
            login,
            role,
            SwiftWeb(web).let { http -> server?.let { LibreViewClient(http, "$it/lv/assets", "$it/lv/librelink-config", true) } ?: LibreViewClient(http) },
            clock,
            Dispatchers.Default,
            failed,
            latest = latest,
            deviceId = LvDevice::of,
        )

    init {
        scope.launch {
            for (what in todo) {
                try {
                    what()
                } catch (e: Exception) {
                    Survived.report("sending", e)
                }
            }
        }
        next { uploader.load() }
        scope.launch {
            combine(uploader.page, state.data, unsent.data, sensor) { p, st, u, life -> now(p, st, life?.let { earlier(st, u, it) } ?: 0) }
                .distinctUntilChanged()
                .collect(tell)
        }
    }

    private fun next(what: suspend () -> Unit) {
        todo.trySend(what)
    }

    /**
     * The sensor this iPhone reads for its own person. [since]: when it was scanned here last (epoch s). What it had told before
     * its first scan here is of whoever read it then, and never goes up from here: LibreView would count it twice ([LvOwn]).
     */
    fun sensor(serial: String, start: Long, end: Long, wearMinutes: Int, since: Long) =
        next {
            if (sensor.value?.serial != serial) {
                newest = 0
                none = emptySet()
                asked = null
            }
            sensor.value =
                CurrentSensor(serial, Instant.ofEpochSecond(start), Instant.ofEpochSecond(end), wearMin = wearMinutes, scanned = Instant.ofEpochSecond(since))
            role.value = SourceSpec(Person.Yours, SourceKind.Sensor)
        }

    /** The glucose comes from somewhere else: nothing goes up. [another]: it is somebody else's, so what waited goes too (#402). */
    fun noSensor(another: Boolean) =
        next {
            role.value = null
            sensor.value = null
            latest.value = null
            if (another) uploader.leavePerson()
        }

    /** What the sensor said: its live value, and 5-minute values it keeps. [done]: all that could be done about them is. */
    fun readings(serial: String, live: SensorValue?, fives: List<SensorValue>, done: () -> Unit) =
        next {
            try {
                if (serial != sensor.value?.serial) return@next
                val batch = LvReadings(serial, live?.let(::value), fives.filter { it.minute % LibreViewQueue.SLOT_MIN == 0 }.map(::value))
                live?.let {
                    newest = maxOf(newest, it.minute)
                    latest.value = Measured(Instant.ofEpochSecond(it.at), it.mgdl, null, SourceId.Libre3)
                }
                val isDue = uploader.hear(batch)
                look()
                if (isDue) uploader.upload()
            } finally {
                done()
            }
        }

    private fun value(v: SensorValue) = LvGlucose(v.minute, v.mgdl, v.at, v.rate)

    /** Uploads what waits: Sukrara was opened, iOS gave it a moment, or the internet is back. */
    fun look(done: () -> Unit) =
        next {
            try {
                uploader.upload()
            } finally {
                done()
            }
        }

    /** The sensor was asked for all from that minute on; -1: the connection broke before it had answered. */
    fun asked(from: Int) = next { asked = from.takeIf { it >= 0 }?.let { Asked(it, newest - OLD, clock.now().epochSecond) } }

    /** Says what only the sensor has. What it was asked for and didn't send within [ANSWERS_S], it hasn't got. */
    private suspend fun look() {
        val life = sensor.value ?: return
        val st = state.data.first()
        if (st.glucoseFrom <= 0 || newest == 0) return
        val sent = st.sensors.firstOrNull { it.serial == life.serial }
        val held = unsent.data.first().takeIf { it.serial == life.serial }?.history.orEmpty()
        val own = LvOwn.of(st, life.serial, life.scanned?.epochSecond ?: 0)

        fun first() = LibreViewQueue.lacking(sent, held, life.start.epochSecond, own, newest - OLD, none)
        asked?.takeIf { clock.now().epochSecond - it.at >= ANSWERS_S }?.let { a ->
            while (true) none += first()?.takeIf { it in a.from..a.upTo } ?: break
            asked = null
        }
        if (asked == null) first()?.let(lacks)
    }

    // MARK: what a person does

    fun signIn(email: String, password: String, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            when (val a = uploader.signIn(email, password)) {
                is LvAuth.SignedIn -> UploadAnswer.Done
                LvAuth.OtherDevice -> UploadAnswer.OtherDevice
                LvAuth.BadCredentials -> UploadAnswer.WrongPassword
                LvAuth.Guarded -> UploadAnswer.NoAnswer
                is LvAuth.Failed -> answer(a.why)
            }
        }

    fun signOut(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            login.signOut()
            uploader.followLogin(login.current())
            UploadAnswer.Done
        }

    fun takeOver(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            when (val a = uploader.takeOver()) {
                LvTakeOver.Done -> UploadAnswer.Done
                LvTakeOver.SignIn -> UploadAnswer.WrongPassword
                is LvTakeOver.Failed -> answer(a.why)
            }
        }

    fun turn(on: Boolean, answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            uploader.change { it.copy(on = on, glucose = true, treatments = false) }
            UploadAnswer.Done
        }

    fun every(minutes: Double) = next { uploader.setInterval(minutes) }

    /**
     * *Send earlier glucose*: all the sensor told since its first scan here, which nobody else can have sent unless the sensor
     * went to another phone and back in between.
     */
    fun sendEarlier(answer: (UploadAnswer) -> Unit) =
        asks(answer) {
            sensor.value?.let { life ->
                val from = untold(state.data.first(), life)
                if (from > 0) uploader.sendEarlier(from)
            }
            look()
            UploadAnswer.Done
        }

    /** Since when a value of [life] can be this iPhone's: what the sensor hadn't told yet at its first scan here (0 = no scan known). */
    private fun untold(st: LvState, life: CurrentSensor): Long {
        val scanned = st.sensors.firstOrNull { it.serial == life.serial }?.scannedS ?: life.scanned?.epochSecond ?: 0
        return if (scanned > 0) scanned - LvOwn.TOLD_S + 1 else 0
    }

    /** [LibreViewNow.earlier]: the first scan here, if LibreView lacks what only a person's word sends, 0 if not. */
    private fun earlier(st: LvState, kept: LvUnsent, life: CurrentSensor): Long {
        val from = untold(st, life)
        val until = maxOf(st.glucoseFrom, st.aloneFrom - LvOwn.TOLD_S)
        if (st.glucoseFrom <= 0 || from <= 0 || until <= from + EARLIER_S) return 0
        val start = life.start.epochSecond
        val sent = st.sensors.firstOrNull { it.serial == life.serial }
        val held = kept.takeIf { it.serial == life.serial }?.history.orEmpty()
        val lacks = LibreViewQueue.lacking(sent, held, start, LvOwn(from, 0, emptyList()), ((until - start) / 60).toInt(), none)
        return if (lacks == null) 0 else from + LvOwn.TOLD_S - 1
    }

    /** One answer always; then what the change lets go up, without the person waiting for it. */
    private fun asks(answer: (UploadAnswer) -> Unit, what: suspend () -> UploadAnswer) =
        next {
            val a =
                try {
                    what()
                } catch (e: Exception) {
                    Survived.report("sending", e)
                    UploadAnswer.NoAnswer
                }
            answer(a)
            uploader.upload()
        }

    private fun answer(why: Trouble) =
        when (trouble(why)) {
            UploadTrouble.Offline -> UploadAnswer.Offline
            UploadTrouble.Maintenance -> UploadAnswer.Maintenance
            else -> UploadAnswer.NoAnswer
        }

    private fun now(p: LvPageState, st: LvState, earlier: Long): LibreViewNow {
        val s = p.status
        val from = p.glucoseFrom?.epochSecond ?: 0
        return LibreViewNow(
            when (s) {
                UploadStatus.Setup -> if (p.signInAgain) UploadState.SignInAgain else UploadState.SignIn
                UploadStatus.AuthFailed -> UploadState.OtherDevice
                UploadStatus.Waiting -> UploadState.Waiting
                is UploadStatus.Ok -> UploadState.Sent
                is UploadStatus.Behind -> UploadState.Behind
                is UploadStatus.Failing -> UploadState.Failing
                else -> UploadState.Off
            },
            p.settings.on,
            p.email,
            if (s is UploadStatus.Behind) s.since.epochSecond else st.lastOkMs / 1000,
            st.lastCount,
            when (s) {
                is UploadStatus.Behind -> s.why
                is UploadStatus.Failing -> s.why
                else -> null
            }?.let(::trouble),
            from,
            earlier,
            p.intervalMin,
        )
    }

    private fun trouble(t: Trouble) =
        when (t) {
            Trouble.NoInternet, Trouble.ServerNotFound, Trouble.CantConnect -> UploadTrouble.Offline
            Trouble.TimedOut, Trouble.ServerError -> UploadTrouble.Busy
            Trouble.Maintenance -> UploadTrouble.Maintenance
            Trouble.SignIn -> UploadTrouble.Password
            Trouble.Refused -> UploadTrouble.Refused
            else -> UploadTrouble.NoAnswer
        }

    private companion object {
        /** The newest 5-minute value is about 17 minutes old, one more is never missed. */
        const val OLD = 25
        const val ANSWERS_S = 120

        /** Less than that isn't worth a question: what is measured in the sensor's first quarter of an hour here, and some minutes. */
        const val EARLIER_S = LvOwn.TOLD_S + 600
    }
}
